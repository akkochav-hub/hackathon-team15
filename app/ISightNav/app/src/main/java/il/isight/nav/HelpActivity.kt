package il.isight.nav

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import il.isight.nav.guide.Texts
import il.isight.nav.nav.NavService
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The help screen, for a sighted person the user asks for help (the "עזרה" button, top right,
 * during navigation). It shows where the user is going, what is already done, what to do now,
 * a drawing of the route, and a button to open the same route in Google Maps.
 * The navigation keeps running (and talking) meanwhile. Refreshed every 2 seconds.
 */
class HelpActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var destinationText: TextView
    private lateinit var nowText: TextView
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var routeView: RouteView
    private lateinit var stepsText: TextView

    private val refresh = object : Runnable {
        override fun run() {
            if (render()) main.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_help)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.helpRoot)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        destinationText = findViewById(R.id.helpDestination)
        nowText = findViewById(R.id.helpNow)
        progressText = findViewById(R.id.helpProgressText)
        progressBar = findViewById(R.id.helpProgressBar)
        routeView = findViewById(R.id.helpRoute)
        stepsText = findViewById(R.id.helpSteps)
        findViewById<MaterialButton>(R.id.helpMaps).setOnClickListener { openGoogleMaps() }
        findViewById<MaterialButton>(R.id.helpBack).setOnClickListener { finish() }

        if (savedInstanceState == null) (application as ISightApp).speaker.say(Texts.HELP_OPENED, interrupt = false)
    }

    override fun onResume() {
        super.onResume()
        main.post(refresh)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    /** Fills the screen. Returns false (and closes) when the navigation has ended. */
    private fun render(): Boolean {
        val info = NavService.instance?.helpInfo()
        if (info == null) {
            finish()
            return false
        }
        val how = getString(if (info.bus) R.string.help_by_bus else R.string.help_on_foot)
        destinationText.text = "${info.label.ifBlank { getString(R.string.help_destination_unknown) }} · $how"
        nowText.text = info.instruction

        val p = info.progress
        val stepNumber = min(p.step + 1, p.stepCount)
        progressText.text = getString(
            R.string.help_progress,
            Texts.spokenDistance(p.doneMeters),
            Texts.spokenDistance(p.totalMeters),
            stepNumber,
            p.stepCount,
        )
        progressBar.max = 1000
        progressBar.progress = if (p.totalMeters > 0) (p.doneMeters / p.totalMeters * 1000).roundToInt() else 0

        routeView.show(info.route, p.step, info.here, info.destination)

        val list = SpannableStringBuilder()
        info.steps.forEachIndexed { k, line ->
            if (k > 0) list.append("\n")
            val start = list.length
            when {
                k < p.step -> {
                    list.append("✓  $line")
                    list.setSpan(ForegroundColorSpan(Color.parseColor("#8A93A6")), start, list.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                k == p.step -> {
                    list.append("●  $line")
                    list.setSpan(StyleSpan(Typeface.BOLD), start, list.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                else -> list.append("○  $line")
            }
        }
        stepsText.text = list
        return true
    }

    /** The same destination in Google Maps, which the helper knows how to read. */
    private fun openGoogleMaps() {
        val info = NavService.instance?.helpInfo() ?: return
        val d = info.destination
        val mode = if (info.bus) "transit" else "walking"
        val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${d.lat},${d.lng}&travelmode=$mode")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.help_no_maps, Toast.LENGTH_LONG).show()
        }
    }
}
