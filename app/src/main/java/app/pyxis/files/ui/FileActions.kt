package app.pyxis.files.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import java.io.File

/** Opening and sharing files with other apps. */
object FileActions {

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    fun openLocal(context: Context, file: File, mime: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(context, file), mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        start(context, intent)
    }

    /** Streams a network media file to a player app through the local HTTP bridge. */
    fun stream(context: Context, item: FileItem, choose: Boolean = false) {
        val url = Graph.streamServer.urlFor(item)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(url), item.mimeType)
            .putExtra("title", item.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        start(context, if (choose) Intent.createChooser(intent, context.getString(R.string.open_with)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent)
    }

    fun canStream(item: FileItem) = item.location.isSmb && (item.type == FileType.VIDEO || item.type == FileType.AUDIO)

    fun openWith(context: Context, file: File, mime: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(context, file), mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(intent, context.getString(R.string.open_with)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun share(context: Context, files: List<Pair<File, String>>) {
        if (files.isEmpty()) return
        val uris = files.map { uriFor(context, it.first) }
        val mime = files.map { it.second }.distinct().singleOrNull() ?: "*/*"
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType(mime).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(intent, context.getString(R.string.share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, e.message ?: e.javaClass.simpleName, Toast.LENGTH_SHORT).show()
        }
    }
}
