package il.isight.nav.guide

/**
 * Understands short spoken answers in Hebrew ("כן", "לא", "ברגל", "באוטובוס").
 * The speech recognizer gives several guesses; we look at all of them.
 */
object Answers {

    enum class YesNo { YES, NO, UNKNOWN }

    private val YES = setOf("כן", "נכון", "בטח", "אישור", "מאשר", "מאשרת", "בדיוק", "יאללה", "סבבה", "כמובן", "בסדר", "yes", "ken")
    private val NO = setOf("לא", "טעות", "שלילי", "no", "lo")

    private val WALK = listOf("רגל", "הליכה", "ללכת", "הולך", "הולכת", "walk")
    private val BUS = listOf("אוטובוס", "אוטבוס", "בוס", "תחבורה", "ציבורית", "bus")

    private fun words(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }

    /** "וכן" → "כן": a leading "and" is common in speech. */
    private fun bare(word: String) = if (word.length > 2 && word.startsWith("ו")) word.substring(1) else word

    fun yesNo(guesses: List<String>): YesNo {
        for (guess in guesses) {
            val ws = words(guess).map(::bare)
            // "לא נכון" means no: a "no" word wins over a "yes" word.
            if (ws.any { it in NO }) return YesNo.NO
            if (ws.any { it in YES }) return YesNo.YES
        }
        return YesNo.UNKNOWN
    }

    /** true = bus, false = walk, null = not understood. */
    fun wantsBus(guesses: List<String>): Boolean? {
        for (guess in guesses) {
            val text = guess.lowercase()
            val bus = BUS.any { text.contains(it) }
            val walk = WALK.any { text.contains(it) }
            if (bus && !walk) return true
            if (walk && !bus) return false
        }
        return null
    }
}
