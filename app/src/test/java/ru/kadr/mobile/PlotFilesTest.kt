package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PlotFilesTest {
    private val lines = sequenceOf("3\tru\tТри", "67\ten\tSixty-seven\\nsecond paragraph", "131\tru\tСто тридцать один")

    @Test fun findsExactIdAndStopsAtLargerOne() {
        assertEquals(Plot("Sixty-seven\nsecond paragraph", "en"), findPlot(lines, 67))
        assertNull(findPlot(lines, 66))
        assertNull(findPlot(lines, 500))
        assertEquals("Машинный перевод статьи английской Википедии · CC BY-SA 4.0", Plot("", "mt").source)
        assertEquals("Семь", findPlot(sequenceOf("bad line", "\tno id", "x\tru\tbroken id", "7\tru\tСемь"), 7)?.text)
    }

    /** Each bundled plot file holds only its own residue class, sorted by id, so [readPlot] may stop early. */
    @Test fun bundledFilesFollowTheLayout() {
        val folder = listOf(File("src/main/assets/film-plots"), File("app/src/main/assets/film-plots")).first { it.isDirectory }
        val files = folder.listFiles { f -> f.name.endsWith(".tsv") }!!.sortedBy { it.name }
        assertEquals(PLOT_FILES, files.size)
        for ((part, file) in files.withIndex()) {
            assertEquals("%02d.tsv".format(part), file.name)
            val ids = file.readLines(Charsets.UTF_8).map { line ->
                val fields = line.split('\t', limit = 3)
                assertEquals(line, 3, fields.size)
                assertTrue(line, fields[1] in setOf("ru", "en", "mt"))
                fields[0].toInt()
            }
            assertTrue(file.name, ids.all { it % PLOT_FILES == part })
            assertEquals(file.name, ids.sorted().distinct(), ids)
        }
    }
}
