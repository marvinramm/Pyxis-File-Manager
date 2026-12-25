package app.pyxis.files.ui.viewer

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Format
import app.pyxis.files.media.PhotoRotation
import app.pyxis.files.media.PhotoTiles
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import app.pyxis.files.ui.components.DeleteDialog
import app.pyxis.files.ui.components.PropertiesDialog
import app.pyxis.files.ui.components.Thumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Swipeable, zoomable image viewer for local and network images. [readOnly] is used for files inside archives. */
@Composable
fun ImageViewer(images: List<FileItem>, start: Int, readOnly: Boolean = false) {
    val nav = LocalNavigator.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val shareGuard = app.pyxis.files.ui.rememberShareGuard()
    val settings by Graph.settings.state.collectAsState()
    val items = remember { mutableStateListOf<FileItem>().apply { addAll(images) } }
    val pager = rememberPagerState(start) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var rotating by remember { mutableStateOf(false) }
    // Bumped after a rotation, because date and size of the file may stay the same.
    var version by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<FileItem?>(null) }
    var info by remember { mutableStateOf<FileItem?>(null) }
    BackHandler { nav.pop() }

    fun delete(item: FileItem, permanent: Boolean) {
        Graph.transfers.delete(listOf(item), permanent)
        if (items.size <= 1) nav.pop() else items.remove(item)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { items.getOrNull(it)?.location?.encode() ?: it }) { page ->
            items.getOrNull(page)?.let { ZoomableImage(it, version) { chrome = !chrome } }
        }
        val current = items.getOrNull(pager.currentPage)
        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Black.copy(alpha = 0.45f))))
                    .statusBarsPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(current?.name ?: "", color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${pager.currentPage + 1} / ${items.size}" + (current?.let { " · " + Format.size(it.size) } ?: ""),
                        color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        AnimatedVisibility(chrome && current != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            val item = current ?: return@AnimatedVisibility
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.75f))))
                    .navigationBarsPadding().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Action(Icons.Rounded.Share, stringResource(R.string.share)) {
                    scope.launch {
                        runCatching { if (item.location.isSmb) Graph.transfers.await(Graph.transfers.downloadForOpen(item)) else File(item.location.path) }
                            .onSuccess { shareGuard.share(listOf(it to item.mimeType)) }
                            .onFailure { snackbar.showSnackbar(it.message ?: it.javaClass.simpleName) }
                    }
                }
                if (!readOnly) {
                    val favorite = item.location.encode() in settings.favorites
                    Action(
                        if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        stringResource(if (favorite) R.string.remove_favorite else R.string.add_favorite),
                        tint = if (favorite) Color(0xFFFFC107) else Color.White,
                    ) { Graph.settings.toggleFavorite(item.location) }
                    if (PhotoRotation.supports(item)) {
                        if (rotating) Box(Modifier.padding(12.dp)) { CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White) }
                        else Action(Icons.Rounded.RotateRight, stringResource(R.string.rotate)) {
                            rotating = true
                            scope.launch {
                                runCatching { PhotoRotation.rotate(item, 90) }
                                    .onSuccess { new ->
                                        Thumbnails.forget(item)
                                        Graph.transfers.forgetDownload(item)
                                        val i = items.indexOfFirst { it.location == item.location }
                                        if (i >= 0) items[i] = new
                                        version++
                                    }
                                    .onFailure { launch { snackbar.showSnackbar(it.message ?: it.javaClass.simpleName) } }
                                rotating = false
                            }
                        }
                    }
                }
                Action(Icons.Rounded.Info, stringResource(R.string.properties)) { info = item }
                if (!readOnly) Action(Icons.Rounded.Delete, stringResource(R.string.delete)) {
                    if (settings.confirmDelete) deleting = item else delete(item, false)
                }
            }
        }
    }
    deleting?.let { item ->
        DeleteDialog(listOf(item), forcePermanent = false, onDismiss = { deleting = null }) { permanent ->
            deleting = null
            delete(item, permanent)
        }
    }
    info?.let { PropertiesDialog(listOf(it)) { info = null } }
    app.pyxis.files.ui.ShareGuardDialog(shareGuard)
}

@Composable
private fun Action(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, label, tint = tint) }
}

private class Loaded(val tiles: PhotoTiles, val overview: Bitmap)

/** The sharp part of a zoomed photo and where it belongs in the picture. */
private class Sharp(val area: Rect, val bitmap: Bitmap)

@Composable
private fun ZoomableImage(item: FileItem, version: Int, onTap: () -> Unit) {
    val context = LocalContext.current
    var loaded by remember(item, version) { mutableStateOf<Loaded?>(null) }
    var failed by remember(item, version) { mutableStateOf(false) }
    LaunchedEffect(item, version) {
        val result = withContext(Dispatchers.IO) {
            val max = (context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) } * 1.5f).toInt().coerceAtMost(4096)
            runCatching { PhotoTiles.open(item).let { Loaded(it, it.overview(max)!!) } }.getOrNull()
        }
        loaded = result
        failed = result == null
    }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(item, version) { mutableFloatStateOf(1f) }
    var offset by remember(item, version) { mutableStateOf(Offset.Zero) }
    val photo = loaded
    // Screen pixels per picture pixel when the whole photo fits the screen.
    val fit = if (photo == null || box == IntSize.Zero) 1f
    else minOf(box.width / photo.tiles.width.toFloat(), box.height / photo.tiles.height.toFloat())
    val maxScale = (2f / fit).coerceIn(6f, 40f)

    fun zoomTo(target: Float, center: Offset, pan: Offset = Offset.Zero) {
        val new = target.coerceIn(1f, maxScale)
        val c = center - Offset(box.width / 2f, box.height / 2f)
        val moved = c + pan - (c - offset) * (new / scale)
        scale = new
        // Keep the picture on the screen.
        val x = (((photo?.tiles?.width ?: 0) * fit * new - box.width) / 2).coerceAtLeast(0f)
        val y = (((photo?.tiles?.height ?: 0) * fit * new - box.height) / 2).coerceAtLeast(0f)
        offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
    }

    // Once the fingers rest, load the visible part in full resolution.
    var sharp by remember(item, version) { mutableStateOf<Sharp?>(null) }
    LaunchedEffect(photo, scale, offset, box) {
        if (photo == null || box == IntSize.Zero) return@LaunchedEffect
        val zoom = fit * scale
        if (scale <= 1f || photo.overview.width.toFloat() / photo.tiles.width >= minOf(zoom, 1f)) {
            sharp = null
            return@LaunchedEffect
        }
        delay(120)
        fun toPicture(screen: Float, size: Int, off: Float, full: Int) = (screen - size / 2f - off) / zoom + full / 2f
        val area = Rect(
            toPicture(0f, box.width, offset.x, photo.tiles.width).toInt().coerceIn(0, photo.tiles.width),
            toPicture(0f, box.height, offset.y, photo.tiles.height).toInt().coerceIn(0, photo.tiles.height),
            (toPicture(box.width.toFloat(), box.width, offset.x, photo.tiles.width).toInt() + 1).coerceIn(0, photo.tiles.width),
            (toPicture(box.height.toFloat(), box.height, offset.y, photo.tiles.height).toInt() + 1).coerceIn(0, photo.tiles.height),
        )
        val bitmap = withContext(Dispatchers.IO) { photo.tiles.region(area, zoom) }
        if (bitmap != null) sharp = Sharp(area, bitmap)
    }

    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(item, version, photo, box) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { if (scale > 1f) zoomTo(1f, it) else zoomTo(2.5f, it) },
                )
            }
            .pointerInput(item, version, photo, box) {
                // Pinch to zoom, pan only while zoomed - so swiping between images keeps working.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val multi = event.changes.count { it.pressed } > 1
                        if (multi || scale > 1f) {
                            val center = event.calculateCentroid(useCurrent = false)
                            if (center != Offset.Unspecified) zoomTo(scale * event.calculateZoom(), center, event.calculatePan())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            failed -> Icon(Icons.Rounded.BrokenImage, stringResource(R.string.failed), tint = Color.White.copy(alpha = 0.6f))
            photo == null -> CircularProgressIndicator(color = Color.White)
            else -> {
                Image(
                    photo.overview.asImageBitmap(), item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                    },
                )
                sharp?.let { part ->
                    val bitmap = remember(part) { part.bitmap.asImageBitmap() }
                    Canvas(Modifier.fillMaxSize()) {
                        val zoom = fit * scale
                        val left = (part.area.left - photo.tiles.width / 2f) * zoom + size.width / 2 + offset.x
                        val top = (part.area.top - photo.tiles.height / 2f) * zoom + size.height / 2 + offset.y
                        drawImage(
                            bitmap, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                            dstSize = IntSize((part.area.width() * zoom).roundToInt(), (part.area.height() * zoom).roundToInt()),
                        )
                    }
                }
            }
        }
    }
}
