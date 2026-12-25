package app.pyxis.files.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Format
import app.pyxis.files.core.Location
import app.pyxis.files.core.SortBy
import app.pyxis.files.settings.Density
import app.pyxis.files.settings.ViewMode
import app.pyxis.files.transfer.ConflictPolicy
import app.pyxis.files.ui.FileActions
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import app.pyxis.files.ui.Opener
import app.pyxis.files.ui.components.DeleteDialog
import app.pyxis.files.ui.components.ConflictDialog
import app.pyxis.files.ui.components.FileIcon
import app.pyxis.files.ui.components.NameDialog
import app.pyxis.files.ui.components.PropertiesDialog
import app.pyxis.files.ui.components.TransfersButton
import app.pyxis.files.ui.home.categoryLabel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private sealed interface BrowserDialog {
    data object NewFolder : BrowserDialog
    data object NewFile : BrowserDialog
    data class Rename(val item: FileItem) : BrowserDialog
    data class Delete(val items: List<FileItem>, val permanent: Boolean = false) : BrowserDialog
    data class Compress(val items: List<FileItem>) : BrowserDialog
    data class Conflict(val count: Int, val items: List<FileItem>, val move: Boolean) : BrowserDialog
    data class Properties(val items: List<FileItem>) : BrowserDialog
    data class Strip(val items: List<FileItem>) : BrowserDialog
    data class RenameMany(val items: List<FileItem>) : BrowserDialog
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BrowserScreen(state: BrowserState) {
    val nav = LocalNavigator.current
    val snackbar = LocalSnackbar.current
    val context = LocalContext.current
    val settings by Graph.settings.state.collectAsState()
    val clipboard = Graph.clipboard
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<BrowserDialog?>(null) }
    val shareGuard = app.pyxis.files.ui.rememberShareGuard()
    val visible = state.visibleItems(settings.showHidden, settings.sort)
    val location = state.location

    // Refresh after jobs touching this folder have finished.
    val changes by Graph.transfers.changes.collectAsState()
    LaunchedEffect(changes.first) {
        val changed = changes.second
        if (changes.first > 0 && (location == null || changed == null || changed == location)) state.refresh(silent = true)
    }

    BackHandler { if (!state.back()) nav.pop() }

    val title = when {
        state.category != null && state.folderFilter != null -> state.folderFilter!!.substringAfterLast('/')
        state.category != null -> categoryLabel(state.category)
        location == null -> ""
        location.isSmb && state.root == location -> Graph.servers.get(location.smbServerId!!)?.displayName ?: location.name
        location.path == state.root?.path -> volumeLabel(location)
        else -> location.name
    }

    fun openItem(item: FileItem) {
        when {
            item.isDirectory && state.category == null -> state.open(item.location)
            item.isDirectory && item.cover != null -> state.openGroup(item.location.path)
            item.isDirectory -> nav.openFolder(item.location)
            Opener.open(nav, item, visible) -> Unit
            !item.location.isSmb -> FileActions.openLocal(context, java.io.File(item.location.path), item.mimeType)
            FileActions.canStream(item) -> FileActions.stream(context, item)
            else -> scope.launch {
                val job = Graph.transfers.downloadForOpen(item)
                runCatching { Graph.transfers.await(job) }
                    .onSuccess { FileActions.openLocal(context, it, item.mimeType) }
                    .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
            }
        }
    }

    fun share(items: List<FileItem>) {
        scope.launch {
            val files = items.filter { !it.isDirectory }.map { item ->
                if (item.location.isSmb) Graph.transfers.await(Graph.transfers.downloadForOpen(item)) to item.mimeType
                else java.io.File(item.location.path) to item.mimeType
            }
            shareGuard.share(files)
        }
    }

    fun paste() {
        val dest = state.pasteTarget ?: return
        val items = clipboard.items
        val names = state.items.map { it.name.lowercase() }.toSet()
        val conflicts = items.count { it.name.lowercase() in names && it.location.parent != dest }
        if (conflicts > 0) dialog = BrowserDialog.Conflict(conflicts, items, clipboard.cut)
        else {
            Graph.transfers.copy(items, dest, clipboard.cut, ConflictPolicy.KEEP_BOTH)
            // Done with these items: hide the bar so nothing gets pasted twice by accident.
            clipboard.clear()
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                if (state.selecting) {
                    TopAppBar(
                        title = { Text(pluralStringResource(R.plurals.items_selected, state.selection.size, state.selection.size)) },
                        navigationIcon = {
                            IconButton(onClick = { state.selection.clear() }) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
                        },
                        actions = {
                            IconButton(onClick = { state.selectAll(visible) }) { Icon(Icons.Rounded.SelectAll, stringResource(R.string.select_all)) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    )
                } else if (state.searchOpen) {
                    SearchBar(state)
                } else {
                    TopAppBar(
                        title = {
                            Column {
                                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = subtitle(state)
                                if (sub != null) Text(
                                    sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                        },
                        actions = {
                            if (location != null) IconButton(onClick = { state.searchOpen = true }) { Icon(Icons.Rounded.Search, stringResource(R.string.search)) }
                            IconButton(onClick = {
                                Graph.settings.update { it.copy(viewMode = if (it.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST) }
                            }) {
                                Icon(if (settings.viewMode == ViewMode.LIST) Icons.Rounded.GridView else Icons.Rounded.ViewList, stringResource(R.string.toggle_view))
                            }
                            SortMenu()
                            TransfersButton()
                            OverflowMenu(state, onNewFolder = { dialog = BrowserDialog.NewFolder }, onNewFile = { dialog = BrowserDialog.NewFile }, onProperties = {
                                location?.let { loc -> scope.launch { Graph.source(loc).stat(loc.path)?.let { dialog = BrowserDialog.Properties(listOf(it)) } } }
                            })
                        },
                        scrollBehavior = scrollBehavior,
                    )
                }
                if (location != null && !state.searchOpen) Breadcrumbs(state)
                if (state.loading || state.deepSearching) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = location != null && !state.selecting && clipboard.isEmpty && !(location.isSmb && location.path.trim('/').isEmpty()),
                enter = fadeIn(), exit = fadeOut(),
            ) {
                FloatingActionButton(onClick = { dialog = BrowserDialog.NewFolder }) {
                    Icon(Icons.Rounded.CreateNewFolder, stringResource(R.string.new_folder))
                }
            }
        },
        bottomBar = {
            AnimatedVisibility(state.selecting, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                SelectionBar(
                    state = state,
                    onCopy = { clipboard.set(state.selection.toList(), cut = false); state.selection.clear() },
                    onCut = { clipboard.set(state.selection.toList(), cut = true); state.selection.clear() },
                    onShare = { share(state.selection.toList()) },
                    onDelete = {
                        val items = state.selection.toList()
                        if (settings.confirmDelete) dialog = BrowserDialog.Delete(items)
                        else { Graph.transfers.delete(items); state.selection.clear() }
                    },
                    onRename = {
                        dialog = state.selection.singleOrNull()?.let { BrowserDialog.Rename(it) }
                            ?: BrowserDialog.RenameMany(visible.filter { it in state.selection })
                    },
                    onCompress = { dialog = BrowserDialog.Compress(state.selection.toList()) },
                    onExtract = {
                        val zip = state.selection.single()
                        val dest = zip.location.parent!!.child(app.pyxis.files.archive.ArchivePaths.baseName(zip.name))
                        Graph.transfers.extract(zip, dest)
                        state.selection.clear()
                    },
                    onProperties = { dialog = BrowserDialog.Properties(state.selection.toList()) },
                    onStrip = { dialog = BrowserDialog.Strip(state.selection.toList()) },
                    onOpenWith = {
                        val item = state.selection.single()
                        state.selection.clear()
                        if (FileActions.canStream(item)) FileActions.stream(context, item, choose = true)
                        else scope.launch {
                            val file = if (item.location.isSmb) Graph.transfers.await(Graph.transfers.downloadForOpen(item)) else java.io.File(item.location.path)
                            FileActions.openWith(context, file, item.mimeType)
                        }
                    },
                    onShowInFolder = {
                        val item = state.selection.single()
                        state.selection.clear()
                        item.location.parent?.let { nav.openFolder(it) }
                    },
                    onBookmark = {
                        val item = state.selection.single()
                        Graph.settings.toggleBookmark(item.location, item.name)
                        state.selection.clear()
                    },
                    onDeletePermanent = { dialog = BrowserDialog.Delete(state.selection.toList(), permanent = true) },
                    onCopyPath = {
                        val text = state.selection.joinToString("\n") { item ->
                            if (item.location.isSmb) {
                                val host = Graph.servers.get(item.location.smbServerId!!)?.host ?: ""
                                "smb://$host${item.location.path}"
                            } else item.location.path
                        }
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("path", text))
                        state.selection.clear()
                        scope.launch { snackbar.showSnackbar(context.getString(R.string.path_copied)) }
                    },
                )
            }
            AnimatedVisibility(!state.selecting && !clipboard.isEmpty, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                PasteBar(canPaste = state.pasteTarget != null, onPaste = { paste() }, onCancel = { clipboard.clear() })
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { state.pullRefresh() },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when {
                state.error != null -> Message(Icons.Rounded.ErrorOutline, state.error!!, action = stringResource(R.string.retry)) { state.refresh() }
                visible.isEmpty() && !state.loading && !state.deepSearching -> Message(
                    if (state.query.isNotEmpty()) Icons.Rounded.Search else Icons.Rounded.FolderOpen,
                    stringResource(if (state.query.isNotEmpty()) R.string.no_results else R.string.empty_folder),
                )
                settings.viewMode == ViewMode.GRID -> LazyVerticalGrid(
                    columns = GridCells.Fixed(settings.gridColumns.coerceIn(2, 6)),
                    state = state.gridState(),
                    contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(visible, key = { it.location.encode() }) { item ->
                        GridCell(
                            item, selected = item in state.selection, selecting = state.selecting,
                            onClick = { if (state.selecting && item.cover == null) state.toggle(item) else openItem(item) },
                            onLongClick = { if (item.cover == null) state.toggle(item) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                else -> LazyColumn(
                    state = state.listState(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(visible, key = { it.location.encode() }) { item ->
                        FileRow(
                            item, selected = item in state.selection, selecting = state.selecting,
                            compact = settings.density == Density.COMPACT,
                            showPath = (state.category != null && state.folderFilter == null && item.cover == null) || state.deepResults != null,
                            onClick = { if (state.selecting && item.cover == null) state.toggle(item) else openItem(item) },
                            onLongClick = { if (item.cover == null) state.toggle(item) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        BrowserDialog.NewFolder -> NameDialog(
            stringResource(R.string.new_folder), "", stringResource(R.string.create), { dialog = null }
        ) { name ->
            dialog = null
            val loc = location ?: return@NameDialog
            scope.launch {
                runCatching { Graph.source(loc).mkdir(loc.child(name).path) }
                    .onSuccess { state.refresh(silent = true) }
                    .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
            }
        }
        BrowserDialog.NewFile -> NameDialog(
            stringResource(R.string.new_file), "notes.txt", stringResource(R.string.create), { dialog = null }
        ) { name ->
            dialog = null
            val loc = location ?: return@NameDialog
            scope.launch {
                runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val f = java.io.File(loc.child(name).path)
                        if (!f.createNewFile()) throw app.pyxis.files.core.FileOperationException(context.getString(R.string.already_exists, name))
                    }
                }.onSuccess { state.refresh(silent = true) }.onFailure { snackbar.showSnackbar(it.message ?: "Error") }
            }
        }
        is BrowserDialog.Rename -> NameDialog(
            stringResource(R.string.rename), d.item.name, stringResource(R.string.rename), { dialog = null }
        ) { name ->
            dialog = null
            state.selection.clear()
            if (name == d.item.name) return@NameDialog
            scope.launch {
                runCatching { Graph.source(d.item.location).rename(d.item.location.path, name) }
                    .onSuccess {
                        Graph.settings.renamed(mapOf(d.item.location to d.item.location.copy(path = it)))
                        state.refresh(silent = true)
                    }
                    .onFailure { snackbar.showSnackbar(it.message ?: "Error") }
            }
        }
        is BrowserDialog.RenameMany -> BatchRenameDialog(
            d.items, remember(state.items) { state.items.map { it.name.lowercase() }.toSet() }, onDismiss = { dialog = null },
        ) {
            dialog = null
            state.selection.clear()
        }
        is BrowserDialog.Delete -> DeleteDialog(d.items, d.permanent, onDismiss = { dialog = null }) { permanent ->
            Graph.transfers.delete(d.items, permanent)
            state.selection.clear()
            dialog = null
        }
        is BrowserDialog.Compress -> NameDialog(
            stringResource(R.string.compress), (if (d.items.size == 1) d.items[0].name.substringBeforeLast('.') else "Archive") + ".zip",
            stringResource(R.string.compress), { dialog = null }
        ) { name ->
            dialog = null
            state.selection.clear()
            location?.let { Graph.transfers.compress(d.items, it.child(if (name.endsWith(".zip", true)) name else "$name.zip")) }
        }
        is BrowserDialog.Conflict -> ConflictDialog(d.count, onDismiss = { dialog = null }) { policy ->
            dialog = null
            state.pasteTarget?.let { Graph.transfers.copy(d.items, it, d.move, policy) }
            clipboard.clear()
        }
        is BrowserDialog.Properties -> PropertiesDialog(d.items) { dialog = null }
        is BrowserDialog.Strip -> app.pyxis.files.ui.components.StripDialog(onDismiss = { dialog = null }) { groups ->
            dialog = null
            state.selection.clear()
            Graph.transfers.stripMetadata(d.items, groups)
        }
    }
    app.pyxis.files.ui.ShareGuardDialog(shareGuard)
}

@Composable
private fun subtitle(state: BrowserState): String? {
    val loc = state.location
    if (state.category != null) {
        val n = state.folderFilter?.let { f -> state.items.count { it.location.parent?.path == f } } ?: state.items.size
        val count = pluralStringResource(R.plurals.item_count, n, n)
        return if (state.folderFilter != null) categoryLabel(state.category) + " · " + count else count
    }
    if (loc == null) return null
    val space = state.space
    val count = pluralStringResource(R.plurals.item_count, state.items.size, state.items.size)
    return if (space != null && space.second > 0) stringResource(R.string.free_of, count, Format.size(space.first)) else count
}

@Composable
private fun volumeLabel(location: Location): String {
    if (location.path == android.os.Environment.getExternalStorageDirectory().absolutePath) return stringResource(R.string.internal_storage)
    val context = LocalContext.current
    // USB drives and SD cards are mounted as /storage/1234-ABCD: show "USB drive" instead.
    val name = remember(location.path) { if (location.isSmb) null else app.pyxis.files.media.MediaIndex.volumeName(context, location.path) }
    return name ?: location.name
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(state: BrowserState) {
    val focus = remember { FocusRequester() }
    TopAppBar(
        title = {
            TextField(
                value = state.query,
                onValueChange = { state.query = it },
                placeholder = { Text(stringResource(R.string.search_in, state.location?.name?.ifEmpty { "/" } ?: "")) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { state.searchDeep() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        navigationIcon = { IconButton(onClick = { state.clearSearch() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
        actions = {
            IconButton(onClick = { state.searchDeep() }, enabled = state.query.isNotBlank()) {
                Icon(Icons.AutoMirrored.Rounded.ManageSearch, stringResource(R.string.search_subfolders))
            }
        },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun Breadcrumbs(state: BrowserState) {
    val loc = state.location ?: return
    val root = state.root ?: return
    val crumbs = remember(loc, root) {
        val list = mutableListOf(root)
        var cur = root
        loc.path.removePrefix(root.path).trim('/').split('/').filter { it.isNotEmpty() }.forEach {
            cur = cur.child(it); list += cur
        }
        list
    }
    val listState = rememberLazyListState()
    LaunchedEffect(crumbs.size) { listState.animateScrollToItem(crumbs.lastIndex.coerceAtLeast(0)) }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(40.dp),
    ) {
        itemsIndexed(crumbs) { i, crumb ->
            val last = i == crumbs.lastIndex
            val label = if (i == 0) {
                if (crumb.isSmb) Graph.servers.get(crumb.smbServerId!!)?.displayName ?: "SMB" else volumeLabel(crumb)
            } else crumb.name
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (last) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (last) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { if (!last) state.jump(crumb) }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            if (!last) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun SortMenu() {
    val settings by Graph.settings.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.sort)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            listOf(
                SortBy.NAME to R.string.sort_name, SortBy.DATE to R.string.sort_date,
                SortBy.SIZE to R.string.sort_size, SortBy.TYPE to R.string.sort_type,
            ).forEach { (by, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    trailingIcon = { if (settings.sort.by == by) Icon(Icons.Rounded.Check, null) },
                    onClick = { Graph.settings.update { it.copy(sort = it.sort.copy(by = by)) } },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sort_ascending)) },
                trailingIcon = { Checkbox(settings.sort.ascending, null) },
                onClick = { Graph.settings.update { it.copy(sort = it.sort.copy(ascending = !it.sort.ascending)) } },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.folders_first)) },
                trailingIcon = { Checkbox(settings.sort.foldersFirst, null) },
                onClick = { Graph.settings.update { it.copy(sort = it.sort.copy(foldersFirst = !it.sort.foldersFirst)) } },
            )
        }
    }
}

@Composable
private fun OverflowMenu(state: BrowserState, onNewFolder: () -> Unit, onNewFile: () -> Unit, onProperties: () -> Unit) {
    val settings by Graph.settings.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    val loc = state.location
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            if (loc != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.new_folder)) },
                leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                onClick = { open = false; onNewFolder() },
            )
            if (loc != null && !loc.isSmb) DropdownMenuItem(
                text = { Text(stringResource(R.string.new_file)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, null) },
                onClick = { open = false; onNewFile() },
            )
            if (state.category != null && state.category in BrowserState.groupable && state.folderFilter == null) DropdownMenuItem(
                text = { Text(stringResource(if (state.byFolder) R.string.show_all_files else R.string.group_by_folder)) },
                leadingIcon = { Icon(if (state.byFolder) Icons.Rounded.ViewList else Icons.Rounded.FolderCopy, null) },
                onClick = { open = false; state.byFolder = !state.byFolder },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (settings.showHidden) R.string.hide_hidden else R.string.show_hidden)) },
                leadingIcon = { Icon(if (settings.showHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) },
                onClick = { open = false; Graph.settings.update { it.copy(showHidden = !it.showHidden) } },
            )
            if (loc != null) {
                val bookmarked = settings.bookmarks.any { it.location == loc }
                DropdownMenuItem(
                    text = { Text(stringResource(if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark)) },
                    leadingIcon = { Icon(if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null) },
                    onClick = { open = false; Graph.settings.toggleBookmark(loc, loc.name.ifEmpty { "/" }) },
                )
                if (loc.path.trim('/').isNotEmpty()) DropdownMenuItem(
                    text = { Text(stringResource(R.string.properties)) },
                    leadingIcon = { Icon(Icons.Rounded.Info, null) },
                    onClick = { open = false; onProperties() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.refresh)) },
                leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                onClick = { open = false; state.refresh() },
            )
        }
    }
}

@Composable
private fun SelectionBar(
    state: BrowserState,
    onCopy: () -> Unit, onCut: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit,
    onRename: () -> Unit, onCompress: () -> Unit, onExtract: () -> Unit, onProperties: () -> Unit,
    onOpenWith: () -> Unit, onShowInFolder: () -> Unit, onBookmark: () -> Unit,
    onDeletePermanent: () -> Unit, onCopyPath: () -> Unit, onStrip: () -> Unit,
) {
    val single = state.selection.singleOrNull()
    val anyShare = state.selection.any { it.isShare }
    val local = state.selection.none { it.location.isSmb }
    var more by remember { mutableStateOf(false) }
    BottomAppBar(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        BarAction(Icons.Rounded.ContentCopy, stringResource(R.string.copy), !anyShare, Modifier.weight(1f), onCopy)
        BarAction(Icons.Rounded.ContentCut, stringResource(R.string.cut), !anyShare, Modifier.weight(1f), onCut)
        BarAction(Icons.Rounded.Share, stringResource(R.string.share), state.selection.none { it.isDirectory }, Modifier.weight(1f), onShare)
        BarAction(Icons.Rounded.Delete, stringResource(R.string.delete), !anyShare, Modifier.weight(1f), onDelete)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            BarAction(Icons.Rounded.MoreVert, stringResource(R.string.more), true, Modifier.fillMaxWidth()) { more = true }
            DropdownMenu(more, onDismissRequest = { more = false }) {
                if (!anyShare && (single != null || state.location != null && state.deepResults == null)) DropdownMenuItem(
                    text = { Text(stringResource(R.string.rename)) }, leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                    onClick = { more = false; onRename() },
                )
                if (local && state.location != null) DropdownMenuItem(
                    text = { Text(stringResource(R.string.compress)) }, leadingIcon = { Icon(Icons.Rounded.Archive, null) },
                    onClick = { more = false; onCompress() },
                )
                if (single != null && !single.isDirectory && app.pyxis.files.archive.ArchivePaths.supports(single.extension)) DropdownMenuItem(
                    text = { Text(stringResource(R.string.extract)) }, leadingIcon = { Icon(Icons.Rounded.Unarchive, null) },
                    onClick = { more = false; onExtract() },
                )
                if (single != null && !single.isDirectory) DropdownMenuItem(
                    text = { Text(stringResource(R.string.open_with)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                    onClick = { more = false; onOpenWith() },
                )
                if (single != null && (state.category != null || state.deepResults != null)) DropdownMenuItem(
                    text = { Text(stringResource(R.string.show_in_folder)) }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                    onClick = { more = false; onShowInFolder() },
                )
                if (single != null && single.isDirectory) DropdownMenuItem(
                    text = { Text(stringResource(R.string.add_bookmark)) }, leadingIcon = { Icon(Icons.Rounded.BookmarkBorder, null) },
                    onClick = { more = false; onBookmark() },
                )
                if (!anyShare && Graph.transfers.willTrash(state.selection.toList())) DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete_permanently)) }, leadingIcon = { Icon(Icons.Rounded.DeleteForever, null) },
                    onClick = { more = false; onDeletePermanent() },
                )
                if (local && state.selection.any { !it.isDirectory && app.pyxis.files.media.MetadataCleaner.supports(it.name) }) DropdownMenuItem(
                    text = { Text(stringResource(R.string.strip_title)) },
                    leadingIcon = { Icon(Icons.Rounded.LocationOff, null) },
                    onClick = { more = false; onStrip() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.copy_path)) }, leadingIcon = { Icon(Icons.Rounded.Link, null) },
                    onClick = { more = false; onCopyPath() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.properties)) }, leadingIcon = { Icon(Icons.Rounded.Info, null) },
                    onClick = { more = false; onProperties() },
                )
            }
        }
    }
}

@Composable
private fun BarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val c = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        Icon(icon, label, tint = c)
        Text(label, style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1)
    }
}

@Composable
private fun PasteBar(canPaste: Boolean, onPaste: () -> Unit, onCancel: () -> Unit) {
    val clipboard = Graph.clipboard
    // Two lines (text, then buttons): long translations like "Hierher verschieben" must never squeeze
    // the text to zero width - that made the bar fill the whole screen.
    Surface(color = MaterialTheme.colorScheme.primaryContainer, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (clipboard.cut) Icons.Rounded.ContentCut else Icons.Rounded.ContentCopy, null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        pluralStringResource(if (clipboard.cut) R.plurals.clip_cut else R.plurals.clip_copied, clipboard.items.size, clipboard.items.size),
                        color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (!canPaste) Text(
                        stringResource(R.string.paste_open_folder), color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel), maxLines = 1) }
                if (canPaste) {
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onPaste) {
                        Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (clipboard.cut) R.string.move_here else R.string.paste_here), maxLines = 1)
                    }
                }
            }
        }
    }
}

private val dateFormat: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)

@Composable
fun itemSubtitle(item: FileItem, showPath: Boolean = false): String {
    val parts = mutableListOf<String>()
    if (item.isShare) parts += stringResource(R.string.network_share)
    else if (item.isDirectory) {
        if (item.childCount >= 0) parts += pluralStringResource(R.plurals.item_count, item.childCount, item.childCount)
        if (item.cover != null) parts += Format.size(item.size)
    }
    else parts += Format.size(item.size)
    if (item.lastModified > 0) parts += dateFormat.format(Date(item.lastModified))
    if (showPath) parts += item.location.parent?.path?.substringAfterLast("/0/")?.ifEmpty { "/" } ?: ""
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(
    item: FileItem, selected: Boolean, selecting: Boolean, compact: Boolean, showPath: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier,
) {
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FileIcon(item, if (compact) 36.dp else 44.dp)
            if (selected) Icon(
                Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.BottomEnd).size(18.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (item.isHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                itemSubtitle(item, showPath), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.isDirectory && !selecting) Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.outlineVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCell(item: FileItem, selected: Boolean, selecting: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            FileIcon(item, 200.dp, Modifier.fillMaxWidth().aspectRatio(1f))
            if (selecting) Icon(
                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.Edit, null,
                tint = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp)
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent, CircleShape),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun Message(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, action: String? = null, onAction: () -> Unit = {}) {
    LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        item {
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.height(16.dp))
                Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (action != null) {
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = onAction) { Text(action) }
                }
            }
        }
    }
}
