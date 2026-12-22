package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A title with a small "i" button that shows a longer explanation underneath. Use it where a
 * label alone is not enough for someone who does not know GPS or Android testing.
 *
 * [below] goes under the title (a hint or a status line); [trailing] goes at the end of the
 * row (a button, a switch, a value). The explanation always opens under all of it, across the
 * full width, so it never pushes the controls beside the title aside.
 */
@Composable
fun TitleWithInfo(
    title: String,
    info: String,
    modifier: Modifier = Modifier,
    bold: Boolean = true,
    style: TextStyle = LocalTextStyle.current,
    below: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(if (trailing != null) Modifier.weight(1f) else Modifier.weight(1f, fill = false)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = style,
                        fontWeight = if (bold) FontWeight.Bold else null,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    InfoButton(open = open, about = title) { open = !open }
                }
                below?.invoke()
            }
            trailing?.invoke(this)
        }
        InfoPanel(open, info)
    }
}

/** A "More about …" link that shows an explanation underneath, for help not tied to one title. */
@Composable
fun MoreInfo(label: String, info: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        TextButton(onClick = { open = !open }) { Text(if (open) "Hide" else label) }
        InfoPanel(open, info)
    }
}

@Composable
private fun InfoButton(open: Boolean, about: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = (if (open) "Hide help: " else "Help: ") + about },
    ) {
        val color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        Box(
            Modifier.size(20.dp).border(1.5.dp, color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("i", color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InfoPanel(open: Boolean, info: String) {
    // Grows downwards only, from its top edge, and fades: nothing beside it moves.
    AnimatedVisibility(
        visible = open,
        enter = expandVertically(tween(220), expandFrom = Alignment.Top) + fadeIn(tween(220, delayMillis = 60)),
        exit = fadeOut(tween(120)) + shrinkVertically(tween(200), shrinkTowards = Alignment.Top),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
        ) {
            Text(info, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
        }
    }
}
