package app.pyxis.files.media

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.MediaStore
import app.pyxis.files.Graph
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import app.pyxis.files.core.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class Category { IMAGES, VIDEOS, AUDIO, DOCUMENTS, DOWNLOADS, APKS, ARCHIVES, RECENT, LARGE, FAVORITES }

enum class VolumeState { READY, READ_ONLY, CHECKING, UNREADABLE }

data class Volume(
    val name: String,
    val path: String,
    val free: Long,
    val total: Long,
    val primary: Boolean,
    val removable: Boolean = !primary,
    /** A USB drive (OTG stick, card reader, SSD) as opposed to a built-in SD card slot. */
    val usb: Boolean = false,
    val state: VolumeState = VolumeState.READY,
) {
    val used: Long get() = total - free
    val readable: Boolean get() = state == VolumeState.READY || state == VolumeState.READ_ONLY
}

data class StorageBreakdown(val images: Long, val videos: Long, val audio: Long, val documents: Long, val other: Long)

/** Fast category views and storage statistics backed by Android's MediaStore index. */
object MediaIndex {
    private val filesUri = MediaStore.Files.getContentUri("external")

    @Suppress("DEPRECATION")
    private val DATA = MediaStore.MediaColumns.DATA

    private val docMimes = listOf(
        "application/pdf", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.oasis.opendocument.text", "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.presentation", "text/plain", "text/csv", "application/rtf", "application/epub+zip",
        "text/markdown",
    )
    private val archiveExt = listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")

    /**
     * Internal storage, SD cards and USB drives. [Context.getExternalFilesDirs] leaves out
     * "transient" devices such as USB sticks, so the full list comes from [StorageManager].
     */
    fun volumes(context: Context): List<Volume> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        val permanent = context.getExternalFilesDirs(null).filterNotNull()
            .map { it.absolutePath.substringBefore("/Android/data") }.toSet()
        val all = runCatching { sm.storageVolumes }.getOrDefault(emptyList()).mapNotNull { vol ->
            val name = vol.getDescription(context)
            val state = vol.state
            val mounted = state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
            val dir = volumeDir(vol)
            val usb = !vol.isPrimary && (name.contains("USB", ignoreCase = true) || (dir != null && dir.path !in permanent))
            if (!mounted || dir == null) {
                // Plugged in but not readable (e.g. NTFS on most phones, or still being checked).
                if (vol.isPrimary || state == Environment.MEDIA_REMOVED || state == Environment.MEDIA_BAD_REMOVAL ||
                    state == Environment.MEDIA_EJECTING || state == Environment.MEDIA_UNMOUNTED
                ) return@mapNotNull null
                return@mapNotNull Volume(
                    name = name, path = "/storage/" + (vol.uuid ?: name), free = 0, total = 0, primary = false,
                    removable = true, usb = usb, state = if (state == Environment.MEDIA_CHECKING) VolumeState.CHECKING else VolumeState.UNREADABLE,
                )
            }
            val stat = runCatching { StatFs(dir.path) }.getOrNull() ?: return@mapNotNull null
            // Before Android 11 apps may only read removable media through file paths.
            val readOnly = state == Environment.MEDIA_MOUNTED_READ_ONLY ||
                (!vol.isPrimary && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R)
            Volume(
                name = name, path = dir.path, free = stat.availableBytes, total = stat.totalBytes, primary = vol.isPrimary,
                removable = vol.isRemovable, usb = usb, state = if (readOnly) VolumeState.READ_ONLY else VolumeState.READY,
            )
        }
        if (all.isNotEmpty()) return all.distinctBy { it.path }.sortedBy { if (it.primary) 0 else if (!it.usb) 1 else 2 }
        // Fallback: the old way (no USB drives).
        return permanent.mapNotNull { root ->
            val stat = runCatching { StatFs(root) }.getOrNull() ?: return@mapNotNull null
            val vol = sm.getStorageVolume(File(root))
            Volume(
                name = vol?.getDescription(context) ?: File(root).name, path = root, free = stat.availableBytes, total = stat.totalBytes,
                primary = vol?.isPrimary ?: (root == Environment.getExternalStorageDirectory().absolutePath),
            )
        }
    }

    /** The mount point of a volume: public API from Android 11, /storage/<uuid> before. */
    private fun volumeDir(vol: StorageVolume): File? {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) return vol.directory
        if (vol.isPrimary) return Environment.getExternalStorageDirectory()
        return vol.uuid?.let { File("/storage/$it") }?.takeIf { it.exists() }
    }

    /** Display name of the volume whose root is exactly [path] ("USB drive", "SD card"), else null. */
    fun volumeName(context: Context, path: String): String? {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        val vol = runCatching { sm.getStorageVolume(File(path)) }.getOrNull() ?: return null
        if (vol.isPrimary) return null
        val dir = volumeDir(vol) ?: return null
        return if (dir.path.trimEnd('/') == path.trimEnd('/')) vol.getDescription(context) else null
    }

    suspend fun query(context: Context, category: Category, limit: Int = 2000): List<FileItem> = withContext(Dispatchers.IO) {
        if (category == Category.DOWNLOADS) {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return@withContext dir.listFiles()?.filter { it.isFile }?.map { it.toItem() }?.sortedByDescending { it.lastModified } ?: emptyList()
        }
        if (category == Category.FAVORITES) return@withContext favorites()
        val mediaType = MediaStore.Files.FileColumns.MEDIA_TYPE
        val (selection, args, order) = when (category) {
            Category.IMAGES -> Triple("$mediaType=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString()), "date_modified DESC")
            Category.VIDEOS -> Triple("$mediaType=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()), "date_modified DESC")
            Category.AUDIO -> Triple("$mediaType=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString()), "title ASC")
            Category.DOCUMENTS -> Triple(
                "${MediaStore.MediaColumns.MIME_TYPE} IN (${docMimes.joinToString(",") { "?" }})", docMimes.toTypedArray(), "date_modified DESC"
            )
            Category.APKS -> Triple("$DATA LIKE ?", arrayOf("%.apk"), "date_modified DESC")
            Category.ARCHIVES -> Triple(
                archiveExt.joinToString(" OR ") { "$DATA LIKE ?" }, archiveExt.map { "%.$it" }.toTypedArray(), "date_modified DESC"
            )
            Category.RECENT -> Triple(
                "${MediaStore.MediaColumns.SIZE} > 0 AND $mediaType != ?",
                arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_NONE.toString()), "date_modified DESC"
            )
            Category.LARGE -> Triple("${MediaStore.MediaColumns.SIZE} > ?", arrayOf((50L shl 20).toString()), "_size DESC")
            Category.DOWNLOADS, Category.FAVORITES -> error("handled above")
        }
        val out = ArrayList<FileItem>()
        runCatching {
            context.contentResolver.query(
                filesUri, arrayOf(DATA, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED),
                selection, args, order
            )?.use { c ->
                val iData = c.getColumnIndexOrThrow(DATA)
                val iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val iDate = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while (c.moveToNext() && out.size < limit) {
                    val path = c.getString(iData) ?: continue
                    if (category == Category.RECENT && path.contains("/.")) continue
                    val name = path.substringAfterLast('/')
                    out += FileItem(Location.local(path), name, false, c.getLong(iSize), c.getLong(iDate) * 1000)
                }
            }
        }
        out
    }

    /** Favorites that still exist. If a server can't be reached, its files are listed without details. */
    private suspend fun favorites(): List<FileItem> {
        val offline = HashSet<String>()
        return Graph.settings.value.favorites.mapNotNull { Location.decode(it) }.sortedBy { it.name.lowercase() }.mapNotNull { l ->
            val unknown = FileItem(l, l.name, false, -1, 0)
            if (l.sourceId in offline) return@mapNotNull unknown
            if (l.isSmb && Graph.servers.get(l.smbServerId!!) == null) return@mapNotNull null
            runCatching { Graph.source(l).stat(l.path) }.getOrElse {
                offline += l.sourceId
                unknown
            }
        }
    }

    suspend fun recent(context: Context, limit: Int = 20): List<FileItem> =
        query(context, Category.RECENT, limit).filter {
            it.type == FileType.IMAGE || it.type == FileType.VIDEO || it.type == FileType.PDF ||
                it.type == FileType.DOCUMENT || it.type == FileType.AUDIO || it.type == FileType.APK
        }

    suspend fun breakdown(context: Context, volume: Volume?): StorageBreakdown = withContext(Dispatchers.IO) {
        fun sum(selection: String, args: Array<String>): Long = runCatching {
            context.contentResolver.query(filesUri, arrayOf(MediaStore.MediaColumns.SIZE), selection, args, null)?.use { c ->
                var s = 0L
                while (c.moveToNext()) s += c.getLong(0)
                s
            } ?: 0L
        }.getOrDefault(0L)
        val mt = MediaStore.Files.FileColumns.MEDIA_TYPE
        val images = sum("$mt=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString()))
        val videos = sum("$mt=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()))
        val audio = sum("$mt=?", arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString()))
        val docs = sum("${MediaStore.MediaColumns.MIME_TYPE} IN (${docMimes.joinToString(",") { "?" }})", docMimes.toTypedArray())
        val used = volume?.used ?: 0L
        StorageBreakdown(images, videos, audio, docs, (used - images - videos - audio - docs).coerceAtLeast(0))
    }

    private fun File.toItem() = FileItem(Location.local(absolutePath), name, isDirectory, length(), lastModified(), isHidden)
}
