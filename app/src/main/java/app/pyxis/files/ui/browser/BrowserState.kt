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
    private fun key() = location?.encode() ?: ("cat:" + category?.name)
    fun listState(): LazyListState = listStates.getOrPut(key()) { LazyListState() }
    fun gridState(): LazyGridState = gridStates.getOrPut(key()) { LazyGridState() }

    /** Items after hidden-file filter, live search filter and sort order. */
    fun visibleItems(showHidden: Boolean, sort: app.pyxis.files.core.SortOrder): List<FileItem> {
        deepResults?.let { return it }
        val q = query.trim()
        return items.asSequence()
            .filter { showHidden || !it.isHidden || category != null }
            .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
            .toList()
            .let { if (category != null && sort == app.pyxis.files.core.SortOrder()) it else it.sortedWith(sort) }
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

        @Volatile
        internal var volumePaths: List<String>? = null

        fun storageRootOf(path: String): String {
            val vols = volumePaths ?: runCatching { MediaIndex.volumes(Graph.app).map { it.path } }.getOrDefault(emptyList())
                .also { volumePaths = it }
            return vols.filter { path == it || path.startsWith("$it/") }.maxByOrNull { it.length } ?: "/"
        }
    }
}
