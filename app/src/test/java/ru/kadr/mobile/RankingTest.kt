package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.json.JSONArray
import java.io.File

class RankingTest {
    @Test fun demoUsesRealEvidenceAndExcludesRatedFilms() {
        val index = FilmIndex(films,emptyMap(),films.associate { it.id to 1.0/it.id })
        val result = rank(index,mapOf(3 to 5),true,Mode.Auto)
        assertEquals(8,result.picks.first().film.id)
        assertEquals(3,result.picks.first().source)
        assertFalse(result.picks.any { it.film.id == 3 })
        assertEquals(1,rank(index,mapOf(3 to 5),false,Mode.Auto).picks.first().film.id)
    }

    @Test fun realPackageMatchesIndependentPythonReference() {
        val local = listOf(File("../research/local"),File("research/local")).firstOrNull { File(it,"parity.json").isFile }
        assumeTrue("Run research/prepare.mjs and research/evaluate.py first",local != null)
        val pack = File(local,"ml-1m.kadr.json").inputStream().use(::readCatalog)
        val index = FilmIndex(pack.movies.map { Film(it.id,it.title,it.year,it.genre,0,"") },
            pack.edges.groupBy { it.source },pack.movies.associate { it.id to it.popularity })
        val cases = JSONArray(File(local,"parity.json").readText())
        assertTrue(cases.length() >= 2)
        for (i in 0 until cases.length()) {
            val row=cases.getJSONObject(i)
            val h=row.getJSONArray("history")
            val history=(0 until h.length()).associate {
                val pair=h.getJSONArray(it)
                (pair.getInt(0)+IMPORT_OFFSET) to pair.getInt(1)
            }
            val top=row.getJSONArray("expected")
            val expected=(0 until top.length()).map { top.getInt(it)+IMPORT_OFFSET }
            assertEquals(expected,rank(index,history,true,Mode.Auto).picks.map { it.film.id })
        }
    }
}
