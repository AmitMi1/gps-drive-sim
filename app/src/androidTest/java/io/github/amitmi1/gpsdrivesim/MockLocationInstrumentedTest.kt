package io.github.amitmi1.gpsdrivesim

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.github.amitmi1.gpsdrivesim.core.Acceleration
import io.github.amitmi1.gpsdrivesim.core.Geo
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.GpxParser
import io.github.amitmi1.gpsdrivesim.core.OsrmRouter
import io.github.amitmi1.gpsdrivesim.core.RoutingError
import io.github.amitmi1.gpsdrivesim.core.Route
import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.core.RoutingResult
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import io.github.amitmi1.gpsdrivesim.route.PlannedRoute
import io.github.amitmi1.gpsdrivesim.route.RoutePlanner
import io.github.amitmi1.gpsdrivesim.route.RouteSource
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import io.github.amitmi1.gpsdrivesim.route.UrlConnectionFetcher
import io.github.amitmi1.gpsdrivesim.service.DriveSettings
import io.github.amitmi1.gpsdrivesim.service.SimControls
import io.github.amitmi1.gpsdrivesim.service.SimError
import io.github.amitmi1.gpsdrivesim.service.SimState
import io.github.amitmi1.gpsdrivesim.service.SimPhase
import io.github.amitmi1.gpsdrivesim.service.SimRepository
import io.github.amitmi1.gpsdrivesim.service.SimulationService
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import kotlin.math.abs

/**
 * Runs the real service on a device or emulator and reads the published locations back through
 * the public location APIs, the same way an app under test would.
 *
 * The test makes this app the mock location app itself (via `appops`), so no manual setup is needed.
 */
@RunWith(AndroidJUnit4::class)
class MockLocationInstrumentedTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray(),
    )

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val locationManager = context.getSystemService(LocationManager::class.java)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun selectDemoRoute() {
        // Every test starts from the default drive settings (this also overwrites saved ones).
        SimControls.init(AppSettings(context))
        SimControls.update { DriveSettings() }
        SimControls.resetPlayback()
        RouteStore.selectInMemory((RoutePlanner.straightLineNow(DemoRoute.START, DemoRoute.END) as io.github.amitmi1.gpsdrivesim.route.PlanResult.Ok).route)
    }

    @After
    fun tearDown() {
        context.startService(SimulationService.stopIntent(context))
        waitUntil(5_000) { SimRepository.state.value.phase !in setOf(SimPhase.Running, SimPhase.Arrived, SimPhase.Holding) }
        scenario?.close()
        SimControls.update { DriveSettings() }
        SimControls.resetPlayback()
    }

    @Test
    fun gpsProviderDeliversMovingMockLocations() {
        setMockLocationApp(allowed = true)
        startDrive()

        val fixes = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 8_000)

        assertTrue("expected about 8 fixes at 1 Hz, got ${fixes.size}", fixes.size in 5..12)
        for (l in fixes) {
            assertTrue("location not flagged as mock", isMock(l))
            assertEquals(5f, l.accuracy, 0.01f)
            assertTrue("elapsedRealtimeNanos is stale", abs(SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) < 15_000_000_000L)
            assertTrue("time is not wall-clock time", abs(System.currentTimeMillis() - l.time) < 15_000)
            assertTrue(l.hasAltitude())
            assertTrue(l.hasSpeed())
        }
        // Speed grows gently from standstill (about 2 m/s²) and never exceeds 50 km/h.
        for (i in 1 until fixes.size) {
            val dt = (fixes[i].elapsedRealtimeNanos - fixes[i - 1].elapsedRealtimeNanos) / 1e9
            val dv = fixes[i].speed - fixes[i - 1].speed
            assertTrue("acceleration ${dv / dt} m/s² too high", dv / dt <= 2.5)
            assertTrue(fixes[i].speed <= 50 / 3.6 + 0.01)
        }
        assertTrue("car did not speed up", fixes.last().speed > fixes.first().speed)

        // Positions move away from the start, in order, along the route's heading.
        val start = DemoRoute.START
        val distances = fixes.map { Geo.distance(start, GeoPoint(it.latitude, it.longitude)) }
        for (i in 1 until distances.size) assertTrue("position went backwards", distances[i] >= distances[i - 1] - 0.01)
        assertTrue("did not move", distances.last() > 10)
        val routeBearing = Geo.bearing(DemoRoute.START, DemoRoute.END)
        val moving = fixes.last { it.hasBearing() }
        assertEquals(routeBearing, moving.bearing.toDouble(), 1.0)
    }

    @Test
    fun networkProviderAlsoReceivesMockLocations() {
        setMockLocationApp(allowed = true)
        startDrive()
        val fixes = collectPlatformFixes(LocationManager.NETWORK_PROVIDER, durationMs = 4_000)
        assertTrue("no network fixes", fixes.size >= 2)
        assertTrue(fixes.all(::isMock))
    }

    @SuppressLint("MissingPermission")
    @Test
    fun fusedProviderReceivesMockLocations() {
        assumeTrue(
            "Google Play services not available on this device",
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS,
        )
        setMockLocationApp(allowed = true)
        startDrive()

        val client = LocationServices.getFusedLocationProviderClient(context)
        val fixes = Collections.synchronizedList(mutableListOf<Location>())
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                fixes.addAll(result.locations)
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000).build()
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        SystemClock.sleep(6_000)
        client.removeLocationUpdates(callback)

        assertTrue("no fused fixes", fixes.size >= 2)
        assertTrue(fixes.all(::isMock))
        val start = DemoRoute.START
        val last = fixes.last()
        assertTrue("fused location is not on the simulated route", Geo.distance(start, GeoPoint(last.latitude, last.longitude)) < 1_000)
    }

    @Test
    fun reportsClearErrorWhenNotMockLocationApp() {
        setMockLocationApp(allowed = false)
        try {
            startService()
            assertTrue(
                "expected NotMockLocationApp error, state=${SimRepository.state.value}",
                waitUntil(10_000) { SimRepository.state.value.error == SimError.NotMockLocationApp },
            )
            assertEquals(SimPhase.Error, SimRepository.state.value.phase)
        } finally {
            setMockLocationApp(allowed = true)
        }
    }

    @Test
    fun reportsClearErrorWhenNoRouteIsSelected() {
        setMockLocationApp(allowed = true)
        RouteStore.selectInMemory(null)
        startService()
        assertTrue(
            "expected NoRoute error, state=${SimRepository.state.value}",
            waitUntil(10_000) { SimRepository.state.value.error == SimError.NoRoute },
        )
    }

    @Test
    fun drivesAnImportedGpxTrackWithItsElevation() {
        val gpx = """<?xml version="1.0"?>
            <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
              <trk><name>Test hill</name><trkseg>
                <trkpt lat="32.0700" lon="34.7800"><ele>100</ele></trkpt>
                <trkpt lat="32.0720" lon="34.7800"><ele>120</ele></trkpt>
                <trkpt lat="32.0720" lon="34.7830"><ele>140</ele></trkpt>
              </trkseg></trk>
            </gpx>"""
        val track = GpxParser.parse(gpx)
        RouteStore.selectInMemory(PlannedRoute(track.name!!, RouteSource.Gpx, track.points))
        setMockLocationApp(allowed = true)
        startDrive()
        assertEquals("Test hill", SimRepository.state.value.routeName)

        val fixes = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 6_000)
        assertTrue("no fixes", fixes.size >= 4)
        // First leg heads due north and climbs from 100 m toward 120 m.
        val last = fixes.last()
        assertEquals(34.7800, last.longitude, 1e-5)
        assertTrue("latitude ${last.latitude} not on first leg", last.latitude > 32.0700 && last.latitude < 32.0720)
        assertTrue("altitude ${last.altitude} not interpolated from GPX", last.altitude > 100.0 && last.altitude < 120.0)
        assertEquals(0.0, fixes.last { it.hasBearing() }.bearing.toDouble(), 1.0)
    }

    /** One real request to the routing server configured by default (the public OSRM demo server). */
    @Test
    fun routesByRoadThroughTheOsrmServer() {
        val router = OsrmRouter(OsrmRouter.DEMO_SERVER, UrlConnectionFetcher())
        val result = router.route(DemoRoute.START, DemoRoute.END)
        if (result is RoutingResult.Failure && result.error is RoutingError.Network) {
            assumeTrue("No network on this device: ${result.error.userMessage}", false)
        }
        assertTrue("routing failed: ${(result as? RoutingResult.Failure)?.error?.userMessage}", result is RoutingResult.Success)
        val path = (result as RoutingResult.Success).path
        assertTrue("too few points: ${path.points.size}", path.points.size >= 10)
        assertTrue("implausible distance ${path.distanceMeters}", path.distanceMeters in 2_500.0..10_000.0)
        assertTrue(Geo.distance(DemoRoute.START, path.points.first()) < 300)
        assertTrue(Geo.distance(DemoRoute.END, path.points.last()) < 300)
    }

    // ---- Step 4: live controls ----

    @Test
    fun targetSpeedCanChangeWhileDriving() {
        setMockLocationApp(allowed = true)
        startDrive()
        SystemClock.sleep(8_000) // about 50 km/h by now
        SimControls.update { it.copy(targetSpeedKmh = 20.0) }

        val fixes = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 8_000)
        assertTrue("too few fixes: ${fixes.size}", fixes.size >= 6)
        for (i in 1 until fixes.size) {
            val dt = (fixes[i].elapsedRealtimeNanos - fixes[i - 1].elapsedRealtimeNanos) / 1e9
            val dv = fixes[i].speed - fixes[i - 1].speed
            assertTrue("deceleration ${-dv / dt} m/s² too sharp", -dv / dt <= 2.5)
        }
        assertEquals(20 / 3.6, fixes.last().speed.toDouble(), 0.3)
        assertEquals(20.0, SimRepository.state.value.targetSpeedKmh, 0.01)
    }

    @Test
    fun instantAccelerationJumpsToTheTargetSpeed() {
        setMockLocationApp(allowed = true)
        SimControls.update { it.copy(acceleration = Acceleration.Instant, targetSpeedKmh = 80.0, slowInCurves = false) }
        startDrive()
        val fast = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 3_500)
        val moving = fast.filter { it.speed > 0f }
        assertTrue("too few moving fixes: ${moving.size}", moving.size >= 2)
        // The first fix after the start is already at the target: no build-up.
        assertEquals(80 / 3.6, moving.first().speed.toDouble(), 0.05)

        SimControls.update { it.copy(targetSpeedKmh = 30.0) }
        SystemClock.sleep(1_200)
        val slow = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 2_500)
        assertTrue("too few fixes: ${slow.size}", slow.isNotEmpty())
        slow.forEach { assertEquals(30 / 3.6, it.speed.toDouble(), 0.05) }
    }

    @Test
    fun pauseHoldsPositionAndResumeMovesOn() {
        setMockLocationApp(allowed = true)
        startDrive()
        SystemClock.sleep(4_000)
        SimControls.setPaused(true)
        assertTrue(waitUntil(3_000) { SimRepository.state.value.paused })
        SystemClock.sleep(1_200)

        val held = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 3_500)
        assertTrue("fixes must keep coming while paused, got ${held.size}", held.size >= 2)
        val first = held.first()
        for (l in held) {
            assertEquals(0f, l.speed, 0.01f)
            assertTrue("moved while paused", Geo.distance(GeoPoint(first.latitude, first.longitude), GeoPoint(l.latitude, l.longitude)) < 0.01)
        }

        SimControls.setPaused(false)
        SystemClock.sleep(3_000)
        val moved = SimRepository.state.value.fix!!
        assertTrue("did not move after resume", Geo.distance(GeoPoint(first.latitude, first.longitude), GeoPoint(moved.lat, moved.lon)) > 2)
    }

    @Test
    fun publishesAtFiveHzWithConfiguredAccuracy() {
        SimControls.update { it.copy(updateHz = 5, accuracyMeters = 12f) }
        setMockLocationApp(allowed = true)
        startDrive()
        SystemClock.sleep(1_000)
        val fixes = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 4_000)
        assertTrue("expected about 20 fixes at 5 Hz, got ${fixes.size}", fixes.size in 15..25)
        assertTrue(fixes.all { abs(it.accuracy - 12f) < 0.01f })
        val gaps = (1 until fixes.size).map { (fixes[it].elapsedRealtimeNanos - fixes[it - 1].elapsedRealtimeNanos) / 1e6 }
        assertEquals("mean gap ms", 200.0, gaps.average(), 40.0)
    }

    @Test
    fun restartDrivesFromTheBeginning() {
        setMockLocationApp(allowed = true)
        startDrive()
        SystemClock.sleep(6_000)
        val before = SimRepository.state.value.fix!!.distanceDoneMeters
        assertTrue("did not move: $before", before > 20)
        SimControls.requestRestart()
        assertTrue(
            "no restart, state=${SimRepository.state.value}",
            waitUntil(3_000) { (SimRepository.state.value.fix?.distanceDoneMeters ?: before) < 10 },
        )
        assertEquals(SimPhase.Running, SimRepository.state.value.phase)
    }

    /** A 300 m leg north, a right-angle bend, then 600 m east, driven at 100 km/h in fast-forward. */
    @Test
    fun slowsDownForBendAndFastForwardReachesTheEnd() {
        val a = GeoPoint(32.0700, 34.7800)
        val b = GeoPoint(32.07270, 34.7800)
        val c = GeoPoint(32.07270, 34.78636)
        val points = Route.straight(a, b, 10.0).points + Route.straight(b, c, 10.0).points.drop(1)
        RouteStore.selectInMemory(PlannedRoute("Bend", RouteSource.StraightLine, points))
        SimControls.update { it.copy(targetSpeedKmh = 100.0, slowInCurves = true, timeMultiplier = 10, updateHz = 5) }
        setMockLocationApp(allowed = true)
        startDrive()

        val states = mutableListOf<SimState>()
        val startReal = SystemClock.elapsedRealtime()
        while (SimRepository.state.value.phase != SimPhase.Arrived && SystemClock.elapsedRealtime() - startReal < 20_000) {
            states += SimRepository.state.value
            SystemClock.sleep(50)
        }
        val realSeconds = (SystemClock.elapsedRealtime() - startReal) / 1000.0
        assertEquals("did not arrive in time", SimPhase.Arrived, SimRepository.state.value.phase)
        val simSeconds = SimRepository.state.value.fix!!.elapsedSeconds
        assertTrue("fast-forward not applied: sim $simSeconds s in real $realSeconds s", simSeconds > realSeconds * 5)

        val fixes = states.mapNotNull { it.fix }
        assertTrue("never near top speed", fixes.maxOf { it.speedMps } > 22.0)
        assertTrue("speed above target", fixes.all { it.speedMps <= 100 / 3.6 + 0.01 })
        val nearBend = fixes.filter { it.distanceDoneMeters in 240.0..360.0 }
        assertTrue("no samples near the bend", nearBend.isNotEmpty())
        assertTrue("did not slow for the bend: ${nearBend.map { it.speedMps }}", nearBend.minOf { it.speedMps } < 15.0)
        assertTrue("curve limit never shown", states.any { it.curveLimitKmh != null })
    }

    // ---- Step 5: noise and test scenarios ----

    private fun offRoute(l: Location): Double =
        RouteStore.selected.value!!.route.project(GeoPoint(l.latitude, l.longitude)).offMeters

    @Test
    fun noiseMovesFixesSlightlyOffTheRoute() {
        SimControls.update { it.copy(noiseMeters = 5f) }
        setMockLocationApp(allowed = true)
        startDrive()
        val fixes = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 8_000)
        assertTrue("too few fixes: ${fixes.size}", fixes.size >= 5)
        val offs = fixes.map(::offRoute)
        assertTrue("noise not applied: $offs", offs.max() > 1.0)
        assertTrue("noise too large: $offs", offs.max() < 30.0)
        assertTrue(fixes.all(::isMock))
    }

    @SuppressLint("MissingPermission")
    @Test
    fun signalGapStopsFixesThenTheyResume() {
        setMockLocationApp(allowed = true)
        startDrive()
        // Listen from before the gap, so that the fix before it and the one after are both seen.
        val received = Collections.synchronizedList(mutableListOf<Location>())
        val listener = LocationListener { received.add(it) }
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
        SystemClock.sleep(3_000)
        SimControls.trigger(Scenario.SignalGap(5.0))
        SystemClock.sleep(9_000)
        locationManager.removeUpdates(listener)
        val fixes = received.toList()
        val gaps = (1 until fixes.size).map { (fixes[it].elapsedRealtimeNanos - fixes[it - 1].elapsedRealtimeNanos) / 1e9 }
        assertTrue("no gap of about 5 s: $gaps", gaps.any { it in 4.5..7.0 })
        assertTrue("fixes did not resume", fixes.size >= 3)
        // The car kept driving during the gap: the fix after it is far ahead of the one before.
        val i = gaps.indexOfFirst { it >= 4.5 }
        val jump = Geo.distance(GeoPoint(fixes[i].latitude, fixes[i].longitude), GeoPoint(fixes[i + 1].latitude, fixes[i + 1].longitude))
        assertTrue("car did not move during the gap: $jump m", jump > 30)
    }

    @Test
    fun accuracyDegradationRaisesReportedAccuracyThenRecovers() {
        setMockLocationApp(allowed = true)
        startDrive()
        SimControls.trigger(Scenario.AccuracyDegradation(4.0, 40f))
        val fixes = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 9_000)
        val acc = fixes.map { it.accuracy }
        assertTrue("never degraded: $acc", acc.count { abs(it - 40f) < 0.01f } >= 2)
        assertEquals("did not recover: $acc", 5f, acc.last(), 0.01f)
    }

    @SuppressLint("MissingPermission")
    @Test
    fun positionJumpMovesExactlyOneFix() {
        setMockLocationApp(allowed = true)
        startDrive()
        SystemClock.sleep(2_000)
        val fixes = Collections.synchronizedList(mutableListOf<Location>())
        val listener = LocationListener { fixes.add(it) }
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
        SystemClock.sleep(1_500)
        SimControls.trigger(Scenario.PositionJump(100.0))
        SystemClock.sleep(4_000)
        locationManager.removeUpdates(listener)
        val offs = fixes.toList().map(::offRoute)
        assertEquals("expected one jumped fix: $offs", 1, offs.count { it > 80 })
        assertEquals("other fixes must stay on the road: $offs", offs.size - 1, offs.count { it < 1.0 })
    }

    @Test
    fun standstillStopsTheCarThenItDrivesOn() {
        setMockLocationApp(allowed = true)
        startDrive()
        SystemClock.sleep(8_000)
        SimControls.trigger(Scenario.Standstill(4.0))
        val samples = mutableListOf<Pair<Double, Double>>() // elapsed, speed
        val end = SystemClock.elapsedRealtime() + 18_000
        while (SystemClock.elapsedRealtime() < end) {
            SimRepository.state.value.fix?.let { samples += it.elapsedSeconds to it.speedMps }
            SystemClock.sleep(200)
        }
        val stopped = samples.filter { it.second < 0.01 }
        assertTrue("never stopped", stopped.isNotEmpty())
        val stoodFor = stopped.last().first - stopped.first().first
        assertTrue("stood for $stoodFor s", stoodFor in 3.0..5.5)
        assertTrue("did not drive on", samples.last().second > 2.0)
        for (i in 1 until samples.size) {
            val dt = samples[i].first - samples[i - 1].first
            if (dt > 0) assertTrue("braked too hard", (samples[i - 1].second - samples[i].second) / dt <= 2.5)
        }
    }

    @Test
    fun teleportHoldsTheSpotAndMovesWhenAsked() {
        setMockLocationApp(allowed = true)
        val first = GeoPoint(32.0853, 34.7818)
        SimControls.teleportTo(first)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        ContextCompat.startForegroundService(context, SimulationService.holdIntent(context))
        assertTrue(
            "teleport did not start, state=${SimRepository.state.value}",
            waitUntil(10_000) { SimRepository.state.value.phase == SimPhase.Holding },
        )
        SystemClock.sleep(1_200)

        val held = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 3_500)
        assertTrue("fixes must keep coming while holding, got ${held.size}", held.size >= 2)
        for (l in held) {
            assertTrue("location not flagged as mock", isMock(l))
            assertEquals(0f, l.speed, 0.01f)
            assertTrue("not at the teleport point", Geo.distance(first, GeoPoint(l.latitude, l.longitude)) < 0.5)
        }

        // A new point while holding moves there on the next tick, without restarting.
        val second = GeoPoint(31.7683, 35.2137)
        SimControls.teleportTo(second)
        SystemClock.sleep(1_500)
        val moved = collectPlatformFixes(LocationManager.GPS_PROVIDER, durationMs = 2_500)
        assertTrue(moved.isNotEmpty())
        assertTrue("did not move to the new point", Geo.distance(second, GeoPoint(moved.last().latitude, moved.last().longitude)) < 0.5)
        assertEquals(SimPhase.Holding, SimRepository.state.value.phase)
    }

    @Test
    fun quickStartStopEndsCleanEveryTime() {
        setMockLocationApp(allowed = true)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        repeat(20) { i ->
            ContextCompat.startForegroundService(context, SimulationService.startIntent(context))
            assertTrue("run $i did not start", waitUntil(10_000) { SimRepository.state.value.phase == SimPhase.Running })
            // Stop at different points of the tick.
            SystemClock.sleep((i * 37L) % 260)
            context.startService(SimulationService.stopIntent(context))
            assertTrue(
                "run $i did not stop cleanly: ${SimRepository.state.value.phase} ${SimRepository.state.value.errorDetail}",
                waitUntil(5_000) { SimRepository.state.value.phase == SimPhase.Idle },
            )
        }
        SystemClock.sleep(1_500)
        assertEquals("a tick ran after Stop", SimPhase.Idle, SimRepository.state.value.phase)
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        assertTrue("notification left after Stop", nm.activeNotifications.isEmpty())
    }

    private fun startDrive() {
        startService()
        assertTrue(
            "service did not start, state=${SimRepository.state.value}",
            waitUntil(10_000) { SimRepository.state.value.phase == SimPhase.Running },
        )
    }

    private fun startService() {
        // A foreground service may only be started while the app is in front.
        scenario = ActivityScenario.launch(MainActivity::class.java)
        ContextCompat.startForegroundService(context, SimulationService.startIntent(context))
    }

    @SuppressLint("MissingPermission")
    private fun collectPlatformFixes(provider: String, durationMs: Long): List<Location> {
        val fixes = Collections.synchronizedList(mutableListOf<Location>())
        val listener = LocationListener { fixes.add(it) }
        locationManager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
        SystemClock.sleep(durationMs)
        locationManager.removeUpdates(listener)
        return fixes.toList()
    }

    private fun setMockLocationApp(allowed: Boolean) {
        val mode = if (allowed) "allow" else "deny"
        shell("appops set ${context.packageName} android:mock_location $mode")
    }

    private fun shell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        // Reading to the end waits for the command to finish.
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { String(it.readBytes()) }
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return true
            SystemClock.sleep(100)
        }
        return condition()
    }

    @Suppress("DEPRECATION")
    private fun isMock(l: Location) = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider
}

/** A straight ~3 km line used by the device tests. */
object DemoRoute {
    val START = GeoPoint(32.0700, 34.7800)
    val END = GeoPoint(32.0950, 34.7900)
}
