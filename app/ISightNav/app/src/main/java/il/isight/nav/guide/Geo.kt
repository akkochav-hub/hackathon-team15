package il.isight.nav.guide

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A point on Earth, in degrees. */
data class LatLng(val lat: Double, val lng: Double)

/** How a walker feels a change of direction. Never north/south: always relative to the walker. */
enum class Turn {
    STRAIGHT, LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, SHARP_LEFT, SHARP_RIGHT, UTURN,
    FORK_LEFT, FORK_RIGHT, ROUNDABOUT_LEFT, ROUNDABOUT_RIGHT, DEPART;

    /** Which side of the cane should buzz: LEFT, RIGHT, FRONT, or null for all motors. */
    val side: Side?
        get() = when (this) {
            LEFT, SLIGHT_LEFT, SHARP_LEFT, FORK_LEFT, ROUNDABOUT_LEFT -> Side.LEFT
            RIGHT, SLIGHT_RIGHT, SHARP_RIGHT, FORK_RIGHT, ROUNDABOUT_RIGHT -> Side.RIGHT
            STRAIGHT -> Side.FRONT
            UTURN, DEPART -> null
        }
}

enum class Side { LEFT, RIGHT, FRONT }

/** Geometry in meters and degrees (0 = north, 90 = east). */
object Geo {
    private const val R = 6_371_000.0

    private fun rad(d: Double) = Math.toRadians(d)

    fun distance(a: LatLng, b: LatLng): Double {
        val dLat = rad(b.lat - a.lat)
        val dLng = rad(b.lng - a.lng)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * R * asin(sqrt(h))
    }

    fun bearing(a: LatLng, b: LatLng): Double {
        val y = sin(rad(b.lng - a.lng)) * cos(rad(b.lat))
        val x = cos(rad(a.lat)) * sin(rad(b.lat)) -
            sin(rad(a.lat)) * cos(rad(b.lat)) * cos(rad(b.lng - a.lng))
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** How far [target] is from [heading], in (-180, 180]. Positive = to the right. */
    fun angleDiff(target: Double, heading: Double): Double {
        var d = (target - heading) % 360
        if (d > 180) d -= 360
        if (d <= -180) d += 360
        return d
    }

    fun pathLength(path: List<LatLng>): Double {
        var total = 0.0
        for (k in 1 until path.size) total += distance(path[k - 1], path[k])
        return total
    }

    /** The point [meters] along the path (clamped to its ends). */
    fun pointAlong(path: List<LatLng>, meters: Double): LatLng {
        if (meters <= 0) return path.first()
        var left = meters
        for (k in 1 until path.size) {
            val seg = distance(path[k - 1], path[k])
            if (left <= seg && seg > 0) {
                val t = left / seg
                return LatLng(
                    path[k - 1].lat + (path[k].lat - path[k - 1].lat) * t,
                    path[k - 1].lng + (path[k].lng - path[k - 1].lng) * t,
                )
            }
            left -= seg
        }
        return path.last()
    }

    data class Nearest(val dist: Double, val along: Double, val segBearing: Double)

    /** Closest point of the path to [p]: how far it is, how far along the path, and the path's direction there. */
    fun nearestOnPath(p: LatLng, path: List<LatLng>): Nearest {
        val c = cos(rad(p.lat))
        fun x(q: LatLng) = rad(q.lng - p.lng) * c * R
        fun y(q: LatLng) = rad(q.lat - p.lat) * R
        var best = Nearest(Double.POSITIVE_INFINITY, 0.0, 0.0)
        var before = 0.0
        for (k in 1 until path.size) {
            val ax = x(path[k - 1]); val ay = y(path[k - 1])
            val dx = x(path[k]) - ax; val dy = y(path[k]) - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 0) min(1.0, max(0.0, -(ax * dx + ay * dy) / len2)) else 0.0
            val dist = hypot(ax + t * dx, ay + t * dy)
            val seg = sqrt(len2)
            if (dist < best.dist) best = Nearest(dist, before + t * seg, bearing(path[k - 1], path[k]))
            before += seg
        }
        return best
    }

    fun classifyTurn(delta: Double): Turn {
        val a = abs(delta)
        val right = delta > 0
        return when {
            a < 25 -> Turn.STRAIGHT
            a < 60 -> if (right) Turn.SLIGHT_RIGHT else Turn.SLIGHT_LEFT
            a < 135 -> if (right) Turn.RIGHT else Turn.LEFT
            a < 165 -> if (right) Turn.SHARP_RIGHT else Turn.SHARP_LEFT
            else -> Turn.UTURN
        }
    }

    /** Clock direction: 12 = straight ahead, 3 = right, 6 = behind, 9 = left. */
    fun clockOf(delta: Double): Int {
        val h = (((delta % 360) + 360) % 360 / 30).roundToInt() % 12
        return if (h == 0) 12 else h
    }
}
