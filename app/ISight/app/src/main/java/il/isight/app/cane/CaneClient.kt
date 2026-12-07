package il.isight.app.cane

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import il.isight.app.vibe.VibeByte
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One answer from the interface board. null distance = no obstacle in range. */
data class CaneReading(
    val frontCm: Int?,
    val upCm: Int?,
    /** null, "short", "long" or "sos". A press is reported once, then the board clears it. */
    val button: String?,
)

/**
 * Talks to the interface board, as in docs/interface.md section 1:
 * about 5 times a second, GET <baseUrl>/cane?v=<vibration byte>,
 * and the board answers {"front_cm":120,"up_cm":null,"button":null}.
 *
 * Runs on its own background thread. The listener is always called on the main (screen) thread.
 * If the app stops calling, the board turns the motors off by itself after 2 seconds.
 */
class CaneClient(private val listener: Listener) {

    interface Listener {
        fun onReading(reading: CaneReading)
        fun onError(message: String)
    }

    /** The board address. Real board: http://192.168.4.2. Fake board on a laptop: http://<laptop IP>:8080 */
    @Volatile
    var baseUrl: String = DEFAULT_URL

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
        val url = URL("${baseUrl.trimEnd('/')}/cane?v=$vibration")
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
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
        const val DEFAULT_URL = "http://192.168.4.2"
        const val PERIOD_MS = 200L
        const val TIMEOUT_MS = 800

        fun parse(body: String): CaneReading {
            val json = JSONObject(body)
            return CaneReading(
                frontCm = json.intOrNull("front_cm"),
                upCm = json.intOrNull("up_cm"),
                button = if (json.has("button") && !json.isNull("button")) json.getString("button") else null,
            )
        }

        private fun JSONObject.intOrNull(key: String): Int? =
            if (has(key) && !isNull(key)) getInt(key) else null
    }
}
