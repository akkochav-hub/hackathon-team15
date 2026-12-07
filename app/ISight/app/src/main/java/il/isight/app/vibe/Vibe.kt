package il.isight.app.vibe

/**
 * Vibration byte, as in docs/interface.md section 4.
 *
 * 4 motors, 2 bits each: front, back, right, left. Each motor is 0 (off) to 3 (strong).
 * byte = front*64 + back*16 + right*4 + left
 *
 * Written in base 4 as 4 digits in that order: "3000" = front strong = 192.
 */
object VibeByte {
    /** Reserved for the board's own local mode. The app never sends these. */
    val RESERVED = setOf(fromCode("1111"), fromCode("2222"), fromCode("3333"))

    fun of(front: Int, back: Int, right: Int, left: Int): Int {
        for (level in listOf(front, back, right, left)) {
            require(level in 0..3) { "Motor level must be 0..3, got $level" }
        }
        return front * 64 + back * 16 + right * 4 + left
    }

    /** "0321" -> 57 */
    fun fromCode(code: String): Int {
        require(code.length == 4 && code.all { it in '0'..'3' }) { "Bad vibration code: $code" }
        return of(code[0] - '0', code[1] - '0', code[2] - '0', code[3] - '0')
    }

    /** 57 -> "0321" */
    fun toCode(byte: Int): String {
        require(byte in 0..255) { "Vibration byte must be 0..255, got $byte" }
        return "${(byte shr 6) and 3}${(byte shr 4) and 3}${(byte shr 2) and 3}${byte and 3}"
    }
}

/**
 * What each vibration state means. Draft table: docs/architecture.md, "מה כל מצב אומר".
 * [key] is the name the vision part sends to the app (the `vibe` field).
 */
enum class Vibe(val key: String, val code: String, val hebrew: String) {
    CLEAR("clear", "0000", "הכול בסדר"),
    STOP("stop", "3000", "עצור"),
    SLOW("slow", "1000", "האט"),
    TURN_RIGHT("turn_right", "0030", "פנה ימינה"),
    TURN_LEFT("turn_left", "0003", "פנה שמאלה"),
    VEER_RIGHT("veer_right", "0010", "סטה ימינה"),
    VEER_LEFT("veer_left", "0001", "סטה שמאלה"),
    BEHIND("behind", "0300", "מאחוריך");

    val byte: Int get() = VibeByte.fromCode(code)

    companion object {
        /** "stop" -> STOP, unknown -> null */
        fun fromKey(key: String?): Vibe? = entries.firstOrNull { it.key == key }
    }
}
