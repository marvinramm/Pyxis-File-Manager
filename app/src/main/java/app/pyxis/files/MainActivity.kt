package app.pyxis.files

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import app.pyxis.files.ui.Navigator
import app.pyxis.files.ui.Screen
import app.pyxis.files.ui.browser.BrowserScreen
import app.pyxis.files.ui.home.HomeScreen
import app.pyxis.files.ui.settings.SettingsScreen
import app.pyxis.files.ui.theme.PyxisTheme
import app.pyxis.files.ui.transfers.TransfersScreen
import app.pyxis.files.ui.viewer.ImageViewer

class MainActivity : ComponentActivity() {
    private val navigator = Navigator()
    private val openTransfers = mutableStateOf(false)
    private val openPlayer = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        openTransfers.value = intent?.getBooleanExtra(EXTRA_OPEN_TRANSFERS, false) == true
        openPlayer.value = savedInstanceState == null && intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true
        setContent {
            val settings by Graph.settings.state.collectAsState()
            PyxisTheme(settings) {
                var pending by openTransfers
                LaunchedEffect(pending) {
                    if (pending) {
                        if (navigator.current != Screen.Transfers) navigator.push(Screen.Transfers)
                        pending = false
                    }
                }
                var player by openPlayer
                LaunchedEffect(player) {
                    if (player) {
                        if (navigator.current !is Screen.Player) navigator.push(Screen.Player(null))
                        player = false
                    }
                }
                AppRoot(navigator)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_TRANSFERS, false)) openTransfers.value = true
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) openPlayer.value = true
    }

    companion object {
        const val EXTRA_OPEN_TRANSFERS = "open_transfers"
        const val EXTRA_OPEN_PLAYER = "open_player"
    }
}

fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
    else ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

@Composable
fun AppRoot(navigator: Navigator) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var access by remember { mutableStateOf(hasStorageAccess(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) access = hasStorageAccess(context) }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // Ask for the notification permission when the first transfer starts, so progress and speed
    // show up in the status bar (Android 13+).
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        val jobs by Graph.transfers.jobs.collectAsState()
        var asked by remember { mutableStateOf(false) }
        LaunchedEffect(jobs.size) {
            if (jobs.isNotEmpty() && !asked &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                asked = true
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    CompositionLocalProvider(LocalNavigator provides navigator, LocalSnackbar provides snackbar) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box {
                if (!access) PermissionScreen { access = hasStorageAccess(context) }
                else AnimatedContent(
                    targetState = navigator.stack.size to navigator.current,
                    transitionSpec = {
                        val forward = targetState.first >= initialState.first
                        (fadeIn() + slideInHorizontally { if (forward) it / 8 else -it / 8 }) togetherWith
                            (fadeOut() + slideOutHorizontally { if (forward) -it / 8 else it / 8 })
                    },
                    contentKey = { System.identityHashCode(it.second) },
                    label = "nav",
                ) { (_, screen) ->
                    when (screen) {
                        Screen.Home -> HomeScreen()
                        Screen.Transfers -> TransfersScreen()
                        Screen.Settings -> SettingsScreen()
                        is Screen.Browser -> BrowserScreen(screen.state)
                        is Screen.Viewer -> ImageViewer(screen.images, screen.start, screen.readOnly)
                        is Screen.Editor -> app.pyxis.files.ui.editor.TextEditor(screen.item, screen.readOnly)
                        is Screen.Player -> app.pyxis.files.ui.player.PlayerScreen(screen.items, screen.start, screen.siblings)
                        is Screen.ArchiveView -> app.pyxis.files.ui.archive.ArchiveScreen(screen.state, screen.extractTo)
                        Screen.Trash -> app.pyxis.files.ui.trash.TrashScreen()
                        is Screen.Analyzer -> app.pyxis.files.ui.analyzer.AnalyzerScreen(screen.state)
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
            }
        }
    }
}

@Composable
private fun PermissionScreen(onResult: () -> Unit) {
    val context = LocalContext.current
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(112.dp).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.FolderSpecial, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(28.dp))
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.welcome_text), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + context.packageName))
                    runCatching { context.startActivity(intent) }
                        .onFailure { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                } else {
                    legacy.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(stringResource(R.string.grant_access)) }
    }
}
