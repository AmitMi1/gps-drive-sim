package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GeoTest {
    @Test
    fun oneDegreeOfLatitudeIsAbout111Km() {
        val d = Geo.distance(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0))
        assertEquals(111_195.0, d, 5.0)
    }

    @Test
    fun bearingPointsToCompassDirections() {
        val o = GeoPoint(10.0, 10.0)
        assertEquals(0.0, Geo.bearing(o, GeoPoint(11.0, 10.0)), 1e-6)
        assertEquals(180.0, Geo.bearing(o, GeoPoint(9.0, 10.0)), 1e-6)
        assertEquals(90.0, Geo.bearing(GeoPoint(0.0, 0.0), GeoPoint(0.0, 1.0)), 1e-6)
        assertEquals(270.0, Geo.bearing(GeoPoint(0.0, 0.0), GeoPoint(0.0, -1.0)), 1e-6)
    }

    @Test
    fun interpolateHitsEndsAndMiddle() {
        val a = GeoPoint(32.0, 34.0, 10.0)
        val b = GeoPoint(32.1, 34.1, 30.0)
        val total = Geo.distance(a, b)
        val mid = Geo.interpolate(a, b, 0.5)
        assertEquals(total / 2, Geo.distance(a, mid), 0.01)
        assertEquals(total / 2, Geo.distance(mid, b), 0.01)
        assertEquals(20.0, mid.altitude!!, 1e-9)
        assertEquals(0.0, Geo.distance(a, Geo.interpolate(a, b, 0.0)), 1e-6)
        assertEquals(0.0, Geo.distance(b, Geo.interpolate(a, b, 1.0)), 1e-6)
    }

    @Test
    fun interpolateCrossesTheAntimeridian() {
        val p = Geo.interpolate(GeoPoint(0.0, 179.9), GeoPoint(0.0, -179.9), 0.5)
        assertEquals(180.0, kotlin.math.abs(p.lon), 1e-6)
    }
}
