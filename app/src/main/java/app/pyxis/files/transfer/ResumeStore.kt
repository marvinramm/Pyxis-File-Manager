package app.pyxis.files.transfer

import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** One file of a copy job and where it goes. */
internal data class Planned(val src: FileItem, val dst: Location)

/** Everything a copy or move needs to carry on after an error, a cancellation or a restart of the app. */
internal class CopyPlan(
    val id: String = UUID.randomUUID().toString(),
    val move: Boolean,
    val items: List<FileItem>,
    val destination: Location,
    val files: List<Planned>,
    val dirs: List<Location>,
    /** Sources to delete once everything has arrived (moves between two places). */
    val deleteAfter: List<FileItem>,
    /** Files that were already moved by a simple rename. */
    val renamed: Int,
    val chunk: Int,
    val depth: Int,
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** Indexes into [files] that are complete. */
    val done: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** True once the job was started before, so partial files may be continued. */
    @Volatile var resuming = false

    companion object {
        /** Unfinished copies are written under this name and renamed at the end. */
        fun partOf(dst: Location): Location = dst.parent!!.child("." + dst.name + ".pyxis-part")

        /**
         * Where a partial file of [partSize] bytes can be continued. Several blocks are written at the
         * same time, so the last [window] bytes may have gaps and are sent again.
         */
        fun resumeOffset(partSize: Long, sourceSize: Long, window: Long): Long =
            if (partSize > sourceSize) 0 else (partSize - window).coerceAtLeast(0)
    }
}

/** Keeps the plans of unfinished copies on disk: `<id>.json` once, plus `<id>.done` that grows with every file. */
internal class ResumeStore(private val dir: File) {

    fun save(plan: CopyPlan) {
        dir.mkdirs()
        val o = JSONObject()
            .put("move", plan.move).put("destination", plan.destination.encode()).put("renamed", plan.renamed)
            .put("chunk", plan.chunk).put("depth", plan.depth).put("createdAt", plan.createdAt)
            .put("items", JSONArray(plan.items.map { item(it) }))
            .put("dirs", JSONArray(plan.dirs.map { it.encode() }))
            .put("deleteAfter", JSONArray(plan.deleteAfter.map { item(it) }))
            .put("files", JSONArray(plan.files.map { item(it.src).put("dst", it.dst.encode()) }))
        val tmp = File(dir, plan.id + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(File(dir, plan.id + ".json"))
    }

    @Synchronized
    fun markDone(plan: CopyPlan, index: Int) {
        plan.done += index
        File(dir, plan.id + ".done").appendText("$index\n")
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        File(dir, "$id.done").delete()
    }

    fun load(): List<CopyPlan> = dir.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.lastModified() }.mapNotNull { f ->
        runCatching {
            val o = JSONObject(f.readText())
            CopyPlan(
                id = f.nameWithoutExtension, move = o.getBoolean("move"), items = o.getJSONArray("items").objects().map { item(it) },
                destination = Location.decode(o.getString("destination"))!!,
                files = o.getJSONArray("files").objects().map { Planned(item(it), Location.decode(it.getString("dst"))!!) },
                dirs = o.getJSONArray("dirs").let { a -> (0 until a.length()).map { Location.decode(a.getString(it))!! } },
                deleteAfter = o.getJSONArray("deleteAfter").objects().map { item(it) },
                renamed = o.getInt("renamed"), chunk = o.getInt("chunk"), depth = o.getInt("depth"), createdAt = o.getLong("createdAt"),
            ).also { plan ->
                plan.resuming = true
                File(dir, plan.id + ".done").takeIf { it.exists() }?.forEachLine { l -> l.toIntOrNull()?.let { plan.done += it } }
            }
        }.getOrElse { _ ->
            delete(f.nameWithoutExtension)
            null
        }
    }

    private fun item(i: FileItem) = JSONObject().put("loc", i.location.encode()).put("name", i.name).put("dir", i.isDirectory)
        .put("size", i.size).put("time", i.lastModified)

    private fun item(o: JSONObject) =
        FileItem(Location.decode(o.getString("loc"))!!, o.getString("name"), o.getBoolean("dir"), o.getLong("size"), o.getLong("time"))

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
}
