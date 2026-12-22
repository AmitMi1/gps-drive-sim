package io.github.amitmi1.gpsdrivesim.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.MockLocationAppCheck
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.core.SearchResult
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import io.github.amitmi1.gpsdrivesim.ui.theme.ThemeChoice
import io.github.amitmi1.gpsdrivesim.route.PlanResult
import io.github.amitmi1.gpsdrivesim.route.PlannedRoute
import io.github.amitmi1.gpsdrivesim.route.RoutePlanner
import io.github.amitmi1.gpsdrivesim.route.RouteSource
import io.github.amitmi1.gpsdrivesim.route.RouteStore
import io.github.amitmi1.gpsdrivesim.service.DriveSettings
import io.github.amitmi1.gpsdrivesim.service.SimControls
import io.github.amitmi1.gpsdrivesim.service.SimPhase
import io.github.amitmi1.gpsdrivesim.service.SimRepository
import io.github.amitmi1.gpsdrivesim.service.SimulationService
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
fun rememberRouteInputState(): RouteInputState {
    val context = LocalContext.current
    return rememberSaveable(saver = RouteInputState.Saver) {
        val settings = AppSettings(context)
        RouteInputState(settings.lastStart, settings.lastDestination, TapTarget.Start)
    }
}

/** The app's one screen: wires [MainLayout] to Android (permissions, settings, routing, the service). */
@Composable
fun MainScreen(theme: ThemeChoice, onThemeChange: (ThemeChoice) -> Unit) {
    val context = LocalContext.current
    val state by SimRepository.state.collectAsStateWithLifecycle()
    val settings by SimControls.settings.collectAsStateWithLifecycle()
    val selected by RouteStore.selected.collectAsStateWithLifecycle()
    val appSettings = remember { AppSettings(context) }
    val scope = rememberCoroutineScope()
    val input = rememberRouteInputState()
    val planUi = remember { PlanUiState(appSettings.osrmBaseUrl) }
    var setup by remember { mutableStateOf(readSetup(context)) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var followCar by rememberSaveable { mutableStateOf(true) }
    // Android stops showing a permission dialog after it was denied twice; then the app's settings open instead.
    var locationAsked by rememberSaveable { mutableStateOf(false) }
    var notificationsAsked by rememberSaveable { mutableStateOf(false) }
    /** What to start once the permission dialog closes: a drive, a teleport, or nothing. */
    var startWhenGranted by remember { mutableStateOf<String?>(null) }

    LifecycleResumeEffect(Unit) {
        setup = readSetup(context)
        onPauseOrDispose { }
    }

    val running = state.phase == SimPhase.Running || state.phase == SimPhase.Arrived || state.phase == SimPhase.Holding

    // A route made from the start and destination no longer fits once either changes: it goes, so
    // that Route by road / Straight line is chosen again for the new points. A GPX route does not
    // depend on them and stays. Not while driving or teleported, where the points do not plan.
    val currentRoute by rememberUpdatedState(selected)
    val planning by rememberUpdatedState(!running)
    LaunchedEffect(input) {
        snapshotFlow { input.start to input.destination }.drop(1).collect {
            val r = currentRoute
            if (planning && r != null && r.source != RouteSource.Gpx) {
                RouteStore.clear(context)
                planUi.problem = null
            }
        }
    }
    // Back collapses the open drive or teleport panel; elsewhere it leaves the app as usual.
    BackHandler(enabled = expanded && running) { expanded = false }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        setup = readSetup(context)
        val start = startWhenGranted
        if (start != null && setup.hasLocationPermission) {
            ContextCompat.startForegroundService(context, Intent(context, SimulationService::class.java).setAction(start))
        }
        startWhenGranted = null
    }

    fun applyPlan(result: PlanResult, title: String, gpx: Boolean) {
        when (result) {
            is PlanResult.Ok -> {
                RouteStore.select(context, result.route)
                planUi.problem = null
            }
            is PlanResult.Failed -> planUi.problem = PlanProblem(title, result.message, result.canFallBack, gpx)
        }
    }

    val gpxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            planUi.busy = true
            scope.launch {
                applyPlan(RoutePlanner.fromGpx(context, uri), "Couldn\u2019t read the GPX file", gpx = true)
                planUi.busy = false
            }
        }
    }

    val actions = remember(input, planUi) {
        object : ScreenActions {
            fun saveEndpoints() {
                appSettings.lastStart = input.startText
                appSettings.lastDestination = input.destText
            }

            override fun search() {
                val query = planUi.query
                if (planUi.searching || query.isBlank()) return
                planUi.searching = true
                planUi.searchMessage = null
                scope.launch {
                    when (val r = RoutePlanner.searchPlaces(appSettings.searchBaseUrl, query)) {
                        is SearchResult.Found -> {
                            planUi.results = r.places
                            if (r.places.isEmpty()) planUi.searchMessage = "No places found."
                        }
                        is SearchResult.Failed -> {
                            planUi.results = emptyList()
                            planUi.searchMessage = r.message
                        }
                    }
                    planUi.searching = false
                }
            }

            override fun routeByRoad() {
                val from = input.start ?: return
                val to = input.destination ?: return
                saveEndpoints()
                val url = planUi.serverUrl
                appSettings.osrmBaseUrl = url
                planUi.busy = true
                scope.launch {
                    applyPlan(RoutePlanner.byRoad(url, from, to), "Couldn\u2019t make a road route", gpx = false)
                    planUi.busy = false
                }
            }

            override fun straightLine() {
                val from = input.start ?: return
                val to = input.destination ?: return
                saveEndpoints()
                applyPlan(RoutePlanner.straightLine(from, to), "Couldn\u2019t make a straight line", gpx = false)
            }

            override fun importGpx() = gpxPicker.launch(arrayOf("*/*"))

            override fun clearRoute() {
                RouteStore.clear(context)
                planUi.problem = null
            }

            override fun startDrive() {
                SimControls.resetPlayback()
                startWhenGranted = SimulationService.ACTION_START
                permissionLauncher.launch(drivePermissions())
            }

            override fun teleport() {
                val p = input.start ?: return
                saveEndpoints()
                SimControls.teleportTo(p)
                startWhenGranted = SimulationService.ACTION_HOLD
                permissionLauncher.launch(drivePermissions())
            }

            override fun stopDrive() {
                context.startService(SimulationService.stopIntent(context))
            }

            override fun setPaused(paused: Boolean) = SimControls.setPaused(paused)
            override fun restart() = SimControls.requestRestart()
            override fun changeSettings(transform: (DriveSettings) -> DriveSettings) = SimControls.update(transform)
            override fun trigger(scenario: Scenario) = SimControls.trigger(scenario)
            override fun endScenario() = SimControls.cancelScenario()

            override fun openDeveloperOptions() {
                context.startActivity(MockLocationAppCheck.developerOptionsIntent())
            }

            override fun requestLocationPermission() {
                if (locationAsked) {
                    openAppSettings(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                } else {
                    locationAsked = true
                    permissionLauncher.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                }
            }

            override fun requestNotifications() {
                if (Build.VERSION.SDK_INT >= 33 && !notificationsAsked) {
                    notificationsAsked = true
                    permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                } else {
                    openAppSettings(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                }
            }
        }
    }

    val readBack = rememberGpsReadBack(enabled = running && setup.hasLocationPermission)
    val fix = state.fix?.takeIf { running }
    val car = fix?.let { GeoPoint(it.lat, it.lon) }
    val currentlyRunning by rememberUpdatedState(running)
    val currentlyHolding by rememberUpdatedState(state.phase == SimPhase.Holding)

    MainLayout(
        state = state,
        settings = settings,
        setup = setup,
        readBack = readBack,
        input = input,
        planUi = planUi,
        route = selected?.let(::summary),
        actions = actions,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        followCar = followCar,
        onFollowCarChange = { followCar = it },
        theme = theme,
        onThemeChange = onThemeChange,
    ) { top, bottom ->
        RouteMap(
            modifier = Modifier.fillMaxSize(),
            route = selected?.points,
            start = input.start,
            destination = input.destination,
            car = car,
            carBearing = fix?.bearingDeg ?: 0.0,
            followCar = followCar && car != null,
            top = top,
            bottom = bottom,
            // Start and destination are fixed while driving.
            onTap = { p ->
                when {
                    // While teleported, a tap moves there at once.
                    currentlyHolding -> {
                        input.set(TapTarget.Start, p)
                        SimControls.teleportTo(p)
                    }
                    !currentlyRunning -> input.setFromMap(p)
                }
            },
        )
    }
}

private fun summary(r: PlannedRoute) = RouteSummary(
    name = r.name,
    lengthMeters = r.lengthMeters,
    kind = when (r.source) {
        RouteSource.Road -> RouteKind.Road
        RouteSource.StraightLine -> RouteKind.StraightLine
        RouteSource.Gpx -> RouteKind.Gpx
    },
    estimatedSeconds = r.estimatedDurationSeconds,
    hasElevation = r.hasElevation,
)

private fun drivePermissions(): Array<String> = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

private fun readSetup(context: Context) = SetupStatus(
    mockAppSelected = MockLocationAppCheck.isSelected(context),
    hasLocationPermission = hasLocationPermission(context),
    notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled(),
)

private fun openAppSettings(context: Context, action: String) {
    val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        intent.setData(Uri.fromParts("package", context.packageName, null))
    }
    runCatching { context.startActivity(intent) }
        .onFailure {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
}

/** Listens to the platform GPS provider while [enabled], to show that the mock fixes arrive. */
@SuppressLint("MissingPermission")
@Composable
private fun rememberGpsReadBack(enabled: Boolean): ReadBack? {
    val context = LocalContext.current
    var last by remember { mutableStateOf<ReadBack?>(null) }
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val lm = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener { l ->
            last = ReadBack(l.latitude, l.longitude, l.speed * 3.6, l.accuracy, isMock(l))
        }
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
        } catch (e: RuntimeException) {
            // Provider missing or permission revoked: the check simply shows nothing.
        }
        onDispose { lm.removeUpdates(listener) }
    }
    return last
}

private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
private fun isMock(l: Location) = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider
