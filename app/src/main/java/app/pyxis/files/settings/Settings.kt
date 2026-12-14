package app.pyxis.files.settings

import android.content.Context
import app.pyxis.files.core.Location
import app.pyxis.files.core.SortBy
import app.pyxis.files.core.SortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class ViewMode { LIST, GRID }
enum class Shape { SHARP, ROUNDED, EXTRA_ROUNDED }
enum class Density { COMPACT, COMFORTABLE }

data class Bookmark(val location: Location, val name: String)

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** Seed color for the generated color scheme when dynamic color is off or unavailable. */
    val accent: Long = 0xFF4F46E5,
    val pureBlack: Boolean = false,
    val shape: Shape = Shape.ROUNDED,
    val density: Density = Density.COMFORTABLE,
    val viewMode: ViewMode = ViewMode.LIST,
    val gridColumns: Int = 3,
    val showHidden: Boolean = false,
    val sort: SortOrder = SortOrder(),
    val confirmDelete: Boolean = true,
    /** Local deletes go to the trash (restorable for 30 days). */
    val useTrash: Boolean = true,
    val imagesInternal: Boolean = true,
    val smbThumbnails: Boolean = true,
    /** Parallel SMB read/write requests per file (pipeline depth). */
    val smbPipeline: Int = 4,
    /** SMB request size in KiB (capped by the server). */
    val smbChunkKb: Int = 2048,
    /** Number of files transferred at the same time. */
    val parallelFiles: Int = 3,
    val keepWifiAwake: Boolean = true,
    val bookmarks: List<Bookmark> = emptyList(),
    val onboardingDone: Boolean = false,
    /** Folder last used for "Save with Pyxis" from the share menu (encoded Location). */
    val lastSaveFolder: String? = null,
    /** Look for a new release on GitHub when the app starts (at most every few hours). */
    val autoUpdateCheck: Boolean = true,
    val lastUpdateCheck: Long = 0,
    /** Version the user chose to skip in the update dialog. */
    val skippedUpdate: String? = null,
)

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val value: AppSettings get() = _state.value

    fun update(transform: (AppSettings) -> AppSettings) {
        synchronized(this) {
            val next = transform(_state.value)
            _state.value = next
            save(next)
        }
    }

    fun toggleBookmark(location: Location, name: String) = update { s ->
        val exists = s.bookmarks.any { it.location == location }
        s.copy(bookmarks = if (exists) s.bookmarks.filterNot { it.location == location } else s.bookmarks + Bookmark(location, name))
    }

    private fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = enumOr(prefs.getString("themeMode", null), d.themeMode),
            dynamicColor = prefs.getBoolean("dynamicColor", d.dynamicColor),
            accent = prefs.getLong("accent", d.accent),
            pureBlack = prefs.getBoolean("pureBlack", d.pureBlack),
            shape = enumOr(prefs.getString("shape", null), d.shape),
            density = enumOr(prefs.getString("density", null), d.density),
            viewMode = enumOr(prefs.getString("viewMode", null), d.viewMode),
            gridColumns = prefs.getInt("gridColumns", d.gridColumns),
            showHidden = prefs.getBoolean("showHidden", d.showHidden),
            sort = SortOrder(
                by = enumOr(prefs.getString("sortBy", null), SortBy.NAME),
                ascending = prefs.getBoolean("sortAsc", true),
                foldersFirst = prefs.getBoolean("foldersFirst", true),
            ),
            confirmDelete = prefs.getBoolean("confirmDelete", d.confirmDelete),
            useTrash = prefs.getBoolean("useTrash", d.useTrash),
            imagesInternal = prefs.getBoolean("imagesInternal", d.imagesInternal),
            smbThumbnails = prefs.getBoolean("smbThumbnails", d.smbThumbnails),
            smbPipeline = prefs.getInt("smbPipeline", d.smbPipeline),
            smbChunkKb = prefs.getInt("smbChunkKb", d.smbChunkKb),
            parallelFiles = prefs.getInt("parallelFiles", d.parallelFiles),
            keepWifiAwake = prefs.getBoolean("keepWifiAwake", d.keepWifiAwake),
            bookmarks = runCatching {
                val arr = JSONArray(prefs.getString("bookmarks", "[]"))
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.getJSONObject(i)
                    Location.decode(o.getString("loc"))?.let { Bookmark(it, o.getString("name")) }
                }
            }.getOrDefault(emptyList()),
            onboardingDone = prefs.getBoolean("onboardingDone", false),
            lastSaveFolder = prefs.getString("lastSaveFolder", null),
            autoUpdateCheck = prefs.getBoolean("autoUpdateCheck", d.autoUpdateCheck),
            lastUpdateCheck = prefs.getLong("lastUpdateCheck", 0),
            skippedUpdate = prefs.getString("skippedUpdate", null),
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString("themeMode", s.themeMode.name)
            .putBoolean("dynamicColor", s.dynamicColor)
            .putLong("accent", s.accent)
            .putBoolean("pureBlack", s.pureBlack)
            .putString("shape", s.shape.name)
            .putString("density", s.density.name)
            .putString("viewMode", s.viewMode.name)
            .putInt("gridColumns", s.gridColumns)
            .putBoolean("showHidden", s.showHidden)
            .putString("sortBy", s.sort.by.name)
            .putBoolean("sortAsc", s.sort.ascending)
            .putBoolean("foldersFirst", s.sort.foldersFirst)
            .putBoolean("confirmDelete", s.confirmDelete)
            .putBoolean("useTrash", s.useTrash)
            .putBoolean("imagesInternal", s.imagesInternal)
            .putBoolean("smbThumbnails", s.smbThumbnails)
            .putInt("smbPipeline", s.smbPipeline)
            .putInt("smbChunkKb", s.smbChunkKb)
            .putInt("parallelFiles", s.parallelFiles)
            .putBoolean("keepWifiAwake", s.keepWifiAwake)
            .putString("bookmarks", JSONArray().apply {
                s.bookmarks.forEach { put(JSONObject().put("loc", it.location.encode()).put("name", it.name)) }
            }.toString())
            .putBoolean("onboardingDone", s.onboardingDone)
            .putString("lastSaveFolder", s.lastSaveFolder)
            .putBoolean("autoUpdateCheck", s.autoUpdateCheck)
            .putLong("lastUpdateCheck", s.lastUpdateCheck)
            .putString("skippedUpdate", s.skippedUpdate)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default
}
