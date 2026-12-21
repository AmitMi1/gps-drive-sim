package io.github.amitmi1.gpsdrivesim.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.core.Coordinates
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.Place
import io.github.amitmi1.gpsdrivesim.core.SearchResult
import io.github.amitmi1.gpsdrivesim.core.OsrmRouter
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import io.github.amitmi1.gpsdrivesim.route.PlanResult
import io.github.amitmi1.gpsdrivesim.route.RoutePlanner
import io.github.amitmi1.gpsdrivesim.route.RouteSource
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import kotlinx.coroutines.launch
import java.util.Locale

enum class TapTarget { Start, Destination }

/** Start and destination text, shared by the text fields, the map and the place search. */
@Stable
class RouteInputState(
    startText: String,
    destText: String,
    tapTarget: TapTarget,
) {
    var startText by mutableStateOf(startText)
    var destText by mutableStateOf(destText)
    /** Which field the next map tap fills. */
    var tapTarget by mutableStateOf(tapTarget)

    val start: GeoPoint? get() = Coordinates.parse(startText)
    val destination: GeoPoint? get() = Coordinates.parse(destText)

    /** Fills the field chosen by [tapTarget]; after the start, the next tap sets the destination. */
    fun setFromMap(p: GeoPoint) {
        when (tapTarget) {
            TapTarget.Start -> { startText = format(p); tapTarget = TapTarget.Destination }
            TapTarget.Destination -> destText = format(p)
        }
    }

    fun set(target: TapTarget, p: GeoPoint) {
        if (target == TapTarget.Start) startText = format(p) else destText = format(p)
    }

    companion object {
        fun format(p: GeoPoint): String = String.format(Locale.US, "%.6f, %.6f", p.lat, p.lon)

        val Saver = listSaver<RouteInputState, String>(
            save = { listOf(it.startText, it.destText, it.tapTarget.name) },
            restore = { RouteInputState(it[0], it[1], TapTarget.valueOf(it[2])) },
        )
    }
}

@Composable
fun rememberRouteInputState(): RouteInputState {
    val context = LocalContext.current
    return rememberSaveable(saver = RouteInputState.Saver) {
        val settings = AppSettings(context)
        RouteInputState(settings.lastStart, settings.lastDestination, TapTarget.Start)
    }
}

/**
 * Route input: start and destination from typed coordinates, map taps or place search, routed by
 * road (OSRM) or as a straight line; or a GPX file.
 */
@Composable
fun RoutePlanningCard(enabled: Boolean, input: RouteInputState) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val scope = rememberCoroutineScope()
    val selected by RouteStore.selected.collectAsStateWithLifecycle()

    val startText = input.startText
    val destText = input.destText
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
            TitleWithInfo(
                "Route",
                "The route is the path the simulated car follows. First choose a start and a destination: tap " +
                    "the map, search for a place, or type coordinates. Then turn them into a route:\n" +
                    "• Route by road follows real streets, from an online routing service (OSRM). Needs internet.\n" +
                    "• Straight line goes directly from start to destination, ignoring roads. Works offline; " +
                    "handy for quick tests.\n" +
                    "• Import GPX drives a track file (.gpx), for example one recorded by a fitness or tracking " +
                    "app, or exported from a mapping website.\n" +
                    "The route cannot be changed while driving.",
            )
            PlaceSearch(enabled = enabled && !busy, input = input, settings = settings)
            Text("Tapping the map sets the:", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = input.tapTarget == TapTarget.Start,
                    onClick = { input.tapTarget = TapTarget.Start },
                    enabled = enabled,
                    label = { Text("Start") },
                )
                FilterChip(
                    selected = input.tapTarget == TapTarget.Destination,
                    onClick = { input.tapTarget = TapTarget.Destination },
                    enabled = enabled,
                    label = { Text("Destination") },
                )
            }
            OutlinedTextField(
                value = startText,
                onValueChange = { input.startText = it },
                label = { Text("Start (latitude, longitude)") },
                placeholder = { Text("32.0700, 34.7800") },
                isError = startText.isNotBlank() && start == null,
                singleLine = true,
                enabled = enabled && !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = destText,
                onValueChange = { input.destText = it },
                label = { Text("Destination (latitude, longitude)") },
                placeholder = { Text("32.0950, 34.7900") },
                isError = destText.isNotBlank() && dest == null,
                singleLine = true,
                enabled = enabled && !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            MoreInfo(
                "How to get coordinates",
                "Two numbers in decimal degrees, separated by a comma: latitude (north–south) first, then " +
                    "longitude (east–west). Example: 32.0700, 34.7800 is in Tel Aviv. In Google Maps, long-press " +
                    "a spot and its coordinates appear at the top; copy them here. Tapping the map or choosing a " +
                    "search result fills these fields for you. A field turns red when it cannot be read.",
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
                Text(
                    if (start == null || dest == null) "No route yet. Choose a start and a destination first."
                    else "No route yet. Press Route by road or Straight line.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text("Selected: ${route.name}", style = MaterialTheme.typography.bodyMedium)
                Text(routeSummary(route.source, route.lengthMeters, route.estimatedDurationSeconds, route.hasElevation),
                    style = MaterialTheme.typography.bodySmall)
                if (route.source == RouteSource.Road) {
                    // Attribution requested by the OSRM demo server's usage policy.
                    Text("Route by OSRM · map data © OpenStreetMap contributors (ODbL)", style = MaterialTheme.typography.labelSmall)
                }
            }

            var advanced by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { advanced = !advanced }) {
                Text(if (advanced) "Hide routing server setting" else "Routing server (advanced)")
            }
            if (advanced) {
                Text(
                    "Route by road asks an OSRM routing server for the way along streets. The default is the free " +
                        "public demo server: fine for occasional routes, but it can be slow or refuse requests when " +
                        "busy, and it is not meant for heavy use. If you run your own OSRM server, enter its address.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("OSRM server URL") },
                    isError = OsrmRouter.normalizeBaseUrl(serverUrl) == null,
                    supportingText = {
                        Text(
                            if (serverUrl.trim().trimEnd('/') == OsrmRouter.DEMO_SERVER)
                                "Public demo server (default): light use only, may be down at times."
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
}

/**
 * Place search through Nominatim. Runs only on submit (button or keyboard search key), never
 * while typing, as the public server's usage policy requires.
 */
@Composable
private fun PlaceSearch(enabled: Boolean, input: RouteInputState, settings: AppSettings) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (searching || query.isBlank()) return
        searching = true
        message = null
        scope.launch {
            when (val r = RoutePlanner.searchPlaces(settings.searchBaseUrl, query)) {
                is SearchResult.Found -> {
                    results = r.places
                    if (r.places.isEmpty()) message = "No places found."
                }
                is SearchResult.Failed -> { results = emptyList(); message = r.message }
            }
            searching = false
        }
    }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        label = { Text("Search for a place") },
        placeholder = { Text("e.g. Dizengoff Center, Tel Aviv") },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }),
        trailingIcon = {
            TextButton(enabled = enabled && !searching && query.isNotBlank(), onClick = ::submit) { Text("Search") }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    if (searching) CircularProgressIndicator()
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    results.forEach { place ->
        Column(Modifier.fillMaxWidth()) {
            Text(place.name, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = enabled, onClick = { input.set(TapTarget.Start, place.point); results = emptyList() }) { Text("Set as start") }
                TextButton(enabled = enabled, onClick = { input.set(TapTarget.Destination, place.point); results = emptyList() }) { Text("Set as destination") }
            }
            HorizontalDivider()
        }
    }
    if (results.isNotEmpty() || message != null) {
        // Attribution required by the Nominatim usage policy.
        Text("Search by Nominatim · data © OpenStreetMap contributors (ODbL)", style = MaterialTheme.typography.labelSmall)
    }
}

private fun routeSummary(source: RouteSource, meters: Double, duration: Double?, elevation: Boolean): String {
    val kind = when (source) {
        RouteSource.Road -> "along roads"
        RouteSource.StraightLine -> "straight line"
        RouteSource.Gpx -> "from a GPX file"
    }
    // OSRM's estimate assumes normal road speeds, not the target speed set below.
    val eta = duration?.let { String.format(Locale.US, " · about %d min at normal road speeds", ((it + 59) / 60).toInt()) } ?: ""
    val ele = if (elevation) " · includes elevation" else ""
    return String.format(Locale.US, "%.2f km %s%s%s", meters / 1000, kind, eta, ele)
}

