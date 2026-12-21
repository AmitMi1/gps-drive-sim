package io.github.amitmi1.gpsdrivesim.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.MockLocationAppCheck
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import io.github.amitmi1.gpsdrivesim.service.FusedStatus
import io.github.amitmi1.gpsdrivesim.service.SimControls
import io.github.amitmi1.gpsdrivesim.service.SimError
import io.github.amitmi1.gpsdrivesim.service.SimPhase
import io.github.amitmi1.gpsdrivesim.service.SimRepository
import io.github.amitmi1.gpsdrivesim.service.SimulationService
import java.util.Locale

/** Main screen: map, route input, playback and speed controls, and what is being published. */
@Composable
fun StatusScreen() {
    val context = LocalContext.current
    val state by SimRepository.state.collectAsStateWithLifecycle()
    var mockAppSelected by remember { mutableStateOf(MockLocationAppCheck.isSelected(context)) }
    var hasLocationPermission by remember { mutableStateOf(hasLocationPermission(context)) }

    LifecycleResumeEffect(Unit) {
        mockAppSelected = MockLocationAppCheck.isSelected(context)
        hasLocationPermission = hasLocationPermission(context)
        onPauseOrDispose { }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        hasLocationPermission = hasLocationPermission(context)
        if (hasLocationPermission) {
            ContextCompat.startForegroundService(context, SimulationService.startIntent(context))
        }
    }

    val selectedRoute by RouteStore.selected.collectAsStateWithLifecycle()
    val running = state.phase == SimPhase.Running || state.phase == SimPhase.Arrived
    val readBack = rememberGpsReadBack(enabled = running && hasLocationPermission)
    val input = rememberRouteInputState()
    var followCar by rememberSaveable { mutableStateOf(true) }
    val car = state.fix?.takeIf { running }?.let { GeoPoint(it.lat, it.lon) }

    // The app is English-only: keep it left-to-right even on RTL phones (Hebrew, Arabic), so that
    // values like "50 km/h" and "10×" are not mirrored.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
          Column(Modifier.safeDrawingPadding()) {
            // The map stays outside the scrolling area, so dragging it pans the map, not the page.
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                RouteMap(
                    modifier = Modifier.fillMaxSize(),
                    route = selectedRoute?.points,
                    start = input.start,
                    destination = input.destination,
                    car = car,
                    followCar = followCar && car != null,
                    // Start and destination are fixed while driving.
                    onTap = { p -> if (!running) input.setFromMap(p) },
                )
                FilterChip(
                    selected = followCar,
                    onClick = { followCar = !followCar },
                    label = { Text("Follow car") },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("GPS Drive Sim", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (running) "Driving. Changes below apply right away. Switch to the app you are testing: " +
                        "the drive keeps going in the background, also with the screen off."
                    else "Makes this phone believe it is driving along a route, to test navigation and driving " +
                        "apps without leaving your desk.\n" +
                        "1. Choose a start and a destination.  2. Make a route.  3. Press Start, then open the " +
                        "app you want to test.",
                    style = MaterialTheme.typography.bodySmall,
                )

                val lostMockApp = state.error == SimError.NotMockLocationApp && state.phase == SimPhase.Error
                if (!mockAppSelected || lostMockApp) {
                    ErrorCard(
                        title = if (lostMockApp && mockAppSelected) "The drive stopped: Android refused the simulated location"
                        else if (lostMockApp) "The drive stopped: another app is now the mock location app"
                        else "One-time setup: choose GPS Drive Sim as the mock location app",
                        body = "Android only accepts simulated locations from one app, chosen in Developer options. " +
                            "Tap the button, find \u201cSelect mock location app\u201d and choose GPS Drive Sim.",
                        info = "Don't see Developer options? Turn them on: Settings > About phone > Software " +
                            "information > tap \u201cBuild number\u201d seven times (on some phones Build number is " +
                            "directly under About phone). Developer options then appear at the bottom of Settings.",
                        action = "Open Developer options",
                        onAction = { context.startActivity(MockLocationAppCheck.developerOptionsIntent()) },
                    )
                }
                if (state.phase == SimPhase.Error && state.error != SimError.NotMockLocationApp) {
                    val (title, body) = when (state.error) {
                        SimError.MissingLocationPermission -> "The drive needs location permission" to
                            "Android only lets an app run a location service if it has location permission. " +
                            "Press Start again and allow location."
                        SimError.NoRoute -> "No route chosen" to "Make a route first, then press Start."
                        else -> "The drive stopped unexpectedly" to
                            ("Press Start to try again." + (state.errorDetail?.let { "\nDetails: $it" } ?: ""))
                    }
                    ErrorCard(title = title, body = body, info = null, action = null, onAction = {})
                }

                RoutePlanningCard(enabled = !running, input = input)

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !running && selectedRoute != null,
                        onClick = {
                            SimControls.resetPlayback()
                            val permissions = buildList {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            permissionLauncher.launch(permissions.toTypedArray())
                        },
                    ) { Text("Start") }
                    FilledTonalButton(
                        enabled = state.phase == SimPhase.Running,
                        onClick = { SimControls.setPaused(!state.paused) },
                    ) { Text(if (state.paused) "Resume" else "Pause") }
                    OutlinedButton(
                        enabled = running,
                        onClick = { context.startService(SimulationService.stopIntent(context)) },
                    ) { Text("Stop") }
                    OutlinedButton(
                        enabled = running,
                        onClick = { SimControls.requestRestart() },
                    ) { Text("Restart") }
                }
                if (!running && selectedRoute == null) {
                    Text("Start becomes available once there is a route.", style = MaterialTheme.typography.bodySmall)
                }

                DriveControlsCard()

                TestScenariosCard(running = state.phase == SimPhase.Running, active = state.scenario?.takeIf { running })

                InfoCard(
                    "Drive status",
                    "What the simulated car is doing right now. These are its true values: with GPS noise or a " +
                        "test scenario on, the locations other apps receive differ from them on purpose.",
                ) {
                    Line("State", when {
                        state.paused && state.phase == SimPhase.Running -> "Paused"
                        state.phase == SimPhase.Running -> "Driving"
                        state.phase == SimPhase.Arrived -> "Arrived (stays here until you press Stop)"
                        state.phase == SimPhase.Error -> "Stopped by a problem"
                        else -> "Not driving"
                    })
                    if (running) state.routeName?.let { Line("Route", it) }
                    val fix = state.fix
                    if (fix != null) {
                        Line("Position", String.format(Locale.US, "%.6f, %.6f", fix.lat, fix.lon))
                        Line("Speed", String.format(Locale.US, "%.1f km/h (target %.0f)", fix.speedMps * 3.6, state.targetSpeedKmh))
                        Line("Heading", String.format(Locale.US, "%s (%.0f°)", compass(fix.bearingDeg), fix.bearingDeg))
                        Line("Driven / left", String.format(Locale.US, "%.2f / %.2f km", fix.distanceDoneMeters / 1000, fix.distanceLeftMeters / 1000))
                        Line("Driving time", formatDuration(fix.elapsedSeconds))
                        Line("Time to destination", state.etaSeconds?.let { formatDuration(it) } ?: if (state.paused || state.targetSpeedKmh == 0.0) "not moving" else "calculating…")
                        state.curveLimitKmh?.let { Line("Bend ahead", String.format(Locale.US, "slowing to %.0f km/h", it)) }
                        if (state.timeMultiplier > 1) Line("Fast-forward", "${state.timeMultiplier}× (not real time)")
                        if (state.noiseMeters > 0f) Line("GPS noise", String.format(Locale.US, "±%.0f m", state.noiseMeters))
                        state.scenario?.let { Line("Test scenario", it.label) }
                        if (!state.lastFixPublished) Line("Locations", "held back (signal gap)")
                    }
                    Line("Locations sent", state.fixesPublished.toString())
                    Line("Updates", String.format(Locale.US, "%d per second, accuracy %.0f m", state.updateHz, state.accuracyMeters))
                }

                InfoCard(
                    "Where the locations go",
                    "Apps get their location from different sources. GPS Drive Sim feeds all of them: the GPS " +
                        "source, the network source (Wi-Fi and cell towers), and Google's fused location, which " +
                        "most apps use and which needs Google Play services. If an app does not move with the " +
                        "drive, check that Google fused location says \u201creceiving the drive\u201d.",
                ) {
                    Line("Mock location app", if (mockAppSelected) "GPS Drive Sim" else "NOT this app")
                    Line("Location permission", if (hasLocationPermission) "granted" else "not granted yet")
                    Line("GPS and network", if (running) "receiving the drive" else "off")
                    Line("Google fused location", when (state.fusedStatus) {
                        FusedStatus.Off -> "off"
                        FusedStatus.Starting -> "starting…"
                        FusedStatus.Active -> "receiving the drive"
                        FusedStatus.Unavailable -> "not available (no Google Play services)"
                        FusedStatus.Failed -> "failed: apps using it won't see the drive"
                    })
                }

                InfoCard(
                    "Check: what other apps see",
                    "The location Android's GPS reports right now, read the same way any other app reads it. " +
                        "If it moves with the car, the drive is reaching other apps. \u201cMarked as simulated\u201d " +
                        "is Android's own mock flag: apps can always check it, and GPS Drive Sim does not hide it.",
                ) {
                    val l = readBack
                    if (l == null) {
                        Text(if (running) "Waiting for the first location…" else "Start a drive to see it here.")
                    } else {
                        Line("Position", String.format(Locale.US, "%.6f, %.6f", l.latitude, l.longitude))
                        Line("Speed", String.format(Locale.US, "%.1f km/h", l.speed * 3.6))
                        Line("Accuracy", String.format(Locale.US, "%.0f m", l.accuracy))
                        Line("Marked as simulated", if (isMock(l)) "yes" else "no")
                    }
                }
            }
          }
        }
    }
    }
}

/** Listens to the platform GPS provider while [enabled], to show that the mock fixes arrive. */
@SuppressLint("MissingPermission")
@Composable
private fun rememberGpsReadBack(enabled: Boolean): Location? {
    val context = LocalContext.current
    var last by remember { mutableStateOf<Location?>(null) }
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val lm = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { last = it }
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
        } catch (e: RuntimeException) {
            // Provider missing or permission revoked: the card simply shows nothing.
        }
        onDispose { lm.removeUpdates(listener) }
    }
    return last
}

@Composable
private fun InfoCard(title: String, info: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TitleWithInfo(title, info)
            content()
        }
    }
}

@Composable
private fun ErrorCard(title: String, body: String, info: String?, action: String?, onAction: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            if (body.isNotEmpty()) Text(body)
            if (info != null) MoreInfo("Can't find it?", info)
            if (action != null) Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.padding(end = 12.dp))
        Text(value, Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
private fun isMock(l: Location) = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider

/** Compass direction for a bearing in degrees: N, NE, E, … */
private fun compass(deg: Double): String =
    listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]

private fun formatDuration(seconds: Double): String {
    val s = seconds.toLong()
    return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
}
