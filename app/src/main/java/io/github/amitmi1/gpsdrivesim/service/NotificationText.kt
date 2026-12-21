package io.github.amitmi1.gpsdrivesim.service

import io.github.amitmi1.gpsdrivesim.core.ScenarioStatus
import io.github.amitmi1.gpsdrivesim.core.SimFix
import java.util.Locale

/** Title and text of the ongoing drive notification. Pure, so it can be checked off-device. */
data class NotificationText(val title: String, val text: String) {
    companion object {
        fun of(
            fix: SimFix?,
            paused: Boolean,
            scenario: ScenarioStatus?,
            settings: DriveSettings,
            holding: Boolean = false,
        ): NotificationText {
            if (fix == null) {
                return if (holding) NotificationText("Teleporting…", "Preparing the location")
                else NotificationText("Starting the drive…", "Preparing the route")
            }
            if (holding) {
                return NotificationText(
                    String.format(Locale.US, "Teleported · %.5f, %.5f", fix.lat, fix.lon),
                    scenario?.let(::scenarioLine) ?: "Standing still · publishing at ${settings.updateHz} Hz",
                )
            }
            val left = String.format(Locale.US, "%.1f km left", fix.distanceLeftMeters / 1000)
            val speed = String.format(Locale.US, "%.0f km/h", fix.speedMps * 3.6)
            return when {
                fix.arrived -> NotificationText("Arrived · $left", "Still reporting the destination")
                paused -> NotificationText(
                    "Paused · $left",
                    String.format(Locale.US, "Target %.0f km/h", settings.targetSpeedKmh),
                )
                settings.timeMultiplier > 1 -> NotificationText(
                    "${settings.timeMultiplier}× TIME · $speed · $left",
                    "Speed and times are not real time",
                )
                scenario != null -> NotificationText("$speed · $left", scenarioLine(scenario))
                else -> NotificationText("$speed · $left", "Publishing at ${settings.updateHz} Hz")
            }
        }

        /** "Signal gap · 18 s left", or just the name when it is not counting down. */
        fun scenarioLine(s: ScenarioStatus): String =
            s.remainingSeconds?.let { String.format(Locale.US, "%s · %.0f s left", s.label, it.coerceAtLeast(0.0)) }
                ?: s.label
    }
}
