package app.pyxis.files.smb

import app.pyxis.files.core.Chunk
import app.pyxis.files.core.ChunkReader
import app.pyxis.files.core.ChunkWriter
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileOperationException
import app.pyxis.files.core.FileSource
import app.pyxis.files.core.Location
import app.pyxis.files.core.RandomReader
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.msfscc.fileinformation.FileStandardInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.mssmb2.messages.SMB2ReadResponse
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.hierynomus.smbj.share.PyxisSmbAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.InputStream
import java.util.ArrayDeque
import java.util.EnumSet
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Browses and transfers files on one SMB server. Paths: `/share/dir/file`. */
class SmbSource(private val pool: SmbPool, private val serverId: String) : FileSource {
    override val id: String = Location.SMB_PREFIX + serverId

    private val server get() = pool.server(serverId)

    private data class Target(val share: String, val inner: String)

    private fun split(path: String): Target {
        val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) throw FileOperationException("No share selected")
        return Target(parts[0], parts.drop(1).joinToString("\\"))
    }

    private fun share(t: Target): DiskShare = pool.share(server, t.share)

    private fun <T> smb(block: () -> T): T = try {
        block()
    } catch (e: SMBApiException) {
        val status = e.status
        if (status == NtStatus.STATUS_NETWORK_NAME_DELETED || status == NtStatus.STATUS_USER_SESSION_DELETED) {
            pool.invalidate(serverId)
            block()
        } else throw FileOperationException(describe(status), e)
    } catch (e: com.hierynomus.smbj.common.SMBRuntimeException) {
        // Connection dropped (Wi-Fi switch, server restart, idle timeout): reconnect once.
        pool.invalidate(serverId)
        try {
            block()
        } catch (e2: SMBApiException) {
            throw FileOperationException(describe(e2.status), e2)
        }
    } catch (e: java.io.IOException) {
        pool.invalidate(serverId)
        block()
    }

    private fun describe(status: NtStatus): String = when (status) {
        NtStatus.STATUS_ACCESS_DENIED -> "Access denied"
        NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND -> "Not found"
        NtStatus.STATUS_OBJECT_NAME_COLLISION -> "Already exists"
        NtStatus.STATUS_SHARING_VIOLATION -> "File is in use"
        NtStatus.STATUS_DISK_FULL -> "Disk full"
        NtStatus.STATUS_LOGON_FAILURE -> "Wrong user name or password"
        NtStatus.STATUS_BAD_NETWORK_NAME -> "Share not found"
        NtStatus.STATUS_DIRECTORY_NOT_EMPTY -> "Folder is not empty"
        else -> status.name.removePrefix("STATUS_").replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }

    override suspend fun list(path: String): List<FileItem> = withContext(Dispatchers.IO) {
        smb {
            if (path.trim('/').isEmpty()) {
                pool.listShares(server).map {
                    FileItem(Location(id, "/" + it.name), it.name, isDirectory = true, size = 0, lastModified = 0, isHidden = false, isShare = true)
                }
            } else {
                val t = split(path)
                share(t).list(t.inner)
                    .filter { it.fileName != "." && it.fileName != ".." }
                    .map { info ->
                        val attrs = info.fileAttributes
                        val dir = attrs and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                        FileItem(
                            location = Location(id, Location.joinPath(path, info.fileName)),
                            name = info.fileName,
                            isDirectory = dir,
                            size = if (dir) 0 else info.endOfFile,
                            lastModified = info.lastWriteTime.toEpochMillis(),
                            isHidden = attrs and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L || info.fileName.startsWith("."),
                        )
                    }
            }
        }
    }

    override suspend fun stat(path: String): FileItem? = withContext(Dispatchers.IO) {
        val t = split(path)
        try {
            smb {
                if (t.inner.isEmpty()) {
                    share(t)
                    FileItem(Location(id, path), t.share, true, 0, 0, isShare = true)
                } else {
                    val info = share(t).getFileInformation(t.inner)
                    FileItem(
                        location = Location(id, path),
                        name = path.substringAfterLast('/'),
                        isDirectory = info.standardInformation.isDirectory,
                        size = info.standardInformation.endOfFile,
                        lastModified = info.basicInformation.lastWriteTime.toEpochMillis(),
                    )
                }
            }
        } catch (e: FileOperationException) {
            val status = (e.cause as? SMBApiException)?.status
            if (status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND || status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND) null else throw e
        }
    }

    override suspend fun mkdir(path: String) = withContext(Dispatchers.IO) {
        val t = split(path)
        smb {
            val share = share(t)
            var current = ""
            for (part in t.inner.split('\\').filter { it.isNotEmpty() }) {
                current = if (current.isEmpty()) part else "$current\\$part"
                if (!share.folderExists(current)) share.mkdir(current)
            }
        }
    }

    override suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        val t = split(path)
        if (t.inner.isEmpty()) throw FileOperationException("Shares cannot be deleted")
        smb {
            val share = share(t)
            val info = share.getFileInformation(t.inner, FileStandardInformation::class.java)
            if (info.isDirectory) share.rmdir(t.inner, true) else share.rm(t.inner)
        }
    }

    private fun renameEntry(t: Target, newInner: String, replace: Boolean = false) {
        share(t).open(
            t.inner, EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), null,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null
        ).use { it.rename(newInner, replace) }
    }

    override suspend fun rename(path: String, newName: String): String = withContext(Dispatchers.IO) {
        val t = split(path)
        if (t.inner.isEmpty()) throw FileOperationException("Shares cannot be renamed")
        val parentInner = t.inner.substringBeforeLast('\\', "")
        val newInner = if (parentInner.isEmpty()) newName else "$parentInner\\$newName"
        smb { renameEntry(t, newInner) }
        Location.joinPath(path.substringBeforeLast('/').ifEmpty { "/" }, newName)
    }

    override suspend fun move(from: String, to: String): Boolean = withContext(Dispatchers.IO) {
        val a = split(from)
        val b = split(to)
        if (!a.share.equals(b.share, ignoreCase = true) || a.inner.isEmpty()) return@withContext false
        smb { renameEntry(a, b.inner) }
        true
    }

    /** Server-side copy within one share (FSCTL_SRV_COPYCHUNK): data never crosses the network. */
    fun serverSideCopy(from: String, to: String): Boolean {
        val a = split(from)
        val b = split(to)
        if (!a.share.equals(b.share, ignoreCase = true)) return false
        return runCatching {
            val share = share(a)
            share.openFile(a.inner, EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use { src ->
                share.openFile(b.inner, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, null).use { dst ->
                    src.remoteCopyTo(dst)
                }
            }
            true
        }.getOrDefault(false)
    }

    fun openFileForRead(path: String): File {
        val t = split(path)
        return smb {
            share(t).openFile(
                t.inner, EnumSet.of(AccessMask.GENERIC_READ), null, EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_SEQUENTIAL_ONLY, SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
            )
        }
    }

    override suspend fun replace(from: String, to: String) = withContext(Dispatchers.IO) {
        val a = split(from)
        val b = split(to)
        if (!a.share.equals(b.share, ignoreCase = true)) throw FileOperationException("Not on the same share")
        smb { renameEntry(a, b.inner, replace = true) }
    }

    /** Reconnects and carries on when the connection drops between two reads (e.g. a paused film). */
    override fun openRandom(path: String): RandomReader = object : RandomReader {
        private var file = openFileForRead(path)
        override val size: Long = file.getFileInformation(FileStandardInformation::class.java).endOfFile

        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= size) return -1
            return try {
                file.read(buffer, position, offset, length)
            } catch (e: Exception) {
                file.closeSilently()
                pool.invalidate(serverId)
                file = openFileForRead(path)
                file.read(buffer, position, offset, length)
            }
        }

        override fun close() = file.closeSilently()
    }

    override fun openReader(path: String, chunkSize: Int, depth: Int, start: Long): ChunkReader = SmbReader(openFileForRead(path), chunkSize, depth, start)

    override fun openWriter(path: String, expectedSize: Long, chunkSize: Int, depth: Int, resumeAt: Long): ChunkWriter {
        val t = split(path)
        val file = smb {
            share(t).openFile(
                t.inner, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL,
                if (resumeAt > 0) SMB2CreateDisposition.FILE_OPEN_IF else SMB2CreateDisposition.FILE_OVERWRITE_IF,
                EnumSet.of(SMB2CreateOptions.FILE_SEQUENTIAL_ONLY, SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
            )
        }
        return SmbWriter(file, depth)
    }

    override fun openInputStream(path: String): InputStream {
        val file = openFileForRead(path)
        return object : FilterInputStream(file.inputStream) {
            override fun close() {
                runCatching { super.close() }
                runCatching { file.close() }
            }
        }
    }

    fun setLastModified(path: String, millis: Long) {
        val t = split(path)
        runCatching {
            share(t).openFile(t.inner, EnumSet.of(AccessMask.FILE_WRITE_ATTRIBUTES), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use {
                it.setFileInformation(
                    FileBasicInformation(FileBasicInformation.DONT_SET, FileBasicInformation.DONT_SET, FileTime.ofEpochMillis(millis), FileBasicInformation.DONT_SET, 0)
                )
            }
        }
    }

    override suspend fun space(path: String): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        if (path.trim('/').isEmpty()) return@withContext null
        runCatching { share(split(path)).shareInformation.let { it.callerFreeSpace to it.totalSpace } }.getOrNull()
    }
}

/**
 * Pipelined SMB reader: keeps [depth] READ requests in flight so the link never idles while
 * waiting for a round-trip. This is what makes downloads saturate Wi-Fi / Gigabit.
 */
internal class SmbReader(private val file: File, chunkSize: Int, private val depth: Int, start: Long = 0) : ChunkReader {
    override val size: Long = file.getFileInformation(FileStandardInformation::class.java).endOfFile
    private val chunk = minOf(chunkSize, PyxisSmbAccess.readBufferSize(file.diskShare)).coerceAtLeast(64 * 1024)
    private val inFlight = ArrayDeque<Triple<Long, Int, Future<SMB2ReadResponse>>>()
    private var next = start

    private fun fill() {
        while (inFlight.size < depth && next < size) {
            val len = minOf(chunk.toLong(), size - next).toInt()
            inFlight.addLast(Triple(next, len, PyxisSmbAccess.readAsync(file, next, len)))
            next += len
        }
    }

    override fun read(): Chunk? {
        fill()
        val (offset, len, future) = inFlight.pollFirst() ?: return null
        val resp = future.get(120, TimeUnit.SECONDS)
        val status = resp.header.statusCode
        if (status == NtStatus.STATUS_END_OF_FILE.value) return null
        if (!NtStatus.isSuccess(status)) throw SMBApiException(resp.header, "Read failed")
        var data = resp.data
        if (data.size < len) {
            // Short read (rare): fetch the rest synchronously so the stream stays contiguous.
            val full = data.copyOf(len)
            var got = data.size
            while (got < len) {
                val n = file.read(full, offset + got, got, len - got)
                if (n <= 0) break
                got += n
            }
            data = if (got == len) full else full.copyOf(got)
        }
        return Chunk(data, data.size, offset)
    }

    override fun close() {
        inFlight.forEach { runCatching { it.third.cancel(true) } }
        inFlight.clear()
        file.closeSilently()
    }
}

/** Pipelined SMB writer: up to [depth] WRITE requests in flight. */
internal class SmbWriter(private val file: File, private val depth: Int) : ChunkWriter {
    private val inFlight = ArrayDeque<Triple<Future<Long>, Chunk, (Chunk) -> Unit>>()

    private fun drainOne() {
        val (future, chunk, done) = inFlight.pollFirst() ?: return
        future.get(120, TimeUnit.SECONDS)
        done(chunk)
    }

    override fun write(chunk: Chunk, onDone: (Chunk) -> Unit) {
        while (inFlight.size >= depth) drainOne()
        inFlight.addLast(Triple(file.writeAsync(chunk.data, chunk.offset, 0, chunk.length), chunk, onDone))
    }

    override fun finish() {
        while (inFlight.isNotEmpty()) drainOne()
    }

    override fun close() {
        inFlight.clear()
        file.closeSilently()
    }
}
