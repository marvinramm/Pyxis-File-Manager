package app.pyxis.files.media

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Size of one installed app as Android's storage settings report it. */
data class AppUsage(
    val packageName: String,
    val label: String,
    /** APK + native libs + compiled code. */
    val appBytes: Long,
    /** Private data without cache (includes the app's Android/data folder). */
    val dataBytes: Long,
    val cacheBytes: Long,
    val isSystem: Boolean,
) {
    val total: Long get() = appBytes + dataBytes + cacheBytes
}

data class AppStorageSummary(val apps: List<AppUsage>) {
    val appBytes: Long get() = apps.sumOf { it.appBytes }
    val dataBytes: Long get() = apps.sumOf { it.dataBytes }
    val cacheBytes: Long get() = apps.sumOf { it.cacheBytes }
    val total: Long get() = appBytes + dataBytes + cacheBytes
}

/**
 * Per-app storage via StorageStatsManager. Android only shares other apps' sizes when the user
 * grants "Usage access" to Pyxis, the same data the system storage settings show.
 */
object AppStorage {
    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun requestAccess(context: Context) {
        val withPackage = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + context.packageName))
        runCatching { context.startActivity(withPackage) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }
    }

    fun openAppInfo(context: Context, packageName: String) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    /** Loads the sizes of all installed apps on the internal storage. Null without usage access. */
    suspend fun load(context: Context): AppStorageSummary? = withContext(Dispatchers.IO) {
        if (!hasAccess(context)) return@withContext null
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        val pm = context.packageManager
        val user = Process.myUserHandle()
        val apps = pm.getInstalledApplications(0).mapNotNull { info ->
            runCatching {
                val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, info.packageName, user)
                AppUsage(
                    packageName = info.packageName,
                    label = info.loadLabel(pm).toString(),
                    appBytes = s.appBytes,
                    dataBytes = (s.dataBytes - s.cacheBytes).coerceAtLeast(0),
                    cacheBytes = s.cacheBytes,
                    isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                )
            }.getOrNull()
        }
        AppStorageSummary(apps.sortedByDescending { it.total })
    }
}
