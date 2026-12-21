package io.github.amitmi1.gpsdrivesim.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.core.Coordinates
import io.github.amitmi1.gpsdrivesim.core.OsrmRouter
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import io.github.amitmi1.gpsdrivesim.route.PlanResult
import io.github.amitmi1.gpsdrivesim.route.RoutePlanner
import io.github.amitmi1.gpsdrivesim.route.RouteSource
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Step 3 route input: start and destination as typed coordinates, routed by road (OSRM) or as a
 * straight line, or a GPX file. Map tap and place search come with the map in step 4.
 */
@Composable
fun RoutePlanningCard(enabled: Boolean) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val scope = rememberCoroutineScope()
    val selected by RouteStore.selected.collectAsStateWithLifecycle()

    var startText by remember { mutableStateOf(settings.lastStart) }
    var destText by remember { mutableStateOf(settings.lastDestination) }
    var serverUrl by remember { mutableStateOf(settings.osrmBaseUrl) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<PlanResult.Failed?>(null) }

    val start = Coordinates.parse(startText)
    val dest = Coordinates.parse(destText)

    fun apply(result: PlanResult) {
        when (result) {
            is PlanResult.Ok -> {
                RouteStore.select(context, result.route)
                error = null
            }
            is PlanResult.Failed -> error = result
        }
    }

    val gpxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                apply(RoutePlanner.fromGpx(context, uri))
                busy = false
            }
        }
    }

    fun routeByRoad() {
        if (start == null || dest == null) return
        settings.lastStart = startText
        settings.lastDestination = destText
        settings.osrmBaseUrl = serverUrl
        busy = true
        scope.launch {
            apply(RoutePlanner.byRoad(serverUrl, start, dest))
            busy = false
        }
    }

    fun straightLine() {
        if (start == null || dest == null) return
        settings.lastStart = startText
        settings.lastDestination = destText
        apply(RoutePlanner.straightLine(start, dest))
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Route", fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = startText,
                onValueChange = { startText = it },
                label = { Text("Start (lat, lon)") },
                placeholder = { Text("32.0700, 34.7800") },
                isError = startText.isNotBlank() && start == null,
                singleLine = true,
                enabled = enabled && !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = destText,
                onValueChange = { destText = it },
                label = { Text("Destination (lat, lon)") },
                placeholder = { Text("32.0950, 34.7900") },
                isError = destText.isNotBlank() && dest == null,
                singleLine = true,
                enabled = enabled && !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = enabled && !busy && start != null && dest != null, onClick = ::routeByRoad) { Text("Route by road") }
                OutlinedButton(enabled = enabled && !busy && start != null && dest != null, onClick = ::straightLine) { Text("Straight line") }
                OutlinedButton(enabled = enabled && !busy, onClick = { gpxPicker.launch(arrayOf("*/*")) }) { Text("Import GPX") }
            }
            if (busy) CircularProgressIndicator()

            error?.let { failed ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(failed.message)
                        if (failed.canFallBack) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(enabled = start != null && dest != null, onClick = ::straightLine) { Text("Use straight line") }
                                TextButton(onClick = { gpxPicker.launch(arrayOf("*/*")) }) { Text("Import GPX instead") }
                            }
                        }
                    }
                }
            }

            val route = selected
            if (route == null) {
                Text("No route selected.", style = MaterialTheme.typography.bodySmall)
            } else {
                Text("Selected: ${route.name}", style = MaterialTheme.typography.bodyMedium)
                Text(routeSummary(route.source, route.lengthMeters, route.points.size, route.estimatedDurationSeconds, route.hasElevation),
                    style = MaterialTheme.typography.bodySmall)
                if (route.source == RouteSource.Road) {
                    // Attribution requested by the OSRM demo server's usage policy.
                    Text("Route by OSRM · map data © OpenStreetMap contributors (ODbL)", style = MaterialTheme.typography.labelSmall)
                }
            }

            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("OSRM server URL") },
                isError = OsrmRouter.normalizeBaseUrl(serverUrl) == null,
                supportingText = {
                    Text(
                        if (serverUrl.trim().trimEnd('/') == OsrmRouter.DEMO_SERVER)
                            "Public demo server: light use only, car profile, no uptime guarantee."
                        else "Your own OSRM server.",
                    )
                },
                singleLine = true,
                enabled = enabled && !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun routeSummary(source: RouteSource, meters: Double, points: Int, duration: Double?, elevation: Boolean): String {
    val kind = when (source) {
        RouteSource.Road -> "road (OSRM)"
        RouteSource.StraightLine -> "straight line"
        RouteSource.Gpx -> "GPX"
    }
    val eta = duration?.let { String.format(Locale.US, ", OSRM estimate %d min", (it / 60).toInt()) } ?: ""
    val ele = if (elevation) ", with elevation" else ""
    return String.format(Locale.US, "%.2f km, %d points, %s%s%s", meters / 1000, points, kind, eta, ele)
}

