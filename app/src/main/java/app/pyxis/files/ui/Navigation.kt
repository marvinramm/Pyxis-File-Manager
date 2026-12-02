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

    class Viewer(val images: List<FileItem>, val start: Int) : Screen()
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
    fun openCategory(category: Category) = push(Screen.Browser(BrowserState.forCategory(category)))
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
