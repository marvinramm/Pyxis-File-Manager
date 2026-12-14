package app.pyxis.files.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.pyxis.files.R
import app.pyxis.files.media.MetaGroup
import app.pyxis.files.media.MetadataCleaner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Checks files for location and personal data before they are shared. If any is found the
 * user can share cleaned copies instead; the originals are never changed.
 */
class ShareGuard internal constructor(private val context: Context, private val scope: CoroutineScope) {
    internal class Request(val files: List<Pair<File, String>>, val flagged: Map<File, Set<MetaGroup>>)

    internal var request by mutableStateOf<Request?>(null)
    internal var working by mutableStateOf(false)

    fun share(files: List<Pair<File, String>>) {
        if (files.isEmpty()) return
        scope.launch {
            val flagged = withContext(Dispatchers.IO) {
                files.mapNotNull { (file, _) ->
                    MetadataCleaner.scan(file).takeIf { found -> found.any { it.critical } }?.let { file to it }
                }.toMap()
            }
            if (flagged.isEmpty()) FileActions.share(context, files) else request = Request(files, flagged)
        }
    }

    internal fun shareAsIs(r: Request) {
        request = null
        FileActions.share(context, r.files)
    }

    internal fun shareCleaned(r: Request) {
        working = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val root = File(context.cacheDir, "share-clean")
                    // Copies from earlier shares: the receiving app had an hour to read them.
                    root.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3600_000 }?.forEach { it.deleteRecursively() }
                    val dir = File(root, System.currentTimeMillis().toString())
                    r.files.mapIndexed { i, (file, mime) ->
                        if (file !in r.flagged) return@mapIndexed file to mime
                        val copy = File(File(dir, i.toString()), file.name)
                        file.copyTo(copy, overwrite = true)
                        MetadataCleaner.clean(copy, SHARE_GROUPS)
                        copy to mime
                    }
                }
            }
            working = false
            request = null
            result.onSuccess { FileActions.share(context, it) }
                .onFailure { Toast.makeText(context, it.message ?: it.javaClass.simpleName, Toast.LENGTH_LONG).show() }
        }
    }

    companion object {
        /** What "Remove and share" strips: everything that points to a person, place or device; the date stays. */
        val SHARE_GROUPS = setOf(MetaGroup.LOCATION, MetaGroup.PERSONAL, MetaGroup.DEVICE)
    }
}

@Composable
fun rememberShareGuard(): ShareGuard {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember { ShareGuard(context, scope) }
}

@Composable
fun metaGroupLabel(group: MetaGroup): String = stringResource(
    when (group) {
        MetaGroup.LOCATION -> R.string.meta_group_location
        MetaGroup.DEVICE -> R.string.meta_group_device
        MetaGroup.PERSONAL -> R.string.meta_group_personal
        MetaGroup.DATE -> R.string.meta_group_date
    }
)

/** Shows the "hidden data found" question while [guard] has a pending share. */
@Composable
fun ShareGuardDialog(guard: ShareGuard) {
    val r = guard.request ?: return
    val groups = r.flagged.values.flatten().toSet().sortedBy { it.ordinal }
    AlertDialog(
        onDismissRequest = { if (!guard.working) guard.request = null },
        title = { Text(stringResource(R.string.share_check_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.share_check_text, r.flagged.size, r.files.size))
                Column {
                    groups.forEach { Text("•  " + metaGroupLabel(it), style = MaterialTheme.typography.bodyMedium) }
                }
                Text(stringResource(R.string.share_check_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (guard.working) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.removing_hidden_data), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { guard.shareCleaned(r) }, enabled = !guard.working) { Text(stringResource(R.string.share_clean)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { guard.shareAsIs(r) }, enabled = !guard.working) { Text(stringResource(R.string.share_as_is)) }
            }
        },
    )
}
