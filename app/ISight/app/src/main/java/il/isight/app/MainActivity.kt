package il.isight.app

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import il.isight.app.alerts.AlertManager
import il.isight.app.cane.CaneClient
import il.isight.app.cane.CaneReading
import il.isight.app.vibe.Vibe
import il.isight.app.vibe.VibeByte
import il.isight.app.voice.Speaker
import java.util.Locale

/**
 * Test screen: connect to the interface board (/sync), show what it reports,
 * and let AlertManager decide the vibration and what to say.
 * The vibration buttons override AlertManager for testing; "אוטומטי" gives control back.
 */
class MainActivity : AppCompatActivity(), CaneClient.Listener {

    private lateinit var cane: CaneClient
    private lateinit var speaker: Speaker
    private var alerts = AlertManager()

    /** A vibration chosen by hand for testing, or null = AlertManager decides. */
    private var manualVibe: Vibe? = null

    private lateinit var addressInput: EditText
    private lateinit var connectButton: Button
    private lateinit var statusText: TextView
    private lateinit var distanceText: TextView
    private lateinit var alarmText: TextView
    private lateinit var buttonText: TextView
    private lateinit var vibeText: TextView
    private lateinit var voiceText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        addressInput = findViewById(R.id.addressInput)
        connectButton = findViewById(R.id.connectButton)
        statusText = findViewById(R.id.statusText)
        distanceText = findViewById(R.id.frontText)
        alarmText = findViewById(R.id.upText)
        buttonText = findViewById(R.id.buttonText)
        vibeText = findViewById(R.id.vibeText)
        voiceText = findViewById(R.id.voiceText)

        cane = CaneClient(this)
        speaker = Speaker(this)

        // Remember the last address. New key, so an old /cane address is not reused.
        val prefs = getSharedPreferences("isight", MODE_PRIVATE)
        addressInput.setText(prefs.getString(PREF_BOARD_URL, CaneClient.DEFAULT_URL))

        connectButton.setOnClickListener {
            if (cane.isRunning) {
                cane.stop()
                connectButton.text = "התחבר"
                statusText.text = "לא מחובר"
                statusText.setTextColor(Color.GRAY)
            } else {
                cane.baseUrl = addressInput.text.toString()
                addressInput.setText(cane.baseUrl)
                prefs.edit().putString(PREF_BOARD_URL, cane.baseUrl).apply()
                alerts = AlertManager()
                cane.start()
                connectButton.text = "נתק"
                statusText.text = "מתחבר…"
                statusText.setTextColor(Color.GRAY)
            }
        }

        addVibeButtons()

        findViewById<Button>(R.id.speakButton).setOnClickListener {
            speaker.say("שלום, אני איי סייט. הקול עובד.")
            voiceText.text = when (speaker.hebrewReady) {
                true -> "קול בעברית: מוכן"
                false -> "אין קול בעברית בטלפון. הגדרות ← המרת טקסט לדיבור ← להתקין עברית"
                null -> "הקול עדיין עולה, נסה שוב בעוד רגע"
            }
        }
    }

    private fun addVibeButtons() {
        val container = findViewById<LinearLayout>(R.id.vibeButtons)
        val auto = Button(this)
        auto.text = "אוטומטי (לפי המקל)"
        auto.setOnClickListener {
            manualVibe = null
            vibeText.text = "רטט: אוטומטי"
        }
        container.addView(auto)
        for (vibe in Vibe.entries) {
            val button = Button(this)
            button.text = "${vibe.hebrew}  (${vibe.code})"
            button.setOnClickListener {
                manualVibe = vibe
                cane.vibration = vibe.byte
                vibeText.text = "רטט ידני: ${vibe.code}  ${vibe.hebrew}"
            }
            container.addView(button)
        }
    }

    // ---- CaneClient.Listener (always on the main thread) ----

    override fun onReading(reading: CaneReading) {
        statusText.text = "מחובר"
        statusText.setTextColor(Color.rgb(0, 140, 0))

        distanceText.text = if (reading.valid && reading.distanceCm != null) {
            "מרחק: ${String.format(Locale.US, "%.0f", reading.distanceCm)} ס\"מ"
        } else {
            "מרחק: אין מדידה"
        }
        alarmText.text = "מצוקה: ${if (reading.sos) "פעילה" else "לא"}   נפילה: ${if (reading.fall) "זוהתה" else "לא"}"
        alarmText.setTextColor(if (reading.sos || reading.fall) Color.RED else Color.BLACK)
        buttonText.text = "כפתור: ${if (reading.buttonPressed) "לחוץ" else "לא לחוץ"}"

        val decision = alerts.onCane(reading, SystemClock.elapsedRealtime())
        val manual = manualVibe
        if (manual == null) {
            cane.vibration = decision.vibration
            vibeText.text = "רטט: ${VibeByte.toCode(decision.vibration)}"
        }
        decision.say?.let { speaker.say(it, decision.interrupt) }
    }

    override fun onError(message: String) {
        statusText.text = "אין חיבור: $message"
        statusText.setTextColor(Color.RED)
    }

    override fun onDestroy() {
        cane.stop()
        speaker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val PREF_BOARD_URL = "board_url_sync"
    }
}
