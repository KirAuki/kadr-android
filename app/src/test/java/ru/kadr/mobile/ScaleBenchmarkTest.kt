package ru.kadr.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import java.security.MessageDigest

/**
 * Memory and time of the app's in-memory index and [rank] on the MovieLens 32M catalogues of research/prepare32.mjs.
 * Desktop JVM, not a phone: the numbers compare catalogue sizes with each other, absolute values on ART differ.
 * Run: ./gradlew.bat :app:testDebugUnitTest -PkadrScale --tests ru.kadr.mobile.ScaleBenchmarkTest
 */
class ScaleBenchmarkTest {
    private val stand = listOf(File("../research/local/ml32m-stand"), File("research/local/ml32m-stand")).firstOrNull { it.isDirectory }

    private fun usedHeap(): Long {
        val bean = ManagementFactory.getMemoryMXBean()
        repeat(4) { System.gc(); Thread.sleep(50) }
        return bean.heapMemoryUsage.used
    }

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private class Built(val index: FilmIndex, val buildNs: Long)

    private fun build(file: File): Built {
        val data = JSONObject(JSONObject(file.readText()).getString("payload"))
        val movies = data.getJSONArray("movies")
        val films = ArrayList<Film>(movies.length())
        val popularity = HashMap<Int, Double>(movies.length() * 2)
        for (i in 0 until movies.length()) {
            val r = movies.getJSONArray(i)
            val id = IMPORT_OFFSET + r.getInt(0)
            films += Film(id, r.getString(1), r.getInt(2), r.getString(3), 0, "")
            popularity[id] = r.getDouble(4)
        }
        val rows = data.getJSONArray("neighbors")
        val neighbors = HashMap<Int, List<Neighbor>>(rows.length() * 2)
        for (i in 0 until rows.length()) {
            val row = rows.getJSONArray(i)
            val source = IMPORT_OFFSET + row.getInt(0)
            val pairs = row.getJSONArray(1)
            if (pairs.length() == 0) continue
            neighbors[source] = List(pairs.length()) { j ->
                val pair = pairs.getJSONArray(j)
                Neighbor(source, j, IMPORT_OFFSET + pair.getInt(0), pair.getDouble(1))
            }
        }
        val known = films.mapTo(HashSet()) { it.id }
        val similar = listOf(File("src/main/assets/film-similar.json"), File("app/src/main/assets/film-similar.json"))
            .firstOrNull { it.isFile }?.inputStream()?.use { parseSimilar(it, known) }.orEmpty()
        val start = System.nanoTime()
        val index = FilmIndex(films, neighbors, popularity, similar)
        return Built(index, System.nanoTime() - start)
    }

    @Test fun catalogueSizes() {
        assumeTrue("Run with -PkadrScale after research/prepare32.mjs", System.getProperty("kadr.scale") != null && stand != null)
        val summary = JSONObject(File(stand, "summary.json").readText())
        // Same sample order as research/evaluate32.py; half-star ratings as in the app since 0.7.
        val users = JSONArray(File(stand, "evaluation.json").readText()).let { all ->
            (0 until all.length()).map { all.getJSONObject(it) }
                .filter { it.getString("split") == "validation" && it.getJSONArray("relevant").length() > 0 }
                .sortedBy { sha256("kadr-sample/" + it.getInt("user")) }.take(1000)
                .map { u -> u.getJSONArray("history").let { h -> (0 until h.length()).map { h.getJSONArray(it) }
                    .map { (IMPORT_OFFSET + it.getInt(0)) to it.getDouble(1) } } }
        }
        val out = JSONArray()
        val catalogs = summary.getJSONArray("catalogs")
        for (c in 0 until catalogs.length()) {
            val info = catalogs.getJSONObject(c)
            val baseline = usedHeap()
            var built: Built? = build(File(stand, info.getString("file")))
            val index = built!!.index
            val buildNs = built.buildNs
            built = null
            val retained = usedHeap() - baseline
            val result = JSONObject().put("minRatings", info.getInt("minRatings")).put("movies", index.catalog.size)
                .put("edges", index.neighbors.values.sumOf { it.size }).put("heapBytes", retained).put("indexBuildMs", buildNs / 1e6)
            val histories = users.map { h -> h.filter { it.first in index.byId } }.filter { it.isNotEmpty() }
            val scenarios = mapOf("short" to histories.map { it.takeLast(3).toMap() }, "full" to histories.map { it.toMap() })
            val runs = listOf(Mode.Economy to Method.Hybrid, Mode.Auto to Method.Hybrid, Mode.Full to Method.Hybrid,
                Mode.Auto to Method.Popularity)
            repeat(5) { for ((mode, method) in runs) for (h in scenarios.getValue("full").take(200)) rank(index, h, true, mode, method) }
            val timings = JSONObject()
            for ((name, list) in scenarios) for ((mode, method) in runs) {
                val ns = list.map { h -> rank(index, h, true, mode, method).elapsedNs }.sorted()
                timings.put("$name/$mode/$method", JSONObject().put("medianMs", ns[ns.size / 2] / 1e6)
                    .put("p95Ms", ns[(ns.size - 1) * 95 / 100] / 1e6).put("maxMs", ns.last() / 1e6))
            }
            result.put("histories", histories.size).put("meanHistory", histories.map { it.size }.average()).put("timings", timings)
            println(result.toString())
            out.put(result)
        }
        File(stand, "jvm-bench.json").writeText(JSONObject().put("rank_version", RANKING_VERSION)
            .put("java", System.getProperty("java.version")).put("vm", System.getProperty("java.vm.name"))
            .put("cpu", System.getenv("PROCESSOR_IDENTIFIER") ?: "").put("catalogs", out).toString(2))
    }
}
