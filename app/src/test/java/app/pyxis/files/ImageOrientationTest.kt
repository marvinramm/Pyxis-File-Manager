package app.pyxis.files

import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import app.pyxis.files.ui.components.Thumbnails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Cameras store photos unrotated plus an EXIF orientation, which has to be applied when showing them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ImageOrientationTest {

    // Corners of the stored picture: top left, top right, bottom left, bottom right.
    private val stored = "RGBW"

    /** Corners as they have to appear on screen for each EXIF orientation. */
    private val expected = mapOf(
        ExifInterface.ORIENTATION_UNDEFINED to "RGBW",
        ExifInterface.ORIENTATION_NORMAL to "RGBW",
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL to "GRWB",
        ExifInterface.ORIENTATION_ROTATE_180 to "WBGR",
        ExifInterface.ORIENTATION_FLIP_VERTICAL to "BWRG",
        ExifInterface.ORIENTATION_TRANSPOSE to "RBGW",
        ExifInterface.ORIENTATION_ROTATE_90 to "BRWG",
        ExifInterface.ORIENTATION_TRANSVERSE to "WGBR",
        ExifInterface.ORIENTATION_ROTATE_270 to "GWRB",
    )

    private val colors = mapOf('R' to Color.RED, 'G' to Color.GREEN, 'B' to Color.BLUE, 'W' to Color.WHITE)

    private fun photo(orientation: Int): File {
        val w = 400
        val h = 200
        val pixels = IntArray(w * h) { i ->
            val right = i % w >= w / 2
            val bottom = i / w >= h / 2
            colors.getValue(stored[(if (bottom) 2 else 0) + (if (right) 1 else 0)])
        }
        val file = File.createTempFile("pyxis", ".jpg").apply { deleteOnExit() }
        file.outputStream().use { Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 95, it) }
        if (orientation != ExifInterface.ORIENTATION_UNDEFINED) ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return file
    }

    private fun corners(bitmap: Bitmap): String {
        fun name(x: Int, y: Int): Char {
            val c = bitmap.getPixel(x, y)
            return colors.minBy { (_, ref) ->
                kotlin.math.abs(Color.red(c) - Color.red(ref)) + kotlin.math.abs(Color.green(c) - Color.green(ref)) +
                    kotlin.math.abs(Color.blue(c) - Color.blue(ref))
            }.key
        }
        val (l, r) = bitmap.width / 4 to bitmap.width * 3 / 4
        val (t, b) = bitmap.height / 4 to bitmap.height * 3 / 4
        return String(charArrayOf(name(l, t), name(r, t), name(l, b), name(r, b)))
    }

    private fun check(decode: (File) -> Bitmap?) {
        val shown = expected.keys.associateWith { corners(decode(photo(it))!!) }
        assertEquals(expected, shown)
        val portrait = decode(photo(ExifInterface.ORIENTATION_ROTATE_90))!!
        assertEquals(200 to 400, portrait.width to portrait.height)
    }

    @Test
    fun localPhotosAreShownUpright() = check { Thumbnails.decodeFile(it.path, 200) }

    @Test
    fun hugePhotosStayBelowTheDrawingLimit() {
        val file = File.createTempFile("pyxis", ".jpg").apply { deleteOnExit() }
        file.outputStream().use { Bitmap.createBitmap(5400, 5400, Bitmap.Config.RGB_565).compress(Bitmap.CompressFormat.JPEG, 80, it) }
        assertTrue(Thumbnails.decodeFile(file.path, 3000)!!.byteCount <= 100 * 1024 * 1024)
    }

    @Test
    fun networkPhotosAreShownUpright() = check { Thumbnails.decodeBytes(it.readBytes(), 200) }

    @Test
    fun zoomedPartsMatchTheWholePhoto() {
        for ((orientation, corners) in expected) {
            val file = photo(orientation)
            val tiles = app.pyxis.files.media.PhotoTiles.of(file.readBytes())
            val raw = android.graphics.BitmapFactory.decodeFile(file.path)
            val exif = ExifInterface(file.path)
            val whole = tiles.overview(4000)!!
            assertEquals(whole.width to whole.height, tiles.width to tiles.height)
            val (w, h) = tiles.width / 2 to tiles.height / 2
            val parts = listOf(0 to 0, w to 0, 0 to h, w to h).map { (x, y) ->
                // Robolectric's region decoder returns empty pictures, so the part is cut out of the whole one here.
                val area = tiles.storedArea(android.graphics.Rect(x, y, x + w, y + h))!!
                Thumbnails.upright(Bitmap.createBitmap(raw, area.left, area.top, area.width(), area.height()), exif)
            }
            assertEquals(w to h, parts[0].width to parts[0].height)
            assertEquals("orientation $orientation", corners, parts.map { corners(it)[0] }.joinToString(""))
        }
    }

    @Test
    fun rotatingFourTimesIsTheSamePhoto() {
        val file = photo(ExifInterface.ORIENTATION_UNDEFINED)
        val stored = android.graphics.BitmapFactory.decodeFile(file.path)
        val seen = (1..4).map {
            app.pyxis.files.media.PhotoRotation.rotate(file, 90)
            corners(Thumbnails.decodeFile(file.path, 200)!!)
        }
        assertEquals(listOf("BRWG", "WBGR", "GWRB", "RGBW"), seen)
        // The picture data itself was never touched.
        assertTrue(stored.sameAs(android.graphics.BitmapFactory.decodeFile(file.path)))
    }
}
