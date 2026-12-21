package io.github.amitmi1.gpsdrivesim.core

import kotlin.math.ceil

/** Position on a route: where the point is and which way the route heads there. */
data class RoutePosition(val point: GeoPoint, val bearingDeg: Double)

/**
 * A polyline that can be sampled by distance travelled from its start.
 * Consecutive duplicate points are dropped, so every segment has a length above zero.
 */
class Route(points: List<GeoPoint>) {
    val points: List<GeoPoint>
    /** cumulative[i] = distance in metres from the start to points[i]. */
    private val cumulative: DoubleArray

    init {
        val cleaned = ArrayList<GeoPoint>(points.size)
        for (p in points) {
            if (cleaned.isEmpty() || Geo.distance(cleaned.last(), p) > 0.01) cleaned.add(p)
        }
        require(cleaned.size >= 2) { "A route needs at least two distinct points" }
        this.points = cleaned
        cumulative = DoubleArray(cleaned.size)
        for (i in 1 until cleaned.size) {
            cumulative[i] = cumulative[i - 1] + Geo.distance(cleaned[i - 1], cleaned[i])
        }
    }

    val lengthMeters: Double get() = cumulative.last()

    /** Distance from the start to each point, in metres. */
    fun cumulativeDistances(): DoubleArray = cumulative.copyOf()

    /** Position after [distanceMeters] along the route, clamped to the route's ends. */
    fun positionAt(distanceMeters: Double): RoutePosition {
        val d = distanceMeters.coerceIn(0.0, lengthMeters)
        val i = segmentIndex(d)
        val a = points[i]
        val b = points[i + 1]
        val segLength = cumulative[i + 1] - cumulative[i]
        val fraction = (d - cumulative[i]) / segLength
        val point = Geo.interpolate(a, b, fraction)
        // Bearing from the current point to the segment end follows the great circle;
        // at the very end of a segment use the segment's own bearing.
        val bearing = if (fraction < 0.999999) Geo.bearing(point, b) else Geo.bearing(a, b)
        return RoutePosition(point, bearing)
    }

    /** Index of the segment containing [d]: the last i with cumulative[i] <= d, at most size - 2. */
    private fun segmentIndex(d: Double): Int {
        var lo = 0
        var hi = cumulative.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (cumulative[mid] <= d) lo = mid else hi = mid - 1
        }
        return lo
    }

    companion object {
        /**
         * A straight (great-circle) route from [start] to [end], split into segments of at most
         * [maxSegmentMeters] so that later curve and zone logic has points to work with.
         */
        fun straight(start: GeoPoint, end: GeoPoint, maxSegmentMeters: Double = 50.0): Route {
            val total = Geo.distance(start, end)
            val n = ceil(total / maxSegmentMeters).toInt().coerceAtLeast(1)
            return Route((0..n).map { Geo.interpolate(start, end, it.toDouble() / n) })
        }
    }
}
