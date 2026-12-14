package app.pyxis.files

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import app.pyxis.files.media.StorageBreakdown
import app.pyxis.files.media.Volume
import app.pyxis.files.settings.AppSettings
import app.pyxis.files.settings.ThemeMode
import app.pyxis.files.settings.ViewMode
import app.pyxis.files.smb.SmbServer
import app.pyxis.files.transfer.JobKind
import app.pyxis.files.transfer.JobProgress
import app.pyxis.files.transfer.JobState
import app.pyxis.files.transfer.TransferJob
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import app.pyxis.files.ui.Navigator
import app.pyxis.files.ui.browser.BrowserScreen
import app.pyxis.files.ui.browser.BrowserState
import app.pyxis.files.ui.components.Thumbnails
import app.pyxis.files.ui.home.HomeData
import app.pyxis.files.ui.home.HomeScreen
import app.pyxis.files.ui.settings.SettingsScreen
import app.pyxis.files.ui.theme.PyxisTheme
import app.pyxis.files.ui.transfers.TransfersScreen
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import kotlin.random.Random

/**
 * Renders the real Compose screens with sample data into docs/screenshots.
 * Run with PYXIS_SCREENSHOTS=1 (the network shot additionally needs PYXIS_SMB_HOST with a guest share "Shared").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotRenderer {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val out = File(System.getProperty("user.dir"), "../docs/screenshots").apply { mkdirs() }

    private fun shoot(name: String, settings: AppSettings, content: @Composable () -> Unit) {
        assumeTrue(System.getenv("PYXIS_SCREENSHOTS") == "1")
        Graph.settings.update { settings }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val nav = Navigator()
            CompositionLocalProvider(LocalNavigator provides nav, LocalSnackbar provides androidx.compose.material3.SnackbarHostState()) {
                PyxisTheme(settings) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        StatusBar()
                        Box(Modifier.weight(1f)) { content() }
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.width(108.dp).height(4.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), MaterialTheme.shapes.small))
                        }
                    }
                }
            }
        }
        repeat(24) {
            Thread.sleep(120) // let IO work (listing, SMB) finish
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeBy(250)
        }
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    @Composable
    private fun StatusBar() {
        Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("9:41", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            listOf(Icons.Rounded.Wifi, Icons.Rounded.SignalCellularAlt, Icons.Rounded.BatteryFull).forEach {
                Icon(it, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(4.dp))
            }
        }
    }

    private val base = AppSettings(onboardingDone = true, dynamicColor = false)

    private fun sampleServers() {
        Graph.servers.save(SmbServer(id = "nas", name = "Home NAS", host = "192.168.178.20", share = "Shared", username = "media"))
        Graph.servers.save(SmbServer(id = "pc", name = "Studio PC", host = "192.168.178.35", username = "anna", encrypt = true))
        Graph.servers.save(SmbServer(id = "router", name = "Router USB", host = "fritz.box", guest = true))
    }

    /** Draws a simple landscape so image thumbnails look like photos. */
    private fun photo(seed: Int): Bitmap {
        val r = Random(seed)
        val w = 240
        val bmp = Bitmap.createBitmap(w, w, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val skies = listOf(0xFF1E3A8A to 0xFFF59E0B, 0xFF0EA5E9 to 0xFFE0F2FE, 0xFF4C1D95 to 0xFFF472B6, 0xFF0F766E to 0xFFA7F3D0, 0xFF1F2937 to 0xFF60A5FA)
        val (top, bottom) = skies[seed % skies.size]
        c.drawRect(0f, 0f, w.toFloat(), w.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, w.toFloat(), top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP)
        })
        c.drawCircle(w * (0.2f + r.nextFloat() * 0.6f), w * 0.35f, w * 0.09f, Paint().apply { color = 0xCCFFFFFF.toInt(); isAntiAlias = true })
        listOf(0xFF334155, 0xFF1E293B, 0xFF0F172A).forEachIndexed { i, col ->
            val p = Path().apply {
                moveTo(0f, w.toFloat())
                var x = 0f
                lineTo(0f, w * (0.55f + i * 0.12f))
                while (x < w) {
                    x += w * (0.15f + r.nextFloat() * 0.2f)
                    lineTo(x, w * (0.45f + i * 0.12f + r.nextFloat() * 0.15f))
                }
                lineTo(w.toFloat(), w.toFloat()); close()
            }
            c.drawPath(p, Paint().apply { color = col.toInt(); isAntiAlias = true; alpha = 200 + i * 20 })
        }
        return bmp
    }

    @Test
    fun home() {
        sampleServers()
        val dl = Environment.getExternalStorageDirectory()
        val recent = listOf("IMG_2041.jpg", "IMG_2038.jpg", "Boarding pass.pdf", "IMG_2017.jpg", "Song draft.m4a").mapIndexed { i, n ->
            FileItem(Location.local("${dl.path}/DCIM/$n"), n, false, listOf(3_400_000L, 2_900_000L, 184_000L, 4_100_000L, 6_200_000L)[i], 0)
        }
        recent.filter { it.name.endsWith(".jpg") }.forEachIndexed { i, it -> Thumbnails.prime(it, photo(i + 1)) }
        val vol = Volume("Internal storage", dl.path, free = 61_000_000_000, total = 256_000_000_000, primary = true)
        shoot("home", base) {
            HomeScreen(
                HomeData(
                    listOf(vol),
                    StorageBreakdown(images = 48_300_000_000, videos = 71_900_000_000, audio = 9_400_000_000, documents = 3_200_000_000, other = 62_200_000_000),
                    recent,
                )
            )
        }
    }

    @Test
    fun network() {
        assumeTrue(System.getenv("PYXIS_SMB_HOST") != null)
        Graph.servers.save(SmbServer(id = "nas", name = "Home NAS", host = System.getenv("PYXIS_SMB_HOST")!!, share = "Shared", guest = true))
        val state = BrowserState.forFolder(Location.smb("nas", "/Shared"))
        shoot("network", base.copy(accent = 0xFF0891B2)) { BrowserScreen(state) }
    }

    @Test
    fun gallery() {
        val dir = File(Environment.getExternalStorageDirectory(), "Pictures/Iceland 2026").apply { mkdirs() }
        val names = listOf("Glacier lagoon", "Black beach", "Aurora", "Waterfall", "Highlands", "Harbor", "Lava field", "Fjord", "Hot spring", "Sunrise", "Basalt", "Puffins")
        names.forEachIndexed { i, n ->
            val f = File(dir, "$n.jpg")
            FileOutputStream(f).use { photo(i + 3).compress(Bitmap.CompressFormat.JPEG, 80, it) }
            Thumbnails.prime(FileItem(Location.local(f.absolutePath), f.name, false, f.length(), f.lastModified(), f.isHidden), photo(i + 3))
        }
        BrowserState.volumePaths = listOf(Environment.getExternalStorageDirectory().absolutePath)
        val state = BrowserState.forFolder(Location.local(dir.absolutePath))
        shoot("gallery", base.copy(themeMode = ThemeMode.DARK, accent = 0xFF7C3AED, viewMode = ViewMode.GRID, gridColumns = 3)) {
            BrowserScreen(state)
        }
    }

    @Test
    fun transfers() {
        fun job(id: Int, kind: JobKind, name: String, target: String, p: JobProgress, size: Long = p.bytesTotal) =
            TransferJob(id, kind, listOf(FileItem(Location.smb("nas", "/Shared/$name"), name, false, size, 0)), null, target).apply { _progress.value = p }
        val jobs = listOf(
            job(1, JobKind.COPY, "Photos", "Home NAS", JobProgress(JobState.DONE, 2_310_000_000, 2_310_000_000, 412, 412, startedAt = 0, finishedAt = 21_000)),
            job(2, JobKind.OPEN, "Tax return 2025.pdf", "Download", JobProgress(JobState.DONE, 52_428_800, 52_428_800, 1, 1, startedAt = 0, finishedAt = 900)),
            job(3, JobKind.COPY, "phone-backup-2026-11.zip", "Backups", JobProgress(JobState.QUEUED)),
            job(4, JobKind.COPY, "Road Trip.mp4", "Download", JobProgress(JobState.RUNNING, 1_610_000_000, 2_147_483_648, 0, 1, "Road Trip.mp4", 108_000_000.0)),
            job(5, JobKind.COPY, "Northern Lights (4K).mkv", "Movies", JobProgress(JobState.RUNNING, 1_180_000_000, 4_718_592_000, 0, 1, "Northern Lights (4K).mkv", 96_500_000.0)),
        )
        shoot("transfers", base.copy(accent = 0xFF059669)) { TransfersScreen(jobs, app.pyxis.files.transfer.LinkInfo.Wifi(6, "802.11ax", false, "5", 1201, 1201, -54, false)) }
    }

    @Test
    fun analyzer() {
        val root = File(Environment.getExternalStorageDirectory(), "analyzer-demo").apply { deleteRecursively(); mkdirs() }
        fun sparse(path: String, size: Long) {
            val f = File(root, path); f.parentFile!!.mkdirs()
            java.io.RandomAccessFile(f, "rw").use { it.setLength(size) }
        }
        val gb = 1L shl 30
        val mb = 1L shl 20
        sparse("DCIM/Camera/VID_20261124.mp4", 9 * gb); sparse("DCIM/Camera/VID_20261102.mp4", 6 * gb)
        repeat(40) { sparse("DCIM/Camera/IMG_${2000 + it}.jpg", 330 * mb) }
        sparse("Movies/Northern Lights (4K).mkv", 4 * gb + 400 * mb); sparse("Movies/Road Trip.mp4", 2 * gb)
        repeat(30) { sparse("Music/Album $it.flac", 210 * mb) }
        sparse("Download/phone-backup-2026-11.zip", 3 * gb); sparse("Download/Tax return 2025.pdf", 52 * mb)
        repeat(12) { sparse("Pictures/Screenshots/Screenshot_$it.png", 6 * mb) }
        sparse("Documents/Projects/Report.pdf", 80 * mb); sparse("Android/media/com.whatsapp/Media/video.mp4", 2 * gb + 300 * mb)
        sparse("Download/Pyxis-1.0.0.apk", 3 * mb)
        repeat(20) { sparse("DCIM/.thumbnails/thumb_$it.jpg", 40 * mb) }
        sparse("Documents/backup.db", 900 * mb)
        val vol = Volume("Internal storage", root.absolutePath, free = 61 * gb, total = 238 * gb, primary = true)
        val state = app.pyxis.files.ui.analyzer.AnalyzerState(vol)
        shoot("analyzer", base.copy(accent = 0xFF4F46E5)) { app.pyxis.files.ui.analyzer.AnalyzerScreen(state) }
    }

    @Test
    fun share() {
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        listOf("Invoices", "Manuals", "Photos from Anna", "Tickets", "Wallpapers").forEach { File(dl, it).mkdirs() }
        Graph.servers.save(SmbServer(id = "nas", name = "Home NAS", host = "192.168.178.20", share = "Shared", username = "media"))
        val incoming = listOf(
            app.pyxis.files.transfer.TransferManager.Incoming(null, "IMG_2041.jpg", 3_400_000),
            app.pyxis.files.transfer.TransferManager.Incoming(null, "IMG_2042.jpg", 2_900_000),
            app.pyxis.files.transfer.TransferManager.Incoming(null, "Boarding pass.pdf", 184_000),
        )
        shoot("share", base.copy(accent = 0xFF0891B2)) { SaveScreen(incoming, onClose = {}, accessOverride = true) }
    }

    @Test
    fun settings() {
        shoot("settings", base.copy(themeMode = ThemeMode.DARK, accent = 0xFFEA580C, pureBlack = true)) { SettingsScreen() }
    }
}
