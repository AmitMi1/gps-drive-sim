package io.github.amitmi1.gpsdrivesim.core

import kotlin.math.max
import kotlin.math.min

/** One simulated GPS fix, before it is turned into an Android Location. */
data class SimFix(
    val lat: Double,
    val lon: Double,
    val altitude: Double,
    val speedMps: Double,
    val bearingDeg: Double,
    val distanceDoneMeters: Double,
    val distanceLeftMeters: Double,
    val elapsedSeconds: Double,
    val arrived: Boolean,
)

/**
 * Drives along a [Route]. Call [advance] with the simulated time that passed since the previous
 * call; the position is derived from accumulated time and distance, never from counting calls, so a
 * late tick does not make the car drift.
 */
class Simulator(
    val route: Route,
    targetSpeedKmh: Double,
    limits: SpeedLimits = SpeedLimits(),
    /** Used when the route has no altitude of its own. */
    private val defaultAltitude: Double = 30.0,
    slowInCurves: Boolean = false,
    /** Sideways acceleration (m/s²) considered comfortable in bends. */
    private val lateralAccel: Double = 2.5,
) {
    /** Acceleration and braking limits; can change while driving. */
    var limits: SpeedLimits = limits
        set(value) {
            field = value
            profile = SpeedProfile(value)
        }
    private var profile = SpeedProfile(limits)
    private var curves: CurveSpeedLimits? = null

    var targetSpeedKmh: Double = targetSpeedKmh
        set(value) {
            require(value >= 0)
            field = value
        }

    /** Slow down ahead of sharp bends. Computed on first use, since long routes have many points. */
    var slowInCurves: Boolean = slowInCurves
        set(value) {
            field = value
            if (value && curves == null) curves = CurveSpeedLimits(route, lateralAccel)
        }

    init {
        if (slowInCurves) curves = CurveSpeedLimits(route, lateralAccel)
    }

    /** Extra speed cap in m/s, used by scenarios such as a standstill. +∞ means none. */
    var speedCapMps: Double = Double.POSITIVE_INFINITY

    var distanceMeters = 0.0
        private set
    var speedMps = 0.0
        private set
    var elapsedSeconds = 0.0
        private set

    val arrived: Boolean get() = route.lengthMeters - distanceMeters < 0.01 && speedMps < 0.01

    /** Advance by [dtSeconds] of simulated time and return the resulting fix. */
    fun advance(dtSeconds: Double): SimFix {
        require(dtSeconds >= 0)
        integrate(dtSeconds, MAX_SUB_STEP_S)
        elapsedSeconds += dtSeconds
        return currentFix()
    }

    /** Stop dead (pause). The next [advance] accelerates from standstill again. */
    fun stopInstantly() {
        speedMps = 0.0
    }

    /** Speed limit at the current position from bends ahead, or +∞ when curve slowing is off. */
    fun curveLimitMps(): Double =
        if (slowInCurves) curves!!.allowedSpeed(distanceMeters, speedMps, limits.maxDeceleration) else Double.POSITIVE_INFINITY

    /**
     * Seconds to the destination if the current target speed is kept, found by simulating ahead on a
     * copy with coarse steps. Returns null if the car would not arrive within [maxSeconds].
     */
    fun estimateRemainingSeconds(maxSeconds: Double = 48 * 3600.0): Double? {
        if (arrived) return 0.0
        if (targetSpeedKmh <= 0.0) return null
        val copy = Simulator(route, targetSpeedKmh, limits, defaultAltitude, false, lateralAccel)
        copy.curves = curves
        copy.slowInCurves = slowInCurves
        copy.distanceMeters = distanceMeters
        copy.speedMps = speedMps
        var t = 0.0
        while (!copy.arrived && t < maxSeconds) {
            copy.integrate(1.0, 0.25)
            t += 1.0
        }
        return if (copy.arrived) t else null
    }

    private fun integrate(dtSeconds: Double, subStep: Double) {
        var left = dtSeconds
        while (left > 1e-9) {
            val dt = minOf(left, subStep)
            val target = min(min(targetSpeedKmh / 3.6, curveLimitMps()), speedCapMps)
            val step = profile.step(speedMps, target, route.lengthMeters - distanceMeters, dt)
            speedMps = step.speed
            distanceMeters = (distanceMeters + step.distance).coerceAtMost(route.lengthMeters)
            left -= dt
        }
        if (route.lengthMeters - distanceMeters < 0.01) {
            distanceMeters = route.lengthMeters
            speedMps = 0.0
        }
        speedMps = max(0.0, speedMps)
    }

    fun currentFix(): SimFix {
        val pos = route.positionAt(distanceMeters)
        return SimFix(
            lat = pos.point.lat,
            lon = pos.point.lon,
            altitude = pos.point.altitude ?: defaultAltitude,
            speedMps = speedMps,
            bearingDeg = pos.bearingDeg,
            distanceDoneMeters = distanceMeters,
            distanceLeftMeters = route.lengthMeters - distanceMeters,
            elapsedSeconds = elapsedSeconds,
            arrived = arrived,
        )
    }

    private companion object {
        const val MAX_SUB_STEP_S = 0.05
    }
}
