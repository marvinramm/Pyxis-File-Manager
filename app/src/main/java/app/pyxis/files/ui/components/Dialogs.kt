package app.pyxis.files.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.media.Detail
import app.pyxis.files.media.FileDetails
import app.pyxis.files.media.MetaGroup
import app.pyxis.files.media.MetadataCleaner
import app.pyxis.files.core.Format
import app.pyxis.files.transfer.ConflictPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private val invalidChars = Regex("[\\\\/:*?\"<>|]")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Pre-select the name without the extension, like desktop file managers do.
    val stem = if (initial.contains('.') && !initial.startsWith('.')) initial.substringBeforeLast('.').length else initial.length
    // State-based text field: unlike the TextFieldValue one it scrolls the text along when the
    // cursor/selection handle is dragged past the edge of the field, so long names stay editable.
    val state = rememberTextFieldState(initial, TextRange(0, stem))
    val focus = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val text = state.text.toString()
    val name = text.trim()
    val valid = name.isNotEmpty() && name != "." && name != ".." && !invalidChars.containsMatchIn(name)
    val showError = text.isNotEmpty() && !valid
    val colors = OutlinedTextFieldDefaults.colors()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(if (showError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { if (valid) onConfirm(name) },
                interactionSource = interaction,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                decorator = { innerTextField ->
                    OutlinedTextFieldDefaults.DecorationBox(
                        value = text,
                        innerTextField = innerTextField,
                        enabled = true,
                        singleLine = true,
                        visualTransformation = VisualTransformation.None,
                        interactionSource = interaction,
                        isError = showError,
                        supportingText = { if (showError) Text(stringResource(R.string.invalid_name)) },
                        colors = colors,
                        container = {
                            OutlinedTextFieldDefaults.Container(
                                enabled = true, isError = showError, interactionSource = interaction, colors = colors,
                            )
                        },
                    )
                },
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

/** Delete confirmation: "Move to trash" for local files (with a permanent option), permanent otherwise. */
@Composable
fun DeleteDialog(items: List<FileItem>, forcePermanent: Boolean, onDismiss: () -> Unit, onDelete: (permanent: Boolean) -> Unit) {
    val trash = !forcePermanent && Graph.transfers.willTrash(items)
    val res = Graph.app.resources
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (trash) R.string.trash_title else R.string.delete_title)) },
        text = {
            Text(
                if (trash) res.getQuantityString(R.plurals.trash_text, items.size, items.size, app.pyxis.files.core.Trash.RETENTION_DAYS)
                else if (items.size == 1) stringResource(R.string.delete_one, items[0].name)
                else res.getQuantityString(R.plurals.delete_many, items.size, items.size)
            )
        },
        confirmButton = {
            TextButton(onClick = { onDelete(!trash) }) {
                Text(stringResource(if (trash) R.string.move_to_trash else R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            Row {
                if (trash) TextButton(onClick = { onDelete(true) }) { Text(stringResource(R.string.delete_permanently)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (single != null) {
                    Prop(stringResource(R.string.prop_location), single.location.parent?.path ?: "/")
                    if (single.location.isSmb) {
                        Prop(stringResource(R.string.prop_server), Graph.servers.get(single.location.smbServerId!!)?.displayName ?: "")
                    }
                    if (single.lastModified > 0) {
                        Prop(stringResource(R.string.prop_modified), DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(single.lastModified)))
                    }
                    if (!single.isDirectory) Prop(stringResource(R.string.prop_type), single.mimeType)
                    if (FileDetails.supports(single)) Details(single)
                    if (!single.isDirectory) Checksums(single)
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

/** Duration, resolution, codecs, tags, camera data, pages… depending on the file type. */
@Composable
private fun Details(item: FileItem) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var details by remember(item) { mutableStateOf<List<Detail>?>(null) }
    LaunchedEffect(item) {
        details = withContext(Dispatchers.IO) { FileDetails.read(context.applicationContext, item) }
    }
    val d = details
    if (d == null) Prop(stringResource(R.string.meta_details), stringResource(R.string.reading_details))
    else d.forEach { Prop(stringResource(it.label), it.value) }
    // One tap to drop the GPS position of a local photo or video.
    var removing by remember(item) { mutableStateOf(false) }
    if (d != null && d.any { it.label == R.string.meta_gps } && !item.location.isSmb && MetadataCleaner.supports(item.name)) {
        if (removing) Text(stringResource(R.string.strip_location_started), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else TextButton(onClick = {
            removing = true
            Graph.transfers.stripMetadata(listOf(item), setOf(MetaGroup.LOCATION))
        }) { Text(stringResource(R.string.strip_location)) }
    }
}

/** Which kinds of hidden data to remove from the selected photos and videos (originals are changed). */
@Composable
fun StripDialog(onDismiss: () -> Unit, onConfirm: (Set<MetaGroup>) -> Unit) {
    var chosen by remember { mutableStateOf(setOf(MetaGroup.LOCATION, MetaGroup.PERSONAL, MetaGroup.DEVICE)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.strip_title)) },
        text = {
            Column {
                Text(stringResource(R.string.strip_text))
                Spacer(Modifier.height(8.dp))
                MetaGroup.entries.forEach { group ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(group in chosen, role = Role.Checkbox) {
                            chosen = if (it) chosen + group else chosen - group
                        }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = group in chosen, onCheckedChange = null)
                        Spacer(Modifier.width(12.dp))
                        Text(app.pyxis.files.ui.metaGroupLabel(group))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.strip_formats), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(chosen) }, enabled = chosen.isNotEmpty()) { Text(stringResource(R.string.strip_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** MD5 / SHA-1 / SHA-256 on demand, e.g. to verify downloads or backups. */
@Composable
private fun Checksums(item: FileItem) {
    var algo by remember { mutableStateOf<String?>(null) }
    var value by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(algo) {
        val a = algo ?: return@LaunchedEffect
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                app.pyxis.files.core.StorageScanner.checksum(Graph.source(item.location).openInputStream(item.location.path), a)
            }.getOrElse { it.message ?: "Error" }
        }
    }
    Column {
        Text(stringResource(R.string.checksum), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Row {
            listOf("MD5", "SHA-1", "SHA-256").forEach { a ->
                TextButton(onClick = { algo = a }) { Text(a, color = if (algo == a) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        when {
            algo == null -> Unit
            value == null -> Text(stringResource(R.string.calculating), style = MaterialTheme.typography.bodySmall)
            else -> androidx.compose.foundation.text.selection.SelectionContainer {
                Text(value!!, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
            }
        }
    }
}

@Composable
private fun Prop(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
