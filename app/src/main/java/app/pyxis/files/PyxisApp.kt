package app.pyxis.files

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import app.pyxis.files.core.FileSource
import app.pyxis.files.core.LocalSource
import app.pyxis.files.core.Location
import app.pyxis.files.settings.Settings
import app.pyxis.files.smb.ServerStore
import app.pyxis.files.smb.SmbPool
import app.pyxis.files.smb.SmbSource
import app.pyxis.files.smb.SmbStreamServer
import app.pyxis.files.transfer.TransferManager
import app.pyxis.files.ui.Clipboard
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class PyxisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("transfers") // old low-importance channel (no status bar icon)
        // Default importance so progress shows in the status bar; sound and vibration off.
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_TRANSFERS, getString(R.string.channel_transfers), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
            }
        )
        // Files opened from network shares are cached temporarily; drop anything older than a day.
        Thread {
            val cutoff = System.currentTimeMillis() - 24 * 3600_000L
            File(cacheDir, "open").walkBottomUp().forEach { if (it.lastModified() < cutoff) it.delete() }
            runCatching { app.pyxis.files.core.Trash.purgeExpired() }
        }.start()
    }

    companion object {
        const val CHANNEL_TRANSFERS = "transfer_progress"
        const val CHANNEL_DONE = "transfer_done"
    }
}

/** Tiny manual dependency container - no DI framework needed for an app this size. */
object Graph {
    lateinit var app: Application
        private set

    fun init(application: Application) {
        app = application
    }

    val settings by lazy { Settings(app) }
    val servers by lazy { ServerStore(app) }
    val smbPool by lazy { SmbPool { servers.get(it) } }
    val local by lazy { LocalSource() }
    val transfers by lazy { TransferManager(app) }
    val clipboard by lazy { Clipboard() }
    val streamServer by lazy { SmbStreamServer() }

    private val smbSources = ConcurrentHashMap<String, SmbSource>()

    fun source(sourceId: String): FileSource =
        if (sourceId == Location.LOCAL) local
        else smbSources.getOrPut(sourceId) { SmbSource(smbPool, sourceId.removePrefix(Location.SMB_PREFIX)) }

    fun source(location: Location): FileSource = source(location.sourceId)
}
