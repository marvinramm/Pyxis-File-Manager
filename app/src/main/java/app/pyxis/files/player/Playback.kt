package app.pyxis.files.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.pyxis.files.Graph
import app.pyxis.files.MainActivity
import app.pyxis.files.core.Chunk
import app.pyxis.files.core.ChunkReader
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException
import java.util.Locale

/** Turns files into media items; [items] is what the player currently knows. */
@OptIn(UnstableApi::class)
object PlayQueue {
    private const val SCHEME = "pyxis"
    private val subtitles = mapOf(
        "srt" to MimeTypes.APPLICATION_SUBRIP, "vtt" to MimeTypes.TEXT_VTT, "ass" to MimeTypes.TEXT_SSA, "ssa" to MimeTypes.TEXT_SSA,
    )

    @Volatile var items: List<FileItem> = emptyList()
        private set
    @Volatile private var media: Map<String, MediaItem> = emptyMap()

    fun find(mediaId: String?): FileItem? = items.firstOrNull { it.location.encode() == mediaId }
    fun resolve(mediaId: String): MediaItem? = media[mediaId]

    fun set(files: List<FileItem>, siblings: List<FileItem>): List<MediaItem> {
        items = files
        val list = files.map { item ->
            MediaItem.Builder()
                .setMediaId(item.location.encode())
                .setUri(uri(item))
                .setMediaMetadata(MediaMetadata.Builder().setDisplayTitle(item.name).build())
                .setSubtitleConfigurations(subtitlesFor(item, siblings).map { (file, language) ->
                    MediaItem.SubtitleConfiguration.Builder(uri(file)).setMimeType(subtitles[file.extension]).setLanguage(language).setLabel(file.name)
                        .setSelectionFlags(if (language == null || language == Locale.getDefault().language) C.SELECTION_FLAG_DEFAULT else 0).build()
                })
                .build()
        }
        media = list.associateBy { it.mediaId }
        return list
    }

    /** "Film.srt" and "Film.de.srt" belong to "Film.mkv"; the second one is German. */
    internal fun subtitlesFor(video: FileItem, siblings: List<FileItem>): List<Pair<FileItem, String?>> {
        val stem = video.name.substringBeforeLast('.')
        return siblings.filter { it.extension in subtitles }.mapNotNull { file ->
            val name = file.name.substringBeforeLast('.')
            when {
                name.equals(stem, ignoreCase = true) -> file to null
                name.startsWith("$stem.", ignoreCase = true) -> file to name.substring(stem.length + 1).takeIf { it.length in 2..3 }
                else -> null
            }
        }
    }

    private fun uri(item: FileItem): Uri =
        if (item.location.isSmb) Uri.Builder().scheme(SCHEME).authority("smb").appendPath(item.location.encode()).appendPath(item.name).build()
        else Uri.fromFile(File(item.location.path))

    fun location(uri: Uri): Location? = if (uri.scheme == SCHEME) uri.pathSegments.firstOrNull()?.let { Location.decode(it) } else null
}

/** Reads media from network shares with several requests in flight, like a download. */
@OptIn(UnstableApi::class)
private class ShareDataSource : BaseDataSource(true) {
    private var uri: Uri? = null
    private var reader: ChunkReader? = null
    private var chunk: Chunk? = null
    private var used = 0
    private var left = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        val location = PlayQueue.location(dataSpec.uri) ?: throw IOException("Unknown address")
        val r = guard { Graph.source(location).openReader(location.path, 1 shl 20, 4, dataSpec.position) }
        reader = r
        left = r.size - dataSpec.position
        if (left < 0) throw androidx.media3.datasource.DataSourceException(androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) left = minOf(left, dataSpec.length)
        transferStarted(dataSpec)
        return left
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left <= 0) return C.RESULT_END_OF_INPUT
        var c = chunk
        if (c == null || used >= c.length) {
            c = guard { reader?.read() } ?: return C.RESULT_END_OF_INPUT
            chunk = c
            used = 0
        }
        val n = minOf(length.toLong(), left, (c.length - used).toLong()).toInt()
        System.arraycopy(c.data, used, buffer, offset, n)
        used += n
        left -= n
        bytesTransferred(n)
        return n
    }

    /** The player retries after an [IOException]; anything else would stop it. */
    private fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(e.message ?: e.javaClass.simpleName, e)
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        val open = reader != null
        runCatching { reader?.close() }
        reader = null
        chunk = null
        used = 0
        uri = null
        if (open) transferEnded()
    }
}

/** Keeps music playing with a media notification while Pyxis is in the background. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val sources = DefaultDataSource.Factory(this, DataSource.Factory { ShareDataSource() })
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // No playback statistics, not even for the Android system.
            .setUsePlatformDiagnostics(false)
            .build()
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(object : MediaSession.Callback {
            // Addresses are not passed between controller and session, only ids. Unknown ids are ignored.
            override fun onAddMediaItems(
                mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
            ): ListenableFuture<MutableList<MediaItem>> =
                Futures.immediateFuture(mediaItems.mapNotNull { PlayQueue.resolve(it.mediaId) }.toMutableList())
        }).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
