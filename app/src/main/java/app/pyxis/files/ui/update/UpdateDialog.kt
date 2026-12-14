package app.pyxis.files.ui.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.pyxis.files.R
import app.pyxis.files.core.Format
import app.pyxis.files.update.UpdateInfo
import app.pyxis.files.update.UpdateState
import app.pyxis.files.update.Updater
import kotlinx.coroutines.launch

/**
 * Shows an available update with its release notes, the download progress and errors.
 * [onSkip] (only for the automatic check) hides this version until a newer one appears.
 */
@Composable
fun UpdateDialog(onDismiss: () -> Unit, onSkip: ((UpdateInfo) -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsState()
    val current = Updater.currentVersion(context)
    fun close() {
        Updater.dismiss()
        onDismiss()
    }
    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = ::close,
            title = { Text(stringResource(R.string.update_available, s.info.version)) },
            text = { Notes(current, s.info) },
            confirmButton = {
                TextButton(onClick = { scope.launch { Updater.downloadAndInstall(context.applicationContext, s.info) } }) {
                    Text(stringResource(R.string.update_install))
                }
            },
            dismissButton = {
                Row {
                    if (onSkip != null) TextButton(onClick = { onSkip(s.info); close() }) { Text(stringResource(R.string.update_skip)) }
                    TextButton(onClick = ::close) { Text(stringResource(R.string.update_later)) }
                }
            },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.update_downloading, s.info.version)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth())
                    Text("${(s.progress * 100).toInt()} %" + if (s.info.size > 0) " · " + Format.size(s.info.size) else "")
                }
            },
            // The download keeps going in the background; the dialog can be hidden.
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_hide)) } },
        )
        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = ::close,
            title = { Text(stringResource(R.string.update_ready, s.info.version)) },
            text = { Text(stringResource(R.string.update_ready_text)) },
            confirmButton = { TextButton(onClick = { Updater.install(context, s.apk) }) { Text(stringResource(R.string.update_install_now)) } },
            dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.update_later)) } },
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = ::close,
            title = { Text(stringResource(R.string.update_failed)) },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.close)) } },
            dismissButton = {
                TextButton(onClick = {
                    close()
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/marvinramm/Pyxis-File-Manager/releases/latest")))
                    }
                }) { Text(stringResource(R.string.update_open_page)) }
            },
        )
        else -> Unit
    }
}

@Composable
private fun Notes(current: String, info: UpdateInfo) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.update_versions, current, info.version) + if (info.size > 0) " · " + Format.size(info.size) else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (info.notes.isNotBlank()) {
            Text(
                // Release notes are Markdown; show them as plain text without the markup characters.
                info.notes.lines().joinToString("\n") { line ->
                    line.replace("**", "").replace(Regex("^#+\\s*"), "").replace(Regex("^- "), "•  ")
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
            )
        }
    }
}
