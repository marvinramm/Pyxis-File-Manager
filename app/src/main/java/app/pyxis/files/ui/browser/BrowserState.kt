package app.pyxis.files.ui.browser

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.pyxis.files.Graph
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import app.pyxis.files.core.sortedWith
import app.pyxis.files.media.Category
import app.pyxis.files.media.MediaIndex
import app.pyxis.files.ui.screenScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/**
 * State of one browser screen: the current folder (or category), its listing, selection, search
 * and a private history so "back" walks up the folders you came through.
 */
class BrowserState private constructor(initial: Location?, val category: Category?) {
    val scope = screenScope()

    var location by mutableStateOf(initial)
        private set
    private val history = ArrayDeque<Location>()

    var items by mutableStateOf<List<FileItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var space by mutableStateOf<Pair<Long, Long>?>(null)
        private set
    /** True while a pull-to-refresh is running (drives the spinner). */
    var refreshing by mutableStateOf(false)
        private set

    /** Category views first show the folders that contain matching files (like albums). */
    var byFolder by mutableStateOf(category != null && category in groupable)
    /** Folder opened inside a category view (absolute path), or null for the folder overview. */
    var folderFilter by mutableStateOf<String?>(null)
        private set

    /** Where "Paste" puts files: the current folder, or the folder opened inside a category. */
    val pasteTarget: Location? get() = location ?: folderFilter?.let { Location.local(it) }

    val selection = mutableStateListOf<FileItem>()
    val selecting by derivedStateOf { selection.isNotEmpty() }

    var searchOpen by mutableStateOf(false)
    var query by mutableStateOf("")
    var deepResults by mutableStateOf<List<FileItem>?>(null)
        private set
    var deepSearching by mutableStateOf(false)
        private set
    private var deepJob: Job? = null
    private var loadJob: Job? = null

    private val listStates = HashMap<String, LazyListState>()
    private val gridStates = HashMap<String, LazyGridState>()
    private fun key() = location?.encode() ?: ("cat:" + category?.name + ":" + folderFilter)
    fun listState(): LazyListState = listStates.getOrPut(key()) { LazyListState() }
    fun gridState(): LazyGridState = gridStates.getOrPut(key()) { LazyGridState() }

    /** Items after hidden-file filter, live search filter and sort order. */
    fun visibleItems(showHidden: Boolean, sort: app.pyxis.files.core.SortOrder): List<FileItem> {
        deepResults?.let { return it }
        val q = query.trim()
        if (category != null && byFolder && folderFilter == null && q.isEmpty()) return folderGroups(sort)
        val source = if (folderFilter != null) items.filter { it.location.parent?.path == folderFilter } else items
        return source.asSequence()
            .filter { showHidden || !it.isHidden || category != null }
            .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
            .toList()
            .let { if (category != null && sort == app.pyxis.files.core.SortOrder()) it else it.sortedWith(sort) }
    }

    /** Groups category results by their parent folder, newest folder first (or by the chosen order). */
    private fun folderGroups(sort: app.pyxis.files.core.SortOrder): List<FileItem> {
        val groups = items.groupBy { it.location.parent?.path ?: "/" }.map { (path, files) ->
            FileItem(
                location = Location.local(path),
                name = path.substringAfterLast('/').ifEmpty { "/" },
                isDirectory = true,
                size = files.sumOf { it.size },
                lastModified = files.maxOf { it.lastModified },
                isHidden = false,
                childCount = files.size,
                cover = files.maxByOrNull { it.lastModified },
            )
        }
        return when (sort.by) {
            app.pyxis.files.core.SortBy.NAME -> groups.sortedWith(sort)
            app.pyxis.files.core.SortBy.SIZE -> groups.sortedByDescending { it.size }.let { if (sort.ascending) it.reversed() else it }
            else -> groups.sortedByDescending { it.lastModified }
        }
    }

    fun openGroup(path: String) {
        selection.clear()
        folderFilter = path
    }

    val isNetwork: Boolean get() = location?.isSmb == true

    /** Root of the current source (cannot navigate above it). */
    val root: Location?
        get() = location?.let { loc ->
            if (loc.isSmb) Graph.servers.get(loc.smbServerId!!)?.let { Location(loc.sourceId, it.rootPath) } ?: Location(loc.sourceId, "/")
            else Location.local(storageRootOf(loc.path))
        }

    init {
        refresh()
    }

    /** Pull-to-refresh: shows the spinner until the new listing is there. */
    fun pullRefresh() {
        refreshing = true
        refresh(silent = true)
    }

    fun refresh(silent: Boolean = false) {
        loadJob?.cancel()
        loadJob = scope.launch {
            if (!silent) loading = true
            error = null
            try {
                val loc = location
                items = if (loc != null) Graph.source(loc).list(loc.path)
                else MediaIndex.query(Graph.app, category!!)
                space = loc?.let { runCatching { Graph.source(it).space(it.path) }.getOrNull() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                items = emptyList()
                error = e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    fun open(folder: Location) {
        location?.let { history.addLast(it) }
        navigateTo(folder)
    }

    /** Jump to a breadcrumb without growing the history endlessly. */
    fun jump(folder: Location) {
        while (history.isNotEmpty() && history.last() != folder) history.removeLast()
        if (history.isNotEmpty()) history.removeLast()
        location?.let { if (folder != it) history.addLast(it) }
        navigateTo(folder)
    }

    private fun navigateTo(folder: Location) {
        selection.clear()
        clearSearch()
        location = folder
        items = emptyList()
        refresh()
    }

    /** Handles back: closes search, clears selection, or walks up. Returns false if nothing to do. */
    fun back(): Boolean {
        when {
            selection.isNotEmpty() -> selection.clear()
            searchOpen -> clearSearch()
            folderFilter != null -> folderFilter = null
            history.isNotEmpty() -> navigateTo(history.removeLast())
            else -> {
                val loc = location ?: return false
                val r = root
                val parent = loc.parent
                if (parent == null || r == null || loc == r || !parent.isSameOrInside(r)) return false
                navigateTo(parent)
            }
        }
        return true
    }

    fun toggle(item: FileItem) {
        if (!selection.remove(item)) selection.add(item)
    }

    fun selectAll(visible: List<FileItem>) {
        if (selection.size == visible.size) selection.clear() else {
            selection.clear(); selection.addAll(visible)
        }
    }

    fun clearSearch() {
        deepJob?.cancel()
        searchOpen = false
        query = ""
        deepResults = null
        deepSearching = false
    }

    /** Recursive search below the current folder; results stream in as they are found. */
    fun searchDeep() {
        val start = location ?: return
        val q = query.trim()
        if (q.isEmpty()) return
        deepJob?.cancel()
        deepResults = emptyList()
        deepSearching = true
        deepJob = scope.launch {
            val found = ArrayList<FileItem>()
            val source = Graph.source(start)
            try {
                withContext(Dispatchers.IO) {
                    val queue = ArrayDeque(listOf(start.path))
                    var lastPush = 0L
                    while (queue.isNotEmpty()) {
                        ensureActive()
                        val dir = queue.removeFirst()
                        val children = runCatching { source.list(dir) }.getOrDefault(emptyList())
                        for (c in children) {
                            if (c.isDirectory && !(c.isHidden && !Graph.settings.value.showHidden)) queue.addLast(c.location.path)
                            if (c.name.contains(q, ignoreCase = true)) found += c
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastPush > 300) {
                            lastPush = now
                            val snapshot = found.toList()
                            withContext(Dispatchers.Main) { deepResults = snapshot }
                        }
                    }
                }
                deepResults = found.toList()
            } finally {
                deepSearching = false
            }
        }
    }

    fun dispose() = scope.cancel()

    companion object {
        fun forFolder(location: Location) = BrowserState(location, null)
        fun forCategory(category: Category) = BrowserState(null, category)

        val groupable = setOf(Category.IMAGES, Category.VIDEOS, Category.AUDIO, Category.DOCUMENTS, Category.APKS, Category.ARCHIVES)

        @Volatile
        internal var volumePaths: List<String>? = null

        fun storageRootOf(path: String): String {
            fun match(vols: List<String>) = vols.filter { path == it || path.startsWith("$it/") }.maxByOrNull { it.length }
            volumePaths?.let { cached -> match(cached)?.let { return it } }
            // Unknown root: a USB drive may have been plugged in since the list was cached.
            val fresh = runCatching { MediaIndex.volumes(Graph.app).filter { it.readable }.map { it.path } }.getOrDefault(emptyList())
            volumePaths = fresh
            return match(fresh) ?: "/"
        }
    }
}
