package ru.kadr.mobile

import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject

private val articles = Regex("^([^()]+), (The|A|An)(?= [(]|$)")

internal fun displayCatalogTitle(raw: String): String = articles.replaceFirst(raw, "$2 $1")

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { getString(it) }

internal fun catalogFilms(rows: List<MovieRecord>, version: String, assets: AssetManager): List<Film> {
    fun read(name: String) = assets.open(name).bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
    val stats = read("ml-1m.stats.json")
    val knownEdition = stats.getString("dataset").take(12) == version
    val votes = if (knownEdition) stats.getJSONObject("votes") else JSONObject()
    val facts = if (knownEdition) read("film-facts.json") else JSONObject()
    return rows.map { row ->
        val rawId = row.id - IMPORT_OFFSET
        val info = facts.optJSONObject(rawId.toString())
        val histogram = votes.optJSONArray(rawId.toString())
        val note = if (knownEdition) editorial[rawId] else null
        val title = info?.optString("ru").orEmpty().ifBlank { note?.title ?: displayCatalogTitle(row.title) }
        Film(row.id, title, row.year, row.genre, note?.cover ?: 0, note?.summary.orEmpty(), row.title,
            FilmFacts(info?.optJSONArray("country").strings(), info?.optInt("minutes")?.takeIf { it > 0 },
                histogram?.let { List(it.length(), it::getInt) }.orEmpty(), credits(info?.optJSONArray("people")),
                info?.optJSONArray("topics").strings()))
    }
}

private val roles = mapOf("d" to Role.Director, "w" to Role.Writer, "a" to Role.Actor)

/** `[[qid, name, d|w|a], …]` in credit order; unknown roles are skipped. */
private fun credits(rows: JSONArray?): List<Credit> = if (rows == null) emptyList() else (0 until rows.length()).mapNotNull {
    val row = rows.getJSONArray(it)
    roles[row.getString(2)]?.let { role -> Credit(row.getString(0), row.getString(1), role) }
}

/**
 * Content edges from `film-similar.json`: for each film the nearest films by plot, people and topics, computed offline
 * from Wikidata and Wikipedia without any ratings. Edges to films missing from [known] are dropped.
 */
internal fun catalogSimilar(assets: AssetManager, known: Set<Int>): Map<Int, List<Neighbor>> = try {
    assets.open("film-similar.json").use { parseSimilar(it, known) }
} catch (e: java.io.FileNotFoundException) { emptyMap() }

internal fun parseSimilar(input: java.io.InputStream, known: Set<Int>): Map<Int, List<Neighbor>> {
    val edges = JSONObject(input.bufferedReader(Charsets.UTF_8).readText()).getJSONObject("edges")
    val out = HashMap<Int, List<Neighbor>>()
    for (key in edges.keys()) {
        val source = IMPORT_OFFSET + key.toInt()
        if (source !in known) continue
        val row = edges.getJSONArray(key)
        out[source] = (0 until row.length()).mapNotNull { i ->
            val pair = row.getJSONArray(i)
            val target = IMPORT_OFFSET + pair.getInt(0)
            if (target in known && target != source) target to pair.getDouble(1) else null
        }.mapIndexed { position, (target, similarity) -> Neighbor(source, position, target, similarity) }
    }
    return out
}

/** Plot text of one film and the Wikipedia edition it was taken from. */
data class Plot(val text: String, val language: String)

/**
 * Reads plots from `film-plots.tsv` (`id<TAB>ru|en<TAB>text`, sorted by id, a literal backslash-n for paragraph breaks) on demand:
 * the file is several megabytes, so it is scanned per request instead of being kept in memory.
 */
internal fun readPlot(assets: AssetManager, filmId: Int): Plot? {
    val rawId = filmId - IMPORT_OFFSET
    if (rawId <= 0) return null
    return try {
        assets.open("film-plots.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.map { it.split('\t', limit = 3) }
                .firstOrNull { it.size == 3 && (it[0].toIntOrNull() ?: 0) >= rawId }
                ?.takeIf { it[0].toIntOrNull() == rawId }
                ?.let { Plot(it[2].replace("\\n", "\n"), it[1]) }
        }
    } catch (e: java.io.FileNotFoundException) { null }
}

internal data class Shelf(val title: String, val genre: String, val years: IntRange? = null)

internal val shelves = listOf(Shelf("Фантастика 90-х", "Sci-Fi", 1990..1999),
    Shelf("Мир анимации", "Animation"), Shelf("Детективы", "Mystery"))

internal fun FilmIndex.shelfFilms(shelf: Shelf): List<Film> =
    byGenre[shelf.genre].orEmpty().asSequence().mapNotNull(byId::get)
        .filter { shelf.years == null || it.year in shelf.years }.take(8).toList()

/** Nearest films by plot, people and topics. */
internal fun FilmIndex.alike(film: Film): List<Film> =
    similar[film.id].orEmpty().asSequence().mapNotNull { byId[it.target] }.take(10).toList()

/** Films of favourite people in popularity order, at most one shelf long. */
internal fun FilmIndex.favoriteFilms(people: List<FavoritePerson>, exclude: Set<Int>): List<Film> =
    people.asSequence().flatMap { byPerson[it.id].orEmpty().asSequence() }.distinct()
        .filter { it !in exclude }.mapNotNull(byId::get).take(12).toList()

/** Any credit of the person, used to reopen their sheet by ID. */
internal fun FilmIndex.credit(id: String): Credit? =
    byPerson[id]?.firstOrNull()?.let(byId::get)?.facts?.people?.firstOrNull { it.id == id }

internal fun FilmIndex.related(film: Film): List<Film> {
    val similar = neighbors[film.id].orEmpty().asSequence().mapNotNull { byId[it.target] }.take(6).toList()
    if (similar.isNotEmpty()) return similar
    return genres[film.id].orEmpty().asSequence().flatMap { byGenre[it].orEmpty().asSequence() }
        .filter { it != film.id }.distinct().take(6).mapNotNull(byId::get).toList()
}
