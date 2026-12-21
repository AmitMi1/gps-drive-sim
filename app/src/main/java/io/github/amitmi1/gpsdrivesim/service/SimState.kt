package io.github.amitmi1.gpsdrivesim.service

import io.github.amitmi1.gpsdrivesim.core.ScenarioStatus
import io.github.amitmi1.gpsdrivesim.core.SimFix
import io.github.amitmi1.gpsdrivesim.core.ZoneStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SimPhase { Idle, Running, Arrived, Error }

enum class SimError {
    /** The app is not chosen under Developer options > Select mock location app. */
    NotMockLocationApp,
    /** Location permission was not granted, so the location foreground service cannot start. */
    MissingLocationPermission,
    /** Start was pressed before a route was chosen. */
    NoRoute,
    Unexpected,
}

/** Whether Google Play's fused location provider is also receiving the mock fixes. */
enum class FusedStatus { Off, Starting, Active, Unavailable, Failed }

data class SimState(
    val phase: SimPhase = SimPhase.Idle,
    val fix: SimFix? = null,
    val targetSpeedKmh: Double = 0.0,
    val routeLengthMeters: Double = 0.0,
    val routeName: String? = null,
    val updateHz: Int = 1,
    val accuracyMeters: Float = 5f,
    val error: SimError? = null,
    val errorDetail: String? = null,
    val fusedStatus: FusedStatus = FusedStatus.Off,
    val fixesPublished: Long = 0,
    val paused: Boolean = false,
    /** Real seconds to the destination at the current settings, or null when unknown. */
    val etaSeconds: Double? = null,
    /** Speed limit from bends ahead in km/h, when curve slowing is on and a bend is near. */
    val curveLimitKmh: Double? = null,
    val timeMultiplier: Int = 1,
    /** The active test scenario, if any. */
    val scenario: ScenarioStatus? = null,
    /** Average-speed zone progress, when a zone is set. */
    val zone: ZoneStatus? = null,
    val noiseMeters: Float = 0f,
    /** Whether the last tick published a fix (false during a signal gap). */
    val lastFixPublished: Boolean = true,
)

/**
 * Single source of truth for the running simulation. The service writes it; the UI (and the
 * instrumented test) only observe it, so the screen survives rotation and process-local restarts.
 */
object SimRepository {
    private val _state = MutableStateFlow(SimState())
    val state: StateFlow<SimState> = _state.asStateFlow()

    internal fun update(transform: (SimState) -> SimState) = _state.update(transform)
}
