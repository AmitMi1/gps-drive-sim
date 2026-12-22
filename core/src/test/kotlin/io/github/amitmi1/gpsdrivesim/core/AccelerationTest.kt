package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccelerationTest {
    private val route = Route.straight(GeoPoint(0.0, 0.0), GeoPoint(0.0, 0.05)) // ~5.6 km east

    private fun sim(mode: Acceleration, kmh: Double = 100.0) = Simulator(route, kmh, mode.limits)

    /** Seconds of simulated time until the speed is within 0.1 km/h of [kmh]. */
    private fun secondsToReach(s: Simulator, kmh: Double): Double {
        var t = 0.0
        while (s.speedMps < kmh / 3.6 - 0.1 / 3.6 && t < 120) {
            s.advance(0.1)
            t += 0.1
        }
        return t
    }

    @Test
    fun instantReachesTheTargetInTheFirstSecond() {
        val s = sim(Acceleration.Instant, 90.0)
        val fix = s.advance(1.0)
        assertEquals(90.0 / 3.6, fix.speedMps, 1e-9)
    }

    @Test
    fun instantBrakesToANewTargetAtOnce() {
        val s = sim(Acceleration.Instant, 90.0)
        s.advance(1.0)
        s.targetSpeedKmh = 30.0
        assertEquals(30.0 / 3.6, s.advance(1.0).speedMps, 1e-9)
    }

    @Test
    fun instantStillStopsExactlyAtTheDestination() {
        val s = sim(Acceleration.Instant, 120.0)
        var fix = s.advance(1.0)
        var t = 0
        while (!fix.arrived && t < 1000) {
            fix = s.advance(1.0)
            t++
        }
        assertTrue(fix.arrived)
        assertEquals(route.lengthMeters, fix.distanceDoneMeters, 1e-6)
        assertEquals(0.0, fix.speedMps, 1e-9)
    }

    @Test
    fun normalTakesAboutFifteenSecondsToHundred() {
        val t = secondsToReach(sim(Acceleration.Normal), 100.0)
        assertTrue("took $t s", t in 13.5..17.0)
    }

    @Test
    fun quickIsAboutTwiceAsFastAsNormal() {
        val normal = secondsToReach(sim(Acceleration.Normal), 100.0)
        val quick = secondsToReach(sim(Acceleration.Quick), 100.0)
        assertTrue("quick $quick s, normal $normal s", quick in 6.5..9.0)
        assertTrue(quick < normal * 0.6)
    }

    @Test
    fun accelerationEasesOffNearTheTarget() {
        val s = sim(Acceleration.Normal, 100.0)
        s.advance(1.0)
        val early = s.speedMps
        while (s.speedMps < 100.0 / 3.6 - 1.0) s.advance(0.1)
        val before = s.speedMps
        s.advance(1.0)
        val late = s.speedMps - before
        assertEquals(2.0, early, 1e-6) // full 2 m/s² far from the target
        assertTrue("gain near the target $late m/s", late < 1.0 && late > 0.0)
    }

    @Test
    fun brakingDoesNotEaseOff() {
        val s = sim(Acceleration.Normal, 100.0)
        secondsToReach(s, 100.0)
        s.targetSpeedKmh = 50.0
        val before = s.speedMps
        s.advance(1.0)
        assertEquals(2.0, before - s.speedMps, 1e-6)
    }

    @Test
    fun modeCanChangeWhileDriving() {
        val s = sim(Acceleration.Normal, 100.0)
        s.advance(1.0)
        s.limits = Acceleration.Instant.limits
        assertEquals(100.0 / 3.6, s.advance(0.5).speedMps, 1e-9)
    }
}
