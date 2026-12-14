package app.pyxis.files.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.pyxis.files.R
import app.pyxis.files.ui.FileActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val size: Long,
    val sha256Url: String?,
    val pageUrl: String,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Ready(val info: UpdateInfo, val apk: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Looks for new releases on GitHub and installs them. The APK is checked against the published
 * SHA-256 and must be signed with the same key as the installed app; Android's installer then
 * asks the user to confirm. Nothing but the request for the latest release is sent to GitHub.
 */
object Updater {
    private const val REPO = "marvinramm/Pyxis-File-Manager"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Debug builds are a separate app (".debug") and can't be updated by a release APK. */
    fun isSupported(context: Context): Boolean = !context.packageName.endsWith(".debug")

    fun currentVersion(context: Context): String =
        runCatching { packageInfo(context, 0).versionName }.getOrNull().orEmpty().substringBefore('-')

    fun dismiss() {
        if (_state.value !is UpdateState.Downloading) _state.value = UpdateState.Idle
    }

    /** Asks GitHub for the latest release. Returns it if it is newer than the installed version. */
    suspend fun check(context: Context): UpdateInfo? {
        if (_state.value is UpdateState.Downloading) return null
        _state.value = UpdateState.Checking
        return try {
            val info = withContext(Dispatchers.IO) { fetchLatest() }
            if (info != null && compare(info.version, currentVersion(context)) > 0) {
                _state.value = UpdateState.Available(info)
                info
            } else {
                _state.value = UpdateState.UpToDate
                null
            }
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            null
        }
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Pyxis-File-Manager")
        setRequestProperty("Accept", "application/vnd.github+json")
    }

    private fun fetchLatest(): UpdateInfo? {
        val conn = open(API)
        try {
            if (conn.responseCode == 404) return null // no release yet
            if (conn.responseCode != 200) throw java.io.IOException("GitHub: HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
            val assets = json.getJSONArray("assets")
            var apk: JSONObject? = null
            var sha: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.getString("name")
                when {
                    name.endsWith(".apk") -> apk = a
                    name.endsWith(".apk.sha256") -> sha = a.getString("browser_download_url")
                }
            }
            apk ?: return null
            return UpdateInfo(
                version = json.getString("tag_name").removePrefix("v"),
                // The installation footer of the release notes is for the web page, not the dialog.
                notes = json.optString("body").substringBefore("\n---").trim(),
                apkUrl = apk.getString("browser_download_url"),
                apkName = apk.getString("name"),
                size = apk.optLong("size"),
                sha256Url = sha,
                pageUrl = json.optString("html_url"),
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads and verifies the APK, then starts the installation. */
    suspend fun downloadAndInstall(context: Context, info: UpdateInfo) {
        if (_state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Downloading(info, 0f)
        try {
            val apk = withContext(Dispatchers.IO) { download(context, info) }
            _state.value = UpdateState.Ready(info, apk)
            install(context, apk)
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun download(context: Context, info: UpdateInfo): File {
        val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val target = File(dir, info.apkName)
        val digest = MessageDigest.getInstance("SHA-256")
        val conn = open(info.apkUrl).apply { setRequestProperty("Accept", "application/octet-stream") }
        try {
            if (conn.responseCode != 200) throw java.io.IOException("Download: HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (total > 0) _state.value = UpdateState.Downloading(info, (done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        info.sha256Url?.let { url ->
            val expected = open(url).let { c ->
                try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
            }.trim().substringBefore(' ').lowercase()
            if (expected.length == 64 && expected != actual) {
                target.delete()
                throw SecurityException(context.getString(R.string.update_checksum_failed))
            }
        }
        verifySignature(context, target)
        return target
    }

    /** The update must come from the same developer key as the installed app. */
    private fun verifySignature(context: Context, apk: File) {
        val pm = context.packageManager
        val flags = SIGNATURE_FLAGS
        @Suppress("DEPRECATION")
        val archive = pm.getPackageArchiveInfo(apk.path, flags)
        if (archive == null || archive.packageName != context.packageName) {
            apk.delete()
            throw SecurityException(context.getString(R.string.update_wrong_app))
        }
        val installed = certs(packageInfo(context, flags))
        val update = certs(archive)
        if (installed.isEmpty() || update.isEmpty() || installed.intersect(update).isEmpty()) {
            apk.delete()
            throw SecurityException(context.getString(R.string.update_wrong_signature))
        }
    }

    @Suppress("DEPRECATION")
    private val SIGNATURE_FLAGS: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun certs(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val s = info.signingInfo ?: return emptySet()
            if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory
        } else info.signatures
        return sigs.orEmpty().map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun packageInfo(context: Context, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else context.packageManager.getPackageInfo(context.packageName, flags)

    /**
     * Hands the verified APK to Android's installer. If Pyxis may not install apps yet, the
     * system page for that permission opens first; tapping "Install" again afterwards continues.
     */
    fun install(context: Context, apk: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            return
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileActions.uriFor(context, apk), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Compares "1.10.0" and "1.9.2" numerically. */
    fun compare(a: String, b: String): Int {
        val x = a.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }
}
