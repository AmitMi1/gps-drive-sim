package io.github.amitmi1.gpsdrivesim.core

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sqrt

/** Where a point lies relative to a route: distance along it, and distance off it, in metres. */
data class RouteProjection(val alongMeters: Double, val offMeters: Double)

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
        val cleaned = clean(points)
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

    /**
     * Distance along the route of the route point closest to [p], and how far [p] is from it.
     * Uses a local flat projection per segment, which is accurate for the short segments of a route.
     */
    fun project(p: GeoPoint): RouteProjection {
        var bestAlong = 0.0
        var bestOff = Double.POSITIVE_INFINITY
        val mPerDegLat = Math.toRadians(1.0) * Geo.EARTH_RADIUS_M
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val mPerDegLon = mPerDegLat * cos(Math.toRadians((a.lat + b.lat) / 2))
            val bx = (b.lon - a.lon) * mPerDegLon
            val by = (b.lat - a.lat) * mPerDegLat
            val px = (p.lon - a.lon) * mPerDegLon
            val py = (p.lat - a.lat) * mPerDegLat
            val len2 = bx * bx + by * by
            val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
            val dx = px - t * bx
            val dy = py - t * by
            val off = sqrt(dx * dx + dy * dy)
            if (off < bestOff) {
                bestOff = off
                bestAlong = cumulative[i] + t * (cumulative[i + 1] - cumulative[i])
            }
        }
        return RouteProjection(bestAlong.coerceIn(0.0, lengthMeters), bestOff)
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
        /** Points closer than this to the previous one are dropped. */
        private const val MIN_STEP_M = 0.01

        private fun clean(points: List<GeoPoint>): List<GeoPoint> {
            val cleaned = ArrayList<GeoPoint>(points.size)
            for (p in points) {
                if (cleaned.isEmpty() || Geo.distance(cleaned.last(), p) > MIN_STEP_M) cleaned.add(p)
            }
            return cleaned
        }

        /** Whether [points] make a route with a length, that is, `Route(points)` would not throw. */
        fun hasLength(points: List<GeoPoint>): Boolean {
            val first = points.firstOrNull() ?: return false
            return points.any { Geo.distance(first, it) > MIN_STEP_M }
        }

        /**
         * A straight (great-circle) route from [start] to [end], split into segments of at most
         * [maxSegmentMeters] so that later curve logic has points to work with.
         */
        fun straight(start: GeoPoint, end: GeoPoint, maxSegmentMeters: Double = 50.0): Route {
            val total = Geo.distance(start, end)
            // Long lines get longer segments: a line across an ocean needs no point every 50 m.
            val n = ceil(total / maxSegmentMeters).toInt().coerceIn(1, MAX_STRAIGHT_POINTS - 1)
            val bearing = Geo.bearing(start, end)
            val points = (0 until n).map { i ->
                val f = i.toDouble() / n
                // Walking out from the start along the initial bearing works for opposite points on the
                // globe too, where interpolating between the two ends has no single answer.
                val p = Geo.destination(start, bearing, total * f)
                GeoPoint(p.lat, p.lon, altitudeAt(start, end, f))
            } + end
            return Route(points)
        }

        /** Most points in a straight line, so that even one to the other side of the world stays small. */
        const val MAX_STRAIGHT_POINTS = 20_000

        private fun altitudeAt(a: GeoPoint, b: GeoPoint, f: Double): Double? =
            if (a.altitude != null && b.altitude != null) a.altitude + (b.altitude - a.altitude) * f else a.altitude ?: b.altitude
    }
}
