package app.pyxis.files.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import app.pyxis.files.Graph
import app.pyxis.files.core.FileItem
import app.pyxis.files.ui.components.Thumbnails

/**
 * A photo that can be shown as a whole and, when zoomed in, in full resolution for the visible part.
 * All coordinates are those of the upright picture.
 */
class PhotoTiles private constructor(private val path: String?, private val bytes: ByteArray?) {
    private val exif: ExifInterface? = runCatching { if (path != null) ExifInterface(path) else ExifInterface(bytes!!.inputStream()) }.getOrNull()
    private val stored: Rect = BitmapFactory.Options().apply { inJustDecodeBounds = true }.let {
        if (path != null) BitmapFactory.decodeFile(path, it) else BitmapFactory.decodeByteArray(bytes, 0, bytes!!.size, it)
        Rect(0, 0, it.outWidth.coerceAtLeast(0), it.outHeight.coerceAtLeast(0))
    }

    /** From stored pixels to the upright picture. */
    private val toUpright = Matrix().apply {
        if (exif != null) {
            if (exif.isFlipped) postScale(-1f, 1f)
            postRotate(exif.rotationDegrees.toFloat())
        }
        val r = RectF(stored)
        mapRect(r)
        postTranslate(-r.left, -r.top)
    }
    private val turned = (exif?.rotationDegrees ?: 0) % 180 != 0
    val width: Int = if (turned) stored.height() else stored.width()
    val height: Int = if (turned) stored.width() else stored.height()

    @Suppress("DEPRECATION")
    private val decoder: BitmapRegionDecoder? by lazy {
        runCatching {
            if (path != null) BitmapRegionDecoder.newInstance(path, false) else BitmapRegionDecoder.newInstance(bytes!!, 0, bytes.size, false)
        }.getOrNull()
    }

    fun overview(target: Int): Bitmap? = if (path != null) Thumbnails.decodeFile(path, target) else Thumbnails.decodeBytes(bytes!!, target)

    /** The part [area] of the picture, at least [pixelsPerPixel] sharp. Null if the format can't be read in parts. */
    fun region(area: Rect, pixelsPerPixel: Float): Bitmap? {
        val raw = storedArea(area) ?: return null
        var sample = 1
        while (1f / (sample * 2) >= pixelsPerPixel) sample *= 2
        val part = runCatching { decoder?.decodeRegion(raw, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull() ?: return null
        return exif?.let { Thumbnails.upright(part, it) } ?: part
    }

    /** Where [area] of the upright picture lies in the file. */
    internal fun storedArea(area: Rect): Rect? {
        val inverse = Matrix().also { toUpright.invert(it) }
        val r = RectF(area)
        inverse.mapRect(r)
        return Rect().also { r.round(it) }.takeIf { it.intersect(stored) && !it.isEmpty }
    }

    companion object {
        fun open(item: FileItem): PhotoTiles =
            if (item.location.isSmb) PhotoTiles(null, Graph.source(item.location).openInputStream(item.location.path).use { it.readBytes() })
            else PhotoTiles(item.location.path, null)

        internal fun of(bytes: ByteArray) = PhotoTiles(null, bytes)
    }
}
