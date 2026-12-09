package ru.kadr.mobile

import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject

const val IMPORT_OFFSET = 1_000_000
/** Catalogue bundled in the APK (research/prepare32.mjs) and the training rating histograms of its films. */
const val CATALOG_ASSET = "ml-32m.kadr.json"
const val STATS_ASSET = "ml-32m.stats.json"
private val DATASETS = setOf("ml-1m", "ml-32m")
private const val MAX_BYTES = 64_000_000
private const val MAX_MOVIES = 100_000
data class CatalogPackage(val version: String, val movies: List<MovieRecord>, val edges: List<Neighbor>)

fun readCatalog(input: InputStream): CatalogPackage {
    val bytes = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        require(bytes.size() + n <= MAX_BYTES) { "Размер пакета превышает 64 МБ" }
        bytes.write(buffer, 0, n)
    }
    val envelope = JSONObject(bytes.toString("UTF-8"))
    val payload = envelope.getString("payload")
    val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
    require(digest == envelope.getString("sha256")) { "Контрольная сумма пакета не совпала" }
    val data = JSONObject(payload)
    require(data.getInt("schema") == 1 && data.getString("dataset") in DATASETS) { "Неизвестный формат каталога" }
    val movieArray = data.getJSONArray("movies")
    require(movieArray.length() in 1..MAX_MOVIES)
    val ids = HashSet<Int>()
    val movies = List(movieArray.length()) { i ->
        val r = movieArray.getJSONArray(i)
        val id = r.getInt(0)
        val year = r.getInt(2)
        val pop = r.getDouble(4)
        require(id in 1..999999 && ids.add(id) && year in 0..2100 && pop in 0.0..1.0)
        val title = r.getString(1)
        val genres = r.getString(3)
        // An empty genre marks a film without genres (ML-32M "(no genres listed)"): searchable, never recommended.
        require(title.isNotBlank() && title.length <= 512 && genres.length <= 256)
        MovieRecord(IMPORT_OFFSET + id, title, year, genres, pop)
    }
    val neighbors = data.getJSONArray("neighbors")
    require(neighbors.length() <= movies.size)
    val sources = HashSet<Int>()
    val edges = buildList {
        for (i in 0 until neighbors.length()) {
            val row = neighbors.getJSONArray(i)
            val source = row.getInt(0)
            require(source in ids && sources.add(source))
            val pairs = row.getJSONArray(1)
            require(pairs.length() <= 64)
            val seen = HashSet<Int>()
            for (j in 0 until pairs.length()) {
                val pair = pairs.getJSONArray(j)
                val target = pair.getInt(0)
                val weight = pair.getDouble(1)
                require(target != source && target in ids && seen.add(target) && weight > 0 && weight <= 1)
                add(Neighbor(source + IMPORT_OFFSET, j, target + IMPORT_OFFSET, weight))
            }
        }
    }
    return CatalogPackage(digest.take(12), movies, edges)
}
