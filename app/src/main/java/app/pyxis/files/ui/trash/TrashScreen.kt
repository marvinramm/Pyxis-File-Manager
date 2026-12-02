package app.pyxis.files.ui.trash

import android.media.MediaScannerConnection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pyxis.files.R
import app.pyxis.files.core.Format
import app.pyxis.files.core.Trash
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import app.pyxis.files.ui.browser.Message
import app.pyxis.files.ui.components.ConfirmDialog
import app.pyxis.files.ui.components.FileIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TrashScreen() {
    val nav = LocalNavigator.current
    val snackbar = LocalSnackbar.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<Trash.Entry>?>(null) }
    val selection = remember { mutableStateListOf<Trash.Entry>() }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    suspend fun reload() {
        entries = withContext(Dispatchers.IO) { Trash.list() }
    }
    LaunchedEffect(Unit) { reload() }

    fun run(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            runCatching { withContext(Dispatchers.IO) { action() } }.onFailure { snackbar.showSnackbar(it.message ?: "Error") }
            selection.clear()
            reload()
            busy = false
        }
    }

    BackHandler { if (selection.isNotEmpty()) selection.clear() else nav.pop() }

    Scaffold(
        topBar = {
            Column {
                if (selection.isNotEmpty()) TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.items_selected, selection.size, selection.size)) },
                    navigationIcon = { IconButton(onClick = { selection.clear() }) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) } },
                    actions = {
                        IconButton(onClick = {
                            val all = entries.orEmpty()
                            if (selection.size == all.size) selection.clear() else { selection.clear(); selection.addAll(all) }
                        }) { Icon(Icons.Rounded.SelectAll, stringResource(R.string.select_all)) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) else TopAppBar(
                    title = {
                        Column {
                            Text(stringResource(R.string.trash))
                            entries?.let { e ->
                                Text(
                                    pluralStringResource(R.plurals.item_count, e.size, e.size) + " · " + Format.size(e.sumOf { it.size }),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                    actions = {
                        if (!entries.isNullOrEmpty()) IconButton(onClick = { confirmEmpty = true }) {
                            Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.empty_trash))
                        }
                    },
                )
                if (busy || entries == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        bottomBar = {
            if (selection.isNotEmpty()) BottomAppBar(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                TextButton(onClick = {
                    val chosen = selection.toList()
                    run {
                        val restored = chosen.map { Trash.restore(it).path }
                        MediaScannerConnection.scanFile(context, restored.toTypedArray(), null, null)
                    }
                }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Restore, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.restore))
                }
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.DeleteForever, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.delete_permanently), color = MaterialTheme.colorScheme.error)
                }
            }
        },
    ) { padding ->
        val list = entries
        if (list != null && list.isEmpty()) {
            Box(Modifier.padding(padding)) { Message(Icons.Rounded.Delete, stringResource(R.string.trash_empty)) }
        } else LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.trash_info, Trash.RETENTION_DAYS), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(list.orEmpty(), key = { it.id }) { e ->
                val selected = e in selection
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(MaterialTheme.shapes.medium)
                        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (selected) selection.remove(e) else selection.add(e) },
                            onLongClick = { if (!selected) selection.add(e) },
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FileIcon(e.asFileItem(), 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            Format.size(e.size) + " · " + pluralStringResource(R.plurals.days_left, e.daysLeft, e.daysLeft),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            e.originalPath.substringBeforeLast('/').substringAfter("/0/", e.originalPath.substringBeforeLast('/')),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    if (confirmEmpty) ConfirmDialog(
        stringResource(R.string.empty_trash), stringResource(R.string.empty_trash_text), stringResource(R.string.empty_trash),
        onDismiss = { confirmEmpty = false },
    ) {
        confirmEmpty = false
        run { Trash.empty() }
    }
    if (confirmDelete) ConfirmDialog(
        stringResource(R.string.delete_title),
        pluralStringResource(R.plurals.delete_many, selection.size, selection.size),
        stringResource(R.string.delete_permanently),
        onDismiss = { confirmDelete = false },
    ) {
        confirmDelete = false
        val chosen = selection.toList()
        run { chosen.forEach { Trash.deleteForever(it) } }
    }
}
