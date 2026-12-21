package io.github.amitmi1.gpsdrivesim.service

import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.core.SpeedZone
import io.github.amitmi1.gpsdrivesim.route.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Settings the running drive picks up on its next tick. */
data class DriveSettings(
    val targetSpeedKmh: Double = 50.0,
    val updateHz: Int = 1,
    val accuracyMeters: Float = 5f,
    val slowInCurves: Boolean = true,
    /** Simulated time per real second. 1 = real time. Not saved: every launch starts at real time. */
    val timeMultiplier: Int = 1,
    /** Everyday GPS position error, standard deviation per axis in metres. 0 = off (default). */
    val noiseMeters: Float = 0f,
) {
    companion object {
        const val MAX_NOISE_M = 20f
        const val MAX_SPEED_KMH = 250.0
        val HZ_RANGE = 1..5
        val MULTIPLIERS = listOf(1, 2, 5, 10)
    }
}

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

    /** The average-speed zone on the selected route, if any. Saved. */
    private val _zone = MutableStateFlow<SpeedZone?>(null)
    val zone: StateFlow<SpeedZone?> = _zone.asStateFlow()

    private var store: AppSettings? = null

    /** Loads saved settings once per process. */
    @Synchronized
    fun init(appSettings: AppSettings) {
        if (store != null) return
        store = appSettings
        _settings.value = appSettings.loadDriveSettings()
        _zone.value = appSettings.loadZone()
    }

    /** Starts [scenario] on the running drive, replacing one that is still active. */
    fun trigger(scenario: Scenario) {
        _scenarioRequests.update { ScenarioRequest(it.id + 1, scenario) }
    }

    fun cancelScenario() {
        _scenarioRequests.update { ScenarioRequest(it.id + 1, null) }
    }

    fun setZone(zone: SpeedZone?) {
        _zone.value = zone
        store?.saveZone(zone)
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

/** A request from the UI for the running drive; [scenario] null cancels the active one. */
data class ScenarioRequest(val id: Int, val scenario: Scenario?)
