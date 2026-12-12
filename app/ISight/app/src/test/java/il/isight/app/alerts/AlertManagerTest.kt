package il.isight.app.alerts

import il.isight.app.alerts.AlertManager.Companion.SAY_CLEAR
import il.isight.app.alerts.AlertManager.Companion.SAY_FALL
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
    /** cm = null means no valid measurement (valid = false). */
    private fun cane(cm: Int?, button: Boolean = false, sos: Boolean = false, fall: Boolean = false, now: Long) =
        m.onCane(CaneReading(cm != null, cm?.toFloat(), button, sos, fall), now)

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
        val d = cane(50, sos = true, now = 200)
        assertTrue(d.sos)
        assertEquals(SAY_SOS, d.say)
        assertEquals(STOP_VIBE, d.vibration)
    }

    @Test
    fun shortPressRepeatsCurrentMessage() {
        assertEquals(SAY_CLEAR, cane(null, button = true, now = 0).say)
        cane(70, now = 200)
        assertEquals(SAY_STOP, cane(70, button = true, now = 400).say)
    }

    @Test
    fun invalidMeasurementIsQuietAndStill() {
        cane(50, now = 0)
        val d = m.onCane(CaneReading(false, 50f, false, false, false), now = 200)
        assertEquals(0, d.vibration)
        assertNull(d.say)
    }

    @Test
    fun heldButtonRepeatsOnlyOnce() {
        cane(70, now = 0)
        assertEquals(SAY_STOP, cane(70, button = true, now = 5000).say)
        assertNull(cane(70, button = true, now = 5100).say)
        cane(70, now = 5200)
        assertEquals(SAY_STOP, cane(70, button = true, now = 5300).say)
    }

    @Test
    fun sosStaysOnSaidOnce() {
        assertTrue(cane(null, sos = true, now = 0).sos)
        val still = cane(null, sos = true, now = 100)
        assertFalse(still.sos)
        assertNull(still.say)
        cane(null, now = 200)
        assertTrue(cane(null, sos = true, now = 5000).sos)
    }

    @Test
    fun fallIsShownAndSaid() {
        cane(50, now = 0)
        val d = cane(50, fall = true, now = 200)
        assertTrue(d.fall)
        assertEquals(SAY_FALL, d.say)
        assertEquals(STOP_VIBE, d.vibration)
        assertFalse(cane(50, fall = true, now = 300).fall)
    }

    @Test
    fun sosWinsOverFallAtTheSameTime() {
        val d = cane(null, sos = true, fall = true, now = 0)
        assertEquals(SAY_SOS, d.say)
        assertTrue(d.sos)
        assertTrue(d.fall)
    }
}
