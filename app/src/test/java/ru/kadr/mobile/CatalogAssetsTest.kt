package ru.kadr.mobile

import org.json.JSONException
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Test

class CatalogAssetsTest {
    @Test fun entriesAreReadOneByOne() {
        val seen = mutableListOf<String>()
        JSONTokener(""" { "a" : 1, "b": {"x": [1, 2]}, "c": {} } """).forEachEntry { key ->
            seen += key
            if (key == "b") forEachEntry { inner -> seen += "b.$inner"; nextValue() } else nextValue()
        }
        assertEquals(listOf("a", "b", "b.x", "c"), seen)
        JSONTokener("{}").forEachEntry { fail("empty object has no entries") }
        assertThrows(JSONException::class.java) { JSONTokener("""{"a" 1}""").forEachEntry { nextValue() } }
        assertThrows(JSONException::class.java) { JSONTokener("[1]").forEachEntry { nextValue() } }
    }

    @Test fun similarEdgesSkipOtherKeysAndUnknownFilms() {
        val json = """{"version":"x","channels":{"text":0.5},"edges":{"1":[[2,0.5],[9,0.4],[1,0.3],[3,0.2]],"9":[[1,0.1]]}}"""
        val o = IMPORT_OFFSET
        val edges = parseSimilar(json.byteInputStream(), setOf(o + 1, o + 2, o + 3))
        assertEquals(setOf(o + 1), edges.keys)
        assertEquals(listOf(Neighbor(o + 1, 0, o + 2, 0.5), Neighbor(o + 1, 1, o + 3, 0.2)), edges[o + 1])
    }
}
