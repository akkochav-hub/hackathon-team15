package il.isight.app.cane

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import il.isight.app.vibe.VibeByte
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * One answer from the interface board, as in docs/interface.md (version 3.2):
 * {"valid":true,"distance_cm":120.5,"button_pressed":false,"sos_state":false,"fall_state":false}
 */
data class CaneReading(
    /** false = the distance sensor gave no measurement this time. */
    val valid: Boolean,
    /** Distance to the obstacle in cm, or null when there is no valid measurement. */
    val distanceCm: Float?,
    /**
     * The button. Not yet known if this is "held now" or "pressed since the last request".
     * AlertManager reacts only to a change from false to true, so both work.
     */
    val buttonPressed: Boolean,
    /** SOS is active. */
    val sos: Boolean,
    /** A fall was detected. */
    val fall: Boolean,
)

/**
 * Talks to the interface board (ESP32-C3), as in docs/interface.md section 1:
 * about 10 times a second, GET <baseUrl>/sync?motor_state=<vibration byte>,
 * and the board answers with distance, button, SOS and fall.
 * If the app stops calling, the board vibrates 3 times and goes to its backup mode.
 *
 * Self-contained (depends only on VibeByte), so it can be copied to another app as is.
 * Runs on its own background thread. The listener is always called on the main (screen) thread.
 */
class CaneClient(private val listener: Listener) {

    interface Listener {
        fun onReading(reading: CaneReading)
        fun onError(message: String)
    }

    /** The board address, e.g. http://192.168.157.153. An address without http:// gets it added. */
    @Volatile
    var baseUrl: String = DEFAULT_URL
        set(value) {
            field = normalize(value)
        }

    /** The vibration byte sent with every request. Change it any time; it goes out with the next request. */
    @Volatile
    var vibration: Int = 0
        set(value) {
            require(value in 0..255) { "Vibration byte must be 0..255, got $value" }
            require(value !in VibeByte.RESERVED) { "${VibeByte.toCode(value)} is reserved for the board's local mode" }
            field = value
        }

    val isRunning: Boolean get() = running

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "CaneClient").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        while (running) {
            val startedAt = SystemClock.elapsedRealtime()
            try {
                val reading = request()
                main.post { if (running) listener.onReading(reading) }
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                main.post { if (running) listener.onError(message) }
            }
            val wait = PERIOD_MS - (SystemClock.elapsedRealtime() - startedAt)
            if (wait > 0) {
                try {
                    Thread.sleep(wait)
                } catch (e: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun request(): CaneReading {
        val url = URL("${baseUrl.trimEnd('/')}/sync?motor_state=$vibration")
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.useCaches = false
        try {
            val code = connection.responseCode
            if (code != 200) throw IOException("HTTP $code")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return parse(body)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** The board address in the electrical team's tester (tools/board_tester/phone_sim.py). Not checked on the demo network. */
        const val DEFAULT_URL = "http://192.168.157.153"
        /** About 10 requests a second, as in the board tester. */
        const val PERIOD_MS = 100L
        const val TIMEOUT_MS = 500

        fun normalize(address: String): String {
            val trimmed = address.trim()
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
        }

        fun parse(body: String): CaneReading {
            val json = JSONObject(body)
            val distance = if (json.has("distance_cm") && !json.isNull("distance_cm")) {
                json.getDouble("distance_cm").toFloat()
            } else {
                null
            }
            // A negative distance (the tester shows -1 as TIMEOUT) is not a measurement.
            val valid = json.optBoolean("valid", false) && distance != null && distance >= 0f
            return CaneReading(
                valid = valid,
                distanceCm = if (valid) distance else null,
                buttonPressed = json.optBoolean("button_pressed", false),
                sos = json.optBoolean("sos_state", false),
                fall = json.optBoolean("fall_state", false),
            )
        }
    }
}
