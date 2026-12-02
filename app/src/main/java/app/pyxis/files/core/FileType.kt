package app.pyxis.files.core

import android.webkit.MimeTypeMap
import java.text.DecimalFormat
import java.util.Locale

enum class FileType {
    FOLDER, IMAGE, VIDEO, AUDIO, DOCUMENT, PDF, SPREADSHEET, PRESENTATION, TEXT, CODE, ARCHIVE, APK, OTHER;

    companion object {
        private val map: Map<String, FileType> = buildMap {
            listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg", "tif", "tiff", "dng", "raw", "cr2", "nef", "arw")
                .forEach { put(it, IMAGE) }
            listOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "m2ts", "wmv", "flv", "mpg", "mpeg")
                .forEach { put(it, VIDEO) }
            listOf("mp3", "flac", "wav", "ogg", "opus", "m4a", "aac", "wma", "aiff", "alac", "mid", "midi", "amr")
                .forEach { put(it, AUDIO) }
            listOf("doc", "docx", "odt", "rtf", "pages", "epub").forEach { put(it, DOCUMENT) }
            put("pdf", PDF)
            listOf("xls", "xlsx", "ods", "csv", "numbers").forEach { put(it, SPREADSHEET) }
            listOf("ppt", "pptx", "odp", "key").forEach { put(it, PRESENTATION) }
            listOf("txt", "md", "log", "ini", "cfg", "conf", "nfo", "srt", "vtt").forEach { put(it, TEXT) }
            listOf("kt", "java", "py", "js", "ts", "json", "xml", "html", "css", "c", "cpp", "h", "rs", "go", "sh", "yml", "yaml", "toml", "gradle", "kts", "sql", "swift", "php", "rb")
                .forEach { put(it, CODE) }
            listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso").forEach { put(it, ARCHIVE) }
            listOf("apk", "apks", "xapk").forEach { put(it, APK) }
        }

        fun of(extension: String): FileType = map[extension.lowercase()] ?: OTHER

        private val extraMime = mapOf(
            "mkv" to "video/x-matroska", "opus" to "audio/ogg", "md" to "text/markdown",
            "kt" to "text/plain", "kts" to "text/plain", "log" to "text/plain", "apk" to "application/vnd.android.package-archive",
            "heic" to "image/heic", "avif" to "image/avif", "7z" to "application/x-7z-compressed", "rar" to "application/vnd.rar",
        )

        fun mimeOf(extension: String): String {
            val ext = extension.lowercase()
            return extraMime[ext]
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: when (of(ext)) {
                    IMAGE -> "image/*"
                    VIDEO -> "video/*"
                    AUDIO -> "audio/*"
                    TEXT, CODE -> "text/plain"
                    else -> "application/octet-stream"
                }
        }
    }
}

object Format {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")

    fun size(bytes: Long): String {
        if (bytes < 0) return "–"
        if (bytes < 1024) return "$bytes B"
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.size - 1) {
            value /= 1024
            unit++
        }
        val pattern = if (value >= 100) "0" else if (value >= 10) "0.#" else "0.##"
        return DecimalFormat(pattern).format(value) + " " + units[unit]
    }

    fun speed(bytesPerSecond: Double): String = size(bytesPerSecond.toLong()) + "/s"

    fun duration(seconds: Long): String {
        if (seconds < 0) return "–"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}
