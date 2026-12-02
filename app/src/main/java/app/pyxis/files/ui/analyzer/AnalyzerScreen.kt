package app.pyxis.files.ui.analyzer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.Bucket
import app.pyxis.files.core.DuplicateGroup
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FolderNode
import app.pyxis.files.core.Format
import app.pyxis.files.core.ScanResult
import app.pyxis.files.core.StorageScanner
import app.pyxis.files.core.Location
import app.pyxis.files.media.AppStorage
import app.pyxis.files.media.AppStorageSummary
import app.pyxis.files.media.Volume
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.components.DeleteDialog
import app.pyxis.files.ui.components.FileIcon
import app.pyxis.files.ui.screenScope
import app.pyxis.files.ui.theme.TypeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** State of the storage analysis; lives in the back stack entry, results are cached per volume. */
class AnalyzerState(val volume: Volume) {
    private val scope = screenScope()
    var result by mutableStateOf<ScanResult?>(cache[volume.path])
        private set
    var scannedFiles by mutableIntStateOf(0)
        private set
    var currentDir by mutableStateOf("")
        private set
    var scanning by mutableStateOf(false)
        private set
    var tab by mutableIntStateOf(0)
    val drill = mutableStateListOf<FolderNode>()
    var duplicates by mutableStateOf<List<DuplicateGroup>?>(null)
        private set
    var dupProgress by mutableFloatStateOf(0f)
        private set
    private var job: Job? = null
    private var dupJob: Job? = null

    /** Per-app sizes (installed apps, data, cache); null until loaded or without usage access. */
    var apps by mutableStateOf<AppStorageSummary?>(null)
        private set
    var appAccess by mutableStateOf(false)
        private set
    var appsLoading by mutableStateOf(false)
        private set

    init {
        if (result == null) scan()
        refreshApps()
    }

    /** Re-checks usage access (e.g. after returning from the system settings) and loads app sizes. */
    fun refreshApps() {
        if (!volume.primary) return
        appAccess = AppStorage.hasAccess(Graph.app)
        if (!appAccess || appsLoading) return
        appsLoading = true
        scope.launch {
            apps = AppStorage.load(Graph.app)
            appsLoading = false
        }
    }

    fun scan() {
        job?.cancel()
        dupJob?.cancel()
        duplicates = null
        scanning = true
        scannedFiles = 0
        job = scope.launch {
            val ctx = coroutineContext
            val r = withContext(Dispatchers.IO) {
                StorageScanner.scan(volume.path, { !ctx.isActive }) { n, dir ->
                    scope.launch(Dispatchers.Main) { scannedFiles = n; currentDir = dir }
                }
            }
            cache[volume.path] = r
            result = r
            drill.clear()
            scanning = false
        }
    }

    fun loadDuplicates() {
        val r = result ?: return
        if (duplicates != null || dupJob?.isActive == true) return
        dupJob = scope.launch {
            val ctx = coroutineContext
            duplicates = withContext(Dispatchers.IO) {
                StorageScanner.findDuplicates(r, { !ctx.isActive }) { p -> scope.launch(Dispatchers.Main) { dupProgress = p } }
            }
        }
    }

    /** After deleting files, the cached numbers are outdated; rescan. */
    fun invalidate() {
        cache.remove(volume.path)
        apps = null
        scan()
        refreshApps()
    }

    fun dispose() = scope.cancel()

    companion object {
        private val cache = ConcurrentHashMap<String, ScanResult>()
    }
}

private fun Bucket.color(primary: Color, outline: Color): Color = when (this) {
    Bucket.IMAGES -> TypeColors.image
    Bucket.VIDEOS -> TypeColors.video
    Bucket.AUDIO -> TypeColors.audio
    Bucket.DOCUMENTS -> TypeColors.doc
    Bucket.APPS -> TypeColors.apk
    Bucket.ARCHIVES -> TypeColors.archive
    Bucket.OTHER -> primary
    Bucket.HIDDEN -> Color(0xFF64748B)
    Bucket.TRASH -> outline
}

@Composable
private fun Bucket.label(): String = stringResource(
    when (this) {
        Bucket.IMAGES -> R.string.cat_images
        Bucket.VIDEOS -> R.string.cat_videos
        Bucket.AUDIO -> R.string.cat_audio
        Bucket.DOCUMENTS -> R.string.cat_documents
        Bucket.APPS -> R.string.cat_apks
        Bucket.ARCHIVES -> R.string.cat_archives
        Bucket.OTHER -> R.string.other_files
        Bucket.HIDDEN -> R.string.hidden_folders
        Bucket.TRASH -> R.string.trash
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyzerScreen(state: AnalyzerState) {
    val nav = LocalNavigator.current
    var deleting by androidx.compose.runtime.remember { mutableStateOf<List<FileItem>?>(null) }
    BackHandler { if (state.tab == 0 && state.drill.isNotEmpty()) state.drill.removeAt(state.drill.lastIndex) else nav.pop() }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !state.appAccess) state.refreshApps()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(stringResource(R.string.storage_analysis))
                            Text(state.volume.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                    actions = {
                        IconButton(onClick = { nav.openFolder(Location.local(state.volume.path)) }) {
                            Icon(Icons.Rounded.Folder, stringResource(R.string.browse_files))
                        }
                        IconButton(onClick = { state.invalidate() }, enabled = !state.scanning) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh)) }
                    },
                )
                if (state.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
    ) { padding ->
        val r = state.result
        if (r == null || state.scanning) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(20.dp))
                Text(stringResource(R.string.analyzing), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.files_scanned, "%,d".format(state.scannedFiles)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    state.currentDir.removePrefix(state.volume.path), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Overview(state, r) }
            item {
                PrimaryScrollableTabRow(selectedTabIndex = state.tab, edgePadding = 8.dp) {
                    listOf(R.string.tab_folders, R.string.tab_apps, R.string.tab_largest, R.string.tab_duplicates).forEachIndexed { i, t ->
                        Tab(selected = state.tab == i, onClick = { state.tab = i; if (i == 3) state.loadDuplicates() }, text = { Text(stringResource(t)) })
                    }
                }
            }
            when (state.tab) {
                0 -> {
                    val node = state.drill.lastOrNull() ?: r.root
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (node === r.root) "/" else node.path.removePrefix(r.root.path),
                                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    Format.size(node.size) + " · " + stringResource(R.string.n_files, "%,d".format(node.files)),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FilledTonalButton(onClick = { nav.openFolder(Location.local(node.path)) }) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.open))
                            }
                        }
                    }
                    val looseFiles = node.size - node.children.sumOf { it.size }
                    items(node.sortedChildren().filter { it.size > 0 }, key = { it.path }) { child ->
                        UsageRow(
                            icon = { FolderBadge() }, name = child.name, size = child.size, total = node.size,
                            sub = stringResource(R.string.n_files, "%,d".format(child.files)),
                            onClick = { state.drill.add(child) }, chevron = child.children.isNotEmpty(),
                        )
                    }
                    if (looseFiles > 0) item {
                        UsageRow(
                            icon = { FolderBadge(files = true) }, name = stringResource(R.string.files_in_folder), size = looseFiles,
                            total = node.size, sub = null, onClick = { nav.openFolder(Location.local(node.path)) }, chevron = false,
                        )
                    }
                }
                1 -> appsTab(state)
                2 -> items(r.largestFiles, key = { it.location.path }) { f ->
                    UsageRow(
                        icon = { FileIcon(f, 40.dp) }, name = f.name, size = f.size, total = r.largestFiles.first().size,
                        sub = f.location.parent?.path?.removePrefix(state.volume.path)?.ifEmpty { "/" },
                        onClick = { f.location.parent?.let { nav.openFolder(it) } }, chevron = false,
                        trailing = { IconButton(onClick = { deleting = listOf(f) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete)) } },
                    )
                }
                else -> {
                    val dups = state.duplicates
                    if (dups == null) item {
                        Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            LinearProgressIndicator({ state.dupProgress }, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.finding_duplicates), style = MaterialTheme.typography.bodyMedium)
                        }
                    } else if (dups.isEmpty()) item {
                        Text(stringResource(R.string.no_duplicates), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge)
                    } else {
                        item {
                            Text(
                                stringResource(R.string.duplicates_summary, dups.size, Format.size(dups.sumOf { it.reclaimable })),
                                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        items(dups, key = { it.files.first().location.path }) { g -> DuplicateCard(g) { deleting = listOf(it) } }
                    }
                }
            }
        }
    }

    deleting?.let { items ->
        DeleteDialog(items, forcePermanent = false, onDismiss = { deleting = null }) { permanent ->
            Graph.transfers.delete(items, permanent)
            deleting = null
            state.invalidate()
        }
    }
}

private val ColorAppCode = Color(0xFF8E4EC6)
private val ColorAppData = Color(0xFF0EA5E9)
private val ColorAppCache = Color(0xFFEAB308)

@Composable
private fun Overview(state: AnalyzerState, r: ScanResult) {
    val volume = state.volume
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val systemColor = MaterialTheme.colorScheme.onSurfaceVariant
    val rest = (volume.used - r.scannedBytes).coerceAtLeast(0)
    val apps = state.apps?.takeIf { it.total > 0 }
    // Everything that isn't a file on shared storage: split into apps, app data, cache and Android itself.
    val restParts: List<Triple<Color, String, Long>> = if (apps != null) {
        val os = (rest - apps.total).coerceAtLeast(0)
        listOf(
            Triple(ColorAppCode, stringResource(R.string.apps_installed), apps.appBytes),
            Triple(ColorAppData, stringResource(R.string.app_data), apps.dataBytes),
            Triple(ColorAppCache, stringResource(R.string.app_cache), apps.cacheBytes),
            Triple(systemColor, stringResource(R.string.system_os), os),
        ).filter { it.third > 0 }
    } else if (rest > 0) listOf(Triple(systemColor, stringResource(R.string.system_and_apps), rest)) else emptyList()
    val segments = Bucket.entries.map { it to (r.buckets[it] ?: 0L) }.filter { it.second > 0 }.sortedByDescending { it.second }
    var expanded by androidx.compose.runtime.remember { mutableStateOf<Bucket?>(null) }
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Format.size(volume.used), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.of_total_free, Format.size(volume.total), Format.size(volume.free)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                val t = volume.total.coerceAtLeast(1).toFloat()
                segments.forEach { (b, v) -> Box(Modifier.weight((v / t).coerceAtLeast(0.003f)).fillMaxHeight().background(b.color(primary, outline))) }
                restParts.forEach { (c, _, v) -> Box(Modifier.weight((v / t).coerceAtLeast(0.003f)).fillMaxHeight().background(c)) }
                val free = volume.free / t
                if (free > 0.001f) Spacer(Modifier.weight(free))
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.section_files), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            segments.forEach { (b, v) ->
                val details = when (b) {
                    Bucket.OTHER -> r.otherByExtension.map { (ext, size) -> (if (ext.isEmpty()) stringResource(R.string.no_extension) else ".$ext") to size }
                    Bucket.HIDDEN -> r.hiddenFolders
                    else -> emptyList()
                }
                LegendRow(
                    b.color(primary, outline), b.label(), v, volume.used,
                    expandable = details.isNotEmpty(), expanded = expanded == b,
                    onClick = { expanded = if (expanded == b) null else b },
                )
                if (expanded == b) details.take(12).forEach { (name, size) -> DetailRow(name, size, v) }
            }
            if (restParts.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.section_apps_system), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                restParts.forEach { (c, label, v) -> LegendRow(c, label, v, volume.used) }
            }
            if (volume.primary && !state.appAccess) {
                Spacer(Modifier.height(10.dp))
                UsageAccessHint { AppStorage.requestAccess(context) }
            } else if (state.appsLoading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.scan_summary, "%,d".format(r.fileCount), "%,d".format(r.folderCount), "%.1f".format(r.durationMs / 1000.0)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun UsageAccessHint(onGrant: () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(R.string.usage_access_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.usage_access_text), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = onGrant) { Text(stringResource(R.string.grant_usage_access)) }
        }
    }
}

@Composable
private fun DetailRow(name: String, size: Long, parent: Long) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            "${Format.size(size)}  ·  ${"%.0f".format(size * 100.0 / parent.coerceAtLeast(1))} %",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Apps tab: every installed app with code, data and cache size. */
private fun androidx.compose.foundation.lazy.LazyListScope.appsTab(state: AnalyzerState) {
    val apps = state.apps
    when {
        !state.volume.primary -> item {
            Text(stringResource(R.string.apps_internal_only), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
        }
        !state.appAccess -> item {
            val context = LocalContext.current
            Box(Modifier.padding(16.dp)) { UsageAccessHint { AppStorage.requestAccess(context) } }
        }
        apps == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp)) }
        else -> {
            item {
                Text(
                    stringResource(R.string.apps_summary, apps.apps.size, Format.size(apps.total)),
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(apps.apps.filter { it.total > 0 }, key = { it.packageName }) { app ->
                val context = LocalContext.current
                UsageRow(
                    icon = { AppIcon(app.packageName) }, name = app.label, size = app.total, total = apps.apps.first().total,
                    sub = stringResource(R.string.app_sizes, Format.size(app.appBytes), Format.size(app.dataBytes), Format.size(app.cacheBytes)),
                    onClick = { AppStorage.openAppInfo(context, app.packageName) }, chevron = true,
                )
            }
        }
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    var bmp by androidx.compose.runtime.remember(packageName) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(packageName) {
        bmp = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(packageName).toBitmap(96, 96) }.getOrNull()
        }
    }
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
    }
}

@Composable
private fun LegendRow(
    color: Color, label: String, bytes: Long, used: Long,
    expandable: Boolean = false, expanded: Boolean = false, onClick: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(enabled = expandable, onClick = onClick).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (expandable) Icon(
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
            Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "${Format.size(bytes)}  ·  ${"%.1f".format(bytes * 100.0 / used.coerceAtLeast(1))} %",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FolderBadge(files: Boolean = false) {
    Box(
        Modifier.size(40.dp).clip(MaterialTheme.shapes.small).background(TypeColors.folder.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (files) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.Folder, null,
            tint = TypeColors.folder, modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun UsageRow(
    icon: @Composable () -> Unit, name: String, size: Long, total: Long, sub: String?, onClick: () -> Unit, chevron: Boolean,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(Format.size(size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                { (size.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f) },
                Modifier.fillMaxWidth().height(4.dp), drawStopIndicator = {},
            )
            if (sub != null) Text(
                sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (trailing != null) trailing()
        else if (chevron) Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.outlineVariant)
        else Spacer(Modifier.width(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuplicateCard(g: DuplicateGroup, onDelete: (FileItem) -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                FileIcon(g.files.first(), 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(g.files.first().name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.copies_reclaimable, g.files.size, Format.size(g.size), Format.size(g.reclaimable)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            g.files.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(start = 68.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        f.location.path.substringAfter("/0/", f.location.path), style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onDelete(f) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}
