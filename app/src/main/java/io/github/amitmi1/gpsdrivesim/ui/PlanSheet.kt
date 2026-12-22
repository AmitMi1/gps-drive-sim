package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.amitmi1.gpsdrivesim.core.Coordinates
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.OsrmRouter
import io.github.amitmi1.gpsdrivesim.core.Place
import io.github.amitmi1.gpsdrivesim.ui.components.ProblemBanner
import io.github.amitmi1.gpsdrivesim.ui.components.ProblemLevel
import io.github.amitmi1.gpsdrivesim.ui.components.SheetCard
import io.github.amitmi1.gpsdrivesim.ui.theme.Readout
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

/** How the chosen route was made, for the segmented control and the route card. */
enum class RouteKind { Road, StraightLine, Gpx }

/** The chosen route, as the plan sheet shows it. */
data class RouteSummary(
    val name: String,
    val lengthMeters: Double,
    val kind: RouteKind,
    /** The routing server's travel-time estimate, if any. */
    val estimatedSeconds: Double?,
    val hasElevation: Boolean,
)

/** A failure to make a route. [gpx] failures offer another file; others may offer a straight line. */
data class PlanProblem(val title: String, val body: String, val canFallBack: Boolean, val gpx: Boolean)

/** Transient state of the plan sheet: progress, errors, place search, server URL. */
@Stable
class PlanUiState(serverUrl: String) {
    var busy by mutableStateOf(false)
    var problem by mutableStateOf<PlanProblem?>(null)
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var results by mutableStateOf<List<Place>>(emptyList())
    var searchMessage by mutableStateOf<String?>(null)
    var serverUrl by mutableStateOf(serverUrl)
    var saved by mutableStateOf<List<LibraryEntry>>(emptyList())
    var recent by mutableStateOf<List<LibraryEntry>>(emptyList())
    /** The selected route is among the saved ones. */
    var routeSaved by mutableStateOf(false)
    /** A short note after Save or Share, e.g. a failure. */
    var notice by mutableStateOf<String?>(null)
    /** The start and destination the selected road or straight-line route was made for. */
    var routeFor: Pair<GeoPoint?, GeoPoint?>? = null

    /** After a place is chosen: the search has done its job, so its text and results go. */
    fun clearSearch() {
        query = ""
        results = emptyList()
        searchMessage = null
    }
}

/** What the plan sheet asks the screen to do. */
interface PlanActions : LibraryActions {
    /** Saves the selected route to the library. */
    fun saveRoute()
    /** Exports the selected route as a GPX file and opens the share sheet. */
    fun shareGpx()
    fun search()
    fun routeByRoad()
    fun straightLine()
    fun importGpx()
    fun clearRoute()
    /** Teleport to the start point and stay there, without driving. */
    fun teleport()
}

/** Plan mode: search, start and destination, road or straight line, or a GPX file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanSheetContent(
    input: RouteInputState,
    ui: PlanUiState,
    route: RouteSummary?,
    actions: PlanActions,
    /** False until setup is done: teleporting publishes locations too. */
    canTeleport: Boolean = true,
) {
    val enabled = !ui.busy
    val start = input.start
    val dest = input.destination
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TitleWithInfo(
                if (route != null) "Route ready" else "Plan a route",
                "The route is the path the simulated car follows. Choose a start and a destination: tap the map, " +
                    "search for a place, or type coordinates. Then connect them:\n" +
                    "• Route by road follows real streets, from an online routing service (OSRM). Needs internet.\n" +
                    "• Straight line goes directly from start to destination, ignoring roads. Works offline.\n" +
                    "• A GPX file is a recorded or exported track (.gpx), driven as it is.\n" +
                    "The route cannot be changed while driving.",
                style = MaterialTheme.typography.titleLarge,
                bold = false,
            ) {
                if (ui.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                if (route != null) TextButton(onClick = actions::clearRoute, enabled = enabled) { Text("Clear") }
            }

        ui.problem?.let { p ->
            ProblemBanner(
                level = ProblemLevel.Error,
                title = p.title,
                body = p.body,
                action = when {
                    p.gpx -> "Choose file"
                    p.canFallBack && start != null && dest != null -> "Use straight line"
                    else -> null
                },
                onAction = if (p.gpx) actions::importGpx else actions::straightLine,
                secondAction = if (!p.gpx && p.canFallBack) "Retry" else null,
                onSecondAction = actions::routeByRoad,
            )
        }

        route?.let { RouteCard(it, saved = ui.routeSaved, enabled = enabled, onSave = actions::saveRoute, onShare = actions::shareGpx) }
        ui.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

        var libraryOpen by rememberSaveable { mutableStateOf(false) }
        OutlinedButton(onClick = { libraryOpen = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (ui.saved.isEmpty() && ui.recent.isEmpty()) "Saved routes and recent drives"
                else "Saved routes (${ui.saved.size}) · Recent drives (${ui.recent.size})",
            )
        }
        if (libraryOpen) RouteLibrarySheet(ui.saved, ui.recent, actions) { libraryOpen = false }

        PlaceSearch(enabled, input, ui, actions)

        CoordinateField("Start · lat, lon", input.startText, enabled) { input.startText = it }
        CoordinateField("Destination · lat, lon", input.destText, enabled) { input.destText = it }
        TitleWithInfo(
                "Map tap sets",
                "Tap the map to place a point. After you place the start, the next tap sets the destination. " +
                    "Coordinates are latitude first, then longitude, in decimal degrees: 32.0700, 34.7800 is in " +
                    "Tel Aviv. In Google Maps, long-press a spot to see its coordinates.",
                bold = false,
                style = MaterialTheme.typography.bodySmall,
            ) {
            FilterChip(
                selected = input.tapTarget == TapTarget.Start,
                onClick = { input.tapTarget = TapTarget.Start },
                enabled = enabled,
                label = { Text("Start") },
                shape = RoundedCornerShape(8.dp),
            )
            FilterChip(
                selected = input.tapTarget == TapTarget.Destination,
                onClick = { input.tapTarget = TapTarget.Destination },
                enabled = enabled,
                label = { Text("Destination") },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        TitleWithInfo(
                    "Just teleport",
                    "Puts the phone at the start point and keeps it there, standing still, without a route or a " +
                        "drive. Use it to test how an app behaves at one place. While teleported, tap the map to " +
                        "jump to another spot.",
                    bold = false,
                    style = MaterialTheme.typography.titleSmall,
                    below = {
                        Text(
                            "Stand still at the start point, no drive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                ) {
            FilledTonalButton(onClick = actions::teleport, enabled = enabled && start != null && canTeleport) {
                Text("Teleport")
            }
        }

        Text("Connect them", style = MaterialTheme.typography.titleSmall)
        val canConnect = enabled && start != null && dest != null
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = route?.kind == RouteKind.Road,
                onClick = actions::routeByRoad,
                enabled = canConnect,
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                label = { Text("Route by road") },
            )
            SegmentedButton(
                selected = route?.kind == RouteKind.StraightLine,
                onClick = actions::straightLine,
                enabled = canConnect,
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                label = { Text("Straight line") },
            )
        }
        val connectHint = when {
            start == null || dest == null -> "Choose a start and a destination first."
            route == null && !ui.busy -> "Choose how to connect them to make the route."
            else -> null
        }
        if (connectHint != null) {
            Text(
                connectHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        RoutingServer(ui, enabled)
        Text(
            "Route by OSRM · map data © OpenStreetMap contributors (ODbL)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = actions::importGpx, enabled = enabled, modifier = Modifier.padding(0.dp)) {
            Text("Import a GPX file instead")
        }
    }
}

@Composable
private fun RouteCard(r: RouteSummary, saved: Boolean, enabled: Boolean, onSave: () -> Unit, onShare: () -> Unit) {
    SheetCard {
        Text(r.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(String.format(Locale.US, "%.1f", r.lengthMeters / 1000), style = Readout.large)
                Text("km", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
            }
            r.estimatedSeconds?.let { s ->
                Column(Modifier.padding(bottom = 6.dp)) {
                    // OSRM's estimate assumes normal road speeds, not the target speed.
                    Text(String.format(Locale.US, "about %d min", ((s + 59) / 60).toInt()), style = MaterialTheme.typography.bodyMedium.merge(Readout.body))
                    Text("at normal road speeds", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(
            when (r.kind) {
                RouteKind.Road -> "Along roads"
                RouteKind.StraightLine -> "Straight line"
                RouteKind.Gpx -> "From a GPX file"
            } + if (r.hasElevation) " · includes elevation" else "",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onSave, enabled = enabled && !saved) { Text(if (saved) "Saved" else "Save") }
            TextButton(onClick = onShare, enabled = enabled) { Text("Share as GPX") }
        }
    }
}

@Composable
private fun CoordinateField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val error = coordinateError(value)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text("32.0700, 34.7800") },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        enabled = enabled,
        textStyle = MaterialTheme.typography.bodyLarge.merge(Readout.body),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Why typed coordinates cannot be used, or null when they can (or the field is empty). */
fun coordinateError(text: String): String? {
    if (text.isBlank() || Coordinates.parse(text) != null) return null
    val nums = Regex("""-?\d+(?:\.\d+)?""").findAll(text).map { it.value.toDouble() }.toList()
    return when {
        nums.size != 2 -> "Use latitude, longitude, e.g. 32.07, 34.78"
        nums[0] !in -90.0..90.0 -> "Latitude must be between −90 and 90."
        nums[1] !in -180.0..180.0 -> "Longitude must be between −180 and 180."
        else -> "Use latitude, longitude, e.g. 32.07, 34.78"
    }
}

/**
 * Place search through Nominatim. Runs only on submit (button or keyboard search key), never
 * while typing, as the public server's usage policy requires.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceSearch(enabled: Boolean, input: RouteInputState, ui: PlanUiState, actions: PlanActions) {
    OutlinedTextField(
        value = ui.query,
        onValueChange = { ui.query = it },
        label = { Text("Search for a place") },
        placeholder = { Text("e.g. Dizengoff Center, Tel Aviv") },
        singleLine = true,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { actions.search() }),
        trailingIcon = {
            if (ui.searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else TextButton(enabled = enabled && ui.query.isNotBlank(), onClick = actions::search) { Text("Search") }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    ui.searchMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (ui.results.isNotEmpty()) {
        SheetCard {
            ui.results.forEachIndexed { i, place ->
                if (i > 0) HorizontalDivider()
                val title = place.name.substringBefore(',').trim()
                val rest = place.name.substringAfter(',', "").trim()
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    (if (rest.isNotEmpty()) "$rest · " else "") +
                        String.format(Locale.US, "%.5f, %.5f", place.point.lat, place.point.lon),
                    style = MaterialTheme.typography.bodySmall.merge(Readout.body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = enabled, onClick = { input.set(TapTarget.Start, place.point); ui.clearSearch() }) { Text("Set as start") }
                    TextButton(enabled = enabled, onClick = { input.set(TapTarget.Destination, place.point); ui.clearSearch() }) { Text("Set as destination") }
                }
            }
            // Attribution required by the Nominatim usage policy.
            Text("Search by Nominatim · data © OpenStreetMap contributors (ODbL)", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun RoutingServer(ui: PlanUiState, enabled: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) {
        Text(if (open) "Hide routing server" else "Advanced: routing server")
    }
    if (open) {
        Text(
            "Route by road asks an OSRM routing server for the way along streets. The default is the free " +
                "public demo server: fine for occasional routes, but it can be slow or refuse requests when " +
                "busy, and it is not meant for heavy use. If you run your own OSRM server, enter its address.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = ui.serverUrl,
            onValueChange = { ui.serverUrl = it },
            label = { Text("Routing server URL") },
            isError = OsrmRouter.normalizeBaseUrl(ui.serverUrl) == null,
            supportingText = {
                Text(
                    if (ui.serverUrl.trim().trimEnd('/') == OsrmRouter.DEMO_SERVER)
                        "Public demo server (default): light use only, may be down at times."
                    else "Your own OSRM server.",
                )
            },
            singleLine = true,
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
