package app.pyxis.files

import app.pyxis.files.core.LocalSource
import app.pyxis.files.core.pump
import app.pyxis.files.smb.SmbPool
import app.pyxis.files.smb.SmbServer
import app.pyxis.files.smb.SmbSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

/**
 * Runs against a real SMB server when PYXIS_SMB_HOST is set (user pyxis / secret123, share "media").
 * Skipped otherwise, e.g. in CI.
 */
class SmbIntegrationTest {
    private val host = System.getenv("PYXIS_SMB_HOST")
    private val server = SmbServer(id = "it", name = "it", host = host ?: "", username = "pyxis", password = "secret123")
    private val pool = SmbPool { if (it == server.id) server else null }
    private val smb = SmbSource(pool, server.id)
    private val local = LocalSource()

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes())

    @Test
    fun sharesAndRoundTrip() = runBlocking {
        assumeTrue(host != null)
        val shares = smb.list("/").map { it.name }
        println("Shares: $shares")
        assertTrue("media" in shares)

        smb.mkdir("/media/pyxis-it/sub/deep")
        val src = File.createTempFile("pyxis", ".bin").apply { writeBytes(Random(7).nextBytes(48 shl 20)) }
        for (depth in listOf(1, 4, 8)) {
            var t = System.nanoTime()
            local.openReader(src.path, 2 shl 20, depth).use { r ->
                smb.openWriter("/media/pyxis-it/sub/up.bin", r.size, 2 shl 20, depth).use { w -> pump(r, w, { true }) {} }
            }
            val up = (System.nanoTime() - t) / 1e9
            val back = File.createTempFile("pyxis", ".back")
            t = System.nanoTime()
            smb.openReader("/media/pyxis-it/sub/up.bin", 2 shl 20, depth).use { r ->
                local.openWriter(back.path, r.size, 2 shl 20, depth).use { w -> pump(r, w, { true }) {} }
            }
            val down = (System.nanoTime() - t) / 1e9
            println("depth=$depth upload %.0f MB/s, download %.0f MB/s".format(48 / up, 48 / down))
            assertArrayEquals(sha(src), sha(back))
            back.delete()
        }

        // Odd sizes and empty files
        for (size in listOf(0, 1, 65_537, (2 shl 20) + 3)) {
            val f = File.createTempFile("odd", ".bin").apply { writeBytes(Random(size).nextBytes(size)) }
            local.openReader(f.path, 1 shl 20, 4).use { r -> smb.openWriter("/media/pyxis-it/odd.bin", r.size, 1 shl 20, 4).use { w -> pump(r, w, { true }) {} } }
            val back = File.createTempFile("odd", ".back")
            smb.openReader("/media/pyxis-it/odd.bin", 1 shl 20, 4).use { r -> local.openWriter(back.path, r.size, 1 shl 20, 4).use { w -> pump(r, w, { true }) {} } }
            assertEquals(size.toLong(), back.length())
            assertArrayEquals(f.readBytes(), back.readBytes())
        }

        // Server-side copy, rename, move, stat, list, delete
        assertTrue(smb.serverSideCopy("/media/pyxis-it/sub/up.bin", "/media/pyxis-it/copy.bin"))
        assertEquals(48L shl 20, smb.stat("/media/pyxis-it/copy.bin")!!.size)
        smb.rename("/media/pyxis-it/copy.bin", "renamed.bin")
        assertTrue(smb.move("/media/pyxis-it/renamed.bin", "/media/pyxis-it/sub/deep/moved.bin"))
        assertEquals(listOf("moved.bin"), smb.list("/media/pyxis-it/sub/deep").map { it.name })
        smb.openInputStream("/media/pyxis-it/sub/deep/moved.bin").use { assertEquals(4096, it.readNBytes(4096).size) }

        // Continue a partial upload and download, replace a file, read at any position
        val bytes = src.readBytes()
        local.openReader(src.path, 1 shl 20, 4).use { r ->
            smb.openWriter("/media/pyxis-it/part", 0, 1 shl 20, 4).use { w -> repeat(20) { w.write(r.read()!!) {} }; w.finish() }
        }
        assertEquals(20L shl 20, smb.stat("/media/pyxis-it/part")!!.size)
        local.openReader(src.path, 1 shl 20, 4, 16L shl 20).use { r ->
            smb.openWriter("/media/pyxis-it/part", 0, 1 shl 20, 4, 16L shl 20).use { w -> pump(r, w, { true }) {} }
        }
        val part = File.createTempFile("part", ".back").apply { writeBytes(bytes.copyOf(5 shl 20)) }
        smb.openReader("/media/pyxis-it/part", 1 shl 20, 4, 5L shl 20).use { r -> local.openWriter(part.path, 0, 1 shl 20, 4, 5L shl 20).use { w -> pump(r, w, { true }) {} } }
        assertArrayEquals(sha(src), sha(part))
        smb.replace("/media/pyxis-it/part", "/media/pyxis-it/sub/deep/moved.bin")
        assertEquals(null, smb.stat("/media/pyxis-it/part"))
        smb.openRandom("/media/pyxis-it/sub/deep/moved.bin").use { r ->
            val buf = ByteArray(1000)
            assertEquals(1000, r.read(33_333_333, buf, 0, 1000))
            assertArrayEquals(bytes.copyOfRange(33_333_333, 33_334_333), buf)
            pool.closeAll() // the connection is lost in between
            assertEquals(1000, r.read(7, buf, 0, 1000))
            assertArrayEquals(bytes.copyOfRange(7, 1007), buf)
            assertEquals(-1, r.read(r.size, buf, 0, 1000))
        }
        smb.delete("/media/pyxis-it")
        assertEquals(null, smb.stat("/media/pyxis-it"))
        src.delete()
        pool.closeAll()
    }

    @Test
    fun guestShare() = runBlocking {
        assumeTrue(host != null)
        val guest = SmbServer(id = "g", name = "g", host = host!!, guest = true)
        val p = SmbPool { guest }
        val names = SmbSource(p, "g").list("/public").map { it.name }
        assertTrue("data" in names)
        p.closeAll()
    }
}
