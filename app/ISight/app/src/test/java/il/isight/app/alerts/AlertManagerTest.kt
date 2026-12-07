package il.isight.app.alerts

import il.isight.app.alerts.AlertManager.Companion.SAY_CLEAR
import il.isight.app.alerts.AlertManager.Companion.SAY_SLOW
import il.isight.app.alerts.AlertManager.Companion.SAY_SOS
import il.isight.app.alerts.AlertManager.Companion.SAY_STOP
import il.isight.app.alerts.AlertManager.Companion.SLOW_VIBE
import il.isight.app.alerts.AlertManager.Companion.STOP_VIBE
import il.isight.app.cane.CaneReading
import il.isight.app.vibe.VibeByte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertManagerTest {

    private val m = AlertManager()
    private fun cane(cm: Int?, button: String? = null, now: Long) = m.onCane(CaneReading(cm, null, button), now)

    @Test
    fun distanceToState() {
        assertEquals(0, cane(null, now = 0).vibration)
        assertEquals(0, cane(200, now = 200).vibration)
        assertEquals(SLOW_VIBE, cane(150, now = 400).vibration)
        assertEquals(STOP_VIBE, cane(79, now = 600).vibration)
    }

    @Test
    fun speaksOnceOnEachChange() {
        assertEquals(SAY_SLOW, cane(120, now = 0).say)
        assertNull(cane(115, now = 200).say)
        val stop = cane(70, now = 400)
        assertEquals(SAY_STOP, stop.say)
        assertTrue(stop.interrupt)
        assertNull(cane(60, now = 600).say)
        val clear = cane(null, now = 800)
        assertNull(clear.say)
        assertEquals(0, clear.vibration)
    }

    @Test
    fun hysteresisOnTheBorder() {
        cane(79, now = 0)
        assertEquals(STOP_VIBE, cane(81, now = 200).vibration)
        assertEquals(STOP_VIBE, cane(94, now = 400).vibration)
        assertEquals(SLOW_VIBE, cane(95, now = 600).vibration)
        assertEquals(SLOW_VIBE, cane(160, now = 800).vibration)
        assertEquals(0, cane(166, now = 1000).vibration)
    }

    @Test
    fun sameSentenceNotRepeatedWithin4Seconds() {
        assertEquals(SAY_SLOW, cane(120, now = 0).say)
        cane(null, now = 1000)
        assertNull(cane(120, now = 2000).say)
        cane(null, now = 3000)
        assertEquals(SAY_SLOW, cane(120, now = 4500).say)
    }

    @Test
    fun moreImportantAlertWins() {
        val nav = m.post(Source.NAV, Level.NAV, VibeByte.fromCode("0030"), "פנה ימינה", now = 0, ttlMs = 2000)
        assertEquals("פנה ימינה", nav.say)
        val stop = cane(50, now = 100)
        assertEquals(STOP_VIBE, stop.vibration)
        assertEquals(SAY_STOP, stop.say)
        assertTrue(stop.interrupt)
        // The obstacle is gone, the turn is still active: its vibration comes back.
        assertEquals(VibeByte.fromCode("0030"), cane(null, now = 300).vibration)
    }

    @Test
    fun lessImportantAlertDoesNotInterrupt() {
        cane(50, now = 0)
        cane(null, now = 200)
        val nav = m.post(Source.NAV, Level.NAV, 0, "פנה ימינה", now = 300, ttlMs = 2000)
        assertFalse(nav.interrupt)
    }

    @Test
    fun alertExpires() {
        m.post(Source.VISION, Level.DROP, STOP_VIBE, "עצור. מדרגות", now = 0, ttlMs = 1500)
        assertEquals(STOP_VIBE, cane(null, now = 1000).vibration)
        assertEquals(0, cane(null, now = 1600).vibration)
    }

    @Test
    fun sosIsShownAndSaid() {
        cane(50, now = 0)
        val d = cane(50, button = "sos", now = 200)
        assertTrue(d.sos)
        assertEquals(SAY_SOS, d.say)
        assertEquals(STOP_VIBE, d.vibration)
    }

    @Test
    fun shortPressRepeatsCurrentMessage() {
        assertEquals(SAY_CLEAR, cane(null, button = "short", now = 0).say)
        cane(70, now = 200)
        assertEquals(SAY_STOP, cane(70, button = "short", now = 400).say)
    }
}
