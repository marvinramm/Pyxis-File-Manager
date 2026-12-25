package app.pyxis.files.ui.archive

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.archive.ArchiveItem
import app.pyxis.files.archive.ArchivePaths
import app.pyxis.files.archive.ArchiveReader
import app.pyxis.files.archive.PasswordNeededException
import app.pyxis.files.archive.UnsupportedPasswordException
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileOperationException
import app.pyxis.files.core.Location
import app.pyxis.files.settings.Density
import app.pyxis.files.ui.FileActions
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import app.pyxis.files.ui.Opener
import app.pyxis.files.ui.browser.FileRow
import app.pyxis.files.ui.browser.Message
import app.pyxis.files.ui.screenScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Contents of one archive, read once, and the folder shown at the moment. */
class ArchiveState(val archive: FileItem, private val extractTo: Location) {
    private val scope = screenScope()
    var entries by mutableStateOf<List<ArchiveItem>?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var folder by mutableStateOf("")
    var selection by mutableStateOf<Set<String>>(emptySet())
    var busy by mutableStateOf(false)
        private set
    private var password: String? = null

    /** Passwords are only supported for ZIP. */
    private val canUnlock = archive.extension == "zip"

    /** What to do once the password is known. */
    var pending by mutableStateOf<(() -> Unit)?>(null)
        private set
    var wrongPassword by mutableStateOf(false)
        private set

    init {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    reader().use { r -> generateSequence { ensureActive(); r.nextItem() }.toList() }
                }
            }.onSuccess { entries = it }.onFailure { if (it !is CancellationException) error = describe(it) }
        }
    }

    private fun reader() = ArchiveReader(Graph.source(archive.location).openRandom(archive.location.path), archive.name, password)

    private fun describe(e: Throwable): String = when (e) {
        is UnsupportedPasswordException, is PasswordNeededException -> Graph.app.getString(R.string.archive_password_unsupported)
        else -> e.message ?: e.javaClass.simpleName
    }

    fun up(): Boolean {
        if (selection.isNotEmpty()) selection = emptySet()
        else if (folder.isNotEmpty()) folder = folder.substringBeforeLast('/', "")
        else return false
        return true
    }

    fun submitPassword(text: String) {
        val action = pending ?: return
        pending = null
        password = text
        action()
    }

    fun cancelPassword() {
        pending = null
        wrongPassword = false
    }

    private fun askPassword(wrong: Boolean, action: () -> Unit) {
        password = null
        wrongPassword = wrong
        pending = action
    }

    /** Unpacks one file into the cache so it can be shown. */
    fun open(item: ArchiveItem, onError: (String) -> Unit, onReady: (FileItem) -> Unit) {
        if (item.encrypted && !canUnlock) return onError(describe(UnsupportedPasswordException()))
        if (item.encrypted && password == null) return askPassword(false) { open(item, onError, onReady) }
        if (busy) return
        busy = true
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val key = (archive.location.encode() + archive.lastModified + archive.size).hashCode().toUInt().toString(16)
                    val dir = File(Graph.app.cacheDir, "open/archive-$key/" + item.parent.hashCode().toUInt().toString(16)).apply { mkdirs() }
                    val target = File(dir, item.name)
                    if (!(target.exists() && item.size >= 0 && target.length() == item.size)) {
                        val part = File(dir, item.name + ".part")
                        reader().use { r ->
                            while (true) {
                                ensureActive()
                                val next = r.nextItem() ?: throw FileOperationException(Graph.app.getString(R.string.failed))
                                if (next.path != item.path || next.isDirectory) continue
                                val input = r.content()
                                part.outputStream().use { out ->
                                    val buf = ByteArray(1 shl 16)
                                    while (true) {
                                        ensureActive()
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        out.write(buf, 0, n)
                                    }
                                }
                                break
                            }
                        }
                        part.renameTo(target)
                    }
                    target
                }
                wrongPassword = false
                onReady(FileItem(Location.local(file.path), item.name, false, file.length(), file.lastModified()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: PasswordNeededException) {
                askPassword(true) { open(item, onError, onReady) }
            } catch (e: Throwable) {
                onError(describe(e))
            } finally {
                busy = false
            }
        }
    }

    /** Starts unpacking [selected] (everything if empty). Checks the password first, so the job can't fail halfway. */
    fun extract(selected: Set<String>, onStarted: (String) -> Unit, onError: (String) -> Unit) {
        val chosen = entries.orEmpty().filter { !it.isDirectory && ArchivePaths.isSelected(it.path, selected) }
        val locked = chosen.firstOrNull { it.encrypted }
        if (locked != null && !canUnlock) return onError(describe(UnsupportedPasswordException()))
        if (locked != null && password == null) return askPassword(false) { extract(selected, onStarted, onError) }
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (locked != null) withContext(Dispatchers.IO) {
                    reader().use { r ->
                        while (true) {
                            val next = r.nextItem() ?: break
                            if (next.path == locked.path) {
                                val input = r.content()
                                val buf = ByteArray(1 shl 16)
                                while (input.read(buf) >= 0) ensureActive()
                                break
                            }
                        }
                    }
                }
                wrongPassword = false
                val target = extractTo.child(ArchivePaths.baseName(archive.name))
                Graph.transfers.extract(archive, target, password, selected, if (selected.isEmpty()) "" else folder)
                selection = emptySet()
                onStarted(target.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PasswordNeededException) {
                askPassword(true) { extract(selected, onStarted, onError) }
            } catch (e: Throwable) {
                onError(describe(e))
            } finally {
                busy = false
            }
        }
    }

    fun dispose() = scope.cancel()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(state: ArchiveState, extractTo: Location) {
    val nav = LocalNavigator.current
    val snackbar = LocalSnackbar.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by Graph.settings.state.collectAsState()
    val entries = state.entries
    val extractLabel = stringResource(if (state.selection.isEmpty()) R.string.extract_all else R.string.extract_selected)
    val shown = remember(entries, state.folder) { ArchivePaths.children(entries.orEmpty(), state.folder) }
    BackHandler { if (!state.up()) nav.pop() }

    fun message(text: String) { scope.launch { snackbar.showSnackbar(text) } }
    fun extract(selected: Set<String>) =
        state.extract(selected, onStarted = { message(context.getString(R.string.extracting_to, it)) }, onError = { message(it) })

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (state.selection.isNotEmpty()) Text(pluralStringResource(R.plurals.items_selected, state.selection.size, state.selection.size))
                    else Column {
                        Text(state.folder.substringAfterLast('/').ifEmpty { state.archive.name }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (entries != null) Text(
                            pluralStringResource(R.plurals.item_count, shown.size, shown.size), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (state.selection.isNotEmpty()) IconButton(onClick = { state.selection = emptySet() }) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
                    else IconButton(onClick = { if (!state.up()) nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    if (shown.isNotEmpty()) IconButton(onClick = {
                        state.selection = if (state.selection.size == shown.size) emptySet() else shown.map { it.path }.toSet()
                    }) { Icon(Icons.Rounded.SelectAll, stringResource(R.string.select_all)) }
                },
            )
        },
        floatingActionButton = {
            if (!entries.isNullOrEmpty()) ExtendedFloatingActionButton(
                onClick = { extract(state.selection) },
                // The button hides its text from screen readers, so the icon carries the label.
                icon = { Icon(Icons.Rounded.Unarchive, extractLabel) },
                text = { Text(extractLabel) },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.error != null -> Message(Icons.Rounded.ErrorOutline, state.error!!)
                entries == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                shown.isEmpty() -> Message(Icons.Rounded.FolderOpen, stringResource(R.string.empty_folder))
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)) {
                    items(shown, key = { it.path }) { entry ->
                        val toggle = { state.selection = if (entry.path in state.selection) state.selection - entry.path else state.selection + entry.path }
                        FileRow(
                            FileItem(Location("archive", "/" + entry.path), entry.name, entry.isDirectory, entry.size, entry.lastModified, isHidden = false),
                            selected = entry.path in state.selection, selecting = state.selection.isNotEmpty(),
                            compact = settings.density == Density.COMPACT, showPath = false, onLongClick = toggle,
                            onClick = {
                                if (state.selection.isNotEmpty()) toggle()
                                else if (entry.isDirectory) state.folder = entry.path
                                else state.open(entry, onError = { message(it) }) { file ->
                                    if (!Opener.open(nav, file, listOf(file), extractTo)) FileActions.openLocal(context, File(file.location.path), file.mimeType)
                                }
                            },
                        )
                    }
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
    if (state.pending != null) PasswordDialog(state.wrongPassword, onDismiss = { state.cancelPassword() }) { state.submitPassword(it) }
}

@Composable
private fun PasswordDialog(wrong: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.archive_password)) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text(stringResource(R.string.password)) }, singleLine = true, isError = wrong,
                supportingText = if (wrong) { { Text(stringResource(R.string.wrong_password)) } } else null,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotEmpty()) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
