package app.pyxis.files

import app.pyxis.files.media.MetaGroup
import app.pyxis.files.media.MetadataCleaner
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

class MetadataCleanerTest {

    private fun box(type: String, vararg children: ByteArray): ByteArray {
        val body = children.fold(ByteArray(0)) { acc, c -> acc + c }
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeInt(8 + body.size)
            write(type.toByteArray(Charsets.ISO_8859_1))
            write(body)
        }
        return out.toByteArray()
    }

    private fun int(v: Int) = ByteArrayOutputStream().also { DataOutputStream(it).writeInt(v) }.toByteArray()

    private fun indexBox(index: Int, vararg children: ByteArray): ByteArray {
        val body = children.fold(ByteArray(0)) { acc, c -> acc + c }
        return int(8 + body.size) + int(index) + body
    }

    private fun key(name: String) = int(8 + name.length) + "mdta".toByteArray() + name.toByteArray()

    /** A minimal MP4 like phones write: Android ©xyz in udta plus Apple-style keys/ilst in moov/meta. */
    private fun sampleMp4(): ByteArray {
        val ftyp = box("ftyp", "isom".toByteArray(), int(0x200))
        val xyz = box("©xyz", byteArrayOf(0, 18, 0x15, 0xC7.toByte()), "+52.5200+013.4050/".toByteArray())
        val udta = box("udta", xyz)
        val hdlr = box("hdlr", ByteArray(8), "mdta".toByteArray(), ByteArray(13))
        val keys = box("keys", int(0), int(2), key("com.apple.quicktime.location.ISO6709"), key("com.apple.quicktime.make"))
        val ilst = box(
            "ilst",
            indexBox(1, box("data", int(1), int(0), "+52.5200+013.4050/".toByteArray())),
            indexBox(2, box("data", int(1), int(0), "Apple".toByteArray())),
        )
        val meta = box("meta", hdlr, keys, ilst)
        val moov = box("moov", box("mvhd", ByteArray(100)), udta, meta)
        val mdat = box("mdat", ByteArray(64) { it.toByte() })
        return ftyp + moov + mdat
    }

    @Test
    fun removesLocationFromMp4InPlace() {
        val file = File.createTempFile("pyxis", ".mp4").apply { deleteOnExit() }
        val original = sampleMp4()
        file.writeBytes(original)

        assertEquals(setOf(MetaGroup.LOCATION, MetaGroup.DEVICE), MetadataCleaner.scan(file))
        assertEquals(setOf(MetaGroup.LOCATION), MetadataCleaner.clean(file, setOf(MetaGroup.LOCATION)))
        assertEquals(setOf(MetaGroup.DEVICE), MetadataCleaner.scan(file))

        val cleaned = file.readBytes()
        assertEquals(original.size, cleaned.size)
        // The media data itself is untouched.
        assertArrayEquals(original.copyOfRange(original.size - 64, original.size), cleaned.copyOfRange(cleaned.size - 64, cleaned.size))

        assertEquals(setOf(MetaGroup.DEVICE), MetadataCleaner.clean(file, setOf(MetaGroup.DEVICE, MetaGroup.LOCATION)))
        assertEquals(emptySet<MetaGroup>(), MetadataCleaner.scan(file))
    }

    @Test
    fun ignoresUnsupportedFiles() {
        val file = File.createTempFile("pyxis", ".txt").apply { deleteOnExit(); writeText("hello") }
        assertEquals(emptySet<MetaGroup>(), MetadataCleaner.scan(file))
        assertEquals(false, MetadataCleaner.supports("notes.txt"))
        assertEquals(true, MetadataCleaner.supports("IMG_0001.JPG"))
    }
}
