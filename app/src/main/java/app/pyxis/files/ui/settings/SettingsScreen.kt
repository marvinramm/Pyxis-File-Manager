package app.pyxis.files.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import app.pyxis.files.BuildConfig
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.settings.Density
import app.pyxis.files.settings.Shape
import app.pyxis.files.settings.ThemeMode
import app.pyxis.files.settings.ViewMode
import app.pyxis.files.showThirdPartyNotices
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.servers.SwitchRow
import app.pyxis.files.ui.theme.AccentPresets
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val nav = LocalNavigator.current
    val s by Graph.settings.state.collectAsState()
    val context = LocalContext.current
    fun set(f: (app.pyxis.files.settings.AppSettings) -> app.pyxis.files.settings.AppSettings) = Graph.settings.update(f)
    BackHandler { nav.pop() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Section(stringResource(R.string.appearance)) {
                    Label(stringResource(R.string.theme))
                    Segmented(
                        listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark),
                        s.themeMode,
                    ) { v -> set { it.copy(themeMode = v) } }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SwitchRow(stringResource(R.string.dynamic_color), stringResource(R.string.dynamic_color_hint), s.dynamicColor) { v -> set { it.copy(dynamicColor = v) } }
                    }
                    val accentEnabled = !(s.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    Label(stringResource(R.string.accent_color))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                        items(AccentPresets) { c ->
                            Swatch(Color(c), selected = s.accent == c, enabled = accentEnabled) { set { it.copy(accent = c, dynamicColor = false) } }
                        }
                    }
                    HueSlider(s.accent, enabled = accentEnabled) { c -> set { it.copy(accent = c, dynamicColor = false) } }
                    SwitchRow(stringResource(R.string.pure_black), stringResource(R.string.pure_black_hint), s.pureBlack) { v -> set { it.copy(pureBlack = v) } }
                    Label(stringResource(R.string.corners))
                    Segmented(
                        listOf(Shape.SHARP to R.string.corners_sharp, Shape.ROUNDED to R.string.corners_rounded, Shape.EXTRA_ROUNDED to R.string.corners_extra),
                        s.shape,
                    ) { v -> set { it.copy(shape = v) } }
                    Label(stringResource(R.string.density))
                    Segmented(listOf(Density.COMFORTABLE to R.string.density_comfortable, Density.COMPACT to R.string.density_compact), s.density) { v ->
                        set { it.copy(density = v) }
                    }
                    Label(stringResource(R.string.default_view))
                    Segmented(listOf(ViewMode.LIST to R.string.view_list, ViewMode.GRID to R.string.view_grid), s.viewMode) { v -> set { it.copy(viewMode = v) } }
                    SliderRow(stringResource(R.string.grid_columns), s.gridColumns, 2..6) { v -> set { it.copy(gridColumns = v) } }
                }
            }
            item {
                Section(stringResource(R.string.language)) {
                    // Android 13+: per-app language in the system settings. Default = system language, fallback English.
                    val perApp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    val current = context.resources.configuration.locales[0]
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.language)) },
                        supportingContent = {
                            Text(
                                if (perApp) current.getDisplayName(current).replaceFirstChar { it.uppercase() }
                                else stringResource(R.string.language_hint_old)
                            )
                        },
                        leadingContent = { Icon(Icons.Rounded.Language, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = if (perApp) Modifier.clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:" + context.packageName))
                                )
                            }
                        } else Modifier,
                    )
                }
            }
            item {
                Section(stringResource(R.string.files)) {
                    SwitchRow(stringResource(R.string.show_hidden_files), null, s.showHidden) { v -> set { it.copy(showHidden = v) } }
                    SwitchRow(stringResource(R.string.folders_first), null, s.sort.foldersFirst) { v -> set { it.copy(sort = it.sort.copy(foldersFirst = v)) } }
                    SwitchRow(stringResource(R.string.confirm_delete), null, s.confirmDelete) { v -> set { it.copy(confirmDelete = v) } }
                    SwitchRow(stringResource(R.string.use_trash), stringResource(R.string.use_trash_hint, app.pyxis.files.core.Trash.RETENTION_DAYS), s.useTrash) { v ->
                        set { it.copy(useTrash = v) }
                    }
                    SwitchRow(stringResource(R.string.internal_viewer), stringResource(R.string.internal_viewer_hint), s.imagesInternal) { v -> set { it.copy(imagesInternal = v) } }
                    SwitchRow(stringResource(R.string.internal_player), stringResource(R.string.internal_player_hint), s.mediaInternal) { v -> set { it.copy(mediaInternal = v) } }
                    SwitchRow(stringResource(R.string.internal_editor), stringResource(R.string.internal_editor_hint), s.textInternal) { v -> set { it.copy(textInternal = v) } }
                    SwitchRow(stringResource(R.string.verify_copies), stringResource(R.string.verify_copies_hint), s.verifyCopies) { v -> set { it.copy(verifyCopies = v) } }
                }
            }
            item {
                Section(stringResource(R.string.network_performance)) {
                    SliderRow(stringResource(R.string.smb_pipeline), s.smbPipeline, 1..16, stringResource(R.string.smb_pipeline_hint)) { v -> set { it.copy(smbPipeline = v) } }
                    val chunks = listOf(256, 512, 1024, 2048, 4096, 8192)
                    SliderRow(
                        stringResource(R.string.smb_chunk), chunks.indexOf(s.smbChunkKb).coerceAtLeast(0), 0..chunks.lastIndex,
                        stringResource(R.string.smb_chunk_hint), format = { i -> if (chunks[i] >= 1024) "${chunks[i] / 1024} MB" else "${chunks[i]} KB" },
                    ) { i -> set { it.copy(smbChunkKb = chunks[i]) } }
                    SliderRow(stringResource(R.string.parallel_files), s.parallelFiles, 1..8, stringResource(R.string.parallel_files_hint)) { v -> set { it.copy(parallelFiles = v) } }
                    SwitchRow(stringResource(R.string.wifi_lock), stringResource(R.string.wifi_lock_hint), s.keepWifiAwake) { v -> set { it.copy(keepWifiAwake = v) } }
                    SwitchRow(stringResource(R.string.smb_thumbnails), stringResource(R.string.smb_thumbnails_hint), s.smbThumbnails) { v -> set { it.copy(smbThumbnails = v) } }
                }
            }
            item {
                Section(stringResource(R.string.updates)) {
                    if (app.pyxis.files.update.Updater.isSupported(context)) {
                        SwitchRow(stringResource(R.string.auto_update_check), stringResource(R.string.auto_update_check_hint), s.autoUpdateCheck) { v ->
                            set { it.copy(autoUpdateCheck = v) }
                        }
                        val updateState by app.pyxis.files.update.Updater.state.collectAsState()
                        var showUpdate by remember { mutableStateOf(false) }
                        val scope = rememberCoroutineScope()
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.check_for_updates)) },
                            supportingContent = {
                                Text(
                                    when (val u = updateState) {
                                        app.pyxis.files.update.UpdateState.Checking -> stringResource(R.string.update_checking)
                                        app.pyxis.files.update.UpdateState.UpToDate -> stringResource(R.string.update_up_to_date, BuildConfig.VERSION_NAME)
                                        is app.pyxis.files.update.UpdateState.Available -> stringResource(R.string.update_available, u.info.version)
                                        is app.pyxis.files.update.UpdateState.Downloading -> stringResource(R.string.update_downloading, u.info.version)
                                        is app.pyxis.files.update.UpdateState.Failed -> u.message
                                        else -> stringResource(R.string.update_current, BuildConfig.VERSION_NAME)
                                    }
                                )
                            },
                            leadingContent = { Icon(Icons.Rounded.SystemUpdate, null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                scope.launch {
                                    val info = app.pyxis.files.update.Updater.check(context.applicationContext)
                                    set { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
                                    if (info != null) showUpdate = true
                                }
                            },
                        )
                        if (showUpdate) app.pyxis.files.ui.update.UpdateDialog(onDismiss = { showUpdate = false })
                    } else {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.check_for_updates)) },
                            supportingContent = { Text(stringResource(R.string.update_debug_build)) },
                            leadingContent = { Icon(Icons.Rounded.SystemUpdate, null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
            }
            item {
                Section(stringResource(R.string.about)) {
                    ListItem(
                        headlineContent = { Text("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}") },
                        supportingContent = { Text(stringResource(R.string.about_text) + "\n" + stringResource(R.string.copyright)) },
                        leadingContent = { Icon(Icons.Rounded.Info, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.source_code)) },
                        supportingContent = { Text("github.com/marvinramm/Pyxis-File-Manager") },
                        leadingContent = { Icon(Icons.Rounded.Code, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/marvinramm/Pyxis-File-Manager")))
                            }
                        },
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.open_source_licenses)) },
                        leadingContent = { Icon(Icons.Rounded.Info, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { showThirdPartyNotices(context) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 8.dp))
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(vertical = 8.dp)) { content() }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segmented(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        options.forEachIndexed { i, (v, label) ->
            SegmentedButton(
                selected = v == selected,
                onClick = { onSelect(v) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(stringResource(label), maxLines = 1) }
        }
    }
}

@Composable
private fun Swatch(color: Color, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (enabled) color else color.copy(alpha = 0.35f))
            .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White)
    }
}

/** Free hue picker for any accent color. */
@Composable
private fun HueSlider(accent: Long, enabled: Boolean, onChange: (Long) -> Unit) {
    val hsl = remember(accent) { FloatArray(3).also { ColorUtils.colorToHSL(Color(accent).toArgb(), it) } }
    var hue by remember(accent) { mutableFloatStateOf(hsl[0]) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.custom_hue), style = MaterialTheme.typography.bodyMedium)
        Box(
            Modifier.fillMaxWidth().height(10.dp).padding(horizontal = 10.dp).clip(CircleShape).background(
                Brush.horizontalGradient((0..6).map { Color(ColorUtils.HSLToColor(floatArrayOf(it * 60f, 0.7f, 0.5f))) })
            )
        )
        Slider(
            value = hue, valueRange = 0f..359f, enabled = enabled,
            onValueChange = { hue = it },
            onValueChangeFinished = {
                onChange(ColorUtils.HSLToColor(floatArrayOf(hue, 0.7f.coerceAtLeast(hsl[1]), 0.48f)).toLong() and 0xFFFFFFFFL)
            },
        )
    }
}

@Composable
private fun SliderRow(title: String, value: Int, range: IntRange, hint: String? = null, format: (Int) -> String = { it.toString() }, onChange: (Int) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(format(v.toInt()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = v, onValueChange = { v = it }, valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0), onValueChangeFinished = { onChange(v.toInt()) },
        )
    }
    Spacer(Modifier.width(0.dp))
}
