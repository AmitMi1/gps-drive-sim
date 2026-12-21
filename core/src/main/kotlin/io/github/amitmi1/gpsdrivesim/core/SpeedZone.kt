package io.github.amitmi1.gpsdrivesim.core

/**
 * An average-speed (section control) zone along a route: from [startMeters] to [endMeters] of the
 * route, with an average speed limit of [limitKmh].
 */
data class SpeedZone(val startMeters: Double, val endMeters: Double, val limitKmh: Double) {
    init {
        require(endMeters > startMeters) { "Zone end must be after its start" }
        require(limitKmh > 0) { "Zone limit must be above zero" }
    }

    val lengthMeters: Double get() = endMeters - startMeters

    /** Shortest legal time through the zone, in seconds. */
    val minSeconds: Double get() = lengthMeters / (limitKmh / 3.6)
}

enum class ZonePhase { Before, Inside, Done, Missed }

data class ZoneStatus(
    val zone: SpeedZone,
    val phase: ZonePhase,
    /** Metres to the zone start while [ZonePhase.Before]. */
    val distanceToStartMeters: Double,
    val metersInZone: Double,
    val secondsInZone: Double,
    /** Average speed in the zone so far (or final, once [ZonePhase.Done]); null before entry. */
    val averageKmh: Double?,
    /**
     * Inside the zone: the highest constant speed for the rest of it that keeps the average at
     * the limit. Null when the limit can no longer be kept (or outside the zone).
     */
    val maxSpeedForRestKmh: Double?,
) {
    val overLimit: Boolean get() = averageKmh != null && averageKmh > zone.limitKmh + 1e-9 &&
        (phase == ZonePhase.Done || maxSpeedForRestKmh == null)
}

/**
 * Follows a drive through a [SpeedZone]. Entry and exit times are interpolated between updates,
 * so the result does not depend on the update rate.
 */
class ZoneTracker(val zone: SpeedZone, startDistanceMeters: Double = 0.0) {
    private var phase = if (startDistanceMeters > zone.startMeters) ZonePhase.Missed else ZonePhase.Before
    private var lastDistance = startDistanceMeters
    private var lastTime: Double? = null
    private var entryTime = 0.0
    private var exitTime = 0.0

    fun update(distanceMeters: Double, elapsedSeconds: Double): ZoneStatus {
        val prevD = lastDistance
        val prevT = lastTime ?: elapsedSeconds
        fun timeAt(d: Double): Double =
            if (distanceMeters - prevD < 1e-9) elapsedSeconds
            else prevT + (elapsedSeconds - prevT) * ((d - prevD) / (distanceMeters - prevD)).coerceIn(0.0, 1.0)

        if (phase == ZonePhase.Before && distanceMeters >= zone.startMeters) {
            entryTime = timeAt(zone.startMeters)
            phase = ZonePhase.Inside
        }
        if (phase == ZonePhase.Inside && distanceMeters >= zone.endMeters) {
            exitTime = timeAt(zone.endMeters)
            phase = ZonePhase.Done
        }
        lastDistance = distanceMeters
        lastTime = elapsedSeconds
        return status(distanceMeters, elapsedSeconds)
    }

    private fun status(d: Double, t: Double): ZoneStatus = when (phase) {
        ZonePhase.Before, ZonePhase.Missed ->
            ZoneStatus(zone, phase, (zone.startMeters - d).coerceAtLeast(0.0), 0.0, 0.0, null, null)
        ZonePhase.Inside -> {
            val meters = d - zone.startMeters
            val seconds = t - entryTime
            val left = zone.endMeters - d
            val timeLeft = zone.minSeconds - seconds
            val maxRest = if (timeLeft > 0) left / timeLeft * 3.6 else null
            ZoneStatus(zone, phase, 0.0, meters, seconds, if (seconds > 0) meters / seconds * 3.6 else null, maxRest)
        }
        ZonePhase.Done -> {
            val seconds = exitTime - entryTime
            ZoneStatus(zone, phase, 0.0, zone.lengthMeters, seconds, if (seconds > 0) zone.lengthMeters / seconds * 3.6 else null, null)
        }
    }
}
