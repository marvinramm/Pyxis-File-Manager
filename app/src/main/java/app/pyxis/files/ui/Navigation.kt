package app.pyxis.files.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import app.pyxis.files.media.Category
import app.pyxis.files.ui.browser.BrowserState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** A screen on the back stack. Screens own their state so it survives navigating deeper and back. */
sealed class Screen {
    open fun dispose() {}

    data object Home : Screen()
    data object Transfers : Screen()
    data object Settings : Screen()

    class Browser(val state: BrowserState) : Screen() {
        override fun dispose() = state.dispose()
    }

    class Viewer(val images: List<FileItem>, val start: Int, val readOnly: Boolean = false) : Screen()

    class Editor(val item: FileItem, val readOnly: Boolean = false) : Screen()

    /** [items] is null to show what is already playing. [siblings] may contain subtitle files. */
    class Player(val items: List<FileItem>?, val start: Int = 0, val siblings: List<FileItem> = emptyList()) : Screen()

    /** Files are unpacked into a folder below [extractTo]. */
    class ArchiveView(item: FileItem, val extractTo: Location) : Screen() {
        val state = app.pyxis.files.ui.archive.ArchiveState(item, extractTo)
        override fun dispose() = state.dispose()
    }

    data object Trash : Screen()

    class Analyzer(val state: app.pyxis.files.ui.analyzer.AnalyzerState) : Screen() {
        override fun dispose() = state.dispose()
    }
}

class Navigator {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex).dispose()
        return true
    }

    fun home() {
        while (stack.size > 1) pop()
    }

    fun openFolder(location: Location) = push(Screen.Browser(BrowserState.forFolder(location)))
    fun openAnalyzer(volume: app.pyxis.files.media.Volume) = push(Screen.Analyzer(app.pyxis.files.ui.analyzer.AnalyzerState(volume)))
    fun openCategory(category: Category) {
        if (category == Category.DOWNLOADS) {
            // Downloads is a real folder: show it with all subfolders and full copy/paste support.
            val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            openFolder(Location.local(dir.absolutePath))
        } else push(Screen.Browser(BrowserState.forCategory(category)))
    }
}

/** Copy / cut clipboard shared by all browser screens. */
class Clipboard {
    var items by mutableStateOf<List<FileItem>>(emptyList())
        private set
    var cut by mutableStateOf(false)
        private set

    val isEmpty: Boolean get() = items.isEmpty()

    fun set(items: List<FileItem>, cut: Boolean) {
        this.items = items
        this.cut = cut
    }

    fun clear() {
        items = emptyList()
        cut = false
    }
}

/** A coroutine scope that lives as long as a screen entry. */
fun screenScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

fun CoroutineScope.close() = cancel()

val LocalNavigator = androidx.compose.runtime.staticCompositionLocalOf<Navigator> { error("No navigator") }
val LocalSnackbar = androidx.compose.runtime.staticCompositionLocalOf { androidx.compose.material3.SnackbarHostState() }
