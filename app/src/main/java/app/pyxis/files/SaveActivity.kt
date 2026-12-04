package app.pyxis.files

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Format
import app.pyxis.files.core.Location
import app.pyxis.files.transfer.JobState
import app.pyxis.files.transfer.TransferJob
import app.pyxis.files.transfer.TransferManager.Incoming
import app.pyxis.files.ui.components.FileIcon
import app.pyxis.files.ui.components.NameDialog
import app.pyxis.files.ui.theme.PyxisTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Save with Pyxis" in the system share menu: pick any folder (local or on a network share)
 * and save what another app shared. The screen stays open until the copy has finished, because
 * Android only grants read access to shared files while the receiving screen is alive.
 */
class SaveActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val incoming = readIncoming(intent)
        if (incoming.isEmpty()) {
            Toast.makeText(this, R.string.nothing_to_save, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        setContent {
            val settings by Graph.settings.state.collectAsState()
            PyxisTheme(settings) { SaveScreen(incoming, onClose = { finish() }) }
        }
    }

    private fun readIncoming(intent: Intent?): List<Incoming> {
        intent ?: return emptyList()
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }.ifEmpty {
            intent.clipData?.let { clip -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } }.orEmpty()
        }
        if (uris.isNotEmpty()) return uris.mapIndexed { i, uri -> describe(uri, i) }
        // Plain text (e.g. a link or a note) becomes a .txt file.
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return emptyList()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date())
        val name = sanitize(subject ?: getString(R.string.shared_text)) + " $stamp.txt"
        return listOf(Incoming(null, name, text.toByteArray().size.toLong(), text))
    }

    private fun describe(uri: Uri, index: Int): Incoming {
        var name: String? = null
        var size = -1L
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0)
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        if (name.isNullOrBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')
            if (name.isNullOrBlank()) {
                val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(uri)) ?: "bin"
                name = "shared_${index + 1}.$ext"
            }
        }
        return Incoming(uri, sanitize(name!!), size)
    }

    private fun sanitize(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().take(200).ifEmpty { "shared" }

    companion object {
        fun defaultFolder(): Location {
            Graph.settings.value.lastSaveFolder?.let { Location.decode(it) }?.let { return it }
            return Location.local(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SaveScreen(incoming: List<Incoming>, onClose: () -> Unit, accessOverride: Boolean? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val servers by Graph.servers.servers.collectAsState()
    val hasAccess = remember { accessOverride ?: runCatching { hasStorageAccess(context) }.getOrDefault(false) }
    var folder by remember { mutableStateOf(SaveActivity.defaultFolder()) }
    var folders by remember { mutableStateOf<List<FileItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<TransferJob?>(null) }
    var reload by remember { mutableStateOf(0) }

    val downloads = Location.local(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath)
    val phone = Location.local(Environment.getExternalStorageDirectory().absolutePath)
    val root: Location = if (folder.isSmb) Location(folder.sourceId, Graph.servers.get(folder.smbServerId!!)?.rootPath ?: "/") else phone

    LaunchedEffect(folder, reload) {
        folders = null
        error = null
        runCatching { Graph.source(folder).list(folder.path) }
            .onSuccess { list -> folders = list.filter { it.isDirectory && !it.isHidden }.sortedBy { it.name.lowercase() } }
            .onFailure { error = it.message ?: it.javaClass.simpleName; folders = emptyList() }
    }

    fun goUp(): Boolean {
        val parent = folder.parent ?: return false
        if (folder == root || !parent.isSameOrInside(root)) return false
        folder = parent
        return true
    }
    BackHandler(enabled = job == null) { if (!goUp()) onClose() }

    val totalSize = incoming.sumOf { it.size.coerceAtLeast(0) }
    val canSaveHere = !(folder.isSmb && folder.path.trim('/').isEmpty())

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.save_title))
                        Text(
                            pluralStringResource(R.plurals.item_count, incoming.size, incoming.size) +
                                if (totalSize > 0) " · " + Format.size(totalSize) else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose, enabled = job == null) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
                val j = job
                if (j != null) SaveProgress(j, folder, onClose)
                else Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { newFolder = true }, enabled = hasAccess && canSaveHere) {
                        Icon(Icons.Rounded.CreateNewFolder, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.new_folder), maxLines = 1)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        enabled = hasAccess && canSaveHere,
                        onClick = {
                            Graph.settings.update { it.copy(lastSaveFolder = folder.encode()) }
                            job = Graph.transfers.import(incoming, folder)
                        },
                    ) { Text(stringResource(R.string.save_here), maxLines = 1) }
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (!hasAccess) item {
                Card(
                    Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Text(stringResource(R.string.save_no_access), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                    TextButton(
                        onClick = { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                    ) { Text(stringResource(R.string.open_app)) }
                }
            }
            // What is being saved
            item {
                Card(
                    Modifier.fillMaxWidth().padding(16.dp, 8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        incoming.take(4).forEach { item ->
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                FileIcon(FileItem(Location.local("/" + item.name), item.name, false, item.size, 0), 36.dp, thumbnails = false)
                                Spacer(Modifier.width(12.dp))
                                Text(item.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                if (item.size >= 0) Text(Format.size(item.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (incoming.size > 4) Text(
                            stringResource(R.string.and_more, incoming.size - 4), Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // Quick destinations
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(folder == downloads, { folder = downloads }, { Text(stringResource(R.string.cat_downloads)) },
                            leadingIcon = { Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)) })
                    }
                    item {
                        FilterChip(folder == phone, { folder = phone }, { Text(stringResource(R.string.phone_storage)) },
                            leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(18.dp)) })
                    }
                    items(servers, key = { it.id }) { s ->
                        val loc = Location.smb(s.id, s.rootPath)
                        FilterChip(folder.sourceId == loc.sourceId && folder == loc, { folder = loc }, { Text(s.displayName, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Rounded.Lan, null, Modifier.size(18.dp)) })
                    }
                }
            }
            // Current folder
            item {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { goUp() }, enabled = folder != root) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (folder == root) (if (folder.isSmb) Graph.servers.get(folder.smbServerId!!)?.displayName ?: "SMB" else stringResource(R.string.phone_storage))
                            else folder.name,
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            folder.path.removePrefix(phone.path).ifEmpty { "/" }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
                if (folders == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
            items(folders.orEmpty(), key = { it.location.encode() }) { f ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = job == null) { folder = f.location }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Text(f.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    if (newFolder) NameDialog(stringResource(R.string.new_folder), "", stringResource(R.string.create), { newFolder = false }) { name ->
        newFolder = false
        scope.launch {
            runCatching { Graph.source(folder).mkdir(folder.child(name).path) }
                .onSuccess { folder = folder.child(name); reload++ }
                .onFailure { error = it.message }
        }
    }
}

@Composable
private fun SaveProgress(job: TransferJob, folder: Location, onClose: () -> Unit) {
    val p by job.progress.collectAsState()
    LaunchedEffect(p.state) {
        if (p.state == JobState.DONE) {
            delay(900)
            onClose()
        }
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
        when (p.state) {
            JobState.DONE -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.saved_to, folder.name.ifEmpty { "/" }), style = MaterialTheme.typography.titleSmall)
            }
            JobState.FAILED -> {
                Text(p.error ?: stringResource(R.string.failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.close)) }
            }
            else -> {
                Text(stringResource(R.string.saving), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                if (p.bytesTotal > 0) LinearProgressIndicator({ p.fraction }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    "${Format.size(p.bytesDone)}" + (if (p.bytesTotal > 0) " / ${Format.size(p.bytesTotal)}" else "") +
                        (if (p.bytesPerSecond > 0) " · ${Format.speed(p.bytesPerSecond)}" else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
