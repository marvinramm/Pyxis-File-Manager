package app.pyxis.files.ui.viewer

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Format
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.components.Thumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Swipeable, zoomable image viewer for local and network images. */
@Composable
fun ImageViewer(images: List<FileItem>, start: Int) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shareGuard = app.pyxis.files.ui.rememberShareGuard()
    val pager = rememberPagerState(start) { images.size }
    var chrome by remember { mutableStateOf(true) }
    BackHandler { nav.pop() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            ZoomableImage(images[page]) { chrome = !chrome }
        }
        val current = images.getOrNull(pager.currentPage)
        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Box(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
                    .statusBarsPadding().padding(4.dp)
            ) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(current?.name ?: "", color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${pager.currentPage + 1} / ${images.size}" + (current?.let { " · " + Format.size(it.size) } ?: ""),
                            color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(onClick = {
                        val item = current ?: return@IconButton
                        scope.launch {
                            val file = if (item.location.isSmb) Graph.transfers.await(Graph.transfers.downloadForOpen(item)) else File(item.location.path)
                            shareGuard.share(listOf(file to item.mimeType))
                        }
                    }) { Icon(Icons.Rounded.Share, stringResource(R.string.share), tint = Color.White) }
                }
            }
        }
        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding())
        }
    }
    app.pyxis.files.ui.ShareGuardDialog(shareGuard)
}

@Composable
private fun ZoomableImage(item: FileItem, onTap: () -> Unit) {
    val context = LocalContext.current
    var bitmap by remember(item) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item) {
        bitmap = withContext(Dispatchers.IO) {
            val max = (context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) } * 1.5f).toInt().coerceAtMost(4096)
            runCatching {
                if (item.location.isSmb) {
                    val bytes = Graph.source(item.location).openInputStream(item.location.path).use { it.readBytes() }
                    Thumbnails.decodeBytes(bytes, max)
                } else Thumbnails.decodeFile(item.location.path, max)
            }.getOrNull()
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(item) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f },
                )
            }
            .pointerInput(item) {
                // Pinch to zoom, pan only while zoomed - so swiping between images keeps working.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val multi = event.changes.count { it.pressed } > 1
                        if (multi || scale > 1f) {
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            offset = if (scale == 1f) Offset.Zero else offset + pan
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp == null) CircularProgressIndicator(color = Color.White)
        else Image(
            bmp.asImageBitmap(), item.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            },
        )
    }
}
