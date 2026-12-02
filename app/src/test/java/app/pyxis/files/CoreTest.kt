package app.pyxis.files

import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Format
import app.pyxis.files.core.Location
import app.pyxis.files.core.SortBy
import app.pyxis.files.core.SortOrder
import app.pyxis.files.core.naturalCompare
import app.pyxis.files.core.sortedWith
import app.pyxis.files.smb.ShareEnum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CoreTest {
    @Test
    fun naturalOrder() {
        val names = listOf("file10.txt", "file2.txt", "File1.txt", "a", "B")
        assertEquals(listOf("a", "B", "File1.txt", "file2.txt", "file10.txt"), names.sortedWith { a, b -> naturalCompare(a, b) })
    }

    @Test
    fun foldersFirstAndSizeSort() {
        fun f(n: String, dir: Boolean, size: Long) = FileItem(Location.local("/x/$n"), n, dir, size, 0)
        val items = listOf(f("big", false, 900), f("dir", true, 0), f("small", false, 10))
        val sorted = items.sortedWith(SortOrder(SortBy.SIZE, ascending = false))
        assertEquals(listOf("dir", "big", "small"), sorted.map { it.name })
    }

    @Test
    fun locations() {
        val l = Location.smb("abc", "/media/movies")
        assertEquals(Location.smb("abc", "/media"), l.parent)
        assertEquals(Location.smb("abc", "/"), l.parent!!.parent)
        assertNull(Location.smb("abc", "/").parent)
        assertEquals("/media/movies/x.mkv", l.child("x.mkv").path)
        assertTrue(l.child("a").isSameOrInside(l))
        assertEquals(l, Location.decode(l.encode()))
    }

    @Test
    fun formatting() {
        assertEquals("512 B", Format.size(512))
        assertEquals("1.5 KB", Format.size(1536))
        assertEquals("1:01:01", Format.duration(3661))
    }

    @Test
    fun shareEnumRoundTrip() {
        val bind = ShareEnum.buildBind(1)
        assertEquals(72, bind.size)
        assertEquals(11, bind[2].toInt()) // bind PDU
        val req = ShareEnum.buildShareEnumRequest(2, "nas")
        assertEquals(15, req[22].toInt()) // opnum NetrShareEnum

        // Synthetic NetrShareEnum level-1 response with two shares.
        val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(1).putInt(1).putInt(0x20000).putInt(2).putInt(0x20004).putInt(2)
        b.putInt(0x20008).putInt(0).putInt(0x2000c)
        b.putInt(0x20010).putInt(0x80000003.toInt()).putInt(0x20014)
        fun str(s: String) {
            val n = s.length + 1
            b.putInt(n).putInt(0).putInt(n); s.forEach { b.putChar(it) }; b.putChar('\u0000')
            while (b.position() % 4 != 0) b.put(0)
        }
        str("media"); str("Movies"); str("IPC$"); str("IPC Service")
        val shares = ShareEnum.parseShareEnumResponse(b.array().copyOf(b.position()))
        assertEquals(listOf("media", "IPC$"), shares.map { it.name })
        assertEquals("Movies", shares[0].remark)
        assertTrue(shares[0].isBrowsableDisk)
        assertTrue(!shares[1].isBrowsableDisk)
    }
}
