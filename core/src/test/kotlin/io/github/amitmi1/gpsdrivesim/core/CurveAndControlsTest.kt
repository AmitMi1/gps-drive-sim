package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurveAndControlsTest {
    // 1 km east, then a right-angle turn, then 1 km north, densified like road geometry.
    private val corner = GeoPoint(0.0, 0.009)
    private val lRoute = Route(
        Route.straight(GeoPoint(0.0, 0.0), corner, 10.0).points +
            Route.straight(corner, GeoPoint(0.009, 0.009), 10.0).points.drop(1),
    )
    private val cornerDistance = Geo.distance(GeoPoint(0.0, 0.0), corner)

    @Test
    fun straightRouteHasNoCurveLimits() {
        val c = CurveSpeedLimits(Route.straight(GeoPoint(0.0, 0.0), GeoPoint(0.0, 0.05), 10.0))
        assertTrue(c.limits.all { it.isInfinite() })
    }

    @Test
    fun rightAngleTurnGetsALowLimitOnlyNearTheCorner() {
        val c = CurveSpeedLimits(lRoute)
        val minLimit = c.limits.filter { it.isFinite() }.min()
        // Window 20 m each side → radius ≈ 40 m / (π/2) ≈ 25 m → sqrt(2.5 · 25) ≈ 8 m/s (29 km/h).
        assertEquals(8.0, minLimit, 1.0)
        val d = lRoute.cumulativeDistances()
        for (i in d.indices) {
            if (kotlin.math.abs(d[i] - cornerDistance) > 25) assertTrue("limit at ${d[i]} m", c.limits[i].isInfinite())
        }
    }

    @Test
    fun slowsDownBeforeTheBendAndSpeedsUpAfter() {
        val s = Simulator(lRoute, 90.0, slowInCurves = true)
        var prev = 0.0
        var maxDecel = 0.0
        var speedAtCorner = Double.NaN
        var maxSpeedBeforeCorner = 0.0
        while (!s.arrived) {
            s.advance(0.5)
            if (s.distanceMeters < cornerDistance - 300) maxSpeedBeforeCorner = maxOf(maxSpeedBeforeCorner, s.speedMps)
            if (speedAtCorner.isNaN() && s.distanceMeters >= cornerDistance) speedAtCorner = s.speedMps
            maxDecel = maxOf(maxDecel, (prev - s.speedMps) / 0.5)
            prev = s.speedMps
        }
        assertTrue("speed at corner $speedAtCorner", speedAtCorner <= 9.5)
        assertTrue("never reached cruising speed: $maxSpeedBeforeCorner", maxSpeedBeforeCorner > 20.0)
        assertTrue("braking too hard: $maxDecel", maxDecel <= 2.2)
    }

    @Test
    fun withoutCurveSlowingTheCornerIsTakenAtFullSpeed() {
        val s = Simulator(lRoute, 90.0, slowInCurves = false)
        while (s.distanceMeters < cornerDistance) s.advance(0.5)
        assertEquals(25.0, s.speedMps, 0.01)
    }

    @Test
    fun pauseStopsAndResumeAcceleratesAgain() {
        val s = Simulator(lRoute, 50.0)
        repeat(10) { s.advance(1.0) }
        val where = s.distanceMeters
        s.stopInstantly()
        assertEquals(0.0, s.speedMps, 0.0)
        s.advance(1.0)
        assertEquals(2.0, s.speedMps, 1e-9)
        assertEquals(where + 1.0, s.distanceMeters, 1e-6)
    }

    @Test
    fun etaMatchesKinematicsOnAStraightRoute() {
        val r = Route.straight(GeoPoint(0.0, 0.0), GeoPoint(0.0, 0.03))
        val s = Simulator(r, 50.0)
        val v = 50 / 3.6
        val expected = r.lengthMeters / v + v / (2 * 2.0) + v / (2 * 2.0)
        val eta = s.estimateRemainingSeconds()
        assertNotNull(eta)
        assertEquals(expected, eta!!, 3.0)
        // The estimate does not move the real car.
        assertEquals(0.0, s.distanceMeters, 0.0)
    }

    @Test
    fun etaIsNullAtZeroTargetSpeed() {
        val s = Simulator(lRoute, 0.0)
        assertEquals(null, s.estimateRemainingSeconds())
    }
}
