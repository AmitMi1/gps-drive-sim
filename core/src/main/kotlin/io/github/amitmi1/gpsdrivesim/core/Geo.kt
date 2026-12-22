package io.github.amitmi1.gpsdrivesim.core

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A point on the earth. [altitude] is metres above the WGS84 ellipsoid, or null when unknown. */
data class GeoPoint(val lat: Double, val lon: Double, val altitude: Double? = null)

/** Spherical-earth geodesy. Accurate to well under a metre for the segment lengths used here. */
object Geo {
    const val EARTH_RADIUS_M = 6_371_008.8

    /** Great-circle distance in metres (haversine). */
    fun distance(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } + cos(lat1) * cos(lat2) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing from [a] to [b], in degrees clockwise from true north, in [0, 360). */
    fun bearing(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return normalizeDegrees(Math.toDegrees(atan2(y, x)))
    }

    /**
     * Point at [fraction] (0..1) of the way along the great circle from [a] to [b].
     * Altitude is interpolated linearly when both ends have one.
     */
    fun interpolate(a: GeoPoint, b: GeoPoint, fraction: Double): GeoPoint {
        val f = fraction.coerceIn(0.0, 1.0)
        val altitude = if (a.altitude != null && b.altitude != null) a.altitude + (b.altitude - a.altitude) * f else a.altitude ?: b.altitude
        val delta = distance(a, b) / EARTH_RADIUS_M
        if (delta < 1e-12) return GeoPoint(a.lat, a.lon, altitude)

        val lat1 = Math.toRadians(a.lat)
        val lon1 = Math.toRadians(a.lon)
        val lat2 = Math.toRadians(b.lat)
        val lon2 = Math.toRadians(b.lon)
        val sinDelta = sin(delta)
        val wa = sin((1 - f) * delta) / sinDelta
        val wb = sin(f * delta) / sinDelta
        val x = wa * cos(lat1) * cos(lon1) + wb * cos(lat2) * cos(lon2)
        val y = wa * cos(lat1) * sin(lon1) + wb * cos(lat2) * sin(lon2)
        val z = wa * sin(lat1) + wb * sin(lat2)
        val lat = atan2(z, sqrt(x * x + y * y))
        val lon = atan2(y, x)
        return GeoPoint(Math.toDegrees(lat), Math.toDegrees(lon), altitude)
    }

    /** Point reached from [from] by going [meters] along the great circle with initial [bearingDeg]. */
    fun destination(from: GeoPoint, bearingDeg: Double, meters: Double): GeoPoint {
        val delta = meters / EARTH_RADIUS_M
        val theta = Math.toRadians(bearingDeg)
        val lat1 = Math.toRadians(from.lat)
        val lon1 = Math.toRadians(from.lon)
        val lat2 = asin((sin(lat1) * cos(delta) + cos(lat1) * sin(delta) * cos(theta)).coerceIn(-1.0, 1.0))
        val lon2 = lon1 + atan2(sin(theta) * sin(delta) * cos(lat1), cos(delta) - sin(lat1) * sin(lat2))
        return GeoPoint(Math.toDegrees(lat2), (Math.toDegrees(lon2) + 540.0) % 360.0 - 180.0, from.altitude)
    }

    /** [from] moved by [eastMeters] and [northMeters]. Meant for offsets of up to a few hundred metres. */
    fun offset(from: GeoPoint, eastMeters: Double, northMeters: Double): GeoPoint {
        val meters = sqrt(eastMeters * eastMeters + northMeters * northMeters)
        if (meters == 0.0) return from
        // Along the great circle, so the result stays a valid position across the 180° meridian and at the poles.
        return destination(from, Math.toDegrees(atan2(eastMeters, northMeters)), meters)
    }

    fun normalizeDegrees(deg: Double): Double {
        val d = deg % 360.0
        return if (d < 0) d + 360.0 else d
    }
}
