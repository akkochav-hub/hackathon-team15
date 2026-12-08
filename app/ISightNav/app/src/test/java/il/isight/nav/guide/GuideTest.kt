package il.isight.nav.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min

/** Simulated walks through the guide (same scenarios as tools/nav_prototype/test-guidance.mjs). */
class GuideTest {

    private val origin = LatLng(31.77, 35.2)

    /** A point [north] / [east] meters away from the origin. */
    private fun at(north: Double, east: Double) = LatLng(
        origin.lat + north / 111_320,
        origin.lng + east / (111_320 * cos(Math.toRadians(origin.lat))),
    )

    /** One GPS fix every [stepM] meters along the points. */
    private fun walk(
        points: List<LatLng>,
        stepM: Double = 4.0,
        speed: Double = 1.4,
        gpsHeading: Boolean = true,
        startTime: Long = 0,
    ): List<Fix> {
        val fixes = ArrayList<Fix>()
        var t = startTime
        for (k in 1 until points.size) {
            val a = points[k - 1]
            val b = points[k]
            val len = Geo.distance(a, b)
            val head = Geo.bearing(a, b)
            var d = stepM
            while (d < len + stepM) {
                val p = Geo.pointAlong(listOf(a, b), min(d, len))
                t += (stepM / speed * 1000).toLong()
                fixes.add(Fix(p.lat, p.lng, accuracy = 5.0, heading = if (gpsHeading) head else null, speed = speed, time = t))
                d += stepM
            }
        }
        return fixes
    }

    private fun run(guide: Guide, fixes: List<Fix>) = fixes.flatMap { guide.update(it) }
    private fun said(events: List<GuideEvent>) = events.map { it.say }
    private fun fixAt(p: LatLng) = Fix(p.lat, p.lng, accuracy = 5.0)

    private val s = at(0.0, 0.0)
    private val m = at(60.0, 0.0)
    private val a = at(120.0, 0.0)
    private val b = at(120.0, 90.0)

    // 120 m ahead (in two parts with another street name), then right for 90 m.
    private val lSteps = Steps.normalize(
        listOf(
            RawStep(listOf(s, m), "DEPART", null),
            RawStep(listOf(m, a), "NAME_CHANGE", null),
            RawStep(listOf(a, b), "TURN_RIGHT", null),
        ),
    )

    @Test
    fun helpScreenProgress() {
        val g = Guide(lSteps)
        g.start(fixAt(s), 0.0)
        assertEquals(listOf("הליכה 120 מטר, ואז: פנה ימינה.", "הליכה 90 מטר, ואז: תגיע ליעד."), g.stepLines())
        val p0 = g.progress(fixAt(s))
        assertEquals(0, p0.step)
        assertEquals(2, p0.stepCount)
        assertEquals(210.0, p0.totalMeters, 1.0)
        assertEquals(0.0, p0.doneMeters, 1.0)
        assertTrue(g.instruction(fixAt(s)).startsWith("המשך ישר 120 מטר"))

        // Walk to the corner and 30 m after the turn.
        run(g, walk(listOf(s, a, at(120.0, 30.0))))
        val p1 = g.progress(fixAt(at(120.0, 30.0)))
        assertEquals(1, p1.step)
        assertEquals(150.0, p1.doneMeters, 5.0)
        assertFalse(g.done)
    }

    @Test
    fun geometry() {
        assertTrue(abs(Geo.distance(at(0.0, 0.0), at(100.0, 0.0)) - 100) < 0.5)
        assertTrue(abs(Geo.bearing(at(0.0, 0.0), at(100.0, 0.0))) < 0.5)
        assertTrue(abs(Geo.bearing(at(0.0, 0.0), at(0.0, 100.0)) - 90) < 0.5)
        assertEquals(90.0, Geo.angleDiff(90.0, 0.0), 1e-9)
        assertEquals(-90.0, Geo.angleDiff(0.0, 90.0), 1e-9)
        assertEquals(-20.0, Geo.angleDiff(350.0, 10.0), 1e-9)
        assertEquals(Turn.RIGHT, Geo.classifyTurn(90.0))
        assertEquals(Turn.SLIGHT_LEFT, Geo.classifyTurn(-40.0))
        assertEquals(Turn.UTURN, Geo.classifyTurn(175.0))
        assertEquals(3, Geo.clockOf(90.0))
        assertEquals(9, Geo.clockOf(-90.0))
        assertEquals(12, Geo.clockOf(0.0))
    }

    @Test
    fun normalizeMergesStraightAndFindsTurnsFromShape() {
        assertEquals(2, lSteps.size)
        assertEquals(Turn.RIGHT, (lSteps[1] as Step.Walk).turn)
        assertTrue(abs(lSteps[0].length - 120) < 1)
        val noManeuver = Steps.normalize(
            listOf(RawStep(listOf(s, a), null, null), RawStep(listOf(a, at(120.0, -50.0)), null, null)),
        )
        assertEquals(Turn.LEFT, (noManeuver[1] as Step.Walk).turn)
    }

    @Test
    fun facingEastIsToldToTurnLeftThenGuidedToTheEnd() {
        val guide = Guide(lSteps)
        val start = said(guide.start(fixAt(s), 90.0))
        assertEquals("יוצאים לדרך.", start[0])
        assertEquals("הדרך שלך משמאלך, בכיוון שעה 9. הסתובב שמאלה.", start[1])
        assertEquals("המשך ישר 120 מטר, ואז פנה ימינה.", start[2])

        val events = run(guide, walk(listOf(s, a, b)))
        assertEquals(
            listOf(
                "בעוד 30 מטר, פנה ימינה.",
                "פנה ימינה עכשיו.",
                "המשך ישר 90 מטר, ואז תגיע ליעד.",
                "בעוד 30 מטר, תגיע ליעד.",
                "הגעת ליעד.",
            ),
            said(events),
        )
        assertTrue(said(events).none { Regex("צפון|דרום|מזרח|מערב").containsMatchIn(it) })
        val turnNow = events.first { it.say == "פנה ימינה עכשיו." }
        assertEquals(Vibration(Side.RIGHT, Pattern.DOUBLE), turnNow.vibrate)
        assertTrue(turnNow.urgent)
        assertEquals(Vibration(null, Pattern.TRIPLE), events.last().vibrate)
        assertTrue(events.last().done)
        assertTrue(guide.done)
    }

    @Test
    fun withoutCompassCheckedAfterAFewSteps() {
        val guide = Guide(lSteps)
        assertEquals("התחל ללכת, ואגיד לך אם זה הכיוון הנכון.", said(guide.start(fixAt(s), null))[1])
        val lines = said(run(guide, walk(listOf(s, at(20.0, 0.0)), gpsHeading = false)))
        assertEquals(listOf("מצוין, אתה בכיוון הנכון."), lines)
    }

    @Test
    fun wrongWayIsNoticed() {
        val guide = Guide(lSteps)
        guide.start(fixAt(m), 0.0)
        val lines = said(run(guide, walk(listOf(m, at(30.0, 0.0)))))
        assertTrue(lines.toString(), "אתה הולך בכיוון ההפוך. הסתובב לאחור." in lines)
    }

    @Test
    fun offRouteAsksForOneNewRoute() {
        val guide = Guide(lSteps)
        guide.start(fixAt(m), 0.0)
        val events = run(guide, walk(listOf(m, at(60.0, 60.0))))
        val reroutes = events.filter { it.reroute }
        assertEquals(1, reroutes.size)
        assertEquals("יצאת מהמסלול. מחשב מסלול חדש.", reroutes[0].say)
    }

    @Test
    fun startingInsideABuildingIsNotOffRoute() {
        val guide = Guide(lSteps)
        val inside = at(10.0, -35.0)
        guide.start(fixAt(inside), 0.0)
        val events = run(guide, walk(listOf(inside, at(10.0, 0.0), a)))
        assertFalse(events.any { it.reroute })
    }

    @Test
    fun longStretchIsReassuring() {
        val long = Steps.normalize(listOf(RawStep(listOf(s, at(320.0, 0.0)), "DEPART", null)))
        val guide = Guide(long)
        guide.start(fixAt(s), 0.0)
        val lines = said(run(guide, walk(listOf(s, at(320.0, 0.0)))))
        assertEquals(listOf("ממשיכים ישר, עוד 200 מטר.", "ממשיכים ישר, עוד 100 מטר."), lines.take(2))
    }

    @Test
    fun busRideWithStopWarningAndGetOff() {
        val p = at(100.0, 0.0) // bus stop
        val q = at(100.0, 2000.0) // stop where we get off
        val d = at(160.0, 2000.0) // destination
        val bus = TransitInfo("18", "אוטובוס", "הר הצופים", null, Stop("יפו", p), Stop("האוניברסיטה", q))
        val steps = Steps.normalize(
            listOf(
                RawStep(listOf(s, p), "DEPART", null),
                RawStep(listOf(p, q), null, bus),
                RawStep(listOf(q, d), "DEPART", null),
            ),
        )
        assertEquals(listOf(Step.Walk::class, Step.Ride::class, Step.Walk::class), steps.map { it::class })

        val guide = Guide(steps)
        assertEquals("המשך ישר 100 מטר, ואז תגיע לתחנה יפו.", said(guide.start(fixAt(s), 0.0))[2])

        val waiting = (0 until 3).map { Fix(p.lat, p.lng, accuracy = 5.0, speed = 0.0, time = 1_000_000L + it * 1000) }
        val events = run(guide, walk(listOf(s, p))) +
            run(guide, waiting) +
            run(guide, walk(listOf(p, q), stepM = 30.0, speed = 9.0, startTime = 2_000_000L)) +
            run(guide, walk(listOf(q, d), startTime = 3_000_000L))
        val lines = said(events)
        val expected = listOf(
            "בעוד 30 מטר, תגיע לתחנה יפו.",
            "הגעת לתחנה יפו. חכה לאוטובוס קו 18 לכיוון הר הצופים.",
            "נסיעה טובה. אגיד לך מתי לרדת.",
            "התחנה שלך מתקרבת: האוניברסיטה. לחץ על כפתור העצירה.",
            "רד עכשיו, בתחנה האוניברסיטה.",
            "התחל ללכת, ואגיד לך אם זה הכיוון הנכון.",
        )
        var from = 0
        for (line in expected) {
            val k = lines.subList(from, lines.size).indexOf(line)
            assertTrue("missing in order: $line in $lines", k >= 0)
            from += k + 1
        }
        assertFalse(events.any { it.reroute })
        assertEquals("הגעת ליעד.", lines.last())
        assertTrue(guide.done)
    }

    @Test
    fun whatNowRepeatsWithCurrentDistance() {
        val guide = Guide(lSteps)
        guide.start(fixAt(s), 0.0)
        run(guide, walk(listOf(s, at(50.0, 0.0))))
        assertEquals("המשך ישר 70 מטר, ואז פנה ימינה.", said(guide.repeat(fixAt(at(50.0, 0.0))))[0])
    }
}
