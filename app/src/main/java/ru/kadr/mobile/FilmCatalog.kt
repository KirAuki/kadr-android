package ru.kadr.mobile

import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.InputStream

private val articles = Regex("^([^()]+), (The|A|An)(?= [(]|$)")

internal fun displayCatalogTitle(raw: String): String = articles.replaceFirst(raw, "$2 $1")

/**
 * Calls [entry] for each key of the JSON object the tokener stands before; [entry] must consume the value (nextValue()
 * or a nested forEachEntry). Only one value is materialised at a time: a whole-document JSONObject of the 32M content
 * assets took tens of megabytes at start-up and ran the 192 MB app heap out of memory.
 */
internal fun JSONTokener.forEachEntry(entry: JSONTokener.(String) -> Unit) {
    if (nextClean() != '{') throw syntaxError("Expected {")
    if (nextClean() == '}') return
    back()
    while (true) {
        val key = nextValue() as? String ?: throw syntaxError("Expected a key")
        if (nextClean() != ':') throw syntaxError("Expected :")
        entry(key)
        when (nextClean()) {
            ',' -> continue
            '}' -> return
            else -> throw syntaxError("Expected , or }")
        }
    }
}

private fun InputStream.tokener() = JSONTokener(String(readBytes(), Charsets.UTF_8))

private fun JSONArray?.strings(shared: (String) -> String): List<String> =
    if (this == null) emptyList() else List(length()) { shared(getString(it)) }

/** What the app keeps of one `film-facts.json` entry. */
private class FactRow(val title: String, val countries: List<String>, val minutes: Int?, val people: List<Credit>,
                      val topics: List<String>)

/**
 * Facts keyed by MovieLens ID. The same people, countries and topics recur across thousands of films, so equal strings
 * share one instance.
 */
private fun readFacts(input: InputStream): Map<Int, FactRow> {
    val pool = HashMap<String, String>()
    val shared = { s: String -> pool.getOrPut(s) { s } }
    val out = HashMap<Int, FactRow>()
    input.tokener().forEachEntry { key ->
        val info = nextValue() as JSONObject
        out[key.toInt()] = FactRow(info.optString("ru"), info.optJSONArray("country").strings(shared),
            info.optInt("minutes").takeIf { it > 0 }, credits(info.optJSONArray("people"), shared),
            info.optJSONArray("topics").strings(shared))
    }
    return out
}

/** `{"dataset": hash, "votes": {id: [count per half star], …}}`; null when [version] is another edition. */
private fun readVotes(input: InputStream, version: String): Map<Int, List<Int>>? {
    var dataset: String? = null
    val votes = HashMap<Int, List<Int>>()
    input.tokener().forEachEntry { key ->
        when (key) {
            "dataset" -> dataset = nextValue() as String
            "votes" -> forEachEntry { id -> val row = nextValue() as JSONArray; votes[id.toInt()] = List(row.length(), row::getInt) }
            else -> nextValue()
        }
    }
    return votes.takeIf { dataset?.take(12) == version }
}

internal fun catalogFilms(rows: List<MovieRecord>, version: String, assets: AssetManager): List<Film> {
    val votes = assets.open(STATS_ASSET).use { readVotes(it, version) }
    val knownEdition = votes != null
    val facts = if (knownEdition) assets.open("film-facts.json").use(::readFacts) else emptyMap()
    return rows.map { row ->
        val rawId = row.id - IMPORT_OFFSET
        val info = facts[rawId]
        val note = if (knownEdition) editorial[rawId] else null
        val title = info?.title.orEmpty().ifBlank { note?.title ?: displayCatalogTitle(row.title) }
        Film(row.id, title, row.year, row.genre, note?.cover ?: 0, note?.summary.orEmpty(), row.title,
            FilmFacts(info?.countries.orEmpty(), info?.minutes, votes?.get(rawId).orEmpty(), info?.people.orEmpty(),
                info?.topics.orEmpty()))
    }
}

private val roles = mapOf("d" to Role.Director, "w" to Role.Writer, "a" to Role.Actor)

/** `[[qid, name, d|w|a], …]` in credit order; unknown roles are skipped. */
private fun credits(rows: JSONArray?, shared: (String) -> String): List<Credit> =
    if (rows == null) emptyList() else (0 until rows.length()).mapNotNull {
        val row = rows.getJSONArray(it)
        roles[row.getString(2)]?.let { role -> Credit(shared(row.getString(0)), shared(row.getString(1)), role) }
    }

/**
 * Content edges from `film-similar.json`: for each film the nearest films by plot, people and topics, computed offline
 * from Wikidata and Wikipedia without any ratings. Edges to films missing from [known] are dropped.
 */
internal fun catalogSimilar(assets: AssetManager, known: Set<Int>): Map<Int, List<Neighbor>> = try {
    assets.open("film-similar.json").use { parseSimilar(it, known) }
} catch (e: java.io.FileNotFoundException) { emptyMap() }

internal fun parseSimilar(input: InputStream, known: Set<Int>): Map<Int, List<Neighbor>> {
    val out = HashMap<Int, List<Neighbor>>()
    input.tokener().forEachEntry { key ->
        if (key != "edges") { nextValue(); return@forEachEntry }
        forEachEntry { id ->
            val row = nextValue() as JSONArray
            val source = IMPORT_OFFSET + id.toInt()
            if (source !in known) return@forEachEntry
            out[source] = (0 until row.length()).mapNotNull { i ->
                val pair = row.getJSONArray(i)
                val target = IMPORT_OFFSET + pair.getInt(0)
                if (target in known && target != source) target to pair.getDouble(1) else null
            }.mapIndexed { position, (target, similarity) -> Neighbor(source, position, target, similarity) }
        }
    }
    return out
}

/**
 * Plot text of one film and where it came from: `ru` and `en` are Wikipedia editions, `mt` is an offline machine
 * translation of the English article (research/translate_plots.py).
 */
data class Plot(val text: String, val language: String) {
    val source: String get() = when (language) {
        "en" -> "Английская Википедия · CC BY-SA 4.0"
        "mt" -> "Машинный перевод статьи английской Википедии · CC BY-SA 4.0"
        else -> "Википедия · CC BY-SA 4.0"
    }
}

/** Number of plot files; mirrors PLOT_FILES in research/build_content.py. */
internal const val PLOT_FILES = 64

/**
 * Reads a plot on demand from `film-plots/NN.tsv`, NN = MovieLens ID modulo [PLOT_FILES] (`id<TAB>ru|en<TAB>text`, sorted
 * by id, a literal backslash-n for paragraph breaks). All plots together weigh tens of megabytes, so they are neither kept
 * in memory nor scanned whole: one file holds about 1/64 of them.
 */
internal fun readPlot(assets: AssetManager, filmId: Int): Plot? {
    val rawId = filmId - IMPORT_OFFSET
    if (rawId <= 0) return null
    val name = "film-plots/%02d.tsv".format(rawId % PLOT_FILES)
    return try {
        assets.open(name).bufferedReader(Charsets.UTF_8).useLines { lines -> findPlot(lines, rawId) }
    } catch (e: java.io.FileNotFoundException) { null }
}

/** The plot of [rawId] in id-sorted `id<TAB>language<TAB>text` lines; stops at the first larger id. */
internal fun findPlot(lines: Sequence<String>, rawId: Int): Plot? {
    for (line in lines) {
        val tab = line.indexOf('\t')
        if (tab <= 0) continue
        val id = line.substring(0, tab).toIntOrNull() ?: continue
        if (id > rawId) return null
        if (id < rawId) continue
        val parts = line.split('\t', limit = 3)
        return if (parts.size == 3) Plot(parts[2].replace("\\n", "\n"), parts[1]) else null
    }
    return null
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
