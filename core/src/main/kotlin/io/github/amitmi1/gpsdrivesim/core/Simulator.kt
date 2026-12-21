package io.github.amitmi1.gpsdrivesim.core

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
 * Drives along a [Route]. Call [advance] with the real time that passed since the previous call;
 * the position is derived from accumulated time and distance, never from counting calls, so a
 * late tick does not make the car drift.
 */
class Simulator(
    val route: Route,
    targetSpeedKmh: Double,
    limits: SpeedLimits = SpeedLimits(),
    /** Used when the route has no altitude of its own. */
    private val defaultAltitude: Double = 30.0,
) {
    private val profile = SpeedProfile(limits)

    var targetSpeedKmh: Double = targetSpeedKmh
        set(value) {
            require(value >= 0)
            field = value
        }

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
        // Integrate in small sub-steps so acceleration and braking stay smooth at low update rates.
        var left = dtSeconds
        while (left > 1e-9) {
            val dt = minOf(left, MAX_SUB_STEP_S)
            val step = profile.step(speedMps, targetSpeedKmh / 3.6, route.lengthMeters - distanceMeters, dt)
            speedMps = step.speed
            distanceMeters = (distanceMeters + step.distance).coerceAtMost(route.lengthMeters)
            left -= dt
        }
        if (route.lengthMeters - distanceMeters < 0.01) {
            distanceMeters = route.lengthMeters
            speedMps = 0.0
        }
        elapsedSeconds += dtSeconds
        return currentFix()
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
