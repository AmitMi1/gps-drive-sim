package io.github.amitmi1.gpsdrivesim.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Limits for the speed profile.
 * @param maxAcceleration speed gain limit in m/s² (about 2 m/s² is a gentle start from standstill).
 * @param maxDeceleration speed loss limit in m/s² for normal braking, including the stop at the destination.
 */
data class SpeedLimits(
    val maxAcceleration: Double = 2.0,
    val maxDeceleration: Double = 2.0,
) {
    init {
        require(maxAcceleration > 0 && maxDeceleration > 0)
    }
}

/**
 * Moves the current speed toward a target without exceeding the acceleration limits, and brakes
 * early enough to stop exactly at the end of the route.
 */
class SpeedProfile(private val limits: SpeedLimits = SpeedLimits()) {

    /**
     * Highest speed (m/s) that still allows stopping within [remainingMeters] at the braking limit.
     */
    fun stoppingSpeed(remainingMeters: Double): Double =
        sqrt(2 * limits.maxDeceleration * max(0.0, remainingMeters))

    /**
     * One integration step.
     * @return the new speed (m/s) and the distance (m) covered during [dtSeconds].
     */
    fun step(currentSpeed: Double, targetSpeed: Double, remainingMeters: Double, dtSeconds: Double): Step {
        require(dtSeconds >= 0)
        if (dtSeconds == 0.0) return Step(currentSpeed, 0.0)
        val target = max(0.0, targetSpeed)
        // Follow the target within the acceleration and deceleration limits.
        val following = if (target > currentSpeed) {
            min(target, currentSpeed + limits.maxAcceleration * dtSeconds)
        } else {
            max(target, currentSpeed - limits.maxDeceleration * dtSeconds)
        }
        // Look ahead: never go faster than what still lets us stop at the end of the route.
        // The check uses the distance left after this step, so the car never overshoots.
        val newSpeed = min(following, stoppingSpeed(remainingMeters - currentSpeed * dtSeconds))
        val distance = min(max(0.0, remainingMeters), (currentSpeed + newSpeed) / 2 * dtSeconds)
        return Step(newSpeed, distance)
    }

    data class Step(val speed: Double, val distance: Double)
}
