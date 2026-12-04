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
            FilmFacts(info?.optJSONArray("director").strings(), info?.optJSONArray("country").strings(),
                info?.optInt("minutes")?.takeIf { it > 0 }, histogram?.let { List(it.length(), it::getInt) }.orEmpty()))
    }
}

internal data class Shelf(val title: String, val genre: String, val years: IntRange? = null)

internal val shelves = listOf(Shelf("Фантастика 90-х", "Sci-Fi", 1990..1999),
    Shelf("Мир анимации", "Animation"), Shelf("Детективы", "Mystery"))

internal fun FilmIndex.shelfFilms(shelf: Shelf): List<Film> =
    byGenre[shelf.genre].orEmpty().asSequence().mapNotNull(byId::get)
        .filter { shelf.years == null || it.year in shelf.years }.take(8).toList()

internal fun FilmIndex.related(film: Film): List<Film> {
    val similar = neighbors[film.id].orEmpty().asSequence().mapNotNull { byId[it.target] }.take(6).toList()
    if (similar.isNotEmpty()) return similar
    return genres[film.id].orEmpty().asSequence().flatMap { byGenre[it].orEmpty().asSequence() }
        .filter { it != film.id }.distinct().take(6).mapNotNull(byId::get).toList()
}
