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
import io.github.amitmi1.gpsdrivesim.core.Geo
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.service.DemoRoute
import io.github.amitmi1.gpsdrivesim.service.SimError
import io.github.amitmi1.gpsdrivesim.service.SimPhase
import io.github.amitmi1.gpsdrivesim.service.SimRepository
import io.github.amitmi1.gpsdrivesim.service.SimulationService
import org.junit.After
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

    @After
    fun tearDown() {
        context.startService(SimulationService.stopIntent(context))
        waitUntil(5_000) { SimRepository.state.value.phase != SimPhase.Running && SimRepository.state.value.phase != SimPhase.Arrived }
        scenario?.close()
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

    private fun shell(command: String) {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        // Reading to the end waits for the command to finish.
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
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
