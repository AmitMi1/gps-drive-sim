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
            TitleWithInfo(
                "Target speed",
                "The speed the car tries to drive at. It speeds up and slows down gradually, like a normal " +
                    "driver (0 to 100 km/h in about 14 seconds), slows for sharp bends if that option is on, and " +
                    "stops smoothly at the destination. You can change it while driving; 0 makes the car stop and wait.",
            )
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    TitleWithInfo(
                        "Slow down for bends",
                        "When on, the car brakes before sharp bends and speeds up again after them, like a real " +
                            "driver (it keeps the sideways force below 2.5 m/s²). Turn it off to hold the exact target " +
                            "speed everywhere, for example to test speed warnings.",
                        bold = false,
                    )
                    Text("Instead of taking sharp turns at full speed.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = s.slowInCurves, onCheckedChange = { v -> SimControls.update { it.copy(slowInCurves = v) } })
            }

            TitleWithInfo(
                "Fast-forward",
                "Plays the drive faster than real time, to get far along the route quickly. At 10× the car really " +
                    "moves ten times faster, but the speed it reports stays the target speed, so the movement and " +
                    "the speed do not match. Apps that compare them may react strangely. Use 1× (real time) for " +
                    "any test whose result matters. It goes back to 1× every time the app starts.",
            )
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
                            "speed it reports, so other apps see unrealistic data. Switch back to 1× for real tests.",
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            TitleWithInfo(
                "Location updates per second",
                "How often a new location is sent to the phone. A phone's GPS normally reports once per second " +
                    "(1 Hz), which is what most apps expect. Higher rates (up to 5 Hz) help test apps that ask for " +
                    "faster updates.",
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DriveSettings.HZ_RANGE.forEach { hz ->
                    FilterChip(
                        selected = s.updateHz == hz,
                        onClick = { SimControls.update { it.copy(updateHz = hz) } },
                        label = { Text("$hz Hz") },
                    )
                }
            }
            TitleWithInfo(
                String.format(Locale.US, "Reported accuracy: %.0f m", s.accuracyMeters),
                "Every location carries an accuracy value: the radius in which the true position should lie (the " +
                    "pale circle around the dot in map apps). This setting only changes that number; the locations " +
                    "stay exactly on the route. To make them really wander, use GPS noise below. Good outdoor GPS " +
                    "is about 3 to 5 m.",
                bold = false,
            )
            Slider(
                value = s.accuracyMeters,
                onValueChange = { v -> SimControls.update { it.copy(accuracyMeters = v.roundToInt().toFloat()) } },
                valueRange = 1f..50f,
            )
        }
    }
}
