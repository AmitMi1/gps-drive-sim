package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.core.SpeedZone
import io.github.amitmi1.gpsdrivesim.core.ZonePhase
import io.github.amitmi1.gpsdrivesim.core.ZoneStatus
import io.github.amitmi1.gpsdrivesim.route.PlannedRoute
import io.github.amitmi1.gpsdrivesim.service.SimControls
import java.util.Locale

/**
 * Average-speed (section control) zone on the selected route: set by km or by tapping the map,
 * shown in orange on the map, and followed live while driving.
 */
@Composable
fun ZoneCard(route: PlannedRoute?, input: RouteInputState, status: ZoneStatus?, running: Boolean) {
    val zone by SimControls.zone.collectAsStateWithLifecycle()
    val lengthKm = (route?.lengthMeters ?: 0.0) / 1000

    val startKm = input.zoneStartText.trim().toDoubleOrNull()
    val endKm = input.zoneEndText.trim().toDoubleOrNull()
    val limit = input.zoneLimitText.trim().toDoubleOrNull()
    val problem = when {
        route == null -> "Choose a route first."
        startKm == null || endKm == null || limit == null -> null
        startKm < 0 || endKm > lengthKm + 0.005 -> String.format(Locale.US, "The zone must lie within the route (0–%.2f km).", lengthKm)
        endKm <= startKm -> "The zone end must come after its start."
        limit <= 0 -> "The limit must be above 0 km/h."
        else -> null
    }
    val canSet = route != null && startKm != null && endKm != null && limit != null && problem == null

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Average-speed zone", fontWeight = FontWeight.Bold)
            Text(
                "A stretch of the route with an average speed limit, like a section-control camera pair.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Map tap sets:", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = input.tapTarget == TapTarget.ZoneStart,
                    onClick = { input.tapTarget = TapTarget.ZoneStart },
                    enabled = route != null,
                    label = { Text("Zone start") },
                )
                FilterChip(
                    selected = input.tapTarget == TapTarget.ZoneEnd,
                    onClick = { input.tapTarget = TapTarget.ZoneEnd },
                    enabled = route != null,
                    label = { Text("Zone end") },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Start km", input.zoneStartText, { input.zoneStartText = it }, route != null)
                NumberField("End km", input.zoneEndText, { input.zoneEndText = it }, route != null)
                NumberField("Limit km/h", input.zoneLimitText, { input.zoneLimitText = it }, route != null)
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = canSet,
                    onClick = { SimControls.setZone(SpeedZone(startKm!! * 1000, endKm!! * 1000, limit!!)) },
                ) { Text(if (zone == null) "Set zone" else "Update zone") }
                OutlinedButton(enabled = zone != null, onClick = { SimControls.setZone(null) }) { Text("Clear") }
            }
            zone?.let { z ->
                Text(
                    String.format(
                        Locale.US, "Zone: km %.2f–%.2f (%.2f km), average limit %.0f km/h, shortest legal time %s",
                        z.startMeters / 1000, z.endMeters / 1000, z.lengthMeters / 1000, z.limitKmh, formatMinSec(z.minSeconds),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (route != null && z.endMeters > route.lengthMeters + 5) {
                    Text("This zone goes past the end of the selected route.", color = MaterialTheme.colorScheme.error)
                }
            }
            if (running && status != null) ZoneProgress(status)
        }
    }
}

@Composable
private fun ZoneProgress(s: ZoneStatus) {
    val warn = s.overLimit
    Card(
        colors = if (warn) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        else CardDefaults.cardColors(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            when (s.phase) {
                ZonePhase.Before -> Text(String.format(Locale.US, "Zone starts in %.2f km", s.distanceToStartMeters / 1000))
                ZonePhase.Missed -> Text("Zone was set after the car passed its start: not measured on this drive.")
                ZonePhase.Inside -> {
                    Text("In the zone", fontWeight = FontWeight.Bold)
                    Text(String.format(Locale.US, "%.2f of %.2f km, %s", s.metersInZone / 1000, s.zone.lengthMeters / 1000, formatMinSec(s.secondsInZone)))
                    s.averageKmh?.let { Text(String.format(Locale.US, "Average so far: %.1f km/h (limit %.0f)", it, s.zone.limitKmh)) }
                    Text(
                        s.maxSpeedForRestKmh?.let { String.format(Locale.US, "To finish at the limit: at most %.0f km/h from here", it) }
                            ?: "The average limit can no longer be kept.",
                    )
                }
                ZonePhase.Done -> {
                    Text("Zone done", fontWeight = FontWeight.Bold)
                    s.averageKmh?.let {
                        Text(String.format(Locale.US, "Average %.1f km/h over %.2f km in %s: %s", it, s.zone.lengthMeters / 1000,
                            formatMinSec(s.secondsInZone), if (warn) "OVER the limit" else "within the limit"))
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, enabled: Boolean) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        enabled = enabled,
        isError = value.isNotBlank() && value.trim().toDoubleOrNull() == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(110.dp),
    )
}

internal fun formatMinSec(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}
