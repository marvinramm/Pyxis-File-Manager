package app.pyxis.files.core

/**
 * A place in one of the file sources.
 *
 * [sourceId] is `local` for the device storage or `smb:<serverId>` for a saved SMB server.
 * [path] is always absolute and uses `/` as separator. For SMB the first segment is the share
 * (`/` lists the shares of the server).
 */
data class Location(val sourceId: String, val path: String) {
    val isSmb: Boolean get() = sourceId.startsWith(SMB_PREFIX)
    val smbServerId: String? get() = if (isSmb) sourceId.removePrefix(SMB_PREFIX) else null

    val name: String get() = path.trimEnd('/').substringAfterLast('/')

    val parent: Location?
        get() {
            val trimmed = path.trimEnd('/')
            if (trimmed.isEmpty()) return null
            val idx = trimmed.lastIndexOf('/')
            return copy(path = if (idx <= 0) "/" else trimmed.substring(0, idx))
        }

    fun child(name: String): Location = copy(path = joinPath(path, name))

    fun isSameOrInside(other: Location): Boolean =
        sourceId == other.sourceId && (path == other.path || path.startsWith(other.path.trimEnd('/') + "/"))

    fun encode(): String = "$sourceId|$path"

    companion object {
        const val LOCAL = "local"
        const val SMB_PREFIX = "smb:"

        fun smb(serverId: String, path: String = "/") = Location(SMB_PREFIX + serverId, path)
        fun local(path: String) = Location(LOCAL, path)

        fun decode(s: String): Location? {
            val i = s.indexOf('|')
            if (i <= 0) return null
            return Location(s.substring(0, i), s.substring(i + 1))
        }

        fun joinPath(parent: String, name: String): String =
            if (parent.endsWith("/")) parent + name else "$parent/$name"
    }
}

/** One entry of a directory listing. */
data class FileItem(
    val location: Location,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val isHidden: Boolean = name.startsWith("."),
    /** Number of children for directories when cheaply known, otherwise -1. */
    val childCount: Int = -1,
    /** True for SMB shares (top level of a server). */
    val isShare: Boolean = false,
    /** For folder groups in category views: a file whose thumbnail represents the folder. */
    val cover: FileItem? = null,
) {
    val extension: String
        get() = if (isDirectory) "" else name.substringAfterLast('.', "").lowercase()

    val type: FileType get() = if (isDirectory) FileType.FOLDER else FileType.of(extension)
    val mimeType: String get() = FileType.mimeOf(extension)
}

enum class SortBy { NAME, DATE, SIZE, TYPE }

data class SortOrder(val by: SortBy = SortBy.NAME, val ascending: Boolean = true, val foldersFirst: Boolean = true)

private val naturalOrder: Comparator<String> = Comparator { a, b -> naturalCompare(a, b) }

/** Compares names like a human would: "file2" < "file10". */
fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

fun List<FileItem>.sortedWith(order: SortOrder): List<FileItem> {
    val base: Comparator<FileItem> = when (order.by) {
        SortBy.NAME -> compareBy(naturalOrder) { it.name }
        SortBy.DATE -> compareBy<FileItem> { it.lastModified }.thenBy(naturalOrder) { it.name }
        SortBy.SIZE -> compareBy<FileItem> { if (it.isDirectory) it.childCount.toLong() else it.size }
            .thenBy(naturalOrder) { it.name }
        SortBy.TYPE -> compareBy<FileItem> { it.extension }.thenBy(naturalOrder) { it.name }
    }
    val directed = if (order.ascending) base else base.reversed()
    val cmp = if (order.foldersFirst) compareBy<FileItem> { !it.isDirectory }.then(directed) else directed
    return sortedWith(cmp)
}
