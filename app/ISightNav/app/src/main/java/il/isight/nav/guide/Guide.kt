package il.isight.nav.guide

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Live step-by-step guidance for a blind walker. Pure logic (no Android), so it is tested with
// simulated walks (GuideTest). NavService feeds it GPS fixes and turns its events into speech and vibration.
//
// - Only "left / right / straight" (plus clock directions), never north/south.
// - Warn 30 m before a turn and again at the turn ("now"), with a vibration on the right side.
// - Reassure on long straight stretches, notice a wrong direction, ask for a new route when off the path.
// - On the bus: say when the stop is near (press the stop button) and when to get off.

/** One GPS reading. heading/speed come from the GPS and are null when standing still. */
data class Fix(
    val lat: Double,
    val lng: Double,
    val accuracy: Double? = null,
    val heading: Double? = null,
    val speed: Double? = null,
    val time: Long = 0,
) {
    val point get() = LatLng(lat, lng)
}

data class Stop(val name: String, val location: LatLng)

data class TransitInfo(
    val line: String,
    val vehicle: String,
    val headsign: String,
    /** Already formatted for speech, e.g. "14:05", or null. */
    val departureTime: String?,
    val from: Stop,
    val to: Stop,
)

sealed class Step {
    abstract val path: List<LatLng>
    val length: Double by lazy { Geo.pathLength(path) }

    /** [turn] is what to do at the START of this stretch. */
    data class Walk(override val path: List<LatLng>, val turn: Turn) : Step()
    data class Ride(override val path: List<LatLng>, val transit: TransitInfo) : Step()
}

sealed class Action {
    object Arrive : Action()
    data class Station(val name: String) : Action()
    data class TurnAt(val turn: Turn) : Action()
}

enum class Pattern { SHORT, DOUBLE, TRIPLE }

/** side = null means all motors. */
data class Vibration(val side: Side?, val pattern: Pattern)

data class GuideEvent(
    val say: String,
    val urgent: Boolean = false,
    val vibrate: Vibration? = null,
    val reroute: Boolean = false,
    val done: Boolean = false,
)

/** Raw step from the route (Google's maneuver name may be null), before cleaning up. */
/** How far along the route the user is (for the help screen). */
data class Progress(
    val step: Int, // index of the current step (= stepCount once arrived)
    val stepCount: Int,
    val doneMeters: Double,
    val totalMeters: Double,
)

data class RawStep(val path: List<LatLng>, val maneuver: String?, val transit: TransitInfo?)

object Steps {
    private val MANEUVERS = mapOf(
        "TURN_LEFT" to Turn.LEFT, "TURN_RIGHT" to Turn.RIGHT,
        "TURN_SLIGHT_LEFT" to Turn.SLIGHT_LEFT, "TURN_SLIGHT_RIGHT" to Turn.SLIGHT_RIGHT,
        "TURN_SHARP_LEFT" to Turn.SHARP_LEFT, "TURN_SHARP_RIGHT" to Turn.SHARP_RIGHT,
        "UTURN_LEFT" to Turn.UTURN, "UTURN_RIGHT" to Turn.UTURN,
        "FORK_LEFT" to Turn.FORK_LEFT, "FORK_RIGHT" to Turn.FORK_RIGHT,
        "RAMP_LEFT" to Turn.SLIGHT_LEFT, "RAMP_RIGHT" to Turn.SLIGHT_RIGHT,
        "ROUNDABOUT_LEFT" to Turn.ROUNDABOUT_LEFT, "ROUNDABOUT_RIGHT" to Turn.ROUNDABOUT_RIGHT,
        "STRAIGHT" to Turn.STRAIGHT, "NAME_CHANGE" to Turn.STRAIGHT, "MERGE" to Turn.STRAIGHT,
        "DEPART" to Turn.DEPART,
    )

    fun turnFromManeuver(maneuver: String?): Turn? = MANEUVERS[maneuver]

    /** When Google gives no maneuver, work out the turn from the shape of the path. */
    private fun turnFromGeometry(prev: List<LatLng>, path: List<LatLng>): Turn {
        val inFrom = Geo.pointAlong(prev, Geo.pathLength(prev) - 10)
        val inBearing = Geo.bearing(inFrom, prev.last())
        val outBearing = Geo.bearing(path.first(), Geo.pointAlong(path, 10.0))
        return Geo.classifyTurn(Geo.angleDiff(outBearing, inBearing))
    }

    /** "Continue straight" stretches are merged, so every step ends with something to do. */
    fun normalize(raw: List<RawStep>): List<Step> {
        val steps = ArrayList<Step>()
        for (s in raw) {
            if (s.path.size < 2) continue
            if (s.transit != null) {
                steps.add(Step.Ride(s.path, s.transit))
                continue
            }
            val prev = steps.lastOrNull()
            var turn = turnFromManeuver(s.maneuver)
            if (prev is Step.Walk) {
                if (turn == null || turn == Turn.DEPART) turn = turnFromGeometry(prev.path, s.path)
                if (turn == Turn.STRAIGHT) {
                    steps[steps.size - 1] = Step.Walk(prev.path + s.path.drop(1), prev.turn)
                    continue
                }
            } else {
                turn = Turn.DEPART // first step, or first step after the bus
            }
            steps.add(Step.Walk(s.path, turn))
        }
        return steps
    }
}

class Guide(private val steps: List<Step>) {

    companion object {
        const val SOON_M = 30.0 // "in 30 meters, turn left"
        val MILESTONES = listOf(200.0, 100.0) // "still straight, 100 meters to go" on long stretches
        const val OFF_ROUTE_FIXES = 3 // GPS fixes in a row off the path before asking for a new route
        const val REROUTE_GAP_MS = 20_000L
        const val WRONG_WAY_GAP_MS = 15_000L
        const val BOARD_SPEED = 3.0 // m/s: faster than walking means we're on the bus
        const val LEFT_STOP_M = 150.0 // this far from the departure stop: the bus has left
        const val PREPARE_M = 500.0 // warn before the stop
        const val ALIGHT_M = 80.0 // get off now
    }

    private var i = 0
    var done = steps.isEmpty()
        private set
    private var lastPos: Fix? = null
    private var course: Double? = null // direction the user is actually walking (from GPS)
    private var needsHeadingCheck = false
    private var reachedPath = false // until the user first reaches the path (leaving a building, getting off a bus)
    private var offCount = 0
    private var wrongCount = 0
    private var lastRerouteAt = Long.MIN_VALUE / 2
    private var lastWrongAt = Long.MIN_VALUE / 2

    private var soonSaid = false
    private val milestonesSaid = HashSet<Double>()
    private var boarded = false
    private var prepareSaid = false

    private val step get() = steps.getOrNull(i)

    init {
        resetStepFlags()
    }

    private fun resetStepFlags() {
        val length = step?.length ?: 0.0
        soonSaid = false
        milestonesSaid.clear()
        // Milestones longer than the stretch itself would be said right after the first instruction.
        milestonesSaid.addAll(MILESTONES.filter { it >= length - 40 })
        boarded = false
        prepareSaid = false
    }

    private fun nextAction(): Action = actionAfter(i)

    /** What comes at the end of step [k]. */
    private fun actionAfter(k: Int): Action {
        val next = steps.getOrNull(k + 1) ?: return Action.Arrive
        return when (next) {
            is Step.Ride -> Action.Station(next.transit.from.name)
            is Step.Walk -> Action.TurnAt(next.turn)
        }
    }

    // ---------- For the help screen (a sighted person helping the user) ----------

    /** The whole route, in order. */
    val route: List<Step> get() = steps

    /** How far along the route [fix] is. */
    fun progress(fix: Fix?): Progress {
        val total = steps.sumOf { it.length }
        if (done) return Progress(steps.size, steps.size, total, total)
        val before = steps.take(i).sumOf { it.length }
        val s = step
        val along = if (s != null && fix != null) Geo.nearestOnPath(fix.point, s.path).along else 0.0
        return Progress(i, steps.size, min(total, before + along), total)
    }

    /** One line per step of the route. */
    fun stepLines(): List<String> = steps.indices.map { k -> Texts.stepLine(steps[k], actionAfter(k)) }

    /** What the user must do now, as the voice says it. */
    fun instruction(fix: Fix?): String = when {
        done -> Texts.ARRIVED
        fix == null -> Texts.stepLine(step!!, nextAction())
        else -> repeat(fix).joinToString(" ") { it.say }
    }

    private fun walkInstruction(fix: Fix): String {
        val s = step!!
        val near = Geo.nearestOnPath(fix.point, s.path)
        val remaining = max(0.0, s.length - near.along)
        return Texts.continueFor(remaining, Texts.actionText(nextAction()))
    }

    private fun stationEvent(urgent: Boolean = false): GuideEvent {
        val t = (step as Step.Ride).transit
        return GuideEvent(
            Texts.atStation(t.from.name, t.vehicle, t.line, t.headsign, t.departureTime),
            urgent = urgent,
            vibrate = Vibration(null, Pattern.SHORT),
        )
    }

    private fun advance(fix: Fix) {
        i += 1
        course = null
        lastPos = fix
        reachedPath = false
        offCount = 0
        wrongCount = 0
        resetStepFlags()
    }

    /**
     * First announcements when navigation starts.
     * @param heading compass direction the user faces (degrees), or null if unknown.
     */
    fun start(fix: Fix, heading: Double?): List<GuideEvent> {
        if (done) return listOf(GuideEvent(Texts.ARRIVED, done = true))
        val events = mutableListOf(GuideEvent(Texts.STARTED))
        val s = step!!
        if (s is Step.Ride) return events + stationEvent()

        if (heading != null) {
            val ahead = Geo.pointAlong(s.path, Geo.nearestOnPath(fix.point, s.path).along + 15)
            val delta = Geo.angleDiff(Geo.bearing(fix.point, ahead), heading)
            val kind = Geo.classifyTurn(delta)
            events.add(GuideEvent(Texts.orientation(kind, Geo.clockOf(delta)), vibrate = Vibration(kind.side, Pattern.SHORT)))
        } else {
            events.add(GuideEvent(Texts.START_WALKING))
            needsHeadingCheck = true
        }
        events.add(GuideEvent(walkInstruction(fix)))
        return events
    }

    /** "What now?": the current instruction with the up-to-date distance. */
    fun repeat(fix: Fix): List<GuideEvent> {
        if (done) return listOf(GuideEvent(Texts.ARRIVED))
        val s = step!!
        if (s is Step.Ride) {
            val t = s.transit
            val riding = boarded || Geo.distance(fix.point, t.from.location) > LEFT_STOP_M
            return listOf(
                if (riding) GuideEvent(Texts.rideRemaining(t.to.name, Geo.distance(fix.point, t.to.location)))
                else stationEvent(),
            )
        }
        return listOf(GuideEvent(walkInstruction(fix)))
    }

    /** Feed one GPS fix. */
    fun update(fix: Fix): List<GuideEvent> {
        if (done) return emptyList()
        updateCourse(fix)
        return if (step is Step.Ride) updateRide(fix) else updateWalk(fix)
    }

    private fun updateCourse(fix: Fix) {
        val gpsHeading = fix.heading != null && !fix.heading.isNaN() && (fix.speed ?: 0.0) > 0.5
        if (gpsHeading) {
            course = fix.heading
            lastPos = fix
            return
        }
        val last = lastPos
        if (last == null) {
            lastPos = fix
            return
        }
        // Small GPS jumps while standing still must not count as walking.
        if (Geo.distance(last.point, fix.point) >= max(6.0, (fix.accuracy ?: 10.0) * 0.8)) {
            course = Geo.bearing(last.point, fix.point)
            lastPos = fix
        }
    }

    private fun updateWalk(fix: Fix): List<GuideEvent> {
        val events = mutableListOf<GuideEvent>()
        val s = step as Step.Walk
        val near = Geo.nearestOnPath(fix.point, s.path)
        val toEnd = Geo.distance(fix.point, s.path.last())
        val remaining = max(0.0, s.length - near.along)

        // Off the path?
        val tolerance = min(50.0, max(25.0, (fix.accuracy ?: 20.0) * 1.5))
        if (near.dist > tolerance) {
            val next = steps.getOrNull(i + 1)
            if (next is Step.Walk && toEnd < 40 && Geo.nearestOnPath(fix.point, next.path).dist <= tolerance) {
                // Already turned (we missed the exact moment): carry on with the next stretch.
                advance(fix)
                return listOf(GuideEvent(walkInstruction(fix)))
            }
            if (reachedPath) {
                offCount += 1
                if (offCount >= OFF_ROUTE_FIXES && fix.time - lastRerouteAt > REROUTE_GAP_MS) {
                    offCount = 0
                    lastRerouteAt = fix.time
                    events.add(GuideEvent(Texts.OFF_ROUTE, urgent = true, reroute = true, vibrate = Vibration(null, Pattern.DOUBLE)))
                }
                return events
            }
            // Not on the path yet: no new route, the instructions already lead towards it.
        } else {
            reachedPath = true
            offCount = 0
        }

        // Walking in the right direction? (not while still on the bus, not before reaching the path)
        val c = course
        val walkingSpeed = (fix.speed ?: 0.0) <= BOARD_SPEED
        if (c != null && reachedPath && walkingSpeed) {
            val delta = Geo.angleDiff(near.segBearing, c)
            if (needsHeadingCheck) {
                needsHeadingCheck = false
                if (abs(delta) < 45) {
                    events.add(GuideEvent(Texts.RIGHT_DIRECTION))
                } else if (abs(delta) <= 120) {
                    val side = if (delta > 0) Side.RIGHT else Side.LEFT
                    events.add(GuideEvent(Texts.slightlyOff(side), vibrate = Vibration(side, Pattern.SHORT)))
                }
            }
            if (abs(delta) > 120) {
                wrongCount += 1
                if (wrongCount >= 2 && fix.time - lastWrongAt > WRONG_WAY_GAP_MS) {
                    wrongCount = 0
                    lastWrongAt = fix.time
                    events.add(GuideEvent(Texts.WRONG_WAY, urgent = true, vibrate = Vibration(null, Pattern.DOUBLE)))
                }
            } else {
                wrongCount = 0
            }
        }

        val action = nextAction()
        val nowRadius = min(15.0, max(8.0, (fix.accuracy ?: 10.0) * 0.5))
        if (toEnd <= nowRadius) return events + reachEnd(fix, action)

        if (!soonSaid && toEnd <= SOON_M && s.length > SOON_M + 10) {
            soonSaid = true
            val side = (action as? Action.TurnAt)?.turn?.side
            events.add(GuideEvent(Texts.soon(toEnd, Texts.actionText(action)), vibrate = Vibration(side, Pattern.SHORT)))
            return events
        }

        for (m in MILESTONES) {
            if (m !in milestonesSaid && remaining <= m && remaining > SOON_M + 20) {
                milestonesSaid.add(m)
                events.add(GuideEvent(Texts.stillStraight(remaining)))
                break
            }
        }
        return events
    }

    private fun reachEnd(fix: Fix, action: Action): List<GuideEvent> = when (action) {
        is Action.Arrive -> {
            done = true
            listOf(GuideEvent(Texts.ARRIVED, urgent = true, vibrate = Vibration(null, Pattern.TRIPLE), done = true))
        }
        is Action.Station -> {
            advance(fix)
            listOf(stationEvent(urgent = true))
        }
        is Action.TurnAt -> {
            val now = GuideEvent(Texts.turnNow(action.turn), urgent = true, vibrate = Vibration(action.turn.side, Pattern.DOUBLE))
            advance(fix)
            listOf(now, GuideEvent(walkInstruction(fix)))
        }
    }

    private fun updateRide(fix: Fix): List<GuideEvent> {
        val events = mutableListOf<GuideEvent>()
        val t = (step as Step.Ride).transit
        val toStop = Geo.distance(fix.point, t.to.location)

        if (!boarded && (fix.speed ?: 0.0) > BOARD_SPEED) {
            boarded = true
            events.add(GuideEvent(Texts.ON_BOARD))
        }
        val riding = boarded || Geo.distance(fix.point, t.from.location) > LEFT_STOP_M
        if (!riding) return events

        if (!prepareSaid && toStop <= PREPARE_M) {
            prepareSaid = true
            events.add(GuideEvent(Texts.prepareToAlight(t.to.name), urgent = true, vibrate = Vibration(null, Pattern.SHORT)))
        }
        if (toStop > ALIGHT_M) return events

        events.add(GuideEvent(Texts.alightNow(t.to.name), urgent = true, vibrate = Vibration(null, Pattern.DOUBLE)))
        advance(fix)
        when (step) {
            null -> {
                done = true
                events.add(GuideEvent(Texts.ARRIVED, vibrate = Vibration(null, Pattern.TRIPLE), done = true))
            }
            is Step.Ride -> events.add(stationEvent()) // change buses at the same stop
            is Step.Walk -> {
                // Just off the bus we don't know which way the user faces: let them start, then check.
                needsHeadingCheck = true
                events.add(GuideEvent(Texts.START_WALKING))
                events.add(GuideEvent(walkInstruction(fix)))
            }
        }
        return events
    }
}
