package app.pyxis.files.media

import androidx.exifinterface.media.ExifInterface
import app.pyxis.files.Graph
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import app.pyxis.files.transfer.SafeWrite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Turns JPEG photos without touching the picture data: only the orientation note (EXIF) changes, so
 * nothing is compressed again.
 */
object PhotoRotation {
    fun supports(item: FileItem) = !item.isDirectory && item.extension in setOf("jpg", "jpeg")

    fun rotate(file: File, degrees: Int) {
        val modified = file.lastModified()
        val exif = ExifInterface(file.path)
        // A missing orientation means "normal"; rotate() ignores photos without one.
        if (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) == ExifInterface.ORIENTATION_UNDEFINED) exif.resetOrientation()
        exif.rotate(degrees)
        exif.saveAttributes()
        if (modified > 0) file.setLastModified(modified)
    }

    /** Rotates a photo on the device or on a network share and returns it with its new size. */
    suspend fun rotate(item: FileItem, degrees: Int): FileItem = withContext(Dispatchers.IO) {
        val source = Graph.source(item.location)
        // Work on a copy, so an interrupted write can never damage the original.
        val tmp = File.createTempFile("rotate", ".jpg", Graph.app.cacheDir)
        try {
            source.openInputStream(item.location.path).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            rotate(tmp, degrees)
            SafeWrite.write(item.location, tmp, item.lastModified)
        } finally {
            tmp.delete()
        }
        if (item.location.sourceId == Location.LOCAL) {
            android.media.MediaScannerConnection.scanFile(Graph.app, arrayOf(item.location.path), null, null)
        }
        source.stat(item.location.path) ?: item
    }
}
