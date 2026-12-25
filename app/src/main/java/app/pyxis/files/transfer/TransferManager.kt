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
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

enum class JobKind { COPY, MOVE, DELETE, TRASH, COMPRESS, EXTRACT, OPEN, CLEAN, ERASE, RENAME }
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
    /** Bytes that were already there when the job continued, left out of the average speed. */
    val bytesSkipped: Long = 0,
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

    /** Bytes per second over the whole job. */
    val averageSpeed: Double get() = (bytesTotal - bytesSkipped).coerceAtLeast(0) / activeSeconds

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

    /** Set while a copy is unfinished; lets it carry on after an error or cancellation. */
    @Volatile internal var plan: CopyPlan? = null
    val canContinue: Boolean get() = plan != null && !progress.value.isActive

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

        /** Files from this size on are copied through a partial file that can be continued. */
        const val RESUME_MIN = 8L shl 20
        const val RESUME_DAYS = 7
        val RETRY_DELAYS = longArrayOf(2_000, 5_000, 10_000, 20_000)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicInteger(1)
    private val _jobs = MutableStateFlow<List<TransferJob>>(emptyList())
    val jobs: StateFlow<List<TransferJob>> = _jobs.asStateFlow()

    private val resumeStore = ResumeStore(File(context.filesDir, "transfers"))

    /** Copy jobs share bandwidth; two at a time keeps both moving without thrashing. */
    private val lanes = Semaphore(2)

    private val _events = MutableStateFlow<Pair<Int, Location?>>(0 to null)
    /** Bumped whenever a job finished; carries the folder that changed so browsers can refresh. */
    val changes: StateFlow<Pair<Int, Location?>> = _events.asStateFlow()

    init {
        restoreInterrupted()
    }

    val activeCount: Int get() = _jobs.value.count { it.progress.value.isActive }

    private fun enqueue(
        kind: JobKind, items: List<FileItem>, target: Location?, label: String, plan: CopyPlan? = null, body: suspend (TransferJob) -> Unit,
    ): TransferJob {
        val job = TransferJob(ids.getAndIncrement(), kind, items, target, label)
        job.plan = plan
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
                val reason = if (job.plan != null && isConnectionProblem(e)) context.getString(app.pyxis.files.R.string.connection_lost) else e.message ?: e.javaClass.simpleName
                it.copy(state = JobState.FAILED, error = reason, finishedAt = System.currentTimeMillis())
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
            app.pyxis.files.core.Format.duration(secs.toLong()), app.pyxis.files.core.Format.speed(p.averageSpeed),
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

    fun clearFinished() = _jobs.value.filter { !it.progress.value.isActive }.forEach { discard(it.id) }

    // ---------------------------------------------------------------- copy / move

    fun copy(items: List<FileItem>, destination: Location, move: Boolean, policy: ConflictPolicy): TransferJob =
        enqueue(if (move) JobKind.MOVE else JobKind.COPY, items, destination, destination.name.ifEmpty { "/" }) { job ->
            copyJob(job, items, destination, move, policy)
        }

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
        val scan = movedByRename.filter { !it.location.isSmb }.map { it.location.path }
        if (scan.isNotEmpty()) MediaScannerConnection.scanFile(context, scan.toTypedArray(), null, null)

        val plan = CopyPlan(
            move = move, items = items, destination = destination, files = files.sortedByDescending { it.src.size }, dirs = dirs,
            deleteAfter = toDeleteAfter, renamed = movedByRename.size,
            chunk = settings.smbChunkKb.coerceIn(64, 8192) * 1024, depth = settings.smbPipeline.coerceIn(1, 16),
        )
        // The same copy was started again: the old unfinished one must not touch the shared partial files any more.
        val targets = plan.files.map { it.dst }.toSet()
        for (old in _jobs.value.filter { it.canContinue && it.plan!!.files.any { f -> f.dst in targets } }) {
            _jobs.update { it - old }
            old.plan?.let { resumeStore.delete(it.id) }
        }
        resumeStore.save(plan)
        job.plan = plan
        runPlan(job, plan)
    }

    /** Copies everything in [plan] that is not done yet. */
    private suspend fun runPlan(job: TransferJob, plan: CopyPlan) {
        val dstSource = Graph.source(plan.destination)
        val settings = Graph.settings.value
        val done = AtomicLong(plan.done.sumOf { plan.files[it].src.size })
        val filesDone = AtomicInteger(plan.renamed + plan.done.size)
        job._progress.update {
            it.copy(bytesTotal = plan.files.sumOf { f -> f.src.size }, bytesDone = done.get(), bytesSkipped = done.get(), filesTotal = plan.files.size + plan.renamed, filesDone = filesDone.get())
        }
        plan.dirs.forEach { dstSource.mkdir(it.path) }
        val scanned = mutableListOf<String>()

        withWifiLock(settings.keepWifiAwake) {
            coroutineScope {
                val ticker = launch { tick(job, done) }
                val queue = Channel<Int>(Channel.UNLIMITED)
                plan.files.indices.filter { it !in plan.done }.forEach { queue.trySend(it) }
                queue.close()
                val workerJobs = (1..settings.parallelFiles.coerceIn(1, 8)).map {
                    launch(Dispatchers.IO) {
                        for (index in queue) {
                            val p = plan.files[index]
                            job.awaitIfPaused()
                            ensureActive()
                            job._progress.update { it.copy(current = p.src.name) }
                            copyFile(job, p.src, p.dst, plan.chunk, plan.depth, done, plan, settings.verifyCopies)
                            resumeStore.markDone(plan, index)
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

        for (item in plan.deleteAfter) Graph.source(item.location).let { if (it.stat(item.location.path) != null) it.delete(item.location.path) }
        job.plan = null
        resumeStore.delete(plan.id)
        if (scanned.isNotEmpty()) MediaScannerConnection.scanFile(context, scanned.toTypedArray(), null, null)
    }

    /** Carries on with a failed, cancelled or interrupted copy where it stopped. */
    fun continueJob(id: Int): TransferJob? {
        val old = _jobs.value.firstOrNull { it.id == id && it.canContinue } ?: return null
        val plan = old.plan ?: return null
        _jobs.update { list -> list - old }
        plan.resuming = true
        return enqueue(old.kind, plan.items, plan.destination, old.targetLabel, plan) { job -> runPlan(job, plan) }
    }

    /** Gives up on an unfinished copy: removes its partial files and forgets it. */
    fun discard(id: Int) {
        val job = _jobs.value.firstOrNull { it.id == id && !it.progress.value.isActive } ?: return
        _jobs.update { it - job }
        job.plan?.let { discardPlan(it) }
    }

    private fun discardPlan(plan: CopyPlan) {
        resumeStore.delete(plan.id)
        scope.launch {
            plan.files.forEachIndexed { i, f ->
                if (i in plan.done || f.src.size < RESUME_MIN) return@forEachIndexed
                val part = CopyPlan.partOf(f.dst)
                runCatching { Graph.source(part).let { if (it.stat(part.path) != null) it.delete(part.path) } }
            }
        }
    }

    /** Copies that were running when the app was closed or killed show up again and can be continued. */
    private fun restoreInterrupted() {
        for (plan in resumeStore.load()) {
            if (System.currentTimeMillis() - plan.createdAt > RESUME_DAYS * 24 * 3600_000L) {
                discardPlan(plan)
                continue
            }
            val job = TransferJob(ids.getAndIncrement(), if (plan.move) JobKind.MOVE else JobKind.COPY, plan.items, plan.destination, plan.destination.name.ifEmpty { "/" })
            job.plan = plan
            val now = System.currentTimeMillis()
            job._progress.value = JobProgress(state = JobState.FAILED, error = context.getString(app.pyxis.files.R.string.transfer_interrupted), startedAt = now, finishedAt = now)
            _jobs.update { it + job }
        }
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

    /**
     * Copies one file. Larger files of a [plan] go to a partial file first, which is kept when the
     * copy stops and continued later. Short connection problems are retried a few times.
     */
    private suspend fun copyFile(
        job: TransferJob, src: FileItem, dst: Location, chunk: Int, depth: Int, done: AtomicLong,
        plan: CopyPlan? = null, verify: Boolean = false,
    ) {
        val dstSource = Graph.source(dst)
        val target = if (plan != null && src.size >= RESUME_MIN) CopyPlan.partOf(dst) else dst
        val partial = target != dst
        var counted = 0L
        var attempt = 0
        while (true) {
            try {
                var start = 0L
                if (partial && (plan!!.resuming || attempt > 0)) {
                    // Only continue if the source is still the same file.
                    val now = Graph.source(src.location).stat(src.location.path)
                    val part = dstSource.stat(target.path)
                    if (now != null && part != null && now.size == src.size && now.lastModified == src.lastModified) {
                        start = CopyPlan.resumeOffset(part.size, src.size, chunk.toLong() * depth)
                    }
                }
                done.addAndGet(start - counted)
                if (attempt == 0 && start > 0) job._progress.update { it.copy(bytesSkipped = it.bytesSkipped + start) }
                counted = start
                copyData(job, src, target, chunk, depth, start) { counted += it; done.addAndGet(it) }
                if (verify) {
                    job._progress.update { it.copy(current = context.getString(app.pyxis.files.R.string.verifying, src.name)) }
                    if (!sameContent(job, src.location, target, chunk, depth)) {
                        withContext(kotlinx.coroutines.NonCancellable) { runCatching { dstSource.delete(target.path) } }
                        throw app.pyxis.files.core.FileOperationException(context.getString(app.pyxis.files.R.string.verify_failed, src.name))
                    }
                }
                if (partial) dstSource.replace(target.path, dst.path)
                when (dstSource) {
                    is LocalSource -> File(dst.path).setLastModified(src.lastModified)
                    is SmbSource -> if (src.lastModified > 0) dstSource.setLastModified(dst.path, src.lastModified)
                }
                return
            } catch (e: Throwable) {
                // Partial files are kept to continue later; anything else must not be left half-written.
                if (!partial) withContext(kotlinx.coroutines.NonCancellable) { runCatching { dstSource.delete(dst.path) } }
                if (!isConnectionProblem(e) || attempt >= RETRY_DELAYS.size || !coroutineContext.isActive) throw e
                job._progress.update { it.copy(current = context.getString(app.pyxis.files.R.string.reconnecting)) }
                delay(RETRY_DELAYS[attempt++])
                job._progress.update { it.copy(current = src.name) }
            }
        }
    }

    /** Moves the bytes from [start] on, using the fastest path available for the pair of sources. */
    private suspend fun copyData(job: TransferJob, src: FileItem, target: Location, chunk: Int, depth: Int, start: Long, onBytes: (Long) -> Unit) {
        val srcSource = Graph.source(src.location)
        val dstSource = Graph.source(target)
        val ctx = coroutineContext
        when {
            srcSource is LocalSource && dstSource is LocalSource -> {
                srcSource.fastCopy(src.location.path, target.path, start, onBytes) { job.awaitIfPaused(); !ctx.isActive }
                return
            }
            start == 0L && srcSource is SmbSource && srcSource === dstSource && srcSource.serverSideCopy(src.location.path, target.path) -> {
                onBytes(src.size)
                return
            }
        }
        srcSource.openReader(src.location.path, chunk, depth, start).use { reader ->
            // A pre-allocated file has its final size from the start, which would hide how far a partial copy got.
            val expected = if (target.name.endsWith(".pyxis-part")) 0 else reader.size
            dstSource.openWriter(target.path, expected, chunk, depth, start).use { writer ->
                pump(reader, writer, { job.awaitIfPaused(); ctx.isActive }, onBytes)
            }
        }
    }

    /** Reads both files completely and compares their SHA-256 checksums. */
    private suspend fun sameContent(job: TransferJob, a: Location, b: Location, chunk: Int, depth: Int): Boolean {
        val ctx = coroutineContext
        fun hash(l: Location): ByteArray {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            Graph.source(l).openReader(l.path, chunk, depth).use { reader ->
                while (true) {
                    job.awaitIfPaused()
                    ctx.ensureActive()
                    val c = reader.read() ?: break
                    md.update(c.data, 0, c.length)
                    reader.recycle(c)
                }
            }
            return md.digest()
        }
        return hash(a).contentEquals(hash(b))
    }

    private fun isConnectionProblem(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(8).any {
        it is com.hierynomus.smbj.common.SMBRuntimeException || it is com.hierynomus.protocol.transport.TransportException ||
            it is java.net.SocketException || it is java.net.SocketTimeoutException || it is java.net.UnknownHostException ||
            it is java.util.concurrent.TimeoutException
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

    /**
     * Unpacks an archive (ZIP, 7z, RAR, TAR) into [destination], on the device or on a network share.
     * [selected] are paths inside the archive, empty means everything; [base] is the folder they were
     * picked in and is left out of the result.
     */
    fun extract(
        archive: FileItem, destination: Location, password: String? = null, selected: Set<String> = emptySet(), base: String = "",
    ): TransferJob = enqueue(JobKind.EXTRACT, listOf(archive), destination.parent, destination.name) { job ->
        val dst = Graph.source(destination)
        val settings = Graph.settings.value
        val chunk = settings.smbChunkKb.coerceIn(64, 8192) * 1024
        val depth = settings.smbPipeline.coerceIn(1, 16)
        val root = if (selected.isEmpty() && dst.stat(destination.path) != null) uniqueName(dst, destination.parent!!, destination.name) else destination
        job._progress.update { it.copy(bytesTotal = archive.size) }
        dst.mkdir(root.path)
        val made = HashSet<String>().apply { add(root.path) }
        suspend fun mkdir(l: Location) { if (made.add(l.path)) dst.mkdir(l.path) }
        val done = AtomicLong(0)
        var count = 0
        try {
            withWifiLock(settings.keepWifiAwake) {
                coroutineScope {
                    val ticker = launch { tick(job, done) }
                    app.pyxis.files.archive.ArchiveReader(Graph.source(archive.location).openRandom(archive.location.path), archive.name, password).use { reader ->
                        while (true) {
                            job.awaitResumed()
                            coroutineContext.ensureActive()
                            val entry = reader.nextItem() ?: break
                            done.set(minOf(reader.bytesRead, archive.size))
                            if (!app.pyxis.files.archive.ArchivePaths.isSelected(entry.path, selected)) continue
                            val relative = if (base.isEmpty()) entry.path else entry.path.removePrefix("$base/")
                            var target = relative.split('/').fold(root) { l, part -> l.child(part) }
                            if (entry.isDirectory) {
                                mkdir(target)
                                continue
                            }
                            mkdir(target.parent!!)
                            // Picked files go into an existing folder: never overwrite what is already there.
                            if (selected.isNotEmpty() && dst.stat(target.path) != null) target = uniqueName(dst, target.parent!!, target.name)
                            job._progress.update { it.copy(filesDone = count, current = entry.name) }
                            try {
                                writeStream(job, reader.content(), dst, target, chunk, depth) { done.set(minOf(reader.bytesRead, archive.size)) }
                            } catch (e: Throwable) {
                                withContext(kotlinx.coroutines.NonCancellable) { runCatching { dst.delete(target.path) } }
                                throw e
                            }
                            if (entry.lastModified > 0) when (dst) {
                                is LocalSource -> File(target.path).setLastModified(entry.lastModified)
                                is SmbSource -> dst.setLastModified(target.path, entry.lastModified)
                            }
                            count++
                        }
                    }
                    ticker.cancel()
                }
            }
        } catch (e: app.pyxis.files.archive.PasswordNeededException) {
            throw app.pyxis.files.core.FileOperationException(context.getString(app.pyxis.files.R.string.archive_wrong_password), e)
        } catch (e: app.pyxis.files.archive.UnsupportedPasswordException) {
            throw app.pyxis.files.core.FileOperationException(context.getString(app.pyxis.files.R.string.archive_password_unsupported), e)
        }
        job._progress.update { it.copy(filesDone = count, bytesDone = archive.size, current = "") }
        if (!root.isSmb) MediaScannerConnection.scanFile(context, arrayOf(root.path), null, null)
    }

    private suspend fun writeStream(
        job: TransferJob, input: java.io.InputStream, dst: FileSource, target: Location, chunk: Int, depth: Int, onProgress: () -> Unit,
    ) {
        dst.openWriter(target.path, 0, chunk, depth).use { writer ->
            var offset = 0L
            while (true) {
                job.awaitIfPaused()
                coroutineContext.ensureActive()
                val buf = ByteArray(chunk)
                var n = 0
                while (n < buf.size) {
                    val read = input.read(buf, n, buf.size - n)
                    if (read < 0) break
                    n += read
                }
                if (n > 0) writer.write(app.pyxis.files.core.Chunk(buf, n, offset)) {}
                offset += n
                onProgress()
                if (n < buf.size) break
            }
            writer.finish()
        }
    }

    // ---------------------------------------------------------------- rename several files

    fun renameAll(entries: List<app.pyxis.files.core.BatchRename.Entry>): TransferJob {
        val todo = entries.filter { it.changed }
        return enqueue(JobKind.RENAME, todo.map { it.item }, todo.firstOrNull()?.item?.location?.parent, "") { job ->
            job._progress.update { it.copy(filesTotal = todo.size) }
            val detour = app.pyxis.files.core.BatchRename.needsDetour(todo)
            val current = HashMap<FileItem, String>()
            val changed = mutableListOf<String>()
            val moved = HashMap<Location, Location>()
            try {
                todo.filter { it.item in detour }.forEachIndexed { i, e ->
                    current[e.item] = Graph.source(e.item.location).rename(e.item.location.path, ".pyxis-rename-$i-${e.item.name}")
                }
                todo.forEachIndexed { i, e ->
                    job.awaitResumed()
                    coroutineContext.ensureActive()
                    job._progress.update { it.copy(current = e.item.name) }
                    val source = Graph.source(e.item.location)
                    val path = source.rename(current[e.item] ?: e.item.location.path, e.newName)
                    current.remove(e.item)
                    moved[e.item.location] = e.item.location.copy(path = path)
                    if (!e.item.location.isSmb) { changed += e.item.location.path; changed += path }
                    job._progress.update { it.copy(filesDone = i + 1) }
                }
            } finally {
                Graph.settings.renamed(moved)
                // Stopped halfway: nothing may be left under a temporary name.
                withContext(kotlinx.coroutines.NonCancellable) {
                    current.forEach { (item, path) ->
                        val source = Graph.source(item.location)
                        runCatching { source.rename(path, item.name) }.onFailure {
                            runCatching { source.rename(path, uniqueName(source, item.location.parent!!, item.name).name) }
                        }
                    }
                    if (changed.isNotEmpty()) MediaScannerConnection.scanFile(context, changed.toTypedArray(), null, null)
                }
            }
            job._progress.update { it.copy(current = "") }
        }
    }

    // ---------------------------------------------------------------- open from network

    /** Downloads a network file into the cache so other apps can open it. */
    private fun openCache(item: FileItem): File {
        val dir = File(context.cacheDir, "open/" + item.location.sourceId.hashCode().toUInt().toString(16) +
            "/" + item.location.path.substringBeforeLast('/').hashCode().toUInt().toString(16))
        return File(dir, item.name)
    }

    /** Drops the cached download of a network file that was changed. */
    fun forgetDownload(item: FileItem) {
        openCache(item).delete()
    }

    fun downloadForOpen(item: FileItem): TransferJob {
        val target = openCache(item)
        val dir = target.parentFile!!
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
