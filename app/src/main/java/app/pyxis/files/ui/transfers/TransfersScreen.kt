package app.pyxis.files.ui.transfers

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.Format
import app.pyxis.files.transfer.JobKind
import app.pyxis.files.transfer.JobState
import app.pyxis.files.transfer.TransferJob
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.browser.Message

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(preview: List<TransferJob>? = null, previewLink: app.pyxis.files.transfer.LinkInfo? = null) {
    val nav = LocalNavigator.current
    val live by Graph.transfers.jobs.collectAsState()
    val jobs = preview ?: live
    BackHandler { nav.pop() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.transfers)) },
                navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = { Graph.transfers.clearFinished() }) { Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.clear_finished)) }
                },
            )
        },
    ) { padding ->
        if (jobs.isEmpty()) {
            Column(Modifier.padding(padding)) {
                Box(Modifier.padding(16.dp)) { LinkCard(previewLink) }
                Box(Modifier.weight(1f)) { Message(Icons.Rounded.SwapVert, stringResource(R.string.no_transfers)) }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "link") { LinkCard(previewLink) }
                items(jobs.reversed(), key = { it.id }) { JobCard(it) }
            }
        }
    }
}

private fun JobKind.icon(): ImageVector = when (this) {
    JobKind.COPY -> Icons.Rounded.ContentCopy
    JobKind.MOVE -> Icons.Rounded.DriveFileMove
    JobKind.DELETE -> Icons.Rounded.Delete
    JobKind.TRASH -> Icons.Rounded.Delete
    JobKind.COMPRESS -> Icons.Rounded.Archive
    JobKind.EXTRACT -> Icons.Rounded.Unarchive
    JobKind.OPEN -> Icons.Rounded.Download
    JobKind.CLEAN -> Icons.Rounded.LocationOff
    JobKind.ERASE -> Icons.Rounded.Delete
    JobKind.RENAME -> Icons.Rounded.DriveFileRenameOutline
}

@Composable
fun JobCard(job: TransferJob) {
    val p by job.progress.collectAsState()
    val verb = stringResource(
        when (job.kind) {
            JobKind.COPY -> R.string.job_copy
            JobKind.MOVE -> R.string.job_move
            JobKind.DELETE -> R.string.job_delete
            JobKind.TRASH -> R.string.job_trash
            JobKind.COMPRESS -> R.string.job_compress
            JobKind.EXTRACT -> R.string.job_extract
            JobKind.OPEN -> R.string.job_open
            JobKind.CLEAN -> R.string.job_clean
            JobKind.ERASE -> R.string.job_erase
            JobKind.RENAME -> R.string.rename
        }
    )
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (bg, fg) = when (p.state) {
                    JobState.FAILED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    JobState.DONE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                }
                Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(bg), contentAlignment = Alignment.Center) {
                    Icon(
                        when (p.state) {
                            JobState.DONE -> Icons.Rounded.CheckCircle
                            JobState.FAILED -> Icons.Rounded.ErrorOutline
                            else -> job.kind.icon()
                        }, null, tint = fg,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (job.items.size == 1) job.items[0].name else pluralStringResource(R.plurals.item_count, job.items.size, job.items.size),
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (job.kind == JobKind.DELETE || job.kind == JobKind.TRASH || job.kind == JobKind.CLEAN || job.kind == JobKind.RENAME) verb else if (job.kind == JobKind.ERASE) "$verb: ${job.targetLabel}" else "$verb → ${job.targetLabel}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (p.isActive && job.canPause) {
                    if (p.paused) IconButton(onClick = { Graph.transfers.resume(job.id) }) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.resume)) }
                    else IconButton(onClick = { Graph.transfers.pause(job.id) }) { Icon(Icons.Rounded.Pause, stringResource(R.string.pause)) }
                }
                if (p.isActive) IconButton(onClick = { Graph.transfers.cancel(job.id) }) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
                if (job.canContinue) {
                    IconButton(onClick = { Graph.transfers.continueJob(job.id) }) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.resume)) }
                    IconButton(onClick = { Graph.transfers.discard(job.id) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.discard)) }
                }
            }
            Spacer(Modifier.height(12.dp))
            when (p.state) {
                JobState.QUEUED -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
                    Spacer(Modifier.height(8.dp))
                    Status(stringResource(if (p.paused) R.string.paused else R.string.queued))
                }
                JobState.RUNNING -> {
                    if (p.bytesTotal > 0 || p.filesTotal > 0) {
                        LinearProgressIndicator({ p.fraction }, Modifier.fillMaxWidth().height(6.dp), strokeCap = StrokeCap.Round)
                    } else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp), strokeCap = StrokeCap.Round)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Status(
                            if (p.bytesTotal > 0) "${Format.size(p.bytesDone)} / ${Format.size(p.bytesTotal)}"
                            else "${p.filesDone} / ${p.filesTotal}",
                            Modifier.weight(1f),
                        )
                        if (p.paused) Status(stringResource(R.string.paused), color = MaterialTheme.colorScheme.tertiary)
                        else if (p.bytesPerSecond > 0) Status(
                            Format.speed(p.bytesPerSecond) + if (p.etaSeconds >= 0) " · " + Format.duration(p.etaSeconds) else "",
                        )
                    }
                    if (p.current.isNotEmpty()) Status(p.current, maxLines = 1)
                }
                JobState.DONE -> {
                    val secs = p.activeSeconds
                    Status(
                        p.note ?: if (p.bytesTotal > 0) stringResource(R.string.done_summary, Format.size(p.bytesTotal), Format.duration(secs.toLong()), Format.speed(p.averageSpeed))
                        else stringResource(R.string.done)
                    )
                }
                JobState.FAILED -> Status(p.error ?: stringResource(R.string.failed), color = MaterialTheme.colorScheme.error)
                JobState.CANCELLED -> Status(stringResource(R.string.cancelled))
            }
        }
    }
}

@Composable
private fun Status(text: String, modifier: Modifier = Modifier, maxLines: Int = 2, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}
