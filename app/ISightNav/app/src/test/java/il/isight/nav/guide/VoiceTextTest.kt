package il.isight.nav.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Spoken answers, Hebrew sentences and the polyline decoder. */
class VoiceTextTest {

    @Test
    fun yesAndNo() {
        assertEquals(Answers.YesNo.YES, Answers.yesNo(listOf("כן")))
        assertEquals(Answers.YesNo.YES, Answers.yesNo(listOf("כן, נכון.")))
        assertEquals(Answers.YesNo.YES, Answers.yesNo(listOf("וכן")))
        assertEquals(Answers.YesNo.NO, Answers.yesNo(listOf("לא")))
        assertEquals(Answers.YesNo.NO, Answers.yesNo(listOf("לא נכון")))
        assertEquals(Answers.YesNo.UNKNOWN, Answers.yesNo(listOf("אולי")))
        // The second guess of the recognizer counts too.
        assertEquals(Answers.YesNo.YES, Answers.yesNo(listOf("קן", "כן")))
    }

    @Test
    fun walkOrBus() {
        assertEquals(false, Answers.wantsBus(listOf("ברגל")))
        assertEquals(true, Answers.wantsBus(listOf("באוטובוס")))
        assertEquals(true, Answers.wantsBus(listOf("בתחבורה ציבורית")))
        assertEquals(false, Answers.wantsBus(listOf("אני רוצה ללכת")))
        assertNull(Answers.wantsBus(listOf("לא יודע")))
    }

    @Test
    fun sentences() {
        assertEquals("25 מטר", Texts.spokenDistance(27.0))
        assertEquals("5 מטר", Texts.spokenDistance(2.0))
        assertEquals("120 מטר", Texts.spokenDistance(123.0))
        assertEquals("400 מטר", Texts.spokenDistance(380.0))
        assertEquals("1.3 קילומטר", Texts.spokenDistance(1260.0))
        assertEquals("2 קילומטר", Texts.spokenDistance(2010.0))
        assertEquals(
            "שמעתי: שמאי 10 ירושלים. זה 900 מטר הליכה ממך. נכון? אמור כן, או לא.",
            Texts.confirm("שמאי 10 ירושלים", 905.0),
        )
        assertEquals("באוטובוס: 25 דקות. יוצאים לדרך.", Texts.summary(true, "25 דקות"))
        assertEquals("יש ללכת ברחוב יפו", Texts.stripCardinal("יש ללכת צפונה ברחוב יפו"))
        assertEquals("לכיוון צפון תלפיות", Texts.stripCardinal("צפון-מערבה לכיוון צפון תלפיות"))
        assertEquals(
            "הגעת לתחנה יפו. חכה לאוטובוס קו 18 לכיוון הר הצופים, שיוצא בשעה 14:05.",
            Texts.atStation("יפו", "אוטובוס", "18", "הר הצופים", "14:05"),
        )
    }

    @Test
    fun polyline() {
        // Google's documented example.
        val points = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].lat, 1e-6)
        assertEquals(-120.2, points[0].lng, 1e-6)
        assertEquals(40.7, points[1].lat, 1e-6)
        assertEquals(-120.95, points[1].lng, 1e-6)
        assertEquals(43.252, points[2].lat, 1e-6)
        assertEquals(-126.453, points[2].lng, 1e-6)
    }
}
