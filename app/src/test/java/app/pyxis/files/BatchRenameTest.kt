package app.pyxis.files

import app.pyxis.files.core.BatchRename
import app.pyxis.files.core.BatchRename.Problem
import app.pyxis.files.core.FileItem
import app.pyxis.files.core.Location
import app.pyxis.files.core.RenameRule
import org.junit.Assert.assertEquals
import org.junit.Test

class BatchRenameTest {
    private fun items(vararg names: String) = names.map { FileItem(Location.local("/x/$it"), it, false, 1, 1_000_000_000_000) }
    private fun names(rule: RenameRule, vararg names: String) = BatchRename.preview(items(*names), rule, names.map { it.lowercase() }.toSet()).map { it.newName }

    @Test
    fun replacesOnlyInTheName() {
        assertEquals(listOf("Urlaub_1.jpg", "Urlaub_2.JPG"), names(RenameRule.Replace("img", "Urlaub", false), "IMG_1.jpg", "img_2.JPG"))
        assertEquals(listOf("IMG_1.jpg", "Urlaub_2.JPG"), names(RenameRule.Replace("img", "Urlaub", true), "IMG_1.jpg", "img_2.JPG"))
        // The extension is not part of the search, and hidden files have none.
        assertEquals(listOf("jpg_.jpg", ".profil"), names(RenameRule.Replace("e", "", false).copy(find = "x", with = ""), "jpgx_.jpg", ".profil"))
    }

    @Test
    fun numbersInOrder() {
        assertEquals(listOf("Rad 09.jpg", "Rad 10.png", "Rad 11"), names(RenameRule.Number("Rad", 9, 2), "c.jpg", "a.png", "b"))
    }

    @Test
    fun datesStayUnique() {
        val result = names(RenameRule.Date("Foto"), "a.jpg", "b.jpg", "c.png")
        assertEquals(result[0].removeSuffix(".jpg") + " (2).jpg", result[1])
        assertEquals(result[0].removeSuffix(".jpg") + ".png", result[2])
    }

    @Test
    fun findsProblems() {
        fun problems(rule: RenameRule, existing: Set<String>, vararg n: String) = BatchRename.preview(items(*n), rule, existing).map { it.problem }
        assertEquals(listOf(Problem.DUPLICATE, Problem.DUPLICATE), problems(RenameRule.Replace("1", "2", true), setOf("a1", "a2"), "a1", "a2"))
        assertEquals(listOf(Problem.EXISTS), problems(RenameRule.Replace("1", "3", true), setOf("a1", "a3"), "a1"))
        assertEquals(listOf(Problem.INVALID), problems(RenameRule.Replace("a", "a/b", true), setOf("a.txt"), "a.txt"))
        assertEquals(listOf(Problem.INVALID), problems(RenameRule.Replace("a", "", true), setOf("a.txt"), "a.txt"))
    }

    @Test
    fun swapsAndSpellingTakeADetour() {
        val files = items("1.jpg", "2.jpg", "3.jpg")
        val shifted = BatchRename.preview(files, RenameRule.Number("", 2, 1), files.map { it.name }.toSet())
        assertEquals(listOf<Problem?>(null, null, null), shifted.map { it.problem })
        assertEquals(setOf(files[1], files[2]), BatchRename.needsDetour(shifted))
        val spelling = BatchRename.preview(items("a.jpg"), RenameRule.Replace("a", "A", true), setOf("a.jpg"))
        assertEquals(1, BatchRename.needsDetour(spelling).size)
    }
}
