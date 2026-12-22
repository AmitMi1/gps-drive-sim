package io.github.amitmi1.gpsdrivesim.service

import io.github.amitmi1.gpsdrivesim.core.Acceleration
import io.github.amitmi1.gpsdrivesim.core.Scenario

/** Settings the running drive picks up on its next tick. */
data class DriveSettings(
    val targetSpeedKmh: Double = 50.0,
    val updateHz: Int = 1,
    val accuracyMeters: Float = 5f,
    val slowInCurves: Boolean = true,
    /** How quickly the car reaches a new target speed. */
    val acceleration: Acceleration = Acceleration.Normal,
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

/** A request from the UI for the running drive; [scenario] null cancels the active one. */
data class ScenarioRequest(val id: Int, val scenario: Scenario?)
