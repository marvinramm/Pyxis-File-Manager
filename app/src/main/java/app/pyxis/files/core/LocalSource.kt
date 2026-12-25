package app.pyxis.files.core

import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.ArrayDeque

class LocalSource : FileSource {
    override val id: String = Location.LOCAL

    private fun item(f: File, countChildren: Boolean = false): FileItem {
        val dir = f.isDirectory
        return FileItem(
            location = Location.local(f.absolutePath),
            name = f.name,
            isDirectory = dir,
            size = if (dir) 0 else f.length(),
            lastModified = f.lastModified(),
            isHidden = f.isHidden,
            childCount = if (dir && countChildren) (f.list()?.size ?: -1) else -1,
        )
    }

    override suspend fun list(path: String): List<FileItem> = withContext(Dispatchers.IO) {
        val dir = File(path)
        val files = dir.listFiles() ?: if (dir.isDirectory) throw FileOperationException("Access denied: $path")
        else throw FileOperationException("Not a folder: $path")
        files.map { item(it, countChildren = true) }
    }

    override suspend fun stat(path: String): FileItem? = withContext(Dispatchers.IO) {
        val f = File(path)
        if (f.exists()) item(f) else null
    }

    override suspend fun mkdir(path: String) {
        withContext(Dispatchers.IO) {
            val f = File(path)
            if (!f.isDirectory && !f.mkdirs()) throw FileOperationException("Could not create ${f.name}")
        }
    }

    override suspend fun delete(path: String) {
        withContext(Dispatchers.IO) { deleteOrThrow(File(path)) }
    }

    companion object {
        /** Deletes a file or folder tree; throws with the reason if anything is left. */
        fun deleteOrThrow(f: File) {
            val path = f.path
            if (!f.exists() || f.deleteRecursively()) return
            // Something was left: delete again with java.nio, which reports *why* it failed.
            try {
                java.nio.file.Files.walk(f.toPath()).use { s ->
                    s.sorted(Comparator.reverseOrder<java.nio.file.Path>()).forEach { java.nio.file.Files.deleteIfExists(it) }
                }
            } catch (e: Exception) {
                val readOnly = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R &&
                    !path.startsWith(android.os.Environment.getExternalStorageDirectory().absolutePath)
                throw FileOperationException(
                    if (readOnly) app.pyxis.files.Graph.app.getString(app.pyxis.files.R.string.drive_read_only_old_android)
                    else "Could not delete ${f.name}: " + (e.message ?: e.javaClass.simpleName), e,
                )
            }
        }
    }

    override suspend fun rename(path: String, newName: String): String = withContext(Dispatchers.IO) {
        val f = File(path)
        val target = File(f.parentFile, newName)
        if (target.exists()) throw FileOperationException("$newName already exists")
        if (!f.renameTo(target)) throw FileOperationException("Could not rename ${f.name}")
        target.absolutePath
    }

    override suspend fun move(from: String, to: String): Boolean = withContext(Dispatchers.IO) {
        val dst = File(to)
        dst.parentFile?.mkdirs()
        File(from).renameTo(dst)
    }

    override suspend fun replace(from: String, to: String) {
        withContext(Dispatchers.IO) {
            java.nio.file.Files.move(File(from).toPath(), File(to).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    override fun openRandom(path: String): RandomReader = object : RandomReader {
        private val file = RandomAccessFile(path, "r")
        override val size: Long = file.length()
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            file.seek(position)
            return file.read(buffer, offset, length)
        }
        override fun close() = file.close()
    }

    override fun openReader(path: String, chunkSize: Int, depth: Int, start: Long): ChunkReader = LocalReader(File(path), chunkSize, depth, start)

    override fun openWriter(path: String, expectedSize: Long, chunkSize: Int, depth: Int, resumeAt: Long): ChunkWriter {
        val f = File(path)
        f.parentFile?.mkdirs()
        return LocalWriter(f, expectedSize, resumeAt)
    }

    override fun openInputStream(path: String): InputStream = FileInputStream(path)

    override suspend fun space(path: String): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        runCatching { StatFs(path).let { it.availableBytes to it.totalBytes } }.getOrNull()
    }

    /** Local → local copies use the kernel (sendfile / copy_file_range) via FileChannel.transferTo. */
    fun fastCopy(from: String, to: String, start: Long = 0, progress: (Long) -> Unit, cancelled: () -> Boolean) {
        val dst = File(to)
        dst.parentFile?.mkdirs()
        FileInputStream(from).channel.use { src ->
            RandomAccessFile(dst, "rw").channel.use { out ->
                out.truncate(start)
                out.position(start)
                val size = src.size()
                var pos = start
                val step = 16L shl 20
                while (pos < size) {
                    if (cancelled()) throw kotlinx.coroutines.CancellationException()
                    val n = src.transferTo(pos, minOf(step, size - pos), out)
                    if (n <= 0) break
                    pos += n
                    progress(n)
                }
            }
        }
        dst.setLastModified(File(from).lastModified())
    }
}

private class LocalReader(file: File, private val chunkSize: Int, depth: Int, start: Long) : ChunkReader {
    private val channel: FileChannel = FileInputStream(file).channel
    override val size: Long = channel.size()
    private val pool = ArrayDeque<Chunk>()
    private val maxPooled = depth + 2
    private var offset = start
    private val bufSize = minOf(chunkSize.toLong(), maxOf(size, 1L)).toInt()

    override fun read(): Chunk? {
        if (offset >= size) return null
        val chunk = synchronized(pool) { pool.pollFirst() } ?: Chunk(ByteArray(bufSize))
        val bb = ByteBuffer.wrap(chunk.data)
        var total = 0
        while (bb.hasRemaining()) {
            val n = channel.read(bb, offset + total)
            if (n <= 0) break
            total += n
        }
        if (total == 0) return null
        chunk.length = total
        chunk.offset = offset
        offset += total
        return chunk
    }

    override fun recycle(chunk: Chunk) {
        synchronized(pool) { if (pool.size < maxPooled && chunk.data.size == bufSize) pool.addLast(chunk) }
    }

    override fun close() = channel.close()
}

private class LocalWriter(file: File, expectedSize: Long, resumeAt: Long) : ChunkWriter {
    private val raf = RandomAccessFile(file, "rw")
    private val channel = raf.channel

    init {
        channel.truncate(resumeAt)
        // Pre-allocating avoids fragmentation and repeated metadata updates on large files.
        if (expectedSize > 0 && resumeAt == 0L) runCatching { raf.setLength(expectedSize) }
    }

    private var end = resumeAt

    override fun write(chunk: Chunk, onDone: (Chunk) -> Unit) {
        val bb = ByteBuffer.wrap(chunk.data, 0, chunk.length)
        var pos = chunk.offset
        while (bb.hasRemaining()) pos += channel.write(bb, pos)
        if (pos > end) end = pos
        onDone(chunk)
    }

    override fun finish() {
        if (channel.size() != end) channel.truncate(end)
    }

    override fun close() {
        channel.close()
        raf.close()
    }
}
