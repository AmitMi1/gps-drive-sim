package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.service.DriveSettings
import io.github.amitmi1.gpsdrivesim.service.SimControls
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Speed and output settings. All of them can change while driving: the service reads them on
 * its next tick. Settings are saved, except the time multiplier, which starts at 1× every launch.
 */
@Composable
fun DriveControlsCard() {
    val s by SimControls.settings.collectAsStateWithLifecycle()

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Speed", fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { SimControls.update { it.copy(targetSpeedKmh = it.targetSpeedKmh - 5) } }) { Text("−5") }
                Text(
                    String.format(Locale.US, "%.0f km/h", s.targetSpeedKmh),
                    style = MaterialTheme.typography.titleLarge,
                )
                FilledTonalButton(onClick = { SimControls.update { it.copy(targetSpeedKmh = it.targetSpeedKmh + 5) } }) { Text("+5") }
            }
            Slider(
                value = s.targetSpeedKmh.toFloat(),
                onValueChange = { v -> SimControls.update { it.copy(targetSpeedKmh = v.roundToInt().toDouble()) } },
                valueRange = 0f..DriveSettings.MAX_SPEED_KMH.toFloat(),
            )
            Text(
                "The car accelerates and brakes at about 2 m/s² toward this speed, and stops smoothly at the destination.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Slow down in curves")
                    Text("Keeps sideways acceleration under 2.5 m/s².", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = s.slowInCurves, onCheckedChange = { v -> SimControls.update { it.copy(slowInCurves = v) } })
            }

            Text("Time multiplier", fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DriveSettings.MULTIPLIERS.forEach { m ->
                    FilterChip(
                        selected = s.timeMultiplier == m,
                        onClick = { SimControls.update { it.copy(timeMultiplier = m) } },
                        label = { Text(if (m == 1) "1× real time" else "$m×") },
                    )
                }
            }
            if (s.timeMultiplier > 1) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(
                        "FAST-FORWARD ${s.timeMultiplier}×: the car moves ${s.timeMultiplier} times faster than the " +
                            "speed it reports. Positions and speeds no longer match, so apps that check this will " +
                            "see unrealistic data. Use 1× for realistic tests.",
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Text("Output", fontWeight = FontWeight.Bold)
            Text("Update rate", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DriveSettings.HZ_RANGE.forEach { hz ->
                    FilterChip(
                        selected = s.updateHz == hz,
                        onClick = { SimControls.update { it.copy(updateHz = hz) } },
                        label = { Text("$hz Hz") },
                    )
                }
            }
            Text(String.format(Locale.US, "Reported accuracy: %.0f m", s.accuracyMeters), style = MaterialTheme.typography.bodySmall)
            Slider(
                value = s.accuracyMeters,
                onValueChange = { v -> SimControls.update { it.copy(accuracyMeters = v.roundToInt().toFloat()) } },
                valueRange = 1f..50f,
            )
        }
    }
}
