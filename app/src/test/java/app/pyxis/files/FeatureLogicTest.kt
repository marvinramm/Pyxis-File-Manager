package app.pyxis.files

import app.pyxis.files.archive.ArchiveItem
import app.pyxis.files.archive.ArchivePaths
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import app.pyxis.files.core.TextDocument
import app.pyxis.files.player.PlayQueue
import app.pyxis.files.smb.WakeOnLan
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class FeatureLogicTest {

    @Test
    fun textSurvivesARoundTrip() {
        val samples = listOf(
            "Grüße\nZeile 2".toByteArray(), "a\r\nb\r\n".toByteArray(), "Grüße €".toByteArray(charset("windows-1252")),
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "BOM".toByteArray(),
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "ü16\r\n".toByteArray(Charsets.UTF_16LE), ByteArray(0),
        )
        for (bytes in samples) {
            val doc = TextDocument.decode(bytes)!!
            assertFalse(doc.text.contains("\r\n"))
            assertArrayEquals(bytes, doc.encode(doc.text))
        }
    }

    @Test
    fun textKnowsItsLimits() {
        assertNull(TextDocument.decode(byteArrayOf(1, 0, 2)))
        val old = TextDocument.decode("Grüße".toByteArray(charset("windows-1252")))!!
        assertNull(old.encode("日本"))
        assertArrayEquals("日本".toByteArray(), old.asUtf8().encode("日本"))
    }

    @Test
    fun archiveNamesAreSafe() {
        assertNull(ArchivePaths.clean("../../etc/passwd"))
        assertNull(ArchivePaths.clean("a/../../b"))
        assertNull(ArchivePaths.clean("..\\..\\b"))
        assertEquals("etc/passwd", ArchivePaths.clean("/etc/passwd"))
        assertEquals("a/b.txt", ArchivePaths.clean("./a\\b.txt"))
        assertEquals("ä.txt", ArchivePaths.decodeName("ä.txt".toByteArray()))
        assertEquals("ä.txt", ArchivePaths.decodeName(byteArrayOf(0x84.toByte()) + ".txt".toByteArray()))
        assertEquals("backup", ArchivePaths.baseName("backup.tar.gz"))
        assertTrue(ArchivePaths.isSingleFile("notes.txt.gz"))
        assertFalse(ArchivePaths.isSingleFile("backup.tar.gz"))
    }

    @Test
    fun archiveFoldersAppearWithoutOwnEntries() {
        val all = listOf("b/c/2.txt", "b/1.txt", "a10.txt", "a9.txt").map { ArchiveItem(it, false, 1, 0, false) }
        assertEquals(listOf("b", "a9.txt", "a10.txt"), ArchivePaths.children(all, "").map { it.path })
        assertEquals(listOf("b/c", "b/1.txt"), ArchivePaths.children(all, "b").map { it.path })
        assertTrue(ArchivePaths.isSelected("b/c/2.txt", setOf("b")))
        assertFalse(ArchivePaths.isSelected("bc/2.txt", setOf("b")))
    }

    @Test
    fun wakeOnLan() {
        val mac = WakeOnLan.parseMac("aa-bb-cc-dd-ee-0f")!!
        assertEquals("AA:BB:CC:DD:EE:0F", WakeOnLan.format(mac))
        assertArrayEquals(mac, WakeOnLan.parseMac("AABB.CCDD.EE0F"))
        assertNull(WakeOnLan.parseMac("AA:BB:CC:DD:EE"))
        assertNull(WakeOnLan.parseMac("GG:BB:CC:DD:EE:FF"))
        val packet = WakeOnLan.packet(mac)
        assertEquals(102, packet.size)
        assertTrue(packet.take(6).all { it == 0xFF.toByte() })
        assertArrayEquals(mac, packet.copyOfRange(96, 102))
        assertEquals("10.0.3.255", WakeOnLan.broadcast(InetAddress.getByName("10.0.1.7") as Inet4Address, 22)!!.hostAddress)
    }

    @Test
    fun subtitlesNextToTheFilm() {
        fun f(n: String) = FileItem(Location.local("/v/$n"), n, false, 1, 0)
        val found = PlayQueue.subtitlesFor(f("Film.mkv"), listOf("Film.srt", "Film.de.srt", "Film 2.srt", "Film.nfo", "Film.forced.srt").map(::f))
        assertEquals(listOf("Film.srt" to null, "Film.de.srt" to "de", "Film.forced.srt" to null), found.map { it.first.name to it.second })
    }
}
