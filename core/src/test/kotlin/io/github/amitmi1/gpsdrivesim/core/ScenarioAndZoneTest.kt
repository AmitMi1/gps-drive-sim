package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class ScenarioAndZoneTest {
    private val start = GeoPoint(32.0700, 34.7800)
    private val end = GeoPoint(32.0950, 34.7900)
    private val route = Route.straight(start, end)

    @Test
    fun destinationAndOffsetMoveByTheRequestedDistance() {
        val p = Geo.destination(start, 90.0, 100.0)
        assertEquals(100.0, Geo.distance(start, p), 0.01)
        assertEquals(90.0, Geo.bearing(start, p), 0.01)
        val q = Geo.offset(start, 30.0, 40.0)
        assertEquals(50.0, Geo.distance(start, q), 0.05)
    }

    @Test
    fun projectFindsDistanceAlongAndOffTheRoute() {
        val onRoute = route.positionAt(1234.0)
        val side = Geo.destination(onRoute.point, onRoute.bearingDeg + 90, 25.0)
        val proj = route.project(side)
        assertEquals(1234.0, proj.alongMeters, 0.5)
        assertEquals(25.0, proj.offMeters, 0.3)
        assertEquals(0.0, route.project(start).alongMeters, 1e-6)
        assertEquals(route.lengthMeters, route.project(Geo.destination(end, 20.0, 500.0)).alongMeters, 1e-6)
    }

    @Test
    fun sliceCoversTheRequestedStretch() {
        val part = Route(route.slice(500.0, 1500.0))
        assertEquals(1000.0, part.lengthMeters, 0.5)
        assertEquals(0.0, Geo.distance(part.points.first(), route.positionAt(500.0).point), 0.01)
    }

    @Test
    fun jitterHasTheRequestedSizeAndDriftsSlowly() {
        val jitter = GpsJitter(seed = 42)
        val east = (0 until 20_000).map { jitter.step(1.0, 4.0).first }
        val sd = sqrt(east.sumOf { it * it } / east.size)
        assertEquals(4.0, sd, 0.6)
        // Consecutive 1 s steps differ much less than the total spread (correlated, not white noise).
        val meanStep = (1 until east.size).sumOf { abs(east[it] - east[it - 1]) } / (east.size - 1)
        assertTrue("step $meanStep", meanStep < 2.0)
        assertEquals(0.0 to 0.0, jitter.step(1.0, 0.0))
    }

    @Test
    fun noNoiseAndNoScenarioLeavesFixesExact() {
        val sim = Simulator(route, 50.0)
        val engine = ScenarioEngine(GpsJitter(1))
        val fix = sim.advance(10.0)
        val out = engine.shape(fix, 10.0, 5f, 0.0)
        assertTrue(out.publish)
        assertEquals(fix.lat, out.lat, 1e-12)
        assertEquals(fix.lon, out.lon, 1e-12)
        assertEquals(5f, out.accuracyMeters)
    }

    @Test
    fun signalGapSuppressesFixesForItsDuration() {
        val sim = Simulator(route, 50.0)
        val engine = ScenarioEngine(GpsJitter(1))
        engine.trigger(Scenario.SignalGap(5.0))
        val published = (1..10).map { engine.shape(sim.advance(1.0), 1.0, 5f, 0.0).publish }
        assertEquals(listOf(false, false, false, false, true, true, true, true, true, true), published)
        assertNull(engine.status)
    }

    @Test
    fun accuracyDegradationRaisesAccuracyAndErrorThenEnds() {
        val sim = Simulator(route, 50.0)
        val engine = ScenarioEngine(GpsJitter(7))
        engine.trigger(Scenario.AccuracyDegradation(30.0, 40f))
        val outs = (1..40).map { sim.advance(1.0).let { f -> f to engine.shape(f, 1.0, 5f, 0.0) } }
        assertTrue(outs.take(30).all { it.second.accuracyMeters == 40f })
        assertTrue(outs.drop(31).all { it.second.accuracyMeters == 5f })
        val maxError = outs.take(30).maxOf { (f, o) -> Geo.distance(GeoPoint(f.lat, f.lon), GeoPoint(o.lat, o.lon)) }
        assertTrue("error $maxError", maxError in 5.0..120.0)
        val after = outs.last()
        assertEquals(0.0, Geo.distance(GeoPoint(after.first.lat, after.first.lon), GeoPoint(after.second.lat, after.second.lon)), 1e-6)
    }

    @Test
    fun positionJumpAffectsExactlyOneFix() {
        val sim = Simulator(route, 50.0)
        val engine = ScenarioEngine(GpsJitter(1))
        sim.advance(20.0)
        engine.trigger(Scenario.PositionJump(100.0))
        val offs = (1..3).map { val o = engine.shape(sim.advance(1.0), 1.0, 5f, 0.0); route.project(GeoPoint(o.lat, o.lon)).offMeters }
        assertEquals(100.0, offs[0], 0.5)
        assertEquals(0.0, offs[1], 0.01)
        assertEquals(0.0, offs[2], 0.01)
    }

    @Test
    fun standstillBrakesHoldsThenDrivesOn() {
        val sim = Simulator(route, 50.0)
        val engine = ScenarioEngine(GpsJitter(1))
        repeat(20) { sim.advance(1.0) }
        engine.trigger(Scenario.Standstill(10.0))
        val speeds = mutableListOf<Double>()
        repeat(40) {
            sim.speedCapMps = engine.speedCapMps()
            val f = sim.advance(1.0)
            engine.shape(f, 1.0, 5f, 0.0)
            speeds += f.speedMps
        }
        // Braking from ~13.9 m/s at 2 m/s² takes about 7 s, never harder.
        for (i in 1 until speeds.size) assertTrue(speeds[i - 1] - speeds[i] <= 2.0 + 1e-6)
        // Fixes at standstill span exactly the requested 10 s (11 fixes at 1 s steps).
        val first = speeds.indexOfFirst { it < 0.01 }
        val last = speeds.indexOfLast { it < 0.01 }
        assertEquals("stood still from fix $first to $last", 10, last - first)
        assertEquals(11, speeds.count { it < 0.01 })
        assertTrue("did not drive on", speeds.last() > 10.0)
        assertNull(engine.status)
    }

    @Test
    fun zoneTrackerMeasuresAverageSpeedWithInterpolatedEntryAndExit() {
        val zone = SpeedZone(1000.0, 2000.0, 60.0)
        val tracker = ZoneTracker(zone)
        // Constant 20 m/s, sampled every 3 s so entry and exit fall between samples.
        var status: ZoneStatus? = null
        var t = 0.0
        while (t <= 150.0) {
            status = tracker.update(minOf(20.0 * t, 2500.0), t)
            if (t == 51.0) {
                assertEquals(ZonePhase.Inside, status.phase)
                assertEquals(72.0, status.averageKmh!!, 1e-6)
                // 1 s in, 980 m left, 59 s of the 60 s minimum left.
                assertEquals(980.0 / 59.0 * 3.6, status.maxSpeedForRestKmh!!, 1e-6)
                assertFalse(status.overLimit)
            }
            t += 3.0
        }
        assertEquals(ZonePhase.Done, status!!.phase)
        assertEquals(50.0, status.secondsInZone, 1e-6)
        assertEquals(72.0, status.averageKmh!!, 1e-6)
        assertTrue(status.overLimit)
    }

    @Test
    fun zoneTrackerTellsTheSpeedThatStillKeepsTheLimit() {
        val zone = SpeedZone(0.0, 1000.0, 50.0) // 72 s minimum
        val tracker = ZoneTracker(zone)
        tracker.update(0.0, 0.0)
        val s = tracker.update(500.0, 50.0) // half way at 36 km/h, 22 s of budget left
        assertEquals(36.0, s.averageKmh!!, 1e-6)
        assertEquals(500.0 / 22.0 * 3.6, s.maxSpeedForRestKmh!!, 1e-6)
        assertFalse(s.overLimit)
        val before = ZoneTracker(SpeedZone(300.0, 400.0, 50.0)).update(100.0, 10.0)
        assertEquals(ZonePhase.Before, before.phase)
        assertEquals(200.0, before.distanceToStartMeters, 1e-9)
        assertEquals(ZonePhase.Missed, ZoneTracker(zone, startDistanceMeters = 10.0).update(20.0, 1.0).phase)
        assertNotNull(SpeedZone(0.0, 1.0, 1.0))
    }
}
