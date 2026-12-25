package app.pyxis.files.core

import java.io.Closeable
import java.io.InputStream

/** A block of file data travelling through the transfer pipeline. */
class Chunk(val data: ByteArray, var length: Int = 0, var offset: Long = 0)

/** Reads a file front to back in chunks. Implementations may prefetch (pipeline) internally. */
interface ChunkReader : Closeable {
    val size: Long

    /** Next chunk in file order or null at the end. */
    fun read(): Chunk?

    /** Hands a chunk back once its data was consumed, so its buffer can be reused. */
    fun recycle(chunk: Chunk) {}
}

/** Writes chunks in order. Implementations may write asynchronously and call [onDone] later. */
interface ChunkWriter : Closeable {
    fun write(chunk: Chunk, onDone: (Chunk) -> Unit)

    /** Waits until every chunk has been written. */
    fun finish()
}

/** Reads any part of a file, e.g. for archives, media playback and zooming into photos. Not thread safe. */
interface RandomReader : Closeable {
    val size: Long

    /** Reads up to [length] bytes at [position] into [buffer]; returns the number read or -1 at the end. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

interface FileSource {
    val id: String

    suspend fun list(path: String): List<FileItem>
    suspend fun stat(path: String): FileItem?
    suspend fun mkdir(path: String)
    suspend fun delete(path: String)
    suspend fun rename(path: String, newName: String): String

    /** Moves within this source. Returns false if not possible (then copy + delete is used). */
    suspend fun move(from: String, to: String): Boolean

    /** Moves within this source and overwrites an existing file at [to]. */
    suspend fun replace(from: String, to: String)

    fun openReader(path: String, chunkSize: Int, depth: Int, start: Long = 0): ChunkReader

    /** With [resumeAt] > 0 an existing file is continued at that position instead of starting over. */
    fun openWriter(path: String, expectedSize: Long, chunkSize: Int, depth: Int, resumeAt: Long = 0): ChunkWriter
    fun openRandom(path: String): RandomReader
    fun openInputStream(path: String): InputStream

    /** Free/total bytes, or null if unknown. */
    suspend fun space(path: String): Pair<Long, Long>? = null
}

class FileOperationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Moves all data from [reader] to [writer]; both may pipeline internally. */
fun pump(reader: ChunkReader, writer: ChunkWriter, isActive: () -> Boolean, onBytes: (Long) -> Unit) {
    while (true) {
        if (!isActive()) throw kotlinx.coroutines.CancellationException()
        val c = reader.read() ?: break
        val n = c.length
        writer.write(c) { reader.recycle(it) }
        onBytes(n.toLong())
    }
    writer.finish()
}
