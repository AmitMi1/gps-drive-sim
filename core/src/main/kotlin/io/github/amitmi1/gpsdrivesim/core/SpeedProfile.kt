package io.github.amitmi1.gpsdrivesim.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Limits for the speed profile.
 * @param maxAcceleration speed gain limit in m/s² (about 2 m/s² is a gentle start from standstill).
 * @param maxDeceleration speed loss limit in m/s² for normal braking, including the stop at the destination.
 * @param easeBandMps within this many m/s below the target, acceleration eases off, like a driver
 *   lifting off the pedal, down to [MIN_EASE] of the limit. 0 = full acceleration up to the target.
 *   Braking never eases off: it is what guarantees stopping before bends and at the destination.
 */
data class SpeedLimits(
    val maxAcceleration: Double = 2.0,
    val maxDeceleration: Double = 2.0,
    val easeBandMps: Double = 0.0,
) {
    init {
        require(maxAcceleration > 0 && maxDeceleration > 0 && easeBandMps >= 0)
    }

    companion object {
        const val MIN_EASE = 0.35
    }
}

/** How quickly the car reaches a new target speed. */
enum class Acceleration(val label: String, val limits: SpeedLimits) {
    /** The speed jumps to the target (and brakes) at once: for tests, not realistic. */
    Instant("Instant", SpeedLimits(INSTANT_MPS2, INSTANT_MPS2)),
    /** An everyday driver: 0 to 100 km/h in about 15 s. */
    Normal("Normal", SpeedLimits(2.0, 2.0, easeBandMps = 3.0)),
    /** A brisk driver: 0 to 100 km/h in about 8 s, and firmer braking. */
    Quick("Quick", SpeedLimits(4.0, 4.0, easeBandMps = 3.0)),
}

/** Large but finite, so braking and bend look-ahead stay well-defined; reached in a fraction of a second. */
private const val INSTANT_MPS2 = 1000.0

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
            val ease = if (limits.easeBandMps > 0) {
                ((target - currentSpeed) / limits.easeBandMps).coerceIn(SpeedLimits.MIN_EASE, 1.0)
            } else {
                1.0
            }
            min(target, currentSpeed + limits.maxAcceleration * ease * dtSeconds)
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
