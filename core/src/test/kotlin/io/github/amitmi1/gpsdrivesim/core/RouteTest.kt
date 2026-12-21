package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTest {
    private val a = GeoPoint(0.0, 0.0)
    private val b = GeoPoint(0.0, 0.01)   // ~1113 m east
    private val c = GeoPoint(0.01, 0.01)  // ~1112 m north of b

    @Test
    fun lengthIsSumOfSegments() {
        val r = Route(listOf(a, b, c))
        assertEquals(Geo.distance(a, b) + Geo.distance(b, c), r.lengthMeters, 1e-6)
    }

    @Test
    fun positionAtFollowsSegmentsAndBearings() {
        val r = Route(listOf(a, b, c))
        val ab = Geo.distance(a, b)
        val p1 = r.positionAt(ab / 2)
        assertEquals(ab / 2, Geo.distance(a, p1.point), 0.01)
        assertEquals(90.0, p1.bearingDeg, 0.01)

        val p2 = r.positionAt(ab + 100)
        assertEquals(100.0, Geo.distance(b, p2.point), 0.01)
        assertEquals(0.0, p2.bearingDeg, 0.01)
    }

    @Test
    fun positionAtClampsToEnds() {
        val r = Route(listOf(a, b))
        assertEquals(0.0, Geo.distance(a, r.positionAt(-5.0).point), 1e-6)
        assertEquals(0.0, Geo.distance(b, r.positionAt(1e9).point), 1e-6)
    }

    @Test
    fun duplicatePointsAreDropped() {
        val r = Route(listOf(a, a, b, b))
        assertEquals(2, r.points.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun singlePointIsRejected() {
        Route(listOf(a, a))
    }

    @Test
    fun straightRouteIsDensifiedAndKeepsItsLength() {
        val end = GeoPoint(0.0, 0.05) // ~5.6 km
        val r = Route.straight(a, end, maxSegmentMeters = 50.0)
        assertEquals(Geo.distance(a, end), r.lengthMeters, 0.01)
        assertTrue(r.points.size >= 112)
        for (i in 1 until r.points.size) {
            assertTrue(Geo.distance(r.points[i - 1], r.points[i]) <= 50.0 + 1e-6)
        }
    }
}
