package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amitmi1.gpsdrivesim.ui.theme.LeftToRight
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A saved route or a recent drive, as the list shows it. */
data class LibraryEntry(
    val id: String,
    val name: String,
    val kind: RouteKind,
    val lengthMeters: Double?,
    val storedAtMillis: Long,
    /** For a recent drive: a route with the same points is saved. */
    val saved: Boolean = false,
)

/** What the saved-routes sheet asks the screen to do. */
interface LibraryActions {
    fun useStored(entry: LibraryEntry)
    fun saveStored(entry: LibraryEntry)
    fun renameStored(entry: LibraryEntry, name: String)
    fun deleteStored(entry: LibraryEntry)
}

enum class LibraryTab { Saved, Recent }

/** Saved routes and recent drives, in a sheet of their own over the plan sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteLibrarySheet(
    saved: List<LibraryEntry>,
    recent: List<LibraryEntry>,
    actions: LibraryActions,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LeftToRight {
            var tab by rememberSaveable { mutableStateOf(if (saved.isEmpty() && recent.isNotEmpty()) LibraryTab.Recent else LibraryTab.Saved) }
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Routes", style = MaterialTheme.typography.titleLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    LibraryTab.entries.forEachIndexed { i, t ->
                        SegmentedButton(
                            selected = tab == t,
                            onClick = { tab = t },
                            shape = SegmentedButtonDefaults.itemShape(i, LibraryTab.entries.size),
                            label = { Text(if (t == LibraryTab.Saved) "Saved (${saved.size})" else "Recent drives (${recent.size})") },
                        )
                    }
                }
                val list = if (tab == LibraryTab.Saved) saved else recent
                if (list.isEmpty()) {
                    Text(
                        if (tab == LibraryTab.Saved) "No saved routes yet. Once there is a route, press Save on its card."
                        else "No drives yet. Every route you drive is listed here, the last 10 of them.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                list.forEachIndexed { i, entry ->
                    if (i > 0) HorizontalDivider()
                    LibraryRow(entry, tab, actions, onUse = { actions.useStored(entry); onDismiss() })
                }
            }
        }
    }
}

@Composable
private fun LibraryRow(entry: LibraryEntry, tab: LibraryTab, actions: LibraryActions, onUse: () -> Unit) {
    var renaming by rememberSaveable(entry.id) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(entry.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (renaming) {
            var text by rememberSaveable(entry.id) { mutableStateOf(entry.name) }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(120) },
                label = { Text("Name") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = text.isNotBlank(), onClick = { actions.renameStored(entry, text); renaming = false }) { Text("Save name") }
                TextButton(onClick = { renaming = false }) { Text("Cancel") }
            }
            return@Column
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClickLabel = "Use this route", onClick = onUse)
                .heightIn(min = 48.dp)
                .padding(vertical = 6.dp, horizontal = 4.dp),
        ) {
            Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                entryDetails(entry, tab),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onUse) { Text("Use") }
            when (tab) {
                LibraryTab.Saved -> {
                    TextButton(onClick = { renaming = true }) { Text("Rename") }
                    if (confirmDelete) {
                        TextButton(onClick = { actions.deleteStored(entry); confirmDelete = false }) {
                            Text("Delete for good", color = MaterialTheme.colorScheme.error)
                        }
                        TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
                    } else {
                        TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
                    }
                }
                LibraryTab.Recent -> TextButton(enabled = !entry.saved, onClick = { actions.saveStored(entry) }) {
                    Text(if (entry.saved) "Saved" else "Save")
                }
            }
        }
    }
}

/** e.g. "12.3 km · Along roads · Dec 22, 14:05" */
fun entryDetails(entry: LibraryEntry, tab: LibraryTab): String {
    val kind = when (entry.kind) {
        RouteKind.Road -> "Along roads"
        RouteKind.StraightLine -> "Straight line"
        RouteKind.Gpx -> "GPX file"
    }
    val length = entry.lengthMeters?.let { String.format(Locale.US, "%.1f km", it / 1000) }
    val date = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(entry.storedAtMillis))
    val verb = if (tab == LibraryTab.Saved) "saved" else "driven"
    return listOfNotNull(length, kind, "$verb $date").joinToString(" · ")
}
