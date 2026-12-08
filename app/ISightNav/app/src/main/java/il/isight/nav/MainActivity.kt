package il.isight.nav

import android.Manifest
import android.content.Intent
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.button.MaterialButton
import il.isight.nav.guide.Answers
import il.isight.nav.guide.Fix
import il.isight.nav.guide.Texts
import il.isight.nav.nav.NavService
import il.isight.nav.route.RoutesClient
import il.isight.nav.voice.Listener
import il.isight.nav.voice.Speaker
import java.util.concurrent.Executors

/**
 * One screen, one big button. Everything is spoken: the user never needs to see the screen.
 *
 *  "חיפוש" → "לאן ללכת?" → (beep) the user says the address → "שמעתי: … זה 900 מטר הליכה ממך. נכון?"
 *  → "כן" → "ברגל, או באוטובוס?" → live guidance (NavService).
 *  During guidance the button area is split: top = "what now?", bottom = stop. Stop first asks
 *  "לעצור את הניווט?" and only a spoken "כן" ends the navigation and goes back to the main screen.
 *  A "עזרה" button (top right) opens a screen for a sighted helper (HelpActivity).
 *  During a question: press = skip the question and open the microphone now; long press = cancel.
 *  While listening: the button says "עצור" and a press ends the listening. What is heard is shown under it.
 */
class MainActivity : AppCompatActivity() {

    private enum class Stage { IDLE, ASKING, WORKING, GUIDING }

    private lateinit var app: ISightApp
    private lateinit var speaker: Speaker
    private lateinit var listener: Listener
    private lateinit var fused: FusedLocationProviderClient
    private lateinit var button: MaterialButton
    private lateinit var stopButton: MaterialButton
    private lateinit var helpButton: MaterialButton
    private lateinit var heardText: TextView
    private lateinit var statusText: TextView
    private lateinit var helperText: TextView

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private var stage = Stage.IDLE
    private var flow = 0 // each search gets a number, so answers from a cancelled one are ignored

    private var here: Fix? = null // best known position
    private var hereIsFresh = false // true once the phone gave a current position for this search
    private var heard = ""
    private var walkRoute: RoutesClient.Route? = null
    private var listenNow: (() -> Unit)? = null // set while a question is being spoken
    private var listening = false // the microphone is open: the button stops it
    private var confirmingStop = false // asking "stop the navigation?" during guidance

    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasCorePermissions()) startSearch() else say(Texts.PERMISSIONS)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        app = application as ISightApp
        speaker = app.speaker
        listener = Listener(this)
        fused = LocationServices.getFusedLocationProviderClient(this)
        button = findViewById(R.id.bigButton)
        stopButton = findViewById(R.id.stopButton)
        helpButton = findViewById(R.id.helpButton)
        heardText = findViewById(R.id.heardText)
        statusText = findViewById(R.id.statusText)
        helperText = findViewById(R.id.helperText)

        button.setOnClickListener { onPress() }
        button.setOnLongClickListener { onLongPress(); true }
        stopButton.setOnClickListener { onStopPress() }
        stopButton.setOnLongClickListener { onStopPress(); true }
        helpButton.setOnClickListener {
            if (stage == Stage.GUIDING && NavService.isRunning) startActivity(Intent(this, HelpActivity::class.java))
        }

        if (BuildConfig.MAPS_API_KEY.isBlank()) {
            helperText.text = "חסר MAPS_API_KEY בקובץ local.properties (ראו README)."
        }
        // With TalkBack on, TalkBack reads the button itself. Without it, we greet the user.
        if (savedInstanceState == null && !talkBackOn()) say(Texts.READY)
        main.postDelayed({ showVoiceWarning() }, 7000)
    }

    override fun onResume() {
        super.onResume()
        NavService.onFinished = { main.post { toIdle() } }
        NavService.onSaid = { text -> main.post { statusText.text = text } }
        if (NavService.isRunning) showGuiding() else if (stage == Stage.GUIDING) toIdle()
    }

    override fun onDestroy() {
        NavService.onFinished = null
        NavService.onSaid = null
        listener.release()
        worker.shutdown()
        super.onDestroy()
    }

    // ---------- The big button ----------

    private fun onPress() {
        when (stage) {
            Stage.IDLE -> startSearch()
            // During the "stop?" question, the top button means: no, keep going.
            Stage.GUIDING -> if (confirmingStop) resumeGuidance() else NavService.instance?.repeat() ?: toIdle()
            Stage.ASKING -> when {
                // The user finished speaking: stop listening and use what was heard.
                listening -> listener.stop()
                // Don't wait for the end of the question: open the microphone now.
                else -> listenNow?.let {
                    speaker.stop()
                    it()
                }
            }
            Stage.WORKING -> {} // searching: a long press cancels
        }
    }

    private fun onLongPress() {
        when (stage) {
            Stage.IDLE -> startSearch()
            Stage.GUIDING -> { if (!confirmingStop) askStop(attempt = 0) }
            else -> cancel()
        }
    }

    private fun showIdle() {
        button.text = getString(R.string.search)
        button.contentDescription = getString(R.string.search_description)
        stopButton.visibility = View.GONE
        helpButton.visibility = View.GONE
    }

    /** While the microphone is open, the big button becomes a stop button. */
    private fun showListening(on: Boolean) {
        listening = on
        if (stage == Stage.GUIDING) return
        if (on) {
            button.text = getString(R.string.stop_listening)
            button.contentDescription = getString(R.string.stop_listening_description)
        } else {
            showIdle()
        }
    }

    private fun showGuiding() {
        stage = Stage.GUIDING
        button.text = getString(R.string.what_now)
        button.contentDescription = getString(R.string.what_now_description)
        stopButton.visibility = View.VISIBLE
        helpButton.visibility = View.VISIBLE
    }

    private fun toIdle() {
        flow++
        listenNow = null
        listening = false
        confirmingStop = false
        listener.cancel()
        stage = Stage.IDLE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showIdle()
    }

    private fun cancel() {
        say(Texts.CANCELLED)
        toIdle()
    }

    private fun giveUp() {
        say(Texts.GIVE_UP)
        toIdle()
    }

    // ---------- The search dialog ----------

    private fun startSearch() {
        if (!hasCorePermissions()) {
            say(Texts.PERMISSIONS)
            askPermissions.launch(neededPermissions())
            return
        }
        if (BuildConfig.MAPS_API_KEY.isBlank()) {
            say(Texts.MISSING_KEY)
            return
        }
        if (!listener.available) {
            say(Texts.MIC_UNAVAILABLE)
            return
        }
        val id = ++flow
        heardText.text = ""
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        refreshLocation()
        askDestination(id, Texts.WHERE_TO, attempt = 0)
    }

    /**
     * Says [prompt], then opens the microphone. [onAnswer] gets the guesses, or null if nothing was understood.
     * Pressing the button while the question is spoken opens the microphone at once.
     */
    private fun ask(id: Int, prompt: String, onAnswer: (List<String>?) -> Unit) {
        if (stage != Stage.GUIDING) stage = Stage.ASKING // the "stop?" question keeps the guidance going
        statusText.text = prompt
        var opened = false
        val open: () -> Unit = open@{
            if (id != flow || opened) return@open
            opened = true
            listenNow = null
            heardText.text = "…"
            statusText.text = "🎤 מקשיב… לחץ על עצור כשסיימת."
            showListening(true)
            listener.listen(
                onHeard = { guesses ->
                    if (id == flow) {
                        showListening(false)
                        heardText.text = guesses.first()
                        statusText.text = ""
                        onAnswer(guesses)
                    }
                },
                onPartial = { text -> if (id == flow) heardText.text = text },
                onFailed = { code ->
                    if (id != flow) return@listen
                    showListening(false)
                    heardText.text = ""
                    if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        say(Texts.PERMISSIONS)
                        toIdle()
                    } else {
                        onAnswer(null)
                    }
                },
            )
        }
        listenNow = open
        speaker.say(prompt) { open() }
    }

    // ---------- Stopping the navigation (with a spoken confirmation) ----------

    /** The red stop button. */
    private fun onStopPress() {
        if (stage != Stage.GUIDING) return
        when {
            !confirmingStop -> askStop(attempt = 0)
            listening -> listener.stop() // the user finished answering
            else -> listenNow?.let { // don't wait for the end of the question
                speaker.stop()
                it()
            }
        }
    }

    /** "לעצור את הניווט? אמור כן, או לא." Only "כן" stops; anything else keeps the guidance going. */
    private fun askStop(attempt: Int) {
        val id = ++flow
        confirmingStop = true
        NavService.instance?.muted = true
        ask(id, if (attempt == 0) Texts.CONFIRM_STOP else Texts.SAY_YES_OR_NO) { guesses ->
            when (guesses?.let { Answers.yesNo(it) } ?: Answers.YesNo.UNKNOWN) {
                Answers.YesNo.YES -> {
                    heardText.text = ""
                    NavService.instance?.stopNavigation()
                    toIdle()
                }
                Answers.YesNo.NO -> resumeGuidance()
                Answers.YesNo.UNKNOWN -> if (attempt < 1) askStop(attempt + 1) else resumeGuidance()
            }
        }
    }

    private fun resumeGuidance() {
        flow++ // ignore a late answer
        confirmingStop = false
        listening = false
        listenNow = null
        listener.cancel()
        heardText.text = ""
        val nav = NavService.instance ?: return toIdle()
        nav.muted = false
        speaker.say(Texts.CONTINUING) { NavService.instance?.repeat() }
    }

    private fun askDestination(id: Int, prompt: String, attempt: Int) {
        ask(id, prompt) { guesses ->
            when {
                guesses != null -> findAddress(id, guesses.first(), attempt)
                attempt < 1 -> askDestination(id, "${Texts.DIDNT_HEAR} ${Texts.WHERE_TO}", attempt + 1)
                else -> giveUp()
            }
        }
    }

    /** First a walking route to what was heard: it proves Google found the place, and gives its distance. */
    private fun findAddress(id: Int, text: String, attempt: Int) {
        heard = text
        stage = Stage.WORKING
        say(Texts.SEARCHING)
        withLocation(id) { from ->
            worker.execute {
                val result = app.routes().compute(from.point, RoutesClient.Destination.Address(text), RoutesClient.Mode.WALK)
                main.post {
                    if (id != flow) return@post
                    when (result) {
                        is RoutesClient.Result.Found -> {
                            walkRoute = result.route
                            askConfirm(id, attempt = 0)
                        }
                        is RoutesClient.Result.NotFound ->
                            if (attempt < 2) askDestination(id, Texts.notFound(text), attempt + 1) else giveUp()
                        is RoutesClient.Result.KeyProblem -> keyProblem(result.message)
                        is RoutesClient.Result.Failed -> {
                            helperText.text = result.message
                            say(Texts.NETWORK)
                            toIdle()
                        }
                    }
                }
            }
        }
    }

    private fun askConfirm(id: Int, attempt: Int) {
        val route = walkRoute ?: return toIdle()
        val prompt = if (attempt == 0) Texts.confirm(heard, route.distanceMeters) else Texts.SAY_YES_OR_NO
        ask(id, prompt) { guesses ->
            when (guesses?.let { Answers.yesNo(it) } ?: Answers.YesNo.UNKNOWN) {
                Answers.YesNo.YES -> askMode(id, attempt = 0)
                Answers.YesNo.NO -> askDestination(id, Texts.WHERE_TO_AGAIN, attempt = 0)
                Answers.YesNo.UNKNOWN -> if (attempt < 2) askConfirm(id, attempt + 1) else giveUp()
            }
        }
    }

    private fun askMode(id: Int, attempt: Int) {
        ask(id, if (attempt == 0) Texts.WALK_OR_BUS else Texts.SAY_WALK_OR_BUS) { guesses ->
            when (guesses?.let { Answers.wantsBus(it) }) {
                false -> walkRoute?.let { startGuidance(it, bus = false) } ?: toIdle()
                true -> findBusRoute(id)
                null -> if (attempt < 2) askMode(id, attempt + 1) else giveUp()
            }
        }
    }

    private fun findBusRoute(id: Int) {
        val walk = walkRoute ?: return toIdle()
        stage = Stage.WORKING
        say(Texts.SEARCHING)
        withLocation(id) { from ->
            worker.execute {
                val result = app.routes().compute(from.point, RoutesClient.Destination.Point(walk.end), RoutesClient.Mode.TRANSIT)
                main.post {
                    if (id != flow) return@post
                    when (result) {
                        is RoutesClient.Result.Found -> startGuidance(result.route, bus = true)
                        is RoutesClient.Result.NotFound -> offerWalking(id, attempt = 0)
                        is RoutesClient.Result.KeyProblem -> keyProblem(result.message)
                        is RoutesClient.Result.Failed -> {
                            helperText.text = result.message
                            say(Texts.NETWORK)
                            toIdle()
                        }
                    }
                }
            }
        }
    }

    private fun offerWalking(id: Int, attempt: Int) {
        ask(id, if (attempt == 0) Texts.NO_BUS_ROUTE else Texts.SAY_YES_OR_NO) { guesses ->
            when (guesses?.let { Answers.yesNo(it) } ?: Answers.YesNo.UNKNOWN) {
                Answers.YesNo.YES -> walkRoute?.let { startGuidance(it, bus = false) } ?: toIdle()
                Answers.YesNo.NO -> cancel()
                Answers.YesNo.UNKNOWN -> if (attempt < 2) offerWalking(id, attempt + 1) else giveUp()
            }
        }
    }

    private fun startGuidance(route: RoutesClient.Route, bus: Boolean) {
        val from = here ?: return toIdle()
        flow++ // the dialog is over
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showGuiding()
        say(Texts.summary(bus, route.durationText))
        val prefs = getSharedPreferences("isight", MODE_PRIVATE)
        if (!prefs.getBoolean("hint_said_v3", false)) {
            speaker.say(Texts.CONTROLS_HINT, interrupt = false)
            prefs.edit().putBoolean("hint_said_v3", true).apply()
        }
        NavService.start(this, NavService.Session(route, route.end, bus, from.copy(time = SystemClock.elapsedRealtime()), label = heard))
    }

    private fun keyProblem(message: String) {
        // For the person setting up the phone: what to add in Google Cloud.
        helperText.text = "Google: $message\nחבילה: $packageName\nSHA-1: ${app.certSha1ForDisplay()}"
        say(Texts.KEY_REJECTED)
        toIdle()
    }

    // ---------- Position ----------

    @SuppressLint("MissingPermission") // only called after hasCorePermissions()
    private fun refreshLocation() {
        hereIsFresh = false
        try {
            fused.lastLocation.addOnSuccessListener { loc -> if (loc != null && here == null) here = loc.toFix() }
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        here = loc.toFix()
                        hereIsFresh = true
                    }
                }
        } catch (e: SecurityException) {
            // Permission was removed meanwhile: startSearch asks again next time.
        }
    }

    /** Waits (up to 12 s) for a current position; falls back to the last known one. */
    private fun withLocation(id: Int, then: (Fix) -> Unit) {
        val until = SystemClock.elapsedRealtime() + 12_000
        fun check() {
            if (id != flow) return
            val fix = here
            when {
                fix != null && hereIsFresh -> then(fix)
                SystemClock.elapsedRealtime() < until -> main.postDelayed({ check() }, 300)
                fix != null -> then(fix)
                else -> {
                    say(Texts.NO_LOCATION)
                    toIdle()
                }
            }
        }
        check()
    }

    private fun Location.toFix() = Fix(
        latitude, longitude,
        accuracy = if (hasAccuracy()) accuracy.toDouble() else null,
        time = SystemClock.elapsedRealtime(),
    )

    // ---------- Helpers ----------

    private fun say(text: String) {
        statusText.text = text
        speaker.say(text)
    }

    private fun neededPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) list.add(Manifest.permission.POST_NOTIFICATIONS)
        return list.toTypedArray()
    }

    private fun hasCorePermissions() = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION)
        .all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    private fun talkBackOn(): Boolean =
        (getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled

    private fun showVoiceWarning() {
        if (speaker.hebrewReady == false) {
            helperText.text = "אין קול בעברית בטלפון: הגדרות ← המרת טקסט לדיבור ← מנוע Google ← להתקין עברית."
        }
    }
}
