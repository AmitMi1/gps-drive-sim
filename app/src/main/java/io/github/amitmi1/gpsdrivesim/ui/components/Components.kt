package io.github.amitmi1.gpsdrivesim.ui.components

import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amitmi1.gpsdrivesim.ui.TitleWithInfo
import io.github.amitmi1.gpsdrivesim.ui.theme.Readout
import io.github.amitmi1.gpsdrivesim.ui.theme.SimTheme

/** Always on the map: says whether mock locations are being published. */
@Composable
fun MockStatePill(state: String, modifier: Modifier = Modifier) {
    val c = SimTheme.colors
    Surface(
        color = c.mockContainer,
        contentColor = c.onMockContainer,
        shape = CircleShape,
        shadowElevation = 2.dp,
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).background(c.mock, CircleShape))
            Text("MOCK GPS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            Text(state, style = MaterialTheme.typography.labelMedium.merge(Readout.body))
        }
    }
}

/** Full-width banner while fast-forward is on, so nobody mistakes the data for real time. */
@Composable
fun WarpBanner(multiplier: Int, modifier: Modifier = Modifier) {
    val c = SimTheme.colors
    Surface(color = c.warp, contentColor = c.onWarp, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("$multiplier×", style = MaterialTheme.typography.titleLarge.merge(Readout.body), fontWeight = FontWeight.Bold)
            Column {
                Text("FAST-FORWARD ON", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text("Published speed and times are not real time", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Small "10× TIME" tag next to a speed readout. */
@Composable
fun WarpTag(multiplier: Int) {
    val c = SimTheme.colors
    Surface(color = c.warp, contentColor = c.onWarp, shape = RoundedCornerShape(8.dp)) {
        Text(
            "$multiplier× TIME",
            style = MaterialTheme.typography.labelSmall.merge(Readout.body),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

enum class ProblemLevel { Error, Warning }

/** A problem with a short explanation and, usually, the one action that fixes it. */
@Composable
fun ProblemBanner(
    level: ProblemLevel,
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
    secondAction: String? = null,
    onSecondAction: () -> Unit = {},
    info: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val (container, content, accent) = when (level) {
        ProblemLevel.Error -> Triple(scheme.errorContainer, scheme.onErrorContainer, scheme.error)
        ProblemLevel.Warning -> Triple(SimTheme.colors.warningContainer, SimTheme.colors.onWarningContainer, SimTheme.colors.warning)
    }
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(24.dp).background(accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("!", color = container, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (info != null) {
                    TitleWithInfo(title, info, style = MaterialTheme.typography.titleSmall, bold = false)
                } else {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                }
                if (body != null) Text(body, style = MaterialTheme.typography.bodySmall)
                if (action != null || secondAction != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (action != null) {
                            Button(
                                onClick = onAction,
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = container),
                            ) { Text(action) }
                        }
                        if (secondAction != null) {
                            TextButton(onClick = onSecondAction, colors = ButtonDefaults.textButtonColors(contentColor = content)) {
                                Text(secondAction)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Pause/Resume, Stop and Restart, pinned at the bottom of the drive sheet. */
@Composable
fun PlaybackBar(
    paused: Boolean,
    canPause: Boolean,
    onPauseResume: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = onPauseResume, enabled = canPause, modifier = Modifier.weight(1f).height(52.dp)) {
            Text(if (paused) "Resume" else "Pause", style = MaterialTheme.typography.titleSmall)
        }
        OutlinedButton(onClick = onStop, modifier = Modifier.height(52.dp)) {
            Text("Stop", style = MaterialTheme.typography.titleSmall)
        }
        OutlinedIconButton(
            onClick = onRestart,
            modifier = Modifier.size(52.dp).semantics { contentDescription = "Restart the drive from the start" },
            // Same outline and colour as the Stop button beside it.
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(RestartIcon, contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}

/** Material's "restart" symbol (an arrow circling back), drawn as a vector so it sits centred at any font. */
private val RestartIcon: ImageVector = ImageVector.Builder("Restart", 24.dp, 24.dp, 24f, 24f).addPath(
    pathData = addPathNodes(
        "M12,5V2L8,6l4,4V7c3.31,0 6,2.69 6,6c0,2.97 -2.16,5.43 -5,5.91v2.02c3.95,-0.49 7,-3.85 7,-7.93" +
            "C20,8.58 16.42,5 12,5z M6,13c0,-1.65 0.67,-3.15 1.76,-4.24L6.34,7.34C4.9,8.79 4,10.79 4,13" +
            "c0,4.08 3.05,7.44 7,7.93v-2.02C8.17,18.43 6,15.97 6,13z",
    ),
    fill = SolidColor(Color.Black),
).build()

/** A big number with its unit, e.g. "87 km/h", and a small label above it. */
@Composable
fun Metric(
    label: String,
    value: String,
    unit: String?,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    valueColor: Color = Color.Unspecified,
) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = if (big) Readout.hero else Readout.medium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            if (unit != null) {
                Text(
                    unit,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = if (big) 12.dp else 5.dp),
                )
            }
        }
    }
}

/** Two metrics side by side. */
@Composable
fun MetricRow(left: @Composable (Modifier) -> Unit, right: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        left(Modifier.weight(1f))
        right(Modifier.weight(1f))
    }
}

/** Label on the left, value on the right. */
@Composable
fun StatusRow(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(Readout.body), color = valueColor)
    }
}

/** − value + with steps of [step], for the target speed. */
@Composable
fun ValueStepper(value: String, unit: String, onMinus: () -> Unit, onPlus: () -> Unit, step: Int, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = onMinus,
            modifier = Modifier.size(44.dp).semantics { contentDescription = "$label minus $step" },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ) { Text("−", fontSize = 20.sp) }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = Readout.medium)
            Text(unit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 3.dp, bottom = 5.dp))
        }
        FilledTonalButton(
            onClick = onPlus,
            modifier = Modifier.size(44.dp).semantics { contentDescription = "$label plus $step" },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ) { Text("+", fontSize = 20.sp) }
    }
}

/** A quiet card for grouped content inside a sheet. */
@Composable
fun SheetCard(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable () -> Unit) {
    Surface(color = color, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

/** Small uppercase-style section label. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 4.dp),
    )
}

/** The scenario that is running now, with its countdown. */
@Composable
fun ActiveScenarioCard(name: String, detail: String, remainingSeconds: Double?, totalSeconds: Double?, onEnd: () -> Unit) {
    val c = SimTheme.colors
    Surface(color = c.mockContainer, contentColor = c.onMockContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("ACTIVE SCENARIO", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleSmall)
                    Text(detail, style = MaterialTheme.typography.bodySmall)
                }
                if (remainingSeconds != null) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(String.format(java.util.Locale.US, "%.0f", remainingSeconds.coerceAtLeast(0.0)), style = Readout.large)
                        Text("s left", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                    }
                }
            }
            if (remainingSeconds != null && totalSeconds != null && totalSeconds > 0) {
                LinearProgressIndicator(
                    progress = { (1 - remainingSeconds / totalSeconds).toFloat().coerceIn(0f, 1f) },
                    color = c.mock,
                    trackColor = c.mock.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            TextButton(onClick = onEnd, colors = ButtonDefaults.textButtonColors(contentColor = c.onMockContainer)) { Text("End it") }
        }
    }
}

/** The drag handle at the top of the sheet. */
@Composable
fun SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = 36.dp, height = 4.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)),
        )
    }
}
