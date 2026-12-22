package io.github.amitmi1.gpsdrivesim.ui

import io.github.amitmi1.gpsdrivesim.ui.theme.ThemeChoice
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    fun openLocationSettings()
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
    theme: ThemeChoice = ThemeChoice.System,
    onThemeChange: (ThemeChoice) -> Unit = {},
    map: @Composable (top: Dp, bottom: Dp) -> Unit,
) {
    val density = LocalDensity.current
    var topPx by remember { mutableIntStateOf(0) }
    val mode = sheetMode(state, setup)
    val driving = mode == SheetMode.Drive || mode == SheetMode.Arrived || mode == SheetMode.Hold

    // Drive and teleport start collapsed, to show the map; the other modes start open.
    LaunchedEffect(mode) { onExpandedChange(mode != SheetMode.Drive && mode != SheetMode.Hold) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheet = rememberSheetState()
        val gap = with(density) { 8.dp.toPx() }
        // Even fully open, the sheet leaves part of the map in view: at most 70% of the screen,
        // and never under the top overlays. Longer content scrolls inside it.
        sheet.maxPx = minOf(constraints.maxHeight * MAX_SHEET_FRACTION, constraints.maxHeight - topPx - gap).coerceAtLeast(0f)
        sheet.minPeekPx = with(density) { 132.dp.toPx() }
        sheet.usesMeasuredPeek = mode == SheetMode.Drive || mode == SheetMode.Hold
        sheet.insetsPx = WindowInsets.navigationBars.getBottom(density)
        sheet.peekPaddingPx = with(density) { 12.dp.roundToPx() }
        sheet.Follow(expanded, onExpandedChange)

        map(with(density) { topPx.toDp() }, with(density) { sheet.settledPx.toDp() })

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
                    Spacer(Modifier.width(8.dp))
                }
                ThemeMenu(theme, onThemeChange)
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (sheet.heightPx >= 0f) Modifier.height(with(density) { sheet.heightPx.toDp() })
                    else Modifier.heightIn(max = with(density) { sheet.maxPx.toDp() }),
                )
                .nestedScroll(sheet.nestedScroll),
        ) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                SheetHandle(
                    Modifier
                        .onSizeChanged { sheet.handlePx = it.height }
                        .semantics { contentDescription = if (sheet.isOpen) "Collapse the panel" else "Expand the panel" }
                        .clickable { sheet.toggle() }
                        .draggable(
                            state = sheet.dragState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { v -> sheet.settle(v) },
                        ),
                )
                // Fills the sheet once its height is set, so the bottom bar stays at the bottom.
                Box(Modifier.weight(1f, fill = sheet.heightPx >= 0f)) {
                    Column(
                        Modifier
                            .verticalScroll(sheet.scroll)
                            .onSizeChanged { sheet.contentPx = it.height }
                            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    ) {
                        val peek = Modifier.onSizeChanged { sheet.peekContentPx = it.height }
                        when (mode) {
                            SheetMode.Drive -> {
                                Box(peek) { DrivePeek(state) }
                                if (!setup.locationOn) {
                                    Spacer(Modifier.height(12.dp))
                                    LocationOffBanner(actions::openLocationSettings)
                                }
                                DriveTabsSection(state, settings, setup, readBack, actions)
                            }
                            SheetMode.Hold -> {
                                HoldHeader(state, peek)
                                Spacer(Modifier.height(12.dp))
                                if (!setup.locationOn) {
                                    LocationOffBanner(actions::openLocationSettings)
                                    Spacer(Modifier.height(12.dp))
                                }
                                HoldBody(state, settings, readBack, actions::changeSettings, actions::trigger, actions::endScenario)
                            }
                            SheetMode.Arrived -> ArrivedContent(state)
                            SheetMode.Setup ->
                                SetupContent(setup, actions::openDeveloperOptions, actions::requestLocationPermission, actions::requestNotifications)
                            SheetMode.Takeover -> TakeoverContent(state.fix?.distanceDoneMeters, actions::openDeveloperOptions)
                            SheetMode.Plan -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                LastDriveProblem(state)
                                if (!setup.locationOn) LocationOffBanner(actions::openLocationSettings)
                                if (!setup.notificationsAllowed) NotificationsBanner(actions::requestNotifications)
                                PlanSheetContent(input, planUi, route, actions)
                            }
                        }
                    }
                }
                Box(Modifier.onSizeChanged { sheet.bottomBarPx = it.height }) {
                    BottomBar(mode, state, settings, setup, route != null && !planUi.busy, actions)
                }
            }
        }
    }
}

private const val MAX_SHEET_FRACTION = 0.7f

/** A small round button over the map that picks the app's look: system default, light or dark. */
@Composable
private fun ThemeMenu(theme: ThemeChoice, onThemeChange: (ThemeChoice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 2.dp,
            modifier = Modifier.size(40.dp).semantics { contentDescription = "Appearance: ${theme.label}" },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(ContrastIcon, contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ThemeChoice.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.label) },
                    onClick = { onThemeChange(choice); open = false },
                    trailingIcon = { if (choice == theme) Text("✓", color = MaterialTheme.colorScheme.primary) },
                )
            }
        }
    }
}

/** Material's "contrast" symbol, a half-filled circle: the usual sign for light and dark. */
private val ContrastIcon: ImageVector = ImageVector.Builder("Contrast", 24.dp, 24.dp, 24f, 24f).addPath(
    pathData = addPathNodes(
        "M12,22c5.52,0 10,-4.48 10,-10S17.52,2 12,2S2,6.48 2,12S6.48,22 12,22zM13,4.07c3.94,0.49 7,3.85 7,7.93" +
            "s-3.05,7.44 -7,7.93V4.07z",
    ),
    fill = SolidColor(Color.Black),
).build()

@Composable
private fun DriveTabsSection(state: SimState, settings: DriveSettings, setup: SetupStatus, readBack: ReadBack?, actions: ScreenActions) {
    var tab by rememberSaveable { mutableStateOf(DriveTab.Drive) }
    Spacer(Modifier.height(12.dp))
    DriveTabs(tab, scenarioActive = state.scenario != null) { tab = it }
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

/**
 * A bottom sheet that follows the finger: drag the handle, or scroll its content, to move it
 * between collapsed (a peek of the content) and open (all of it, up to 70% of the screen, so part
 * of the map always shows). On release it snaps to the nearer one, or the one a fling points to.
 */
@Stable
private class SheetState(private val scope: CoroutineScope) {
    val scroll = ScrollState(0)
    var maxPx by mutableFloatStateOf(0f)
    var minPeekPx by mutableFloatStateOf(0f)
    var usesMeasuredPeek by mutableStateOf(false)
    var handlePx by mutableIntStateOf(0)
    var contentPx by mutableIntStateOf(0)
    var peekContentPx by mutableIntStateOf(0)
    var bottomBarPx by mutableIntStateOf(0)
    var insetsPx by mutableIntStateOf(0)
    var peekPaddingPx by mutableIntStateOf(0)

    /** Current height; -1 until the content has been measured. */
    var heightPx by mutableFloatStateOf(-1f)
    /** Height the map pads for: changes only when the sheet comes to rest, not on every frame of a drag. */
    var settledPx by mutableFloatStateOf(0f)
    var isOpen by mutableStateOf(false)
        private set
    private var onOpenChange: (Boolean) -> Unit = {}
    private var animation: Job? = null

    /** Tall enough for all the content, but never past the top overlays. */
    val openPx: Float get() = (handlePx + contentPx + bottomBarPx + insetsPx).toFloat().coerceAtMost(maxPx)

    val collapsedPx: Float
        get() {
            // The drive and teleport peeks show their summary; elsewhere the title and a little more.
            val peek = if (usesMeasuredPeek && peekContentPx > 0) (peekContentPx + peekPaddingPx).toFloat() else minPeekPx
            return (handlePx + peek + bottomBarPx + insetsPx).coerceAtMost(openPx)
        }

    private val measured get() = contentPx > 0 && handlePx > 0

    val dragState = DraggableState { delta -> dragBy(delta) }

    /** Moves the sheet by a finger movement of [delta] (positive = down). Returns what it used. */
    fun dragBy(delta: Float): Float {
        if (!measured) return 0f
        animation?.cancel()
        val from = if (heightPx < 0f) target() else heightPx
        val to = (from - delta).coerceIn(collapsedPx, openPx)
        heightPx = to
        return from - to
    }

    private fun target() = if (isOpen) openPx else collapsedPx

    fun toggle() = animateTo(!isOpen)

    fun settle(velocity: Float) {
        val open = when {
            velocity < -FLING_PX_S -> true
            velocity > FLING_PX_S -> false
            else -> heightPx - collapsedPx > (openPx - collapsedPx) / 2
        }
        animateTo(open)
    }

    fun animateTo(open: Boolean) {
        val changed = open != isOpen
        isOpen = open
        if (changed) onOpenChange(open)
        if (!measured) return
        val to = target()
        animation?.cancel()
        animation = scope.launch {
            if (!open) launch { scroll.animateScrollTo(0) }
            val from = if (heightPx < 0f) to else heightPx
            animate(from, to, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> heightPx = v }
            settledPx = to
        }
    }

    /** Keeps the sheet on its anchor as the content changes, and follows [expanded] from outside. */
    @Composable
    fun Follow(expanded: Boolean, onExpandedChange: (Boolean) -> Unit) {
        onOpenChange = onExpandedChange
        LaunchedEffect(expanded) { if (expanded != isOpen) animateTo(expanded) }
        val anchor = target()
        LaunchedEffect(anchor, measured) {
            // Read the sizes now, not as they were when this effect was created: the first
            // composition runs before anything is measured, and its anchor is 0.
            if (!measured) return@LaunchedEffect
            val now = target()
            if (now > 0f && (heightPx < 0f || animation?.isActive != true)) {
                heightPx = now
                settledPx = now
            }
        }
    }

    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Finger up: open the sheet before the content scrolls.
            if (source == NestedScrollSource.UserInput && available.y < 0f && heightPx in 0f..(openPx - 0.5f)) {
                return Offset(0f, dragBy(available.y))
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // Finger down with the content already at its top: close the sheet.
            if (source == NestedScrollSource.UserInput && available.y > 0f) {
                return Offset(0f, dragBy(available.y))
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            val between = heightPx > collapsedPx + 0.5f && heightPx < openPx - 0.5f
            if (between) {
                settle(available.y)
                return available
            }
            return Velocity.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // Called again after onPreFling, with the velocity already used up. If onPreFling
            // started the snap, leave it: settling again here, on position alone, would turn a
            // quick flick around before the sheet had moved far.
            val between = heightPx > collapsedPx + 0.5f && heightPx < openPx - 0.5f
            if (between && animation?.isActive != true) settle(available.y)
            return Velocity.Zero
        }
    }

    private companion object {
        const val FLING_PX_S = 1200f
    }
}

@Composable
private fun rememberSheetState(): SheetState {
    val scope = rememberCoroutineScope()
    return remember { SheetState(scope) }
}

@Composable
private fun BottomBar(mode: SheetMode, state: SimState, settings: DriveSettings, setup: SetupStatus, routeReady: Boolean, actions: ScreenActions) {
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
                if (mode == SheetMode.Plan) {
                    var editing by rememberSaveable { mutableStateOf(false) }
                    DriveSettingsLine(settings) { editing = true }
                    if (editing) DriveSettingsSheet(settings, actions::changeSettings) { editing = false }
                }
                Button(
                    onClick = actions::startDrive,
                    enabled = !setup.blocking && routeReady,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Start drive", style = MaterialTheme.typography.titleSmall) }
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
