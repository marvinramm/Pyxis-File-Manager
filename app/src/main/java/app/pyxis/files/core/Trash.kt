package app.pyxis.files.core

import app.pyxis.files.Graph
import app.pyxis.files.media.MediaIndex
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Recycle bin for local files. Deleted items are moved (renamed, so it's instant even for huge
 * folders) into a hidden `.Trash-Pyxis` folder on the same storage volume, together with a small
 * JSON file that remembers where they came from. Items older than [RETENTION_DAYS] are purged.
 */
object Trash {
    const val DIR = ".Trash-Pyxis"
    const val RETENTION_DAYS = 30

    data class Entry(
        val id: String,
        val name: String,
        val originalPath: String,
        val deletedAt: Long,
        val size: Long,
        val isDirectory: Boolean,
        val volumeRoot: String,
    ) {
        val file: File get() = File(volumeRoot, "$DIR/files/$id")
        private val info: File get() = File(volumeRoot, "$DIR/info/$id.json")
        val daysLeft: Int get() = (RETENTION_DAYS - (System.currentTimeMillis() - deletedAt) / 86_400_000L).toInt().coerceAtLeast(0)

        fun asFileItem() = FileItem(
            Location.local(file.absolutePath), name, isDirectory, size, deletedAt, isHidden = false,
        )

        internal fun removeInfo() = info.delete()
    }

    /** Volumes whose trash is listed (USB drives too, in case something was trashed there before). */
    private fun volumeRoots(): List<String> =
        runCatching { MediaIndex.volumes(Graph.app).filter { it.readable }.map { it.path } }.getOrDefault(emptyList())

    /**
     * Volumes that get a trash. Not USB drives: they are unplugged and used on other computers,
     * where a hidden trash folder would only waste space, so deleting there is permanent.
     */
    private fun trashRoots(): List<String> {
        // Asked per selected item while the selection menu is drawn: cache briefly.
        val now = System.currentTimeMillis()
        cachedRoots?.let { (at, roots) -> if (now - at < 5_000) return roots }
        val roots = runCatching {
            MediaIndex.volumes(Graph.app).filter { it.state == app.pyxis.files.media.VolumeState.READY && !it.usb }.map { it.path }
        }.getOrDefault(emptyList())
        cachedRoots = now to roots
        return roots
    }

    @Volatile private var cachedRoots: Pair<Long, List<String>>? = null

    private fun rootOf(path: String): String? =
        trashRoots().filter { path == it || path.startsWith("$it/") }.maxByOrNull { it.length }

    /** True if the file lives in a trash folder (so deleting it should be permanent). */
    fun isInTrash(path: String) = path.contains("/$DIR/")

    fun canTrash(path: String) = rootOf(path) != null && !isInTrash(path)

    private fun sizeOf(f: File): Long = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()

    /** Moves a local file or folder to the trash of its volume. */
    fun moveToTrash(path: String): Entry {
        val src = File(path)
        val root = rootOf(path) ?: throw FileOperationException("No trash available for $path")
        val base = File(root, DIR).apply { mkdirs() }
        File(base, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
        val files = File(base, "files").apply { mkdirs() }
        val info = File(base, "info").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val entry = Entry(id, src.name, src.absolutePath, System.currentTimeMillis(), sizeOf(src), src.isDirectory, root)
        File(info, "$id.json").writeText(
            JSONObject().put("name", entry.name).put("path", entry.originalPath).put("deletedAt", entry.deletedAt)
                .put("size", entry.size).put("dir", entry.isDirectory).toString()
        )
        if (!src.renameTo(File(files, id))) {
            File(info, "$id.json").delete()
            throw FileOperationException("Could not move ${src.name} to the trash")
        }
        return entry
    }

    fun list(): List<Entry> = volumeRoots().flatMap { root ->
        val info = File(root, "$DIR/info")
        info.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull { f ->
            runCatching {
                val o = JSONObject(f.readText())
                Entry(
                    f.name.removeSuffix(".json"), o.getString("name"), o.getString("path"), o.getLong("deletedAt"),
                    o.optLong("size"), o.optBoolean("dir"), root,
                ).takeIf { it.file.exists() }
            }.getOrNull()
        } ?: emptyList()
    }.sortedByDescending { it.deletedAt }

    /** Puts an entry back where it was (with " (1)" etc. if that name is taken again). */
    fun restore(entry: Entry): File {
        val original = File(entry.originalPath)
        original.parentFile?.mkdirs()
        var target = original
        var i = 1
        while (target.exists()) {
            val stem = original.nameWithoutExtension.takeIf { !entry.isDirectory && original.extension.isNotEmpty() } ?: original.name
            val ext = if (!entry.isDirectory && original.extension.isNotEmpty()) "." + original.extension else ""
            target = File(original.parentFile, "$stem (${i++})$ext")
        }
        if (!entry.file.renameTo(target)) throw FileOperationException("Could not restore ${entry.name}")
        entry.removeInfo()
        return target
    }

    fun deleteForever(entry: Entry) {
        entry.file.deleteRecursively()
        entry.removeInfo()
    }

    fun empty() = list().forEach { deleteForever(it) }

    /** Removes everything older than the retention period. Called at app start. */
    fun purgeExpired() {
        val cutoff = System.currentTimeMillis() - RETENTION_DAYS * 86_400_000L
        list().filter { it.deletedAt < cutoff }.forEach { deleteForever(it) }
    }
}
