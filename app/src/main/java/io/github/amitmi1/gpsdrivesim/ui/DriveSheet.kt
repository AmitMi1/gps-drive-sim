package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.amitmi1.gpsdrivesim.core.Acceleration
import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.service.DriveSettings
import io.github.amitmi1.gpsdrivesim.service.FusedStatus
import io.github.amitmi1.gpsdrivesim.service.SimPhase
import io.github.amitmi1.gpsdrivesim.service.SimState
import io.github.amitmi1.gpsdrivesim.ui.components.ActiveScenarioCard
import io.github.amitmi1.gpsdrivesim.ui.components.Metric
import io.github.amitmi1.gpsdrivesim.ui.components.MetricRow
import io.github.amitmi1.gpsdrivesim.ui.components.SheetCard
import io.github.amitmi1.gpsdrivesim.ui.components.StatusRow
import io.github.amitmi1.gpsdrivesim.ui.components.ValueStepper
import io.github.amitmi1.gpsdrivesim.ui.components.WarpTag
import io.github.amitmi1.gpsdrivesim.ui.theme.LeftToRight
import io.github.amitmi1.gpsdrivesim.ui.theme.Readout
import io.github.amitmi1.gpsdrivesim.ui.theme.SimTheme
import java.util.Locale
import kotlin.math.roundToInt

enum class DriveTab { Drive, Test, Status }

/** Setup facts shown on the Status tab. */
data class ProviderStatus(val mockAppSelected: Boolean, val hasLocationPermission: Boolean)

/** The location the platform GPS provider reports, read the way any other app reads it. */
data class ReadBack(val lat: Double, val lon: Double, val speedKmh: Double, val accuracyMeters: Float, val markedAsMock: Boolean)

/** Changes the drive settings; the running drive picks them up on its next tick. */
typealias SettingsChange = ((DriveSettings) -> DriveSettings) -> Unit

/** The text in the mock state pill on the map. */
fun mockPillText(state: SimState, setupNeeded: Boolean): String = when {
    state.phase == SimPhase.Error && state.error == io.github.amitmi1.gpsdrivesim.service.SimError.NotMockLocationApp ->
        "blocked · not publishing"
    setupNeeded -> "blocked · setup needed"
    state.phase == SimPhase.Arrived -> "at destination · ${state.updateHz} Hz"
    state.phase == SimPhase.Holding && !state.lastFixPublished -> "signal gap"
    state.phase == SimPhase.Holding -> "holding still · ${state.updateHz} Hz"
    state.phase != SimPhase.Running -> "idle"
    state.paused -> "paused"
    !state.lastFixPublished -> state.scenario?.remainingSeconds?.let { String.format(Locale.US, "signal gap · %.0f s", it.coerceAtLeast(0.0)) }
        ?: "signal gap"
    else -> "publishing · ${state.updateHz} Hz"
}

private fun km(m: Double) = String.format(Locale.US, "%.1f", m / 1000)

/** 8:08 or 1:05:12. */
fun clock(seconds: Double): String {
    val s = seconds.coerceAtLeast(0.0).roundToInt()
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

private fun arriveIn(state: SimState): String = when {
    state.etaSeconds != null -> clock(state.etaSeconds)
    state.paused || state.targetSpeedKmh == 0.0 -> "—"
    else -> "…"
}

/** Collapsed drive sheet: the numbers that matter at a glance. */
@Composable
fun DrivePeek(state: SimState) {
    val fix = state.fix
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1.3f)) {
                Metric("Speed now", String.format(Locale.US, "%.0f", (fix?.speedMps ?: 0.0) * 3.6), "km/h", big = true)
                if (state.timeMultiplier > 1) WarpTag(state.timeMultiplier)
            }
            Metric("Left", km(fix?.distanceLeftMeters ?: state.routeLengthMeters), "km", Modifier.weight(1f))
            Metric("Arrive in", arriveIn(state), null, Modifier.weight(1f))
        }
        DriveProgress(state)
    }
}

/** Progress bar with "6.2 km driven" and the target speed. */
@Composable
fun DriveProgress(state: SimState) {
    val fix = state.fix
    val total = state.routeLengthMeters
    val done = fix?.distanceDoneMeters ?: 0.0
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(
            progress = { if (total > 0) (done / total).toFloat().coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(
                "${km(done)} km driven" + (fix?.let { " · " + clock(it.elapsedSeconds) } ?: ""),
                style = MaterialTheme.typography.bodySmall.merge(Readout.body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (state.phase == SimPhase.Arrived) "${km(fix?.distanceLeftMeters ?: 0.0)} km left"
                else String.format(Locale.US, "Target %.0f km/h", state.targetSpeedKmh),
                style = MaterialTheme.typography.bodySmall.merge(Readout.body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun DriveTabs(tab: DriveTab, scenarioActive: Boolean, onTab: (DriveTab) -> Unit) {
    TabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        DriveTab.entries.forEach { t ->
            Tab(
                selected = t == tab,
                onClick = { onTab(t) },
                text = { Text(if (t == DriveTab.Test && scenarioActive) "Test · 1 active" else t.name) },
            )
        }
    }
}

/** One line with what a drive will start with, e.g. "50 km/h · Normal · 1 Hz · 5 m". */
fun driveSettingsSummary(s: DriveSettings): String =
    String.format(Locale.US, "%.0f km/h · %s · %d Hz · %.0f m", s.targetSpeedKmh, s.acceleration.label, s.updateHz, s.accuracyMeters) +
        (if (s.slowInCurves) "" else " · bends off")

/** Above Start drive: the settings the drive will start with, and a way to change them. */
@Composable
fun DriveSettingsLine(settings: DriveSettings, onChange: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = "Change the drive settings", onClick = onChange)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            driveSettingsSummary(settings),
            style = MaterialTheme.typography.bodyMedium.merge(Readout.body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** The drive settings before a drive starts, in a sheet of their own over the plan sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveSettingsSheet(settings: DriveSettings, onChange: SettingsChange, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LeftToRight { Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Drive settings", style = MaterialTheme.typography.titleLarge)
            Text(
                "The drive starts with these. All of them can also be changed while driving, in the Drive tab.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SpeedSettings(settings, onChange)
            HorizontalDivider()
            OutputSettings(settings, onChange)
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Done", style = MaterialTheme.typography.titleSmall)
            }
        } }
    }
}

/** Drive tab: speed and output settings, all changeable while driving. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DriveTabContent(state: SimState, settings: DriveSettings, onChange: SettingsChange) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SpeedSettings(settings, onChange, state.curveLimitKmh)
        TitleWithInfo(
            "Fast-forward",
            "Plays the drive faster than real time, to get far along the route quickly. At 10× the car really " +
                "moves ten times faster, but the speed it reports stays the target speed, so the movement and " +
                "the speed do not match. Apps that compare them may react strangely. Use 1× for any test whose " +
                "result matters. It goes back to 1× every time the app starts.",
            bold = false,
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DriveSettings.MULTIPLIERS.forEach { m ->
                FilterChip(
                    selected = settings.timeMultiplier == m,
                    onClick = { onChange { it.copy(timeMultiplier = m) } },
                    label = { Text(if (m == 1) "1× real time" else "$m×") },
                    shape = RoundedCornerShape(8.dp),
                    colors = if (m > 1) FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SimTheme.colors.warp,
                        selectedLabelColor = SimTheme.colors.onWarp,
                    ) else FilterChipDefaults.filterChipColors(),
                )
            }
        }

        OutputSettings(settings, onChange)
    }
}

/**
 * Target speed, acceleration and bend slowing: shown in the Drive tab while driving, and in the
 * drive settings before a drive starts. [curveLimitKmh] is the speed of a bend ahead, if any.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedSettings(settings: DriveSettings, onChange: SettingsChange, curveLimitKmh: Double? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TitleWithInfo(
                    "Target speed",
                    "The speed the car tries to drive at. It speeds up and slows down gradually, like a normal " +
                        "driver (how quickly is set under Acceleration), slows for sharp bends if that option is on, and " +
                        "stops smoothly at the destination. 0 makes the car stop and wait.",
                    bold = false,
                    style = MaterialTheme.typography.titleSmall,
                ) {
                ValueStepper(
                    value = String.format(Locale.US, "%.0f", settings.targetSpeedKmh),
                    unit = "km/h",
                    onMinus = { onChange { it.copy(targetSpeedKmh = it.targetSpeedKmh - 5) } },
                    onPlus = { onChange { it.copy(targetSpeedKmh = it.targetSpeedKmh + 5) } },
                    step = 5,
                    label = "Target speed",
                )
        }
        Slider(
            value = settings.targetSpeedKmh.toFloat(),
            onValueChange = { v -> onChange { it.copy(targetSpeedKmh = v.roundToInt().toDouble()) } },
            valueRange = 0f..DriveSettings.MAX_SPEED_KMH.toFloat(),
        )

        TitleWithInfo(
            "Acceleration",
            "How quickly the car reaches a new target speed, and brakes to a lower one.\n" +
                "• Normal: an everyday driver, 0 to 100 km/h in about 15 seconds. It eases off as it nears " +
                "the target, like a driver lifting off the pedal.\n" +
                "• Quick: a brisk driver, 0 to 100 km/h in about 8 seconds, with firmer braking.\n" +
                "• Instant: the speed jumps to the target at once, and drops at once for bends and at the " +
                "destination. Not realistic, but useful to test how an app reacts to a sudden speed change. " +
                "The position still moves smoothly.",
            bold = false,
            style = MaterialTheme.typography.titleSmall,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val modes = listOf(Acceleration.Normal, Acceleration.Quick, Acceleration.Instant)
            modes.forEachIndexed { i, mode ->
                SegmentedButton(
                    selected = settings.acceleration == mode,
                    onClick = { onChange { it.copy(acceleration = mode) } },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    label = { Text(mode.label) },
                )
            }
        }

        TitleWithInfo(
                    "Slow down for bends",
                    "When on, the car brakes before sharp bends and speeds up again after them, like a real " +
                        "driver (it keeps the sideways force below 2.5 m/s²). Turn it off to hold the exact target " +
                        "speed everywhere, for example to test speed warnings.",
                    bold = false,
                    style = MaterialTheme.typography.titleSmall,
                    below = {
                        curveLimitKmh?.takeIf { settings.slowInCurves }?.let {
                            Text(
                                String.format(Locale.US, "Bend ahead, limiting speed %.0f km/h", it),
                                style = MaterialTheme.typography.bodySmall.merge(Readout.body),
                                color = SimTheme.colors.warning,
                            )
                        }
                    },
                ) {
            Switch(checked = settings.slowInCurves, onCheckedChange = { v -> onChange { it.copy(slowInCurves = v) } })
        }

    }
}

/** Update rate and reported accuracy: what every location carries, driving or holding still. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputSettings(settings: DriveSettings, onChange: SettingsChange) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TitleWithInfo(
            "Update rate",
            "How often a new location is sent to the phone. A phone's GPS normally reports once per second " +
                "(1 Hz), which is what most apps expect. Higher rates (up to 5 Hz) help test apps that ask for " +
                "faster updates.",
            bold = false,
            style = MaterialTheme.typography.titleSmall,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val count = DriveSettings.HZ_RANGE.count()
            DriveSettings.HZ_RANGE.forEachIndexed { i, hz ->
                SegmentedButton(
                    selected = settings.updateHz == hz,
                    onClick = { onChange { it.copy(updateHz = hz) } },
                    shape = SegmentedButtonDefaults.itemShape(i, count),
                    label = { Text(if (hz == DriveSettings.HZ_RANGE.last) "$hz Hz" else "$hz") },
                )
            }
        }

        TitleWithInfo(
                "Reported accuracy",
                "Every location carries an accuracy value: the radius in which the true position should lie (the " +
                    "pale circle around the dot in map apps). This only changes that number; the locations stay " +
                    "exactly in place. To make them really wander, use GPS noise. Good outdoor " +
                    "GPS is about 3 to 5 m.",
                bold = false,
                style = MaterialTheme.typography.titleSmall,
            ) {
            Text(String.format(Locale.US, "%.0f m", settings.accuracyMeters), style = MaterialTheme.typography.bodyMedium.merge(Readout.body))
        }
        Slider(
            value = settings.accuracyMeters,
            onValueChange = { v -> onChange { it.copy(accuracyMeters = v.roundToInt().toFloat()) } },
            valueRange = 1f..50f,
        )
    }
}

/** Test tab: GPS noise and one-shot scenarios. */
@Composable
fun TestTabContent(
    state: SimState,
    settings: DriveSettings,
    onChange: SettingsChange,
    onTrigger: (Scenario) -> Unit,
    onEndScenario: () -> Unit,
) {
    val holding = state.phase == SimPhase.Holding
    val canTrigger = (state.phase == SimPhase.Running || holding) && state.scenario == null
    var gapS by rememberSaveable { mutableStateOf("30") }
    var dropS by rememberSaveable { mutableStateOf("20") }
    var dropM by rememberSaveable { mutableStateOf("80") }
    var jumpM by rememberSaveable { mutableStateOf("300") }
    var standS by rememberSaveable { mutableStateOf("15") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.scenario?.let { s ->
            ActiveScenarioCard(
                name = s.label,
                detail = when {
                    !state.lastFixPublished -> "No locations are being sent"
                    s.label.startsWith("Poor accuracy") -> "Locations are less precise"
                    s.label.startsWith("Braking") -> "Slowing down to stop"
                    s.label == "Standstill" -> "Standing still, then driving on"
                    else -> "Running"
                },
                remainingSeconds = s.remainingSeconds,
                totalSeconds = s.totalSeconds,
                onEnd = onEndScenario,
            )
        }

        TitleWithInfo(
                "GPS noise",
                "Real GPS never sits exactly on the road: the position wanders a few metres around it, slowly. " +
                    "Noise adds that wandering, to see how an app copes with a realistic, imperfect signal. " +
                    "Typical: 3–8 m in a city; 0 turns it off. It does not change the route or the speed.",
                bold = false,
                style = MaterialTheme.typography.titleSmall,
            ) {
            Text(
                if (settings.noiseMeters <= 0f) "Off" else String.format(Locale.US, "%.0f m", settings.noiseMeters),
                style = MaterialTheme.typography.bodyMedium.merge(Readout.body),
            )
        }
        Slider(
            value = settings.noiseMeters,
            onValueChange = { v -> onChange { it.copy(noiseMeters = v.roundToInt().toFloat()) } },
            valueRange = 0f..DriveSettings.MAX_NOISE_M,
        )

        HorizontalDivider()
        TitleWithInfo(
            "One-shot scenarios · one at a time",
            "GPS problems you can cause during a drive, to see how the app you are testing reacts. Set the " +
                "value, then press Trigger. Each one runs once; end it to trigger another. Durations count " +
                "drive time, so at fast-forward they pass faster too.",
            bold = false,
            style = MaterialTheme.typography.labelLarge,
        )
        if (state.phase != SimPhase.Running && !holding) {
            Text("Available while driving.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val active = state.scenario?.label
        ScenarioRow(
            "Signal gap", "No locations",
            "No location at all for a while, as in a tunnel. The car keeps driving, so the next location appears further on.",
            enabled = canTrigger, isActive = active == "Signal gap",
            fields = { NumField(gapS, "s", Scenario.MAX_SECONDS) { gapS = it } },
            build = { gapS.positive(Scenario.MAX_SECONDS)?.let { Scenario.SignalGap(it) } },
            onTrigger = onTrigger,
        )
        ScenarioRow(
            "Accuracy drop", "Poor fix",
            "For a while, locations get less precise: they claim the accuracy you set and really wander that far, as between tall buildings.",
            enabled = canTrigger, isActive = active?.startsWith("Poor accuracy") == true,
            fields = { NumField(dropS, "s", Scenario.MAX_SECONDS) { dropS = it }; NumField(dropM, "m", Scenario.MAX_METERS) { dropM = it } },
            build = {
                val s = dropS.positive(Scenario.MAX_SECONDS); val m = dropM.positive(Scenario.MAX_METERS)
                if (s != null && m != null) Scenario.AccuracyDegradation(s, m.toFloat()) else null
            },
            onTrigger = onTrigger,
        )
        ScenarioRow(
            "Position jump", "One bad point",
            "A single bad location, this far to the side of the road, then back to normal. Tests how an app treats one wrong reading.",
            enabled = canTrigger, isActive = active == "Position jump",
            fields = { NumField(jumpM, "m", Scenario.MAX_METERS) { jumpM = it } },
            build = { jumpM.positive(Scenario.MAX_METERS)?.let { Scenario.PositionJump(it) } },
            onTrigger = onTrigger,
        )
        if (!holding) ScenarioRow(
            "Standstill", "Stop, drive on",
            "The car brakes normally, waits, then drives on, as at a traffic light.",
            enabled = canTrigger, isActive = active == "Standstill" || active == "Braking to standstill",
            fields = { NumField(standS, "s", Scenario.MAX_SECONDS) { standS = it } },
            build = { standS.positive(Scenario.MAX_SECONDS)?.let { Scenario.Standstill(it) } },
            onTrigger = onTrigger,
        )
    }
}

@Composable
private fun ScenarioRow(
    name: String,
    summary: String,
    info: String,
    enabled: Boolean,
    isActive: Boolean,
    fields: @Composable () -> Unit,
    build: () -> Scenario?,
    onTrigger: (Scenario) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TitleWithInfo(name, info, bold = false, style = MaterialTheme.typography.titleSmall) {
            val scenario = build()
            FilledTonalButton(enabled = enabled && scenario != null, onClick = { scenario?.let(onTrigger) }) {
                Text(if (isActive) "Active" else "Trigger")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            fields()
        }
    }
}

@Composable
private fun NumField(value: String, unit: String, max: Double, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        suffix = { Text(unit) },
        singleLine = true,
        isError = value.positive(max) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = MaterialTheme.typography.bodyMedium.merge(Readout.body).copy(textAlign = TextAlign.End),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.width(96.dp),
    )
}

/** A number above 0 and at most [max], or null. */
private fun String.positive(max: Double): Double? = trim().toDoubleOrNull()?.takeIf { it > 0 && it <= max }

/** Status tab: everything being published, where it goes, and what other apps see. */
@Composable
fun StatusTabContent(state: SimState, providers: ProviderStatus, readBack: ReadBack?) {
    val fix = state.fix
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TitleWithInfo(
            "Drive status",
            "What the simulated car is doing right now. These are its true values: with GPS noise or a test " +
                "scenario on, the locations other apps receive differ from them on purpose.",
            style = MaterialTheme.typography.titleSmall,
            bold = false,
        )
        MetricRow(
            { Metric("Speed now", String.format(Locale.US, "%.0f", (fix?.speedMps ?: 0.0) * 3.6), "km/h", it) },
            { Metric("Target speed", String.format(Locale.US, "%.0f", state.targetSpeedKmh), "km/h", it) },
        )
        MetricRow(
            { Metric("Driven", km(fix?.distanceDoneMeters ?: 0.0), "km", it) },
            { Metric("Left", km(fix?.distanceLeftMeters ?: state.routeLengthMeters), "km", it) },
        )
        MetricRow(
            { Metric("Driving time", clock(fix?.elapsedSeconds ?: 0.0), null, it) },
            { Metric("To destination", arriveIn(state), null, it) },
        )
        MetricRow(
            { Metric("Heading", String.format(Locale.US, "%.0f°", fix?.bearingDeg ?: 0.0), fix?.let { compass(it.bearingDeg) }, it) },
            { Metric("Accuracy", String.format(Locale.US, "%.0f", state.accuracyMeters), "m", it) },
        )
        Column {
            state.routeName?.let { StatusRow("Route", it) }
            fix?.let { StatusRow("Position", String.format(Locale.US, "%.5f, %.5f", it.lat, it.lon)) }
            StatusRow("Locations sent", state.fixesPublished.toString())
            StatusRow("Last location held back", if (state.lastFixPublished) "No" else "Yes (signal gap)")
            if (state.timeMultiplier > 1) StatusRow("Fast-forward", "${state.timeMultiplier}× (not real time)", SimTheme.colors.warp)
            if (state.noiseMeters > 0f) StatusRow("GPS noise", String.format(Locale.US, "±%.0f m", state.noiseMeters))
        }

        HorizontalDivider()
        TitleWithInfo(
            "Where the locations go",
            "Apps get their location from different sources. GPS Drive Sim feeds all of them: the GPS source, " +
                "the network source (Wi-Fi and cell towers), and Google's fused location, which most apps use and " +
                "which needs Google Play services. If an app does not move with the drive, check that Google " +
                "fused location says \u201cFed\u201d.",
            style = MaterialTheme.typography.titleSmall,
            bold = false,
        )
        Column {
            val running = state.phase == SimPhase.Running || state.phase == SimPhase.Arrived || state.phase == SimPhase.Holding
            val good = SimTheme.colors.start
            StatusRow("Mock location app", if (providers.mockAppSelected) "GPS Drive Sim" else "Not this app",
                if (providers.mockAppSelected) androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.error)
            StatusRow("Location permission", if (providers.hasLocationPermission) "Granted" else "Not granted")
            StatusRow("GPS + network test providers", if (running) "● Fed" else "Off", if (running) good else androidx.compose.ui.graphics.Color.Unspecified)
            StatusRow(
                "Google fused provider",
                when (state.fusedStatus) {
                    FusedStatus.Off -> "Off"
                    FusedStatus.Starting -> "Starting…"
                    FusedStatus.Active -> "● Fed"
                    FusedStatus.Unavailable -> "Unavailable · no Play services"
                    FusedStatus.Failed -> "Failed · apps using it won't move"
                },
                when (state.fusedStatus) {
                    FusedStatus.Active -> good
                    FusedStatus.Failed -> MaterialTheme.colorScheme.error
                    else -> androidx.compose.ui.graphics.Color.Unspecified
                },
            )
        }

        ReadBackCard(readBack)
    }
}

/** The location other apps receive, read back from Android's GPS provider. */
@Composable
fun ReadBackCard(readBack: ReadBack?) {
    SheetCard {
        TitleWithInfo(
            "Check: what other apps see",
            "The location Android's GPS reports right now, read the same way any other app reads it. If it " +
                "matches the car, the locations are reaching other apps. \u201cMarked as simulated\u201d is " +
                "Android's own mock flag: apps can always check it, and GPS Drive Sim does not hide it.",
            style = MaterialTheme.typography.titleSmall,
            bold = false,
        )
        if (readBack == null) {
            Text("Waiting for the first location…", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("GPS provider reports", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                String.format(Locale.US, "%.5f, %.5f · ±%.0f m · %.0f km/h", readBack.lat, readBack.lon, readBack.accuracyMeters, readBack.speedKmh),
                style = MaterialTheme.typography.bodyMedium.merge(Readout.body),
            )
            Text("Marked as simulated: " + if (readBack.markedAsMock) "yes" else "no", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Teleported: the phone stands still at one spot. */
@Composable
fun HoldHeader(state: SimState, modifier: Modifier = Modifier) {
    val fix = state.fix
        Column(modifier) {
            TitleWithInfo(
                "Teleported",
                "The phone reports this one spot, standing still (speed 0), until you press Stop. Tap the map, " +
                    "or teleport again, to move instantly to another spot. Apps see a jump, as if the phone had " +
                    "been switched off and carried there.",
                style = MaterialTheme.typography.titleLarge,
                bold = false,
            )
            Text(
                fix?.let { String.format(Locale.US, "%.5f, %.5f", it.lat, it.lon) } ?: "Starting…",
                style = MaterialTheme.typography.bodyLarge.merge(Readout.body),
            )
            Text(
                "Tap the map to move there.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
}

/** Teleported: settings and checks below the header. */
@Composable
fun HoldBody(state: SimState, settings: DriveSettings, readBack: ReadBack?, onChange: SettingsChange,
             onTrigger: (Scenario) -> Unit, onEndScenario: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutputSettings(settings, onChange)
        HorizontalDivider()
        TestTabContent(state, settings, onChange, onTrigger, onEndScenario)
        ReadBackCard(readBack)
    }
}

/** Shown when the car has reached the destination. */
@Composable
fun ArrivedContent(state: SimState) {
    val fix = state.fix
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Arrived", style = MaterialTheme.typography.titleLarge)
        Text(
            "The car is standing at the destination and keeps reporting it until you press Stop.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MetricRow(
            { Metric("Speed now", "0", "km/h", it) },
            { Metric("Driven", km(fix?.distanceDoneMeters ?: state.routeLengthMeters), "km", it) },
        )
        Metric("Driving time", clock(fix?.elapsedSeconds ?: 0.0), null)
        DriveProgress(state)
    }
}

/** Compass direction for a bearing in degrees: N, NE, E, … */
fun compass(deg: Double): String =
    listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]
