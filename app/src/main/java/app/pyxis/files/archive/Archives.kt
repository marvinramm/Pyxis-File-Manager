package app.pyxis.files.archive

import app.pyxis.files.core.RandomReader
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
import java.io.Closeable
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset

/** One file or folder inside an archive. [path] uses `/`, has no leading slash and never contains `..`. */
data class ArchiveItem(val path: String, val isDirectory: Boolean, val size: Long, val lastModified: Long, val encrypted: Boolean) {
    val name: String get() = path.substringAfterLast('/')
    val parent: String get() = path.substringBeforeLast('/', "")
}

class PasswordNeededException : Exception()

/** The archive is protected in a way that can't be opened here (RAR and 7z passwords). */
class UnsupportedPasswordException : Exception()

/** Names and folders of archives; no Android or native code, so it can be tested anywhere. */
object ArchivePaths {
    private val tarLike = setOf("tar", "tgz", "tbz2", "txz")
    private val single = setOf("gz", "bz2", "xz", "zst")
    val extensions = setOf("zip", "7z", "rar") + tarLike + single

    fun supports(extension: String) = extension.lowercase() in extensions

    /** "notes.txt.gz" holds just one compressed file, "backup.tar.gz" a whole tree. */
    fun isSingleFile(name: String): Boolean {
        val lower = name.lowercase()
        return lower.substringAfterLast('.') in single && !lower.substringBeforeLast('.').endsWith(".tar")
    }

    fun baseName(name: String): String = name.substringBeforeLast('.').let { if (it.lowercase().endsWith(".tar")) it.dropLast(4) else it }

    /** Makes an entry name safe: no absolute paths, no `..`, no Windows separators. Null if nothing is left. */
    fun clean(raw: String): String? {
        val parts = raw.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." || it.contains('\u0000') }) return null
        return parts.joinToString("/")
    }

    /** Old ZIP files store names without saying how; Windows used the DOS code page. */
    fun decodeName(bytes: ByteArray): String {
        val utf8 = Charsets.UTF_8.newDecoder()
        runCatching { return utf8.decode(ByteBuffer.wrap(bytes)).toString() }
        val dos = runCatching { Charset.forName("IBM437") }.getOrDefault(Charsets.ISO_8859_1)
        return String(bytes, dos)
    }

    /** What to show in [folder], including folders that only exist as part of a longer path. */
    fun children(all: List<ArchiveItem>, folder: String): List<ArchiveItem> {
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val out = LinkedHashMap<String, ArchiveItem>()
        for (item in all) {
            if (!item.path.startsWith(prefix) || item.path.length == prefix.length) continue
            val rest = item.path.substring(prefix.length)
            val first = rest.substringBefore('/')
            val path = prefix + first
            if (rest == first) {
                if (item.isDirectory) out.putIfAbsent(path, item) else out[path] = item
            } else out.putIfAbsent(path, ArchiveItem(path, true, 0, 0, false))
        }
        return out.values.sortedWith(compareBy<ArchiveItem> { !it.isDirectory }.then { a, b -> app.pyxis.files.core.naturalCompare(a.name, b.name) })
    }

    /** True if [path] is one of [selected] or lies in a selected folder. An empty selection means everything. */
    fun isSelected(path: String, selected: Set<String>): Boolean =
        selected.isEmpty() || path in selected || selected.any { path.startsWith("$it/") }
}

/** Reads ZIP, 7z, RAR (4 and 5) and TAR archives front to back with libarchive. */
class ArchiveReader(private val source: RandomReader, private val fileName: String, password: String? = null) : Closeable {
    private val handle = Archive.readNew()
    private val data = ByteArray(BLOCK)
    private val block = ByteBuffer.allocateDirect(BLOCK)
    private var position = 0L
    private var encrypted = false
    private val hasPassword = !password.isNullOrEmpty()

    /** Bytes of the archive file read so far, for progress. */
    val bytesRead: Long get() = position

    init {
        try {
            Archive.setCharset(handle, "UTF-8".toByteArray())
            Archive.readSupportFilterAll(handle)
            Archive.readSupportFormatAll(handle)
            if (ArchivePaths.isSingleFile(fileName)) Archive.readSupportFormatRaw(handle)
            if (hasPassword) Archive.readAddPassphrase(handle, password!!.toByteArray())
            Archive.readSetCallbackData(handle, Unit)
            Archive.readSetReadCallback<Any?>(handle) { _, _ -> next() }
            Archive.readSetSkipCallback<Any?>(handle) { _, _, request ->
                val n = minOf(request, source.size - position).coerceAtLeast(0)
                position += n
                n
            }
            Archive.readSetSeekCallback<Any?>(handle) { _, _, offset, whence ->
                position = when (whence) {
                    0 -> offset
                    1 -> position + offset
                    else -> source.size + offset
                }.coerceIn(0, source.size)
                position
            }
            Archive.readOpen1(handle)
        } catch (e: Throwable) {
            runCatching { Archive.free(handle) }
            throw translate(e)
        }
    }

    private fun next(): ByteBuffer? {
        val n = try {
            source.read(position, data, 0, data.size)
        } catch (e: Exception) {
            throw ArchiveException(Archive.ERRNO_FATAL, e.message ?: e.javaClass.simpleName, e)
        }
        if (n <= 0) return null
        position += n
        block.clear()
        block.put(data, 0, n)
        block.flip()
        return block
    }

    /** The next file or folder, or null at the end. Links and entries with unsafe names are left out. */
    fun nextItem(): ArchiveItem? {
        while (true) {
            val entry = try {
                Archive.readNextHeader(handle)
            } catch (e: Exception) {
                throw translate(e)
            }
            if (entry == 0L) return null
            encrypted = ArchiveEntry.isEncrypted(entry)
            val type = ArchiveEntry.filetype(entry)
            val directory = type == ArchiveEntry.AE_IFDIR
            if (!directory && type != ArchiveEntry.AE_IFREG && type != 0) continue
            if (ArchivePaths.isSingleFile(fileName)) {
                return ArchiveItem(fileName.substringBeforeLast('.'), false, -1, 0, false)
            }
            val raw = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.let { ArchivePaths.decodeName(it) } ?: continue
            val path = ArchivePaths.clean(raw) ?: continue
            return ArchiveItem(
                path, directory || raw.endsWith("/"),
                if (ArchiveEntry.sizeIsSet(entry)) ArchiveEntry.size(entry) else -1,
                if (ArchiveEntry.mtimeIsSet(entry)) ArchiveEntry.mtime(entry) * 1000 else 0, encrypted,
            )
        }
    }

    /** Content of the entry last returned by [nextItem]; only valid until the next call. */
    fun content(): InputStream = object : InputStream() {
        private val buffer = ByteBuffer.allocateDirect(BLOCK).apply { limit(0) }

        private fun fill(): Boolean {
            buffer.clear()
            try {
                Archive.readData(handle, buffer)
            } catch (e: Exception) {
                throw translate(e)
            }
            buffer.flip()
            return buffer.hasRemaining()
        }

        override fun read(): Int = if (buffer.hasRemaining() || fill()) buffer.get().toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!buffer.hasRemaining() && !fill()) return -1
            val n = minOf(len, buffer.remaining())
            buffer.get(b, off, n)
            return n
        }
    }

    private fun translate(e: Throwable): Throwable {
        val text = e.message.orEmpty().lowercase()
        val aboutPassword = "passphrase" in text || "encrypt" in text || "password" in text || "decrypt" in text
        if (!aboutPassword && !encrypted) return e
        val zip = fileName.lowercase().endsWith(".zip")
        return if (zip) PasswordNeededException() else UnsupportedPasswordException()
    }

    override fun close() {
        runCatching { Archive.free(handle) }
        runCatching { source.close() }
    }

    private companion object {
        const val BLOCK = 256 * 1024
    }
}
