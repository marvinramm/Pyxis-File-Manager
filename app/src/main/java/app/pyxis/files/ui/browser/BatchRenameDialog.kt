package app.pyxis.files.ui.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.exifinterface.media.ExifInterface
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.BatchRename
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import app.pyxis.files.core.RenameRule
import app.pyxis.files.ui.servers.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** When a photo was taken; the file date for everything else and for files on network shares. */
private fun takenAt(item: FileItem): Long {
    if (item.type != FileType.IMAGE || item.location.isSmb) return item.lastModified
    val text = runCatching { ExifInterface(item.location.path).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) }.getOrNull() ?: return item.lastModified
    return runCatching { java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.ROOT).parse(text)!!.time }.getOrDefault(item.lastModified)
}

/** Renames several files at once and shows every new name before anything happens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchRenameDialog(items: List<FileItem>, existing: Set<String>, onDismiss: () -> Unit, onDone: () -> Unit) {
    var mode by remember { mutableIntStateOf(0) }
    var find by remember { mutableStateOf("") }
    var with by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var base by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("1") }
    var prefix by remember { mutableStateOf("") }
    var dates by remember { mutableStateOf<Map<FileItem, Long>>(emptyMap()) }
    LaunchedEffect(items) { dates = withContext(Dispatchers.IO) { items.associateWith { takenAt(it) } } }

    val rule = when (mode) {
        0 -> RenameRule.Replace(find, with, matchCase)
        1 -> {
            val first = start.toIntOrNull() ?: 1
            RenameRule.Number(base, first, maxOf(2, (first + items.size - 1).toString().length))
        }
        else -> RenameRule.Date(prefix)
    }
    val entries = remember(items, rule, existing, dates) { BatchRename.preview(items, rule, existing) { dates[it] ?: it.lastModified } }
    val changes = entries.count { it.changed }
    val valid = changes > 0 && entries.none { it.changed && it.problem != null }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.rename_many)) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) } },
                    actions = {
                        TextButton(enabled = valid, onClick = { Graph.transfers.renameAll(entries); onDone() }) { Text(stringResource(R.string.rename)) }
                    },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(R.string.rename_replace, R.string.rename_number, R.string.rename_date).forEachIndexed { i, label ->
                            SegmentedButton(mode == i, { mode = i }, SegmentedButtonDefaults.itemShape(i, 3), icon = {}) { Text(stringResource(label), maxLines = 1) }
                        }
                    }
                    when (mode) {
                        0 -> {
                            OutlinedTextField(find, { find = it }, label = { Text(stringResource(R.string.rename_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(with, { with = it }, label = { Text(stringResource(R.string.rename_with)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        1 -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(base, { base = it }, label = { Text(stringResource(R.string.display_name)) }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(
                                start, { start = it.filter(Char::isDigit).take(6) }, label = { Text(stringResource(R.string.rename_start)) }, singleLine = true,
                                modifier = Modifier.width(112.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                        else -> OutlinedTextField(
                            prefix, { prefix = it }, label = { Text(stringResource(R.string.rename_prefix)) }, singleLine = true,
                            supportingText = { Text(stringResource(R.string.rename_date_hint)) }, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (mode == 0) SwitchRow(stringResource(R.string.rename_match_case), null, matchCase) { matchCase = it }
                Text(
                    pluralStringResource(R.plurals.rename_changes, changes, changes), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                HorizontalDivider()
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(entries, key = { it.item.location.encode() }) { e ->
                        Column {
                            Text(e.item.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val problem = e.problem.takeIf { e.changed }
                            Text(
                                e.newName, style = MaterialTheme.typography.bodyLarge,
                                color = when {
                                    problem != null -> MaterialTheme.colorScheme.error
                                    e.changed -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.outline
                                },
                            )
                            if (problem != null) Text(
                                when (problem) {
                                    BatchRename.Problem.INVALID -> stringResource(R.string.invalid_name)
                                    BatchRename.Problem.DUPLICATE -> stringResource(R.string.rename_duplicate)
                                    BatchRename.Problem.EXISTS -> stringResource(R.string.already_exists, e.newName)
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}
