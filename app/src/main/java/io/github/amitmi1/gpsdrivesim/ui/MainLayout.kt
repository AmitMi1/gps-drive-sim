package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.service.DriveSettings
import io.github.amitmi1.gpsdrivesim.service.SimError
import io.github.amitmi1.gpsdrivesim.service.SimPhase
import io.github.amitmi1.gpsdrivesim.service.SimState
import io.github.amitmi1.gpsdrivesim.ui.components.MockStatePill
import io.github.amitmi1.gpsdrivesim.ui.components.PlaybackBar
import io.github.amitmi1.gpsdrivesim.ui.components.ProblemBanner
import io.github.amitmi1.gpsdrivesim.ui.components.ProblemLevel
import io.github.amitmi1.gpsdrivesim.ui.components.SheetHandle
import io.github.amitmi1.gpsdrivesim.ui.components.WarpBanner

/** What the bottom sheet shows. */
enum class SheetMode { Setup, Takeover, Plan, Drive, Arrived, Hold }

fun sheetMode(state: SimState, setup: SetupStatus): SheetMode = when {
    state.phase == SimPhase.Arrived -> SheetMode.Arrived
    state.phase == SimPhase.Running -> SheetMode.Drive
    state.phase == SimPhase.Holding -> SheetMode.Hold
    state.phase == SimPhase.Error && state.error == SimError.NotMockLocationApp && !setup.mockAppSelected -> SheetMode.Takeover
    setup.blocking -> SheetMode.Setup
    else -> SheetMode.Plan
}

/** Everything the screen can ask for that needs Android. */
interface ScreenActions : PlanActions {
    fun startDrive()
    fun stopDrive()
    fun setPaused(paused: Boolean)
    fun restart()
    fun changeSettings(transform: (DriveSettings) -> DriveSettings)
    fun trigger(scenario: Scenario)
    fun endScenario()
    fun openDeveloperOptions()
    fun requestLocationPermission()
    fun requestNotifications()
}

/**
 * The one screen: a full-screen map with the mock state on top and one bottom sheet that changes
 * with the drive (setup, plan, drive, arrived). [map] receives the space the overlays cover, so
 * it can keep the route and the car in view.
 */
@Composable
fun MainLayout(
    state: SimState,
    settings: DriveSettings,
    setup: SetupStatus,
    readBack: ReadBack?,
    input: RouteInputState,
    planUi: PlanUiState,
    route: RouteSummary?,
    actions: ScreenActions,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    followCar: Boolean,
    onFollowCarChange: (Boolean) -> Unit,
    map: @Composable (top: Dp, bottom: Dp) -> Unit,
) {
    val density = LocalDensity.current
    var topPx by remember { mutableIntStateOf(0) }
    var sheetPx by remember { mutableIntStateOf(0) }
    val mode = sheetMode(state, setup)
    val driving = mode == SheetMode.Drive || mode == SheetMode.Arrived || mode == SheetMode.Hold

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxSheet = maxHeight * when {
            driving && expanded -> 0.85f
            mode == SheetMode.Hold -> 0.6f
            else -> 0.7f
        }
        map(with(density) { topPx.toDp() }, with(density) { sheetPx.toDp() })

        // Top: fast-forward banner, mock state pill, follow-car toggle.
        Column(Modifier.fillMaxWidth().align(Alignment.TopStart).onSizeChanged { topPx = it.height }) {
            val warp = driving && state.timeMultiplier > 1
            if (warp) {
                Surface(color = io.github.amitmi1.gpsdrivesim.ui.theme.SimTheme.colors.warp) {
                    Column {
                        Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
                        WarpBanner(state.timeMultiplier)
                    }
                }
            } else {
                Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MockStatePill(mockPillText(state, setup.blocking))
                Spacer(Modifier.weight(1f))
                if (driving) {
                    FilterChip(
                        selected = followCar,
                        onClick = { onFollowCarChange(!followCar) },
                        label = { Text("Follow car") },
                        colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface),
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = maxSheet)
                .onSizeChanged { sheetPx = it.height },
        ) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                SheetHeader(
                    canExpand = mode == SheetMode.Drive,
                    expanded = expanded,
                    onExpandedChange = onExpandedChange,
                )
                when (mode) {
                    SheetMode.Drive -> DriveSheetBody(state, settings, setup, readBack, actions, expanded, onExpandedChange)
                    SheetMode.Arrived -> SheetScroll { ArrivedContent(state) }
                    SheetMode.Hold -> SheetScroll {
                        HoldContent(state, settings, readBack, actions::changeSettings, actions::trigger, actions::endScenario)
                    }
                    SheetMode.Setup -> SheetScroll {
                        SetupContent(setup, actions::openDeveloperOptions, actions::requestLocationPermission, actions::requestNotifications)
                    }
                    SheetMode.Takeover -> SheetScroll {
                        TakeoverContent(state.fix?.distanceDoneMeters, actions::openDeveloperOptions)
                    }
                    SheetMode.Plan -> SheetScroll {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            LastDriveProblem(state)
                            if (!setup.notificationsAllowed) NotificationsBanner(actions::requestNotifications)
                            PlanSheetContent(input, planUi, route, actions)
                        }
                    }
                }
                BottomBar(mode, state, setup, route != null && !planUi.busy, actions)
            }
        }
    }
}

@Composable
private fun SheetHeader(canExpand: Boolean, expanded: Boolean, onExpandedChange: (Boolean) -> Unit) {
    if (!canExpand) {
        SheetHandle()
        return
    }
    var drag by remember { mutableStateOf(0f) }
    SheetHandle(
        Modifier
            .semantics { contentDescription = if (expanded) "Collapse the drive controls" else "Expand the drive controls" }
            .clickable { onExpandedChange(!expanded) }
            .pointerInput(expanded) {
                detectVerticalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = {
                        if (drag < -40f && !expanded) onExpandedChange(true)
                        if (drag > 40f && expanded) onExpandedChange(false)
                    },
                ) { _, dy -> drag += dy }
            },
    )
}

/** Scrolling sheet content with the standard padding. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SheetScroll(content: @Composable () -> Unit) {
    Box(
        Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    ) { content() }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.DriveSheetBody(
    state: SimState,
    settings: DriveSettings,
    setup: SetupStatus,
    readBack: ReadBack?,
    actions: ScreenActions,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    if (!expanded) {
        Box(
            Modifier
                .clickable { onExpandedChange(true) }
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        ) { DrivePeek(state) }
        return
    }
    var tab by rememberSaveable { mutableStateOf(DriveTab.Drive) }
    DriveTabs(tab, scenarioActive = state.scenario != null) { tab = it }
    SheetScroll {
        Column(Modifier.padding(top = 12.dp)) {
            when (tab) {
                DriveTab.Drive -> DriveTabContent(state, settings, actions::changeSettings)
                DriveTab.Test -> TestTabContent(state, settings, actions::changeSettings, actions::trigger, actions::endScenario)
                DriveTab.Status -> StatusTabContent(
                    state,
                    ProviderStatus(setup.mockAppSelected, setup.hasLocationPermission),
                    readBack,
                )
            }
        }
    }
    Box(Modifier.padding(horizontal = 16.dp)) { DriveProgress(state) }
}

@Composable
private fun BottomBar(mode: SheetMode, state: SimState, setup: SetupStatus, routeReady: Boolean, actions: ScreenActions) {
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) {
        when (mode) {
            SheetMode.Drive -> PlaybackBar(
                paused = state.paused,
                canPause = true,
                onPauseResume = { actions.setPaused(!state.paused) },
                onStop = actions::stopDrive,
                onRestart = actions::restart,
            )
            SheetMode.Hold -> OutlinedButton(onClick = actions::stopDrive, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Stop teleport", style = MaterialTheme.typography.titleSmall)
            }
            SheetMode.Arrived -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = actions::restart, modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Drive again", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedButton(onClick = actions::stopDrive, modifier = Modifier.height(52.dp)) {
                    Text("Stop", style = MaterialTheme.typography.titleSmall)
                }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = actions::startDrive,
                    enabled = !setup.blocking && routeReady,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Start drive", style = MaterialTheme.typography.titleSmall) }
                if (mode == SheetMode.Plan && !routeReady) {
                    Text(
                        "Start becomes available once there is a route.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Why the last drive stopped, when it stopped by a problem. */
@Composable
private fun LastDriveProblem(state: SimState) {
    if (state.phase != SimPhase.Error) return
    val (title, body) = when (state.error) {
        SimError.NotMockLocationApp -> "The last drive stopped" to
            "Android refused the simulated location, or another app took over mock location. GPS Drive Sim is " +
            "selected again: press Start drive to drive again."
        SimError.MissingLocationPermission -> "The drive needs location permission" to
            "Android only lets an app run a location service if it has location permission. Press Start drive " +
            "again and allow location."
        SimError.NoRoute -> "No route chosen" to "Make a route first, then press Start drive."
        else -> "The drive stopped unexpectedly" to
            ("Press Start drive to try again." + (state.errorDetail?.let { "\nDetails: $it" } ?: ""))
    }
    ProblemBanner(ProblemLevel.Error, title, body)
}
