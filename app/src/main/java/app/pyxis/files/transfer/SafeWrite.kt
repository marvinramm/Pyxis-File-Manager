package app.pyxis.files.transfer

import app.pyxis.files.Graph
import app.pyxis.files.core.LocalSource
import app.pyxis.files.core.Location
import app.pyxis.files.core.pump
import app.pyxis.files.smb.SmbSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/** Replaces a file so that either the old or the new version exists completely, never half of one. */
object SafeWrite {
    suspend fun write(target: Location, content: File, lastModified: Long = 0) = withContext(Dispatchers.IO) {
        val source = Graph.source(target)
        val tmp = target.parent!!.child("." + target.name + ".pyxis-new")
        try {
            Graph.local.openReader(content.path, 1 shl 20, 4).use { reader ->
                source.openWriter(tmp.path, reader.size, 1 shl 20, 4).use { writer -> pump(reader, writer, { true }) {} }
            }
            source.replace(tmp.path, target.path)
        } catch (e: Throwable) {
            withContext(NonCancellable) { runCatching { source.delete(tmp.path) } }
            throw e
        }
        if (lastModified > 0) when (source) {
            is LocalSource -> File(target.path).setLastModified(lastModified)
            is SmbSource -> source.setLastModified(target.path, lastModified)
        }
        Unit
    }

    suspend fun write(target: Location, bytes: ByteArray) {
        val tmp = File.createTempFile("save", null, Graph.app.cacheDir)
        try {
            withContext(Dispatchers.IO) { tmp.writeBytes(bytes) }
            write(target, tmp)
        } finally {
            tmp.delete()
        }
    }
}
