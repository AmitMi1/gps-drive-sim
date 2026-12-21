package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulatorTest {
    private val start = GeoPoint(0.0, 0.0)
    private val end = GeoPoint(0.0, 0.03) // ~3.3 km east

    private fun sim(kmh: Double = 50.0) = Simulator(Route.straight(start, end), kmh)

    @Test
    fun acceleratesGentlyFromStandstill() {
        val s = sim(50.0)
        var prev = 0.0
        repeat(5) {
            val fix = s.advance(1.0)
            assertTrue("speed gain ${fix.speedMps - prev} too high", fix.speedMps - prev <= 2.0 + 1e-9)
            prev = fix.speedMps
        }
        assertEquals(10.0, prev, 1e-6) // 2 m/s² for 5 s
    }

    @Test
    fun reachesAndHoldsTargetSpeed() {
        val s = sim(50.0)
        repeat(20) { s.advance(1.0) }
        assertEquals(50.0 / 3.6, s.speedMps, 1e-6)
    }

    @Test
    fun distanceMatchesKinematics() {
        val s = sim(50.0)
        s.advance(5.0) // 0.5 * 2 * 5² = 25 m
        assertEquals(25.0, s.distanceMeters, 0.01)
    }

    @Test
    fun stopsExactlyAtDestinationWithGentleBraking() {
        val s = sim(90.0)
        var prev = 0.0
        var maxDecel = 0.0
        var t = 0
        while (!s.arrived && t < 1000) {
            val fix = s.advance(1.0)
            maxDecel = maxOf(maxDecel, prev - fix.speedMps)
            prev = fix.speedMps
            t++
        }
        assertTrue("did not arrive", s.arrived)
        assertEquals(0.0, s.speedMps, 0.0)
        assertEquals(s.route.lengthMeters, s.distanceMeters, 1e-6)
        assertTrue("max deceleration $maxDecel", maxDecel <= 2.6)
        val fix = s.currentFix()
        assertEquals(0.0, Geo.distance(end, GeoPoint(fix.lat, fix.lon)), 0.01)
        assertTrue(fix.arrived)
    }

    @Test
    fun targetCanChangeWhileDriving() {
        val s = sim(80.0)
        repeat(20) { s.advance(1.0) }
        assertEquals(80.0 / 3.6, s.speedMps, 1e-6)
        s.targetSpeedKmh = 40.0
        val before = s.speedMps
        s.advance(1.0)
        assertEquals(before - 2.0, s.speedMps, 1e-6) // braking limited to 2 m/s²
        repeat(10) { s.advance(1.0) }
        assertEquals(40.0 / 3.6, s.speedMps, 1e-6)
    }

    @Test
    fun resultDoesNotDependOnTickRate() {
        val coarse = sim(60.0)
        val fine = sim(60.0)
        repeat(30) { coarse.advance(1.0) }
        repeat(150) { fine.advance(0.2) }
        assertEquals(coarse.distanceMeters, fine.distanceMeters, 0.05)
        assertEquals(coarse.speedMps, fine.speedMps, 1e-6)
    }

    @Test
    fun bearingFollowsTheRoute() {
        val s = sim()
        val fix = s.advance(10.0)
        assertEquals(90.0, fix.bearingDeg, 0.1)
        assertEquals(30.0, fix.altitude, 0.0)
    }
}
