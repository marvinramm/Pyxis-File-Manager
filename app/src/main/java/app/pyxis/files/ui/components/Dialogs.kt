package app.pyxis.files.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Format
import app.pyxis.files.transfer.ConflictPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private val invalidChars = Regex("[\\\\/:*?\"<>|]")

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Pre-select the name without the extension, like desktop file managers do.
    val stem = if (initial.contains('.') && !initial.startsWith('.')) initial.substringBeforeLast('.').length else initial.length
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, stem))) }
    val focus = remember { FocusRequester() }
    val name = value.text.trim()
    val valid = name.isNotEmpty() && name != "." && name != ".." && !invalidChars.containsMatchIn(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                isError = value.text.isNotEmpty() && !valid,
                supportingText = { if (value.text.isNotEmpty() && !valid) Text(stringResource(R.string.invalid_name)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(name) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(name) }, enabled = valid) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConflictDialog(count: Int, onDismiss: () -> Unit, onChoose: (ConflictPolicy) -> Unit) {
    var choice by remember { mutableStateOf(ConflictPolicy.KEEP_BOTH) }
    val options = listOf(
        ConflictPolicy.KEEP_BOTH to stringResource(R.string.conflict_keep_both),
        ConflictPolicy.REPLACE to stringResource(R.string.conflict_replace),
        ConflictPolicy.SKIP to stringResource(R.string.conflict_skip),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.conflict_title)) },
        text = {
            Column {
                Text(Graph.app.resources.getQuantityString(R.plurals.conflict_text, count, count))
                Spacer(Modifier.height(12.dp))
                options.forEach { (policy, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(choice == policy, role = Role.RadioButton) { choice = policy }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == policy, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(choice) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private data class FolderStats(val size: Long, val files: Int, val folders: Int)

@Composable
fun PropertiesDialog(items: List<FileItem>, onDismiss: () -> Unit) {
    var stats by remember(items) { mutableStateOf<FolderStats?>(null) }
    LaunchedEffect(items) {
        stats = withContext(Dispatchers.IO) {
            var size = 0L
            var files = 0
            var folders = 0
            suspend fun walk(i: FileItem) {
                if (i.isDirectory) {
                    folders++
                    runCatching { Graph.source(i.location).list(i.location.path) }.getOrDefault(emptyList()).forEach { walk(it) }
                } else {
                    files++
                    size += i.size
                }
            }
            items.forEach { walk(it) }
            FolderStats(size, files, folders)
        }
    }
    val single = items.singleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(single?.name ?: Graph.app.resources.getQuantityString(R.plurals.items_selected, items.size, items.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (single != null) {
                    Prop(stringResource(R.string.prop_location), single.location.parent?.path ?: "/")
                    if (single.location.isSmb) {
                        Prop(stringResource(R.string.prop_server), Graph.servers.get(single.location.smbServerId!!)?.displayName ?: "")
                    }
                    if (single.lastModified > 0) {
                        Prop(stringResource(R.string.prop_modified), DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(single.lastModified)))
                    }
                    if (!single.isDirectory) Prop(stringResource(R.string.prop_type), single.mimeType)
                }
                val s = stats
                Prop(
                    stringResource(R.string.prop_size),
                    if (s == null) stringResource(R.string.calculating) else "${Format.size(s.size)} (${"%,d".format(s.size)} B)"
                )
                if (s != null && (s.folders > 0 || items.size > 1)) {
                    Prop(stringResource(R.string.prop_contains), stringResource(R.string.prop_contains_value, s.files, (s.folders - items.count { it.isDirectory }).coerceAtLeast(0)))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Prop(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
