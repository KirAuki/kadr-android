package ru.kadr.mobile

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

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

    /** research/pack-content.mjs output (built by the packContent task before the tests) against its JSON sources. */
    @Test fun packedContentMatchesTheJsonSources() {
        val packed = listOf(File("build/generated/movielens/content/$CONTENT_ASSET"), File("app/build/generated/movielens/content/$CONTENT_ASSET"))
            .firstOrNull { it.isFile }
        assumeTrue("Build the app first (packContent)", packed != null)
        val content = packed!!.inputStream().use(FilmContent::read)
        val assets = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
        val local = listOf(File("../research/local"), File("research/local")).first { it.isDirectory }
        val stats = JSONObject(File(local, "ml-32m.stats.json").readText())
        assertEquals(stats.getString("dataset").take(12), content.version)
        val pack = File(local, CATALOG_ASSET).inputStream().use(::readCatalog)
        assertEquals(pack.version, content.version)
        assertEquals(pack.movies, content.movies)
        assertEquals(pack.edges.groupBy { it.source }, content.neighbors)
        val votes = stats.getJSONObject("votes")
        assertEquals(votes.length(), content.votes.size)
        for (key in votes.keys()) {
            val row = votes.getJSONArray(key)
            assertEquals(key, List(row.length(), row::getInt), content.votes[key.toInt()])
        }
        val facts = JSONObject(File(assets, "film-facts.json").readText())
        val roles = mapOf("d" to Role.Director, "w" to Role.Writer, "a" to Role.Actor)
        for (key in facts.keys()) {
            val f = facts.getJSONObject(key)
            val row = content.facts[key.toInt()]
            fun strings(name: String) = f.optJSONArray(name)?.let { a -> List(a.length(), a::getString) }.orEmpty()
            val people = f.optJSONArray("people")?.let { a -> List(a.length()) { a.getJSONArray(it) } }.orEmpty()
                .mapNotNull { p -> roles[p.getString(2)]?.let { Credit(p.getString(0), p.getString(1), it) } }
            if (row == null) {
                assertTrue(key, f.optString("ru").isEmpty() && strings("country").isEmpty() && people.isEmpty() && strings("topics").isEmpty())
                continue
            }
            assertEquals(key, f.optString("ru"), row.title)
            assertEquals(key, strings("country"), row.countries)
            assertEquals(key, f.optInt("minutes").takeIf { it > 0 }, row.minutes)
            assertEquals(key, people, row.people)
            assertEquals(key, strings("topics"), row.topics)
        }
        val known = (content.votes.keys + content.facts.keys).mapTo(HashSet()) { it + IMPORT_OFFSET }
        val expected = File(assets, "film-similar.json").inputStream().use { parseSimilar(it, known) }
        assertEquals(expected, content.similar(known))
        assertEquals(JSONObject(File(assets, "film-similar.json").readText()).getString("version"), content.similarVersion)
    }
}
