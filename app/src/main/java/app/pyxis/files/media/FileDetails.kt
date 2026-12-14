package app.pyxis.files.media

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import app.pyxis.files.core.Format
import java.io.File
import java.text.DateFormat
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipFile
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One line in the properties dialog: a string resource for the label and the value. */
data class Detail(val label: Int, val value: String)

/**
 * Reads format-specific details for the properties dialog: duration, resolution, codecs and
 * tags for audio/video; size, camera and exposure for photos; pages, app info, archive
 * contents and line counts for other well-known formats. Network files are read through
 * the loopback streaming server, so only the parts a parser needs are fetched.
 */
object FileDetails {
    fun read(context: Context, item: FileItem): List<Detail> = runCatching {
        when (item.type) {
            FileType.VIDEO, FileType.AUDIO -> media(item)
            FileType.IMAGE -> image(item)
            FileType.PDF -> pdf(item)
            FileType.APK -> apk(context, item)
            FileType.ARCHIVE -> archive(context, item)
            FileType.TEXT, FileType.CODE -> text(item)
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    private fun localFile(item: FileItem): File? = if (item.location.isSmb) null else File(item.location.path).takeIf { it.canRead() }

    private fun uri(item: FileItem): String = localFile(item)?.path ?: Graph.streamServer.urlFor(item)

    // ------------------------------------------------------------------ audio / video

    private fun media(item: FileItem): List<Detail> {
        val out = mutableListOf<Detail>()
        val src = uri(item)
        val r = MediaMetadataRetriever()
        var width = 0
        var height = 0
        var durationMs = 0L
        try {
            if (src.startsWith("http")) r.setDataSource(src, emptyMap()) else r.setDataSource(src)
            fun key(k: Int) = runCatching { r.extractMetadata(k) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            durationMs = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            if (durationMs > 0) out += Detail(R.string.meta_duration, Format.duration((durationMs / 1000.0).roundToLong()))
            width = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) width = height.also { height = width }
            if (width > 0 && height > 0) out += Detail(R.string.meta_resolution, resolution(width, height))
            val frames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) key(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0 else 0
            val videoTrack = tracks(src)
            val fps = videoTrack.fps ?: if (frames > 0 && durationMs > 0) frames * 1000.0 / durationMs else null
            if (fps != null && fps > 0) out += Detail(R.string.meta_frame_rate, DecimalFormat("0.##").format(fps) + " fps")
            videoTrack.video?.let { codec ->
                val hdr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) when (key(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull()) {
                    MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10"
                    MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
                    else -> null
                } else null
                out += Detail(R.string.meta_video_codec, listOfNotNull(codec, hdr).joinToString(" · "))
            }
            videoTrack.audio.firstOrNull()?.let { a ->
                val bits = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) key(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.let { "$it bit" } else null
                out += Detail(R.string.meta_audio, listOfNotNull(a.codec, a.sampleRate?.let { DecimalFormat("0.#").format(it / 1000.0) + " kHz" }, bits, a.channels?.let(::channels)).joinToString(" · "))
            }
            if (videoTrack.audio.size > 1) {
                out += Detail(R.string.meta_audio_tracks, "${videoTrack.audio.size}" + languages(videoTrack.audio.mapNotNull { it.language }))
            }
            if (videoTrack.subtitles.isNotEmpty()) {
                out += Detail(R.string.meta_subtitles, "${videoTrack.subtitles.size}" + languages(videoTrack.subtitles))
            }
            val bitrate = key(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                ?: if (durationMs > 0 && item.size > 0) item.size * 8000 / durationMs else null
            if (bitrate != null && bitrate > 0) out += Detail(R.string.meta_bitrate, bitrate(bitrate))

            key(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { out += Detail(R.string.meta_title, it) }
            key(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let { out += Detail(R.string.meta_artist, it) }
            key(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { out += Detail(R.string.meta_album, it) }
            key(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.let { out += Detail(R.string.meta_album_artist, it) }
            key(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.let { out += Detail(R.string.meta_track, it) }
            key(MediaMetadataRetriever.METADATA_KEY_YEAR)?.takeIf { it != "0" }?.let { out += Detail(R.string.meta_year, it) }
            key(MediaMetadataRetriever.METADATA_KEY_GENRE)?.let { out += Detail(R.string.meta_genre, genre(it)) }
            key(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.let { out += Detail(R.string.meta_composer, it) }
            if (item.type == FileType.VIDEO) {
                key(MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::mediaDate)?.let { out += Detail(R.string.meta_recorded, it) }
                key(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::iso6709)?.let { out += Detail(R.string.meta_gps, it) }
            }
        } finally {
            runCatching { r.release() }
        }
        return out
    }

    private class Tracks(val video: String?, val fps: Double?, val audio: List<AudioTrack>, val subtitles: List<String>)
    private class AudioTrack(val codec: String, val sampleRate: Int?, val channels: Int?, val language: String?)

    private fun tracks(src: String): Tracks {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(src)
            var video: String? = null
            var fps: Double? = null
            val audio = mutableListOf<AudioTrack>()
            val subs = mutableListOf<String>()
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                val lang = f.str(MediaFormat.KEY_LANGUAGE)?.takeIf { it != "und" }
                when {
                    mime.startsWith("video/") && video == null -> {
                        video = codecName(mime)
                        fps = f.num(MediaFormat.KEY_FRAME_RATE)
                    }
                    mime.startsWith("audio/") -> audio += AudioTrack(
                        codecName(mime), f.num(MediaFormat.KEY_SAMPLE_RATE)?.toInt(), f.num(MediaFormat.KEY_CHANNEL_COUNT)?.toInt(), lang,
                    )
                    mime.startsWith("text/") || mime.contains("subrip") || mime.contains("cea-") || mime.contains("vtt") -> subs += (lang ?: "")
                }
            }
            return Tracks(video, fps, audio, subs.filter { it.isNotEmpty() }.ifEmpty { subs })
        } catch (_: Throwable) {
            return Tracks(null, null, emptyList(), emptyList())
        } finally {
            runCatching { ex.release() }
        }
    }

    private fun MediaFormat.str(key: String): String? = runCatching { if (containsKey(key)) getString(key) else null }.getOrNull()

    private fun MediaFormat.num(key: String): Double? {
        if (!containsKey(key)) return null
        return runCatching { getInteger(key).toDouble() }.recoverCatching { getFloat(key).toDouble() }.getOrNull()
    }

    private fun codecName(mime: String): String = when (mime.lowercase()) {
        "video/avc" -> "H.264 (AVC)"
        "video/hevc" -> "H.265 (HEVC)"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/mp4v-es" -> "MPEG-4"
        "video/mpeg2" -> "MPEG-2"
        "video/3gpp" -> "H.263"
        "video/dolby-vision" -> "Dolby Vision"
        "audio/mp4a-latm" -> "AAC"
        "audio/mpeg" -> "MP3"
        "audio/flac" -> "FLAC"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/ac3" -> "Dolby Digital (AC-3)"
        "audio/eac3" -> "Dolby Digital Plus (E-AC-3)"
        "audio/eac3-joc" -> "Dolby Atmos (E-AC-3 JOC)"
        "audio/ac4" -> "Dolby AC-4"
        "audio/true-hd" -> "Dolby TrueHD"
        "audio/vnd.dts" -> "DTS"
        "audio/vnd.dts.hd" -> "DTS-HD"
        "audio/alac" -> "ALAC"
        "audio/raw" -> "PCM"
        "audio/3gpp" -> "AMR-NB"
        "audio/amr-wb" -> "AMR-WB"
        "audio/x-ms-wma" -> "WMA"
        else -> mime.substringAfter('/').uppercase()
    }

    private fun channels(n: Int): String = when (n) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$n ch"
    }

    private fun languages(langs: List<String>): String {
        val names = langs.distinct().map { code -> Locale.forLanguageTag(code).displayLanguage.ifEmpty { code } }
        return if (names.isEmpty()) "" else " (" + names.joinToString(", ") + ")"
    }

    private fun bitrate(bps: Long): String =
        if (bps >= 1_000_000) DecimalFormat("0.#").format(bps / 1_000_000.0) + " Mbit/s" else "${(bps / 1000.0).roundToInt()} kbit/s"

    /** ID3v1 genres are sometimes stored as "(17)" or "17". */
    private fun genre(raw: String): String = raw.removeSurrounding("(", ")").toIntOrNull()?.let { ID3_GENRES.getOrNull(it) } ?: raw

    private val ID3_GENRES = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal", "New Age", "Oldies",
        "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks",
        "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance", "Classical", "Instrumental",
        "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise", "Alternative Rock", "Bass", "Soul", "Punk", "Space", "Meditative",
        "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk",
        "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40", "Christian Rap", "Pop/Funk", "Jungle",
        "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal", "Acid Punk",
        "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
    )

    private fun mediaDate(raw: String): String? {
        for (pattern in listOf("yyyyMMdd'T'HHmmss.SSS'Z'", "yyyyMMdd'T'HHmmss")) {
            val f = SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val d = runCatching { f.parse(raw) }.getOrNull() ?: continue
            if (d.time <= 0 || raw.startsWith("1904")) return null // "no date" in MP4 files
            return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(d)
        }
        return null
    }

    /** "+52.5200+013.4050/" (ISO 6709) → "52.52000, 13.40500". */
    private fun iso6709(raw: String): String? {
        val m = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(raw) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        return coords(lat, lon)
    }

    private fun coords(lat: Double, lon: Double) = String.format(Locale.ROOT, "%.5f, %.5f", lat, lon)

    private fun resolution(w: Int, h: Int): String {
        val long = maxOf(w, h)
        val short = minOf(w, h)
        val name = when {
            long >= 7680 -> "8K"
            long >= 3840 || short >= 2160 -> "4K"
            short >= 1440 || long >= 2560 -> "1440p"
            short >= 1080 || long >= 1920 -> "1080p"
            short >= 720 || long >= 1280 -> "720p"
            short >= 480 -> "480p"
            else -> null
        }
        return "$w × $h" + (name?.let { " ($it)" } ?: "")
    }

    // ------------------------------------------------------------------ images

    private fun image(item: FileItem): List<Detail> {
        val out = mutableListOf<Detail>()
        val source = Graph.source(item.location)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { source.openInputStream(item.location.path).use { BitmapFactory.decodeStream(it, null, opts) } }
        val exif = runCatching {
            localFile(item)?.let { ExifInterface(it.path) } ?: source.openInputStream(item.location.path).use { ExifInterface(it) }
        }.getOrNull()
        var w = opts.outWidth
        var h = opts.outHeight
        if (exif != null) {
            if (w <= 0) w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
            if (h <= 0) h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
            val o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            if (o == ExifInterface.ORIENTATION_ROTATE_90 || o == ExifInterface.ORIENTATION_ROTATE_270 ||
                o == ExifInterface.ORIENTATION_TRANSPOSE || o == ExifInterface.ORIENTATION_TRANSVERSE
            ) w = h.also { h = w }
        }
        if (w > 0 && h > 0) {
            val mp = w.toLong() * h / 1_000_000.0
            out += Detail(R.string.meta_resolution, "$w × $h" + if (mp >= 0.1) " (" + DecimalFormat("0.#").format(mp) + " MP)" else "")
        }
        if (exif == null) return out
        fun attr(tag: String) = exif.getAttribute(tag)?.trim()?.takeIf { it.isNotEmpty() }
        val make = attr(ExifInterface.TAG_MAKE)
        val model = attr(ExifInterface.TAG_MODEL)
        val camera = when {
            model == null -> make
            make == null || model.startsWith(make, ignoreCase = true) -> model
            else -> "$make $model"
        }
        camera?.let { out += Detail(R.string.meta_camera, it) }
        (attr(ExifInterface.TAG_DATETIME_ORIGINAL) ?: attr(ExifInterface.TAG_DATETIME))?.let { raw ->
            runCatching { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).parse(raw) }.getOrNull()?.let {
                out += Detail(R.string.meta_taken, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it))
            }
        }
        val exposure = buildList {
            exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { add("f/" + DecimalFormat("0.#").format(it)) }
            exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let {
                add(if (it < 1) "1/${(1 / it).roundToInt()} s" else DecimalFormat("0.#").format(it) + " s")
            }
            // Tag 0x8827: called "PhotographicSensitivity" since Android 9, "ISOSpeedRatings" before.
            (exif.getAttributeInt("PhotographicSensitivity", 0).takeIf { it > 0 } ?: exif.getAttributeInt("ISOSpeedRatings", 0))
                .takeIf { it > 0 }?.let { add("ISO $it") }
        }
        if (exposure.isNotEmpty()) out += Detail(R.string.meta_exposure, exposure.joinToString(" · "))
        val focal = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
        if (focal > 0) {
            val eq = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
            out += Detail(R.string.meta_focal_length, DecimalFormat("0.#").format(focal) + " mm" + if (eq > 0) " · 35 mm: $eq mm" else "")
        }
        val latLong = FloatArray(2)
        @Suppress("DEPRECATION")
        val hasLocation = exif.getLatLong(latLong)
        if (hasLocation) out += Detail(R.string.meta_gps, coords(latLong[0].toDouble(), latLong[1].toDouble()))
        return out
    }

    // ------------------------------------------------------------------ documents, apps, archives

    private fun pdf(item: FileItem): List<Detail> {
        val out = mutableListOf<Detail>()
        // The header ("%PDF-1.7") is in the first bytes, so this is cheap for network files too.
        val header = runCatching {
            Graph.source(item.location).openInputStream(item.location.path).use { s ->
                val buf = ByteArray(16)
                val n = s.read(buf)
                String(buf, 0, maxOf(n, 0), Charsets.ISO_8859_1)
            }
        }.getOrNull()
        Regex("""%PDF-(\d\.\d)""").find(header.orEmpty())?.let { out += Detail(R.string.meta_pdf_version, it.groupValues[1]) }
        localFile(item)?.let { f ->
            runCatching {
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { out.add(0, Detail(R.string.meta_pages, it.pageCount.toString())) }
                }
            }
        }
        return out
    }

    private fun apk(context: Context, item: FileItem): List<Detail> {
        val f = localFile(item) ?: return emptyList()
        if (!f.name.endsWith(".apk", ignoreCase = true)) return archive(context, item)
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(f.path, 0) ?: return emptyList()
        val app = info.applicationInfo ?: return emptyList()
        app.sourceDir = f.path
        app.publicSourceDir = f.path
        val out = mutableListOf<Detail>()
        runCatching { app.loadLabel(pm).toString() }.getOrNull()?.let { out += Detail(R.string.meta_app_name, it) }
        out += Detail(R.string.meta_package, info.packageName)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        out += Detail(R.string.meta_version, (info.versionName ?: "–") + " ($code)")
        out += Detail(R.string.meta_min_android, androidName(app.minSdkVersion))
        out += Detail(R.string.meta_target_android, androidName(app.targetSdkVersion))
        val installed = runCatching {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(info.packageName, 0)
        }.getOrNull()
        if (installed != null) out += Detail(R.string.meta_installed_version, installed.versionName ?: "–")
        return out
    }

    private fun androidName(api: Int): String {
        val v = when (api) {
            21 -> "5.0"; 22 -> "5.1"; 23 -> "6"; 24 -> "7.0"; 25 -> "7.1"; 26 -> "8.0"; 27 -> "8.1"; 28 -> "9"
            29 -> "10"; 30 -> "11"; 31 -> "12"; 32 -> "12L"; 33 -> "13"; 34 -> "14"; 35 -> "15"; 36 -> "16"
            else -> null
        }
        return if (v != null) "Android $v (API $api)" else "API $api"
    }

    private fun archive(context: Context, item: FileItem): List<Detail> {
        val f = localFile(item) ?: return emptyList()
        val ext = item.extension.lowercase()
        if (ext !in setOf("zip", "jar", "apk", "apks", "xapk")) return emptyList()
        ZipFile(f).use { zip ->
            var files = 0
            var folders = 0
            var raw = 0L
            for (e in zip.entries()) {
                if (e.isDirectory) folders++ else {
                    files++
                    if (e.size > 0) raw += e.size
                }
            }
            val out = mutableListOf(Detail(R.string.meta_entries, context.getString(R.string.prop_contains_value, files, folders)))
            if (raw > 0) {
                val ratio = if (item.size > 0) " (" + (100 - item.size * 100 / raw).coerceIn(0, 100) + " %)" else ""
                out += Detail(R.string.meta_uncompressed, Format.size(raw) + ratio)
            }
            return out
        }
    }

    private fun text(item: FileItem): List<Detail> {
        if (item.size !in 1..(20L shl 20)) return emptyList()
        var lines = 0
        var words = 0
        var last = '\n'
        var inWord = false
        var utf8Bom = false
        Graph.source(item.location).openInputStream(item.location.path).buffered(1 shl 16).use { s ->
            val head = ByteArray(3)
            s.mark(3)
            val n = s.read(head)
            utf8Bom = n == 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()
            s.reset()
            val buf = ByteArray(1 shl 16)
            while (true) {
                val r = s.read(buf)
                if (r < 0) break
                for (i in 0 until r) {
                    val c = buf[i].toInt().toChar()
                    if (c == '\n') lines++
                    val ws = c == ' ' || c == '\n' || c == '\t' || c == '\r'
                    if (!ws && !inWord) words++
                    inWord = !ws
                    last = c
                }
            }
        }
        if (last != '\n') lines++
        val out = mutableListOf(Detail(R.string.meta_lines, "%,d".format(lines)))
        if (item.type == FileType.TEXT) out += Detail(R.string.meta_words, "%,d".format(words))
        if (utf8Bom) out += Detail(R.string.meta_encoding, "UTF-8 (BOM)")
        return out
    }

    /** Whether [read] has anything to say about this file type, so the dialog can show a loading line. */
    fun supports(item: FileItem): Boolean = !item.isDirectory && when (item.type) {
        FileType.VIDEO, FileType.AUDIO, FileType.IMAGE, FileType.PDF -> true
        FileType.APK, FileType.ARCHIVE -> !item.location.isSmb
        FileType.TEXT, FileType.CODE -> item.size in 1..(20L shl 20)
        else -> false
    }
}
