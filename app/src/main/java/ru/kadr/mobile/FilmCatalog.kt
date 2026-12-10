package ru.kadr.mobile

import android.content.res.AssetManager

private val articles = Regex("^([^()]+), (The|A|An)(?= [(]|$)")

internal fun displayCatalogTitle(raw: String): String = articles.replaceFirst(raw, "$2 $1")

/** Films of the catalogue rows with facts and rating histograms, when [content] belongs to the edition [version]. */
internal fun catalogFilms(rows: List<MovieRecord>, version: String, content: FilmContent?): List<Film> {
    val known = content?.takeIf { it.version == version }
    return rows.map { row ->
        val rawId = row.id - IMPORT_OFFSET
        val info = known?.facts?.get(rawId)
        val note = if (known != null) editorial[rawId] else null
        val title = info?.title.orEmpty().ifBlank { note?.title ?: displayCatalogTitle(row.title) }
        Film(row.id, title, row.year, row.genre, note?.cover ?: 0, note?.summary.orEmpty(), row.title,
            FilmFacts(info?.countries.orEmpty(), info?.minutes, known?.votes?.get(rawId).orEmpty(), info?.people.orEmpty(),
                info?.topics.orEmpty()))
    }
}

/** The bundled catalogue of the APK. */
internal fun bundledContent(assets: AssetManager): FilmContent = assets.open(CONTENT_ASSET).use(FilmContent::read)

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
