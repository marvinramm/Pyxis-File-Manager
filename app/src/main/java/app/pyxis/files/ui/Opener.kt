package app.pyxis.files.ui

import app.pyxis.files.Graph
import app.pyxis.files.archive.ArchivePaths
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.FileType
import app.pyxis.files.core.Location
import app.pyxis.files.core.TextDocument

/** Decides which files Pyxis shows itself. */
object Opener {
    private fun isMedia(item: FileItem) = item.type == FileType.VIDEO || item.type == FileType.AUDIO ||
        // ".ts" is TypeScript or a TV recording; source code is never that large.
        (item.extension == "ts" && item.size > TextDocument.MAX_SIZE)

    /**
     * Opens [item] inside Pyxis and returns true, or returns false if another app has to do it.
     * [siblings] are the files around it, for swiping through photos and playing a folder.
     * [extractTo] is set for files inside an archive: they are temporary copies and stay read-only.
     */
    fun open(nav: Navigator, item: FileItem, siblings: List<FileItem>, extractTo: Location? = null): Boolean {
        val settings = Graph.settings.value
        fun around(filter: (FileItem) -> Boolean) = siblings.filter { !it.isDirectory && filter(it) }.ifEmpty { listOf(item) }
        when {
            item.type == FileType.IMAGE && settings.imagesInternal -> {
                val images = around { it.type == FileType.IMAGE }
                nav.push(Screen.Viewer(images, images.indexOf(item).coerceAtLeast(0), readOnly = extractTo != null))
            }
            isMedia(item) && settings.mediaInternal -> {
                val media = around { isMedia(it) && it.type == item.type }
                nav.push(Screen.Player(media, media.indexOf(item).coerceAtLeast(0), siblings))
            }
            (item.type == FileType.TEXT || item.type == FileType.CODE) && settings.textInternal && item.size <= TextDocument.MAX_SIZE ->
                nav.push(Screen.Editor(item, readOnly = extractTo != null))
            ArchivePaths.supports(item.extension) -> nav.push(Screen.ArchiveView(item, extractTo ?: item.location.parent!!))
            else -> return false
        }
        return true
    }
}
