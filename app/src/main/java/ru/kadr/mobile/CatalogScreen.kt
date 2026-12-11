package ru.kadr.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Catalogue order. Popularity is the number of training votes, the rating is the smoothed training mean. */
enum class Sort(val label: String) { Popular("Популярные"), Rated("Высокий рейтинг"), Newest("Сначала новые"),
    Oldest("Сначала старые"), Title("По названию") }

/** Applied catalogue conditions: genres joined with OR, the year range and hiding rated films with AND. */
data class CatalogFilter(val genres: List<String> = emptyList(), val from: String = "", val to: String = "",
                         val hideRated: Boolean = false, val sort: Sort = Sort.Popular) {
    val count get() = genres.size + (if (from.isNotEmpty() || to.isNotEmpty()) 1 else 0) + (if (hideRated) 1 else 0)
    val years get() = (from.toIntOrNull() ?: 0)..(to.toIntOrNull() ?: 9999)
    val yearLabel get() = when {
        from.isNotEmpty() && to.isNotEmpty() -> if (from == to) from else "$from–$to"
        from.isNotEmpty() -> "с $from"
        to.isNotEmpty() -> "до $to"
        else -> ""
    }

    fun yearError(): String? = when {
        listOf(from, to).any { it.isNotEmpty() && it.length != 4 } -> "Укажите год из четырёх цифр."
        years.first > years.last -> "Год «от» не может быть больше года «до»."
        else -> null
    }

    companion object {
        val saver: Saver<CatalogFilter, Any> = listSaver(
            save = { listOf(ArrayList(it.genres), it.from, it.to, it.hideRated, it.sort.name) },
            restore = { @Suppress("UNCHECKED_CAST") CatalogFilter(it[0] as List<String>, it[1] as String, it[2] as String,
                it[3] as Boolean, Sort.valueOf(it[4] as String)) })
    }
}

private val titleOrder = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("ru"))

internal fun sortCatalog(index: FilmIndex, films: List<Film>, sort: Sort): List<Film> = when (sort) {
    Sort.Popular -> films.sortedWith(compareByDescending<Film> { it.facts.voteCount }.thenBy { it.id })
    Sort.Rated -> films.sortedWith(compareByDescending<Film> { index.popularity[it.id] ?: 0.0 }.thenBy { it.id })
    Sort.Newest -> films.sortedWith(compareByDescending<Film> { it.year }.thenBy { it.id })
    Sort.Oldest -> films.sortedWith(compareBy<Film> { if (it.year > 0) it.year else Int.MAX_VALUE }.thenBy { it.id })
    Sort.Title -> films.sortedWith(compareBy(titleOrder) { it.title })
}

/** Shortest query that is also looked up in plots. */
internal const val PLOT_QUERY_MIN = 3

/** Plot matches in [ids] order that pass the catalogue conditions and are not already among [shown]. */
internal fun filterPlotMatches(index: FilmIndex, ids: List<Int>, filter: CatalogFilter, rated: Set<Int>, shown: List<Film>,
                               limit: Int = 20): List<Film> {
    val skip = shown.mapTo(HashSet()) { it.id }
    return ids.asSequence().filter { it !in skip }.mapNotNull(index.byId::get).filter { f ->
        (!filter.hideRated || f.id !in rated) && f.year in filter.years &&
            (filter.genres.isEmpty() || index.genres.getValue(f.id).any { it in filter.genres })
    }.take(limit).toList()
}

/** A query matches the Russian and original titles or the name of a director, writer or actor. */
internal fun filterCatalog(index: FilmIndex, query: String, filter: CatalogFilter, rated: Set<Int>): List<Film> {
    val search = query.trim().normalizedSearch()
    val years = filter.years
    val found = if (search.isEmpty() && filter.count == 0) index.catalog else index.catalog.filter { f ->
        (!filter.hideRated || f.id !in rated) && f.year in years &&
            (f.searchableTitle.contains(search) || f.searchablePeople.contains(search)) &&
            (filter.genres.isEmpty() || index.genres.getValue(f.id).any { it in filter.genres })
    }
    return sortCatalog(index, found, filter.sort)
}

/** Screen 04: search with the filter button, chips of the conditions and a poster grid. */
internal fun LazyListScope.catalogItems(
    lib: Library, query: String, onQuery: (String) -> Unit, filter: CatalogFilter, onFilter: (CatalogFilter) -> Unit,
    available: List<String>, results: List<Film>, columns: Int, openFilters: () -> Unit, open: (Int) -> Unit,
    plotResults: List<Film> = emptyList(), browse: (LazyListScope.() -> Unit)? = null,
) {
    item { ScreenTitle("Найдите свой фильм") }
    item {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(query, onQuery, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(16.dp),
                placeholder = { Text("Название, имя или сюжет") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = SurfaceColor, focusedContainerColor = SurfaceColor,
                    unfocusedBorderColor = LineColor),
                trailingIcon = if (query.isEmpty()) null else ({
                    IconButton({ onQuery("") }) { Icon(Icons.Default.Close, "Очистить поиск") }
                }))
            BadgedBox(badge = { if (filter.count > 0) Badge(containerColor = Accent, contentColor = Ground) { Text("${filter.count}") } }) {
                SquareButton(R.drawable.nav_settings,
                    if (filter.count == 0) "Фильтры" else "Фильтры, активных: ${filter.count}", openFilters, Modifier.size(56.dp))
            }
        }
    }
    item { FilterChips(filter, available, onFilter) }
    // Shelves to browse while nothing is searched or filtered; the whole catalogue follows under them.
    if (browse != null && query.isBlank() && filter.count == 0) browse()
    item {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Найдено: " + results.size, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = TextMuted)
            SortMenu(filter.sort) { onFilter(filter.copy(sort = it)) }
        }
    }
    if (plotResults.isNotEmpty()) item(key = "plots") {
        FilmShelf("В описании сюжета", plotResults, lib.saved, lib.ratings, open)
    }
    if (results.isEmpty() && plotResults.isEmpty()) item {
        EmptyState(R.drawable.nav_catalog, "Ничего не найдено", "Попробуйте другие слова или сбросьте фильтры.",
            "Сбросить поиск и фильтры", { onQuery(""); onFilter(CatalogFilter(sort = filter.sort)) })
    }
    posterGrid(results, columns, lib, open)
}

@Composable
private fun SortMenu(current: Sort, choose: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) {
            Text(current.label, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Default.ArrowDropDown, "Порядок: ${current.label}. Изменить")
        }
        DropdownMenu(open, { open = false }) {
            Sort.entries.forEach { sort ->
                DropdownMenuItem({ Text(sort.label) }, { choose(sort); open = false },
                    trailingIcon = if (sort == current) ({ Icon(Icons.Default.Check, null) }) else null)
            }
        }
    }
}

/** «Все» and quick genre chips; active year and «Скрыть оценённые» conditions appear as removable chips. */
@Composable
private fun FilterChips(filter: CatalogFilter, available: List<String>, onFilter: (CatalogFilter) -> Unit) {
    val ordered = filter.genres + available.filter { it !in filter.genres }
    val shape = RoundedCornerShape(50)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(filter.genres.isEmpty(), { onFilter(filter.copy(genres = emptyList())) }, { Text("Все") }, shape = shape) }
        if (filter.yearLabel.isNotEmpty()) item {
            InputChip(true, { onFilter(filter.copy(from = "", to = "")) }, { Text(filter.yearLabel) }, shape = shape,
                trailingIcon = { Icon(Icons.Default.Close, "Убрать условие по году", Modifier.size(16.dp)) })
        }
        if (filter.hideRated) item {
            InputChip(true, { onFilter(filter.copy(hideRated = false)) }, { Text("Без оценённых") }, shape = shape,
                trailingIcon = { Icon(Icons.Default.Close, "Показывать оценённые", Modifier.size(16.dp)) })
        }
        items(ordered, key = { it }) { g ->
            val on = g in filter.genres
            FilterChip(on, { onFilter(filter.copy(genres = if (on) filter.genres - g else filter.genres + g)) },
                { Text(genreLabel(g)) }, shape = shape)
        }
    }
}

internal const val DISCOVERIES_TAG = "discoveries"

internal class BrowseActions(val open: (Int) -> Unit, val toggle: (Int) -> Unit, val why: (Int) -> Unit,
                             val shelf: (Shelf) -> Unit, val favorites: () -> Unit)

/**
 * Shelves of the catalogue (moved from «Для вас» in 0.8, so that screen fits on one page): discoveries for the user's
 * ratings, films with favourite people, and the editorial genre shelves.
 */
internal fun LazyListScope.browseItems(lib: Library, state: Recommendations, actions: BrowseActions) {
    if (state.discoveries.isNotEmpty()) item(key = "discoveries") {
        val width = tileWidth()
        Column(Modifier.testTag(DISCOVERIES_TAG), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                ShelfHeader("Открытия", null)
                Text("Малоизвестные фильмы, которые подходят к вашим оценкам", style = MaterialTheme.typography.bodySmall,
                    color = TextMuted)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.discoveries, key = { it.film.id }) { pick ->
                    val movie = pick.film
                    PosterTile(movie, Modifier.width(width), movie.id in lib.saved, lib.ratings[movie.id],
                        toggle = { actions.toggle(movie.id) }, why = { actions.why(movie.id) }) { actions.open(movie.id) }
                }
            }
        }
    }
    if (lib.favorites.isNotEmpty()) item(key = "favorites") {
        val films = remember(lib.index, lib.favorites, lib.ratings.keys) { lib.index.favoriteFilms(lib.favorites, lib.ratings.keys) }
        if (films.isNotEmpty()) FilmShelf("С вашими любимыми", films, lib.saved, lib.ratings, actions.open, actions.favorites, "Любимые")
    }
    shelves.forEach { shelf ->
        if (shelf.genre in lib.index.byGenre) item(key = "shelf-" + shelf.genre) {
            val selection = remember(lib.index, shelf) { lib.index.shelfFilms(shelf) }
            if (selection.isNotEmpty()) FilmShelf(shelf.title, selection, lib.saved, lib.ratings, actions.open, showAll = { actions.shelf(shelf) })
        }
    }
}

internal fun LazyListScope.posterGrid(films: List<Film>, columns: Int, lib: Library, open: (Int) -> Unit) {
    if (columns == 1) {
        items(films, key = { it.id }) { movie -> MovieRow(movie, lib.ratings[movie.id], movie.id in lib.saved) { open(movie.id) } }
    } else items((films.size + columns - 1) / columns, key = { films[it * columns].id }) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(columns) { col ->
                val movie = films.getOrNull(row * columns + col)
                if (movie == null) Spacer(Modifier.weight(1f))
                else PosterTile(movie, Modifier.weight(1f), movie.id in lib.saved, lib.ratings[movie.id]) { open(movie.id) }
            }
        }
    }
}

internal fun gridColumns(maxWidth: Dp, tile: Dp) = ((maxWidth + 12.dp) / (tile + 12.dp)).toInt().coerceIn(1, 4)
