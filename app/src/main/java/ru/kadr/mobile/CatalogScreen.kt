package ru.kadr.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Applied catalogue conditions: genres joined with OR, the year range and hiding rated films with AND. */
data class CatalogFilter(val genres: List<String> = emptyList(), val from: String = "", val to: String = "",
                         val hideRated: Boolean = false) {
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
            save = { listOf(ArrayList(it.genres), it.from, it.to, it.hideRated) },
            restore = { @Suppress("UNCHECKED_CAST") CatalogFilter(it[0] as List<String>, it[1] as String, it[2] as String, it[3] as Boolean) })
    }
}

internal fun filterCatalog(index: FilmIndex, query: String, filter: CatalogFilter, rated: Set<Int>): List<Film> {
    val search = query.trim().lowercase().replace('ё', 'е')
    if (search.isEmpty() && filter.count == 0) return index.catalog
    val years = filter.years
    return index.catalog.filter { f ->
        (!filter.hideRated || f.id !in rated) && f.year in years && f.searchableTitle.contains(search) &&
            (filter.genres.isEmpty() || index.genres.getValue(f.id).any { it in filter.genres })
    }
}

/** Screen 04: search with the filter button, chips of the conditions and a poster grid. */
internal fun LazyListScope.catalogItems(
    lib: Library, query: String, onQuery: (String) -> Unit, filter: CatalogFilter, onFilter: (CatalogFilter) -> Unit,
    available: List<String>, results: List<Film>, columns: Int, openFilters: () -> Unit, open: (Int) -> Unit,
) {
    item { ScreenTitle("Найдите свой фильм") }
    item {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(query, onQuery, Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(16.dp),
                placeholder = { Text("Название фильма") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = CardColor, focusedContainerColor = CardColor,
                    unfocusedBorderColor = LineColor),
                trailingIcon = if (query.isEmpty()) null else ({
                    IconButton({ onQuery("") }) { Icon(Icons.Default.Close, "Очистить поиск") }
                }))
            BadgedBox(badge = { if (filter.count > 0) Badge(containerColor = Lime, contentColor = Ink) { Text("${filter.count}") } }) {
                SquareButton(R.drawable.nav_settings,
                    if (filter.count == 0) "Фильтры" else "Фильтры, активных: ${filter.count}", openFilters, Modifier.size(56.dp))
            }
        }
    }
    item { FilterChips(filter, available, onFilter) }
    item {
        Text("Найдено: " + results.size, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
    if (results.isEmpty()) item {
        EmptyState(R.drawable.nav_catalog, "Ничего не найдено", "Попробуйте другое название или сбросьте фильтры.",
            "Сбросить поиск и фильтры", { onQuery(""); onFilter(CatalogFilter()) })
    }
    posterGrid(results, columns, lib, open)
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
