package app.pyxis.files

import androidx.test.core.app.ApplicationProvider
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.LocalSource
import app.pyxis.files.core.Location
import app.pyxis.files.transfer.ConflictPolicy
import app.pyxis.files.transfer.CopyPlan
import app.pyxis.files.transfer.JobState
import app.pyxis.files.transfer.Planned
import app.pyxis.files.transfer.ResumeStore
import app.pyxis.files.transfer.TransferJob
import app.pyxis.files.transfer.TransferManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

/** Copies that stop halfway must continue and end up identical. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ResumeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<PyxisApp>()

    private fun item(f: File) = FileItem(Location.local(f.path), f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
    private fun finish(job: TransferJob) = runBlocking { withTimeout(60_000) { job.progress.first { !it.isActive } } }

    @Test
    fun continuesAfterTheAppWasKilled() {
        val a = tmp.newFile("big.bin").apply { writeBytes(Random(1).nextBytes(20 shl 20)) }
        val b = tmp.newFile("done.txt").apply { writeText("done") }
        val dest = Location.local(tmp.newFolder("dest").path)
        val window = 1 shl 20
        val plan = CopyPlan(
            move = true, items = listOf(item(a), item(b)), destination = dest, dirs = emptyList(), deleteAfter = listOf(item(a), item(b)), renamed = 0,
            files = listOf(Planned(item(a), dest.child(a.name)), Planned(item(b), dest.child(b.name))), chunk = window, depth = 1,
        )
        val store = ResumeStore(File(context.filesDir, "transfers"))
        store.save(plan)
        store.markDone(plan, 1)
        // What is left after a kill: the finished small file and a partial one whose last block is damaged.
        File(dest.path, "done.txt").writeText("done")
        val original = a.readBytes()
        File(CopyPlan.partOf(dest.child(a.name)).path).writeBytes(original.copyOf(12 shl 20).also { it.fill(0, (11 shl 20) + 5, 12 shl 20) })

        val manager = TransferManager(context)
        val job = manager.jobs.value.single()
        assertEquals(JobState.FAILED, job.progress.value.state)
        assertTrue(job.canContinue)
        val next = manager.continueJob(job.id)!!
        assertEquals(JobState.DONE, finish(next).state)
        assertArrayEquals(original, File(dest.path, "big.bin").readBytes())
        assertEquals(setOf("big.bin", "done.txt"), File(dest.path).list()!!.toSet())
        assertFalse(a.exists())
        assertFalse(b.exists())
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun startsOverWhenTheSourceChanged() {
        val a = tmp.newFile("big.bin").apply { writeBytes(Random(2).nextBytes(10 shl 20)) }
        val dest = Location.local(tmp.newFolder("dest").path)
        val stale = item(a).copy(lastModified = 5)
        val plan = CopyPlan(
            move = false, items = listOf(stale), destination = dest, dirs = emptyList(), deleteAfter = emptyList(), renamed = 0,
            files = listOf(Planned(stale, dest.child(a.name))), chunk = 1 shl 20, depth = 1,
        )
        ResumeStore(File(context.filesDir, "transfers")).save(plan)
        File(CopyPlan.partOf(dest.child(a.name)).path).writeBytes(ByteArray(8 shl 20))
        val manager = TransferManager(context)
        assertEquals(JobState.DONE, finish(manager.continueJob(manager.jobs.value.single().id)!!).state)
        assertArrayEquals(a.readBytes(), File(dest.path, "big.bin").readBytes())
    }

    @Test
    fun startingAgainReplacesTheInterruptedCopy() {
        val a = tmp.newFile("big.bin").apply { writeBytes(Random(5).nextBytes(9 shl 20)) }
        val dest = Location.local(tmp.newFolder("dest").path)
        val plan = CopyPlan(
            move = false, items = listOf(item(a)), destination = dest, dirs = emptyList(), deleteAfter = emptyList(), renamed = 0,
            files = listOf(Planned(item(a), dest.child(a.name))), chunk = 1 shl 20, depth = 1,
        )
        ResumeStore(File(context.filesDir, "transfers")).save(plan)
        val manager = TransferManager(context)
        val job = manager.copy(listOf(item(a)), dest, false, ConflictPolicy.KEEP_BOTH)
        assertEquals(JobState.DONE, finish(job).state)
        assertEquals(listOf(job), manager.jobs.value)
        assertArrayEquals(a.readBytes(), File(dest.path, "big.bin").readBytes())
    }

    @Test
    fun copiesAndVerifies() {
        Graph.settings.update { it.copy(verifyCopies = true) }
        val dir = tmp.newFolder("src")
        File(dir, "sub").mkdir()
        File(dir, "sub/big.bin").writeBytes(Random(3).nextBytes(9 shl 20))
        File(dir, "small.txt").writeText("x")
        val dest = tmp.newFolder("dest")
        val job = TransferManager(context).copy(listOf(item(dir)), Location.local(dest.path), false, ConflictPolicy.KEEP_BOTH)
        assertEquals(null, finish(job).error)
        assertArrayEquals(File(dir, "sub/big.bin").readBytes(), File(dest, "src/sub/big.bin").readBytes())
        assertEquals(listOf("big.bin"), File(dest, "src/sub").list()!!.toList())
        assertFalse(job.canContinue)
    }

    @Test
    fun writerContinuesInsteadOfTruncating() {
        val data = Random(4).nextBytes(3_000_000)
        val from = tmp.newFile("a").apply { writeBytes(data) }
        val to = tmp.newFile("b").apply { writeBytes(data.copyOf(1_500_000)) }
        val local = LocalSource()
        local.openReader(from.path, 65_536, 2, 1_000_000).use { r -> local.openWriter(to.path, 0, 65_536, 2, 1_000_000).use { w -> app.pyxis.files.core.pump(r, w, { true }) {} } }
        assertArrayEquals(data, to.readBytes())
        assertEquals(0, CopyPlan.resumeOffset(500, 1000, 600))
        assertEquals(0, CopyPlan.resumeOffset(2000, 1000, 100))
        assertEquals(900, CopyPlan.resumeOffset(1000, 1000, 100))
    }

    @Test
    fun renamesInAChain() {
        val dir = tmp.newFolder("r")
        listOf("1.txt", "2.txt", "3.txt").forEach { File(dir, it).writeText(it) }
        val files = listOf("1.txt", "2.txt", "3.txt").map { item(File(dir, it)) }
        Graph.settings.toggleFavorite(files[0].location)
        val entries = app.pyxis.files.core.BatchRename.preview(files, app.pyxis.files.core.RenameRule.Number("", 2, 1), files.map { it.name }.toSet())
        assertEquals(null, finish(TransferManager(context).renameAll(entries)).error)
        assertEquals(mapOf("2.txt" to "1.txt", "3.txt" to "2.txt", "4.txt" to "3.txt"), dir.listFiles()!!.associate { it.name to it.readText() })
        assertTrue(Location.local(File(dir, "2.txt").path).encode() in Graph.settings.value.favorites)
    }
}
