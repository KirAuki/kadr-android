package ru.kadr.mobile

import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject

const val IMPORT_OFFSET = 1_000_000
data class CatalogPackage(val version: String, val movies: List<MovieRecord>, val edges: List<Neighbor>)

fun readCatalog(input: InputStream): CatalogPackage {
    val bytes = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        require(bytes.size() + n <= 16_000_000) { "Размер пакета превышает 16 МБ" }
        bytes.write(buffer, 0, n)
    }
    val envelope = JSONObject(bytes.toString("UTF-8"))
    val payload = envelope.getString("payload")
    val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
    require(digest == envelope.getString("sha256")) { "Контрольная сумма пакета не совпала" }
    val data = JSONObject(payload)
    require(data.getInt("schema") == 1 && data.getString("dataset") == "ml-1m") { "Неизвестный формат каталога" }
    val movieArray = data.getJSONArray("movies")
    require(movieArray.length() in 1..5000)
    val ids = HashSet<Int>()
    val movies = List(movieArray.length()) { i ->
        val r = movieArray.getJSONArray(i)
        val id = r.getInt(0)
        val year = r.getInt(2)
        val pop = r.getDouble(4)
        require(id in 1..999999 && ids.add(id) && year in 0..2100 && pop in 0.0..1.0)
        val title = r.getString(1)
        val genres = r.getString(3)
        require(title.isNotBlank() && title.length <= 512 && genres.length in 1..256)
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
