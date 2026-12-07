package il.isight.app

import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import il.isight.app.cane.CaneClient
import il.isight.app.cane.CaneReading
import il.isight.app.vibe.Vibe
import il.isight.app.vibe.VibeByte
import il.isight.app.voice.Speaker

/**
 * Test screen (step 0): connect to the board (real or fake), show what it reports,
 * send vibration states, and test the voice.
 * Decisions (what to say, what to vibrate) will move to AlertManager later.
 */
class MainActivity : AppCompatActivity(), CaneClient.Listener {

    private lateinit var cane: CaneClient
    private lateinit var speaker: Speaker

    private lateinit var addressInput: EditText
    private lateinit var connectButton: Button
    private lateinit var statusText: TextView
    private lateinit var frontText: TextView
    private lateinit var upText: TextView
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
        frontText = findViewById(R.id.frontText)
        upText = findViewById(R.id.upText)
        buttonText = findViewById(R.id.buttonText)
        vibeText = findViewById(R.id.vibeText)
        voiceText = findViewById(R.id.voiceText)

        cane = CaneClient(this)
        speaker = Speaker(this)

        // Remember the last address (real board, or the fake board on a laptop).
        val prefs = getSharedPreferences("isight", MODE_PRIVATE)
        addressInput.setText(prefs.getString("board_url", CaneClient.DEFAULT_URL))

        connectButton.setOnClickListener {
            if (cane.isRunning) {
                cane.stop()
                connectButton.text = "התחבר"
                statusText.text = "לא מחובר"
                statusText.setTextColor(Color.GRAY)
            } else {
                val url = addressInput.text.toString().trim()
                prefs.edit().putString("board_url", url).apply()
                cane.baseUrl = url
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
        for (vibe in Vibe.entries) {
            val button = Button(this)
            button.text = "${vibe.hebrew}  (${vibe.code})"
            button.setOnClickListener { setVibe(vibe) }
            container.addView(button)
        }
    }

    private fun setVibe(vibe: Vibe) {
        cane.vibration = vibe.byte
        vibeText.text = "רטט: ${VibeByte.toCode(vibe.byte)}  ${vibe.hebrew}"
    }

    // ---- CaneClient.Listener (always on the main thread) ----

    override fun onReading(reading: CaneReading) {
        statusText.text = "מחובר"
        statusText.setTextColor(Color.rgb(0, 140, 0))
        frontText.text = "קדמי: ${reading.frontCm?.let { "$it ס\"מ" } ?: "אין מכשול"}"
        upText.text = "עליון: ${reading.upCm?.let { "$it ס\"מ" } ?: "אין מכשול"}"

        when (reading.button) {
            null -> Unit
            "short" -> onButton("לחיצה קצרה", Color.BLACK)
            "long" -> onButton("לחיצה ארוכה", Color.BLACK)
            "sos" -> onButton("מצוקה!", Color.RED)
            else -> onButton("לא מוכר: ${reading.button}", Color.GRAY)
        }
    }

    private fun onButton(text: String, color: Int) {
        buttonText.text = "כפתור: $text"
        buttonText.setTextColor(color)
        speaker.say(text)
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
}
