package app.pyxis.files.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.PriorityQueue

/** Where storage goes, for the storage analysis screen. */
enum class Bucket { IMAGES, VIDEOS, AUDIO, DOCUMENTS, APPS, ARCHIVES, OTHER, HIDDEN, TRASH }

class FolderNode(val path: String, val name: String, val parent: FolderNode?) {
    var size = 0L
    var files = 0
    val children = ArrayList<FolderNode>()
    fun sortedChildren() = children.sortedByDescending { it.size }
}

data class DuplicateGroup(val size: Long, val files: List<FileItem>) {
    /** Space freed if all but one copy are removed. */
    val reclaimable: Long get() = size * (files.size - 1)
}

class ScanResult(
    val root: FolderNode,
    val buckets: Map<Bucket, Long>,
    val largestFiles: List<FileItem>,
    /** Candidates for duplicates: files ≥ 1 MB grouped by exact size. */
    internal val sameSize: Map<Long, List<String>>,
    val fileCount: Int,
    val folderCount: Int,
    val durationMs: Long,
    /** "Other files" split by extension (lower case, "" = no extension), largest first. */
    val otherByExtension: List<Pair<String, Long>> = emptyList(),
    /** Hidden folders (name starting with a dot) by total size, largest first. */
    val hiddenFolders: List<Pair<String, Long>> = emptyList(),
) {
    val scannedBytes: Long get() = root.size
}

/**
 * Walks a storage volume once and records folder sizes, sizes per file type, the largest files
 * and duplicate candidates. Uses java.nio's walker, which needs a single stat per entry.
 */
object StorageScanner {
    private const val DUP_MIN = 1L shl 20

    fun bucketOf(path: String, root: String = ""): Bucket {
        if (path.contains("/${Trash.DIR}/")) return Bucket.TRASH
        if (path.removePrefix(root).contains("/.")) return Bucket.HIDDEN
        return when (FileType.of(path.substringAfterLast('.', "").lowercase())) {
            FileType.IMAGE -> Bucket.IMAGES
            FileType.VIDEO -> Bucket.VIDEOS
            FileType.AUDIO -> Bucket.AUDIO
            FileType.DOCUMENT, FileType.PDF, FileType.SPREADSHEET, FileType.PRESENTATION, FileType.TEXT -> Bucket.DOCUMENTS
            FileType.APK -> Bucket.APPS
            FileType.ARCHIVE -> Bucket.ARCHIVES
            else -> Bucket.OTHER
        }
    }

    fun scan(rootPath: String, isCancelled: () -> Boolean, progress: (files: Int, current: String) -> Unit): ScanResult {
        val start = System.currentTimeMillis()
        val rootFile = File(rootPath)
        val root = FolderNode(rootFile.absolutePath, rootFile.name, null)
        val buckets = HashMap<Bucket, Long>()
        val largest = PriorityQueue<FileItem>(101, compareBy { it.size })
        val sameSize = HashMap<Long, MutableList<String>>()
        val otherExt = HashMap<String, Long>()
        val hidden = HashMap<String, Long>()
        var files = 0
        var folders = 0
        var current = root

        Files.walkFileTree(Paths.get(rootPath), object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (isCancelled()) return FileVisitResult.TERMINATE
                val p = dir.toString()
                if (p != root.path) {
                    val node = FolderNode(p, dir.fileName?.toString() ?: p, current)
                    current.children += node
                    current = node
                    folders++
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (!attrs.isRegularFile) return FileVisitResult.CONTINUE
                val size = attrs.size()
                val p = file.toString()
                current.size += size
                current.files++
                files++
                val b = bucketOf(p, root.path)
                buckets[b] = (buckets[b] ?: 0L) + size
                if (b == Bucket.OTHER) {
                    val name = file.fileName.toString()
                    val ext = if (name.contains('.') && !name.startsWith('.')) name.substringAfterLast('.').lowercase().take(12) else ""
                    otherExt[ext] = (otherExt[ext] ?: 0L) + size
                } else if (b == Bucket.HIDDEN) {
                    // Attribute to the outermost hidden folder, e.g. "DCIM/.thumbnails".
                    val rel = p.removePrefix(root.path).trimStart('/')
                    val parts = rel.split('/')
                    val idx = parts.indexOfFirst { it.startsWith(".") }
                    val key = parts.take(idx + 1).joinToString("/")
                    hidden[key] = (hidden[key] ?: 0L) + size
                }
                if (largest.size < 100 || size > largest.peek()!!.size) {
                    largest.add(FileItem(Location.local(p), file.fileName.toString(), false, size, attrs.lastModifiedTime().toMillis()))
                    if (largest.size > 100) largest.poll()
                }
                if (size >= DUP_MIN && b != Bucket.TRASH) sameSize.getOrPut(size) { ArrayList(2) }.add(p)
                if (files % 400 == 0) {
                    progress(files, current.path)
                    if (isCancelled()) return FileVisitResult.TERMINATE
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (dir.toString() != root.path) {
                    val done = current
                    current = done.parent ?: root
                    current.size += done.size
                    current.files += done.files
                }
                return FileVisitResult.CONTINUE
            }
        })
        progress(files, "")
        return ScanResult(
            root, buckets, largest.sortedByDescending { it.size },
            sameSize.filterValues { it.size > 1 }, files, folders, System.currentTimeMillis() - start,
            otherExt.entries.sortedByDescending { it.value }.map { it.key to it.value },
            hidden.entries.sortedByDescending { it.value }.map { it.key to it.value },
        )
    }

    /**
     * Finds files with identical content among the same-size candidates. A fingerprint of size,
     * start and end narrows it down, then the full content is hashed to be certain.
     */
    fun findDuplicates(result: ScanResult, isCancelled: () -> Boolean, progress: (Float) -> Unit): List<DuplicateGroup> {
        val groups = ArrayList<DuplicateGroup>()
        val candidates = result.sameSize.entries.toList()
        candidates.forEachIndexed { i, (size, paths) ->
            if (isCancelled()) return groups
            progress(i.toFloat() / candidates.size.coerceAtLeast(1))
            val byQuick = paths.groupBy { runCatching { quickHash(it, size) }.getOrNull() }.filterKeys { it != null }.values.filter { it.size > 1 }
            for (sameQuick in byQuick) {
                val byFull = sameQuick.groupBy { runCatching { fullHash(it, isCancelled) }.getOrNull() }.filterKeys { it != null }.values
                byFull.filter { it.size > 1 }.forEach { same ->
                    groups += DuplicateGroup(size, same.map { p ->
                        val f = File(p)
                        FileItem(Location.local(p), f.name, false, size, f.lastModified())
                    }.sortedBy { it.lastModified })
                }
            }
        }
        progress(1f)
        return groups.sortedByDescending { it.reclaimable }
    }

    private fun quickHash(path: String, size: Long): String {
        val md = MessageDigest.getInstance("MD5")
        RandomAccessFile(path, "r").use { f ->
            val buf = ByteArray(64 * 1024)
            val n = f.read(buf)
            if (n > 0) md.update(buf, 0, n)
            if (size > buf.size * 2) {
                f.seek(size - buf.size)
                val m = f.read(buf)
                if (m > 0) md.update(buf, 0, m)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fullHash(path: String, isCancelled: () -> Boolean): String {
        val md = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                if (isCancelled()) throw IOException("cancelled")
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Hashes one file for the properties dialog. */
    fun checksum(input: java.io.InputStream, algorithm: String): String {
        val md = MessageDigest.getInstance(algorithm)
        input.use {
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
