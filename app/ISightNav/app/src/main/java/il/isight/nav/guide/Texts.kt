package il.isight.nav.guide

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Everything the app says, in Hebrew, in one place: fix the wording here only.
 * No Android code here, so it can be unit-tested.
 */
object Texts {

    // ---------- Distances, rounded the way a person would say them ----------

    fun spokenDistance(meters: Double): String {
        val m = max(0.0, meters)
        if (m >= 1000) {
            val km = (m / 100).roundToInt() / 10.0
            val text = if (km % 1.0 == 0.0) km.toInt().toString() else km.toString()
            return "$text קילומטר"
        }
        val unit = if (m < 50) 5 else if (m < 200) 10 else 50
        return "${max(unit, (m / unit).roundToInt() * unit)} מטר"
    }

    private fun turnText(turn: Turn): String = when (turn) {
        Turn.STRAIGHT, Turn.DEPART -> "המשך ישר"
        Turn.LEFT -> "פנה שמאלה"
        Turn.RIGHT -> "פנה ימינה"
        Turn.SLIGHT_LEFT -> "פנה קלות שמאלה"
        Turn.SLIGHT_RIGHT -> "פנה קלות ימינה"
        Turn.SHARP_LEFT -> "פנה חדות שמאלה"
        Turn.SHARP_RIGHT -> "פנה חדות ימינה"
        Turn.UTURN -> "הסתובב לאחור"
        Turn.FORK_LEFT -> "בפיצול, קח שמאלה"
        Turn.FORK_RIGHT -> "בפיצול, קח ימינה"
        Turn.ROUNDABOUT_LEFT -> "בכיכר, פנה שמאלה"
        Turn.ROUNDABOUT_RIGHT -> "בכיכר, פנה ימינה"
    }

    /** What comes at the end of the current stretch. */
    fun actionText(action: Action): String = when (action) {
        is Action.Arrive -> "תגיע ליעד"
        is Action.Station -> "תגיע לתחנה ${action.name}"
        is Action.TurnAt -> turnText(action.turn)
    }

    /** One step of the route, for the help screen. */
    fun stepLine(step: Step, then: Action): String = when (step) {
        is Step.Walk -> "הליכה ${spokenDistance(step.length)}, ואז: ${actionText(then)}."
        is Step.Ride -> {
            val t = step.transit
            var text = "${t.vehicle} קו ${t.line}"
            if (t.headsign.isNotBlank()) text += " לכיוון ${t.headsign}"
            "$text, מתחנת ${t.from.name} עד תחנת ${t.to.name}."
        }
    }

    // ---------- The search dialog ----------

    const val WHERE_TO = "לאן ללכת? אמור את הכתובת אחרי הצפצוף."
    const val WHERE_TO_AGAIN = "בסדר. לאן ללכת?"
    const val SEARCHING = "רגע, מחפש."
    const val DIDNT_HEAR = "לא שמעתי."
    const val GIVE_UP = "לא שמעתי. לחץ על חיפוש כדי לנסות שוב."
    const val SAY_YES_OR_NO = "אמור כן, או לא."
    const val WALK_OR_BUS = "ברגל, או באוטובוס?"
    const val SAY_WALK_OR_BUS = "אמור ברגל, או באוטובוס."
    const val NO_BUS_ROUTE = "לא נמצא מסלול באוטובוס. ללכת ברגל? אמור כן, או לא."
    const val CONTROLS_HINT = "החצי העליון של המסך חוזר על ההנחיה. החצי התחתון עוצר את הניווט. " +
        "ובפינה הימנית למעלה יש כפתור עזרה, בשביל אדם רואה שעוזר לך."
    const val HELP_OPENED = "מסך העזרה פתוח. הראה את הטלפון לאדם שעוזר לך."
    const val CONFIRM_STOP = "לעצור את הניווט ולחזור למסך הראשי? אמור כן, או לא."
    const val CONTINUING = "ממשיכים בניווט."
    const val NO_LOCATION = "עדיין לא מצאתי את המיקום שלך. צא לאוויר הפתוח, ונסה שוב."
    const val MISSING_KEY = "חסר באפליקציה מפתח של גוגל מפות."
    const val KEY_REJECTED = "גוגל דחה את המפתח של האפליקציה. צריך לבדוק את הגדרות המפתח."
    const val NETWORK = "אין חיבור לאינטרנט, או שגוגל לא עונה. נסה שוב."
    const val PERMISSIONS = "האפליקציה צריכה מיקרופון ומיקום. אשר את הבקשות שעל המסך."
    const val MIC_UNAVAILABLE = "זיהוי הדיבור לא זמין בטלפון. צריך להתקין את האפליקציה של גוגל."
    const val CANCELLED = "בוטל."
    const val READY = "לחץ על חיפוש, ואמור לאן ללכת."

    fun notFound(heard: String) = "לא מצאתי את הכתובת $heard. נסה שוב, אפשר גם עם שם העיר."

    fun confirm(heard: String, walkMeters: Double) =
        "שמעתי: $heard. זה ${spokenDistance(walkMeters)} הליכה ממך. נכון? אמור כן, או לא."

    fun summary(bus: Boolean, duration: String?): String {
        val how = if (bus) "באוטובוס" else "ברגל"
        return if (duration.isNullOrBlank()) "$how. יוצאים לדרך." else "$how: $duration. יוצאים לדרך."
    }

    // ---------- Live guidance ----------

    const val STARTED = "יוצאים לדרך."
    const val STOPPED = "הניווט הופסק."
    const val START_WALKING = "התחל ללכת, ואגיד לך אם זה הכיוון הנכון."
    const val RIGHT_DIRECTION = "מצוין, אתה בכיוון הנכון."
    const val WRONG_WAY = "אתה הולך בכיוון ההפוך. הסתובב לאחור."
    const val OFF_ROUTE = "יצאת מהמסלול. מחשב מסלול חדש."
    const val REROUTE_FAILED = "לא הצלחתי לחשב מסלול חדש. אנסה שוב בעוד רגע."
    const val ARRIVED = "הגעת ליעד."
    const val ON_BOARD = "נסיעה טובה. אגיד לך מתי לרדת."

    /** Where the path is compared with where the user faces. */
    fun orientation(kind: Turn, clock: Int): String {
        if (kind == Turn.STRAIGHT) return "הדרך שלך ישר לפניך."
        if (kind == Turn.UTURN) return "הדרך שלך מאחוריך. הסתובב לאחור."
        val right = kind.side == Side.RIGHT
        val slight = kind == Turn.SLIGHT_LEFT || kind == Turn.SLIGHT_RIGHT
        return if (slight) {
            "הדרך שלך קצת ${if (right) "ימינה" else "שמאלה"}, בכיוון שעה $clock."
        } else {
            "הדרך שלך ${if (right) "מימינך" else "משמאלך"}, בכיוון שעה $clock. הסתובב ${if (right) "ימינה" else "שמאלה"}."
        }
    }

    fun slightlyOff(side: Side) = "הדרך קצת ${if (side == Side.RIGHT) "ימינה" else "שמאלה"} ממך."
    fun continueFor(meters: Double, action: String) = "המשך ישר ${spokenDistance(meters)}, ואז $action."
    fun stillStraight(meters: Double) = "ממשיכים ישר, עוד ${spokenDistance(meters)}."
    fun soon(meters: Double, action: String) = "בעוד ${spokenDistance(meters)}, $action."
    fun turnNow(turn: Turn) = "${turnText(turn)} עכשיו."

    fun atStation(from: String, vehicle: String, line: String, headsign: String, time: String?): String {
        var text = "הגעת לתחנה $from. חכה ל$vehicle קו $line"
        if (headsign.isNotBlank()) text += " לכיוון $headsign"
        if (!time.isNullOrBlank()) text += ", שיוצא בשעה $time"
        return "$text."
    }

    fun prepareToAlight(stop: String) = "התחנה שלך מתקרבת: $stop. לחץ על כפתור העצירה."
    fun alightNow(stop: String) = "רד עכשיו, בתחנה $stop."
    fun rideRemaining(stop: String, meters: Double) =
        "הישאר באוטובוס. התחנה שלך היא $stop, עוד ${spokenDistance(meters)}."

    // Google's own text sometimes says "go north": a blind walker can't use that.
    private val CARDINAL = Regex("\\s*(צפון[- ]מזרחה|צפון[- ]מערבה|דרום[- ]מזרחה|דרום[- ]מערבה|צפונה|דרומה|מזרחה|מערבה)")

    fun stripCardinal(text: String) = text.replace(CARDINAL, "").replace(Regex("\\s{2,}"), " ").trim()
}
