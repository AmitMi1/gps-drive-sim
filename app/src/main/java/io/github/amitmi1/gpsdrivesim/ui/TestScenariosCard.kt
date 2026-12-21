package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.amitmi1.gpsdrivesim.core.Scenario
import io.github.amitmi1.gpsdrivesim.core.ScenarioStatus
import io.github.amitmi1.gpsdrivesim.service.DriveSettings
import io.github.amitmi1.gpsdrivesim.service.SimControls
import java.util.Locale
import kotlin.math.roundToInt

/** GPS noise and test scenarios that can be triggered while driving. */
@Composable
fun TestScenariosCard(running: Boolean, active: ScenarioStatus?) {
    val settings by SimControls.settings.collectAsStateWithLifecycle()
    var gapS by rememberSaveable { mutableStateOf("10") }
    var degradeS by rememberSaveable { mutableStateOf("30") }
    var degradeM by rememberSaveable { mutableStateOf("50") }
    var jumpM by rememberSaveable { mutableStateOf("100") }
    var standS by rememberSaveable { mutableStateOf("20") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("GPS noise", fontWeight = FontWeight.Bold)
            Text(
                if (settings.noiseMeters <= 0f) "Off: every fix lies exactly on the route."
                else String.format(Locale.US, "About ±%.0f m, drifting slowly like a real receiver.", settings.noiseMeters),
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = settings.noiseMeters,
                onValueChange = { v -> SimControls.update { it.copy(noiseMeters = v.roundToInt().toFloat()) } },
                valueRange = 0f..DriveSettings.MAX_NOISE_M,
            )

            Text("Test scenarios", fontWeight = FontWeight.Bold)
            Text(
                if (running) "Each runs once on the current drive; a new one replaces the active one. Times are drive time (the multiplier speeds them up)."
                else "Start a drive to trigger scenarios.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (active != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Active: ${active.label}" + (active.remainingSeconds?.let { String.format(Locale.US, ", %.0f s left", it.coerceAtLeast(0.0)) } ?: ""),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { SimControls.cancelScenario() }) { Text("Cancel") }
                    }
                }
            }
            ScenarioRow("Signal gap", "No fixes at all; the car keeps moving.", running,
                fields = { Num("seconds", gapS) { gapS = it } },
                build = { gapS.num()?.let { Scenario.SignalGap(it) } })
            ScenarioRow("Accuracy degradation", "Reported accuracy and real error grow, as under tall buildings.", running,
                fields = { Num("seconds", degradeS) { degradeS = it }; Num("metres", degradeM) { degradeM = it } },
                build = { val s = degradeS.num(); val m = degradeM.num(); if (s != null && m != null) Scenario.AccuracyDegradation(s, m.toFloat()) else null })
            ScenarioRow("Position jump", "One fix off to the right of the road, with normal accuracy.", running,
                fields = { Num("metres", jumpM) { jumpM = it } },
                build = { jumpM.num()?.let { Scenario.PositionJump(it) } })
            ScenarioRow("Standstill", "Brakes normally, stands still, then drives on.", running,
                fields = { Num("seconds", standS) { standS = it } },
                build = { standS.num()?.let { Scenario.Standstill(it) } })
        }
    }
}

@Composable
private fun ScenarioRow(
    title: String,
    description: String,
    running: Boolean,
    fields: @Composable () -> Unit,
    build: () -> Scenario?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(description, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            fields()
            val scenario = build()
            FilledTonalButton(enabled = running && scenario != null, onClick = { scenario?.let(SimControls::trigger) }) { Text("Trigger") }
        }
    }
}

@Composable
private fun Num(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        isError = value.num() == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(100.dp),
    )
}

/** A positive number, or null. */
private fun String.num(): Double? = trim().toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }
