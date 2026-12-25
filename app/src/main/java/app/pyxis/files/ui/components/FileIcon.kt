package app.pyxis.files.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.exifinterface.media.ExifInterface
import app.pyxis.files.Graph
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import app.pyxis.files.ui.theme.TypeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File

fun FileType.icon(isShare: Boolean = false): ImageVector = when (this) {
    FileType.FOLDER -> if (isShare) Icons.Rounded.FolderShared else Icons.Rounded.Folder
    FileType.IMAGE -> Icons.Rounded.Image
    FileType.VIDEO -> Icons.Rounded.Movie
    FileType.AUDIO -> Icons.Rounded.Audiotrack
    FileType.DOCUMENT -> Icons.Rounded.Description
    FileType.PDF -> Icons.Rounded.PictureAsPdf
    FileType.SPREADSHEET -> Icons.Rounded.TableChart
    FileType.PRESENTATION -> Icons.Rounded.Slideshow
    FileType.TEXT -> Icons.AutoMirrored.Rounded.Article
    FileType.CODE -> Icons.Rounded.Code
    FileType.ARCHIVE -> Icons.Rounded.FolderZip
    FileType.APK -> Icons.Rounded.Android
    FileType.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

fun FileType.color(): Color = when (this) {
    FileType.FOLDER -> TypeColors.folder
    FileType.IMAGE -> TypeColors.image
    FileType.VIDEO -> TypeColors.video
    FileType.AUDIO -> TypeColors.audio
    FileType.DOCUMENT -> TypeColors.doc
    FileType.PDF -> TypeColors.pdf
    FileType.SPREADSHEET -> TypeColors.sheet
    FileType.PRESENTATION -> TypeColors.slides
    FileType.TEXT -> TypeColors.text
    FileType.CODE -> TypeColors.code
    FileType.ARCHIVE -> TypeColors.archive
    FileType.APK -> TypeColors.apk
    FileType.OTHER -> TypeColors.other
}

/** Tinted rounded tile with the file-type icon, replaced by a thumbnail when one is available. */
@Composable
fun FileIcon(item: FileItem, size: Dp, modifier: Modifier = Modifier, thumbnails: Boolean = true) {
    val type = item.type
    val tint = type.color()
    val shape = MaterialTheme.shapes.small
    val thumbItem = item.cover ?: item
    val thumb by produceThumbnail(thumbItem, enabled = thumbnails)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = thumb
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (thumbItem.type == FileType.APK) ContentScale.Fit else ContentScale.Crop)
            if (item.cover != null) {
                Icon(
                    Icons.Rounded.Folder, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(size * 0.06f).size(size * 0.3f)
                        .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.RoundedCornerShape(size * 0.08f))
                        .padding(size * 0.04f),
                )
            } else if (type == FileType.VIDEO) {
                Icon(
                    Icons.Rounded.PlayCircle, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(size * 0.4f)
                )
            }
        } else {
            Icon(type.icon(item.isShare), null, tint = tint, modifier = Modifier.padding(size * 0.2f).fillMaxSize())
        }
    }
}

@Composable
private fun produceThumbnail(item: FileItem, enabled: Boolean): androidx.compose.runtime.State<Bitmap?> {
    val state = remember(item.location, item.lastModified) { mutableStateOf(Thumbnails.cached(item)) }
    LaunchedEffect(item.location, item.lastModified, enabled) {
        if (state.value == null && enabled && Thumbnails.supports(item)) state.value = Thumbnails.load(Graph.app, item)
    }
    return state
}

/** Small in-memory thumbnail cache with a bounded number of decoder threads. */
object Thumbnails {
    private const val PX = 192

    /** Android refuses to draw bitmaps over 100 MB (4 bytes per pixel) and crashes the app, e.g. with 50 MP photos. */
    private const val MAX_PIXELS = 25_000_000L

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val decoder = Dispatchers.IO.limitedParallelism(4)

    private fun key(item: FileItem) = item.location.encode() + "@" + item.lastModified

    fun cached(item: FileItem): Bitmap? = cache.get(key(item))

    /** Drops the thumbnail of a picture that was changed. */
    fun forget(item: FileItem) {
        cache.remove(key(item))
    }

    /** Pre-fills the cache (used for rendering screenshots). */
    internal fun prime(item: FileItem, bitmap: Bitmap) {
        cache.put(key(item), bitmap)
    }

    fun supports(item: FileItem): Boolean {
        val t = item.type
        if (item.location.isSmb) return t == FileType.IMAGE && item.size in 1..(20L shl 20) && Graph.settings.value.smbThumbnails
        return t == FileType.IMAGE || t == FileType.VIDEO || t == FileType.APK || t == FileType.AUDIO
    }

    suspend fun load(context: Context, item: FileItem): Bitmap? = withContext(decoder) {
        val bmp = runCatching {
            if (item.location.isSmb) decodeStream(item) else decodeLocal(context, item)
        }.getOrNull()
        if (bmp != null) cache.put(key(item), bmp)
        bmp
    }

    private fun decodeStream(item: FileItem): Bitmap? {
        val bytes = Graph.source(item.location).openInputStream(item.location.path).use { it.readBytes() }
        return decodeBytes(bytes, PX)
    }

    fun decodeBytes(bytes: ByteArray, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample(bounds.outWidth, bounds.outHeight, target) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.let { upright(it) { ExifInterface(bytes.inputStream()) } }
    }

    fun decodeFile(path: String, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample(bounds.outWidth, bounds.outHeight, target) }
        return BitmapFactory.decodeFile(path, opts)?.let { upright(it) { ExifInterface(path) } }
    }

    /** Applies the EXIF orientation, which [BitmapFactory] ignores: cameras store photos unrotated and only note how to turn them. */
    private fun upright(bitmap: Bitmap, readExif: () -> ExifInterface): Bitmap =
        runCatching(readExif).getOrNull()?.let { upright(bitmap, it) } ?: bitmap

    internal fun upright(bitmap: Bitmap, exif: ExifInterface): Bitmap {
        if (!exif.isFlipped && exif.rotationDegrees == 0) return bitmap
        val matrix = Matrix().apply {
            if (exif.isFlipped) postScale(-1f, 1f)
            postRotate(exif.rotationDegrees.toFloat())
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also { if (it !== bitmap) bitmap.recycle() }
    }

    private fun sample(w: Int, h: Int, target: Int): Int {
        var s = 1
        while (w / (s * 2) >= target && h / (s * 2) >= target) s *= 2
        while ((w / s).toLong() * (h / s) > MAX_PIXELS) s *= 2
        return s
    }

    private fun decodeLocal(context: Context, item: FileItem): Bitmap? {
        val path = item.location.path
        val file = File(path)
        return when (item.type) {
            FileType.IMAGE -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ThumbnailUtils.createImageThumbnail(file, Size(PX, PX), null) else decodeFile(path, PX)
            FileType.VIDEO -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ThumbnailUtils.createVideoThumbnail(file, Size(PX, PX), null)
            else MediaMetadataRetriever().run {
                try {
                    setDataSource(path); getFrameAtTime(1_000_000)
                } finally {
                    release()
                }
            }
            FileType.AUDIO -> MediaMetadataRetriever().run {
                try {
                    setDataSource(path); embeddedPicture?.let { decodeBytes(it, PX) }
                } finally {
                    release()
                }
            }
            FileType.APK -> {
                val pm = context.packageManager
                val info = pm.getPackageArchiveInfo(path, 0) ?: return null
                val app = info.applicationInfo ?: return null
                app.sourceDir = path
                app.publicSourceDir = path
                app.loadIcon(pm).toBitmap(PX, PX)
            }
            else -> null
        }
    }
}
