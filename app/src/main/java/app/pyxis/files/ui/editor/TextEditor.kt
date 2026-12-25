package app.pyxis.files.ui.editor

import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.TextDocument
import app.pyxis.files.transfer.SafeWrite
import app.pyxis.files.ui.FileActions
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.LocalSnackbar
import app.pyxis.files.ui.browser.Message
import app.pyxis.files.ui.components.ConfirmDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Question { DISCARD, CHANGED_ELSEWHERE, CONVERT }

/** Small text editor for files on the device and on network shares. Keeps encoding and line ends. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditor(item: FileItem, readOnly: Boolean) {
    val nav = LocalNavigator.current
    val snackbar = LocalSnackbar.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var document by remember { mutableStateOf<TextDocument?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<Question?>(null) }
    /** The file as it was when it was read or last saved, to notice changes made by somebody else. */
    var known by remember { mutableStateOf(item) }
    var field by remember { mutableStateOf<EditText?>(null) }

    LaunchedEffect(item) {
        runCatching {
            withContext(Dispatchers.IO) {
                val source = Graph.source(item.location)
                val now = source.stat(item.location.path) ?: item
                now to TextDocument.decode(source.openInputStream(item.location.path).use { it.readBytes() })
            }
        }.onSuccess { (now, doc) ->
            known = now
            document = doc
            if (doc == null) error = context.getString(R.string.not_a_text_file)
        }.onFailure { error = it.message ?: it.javaClass.simpleName }
    }

    fun save(force: Boolean = false, convert: Boolean = false) {
        val doc = (document ?: return).let { if (convert) it.asUtf8() else it }
        val text = field?.text?.toString() ?: return
        val bytes = doc.encode(text)
        if (bytes == null) {
            question = Question.CONVERT
            return
        }
        saving = true
        scope.launch {
            runCatching {
                val source = Graph.source(item.location)
                val now = source.stat(item.location.path)
                if (!force && now != null && (now.lastModified != known.lastModified || now.size != known.size)) {
                    question = Question.CHANGED_ELSEWHERE
                    return@runCatching false
                }
                SafeWrite.write(item.location, bytes)
                known = source.stat(item.location.path) ?: known
                document = doc
                true
            }.onSuccess { saved ->
                if (saved) {
                    // Typing may have gone on while saving.
                    dirty = field?.text?.toString() != text
                    launch { snackbar.showSnackbar(context.getString(R.string.saved)) }
                }
            }.onFailure { launch { snackbar.showSnackbar(it.message ?: it.javaClass.simpleName) } }
            saving = false
        }
    }

    fun openElsewhere() {
        scope.launch {
            runCatching {
                val file = if (item.location.isSmb) Graph.transfers.await(Graph.transfers.downloadForOpen(item)) else java.io.File(item.location.path)
                FileActions.openWith(context, file, item.mimeType)
            }.onFailure { snackbar.showSnackbar(it.message ?: it.javaClass.simpleName) }
        }
    }

    BackHandler { if (dirty) question = Question.DISCARD else nav.pop() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text((if (dirty) "• " else "") + item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        document?.let {
                            Text(
                                it.charset.name() + (if (it.lineEnd == "\r\n") " · CRLF" else "") + (if (readOnly) " · " + stringResource(R.string.read_only) else ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (dirty) question = Question.DISCARD else nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    IconButton(onClick = { openElsewhere() }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_with)) }
                    if (!readOnly) IconButton(onClick = { save() }, enabled = dirty && !saving) {
                        if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Save, stringResource(R.string.save))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            val doc = document
            val color = MaterialTheme.colorScheme.onSurface.toArgb()
            when {
                error != null -> Message(Icons.Rounded.ErrorOutline, error!!, stringResource(R.string.open_with)) { openElsewhere() }
                doc == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        EditText(ctx).apply {
                            background = null
                            gravity = Gravity.TOP or Gravity.START
                            typeface = Typeface.MONOSPACE
                            textSize = 14f
                            val pad = (16 * resources.displayMetrics.density).toInt()
                            setPadding(pad, pad / 2, pad, pad)
                            // No suggestions or auto-correction: this is also used for config files and code.
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
                            isVerticalScrollBarEnabled = true
                            setHorizontallyScrolling(false)
                            setText(doc.text)
                            if (readOnly) {
                                keyListener = null
                                setTextIsSelectable(true)
                            }
                            doAfterTextChanged { dirty = true }
                            field = this
                        }
                    },
                    update = { it.setTextColor(color) },
                )
            }
        }
    }

    when (question) {
        Question.DISCARD -> ConfirmDialog(
            stringResource(R.string.discard_title), stringResource(R.string.discard_text), stringResource(R.string.discard),
            onDismiss = { question = null },
        ) { question = null; nav.pop() }
        Question.CHANGED_ELSEWHERE -> ConfirmDialog(
            stringResource(R.string.changed_elsewhere_title), stringResource(R.string.changed_elsewhere_text), stringResource(R.string.overwrite),
            onDismiss = { question = null },
        ) { question = null; save(force = true) }
        Question.CONVERT -> ConfirmDialog(
            stringResource(R.string.convert_title), stringResource(R.string.convert_text, document?.charset?.name() ?: ""), stringResource(R.string.save_as_utf8),
            onDismiss = { question = null },
        ) { question = null; save(convert = true) }
        null -> Unit
    }
}
