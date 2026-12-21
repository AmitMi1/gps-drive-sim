package io.github.amitmi1.gpsdrivesim.service

import android.location.Location
import android.os.SystemClock
import io.github.amitmi1.gpsdrivesim.core.SimFix

/** Below this speed a real receiver has no meaningful course, so no bearing is reported. */
private const val MIN_SPEED_FOR_BEARING_MPS = 0.5

/**
 * Builds a complete Android [Location] for [provider] from a simulated fix, stamped with the
 * current wall-clock time and the current elapsed-realtime clock.
 */
fun SimFix.toLocation(
    provider: String,
    accuracyMeters: Float,
    wallTimeMillis: Long = System.currentTimeMillis(),
    elapsedRealtimeNanos: Long = SystemClock.elapsedRealtimeNanos(),
): Location = Location(provider).also { l ->
    l.latitude = lat
    l.longitude = lon
    l.altitude = altitude
    l.speed = speedMps.toFloat()
    l.accuracy = accuracyMeters
    l.time = wallTimeMillis
    l.elapsedRealtimeNanos = elapsedRealtimeNanos
    l.verticalAccuracyMeters = accuracyMeters * 1.5f
    l.speedAccuracyMetersPerSecond = 0.5f
    if (speedMps >= MIN_SPEED_FOR_BEARING_MPS) {
        l.bearing = bearingDeg.toFloat()
        l.bearingAccuracyDegrees = 10f
    }
}
