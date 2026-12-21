package io.github.amitmi1.gpsdrivesim.service

import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-process controls for the drive: the UI and the notification write here, the service reads
 * on every tick. Both live in the same process, so no IPC is needed.
 */
object SimControls {
    private val _settings = MutableStateFlow(DriveSettings())
    val settings: StateFlow<DriveSettings> = _settings.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    /** Incremented to ask the service to drive the route again from the start. */
    private val _restartRequests = MutableStateFlow(0)
    val restartRequests: StateFlow<Int> = _restartRequests.asStateFlow()

    /** Scenario requests: a new [ScenarioRequest.id] tells the service to act on it. */
    private val _scenarioRequests = MutableStateFlow(ScenarioRequest(0, null))
    val scenarioRequests: StateFlow<ScenarioRequest> = _scenarioRequests.asStateFlow()

    /** Where a teleport holds the phone. Changing it while holding moves there on the next tick. */
    private val _holdPoint = MutableStateFlow<GeoPoint?>(null)
    val holdPoint: StateFlow<GeoPoint?> = _holdPoint.asStateFlow()

    private var store: AppSettings? = null

    /** Loads saved settings once per process. */
    @Synchronized
    fun init(appSettings: AppSettings) {
        if (store != null) return
        store = appSettings
        _settings.value = appSettings.loadDriveSettings()
    }

    /** Starts [scenario] on the running drive, replacing one that is still active. */
    fun trigger(scenario: Scenario) {
        _scenarioRequests.update { ScenarioRequest(it.id + 1, scenario) }
    }

    fun cancelScenario() {
        _scenarioRequests.update { ScenarioRequest(it.id + 1, null) }
    }

    fun update(transform: (DriveSettings) -> DriveSettings) {
        _settings.update { old ->
            val s = transform(old)
            s.copy(
                targetSpeedKmh = s.targetSpeedKmh.coerceIn(0.0, DriveSettings.MAX_SPEED_KMH),
                updateHz = s.updateHz.coerceIn(DriveSettings.HZ_RANGE),
                accuracyMeters = s.accuracyMeters.coerceIn(1f, 100f),
                timeMultiplier = if (s.timeMultiplier in DriveSettings.MULTIPLIERS) s.timeMultiplier else 1,
                noiseMeters = s.noiseMeters.coerceIn(0f, DriveSettings.MAX_NOISE_M),
            )
        }
        store?.saveDriveSettings(_settings.value)
    }

    fun teleportTo(point: GeoPoint) {
        _holdPoint.value = point
    }

    fun setPaused(value: Boolean) {
        _paused.value = value
    }

    fun requestRestart() {
        _restartRequests.update { it + 1 }
    }

    /** Called when a drive ends, so the next one starts unpaused. */
    fun resetPlayback() {
        _paused.value = false
    }
}
