package app.pyxis.files.ui.player

import android.app.Activity
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import app.pyxis.files.player.PlayQueue
import app.pyxis.files.player.PlaybackService
import app.pyxis.files.ui.FileActions
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import kotlinx.coroutines.launch

/**
 * Plays videos and music from the device or a network share. Music keeps playing after leaving this
 * screen, videos stop. [items] is null to show what is already playing.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(items: List<FileItem>?, start: Int, siblings: List<FileItem>) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val activity = context as? Activity
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var current by remember { mutableStateOf(items?.getOrNull(start)) }
    var metadata by remember { mutableStateOf(MediaMetadata.EMPTY) }
    var error by remember { mutableStateOf<PlaybackException?>(null) }
    var bars by remember { mutableStateOf(true) }
    var wide by remember { mutableStateOf(false) }
    val video = current?.type != FileType.AUDIO
    BackHandler { nav.pop() }

    DisposableEffect(Unit) {
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                PlayQueue.find(player.currentMediaItem?.mediaId)?.let { current = it }
                metadata = player.mediaMetadata
                error = player.playerError
            }
        }
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            c.addListener(listener)
            if (items != null) {
                c.setMediaItems(PlayQueue.set(items, siblings), start, 0)
                c.prepare()
                c.play()
            } else {
                current = PlayQueue.find(c.currentMediaItem?.mediaId)
                metadata = c.mediaMetadata
                if (current == null) nav.pop()
            }
            controller = c
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            controller?.let { c ->
                c.removeListener(listener)
                if (current?.type != FileType.AUDIO) {
                    c.stop()
                    c.clearMediaItems()
                }
            }
            MediaController.releaseFuture(future)
        }
    }

    // Videos pause when Pyxis goes to the background; music goes on.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && current?.type != FileType.AUDIO) controller?.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Full screen: system bars follow the controls, the button turns the picture to landscape.
    DisposableEffect(bars, video) {
        val window = activity?.window
        if (window != null) {
            val insets = WindowCompat.getInsetsController(window, window.decorView)
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (bars || !video) insets.show(WindowInsetsCompat.Type.systemBars()) else insets.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (window != null) WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(wide) {
        activity?.requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    fun openElsewhere() {
        val item = current ?: return
        controller?.pause()
        if (FileActions.canStream(item)) FileActions.stream(context, item, choose = true)
        else scope.launch {
            runCatching { FileActions.openWith(context, java.io.File(item.location.path), item.mimeType) }
                .onFailure { snackbar.showSnackbar(it.message ?: it.javaClass.simpleName) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize().then(if (bars) Modifier.navigationBarsPadding() else Modifier),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    setShowSubtitleButton(true)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { bars = it == View.VISIBLE })
                    setFullscreenButtonClickListener { wide = it }
                }
            },
            update = { view ->
                if (view.player !== controller) {
                    view.player = controller
                    // Start with visible controls, so title and controls disappear together.
                    view.showController()
                }
                view.keepScreenOn = video
                // Music has nothing to look at behind the controls, so they stay.
                view.controllerShowTimeoutMs = if (video) 3500 else 0
                view.controllerHideOnTouch = video
                if (!video) view.showController()
            },
            onRelease = { it.player = null },
        )
        if (!video && error == null) Column(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 88.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (metadata.artworkData == null) Icon(Icons.Rounded.Audiotrack, null, Modifier.size(72.dp), tint = Color.White.copy(alpha = 0.7f))
            Spacer(Modifier.height(12.dp))
            Text(
                metadata.title?.toString() ?: current?.name.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            metadata.artist?.let { Text(it.toString(), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyLarge) }
        }
        if (bars || error != null) Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.4f)).statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Color.White) }
            Text(
                current?.name.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { openElsewhere() }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_with), tint = Color.White) }
        }
        if (controller == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        error?.let { e ->
            Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.8f)).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val network = e.errorCode in 2000..2999
                Text(
                    stringResource(if (network) R.string.player_error_read else R.string.player_error_format), color = Color.White,
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(16.dp))
                if (network) FilledTonalButton(onClick = { controller?.prepare() }) { Text(stringResource(R.string.retry)) }
                else FilledTonalButton(onClick = { openElsewhere() }) { Text(stringResource(R.string.open_with)) }
            }
        }
    }
}
