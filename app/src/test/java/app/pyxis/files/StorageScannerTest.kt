package app.pyxis.files

import app.pyxis.files.core.Bucket
import app.pyxis.files.core.StorageScanner
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class StorageScannerTest {
    @Test
    fun sizesBucketsAndDuplicates() {
        val root = Files.createTempDirectory("scan").toFile()
        val a = File(root, "Pictures/Trip").apply { mkdirs() }
        val b = File(root, "Download").apply { mkdirs() }
        val photo = Random(1).nextBytes(2 shl 20)
        File(a, "IMG_1.jpg").writeBytes(photo)
        File(b, "IMG_1 copy.jpg").writeBytes(photo)                       // exact duplicate
        File(b, "other.jpg").writeBytes(Random(2).nextBytes(2 shl 20))    // same size, different content
        File(b, "movie.mp4").writeBytes(ByteArray(3 shl 20))
        File(root, "notes.txt").writeText("hello")
        File(root, "DCIM/.thumbnails").apply { mkdirs() }.let { File(it, "t1.jpg").writeBytes(ByteArray(1000)) }
        File(root, "data.bin").writeBytes(ByteArray(700))
        File(root, "db.sqlite").writeBytes(ByteArray(300))

        val r = StorageScanner.scan(root.path, { false }) { _, _ -> }
        assertEquals(8, r.fileCount)
        assertEquals((2L shl 20) * 3 + (3L shl 20) + 5 + 2000, r.scannedBytes)
        assertEquals(1000L, r.buckets[Bucket.HIDDEN])
        assertEquals(listOf("DCIM/.thumbnails" to 1000L), r.hiddenFolders)
        assertEquals(listOf("bin" to 700L, "sqlite" to 300L), r.otherByExtension)
        assertEquals((2L shl 20) * 3, r.buckets[Bucket.IMAGES])
        assertEquals(3L shl 20, r.buckets[Bucket.VIDEOS])
        val download = r.root.children.single { it.name == "Download" }
        assertEquals((2L shl 20) * 2 + (3L shl 20), download.size)
        assertEquals("movie.mp4", r.largestFiles.first().name)

        val dups = StorageScanner.findDuplicates(r, { false }) {}
        assertEquals(1, dups.size)
        assertEquals(setOf("IMG_1.jpg", "IMG_1 copy.jpg"), dups[0].files.map { it.name }.toSet())
        assertEquals(2L shl 20, dups[0].reclaimable)
        root.deleteRecursively()
    }
}
