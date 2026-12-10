package ru.kadr.mobile

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PlotSearchTest {
    private val asset = listOf(File("src/main/assets/$PLOT_INDEX_ASSET"), File("app/src/main/assets/$PLOT_INDEX_ASSET")).first { it.isFile }
    private val search by lazy { asset.inputStream().use(PlotSearch::read) }

    @Test fun wordsAreLowerCasedStemsWithoutYo() {
        assertEquals(listOf("елка", "нью", "йорк", "1920", "х"), plotWords("Ёлка: Нью-Йорк 1920-х!", 5))
        assertEquals(listOf("путеш", "во", "време"), plotWords("путешествие во времени", 5))
        assertEquals(emptyList<String>(), plotWords("  — … ", 5))
    }

    @Test fun findsPlotsByMeaningfulWords() {
        val top = search.search("путешествие во времени", 10).map { it.first }
        assertEquals(10, top.size)
        assertEquals(emptyList<Pair<Int, Double>>(), search.search("", 10))
        assertEquals(emptyList<Pair<Int, Double>>(), search.search("zzzzzz", 10))
    }

    @Test fun matchesIndependentPythonReference() {
        val parity = listOf(File("../research/local/plot-search-parity.json"), File("research/local/plot-search-parity.json"))
            .firstOrNull { it.isFile }
        assumeTrue("Run research/build_search_index.py first", parity != null)
        val cases = JSONArray(parity!!.readText())
        assertTrue(cases.length() >= 5)
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val query = case.getString("query")
            val expected = case.getJSONArray("top")
            val actual = search.search(query)
            assertEquals(query, expected.length(), actual.size)
            actual.forEachIndexed { k, (id, score) ->
                val row = expected.getJSONArray(k)
                assertEquals(query, row.getInt(0), id)
                assertEquals(query, row.getDouble(1), score, 1e-9)
            }
        }
    }
}
