package app.pyxis.files.transfer

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import androidx.core.content.ContextCompat
import app.pyxis.files.Graph
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileSource
import app.pyxis.files.core.LocalSource
import app.pyxis.files.core.Location
import app.pyxis.files.core.Trash
import app.pyxis.files.core.pump
import app.pyxis.files.smb.SmbSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

enum class JobKind { COPY, MOVE, DELETE, TRASH, COMPRESS, EXTRACT, OPEN, CLEAN, ERASE }
enum class JobState { QUEUED, RUNNING, DONE, FAILED, CANCELLED }
enum class ConflictPolicy { REPLACE, SKIP, KEEP_BOTH }

data class JobProgress(
    val state: JobState = JobState.QUEUED,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val filesDone: Int = 0,
    val filesTotal: Int = 0,
    val current: String = "",
    val bytesPerSecond: Double = 0.0,
    val error: String? = null,
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
    /** Paused by the user; the job keeps its place and continues where it stopped. */
    val paused: Boolean = false,
    /** Time spent paused, left out of the average speed. */
    val pausedMillis: Long = 0,
    /** Result line shown when the job is done, e.g. how many files were cleaned. */
    val note: String? = null,
) {
    val fraction: Float
        get() = when {
            bytesTotal > 0 -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            filesTotal > 0 -> (filesDone.toFloat() / filesTotal).coerceIn(0f, 1f)
            else -> 0f
        }
    val etaSeconds: Long
        get() = if (!paused && bytesPerSecond > 1 && bytesTotal > bytesDone) ((bytesTotal - bytesDone) / bytesPerSecond).toLong() else -1
    val isActive: Boolean get() = state == JobState.QUEUED || state == JobState.RUNNING

    /** Wall time the job actually ran, in seconds (pauses excluded). */
    val activeSeconds: Double get() = ((finishedAt - startedAt - pausedMillis) / 1000.0).coerceAtLeast(0.001)
}

class TransferJob(
    val id: Int,
    val kind: JobKind,
    val items: List<FileItem>,
    val target: Location?,
    val targetLabel: String,
) {
    internal val _progress = MutableStateFlow(JobProgress())
    val progress: StateFlow<JobProgress> = _progress.asStateFlow()
    internal var job: Job? = null
    /** For [JobKind.OPEN]: the downloaded local file. */
    internal val result = CompletableDeferred<File>()

    val title: String get() = if (items.size == 1) items[0].name else "${items.size} items"

    // ------------------------------------------------------------ pause / resume
    private val gate = java.util.concurrent.locks.ReentrantLock()
    private val resumed = gate.newCondition()
    @Volatile private var pausedFlag = false
    private var pausedSince = 0L

    /** "Open" downloads are waited on by the user, so only real transfers can pause. */
    val canPause: Boolean get() = kind != JobKind.OPEN

    internal fun setPaused(paused: Boolean) {
        gate.lock()
        try {
            if (pausedFlag == paused) return
            pausedFlag = paused
            val now = System.currentTimeMillis()
            if (paused) {
                pausedSince = now
                _progress.update { it.copy(paused = true, bytesPerSecond = 0.0) }
            } else {
                // Time paused while still queued doesn't count: the job hadn't started yet.
                val started = _progress.value.startedAt
                val extra = if (pausedSince > 0 && started > 0) now - maxOf(pausedSince, started) else 0
                pausedSince = 0
                _progress.update { it.copy(paused = false, pausedMillis = it.pausedMillis + extra.coerceAtLeast(0)) }
            }
            resumed.signalAll()
        } finally {
            gate.unlock()
        }
    }

    /**
     * Blocks the calling transfer thread while the job is paused. Called between chunks, so a
     * pause takes effect within one chunk; open network files simply stay open meanwhile.
     */
    internal fun awaitIfPaused() {
        if (!pausedFlag) return
        gate.lock()
        try {
            while (pausedFlag) resumed.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        } finally {
            gate.unlock()
        }
    }

    /** Suspending variant for job steps that run in a coroutine (delete, zip). */
    internal suspend fun awaitResumed() {
        if (pausedFlag) progress.first { !it.paused }
    }
}

/**
 * Runs copy / move / delete / zip jobs in the background with live progress. A foreground
 * [TransferService] keeps the process alive while anything is running.
 */
class TransferManager(private val context: Context) {
    private companion object {
        /** Entries the system keeps on removable drives; deleting them fails or confuses Windows. */
        val SYSTEM_ENTRIES = setOf("System Volume Information", "\$RECYCLE.BIN", "LOST.DIR")
        const val MAX_WIPE_FILE = (4L shl 30) - (8L shl 20)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicInteger(1)
    private val _jobs = MutableStateFlow<List<TransferJob>>(emptyList())
    val jobs: StateFlow<List<TransferJob>> = _jobs.asStateFlow()

    /** Copy jobs share bandwidth; two at a time keeps both moving without thrashing. */
    private val lanes = Semaphore(2)

    private val _events = MutableStateFlow<Pair<Int, Location?>>(0 to null)
    /** Bumped whenever a job finished; carries the folder that changed so browsers can refresh. */
    val changes: StateFlow<Pair<Int, Location?>> = _events.asStateFlow()

    val activeCount: Int get() = _jobs.value.count { it.progress.value.isActive }

    private fun enqueue(kind: JobKind, items: List<FileItem>, target: Location?, label: String, body: suspend (TransferJob) -> Unit): TransferJob {
        val job = TransferJob(ids.getAndIncrement(), kind, items, target, label)
        _jobs.update { it + job }
        job.job = scope.launch {
            val laneBound = kind == JobKind.COPY || kind == JobKind.MOVE
            try {
                if (laneBound) lanes.withPermit { run(job, body) } else run(job, body)
            } finally {
                val changed = target ?: items.firstOrNull()?.location?.parent
                _events.update { (n, _) -> (n + 1) to changed }
            }
        }
        startService()
        return job
    }

    private suspend fun run(job: TransferJob, body: suspend (TransferJob) -> Unit) {
        job._progress.update { it.copy(state = JobState.RUNNING, startedAt = System.currentTimeMillis()) }
        try {
            body(job)
            job.setPaused(false)
            job._progress.update { it.copy(state = JobState.DONE, finishedAt = System.currentTimeMillis(), bytesPerSecond = 0.0) }
            notifyFinished(job)
        } catch (e: CancellationException) {
            job._progress.update { it.copy(state = JobState.CANCELLED, finishedAt = System.currentTimeMillis()) }
            job.result.cancel()
        } catch (e: Throwable) {
            job._progress.update {
                it.copy(state = JobState.FAILED, error = e.message ?: e.javaClass.simpleName, finishedAt = System.currentTimeMillis())
            }
            job.result.completeExceptionally(e)
            notifyFinished(job)
        }
    }

    /** "Done" / "Failed" notification with size, duration and average speed. */
    private fun notifyFinished(job: TransferJob) {
        if (job.kind == JobKind.OPEN || job.kind == JobKind.DELETE || job.kind == JobKind.TRASH) return
        val p = job.progress.value
        val ok = p.state == JobState.DONE
        val secs = p.activeSeconds
        val text = if (!ok) p.error ?: context.getString(app.pyxis.files.R.string.failed)
        else if (p.note != null) p.note
        else if (p.bytesTotal > 0) context.getString(
            app.pyxis.files.R.string.done_summary, app.pyxis.files.core.Format.size(p.bytesTotal),
            app.pyxis.files.core.Format.duration(secs.toLong()), app.pyxis.files.core.Format.speed(p.bytesTotal / secs),
        ) else context.getString(app.pyxis.files.R.string.done)
        val open = android.app.PendingIntent.getActivity(
            context, 2, Intent(context, app.pyxis.files.MainActivity::class.java)
                .putExtra(app.pyxis.files.MainActivity.EXTRA_OPEN_TRANSFERS, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = androidx.core.app.NotificationCompat.Builder(context, app.pyxis.files.PyxisApp.CHANNEL_DONE)
            .setSmallIcon(app.pyxis.files.R.drawable.ic_stat_transfer)
            .setContentTitle(
                context.getString(if (ok) app.pyxis.files.R.string.transfer_done else app.pyxis.files.R.string.transfer_failed) + ": " + job.title
            )
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { androidx.core.app.NotificationManagerCompat.from(context).notify(1000 + job.id, n) }
        }
    }

    private fun startService() {
        runCatching { ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java)) }
    }

    fun cancel(id: Int) {
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        job.job?.cancel()
        job.setPaused(false) // wakes a paused transfer thread so it sees the cancellation
    }

    fun pause(id: Int) = _jobs.value.firstOrNull { it.id == id }?.takeIf { it.canPause && it.progress.value.isActive }?.setPaused(true)

    fun resume(id: Int) = _jobs.value.firstOrNull { it.id == id }?.setPaused(false)

    val anyPaused: Boolean get() = _jobs.value.any { it.progress.value.isActive && it.progress.value.paused }

    fun pauseAll() = _jobs.value.forEach { pause(it.id) }

    fun resumeAll() = _jobs.value.forEach { resume(it.id) }

    fun clearFinished() = _jobs.update { list -> list.filter { it.progress.value.isActive } }

    // ---------------------------------------------------------------- copy / move

    fun copy(items: List<FileItem>, destination: Location, move: Boolean, policy: ConflictPolicy): TransferJob =
        enqueue(if (move) JobKind.MOVE else JobKind.COPY, items, destination, destination.name.ifEmpty { "/" }) { job ->
            copyJob(job, items, destination, move, policy)
        }

    private data class Planned(val src: FileItem, val dst: Location)

    private suspend fun copyJob(job: TransferJob, items: List<FileItem>, destination: Location, move: Boolean, policy: ConflictPolicy) {
        val dstSource = Graph.source(destination)
        val settings = Graph.settings.value
        val files = mutableListOf<Planned>()
        val dirs = mutableListOf<Location>()
        val movedByRename = mutableListOf<FileItem>()
        val toDeleteAfter = mutableListOf<FileItem>()

        for (item in items) {
            coroutineContext.ensureActive()
            if (destination.isSameOrInside(item.location)) throw IllegalArgumentException("Cannot copy a folder into itself")
            var target = destination.child(item.name)
            val existing = dstSource.stat(target.path)
            if (existing != null) {
                if (target == item.location && !move) target = uniqueName(dstSource, destination, item.name)
                else when (policy) {
                    ConflictPolicy.SKIP -> continue
                    ConflictPolicy.KEEP_BOTH -> target = uniqueName(dstSource, destination, item.name)
                    ConflictPolicy.REPLACE -> if (target == item.location) continue
                        else if (!item.isDirectory || !existing.isDirectory) dstSource.delete(target.path)
                }
            }
            val srcSource = Graph.source(item.location)
            // Fast path: a move within one source is just a rename.
            if (move && srcSource.id == dstSource.id && dstSource.stat(target.path) == null &&
                runCatching { srcSource.move(item.location.path, target.path) }.getOrDefault(false)
            ) {
                movedByRename += item
                continue
            }
            job._progress.update { it.copy(current = "Scanning ${item.name}") }
            plan(srcSource, item, target, files, dirs)
            if (move) toDeleteAfter += item
        }

        val total = files.sumOf { it.src.size }
        job._progress.update { it.copy(bytesTotal = total, filesTotal = files.size + movedByRename.size, filesDone = movedByRename.size) }

        dirs.forEach { dstSource.mkdir(it.path) }

        val done = AtomicLong(0)
        val filesDone = AtomicInteger(movedByRename.size)
        val chunk = settings.smbChunkKb.coerceIn(64, 8192) * 1024
        val depth = settings.smbPipeline.coerceIn(1, 16)
        val workers = settings.parallelFiles.coerceIn(1, 8)
        val scanned = mutableListOf<String>()

        withWifiLock(settings.keepWifiAwake) {
            coroutineScope {
                val ticker = launch { tick(job, done) }
                val queue = Channel<Planned>(Channel.UNLIMITED)
                files.sortedByDescending { it.src.size }.forEach { queue.trySend(it) }
                queue.close()
                val workerJobs = (1..workers).map {
                    launch(Dispatchers.IO) {
                        for (p in queue) {
                            job.awaitIfPaused()
                            ensureActive()
                            job._progress.update { it.copy(current = p.src.name) }
                            copyFile(job, p.src, p.dst, chunk, depth, done)
                            filesDone.incrementAndGet()
                            job._progress.update { it.copy(filesDone = filesDone.get()) }
                            if (!p.dst.isSmb) synchronized(scanned) { scanned += p.dst.path }
                        }
                    }
                }
                workerJobs.forEach { it.join() }
                ticker.cancel()
            }
        }
        job._progress.update { it.copy(bytesDone = done.get(), current = "") }

        for (item in toDeleteAfter) Graph.source(item.location).delete(item.location.path)
        val scan = scanned + movedByRename.filter { !it.location.isSmb }.map { it.location.path }
        if (scan.isNotEmpty()) MediaScannerConnection.scanFile(context, scan.toTypedArray(), null, null)
    }

    private suspend fun plan(src: FileSource, item: FileItem, target: Location, files: MutableList<Planned>, dirs: MutableList<Location>) {
        coroutineContext.ensureActive()
        if (item.isDirectory) {
            dirs += target
            for (child in src.list(item.location.path)) plan(src, child, target.child(child.name), files, dirs)
        } else {
            val sized = if (item.size <= 0) src.stat(item.location.path) ?: item else item
            files += Planned(sized, target)
        }
    }

    private suspend fun uniqueName(source: FileSource, dir: Location, name: String): Location {
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.') && !name.startsWith('.')) "." + name.substringAfterLast('.') else ""
        val stem = if (ext.isEmpty()) name else base
        var i = 1
        while (true) {
            val candidate = dir.child("$stem ($i)$ext")
            if (source.stat(candidate.path) == null) return candidate
            i++
        }
    }

    private suspend fun tick(job: TransferJob, done: AtomicLong) {
        var lastBytes = done.get()
        var lastTime = System.nanoTime()
        var speed = 0.0
        while (coroutineContext.isActive) {
            delay(400)
            val now = System.nanoTime()
            val bytes = done.get()
            val instant = (bytes - lastBytes) / ((now - lastTime) / 1e9)
            lastBytes = bytes
            lastTime = now
            if (job.progress.value.paused) {
                speed = 0.0
                job._progress.update { it.copy(bytesDone = bytes, bytesPerSecond = 0.0) }
                continue
            }
            speed = if (speed == 0.0) instant else speed * 0.7 + instant * 0.3
            job._progress.update { it.copy(bytesDone = bytes, bytesPerSecond = speed) }
        }
    }

    /** Copies one file using the fastest path available for the pair of sources. */
    private suspend fun copyFile(job: TransferJob, src: FileItem, dst: Location, chunk: Int, depth: Int, done: AtomicLong) {
        val srcSource = Graph.source(src.location)
        val dstSource = Graph.source(dst)
        val ctx = coroutineContext
        try {
            when {
                srcSource is LocalSource && dstSource is LocalSource -> {
                    srcSource.fastCopy(src.location.path, dst.path, { done.addAndGet(it) }, { job.awaitIfPaused(); !ctx.isActive })
                    return
                }
                srcSource is SmbSource && srcSource === dstSource && srcSource.serverSideCopy(src.location.path, dst.path) -> {
                    done.addAndGet(src.size)
                    return
                }
            }
            val reader = srcSource.openReader(src.location.path, chunk, depth)
            reader.use {
                dstSource.openWriter(dst.path, reader.size, chunk, depth).use { writer ->
                    pump(reader, writer, { job.awaitIfPaused(); ctx.isActive }) { done.addAndGet(it) }
                }
            }
            when (dstSource) {
                is LocalSource -> File(dst.path).setLastModified(src.lastModified)
                is SmbSource -> if (src.lastModified > 0) dstSource.setLastModified(dst.path, src.lastModified)
            }
        } catch (e: Throwable) {
            // Never leave half-written files behind.
            withContext(kotlinx.coroutines.NonCancellable) { runCatching { dstSource.delete(dst.path) } }
            throw e
        }
    }

    private inline fun <T> withWifiLock(enabled: Boolean, block: () -> T): T {
        val lock = if (enabled) WifiLocks.acquire(context) else null
        try {
            return block()
        } finally {
            lock?.let { WifiLocks.release(it) }
        }
    }

    // ---------------------------------------------------------------- import (share menu)

    /** Something another app shared with Pyxis: a content stream or plain text. */
    data class Incoming(val uri: android.net.Uri?, val name: String, val size: Long, val text: String? = null)

    /**
     * Saves shared content into [destination] (local folder or network share). Existing names are
     * kept: new files get " (1)" etc. appended.
     */
    fun import(items: List<Incoming>, destination: Location): TransferJob {
        val placeholders = items.map { FileItem(Location.local("/" + it.name), it.name, false, it.size.coerceAtLeast(0), 0) }
        return enqueue(JobKind.COPY, placeholders, destination, destination.name.ifEmpty { "/" }) { job ->
            val dst = Graph.source(destination)
            val s = Graph.settings.value
            val chunk = s.smbChunkKb.coerceIn(64, 8192) * 1024
            val depth = s.smbPipeline.coerceIn(1, 16)
            job._progress.update { it.copy(bytesTotal = items.sumOf { i -> i.size.coerceAtLeast(0) }, filesTotal = items.size) }
            val done = AtomicLong(0)
            val saved = mutableListOf<String>()
            coroutineScope {
                val ticker = launch { tick(job, done) }
                items.forEachIndexed { index, item ->
                    coroutineContext.ensureActive()
                    job._progress.update { it.copy(current = item.name) }
                    val target = if (dst.stat(destination.child(item.name).path) == null) destination.child(item.name)
                    else uniqueName(dst, destination, item.name)
                    val input = item.text?.byteInputStream()
                        ?: item.uri?.let { context.contentResolver.openInputStream(it) }
                        ?: throw java.io.FileNotFoundException(item.name)
                    try {
                        input.use { stream ->
                            dst.openWriter(target.path, item.size.coerceAtLeast(0), chunk, depth).use { writer ->
                                var offset = 0L
                                while (true) {
                                    job.awaitIfPaused()
                                    coroutineContext.ensureActive()
                                    val buf = ByteArray(chunk)
                                    var n = 0
                                    while (n < buf.size) {
                                        val r = stream.read(buf, n, buf.size - n)
                                        if (r < 0) break
                                        n += r
                                    }
                                    if (n == 0) break
                                    writer.write(app.pyxis.files.core.Chunk(buf, n, offset)) {}
                                    offset += n
                                    done.addAndGet(n.toLong())
                                    if (n < buf.size) break
                                }
                                writer.finish()
                            }
                        }
                    } catch (e: Throwable) {
                        withContext(kotlinx.coroutines.NonCancellable) { runCatching { dst.delete(target.path) } }
                        throw e
                    }
                    if (!target.isSmb) saved += target.path
                    job._progress.update { it.copy(filesDone = index + 1) }
                }
                ticker.cancel()
            }
            job._progress.update { it.copy(bytesDone = done.get(), bytesTotal = maxOf(it.bytesTotal, done.get()), current = "") }
            if (saved.isNotEmpty()) MediaScannerConnection.scanFile(context, saved.toTypedArray(), null, null)
        }
    }

    // ---------------------------------------------------------------- delete

    /** Deletes items; local files go to the trash unless [permanent] (or the trash is off). */
    fun delete(items: List<FileItem>, permanent: Boolean = false): TransferJob =
        enqueue(if (willTrash(items, permanent)) JobKind.TRASH else JobKind.DELETE, items, null, items.firstOrNull()?.location?.parent?.name ?: "") { job ->
            job._progress.update { it.copy(filesTotal = items.size) }
            items.forEachIndexed { i, item ->
                job.awaitResumed()
                coroutineContext.ensureActive()
                job._progress.update { it.copy(current = item.name) }
                if (!permanent && Graph.settings.value.useTrash && !item.location.isSmb && Trash.canTrash(item.location.path)) {
                    Trash.moveToTrash(item.location.path)
                } else Graph.source(item.location).delete(item.location.path)
                job._progress.update { it.copy(filesDone = i + 1) }
            }
            val local = items.filter { !it.location.isSmb }.map { it.location.path }
            if (local.isNotEmpty()) MediaScannerConnection.scanFile(context, local.toTypedArray(), null, null)
        }

    /** True if these items go to the trash; false for network shares, USB drives and items already in the trash. */
    fun willTrash(items: List<FileItem>, permanent: Boolean = false): Boolean =
        !permanent && Graph.settings.value.useTrash && items.all { !it.location.isSmb && Trash.canTrash(it.location.path) }

    // ---------------------------------------------------------------- hidden data

    /** Removes the chosen kinds of hidden data (location, device, ...) from local photos and videos in place. */
    fun stripMetadata(items: List<FileItem>, groups: Set<app.pyxis.files.media.MetaGroup>): TransferJob =
        enqueue(JobKind.CLEAN, items, null, "") { job ->
            val files = items.filter { !it.isDirectory && !it.location.isSmb && app.pyxis.files.media.MetadataCleaner.supports(it.name) }
            job._progress.update { it.copy(filesTotal = items.size) }
            var cleaned = 0
            val changed = mutableListOf<String>()
            files.forEachIndexed { i, item ->
                job.awaitResumed()
                coroutineContext.ensureActive()
                job._progress.update { it.copy(current = item.name) }
                if (app.pyxis.files.media.MetadataCleaner.clean(File(item.location.path), groups).isNotEmpty()) {
                    cleaned++
                    changed += item.location.path
                }
                job._progress.update { it.copy(filesDone = i + 1) }
            }
            // Galleries cache the location from the media database: rescan so it's gone there too.
            if (changed.isNotEmpty()) MediaScannerConnection.scanFile(context, changed.toTypedArray(), null, null)
            val note = context.getString(app.pyxis.files.R.string.strip_summary, cleaned, items.size - cleaned)
            job._progress.update { it.copy(filesDone = items.size, current = "", note = note) }
        }

    // ---------------------------------------------------------------- erase a drive

    /**
     * Deletes everything on a USB drive. With [overwrite] the free space is then filled with
     * zeros and released again, so deleted files can't be recovered (like a full format).
     * Android doesn't let apps reformat a drive; the file system stays as it is.
     */
    fun eraseDrive(volume: app.pyxis.files.media.Volume, overwrite: Boolean): TransferJob {
        val root = File(volume.path)
        val placeholder = FileItem(Location.local(volume.path), volume.name, true, volume.used, 0)
        return enqueue(JobKind.ERASE, listOf(placeholder), null, volume.name) { job ->
            val children = root.listFiles()?.filter { it.name !in SYSTEM_ENTRIES } ?: emptyList()
            job._progress.update { it.copy(filesTotal = children.size) }
            var failed = 0
            children.forEachIndexed { i, f ->
                job.awaitResumed()
                coroutineContext.ensureActive()
                job._progress.update { it.copy(current = f.name) }
                runCatching { LocalSource.deleteOrThrow(f) }.onFailure { failed++ }
                job._progress.update { it.copy(filesDone = i + 1) }
            }
            if (overwrite) wipeFreeSpace(job, root)
            job._progress.update {
                it.copy(current = "", note = if (failed > 0) context.getString(app.pyxis.files.R.string.erase_some_failed, failed) else null)
            }
        }
    }

    private suspend fun wipeFreeSpace(job: TransferJob, root: File) {
        val free = android.os.StatFs(root.path).availableBytes
        job._progress.update { it.copy(bytesTotal = free, bytesDone = 0, filesTotal = 0, filesDone = 0, current = context.getString(app.pyxis.files.R.string.erase_overwriting)) }
        val dir = File(root, ".pyxis-wipe").apply { mkdirs() }
        val done = AtomicLong(0)
        val zeros = ByteArray(4 shl 20)
        try {
            coroutineScope {
                val ticker = launch { tick(job, done) }
                var index = 0
                var full = false
                // FAT32 files end at 4 GiB, so the space is filled with several files.
                while (!full) {
                    val part = File(dir, "zero-${index++}")
                    java.io.FileOutputStream(part).use { out ->
                        var written = 0L
                        while (written < MAX_WIPE_FILE) {
                            job.awaitIfPaused()
                            coroutineContext.ensureActive()
                            try {
                                out.write(zeros)
                            } catch (e: java.io.IOException) {
                                full = true // ENOSPC: the drive is full, every free block was written
                                break
                            }
                            written += zeros.size
                            done.addAndGet(zeros.size.toLong())
                        }
                        runCatching { out.fd.sync() }
                    }
                    if (android.os.StatFs(root.path).availableBytes < zeros.size) full = true
                }
                ticker.cancel()
            }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) { dir.deleteRecursively() }
        }
        job._progress.update { it.copy(bytesDone = it.bytesTotal) }
    }

    // ---------------------------------------------------------------- zip

    fun compress(items: List<FileItem>, zip: Location): TransferJob =
        enqueue(JobKind.COMPRESS, items, zip.parent, zip.name) { job ->
            val entries = mutableListOf<Pair<FileItem, String>>()
            suspend fun walk(item: FileItem, prefix: String) {
                val name = prefix + item.name
                if (item.isDirectory) {
                    entries += item to "$name/"
                    Graph.source(item.location).list(item.location.path).forEach { walk(it, "$name/") }
                } else entries += item to name
            }
            items.forEach { walk(it, "") }
            job._progress.update { it.copy(bytesTotal = entries.sumOf { e -> e.first.size }, filesTotal = entries.size) }
            val out = File(zip.path)
            try {
                ZipOutputStream(out.outputStream().buffered(1 shl 16)).use { zos ->
                    var bytes = 0L
                    entries.forEachIndexed { i, (item, name) ->
                        job.awaitResumed()
                        coroutineContext.ensureActive()
                        zos.putNextEntry(ZipEntry(name).apply { time = item.lastModified })
                        if (!item.isDirectory) {
                            Graph.source(item.location).openInputStream(item.location.path).use { input ->
                                val buf = ByteArray(1 shl 16)
                                while (true) {
                                    job.awaitIfPaused()
                                    coroutineContext.ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    zos.write(buf, 0, n)
                                    bytes += n
                                }
                            }
                        }
                        zos.closeEntry()
                        job._progress.update { it.copy(filesDone = i + 1, bytesDone = bytes, current = item.name) }
                    }
                }
            } catch (e: Throwable) {
                out.delete()
                throw e
            }
            MediaScannerConnection.scanFile(context, arrayOf(out.path), null, null)
        }

    fun extract(archive: FileItem, destination: Location): TransferJob =
        enqueue(JobKind.EXTRACT, listOf(archive), destination, destination.name) { job ->
            val root = File(destination.path).canonicalFile
            job._progress.update { it.copy(bytesTotal = archive.size) }
            var read = 0L
            ZipInputStream(Graph.source(archive.location).openInputStream(archive.location.path).buffered(1 shl 16)).use { zis ->
                var count = 0
                while (true) {
                    job.awaitResumed()
                    coroutineContext.ensureActive()
                    val entry = zis.nextEntry ?: break
                    val out = File(root, entry.name).canonicalFile
                    // Zip-slip protection: never write outside the target folder.
                    if (!out.path.startsWith(root.path + File.separator) && out != root) continue
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().buffered(1 shl 16).use { os ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                job.awaitIfPaused()
                                coroutineContext.ensureActive()
                                val n = zis.read(buf)
                                if (n < 0) break
                                os.write(buf, 0, n)
                                read += n
                            }
                        }
                        if (entry.time > 0) out.setLastModified(entry.time)
                    }
                    count++
                    job._progress.update { it.copy(filesDone = count, current = entry.name, bytesDone = minOf(read, archive.size)) }
                }
            }
            MediaScannerConnection.scanFile(context, arrayOf(root.path), null, null)
        }

    // ---------------------------------------------------------------- open from network

    /** Downloads a network file into the cache so other apps can open it. */
    fun downloadForOpen(item: FileItem): TransferJob {
        val dir = File(context.cacheDir, "open/" + item.location.sourceId.hashCode().toUInt().toString(16) +
            "/" + item.location.path.substringBeforeLast('/').hashCode().toUInt().toString(16))
        val target = File(dir, item.name)
        return enqueue(JobKind.OPEN, listOf(item), Location.local(dir.path), item.name) { job ->
            if (target.exists() && target.length() == item.size && target.lastModified() >= item.lastModified) {
                job.result.complete(target)
                return@enqueue
            }
            dir.mkdirs()
            job._progress.update { it.copy(bytesTotal = item.size, filesTotal = 1) }
            val s = Graph.settings.value
            val done = AtomicLong(0)
            coroutineScope {
                val ticker = launch { tick(job, done) }
                copyFile(job, item, Location.local(target.path), s.smbChunkKb * 1024, s.smbPipeline, done)
                ticker.cancel()
            }
            job._progress.update { it.copy(filesDone = 1, bytesDone = done.get()) }
            job.result.complete(target)
        }
    }

    suspend fun await(job: TransferJob): File = job.result.await()
}
