package il.isight.app.alerts

import il.isight.app.cane.CaneReading
import il.isight.app.vibe.VibeByte

/** Priority, as in docs/architecture.md "סדר עדיפויות". Lower rank = more important. */
enum class Level(val rank: Int) { DROP(1), OBSTACLE(2), VEHICLE(3), PERSON(4), NAV(5), INFO(6) }

/** Where an alert comes from. Each source holds at most one alert at a time. */
enum class Source { CANE, VISION, NAV }

/** What the app should do now. */
data class Decision(
    /** Vibration byte for the next /sync request. */
    val vibration: Int,
    /** Text to say now, or null = stay quiet. */
    val say: String? = null,
    /** true = cut off whatever is being said; false = say it after. */
    val interrupt: Boolean = true,
    /** true = SOS became active now. */
    val sos: Boolean = false,
    /** true = a fall was detected now. */
    val fall: Boolean = false,
)

/**
 * The app's "brain": turns sensor readings (and later vision and navigation) into one
 * vibration byte and, when something changes, one sentence to say.
 *
 * Pure Kotlin, no Android, so it is checked by unit tests. Time comes in as [now] (milliseconds).
 */
class AlertManager {

    private data class Alert(val level: Level, val vibration: Int, val text: String?, val expiresAt: Long)

    private enum class Obstacle { CLEAR, SLOW, STOP }

    private val alerts = mutableMapOf<Source, Alert>()
    private var obstacle = Obstacle.CLEAR
    private var lastTopText: String? = null
    private var lastSpokenRank = Int.MAX_VALUE
    private val lastSaidAt = mutableMapOf<String, Long>()
    private var lastButton = false
    private var lastSos = false
    private var lastFall = false

    /** Call on every reading from the board. */
    fun onCane(reading: CaneReading, now: Long): Decision {
        obstacle = nextObstacle(obstacle, if (reading.valid) reading.distanceCm else null)
        when (obstacle) {
            Obstacle.CLEAR -> alerts.remove(Source.CANE)
            Obstacle.SLOW -> alerts[Source.CANE] = Alert(Level.OBSTACLE, SLOW_VIBE, SAY_SLOW, now + CANE_TTL_MS)
            Obstacle.STOP -> alerts[Source.CANE] = Alert(Level.OBSTACLE, STOP_VIBE, SAY_STOP, now + CANE_TTL_MS)
        }
        val decision = decide(now)

        // React only when a flag changes from false to true (works if the board reports a state or a press).
        val sosNow = reading.sos && !lastSos
        val fallNow = reading.fall && !lastFall
        val buttonNow = reading.buttonPressed && !lastButton
        lastSos = reading.sos
        lastFall = reading.fall
        lastButton = reading.buttonPressed

        return when {
            sosNow -> speak(decision, SAY_SOS, interrupt = true, rank = 0, now = now).copy(sos = true, fall = fallNow)
            fallNow -> speak(decision, SAY_FALL, interrupt = true, rank = 0, now = now).copy(fall = true)
            buttonNow -> speak(decision, lastTopText ?: SAY_CLEAR, interrupt = true, rank = 0, now = now)
            else -> decision
        }
    }

    /** For vision and navigation (next stages). The alert lasts [ttlMs] unless posted again. */
    fun post(source: Source, level: Level, vibration: Int, text: String?, now: Long, ttlMs: Long): Decision {
        alerts[source] = Alert(level, vibration, text, now + ttlMs)
        return decide(now)
    }

    private fun decide(now: Long): Decision {
        alerts.values.removeAll { it.expiresAt <= now }
        val top = alerts.values.minByOrNull { it.level.rank }
        val vibration = top?.vibration ?: 0
        val text = top?.text
        val changed = text != lastTopText
        lastTopText = text
        if (!changed || text == null) return Decision(vibration)
        val saidAt = lastSaidAt[text]
        if (saidAt != null && now - saidAt < REPEAT_MS) return Decision(vibration)
        val rank = top.level.rank
        return speak(Decision(vibration), text, interrupt = rank <= lastSpokenRank, rank = rank, now = now)
    }

    private fun speak(base: Decision, text: String, interrupt: Boolean, rank: Int, now: Long): Decision {
        lastSaidAt[text] = now
        lastSpokenRank = rank
        return base.copy(say = text, interrupt = interrupt)
    }

    companion object {
        /** Thresholds in cm. Starting point, to calibrate on the real cane. */
        const val STOP_CM = 80
        const val SLOW_CM = 150
        /** Margin for leaving a state, so a distance on the border does not flicker. */
        const val HYSTERESIS_CM = 15
        /** The same sentence is not said again within this time. */
        const val REPEAT_MS = 4000L
        /** A board alert disappears if no reading arrives for this long. */
        const val CANE_TTL_MS = 1000L

        val STOP_VIBE = VibeByte.fromCode("3000")
        val SLOW_VIBE = VibeByte.fromCode("2000")

        const val SAY_STOP = "עצור"
        const val SAY_SLOW = "האט"
        const val SAY_CLEAR = "הכול בסדר"
        const val SAY_SOS = "לחצן מצוקה נלחץ"
        const val SAY_FALL = "זוהתה נפילה"

        private fun nextObstacle(current: Obstacle, cm: Float?): Obstacle {
            if (cm == null) return Obstacle.CLEAR
            val stopLimit = if (current == Obstacle.STOP) STOP_CM + HYSTERESIS_CM else STOP_CM
            if (cm < stopLimit) return Obstacle.STOP
            val slowLimit = if (current != Obstacle.CLEAR) SLOW_CM + HYSTERESIS_CM else SLOW_CM
            if (cm <= slowLimit) return Obstacle.SLOW
            return Obstacle.CLEAR
        }
    }
}
