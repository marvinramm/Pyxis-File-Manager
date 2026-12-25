package app.pyxis.files.transfer

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.pyxis.files.Graph
import app.pyxis.files.MainActivity
import app.pyxis.files.PyxisApp
import app.pyxis.files.R
import app.pyxis.files.core.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps transfers running while the app is in the background and shows their progress. */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(), type)
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pyxis:transfers")
            .apply { setReferenceCounted(false); acquire(6 * 3600_000L) }
        scope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            var idleTicks = 0
            while (isActive) {
                delay(1000)
                if (Graph.transfers.activeCount == 0) {
                    if (++idleTicks >= 2) break
                } else {
                    idleTicks = 0
                    nm.notify(NOTIFICATION_ID, build())
                }
            }
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_ALL -> Graph.transfers.jobs.value.forEach { Graph.transfers.cancel(it.id) }
            ACTION_PAUSE_ALL -> Graph.transfers.pauseAll()
            ACTION_RESUME_ALL -> Graph.transfers.resumeAll()
        }
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, build())
        return START_NOT_STICKY
    }

    private fun build(): Notification {
        val active = Graph.transfers.jobs.value.filter { it.progress.value.isActive }
        val bytesDone = active.sumOf { it.progress.value.bytesDone }
        val bytesTotal = active.sumOf { it.progress.value.bytesTotal }
        val speed = active.sumOf { it.progress.value.bytesPerSecond }
        val first = active.firstOrNull()
        val allPaused = active.isNotEmpty() && active.all { it.progress.value.paused }
        val title = when {
            active.isEmpty() -> getString(R.string.transfers_finishing)
            allPaused -> getString(R.string.paused) + ": " + (if (active.size == 1) first!!.title else resources.getQuantityString(R.plurals.transfers_running, active.size, active.size))
            active.size == 1 -> getString(verbOf(first!!.kind)) + ": " + first.title
            else -> resources.getQuantityString(R.plurals.transfers_running, active.size, active.size)
        }
        val eta = if (!allPaused && speed > 1 && bytesTotal > bytesDone) ((bytesTotal - bytesDone) / speed).toLong() else -1
        val text = when {
            bytesTotal > 0 -> buildString {
                append(Format.size(bytesDone)).append(" / ").append(Format.size(bytesTotal))
                if (speed > 0) append(" · ").append(Format.speed(speed))
                if (eta >= 0) append(" · ").append(getString(R.string.eta_left, Format.duration(eta)))
            }
            else -> first?.progress?.value?.let { "${it.filesDone} / ${it.filesTotal} · ${it.current}" }.orEmpty()
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TRANSFERS, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, TransferService::class.java).setAction(ACTION_CANCEL_ALL), PendingIntent.FLAG_IMMUTABLE
        )
        val toggle = PendingIntent.getService(
            this, 3, Intent(this, TransferService::class.java).setAction(if (allPaused) ACTION_RESUME_ALL else ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val percent = if (bytesTotal > 0) (bytesDone * 100 / bytesTotal).toInt() else 0
        return NotificationCompat.Builder(this, PyxisApp.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_stat_transfer)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(if (speed > 0) Format.speed(speed) else null)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, percent, bytesTotal <= 0)
            .setContentIntent(open)
            .addAction(0, getString(if (allPaused) R.string.resume_all else R.string.pause_all), toggle)
            .addAction(0, getString(R.string.cancel_all), cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        fun verbOf(kind: app.pyxis.files.transfer.JobKind): Int = when (kind) {
            JobKind.COPY -> R.string.job_copy
            JobKind.MOVE -> R.string.job_move
            JobKind.DELETE -> R.string.job_delete
            JobKind.TRASH -> R.string.job_trash
            JobKind.COMPRESS -> R.string.job_compress
            JobKind.EXTRACT -> R.string.job_extract
            JobKind.OPEN -> R.string.job_open
            JobKind.RENAME -> R.string.rename
            JobKind.CLEAN -> R.string.job_clean
            JobKind.ERASE -> R.string.job_erase
        }

        private const val NOTIFICATION_ID = 42
        private const val ACTION_CANCEL_ALL = "app.pyxis.files.CANCEL_ALL"
        private const val ACTION_PAUSE_ALL = "app.pyxis.files.PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "app.pyxis.files.RESUME_ALL"
    }
}

/** High-performance Wi-Fi lock: stops the radio from entering power save during transfers. */
object WifiLocks {
    fun acquire(context: Context): WifiManager.WifiLock? = runCatching {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wm.createWifiLock(mode, "pyxis:transfer").apply { setReferenceCounted(false); acquire() }
    }.getOrNull()

    fun release(lock: WifiManager.WifiLock) {
        runCatching { if (lock.isHeld) lock.release() }
    }
}
