package il.isight.nav.nav

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import il.isight.nav.ISightApp
import il.isight.nav.MainActivity
import il.isight.nav.R
import il.isight.nav.guide.Fix
import il.isight.nav.guide.Guide
import il.isight.nav.guide.GuideEvent
import il.isight.nav.guide.LatLng
import il.isight.nav.guide.Pattern
import il.isight.nav.guide.Progress
import il.isight.nav.guide.Step
import il.isight.nav.guide.Texts
import il.isight.nav.guide.Vibration
import il.isight.nav.route.RoutesClient
import java.util.concurrent.Executors

/**
 * Live guidance, as a foreground service: it keeps going with the screen off and the phone
 * in a pocket. Feeds GPS fixes to the Guide and turns its events into speech and vibration.
 */
class NavService : Service() {

    data class Session(
        val route: RoutesClient.Route,
        val destination: LatLng,
        val bus: Boolean,
        val startFix: Fix,
        val label: String = "", // the destination as the user said it
    )

    /** Everything the help screen shows, read on the main thread. */
    data class HelpInfo(
        val label: String,
        val bus: Boolean,
        val steps: List<String>,
        val progress: Progress,
        val instruction: String,
        val route: List<Step>,
        val here: LatLng?,
        val destination: LatLng,
    )

    companion object {
        private const val CHANNEL = "navigation"
        private const val NOTIFICATION_ID = 1

        @Volatile
        var instance: NavService? = null
            private set

        /** Set by the screen; called on the main thread. */
        var onFinished: (() -> Unit)? = null
        var onSaid: ((String) -> Unit)? = null

        private var pendingSession: Session? = null

        val isRunning: Boolean get() = instance != null

        fun start(context: Context, session: Session) {
            pendingSession = session
            ContextCompat.startForegroundService(context, Intent(context, NavService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var app: ISightApp
    private lateinit var fused: FusedLocationProviderClient
    private lateinit var compass: Compass

    private var session: Session? = null
    private var guide: Guide? = null
    private var lastFix: Fix? = null
    private var rerouting = false
    private var finishing = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { onLocation(it) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        app = application as ISightApp
        fused = LocationServices.getFusedLocationProviderClient(this)
        compass = Compass(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        val s = pendingSession
        pendingSession = null
        if (s == null || guide != null) return START_NOT_STICKY

        session = s
        lastFix = s.startFix
        guide = Guide(s.route.steps)
        compass.start()
        requestLocation()
        // Give the compass a moment for its first reading, then the first instructions
        // (queued after the summary the screen just said).
        main.postDelayed({
            guide?.let { g -> handle(g.start(lastFix ?: s.startFix, compass.heading()).filter { it.say != Texts.STARTED }) }
        }, 700)
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "ניווט", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_nav)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("ניווט פעיל")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission") // checked by the screen before starting
    private fun requestLocation() {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .build()
        try {
            fused.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            app.speaker.say(Texts.PERMISSIONS)
            finish()
        }
    }

    private fun onLocation(location: Location) {
        val fix = Fix(
            location.latitude,
            location.longitude,
            accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else null,
            heading = if (location.hasBearing()) location.bearing.toDouble() else null,
            speed = if (location.hasSpeed()) location.speed.toDouble() else null,
            time = SystemClock.elapsedRealtime(),
        )
        lastFix = fix
        guide?.let { handle(it.update(fix)) }
    }

    /** Turn guide events into speech, screen text and vibration. */
    private fun handle(events: List<GuideEvent>) {
        var interrupt = events.any { it.urgent }
        for (e in events) {
            if (!muted) app.speaker.say(e.say, interrupt)
            interrupt = false // the rest of this batch follows in order
            onSaid?.invoke(e.say)
            e.vibrate?.let { vibrate(it) }
            if (e.reroute) reroute()
            if (e.done) main.postDelayed({ finish() }, 4000) // let "you have arrived" be heard
        }
    }

    private fun vibrate(v: Vibration) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        val timings = when (v.pattern) {
            Pattern.SHORT -> longArrayOf(0, 150)
            Pattern.DOUBLE -> longArrayOf(0, 150, 100, 150)
            Pattern.TRIPLE -> longArrayOf(0, 150, 100, 150, 100, 150)
        }
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
    }

    private fun reroute() {
        val s = session ?: return
        val from = lastFix ?: return
        if (rerouting) return
        rerouting = true
        val mode = if (s.bus) RoutesClient.Mode.TRANSIT else RoutesClient.Mode.WALK
        worker.execute {
            val result = app.routes().compute(from.point, RoutesClient.Destination.Point(s.destination), mode)
            main.post {
                rerouting = false
                if (instance == null || finishing) return@post
                if (result is RoutesClient.Result.Found) {
                    session = s.copy(route = result.route)
                    val g = Guide(result.route.steps)
                    guide = g
                    handle(g.start(lastFix ?: from, compass.heading()).filter { it.say != Texts.STARTED })
                } else {
                    app.speaker.say(Texts.REROUTE_FAILED, interrupt = false)
                }
            }
        }
    }

    /**
     * True while the screen asks "stop the navigation?": guidance keeps running (and vibrating)
     * but doesn't talk, so the microphone only hears the user's answer.
     */
    @Volatile
    var muted = false

    /** For the help screen: where the user goes, what is done, what to do now. */
    fun helpInfo(): HelpInfo? {
        val s = session ?: return null
        val g = guide ?: return null
        val f = lastFix
        return HelpInfo(s.label, s.bus, g.stepLines(), g.progress(f), g.instruction(f), g.route, f?.point, s.destination)
    }

    /** "What now?" (the big button). */
    fun repeat() {
        val f = lastFix ?: return
        guide?.let { g -> handle(g.repeat(f).map { it.copy(urgent = true) }) }
    }

    /** The stop button, after the user said yes. */
    fun stopNavigation() {
        app.speaker.say(Texts.STOPPED)
        finish()
    }

    private fun finish() {
        if (finishing) return
        finishing = true
        fused.removeLocationUpdates(locationCallback)
        compass.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        onFinished?.invoke()
    }

    override fun onDestroy() {
        instance = null
        fused.removeLocationUpdates(locationCallback)
        compass.stop()
        worker.shutdown()
        super.onDestroy()
    }
}
