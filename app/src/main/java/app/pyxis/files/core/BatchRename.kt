package app.pyxis.files.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How several files get their new names. Extensions always stay as they are. */
sealed interface RenameRule {
    /** Replaces [find] in every name (upper and lower case count only if [matchCase]). */
    data class Replace(val find: String, val with: String, val matchCase: Boolean) : RenameRule

    /** "Holiday 001", "Holiday 002", ... in the order shown. */
    data class Number(val base: String, val start: Int, val digits: Int) : RenameRule

    /** "2026-12-24 18-30-05", optionally with a text in front. */
    data class Date(val prefix: String) : RenameRule
}

object BatchRename {
    private val invalid = Regex("[\\\\/:*?\"<>|]")

    enum class Problem { INVALID, DUPLICATE, EXISTS }

    data class Entry(val item: FileItem, val newName: String, val problem: Problem? = null) {
        val changed: Boolean get() = newName != item.name
    }

    /**
     * New names for [items]. [existing] are the lower-case names in the same folder; [dateOf] gives the
     * date to use for a file. Files taken in the same second get " (2)", " (3)" and so on.
     */
    fun preview(items: List<FileItem>, rule: RenameRule, existing: Set<String>, dateOf: (FileItem) -> Long = { it.lastModified }): List<Entry> {
        val format = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT)
        val usedDates = HashMap<String, Int>()
        val names = items.mapIndexed { i, item ->
            val hasExt = !item.isDirectory && item.name.lastIndexOf('.') > 0
            val stem = if (hasExt) item.name.substringBeforeLast('.') else item.name
            val ext = if (hasExt) "." + item.name.substringAfterLast('.') else ""
            val newStem = when (rule) {
                is RenameRule.Replace -> if (rule.find.isEmpty()) stem else stem.replace(rule.find, rule.with, ignoreCase = !rule.matchCase)
                is RenameRule.Number -> listOf(rule.base.trim(), (rule.start + i).toString().padStart(rule.digits, '0')).filter { it.isNotEmpty() }.joinToString(" ")
                is RenameRule.Date -> {
                    val name = (rule.prefix.trim() + " " + format.format(Date(dateOf(item)))).trim()
                    val n = usedDates.merge((name + ext).lowercase(), 1, Int::plus)!!
                    if (n == 1) name else "$name ($n)"
                }
            }
            newStem.trim() + ext
        }
        val counts = names.groupingBy { it.lowercase() }.eachCount()
        val own = items.map { it.name.lowercase() }.toSet()
        return items.mapIndexed { i, item ->
            val name = names[i]
            val stem = if (!item.isDirectory && name.lastIndexOf('.') >= 0) name.substringBeforeLast('.') else name
            Entry(
                item, name,
                when {
                    stem.isBlank() || invalid.containsMatchIn(name) -> Problem.INVALID
                    counts.getValue(name.lowercase()) > 1 -> Problem.DUPLICATE
                    // Names of the renamed files themselves become free, so "a" and "b" can swap.
                    name.lowercase() in existing && name.lowercase() !in own -> Problem.EXISTS
                    else -> null
                },
            )
        }
    }

    /** Files that have to step aside first, because another file (or another spelling) wants their name. */
    fun needsDetour(entries: List<Entry>): Set<FileItem> {
        val wanted = entries.filter { it.changed }.map { it.newName.lowercase() }.toSet()
        return entries.filter { it.changed && it.item.name.lowercase() in wanted }.map { it.item }.toSet()
    }
}
