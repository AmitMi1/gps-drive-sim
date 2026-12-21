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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.MockLocationAppCheck
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.route.RouteStore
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
    val zone by SimControls.zone.collectAsStateWithLifecycle()
    val zoneLine = remember(selectedRoute, zone) {
        val r = selectedRoute?.route
        val z = zone
        if (r != null && z != null && z.startMeters < r.lengthMeters) r.slice(z.startMeters, z.endMeters) else null
    }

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
                    zone = zoneLine,
                    followCar = followCar && car != null,
                    onTap = { p ->
                        // Start and destination are fixed while driving; the zone can still be set.
                        val zoneTap = input.tapTarget == TapTarget.ZoneStart || input.tapTarget == TapTarget.ZoneEnd
                        if (!running || zoneTap) input.setFromMap(p) { selectedRoute?.route?.project(it)?.alongMeters }
                    },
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
                    if (running) "Driving. Speed and output settings apply right away."
                    else "Tap the map, search a place or type coordinates; pick a route; then Start.",
                    style = MaterialTheme.typography.bodySmall,
                )

                if (!mockAppSelected || state.error == SimError.NotMockLocationApp && state.phase == SimPhase.Error) {
                    ErrorCard(
                        title = "Not selected as mock location app",
                        body = "Open Developer options > Select mock location app and choose GPS Drive Sim.",
                        action = "Open Developer options",
                        onAction = { context.startActivity(MockLocationAppCheck.developerOptionsIntent()) },
                    )
                }
                if (state.phase == SimPhase.Error && state.error != SimError.NotMockLocationApp) {
                    ErrorCard(
                        title = "Simulation stopped: ${state.error}",
                        body = state.errorDetail ?: "",
                        action = null,
                        onAction = {},
                    )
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

                DriveControlsCard()

                TestScenariosCard(running = state.phase == SimPhase.Running, active = state.scenario?.takeIf { running })

                ZoneCard(route = selectedRoute, input = input, status = state.zone, running = running)

                InfoCard("Simulation") {
                    Line("State", if (state.paused && state.phase == SimPhase.Running) "Paused" else state.phase.name)
                    if (running) state.routeName?.let { Line("Route", it) }
                    val fix = state.fix
                    if (fix != null) {
                        Line("Position", String.format(Locale.US, "%.6f, %.6f", fix.lat, fix.lon))
                        Line("Speed", String.format(Locale.US, "%.1f km/h (target %.0f)", fix.speedMps * 3.6, state.targetSpeedKmh))
                        Line("Bearing", String.format(Locale.US, "%.1f°", fix.bearingDeg))
                        Line("Done / left", String.format(Locale.US, "%.2f / %.2f km", fix.distanceDoneMeters / 1000, fix.distanceLeftMeters / 1000))
                        Line("Driving time", formatDuration(fix.elapsedSeconds))
                        Line("ETA", state.etaSeconds?.let { formatDuration(it) } ?: if (state.paused || state.targetSpeedKmh == 0.0) "stopped" else "…")
                        state.curveLimitKmh?.let { Line("Curve ahead", String.format(Locale.US, "limit %.0f km/h", it)) }
                        if (state.timeMultiplier > 1) Line("Time multiplier", "${state.timeMultiplier}× (fast-forward)")
                        if (state.noiseMeters > 0f) Line("GPS noise", String.format(Locale.US, "±%.0f m", state.noiseMeters))
                        state.scenario?.let { Line("Scenario", it.label) }
                        if (!state.lastFixPublished) Line("Output", "no fixes (signal gap)")
                    }
                    Line("Fixes published", state.fixesPublished.toString())
                    Line("Update rate", "${state.updateHz} Hz, accuracy ${state.accuracyMeters} m")
                }

                InfoCard("Mock providers") {
                    Line("Mock location app", if (mockAppSelected) "selected" else "NOT selected")
                    Line("Location permission", if (hasLocationPermission) "granted" else "not granted")
                    Line("GPS + network test providers", if (running) "active" else "off")
                    Line("Google fused provider", state.fusedStatus.name)
                }

                InfoCard("Read back from GPS provider") {
                    val l = readBack
                    if (l == null) {
                        Text("No location received yet.")
                    } else {
                        Line("Position", String.format(Locale.US, "%.6f, %.6f", l.latitude, l.longitude))
                        Line("Speed", String.format(Locale.US, "%.1f km/h", l.speed * 3.6))
                        Line("Accuracy", "${l.accuracy} m")
                        Line("Flagged as mock", isMock(l).toString())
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
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun ErrorCard(title: String, body: String, action: String?, onAction: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            if (body.isNotEmpty()) Text(body)
            if (action != null) Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label)
        Text(value)
    }
}

private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
private fun isMock(l: Location) = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider

private fun formatDuration(seconds: Double): String {
    val s = seconds.toLong()
    return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
}
