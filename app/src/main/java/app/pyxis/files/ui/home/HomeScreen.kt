package app.pyxis.files.ui.home

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import app.pyxis.files.core.Format
import app.pyxis.files.core.Location
import app.pyxis.files.media.Category
import app.pyxis.files.media.MediaIndex
import app.pyxis.files.media.StorageBreakdown
import app.pyxis.files.media.Volume
import app.pyxis.files.smb.SmbServer
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.Screen
import app.pyxis.files.ui.components.ConfirmDialog
import app.pyxis.files.ui.components.FileIcon
import app.pyxis.files.ui.components.TransfersButton
import app.pyxis.files.ui.servers.DiscoverSheet
import app.pyxis.files.ui.servers.ServerDialog
import app.pyxis.files.ui.theme.TypeColors
import kotlinx.coroutines.launch

@Composable
fun categoryLabel(c: Category): String = stringResource(
    when (c) {
        Category.IMAGES -> R.string.cat_images
        Category.VIDEOS -> R.string.cat_videos
        Category.AUDIO -> R.string.cat_audio
        Category.DOCUMENTS -> R.string.cat_documents
        Category.DOWNLOADS -> R.string.cat_downloads
        Category.APKS -> R.string.cat_apks
        Category.ARCHIVES -> R.string.cat_archives
        Category.RECENT -> R.string.cat_recent
        Category.LARGE -> R.string.cat_large
        Category.FAVORITES -> R.string.cat_favorites
    }
)

private fun Category.icon(): ImageVector = when (this) {
    Category.IMAGES -> Icons.Rounded.Image
    Category.VIDEOS -> Icons.Rounded.Movie
    Category.AUDIO -> Icons.Rounded.Audiotrack
    Category.DOCUMENTS -> Icons.Rounded.Description
    Category.DOWNLOADS -> Icons.Rounded.Download
    Category.APKS -> Icons.Rounded.Android
    Category.ARCHIVES -> Icons.Rounded.FolderZip
    Category.RECENT -> Icons.Rounded.History
    Category.LARGE -> Icons.Rounded.Storage
    Category.FAVORITES -> Icons.Rounded.Star
}

private fun Category.color(): Color = when (this) {
    Category.IMAGES -> TypeColors.image
    Category.VIDEOS -> TypeColors.video
    Category.AUDIO -> TypeColors.audio
    Category.DOCUMENTS -> TypeColors.doc
    Category.DOWNLOADS -> TypeColors.folder
    Category.APKS -> TypeColors.apk
    Category.ARCHIVES -> TypeColors.archive
    Category.RECENT -> TypeColors.slides
    Category.LARGE -> TypeColors.code
    Category.FAVORITES -> TypeColors.folder
}

/** Data shown on the home screen; injectable so screenshots can be rendered with sample data. */
data class HomeData(
    val volumes: List<Volume>,
    val breakdown: StorageBreakdown?,
    val recent: List<FileItem>,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(preview: HomeData? = null) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val settings by Graph.settings.state.collectAsState()
    val servers by Graph.servers.servers.collectAsState()
    val snackbar = app.pyxis.files.ui.LocalSnackbar.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var data by remember { mutableStateOf(preview ?: HomeData(emptyList(), null, emptyList())) }
    // Bumped when a USB drive or SD card is plugged in, removed or finished checking.
    var mounts by remember { mutableIntStateOf(0) }
    if (preview == null) androidx.compose.runtime.DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, intent: android.content.Intent?) { mounts++ }
        }
        val filter = android.content.IntentFilter().apply {
            listOf(
                android.content.Intent.ACTION_MEDIA_MOUNTED, android.content.Intent.ACTION_MEDIA_UNMOUNTED,
                android.content.Intent.ACTION_MEDIA_EJECT, android.content.Intent.ACTION_MEDIA_REMOVED,
                android.content.Intent.ACTION_MEDIA_BAD_REMOVAL, android.content.Intent.ACTION_MEDIA_UNMOUNTABLE,
                android.content.Intent.ACTION_MEDIA_CHECKING,
            ).forEach { addAction(it) }
            addDataScheme("file")
        }
        androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    LaunchedEffect(mounts) {
        if (preview == null && mounts > 0) {
            // A drive changed: refresh the storage cards only.
            kotlinx.coroutines.delay(500)
            data = data.copy(volumes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { MediaIndex.volumes(context) })
        }
    }
    LaunchedEffect(preview) {
        if (preview != null) return@LaunchedEffect
        val vols = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { MediaIndex.volumes(context) }
        data = HomeData(vols, null, emptyList())
        val recent = MediaIndex.recent(context, 16)
        data = data.copy(recent = recent)
        val breakdown = MediaIndex.breakdown(context, vols.firstOrNull { it.primary })
        data = data.copy(breakdown = breakdown)
    }
    var editServer by remember { mutableStateOf<SmbServer?>(null) }
    var driveAction by remember { mutableStateOf<Pair<Volume, DriveAction>?>(null) }
    // Automatic update check: at most every 6 hours, and only for release builds.
    var showUpdate by remember { mutableStateOf(false) }
    LaunchedEffect(preview) {
        val s = Graph.settings.value
        if (preview != null || !s.autoUpdateCheck || !app.pyxis.files.update.Updater.isSupported(context)) return@LaunchedEffect
        if (System.currentTimeMillis() - s.lastUpdateCheck < 6 * 3600_000L) return@LaunchedEffect
        val info = app.pyxis.files.update.Updater.check(context.applicationContext)
        Graph.settings.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
        if (info != null && info.version != Graph.settings.value.skippedUpdate) showUpdate = true
        else app.pyxis.files.update.Updater.dismiss()
    }
    if (showUpdate) app.pyxis.files.ui.update.UpdateDialog(
        onDismiss = { showUpdate = false },
        onSkip = { info -> Graph.settings.update { it.copy(skippedUpdate = info.version) } },
    )
    driveAction?.let { (vol, action) -> DriveDialog(vol, action) { driveAction = null } }
    var showDiscover by remember { mutableStateOf(false) }
    var deleteServer by remember { mutableStateOf<SmbServer?>(null) }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    // Compact brand header: logo + name right at the top, no empty space above.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppLogo(34.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    TransfersButton()
                    IconButton(onClick = { nav.push(Screen.Settings) }) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings)) }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(data.volumes, key = { it.path }) { vol ->
                if (vol.readable) StorageCard(
                    vol, if (vol.primary) data.breakdown else null,
                    onDriveAction = if (vol.usb && vol.state == app.pyxis.files.media.VolumeState.READY) { a -> driveAction = vol to a } else null,
                ) {
                    // Drives without a media index open as a folder; the analysis is for built-in storage.
                    if (vol.usb) nav.openFolder(app.pyxis.files.core.Location.local(vol.path)) else nav.openAnalyzer(vol)
                } else UnreadableVolumeCard(vol)
            }
            item { QuickAccess(data.volumes.firstOrNull { it.primary }?.path) }
            item { CategoryGrid { nav.openCategory(it) } }

            item {
                SectionHeader(stringResource(R.string.network)) {
                    TextButton(onClick = { showDiscover = true }) {
                        Icon(Icons.Rounded.Radar, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.discover))
                    }
                    TextButton(onClick = { editServer = SmbServer(name = "", host = "") }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.add))
                    }
                }
            }
            if (servers.isEmpty()) item { EmptyNetworkCard { editServer = SmbServer(name = "", host = "") } }
            items(servers, key = { it.id }) { server ->
                ServerCard(
                    server,
                    onOpen = { nav.openFolder(Location.smb(server.id, server.rootPath)) },
                    onEdit = { editServer = server },
                    onDelete = { deleteServer = server },
                    onWake = app.pyxis.files.smb.WakeOnLan.parseMac(server.mac)?.let { mac ->
                        {
                            scope.launch {
                                val text = runCatching { app.pyxis.files.smb.WakeOnLan.wake(context, mac) }
                                    .fold({ context.getString(R.string.wake_sent, server.displayName) }, { it.message ?: it.javaClass.simpleName })
                                snackbar.showSnackbar(text)
                            }
                        }
                    },
                )
            }

            if (settings.bookmarks.isNotEmpty() || settings.favorites.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.bookmarks)) {} }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (settings.favorites.isNotEmpty()) AssistChip(
                            onClick = { nav.openCategory(Category.FAVORITES) },
                            label = { Text(stringResource(R.string.cat_favorites)) },
                            leadingIcon = { Icon(Icons.Rounded.Star, null, Modifier.size(18.dp)) },
                            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        )
                        settings.bookmarks.forEach { b ->
                            AssistChip(
                                onClick = { nav.openFolder(b.location) },
                                label = { Text(b.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(if (b.location.isSmb) Icons.Rounded.Lan else Icons.Rounded.Bookmark, null, Modifier.size(18.dp)) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            )
                        }
                    }
                }
            }

            if (data.recent.isNotEmpty()) {
                item {
                    SectionHeader(stringResource(R.string.cat_recent)) {
                        TextButton(onClick = { nav.openCategory(Category.RECENT) }) { Text(stringResource(R.string.show_all)) }
                    }
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(data.recent, key = { it.location.path }) { item -> RecentTile(item) { nav.openFolder(item.location.parent!!) } }
                    }
                }
            }
        }
    }

    editServer?.let { s -> ServerDialog(s, onDismiss = { editServer = null }) }
    if (showDiscover) DiscoverSheet(onDismiss = { showDiscover = false }) { host, name ->
        showDiscover = false
        editServer = SmbServer(name = name ?: host, host = host)
    }
    deleteServer?.let { s ->
        ConfirmDialog(
            stringResource(R.string.remove_server), stringResource(R.string.remove_server_text, s.displayName), stringResource(R.string.remove),
            onDismiss = { deleteServer = null },
        ) {
            Graph.servers.delete(s.id)
            Graph.smbPool.invalidate(s.id)
            deleteServer = null
        }
    }
}

/** The app icon (gradient tile + folder glyph), drawn from the launcher icon layers. */
@Composable
fun AppLogo(size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.size(size).clip(MaterialTheme.shapes.small).background(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF7C3AED), Color(0xFF06B6D4)))
        ),
    ) {
        Icon(
            androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), null,
            tint = Color.Unspecified, modifier = Modifier.fillMaxSize().graphicsLayerScale(1.5f),
        )
    }
}

private fun Modifier.graphicsLayerScale(s: Float) = this.then(androidx.compose.ui.Modifier.graphicsLayer { scaleX = s; scaleY = s })

/** Shortcuts: the main storage folder, Downloads, camera photos and the trash. */
@Composable
private fun QuickAccess(rootPath: String?) {
    val nav = LocalNavigator.current
    val root = rootPath ?: android.os.Environment.getExternalStorageDirectory().absolutePath
    val entries = listOf(
        Triple(Icons.Rounded.PhoneAndroid, stringResource(R.string.phone_storage)) { nav.openFolder(Location.local(root)) },
        Triple(Icons.Rounded.Download, stringResource(R.string.cat_downloads)) { nav.openCategory(Category.DOWNLOADS) },
        Triple(Icons.Rounded.PhotoCamera, stringResource(R.string.camera)) {
            val cam = java.io.File(root, "DCIM/Camera").takeIf { it.isDirectory } ?: java.io.File(root, "DCIM")
            nav.openFolder(Location.local(cam.absolutePath))
        },
        Triple(Icons.Rounded.Delete, stringResource(R.string.trash)) { nav.push(Screen.Trash) },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        entries.forEach { (icon, label, action) ->
            Card(
                onClick = action, modifier = Modifier.weight(1f),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, minLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        actions()
    }
}

enum class DriveAction { FORMAT, ERASE, WIPE }

/** Format (via Android's storage settings), erase all files, or erase and overwrite the free space. */
@Composable
private fun DriveDialog(vol: Volume, action: DriveAction, onDismiss: () -> Unit) {
    val context = LocalContext.current
    if (action == DriveAction.FORMAT) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.drive_format)) },
            text = { Text(stringResource(R.string.drive_format_text, vol.name)) },
            confirmButton = {
                TextButton(onClick = {
                    onDismiss()
                    val settings = android.content.Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
                    runCatching { context.startActivity(settings) }
                        .recoverCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
                }) { Text(stringResource(R.string.open_settings)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    val wipe = action == DriveAction.WIPE
    var understood by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (wipe) R.string.drive_wipe else R.string.drive_erase)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (wipe) R.string.drive_wipe_text else R.string.drive_erase_text, vol.name))
                if (wipe) {
                    // Typical USB 3 sticks write 30–100 MB/s; estimate with the slow end.
                    val seconds = (vol.free + vol.used) / (30L shl 20)
                    Text(
                        stringResource(R.string.drive_wipe_time, Format.size(vol.total), Format.duration(seconds)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { understood = !understood }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = understood, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.drive_erase_confirm, vol.name))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); Graph.transfers.eraseDrive(vol, overwrite = wipe) }, enabled = understood) {
                Text(stringResource(R.string.erase), color = if (understood) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A plugged-in drive Android can't read (e.g. NTFS) or is still checking. */
@Composable
private fun UnreadableVolumeCard(vol: Volume) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) { Icon(if (vol.usb) Icons.Rounded.Usb else Icons.Rounded.SdCard, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(vol.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(if (vol.state == app.pyxis.files.media.VolumeState.CHECKING) R.string.volume_checking else R.string.volume_unreadable),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageCard(vol: Volume, breakdown: StorageBreakdown?, onDriveAction: ((DriveAction) -> Unit)? = null, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when {
                            vol.primary -> Icons.Rounded.PhoneAndroid
                            vol.usb -> Icons.Rounded.Usb
                            else -> Icons.Rounded.SdCard
                        }, null, tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (vol.primary) stringResource(R.string.internal_storage) else vol.name,
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        stringResource(R.string.used_of, Format.size(vol.used), Format.size(vol.total)) +
                            if (vol.state == app.pyxis.files.media.VolumeState.READ_ONLY) " · " + stringResource(R.string.read_only) else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
                Text(
                    "${(vol.used * 100 / vol.total.coerceAtLeast(1))}%",
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (onDriveAction != null) Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.more), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.drive_format)) }, leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                            onClick = { menu = false; onDriveAction(DriveAction.FORMAT) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.drive_erase)) }, leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null) },
                            onClick = { menu = false; onDriveAction(DriveAction.ERASE) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.drive_wipe)) }, leadingIcon = { Icon(Icons.Rounded.DeleteForever, null) },
                            onClick = { menu = false; onDriveAction(DriveAction.WIPE) },
                        )
                    }
                } else Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(16.dp))
            val segments = if (breakdown != null) listOf(
                breakdown.images to TypeColors.image, breakdown.videos to TypeColors.video,
                breakdown.audio to TypeColors.audio, breakdown.documents to TypeColors.doc,
                breakdown.other to MaterialTheme.colorScheme.primary,
            ) else listOf(vol.used to MaterialTheme.colorScheme.primary)
            SegmentedBar(segments, vol.total)
            if (breakdown != null) {
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Legend(TypeColors.image, stringResource(R.string.cat_images), breakdown.images)
                    Legend(TypeColors.video, stringResource(R.string.cat_videos), breakdown.videos)
                    Legend(TypeColors.audio, stringResource(R.string.cat_audio), breakdown.audio)
                    Legend(TypeColors.doc, stringResource(R.string.cat_documents), breakdown.documents)
                    Legend(MaterialTheme.colorScheme.primary, stringResource(R.string.other), breakdown.other)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.tap_to_analyze), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun SegmentedBar(segments: List<Pair<Long, Color>>, total: Long) {
    Row(
        Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val t = total.coerceAtLeast(1).toFloat()
        segments.filter { it.first > 0 }.forEach { (v, c) ->
            Box(Modifier.weight((v / t).coerceAtLeast(0.004f)).fillMaxSize().background(c))
        }
        val free = 1f - segments.sumOf { it.first }.toFloat() / t
        if (free > 0.001f) Spacer(Modifier.weight(free))
    }
}

@Composable
private fun Legend(color: Color, label: String, bytes: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text("$label ${Format.size(bytes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun CategoryGrid(onOpen: (Category) -> Unit) {
    val cats = listOf(
        Category.IMAGES, Category.VIDEOS, Category.AUDIO, Category.DOCUMENTS,
        Category.APKS, Category.ARCHIVES, Category.LARGE, Category.RECENT,
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        cats.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { c ->
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.medium).combinedClickableCompat { onOpen(c) }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(52.dp).clip(MaterialTheme.shapes.large).background(c.color().copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(c.icon(), null, tint = c.color(), modifier = Modifier.size(26.dp)) }
                        Spacer(Modifier.height(6.dp))
                        Text(categoryLabel(c), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

@Composable
private fun EmptyNetworkCard(onAdd: () -> Unit) {
    Card(
        onClick = onAdd,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lan, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.add_smb_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.add_smb_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ServerCard(server: SmbServer, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onWake: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Lan, null, tint = MaterialTheme.colorScheme.onTertiaryContainer) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(server.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (server.encrypt) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                val who = when {
                    server.guest -> stringResource(R.string.guest)
                    server.username.isBlank() -> stringResource(R.string.anonymous)
                    else -> server.username
                }
                Text(
                    "smb://${server.host}${server.rootPath.takeIf { it != "/" } ?: ""} · $who",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (onWake != null) DropdownMenuItem(text = { Text(stringResource(R.string.wake)) }, leadingIcon = { Icon(Icons.Rounded.PowerSettingsNew, null) }, onClick = { menu = false; onWake() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.edit)) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.remove)) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun RecentTile(item: FileItem, onClick: () -> Unit) {
    Column(Modifier.width(112.dp).clip(MaterialTheme.shapes.medium).combinedClickableCompat(onClick)) {
        FileIcon(item, 112.dp)
        Spacer(Modifier.height(6.dp))
        Text(item.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (item.type == FileType.FOLDER) "" else Format.size(item.size),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
