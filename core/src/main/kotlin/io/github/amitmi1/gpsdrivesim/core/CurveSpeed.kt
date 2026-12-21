package io.github.amitmi1.gpsdrivesim.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Speed limits from the route's bends. At each route point the turn radius is estimated from the
 * heading change over a window of [windowMeters] before and after the point (robust against the
 * many tiny segments in road geometry), and the comfortable speed is `sqrt(lateralAccel * radius)`.
 */
class CurveSpeedLimits(
    private val route: Route,
    lateralAccel: Double = 2.5,
    windowMeters: Double = 20.0,
    /** Bends gentler than this are ignored (no limit). */
    maxSpeedMps: Double = 200.0 / 3.6,
) {
    /** Limit in m/s at each point of [Route.points]; the ends have no limit. */
    val limits: DoubleArray
    private val distances: DoubleArray = route.cumulativeDistances()

    init {
        val n = route.points.size
        limits = DoubleArray(n) { Double.POSITIVE_INFINITY }
        for (i in 1 until n - 1) {
            val d = distances[i]
            val before = route.positionAt(d - windowMeters).point
            val after = route.positionAt(d + windowMeters).point
            val here = route.points[i]
            val arc = Geo.distance(before, here) + Geo.distance(here, after)
            if (arc < 1.0) continue
            val turn = abs(angleDiff(Geo.bearing(before, here), Geo.bearing(here, after)))
            if (turn < 1e-3) continue
            val radius = arc / Math.toRadians(turn)
            val v = sqrt(lateralAccel * radius)
            if (v < maxSpeedMps) limits[i] = v
        }
    }

    /**
     * Highest speed allowed at [distance] so that every limit ahead can be met by braking at
     * [deceleration] (m/s²): min over upcoming points of `sqrt(limit² + 2·a·gap)`. Only points
     * within the braking distance from [currentSpeed] can matter, so the scan stops there.
     */
    fun allowedSpeed(distance: Double, currentSpeed: Double, deceleration: Double): Double {
        val horizon = currentSpeed * currentSpeed / (2 * deceleration) + 50.0
        var best = Double.POSITIVE_INFINITY
        var i = firstIndexAtOrAfter(distance)
        while (i < limits.size) {
            val gap = distances[i] - distance
            if (gap > horizon) break
            val lim = limits[i]
            if (lim.isFinite()) best = minOf(best, sqrt(lim * lim + 2 * deceleration * max(0.0, gap)))
            i++
        }
        return best
    }

    private fun firstIndexAtOrAfter(d: Double): Int {
        var lo = 0
        var hi = distances.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (distances[mid] < d) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun angleDiff(a: Double, b: Double): Double {
        var d = (b - a) % 360.0
        if (d > 180) d -= 360
        if (d < -180) d += 360
        return d
    }
}
