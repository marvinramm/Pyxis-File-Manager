package app.pyxis.files.ui.home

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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SdCard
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
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
    Category.RECENT, Category.LARGE -> Icons.Rounded.Storage
}

private fun Category.color(): Color = when (this) {
    Category.IMAGES -> TypeColors.image
    Category.VIDEOS -> TypeColors.video
    Category.AUDIO -> TypeColors.audio
    Category.DOCUMENTS -> TypeColors.doc
    Category.DOWNLOADS -> TypeColors.folder
    Category.APKS -> TypeColors.apk
    Category.ARCHIVES -> TypeColors.archive
    Category.RECENT -> TypeColors.code
    Category.LARGE -> TypeColors.code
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
    var data by remember { mutableStateOf(preview ?: HomeData(emptyList(), null, emptyList())) }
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
    var showDiscover by remember { mutableStateOf(false) }
    var deleteServer by remember { mutableStateOf<SmbServer?>(null) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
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
                StorageCard(vol, if (vol.primary) data.breakdown else null) { nav.openFolder(Location.local(vol.path)) }
            }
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
                )
            }

            if (settings.bookmarks.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.bookmarks)) {} }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

@Composable
private fun SectionHeader(title: String, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        actions()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageCard(vol: Volume, breakdown: StorageBreakdown?, onClick: () -> Unit) {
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
                    Icon(if (vol.primary) Icons.Rounded.PhoneAndroid else Icons.Rounded.SdCard, null, tint = MaterialTheme.colorScheme.onPrimary)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (vol.primary) stringResource(R.string.internal_storage) else vol.name,
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        stringResource(R.string.used_of, Format.size(vol.used), Format.size(vol.total)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
                Text(
                    "${(vol.used * 100 / vol.total.coerceAtLeast(1))}%",
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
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
        Category.DOWNLOADS, Category.APKS, Category.ARCHIVES, Category.LARGE,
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
private fun ServerCard(server: SmbServer, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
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
