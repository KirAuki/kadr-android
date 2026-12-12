package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp


/** Catalogue order. Popularity is the number of training votes, the rating is the smoothed training mean. */
enum class Sort(val label: String) { Popular("Популярные"), Rated("По рейтингу"), Newest("Сначала новые"),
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

/** «45 фильмов», «11 198 фильмов»: from ten thousand the digits are grouped by a no-break space, as Russian text sets them. */
internal fun filmCount(n: Int): String {
    val digits = n.toString()
    val number = if (n < 10_000) digits else digits.reversed().chunked(3).joinToString(" ").reversed()
    return plural(n, "фильм", "фильма", "фильмов").replaceFirst(digits, number)
}

/** Genres of the filter sheet by their Russian label; IMAX, a format rather than a genre, goes last. */
internal fun filterGenres(index: FilmIndex): List<String> =
    index.byGenre.keys.sortedWith(compareBy<String> { it == "IMAX" }.thenBy(::genreLabel))

/**
 * Genre tiles of the catalogue, the most populous genre first, each with the most popular film not already on an
 * earlier tile, so no poster repeats. Formats without a [Genre] (IMAX) are left out.
 */
internal fun genreTiles(index: FilmIndex): List<Pair<Genre, Film?>> {
    val used = HashSet<Int>()
    return index.byGenre.entries.mapNotNull { (key, ids) -> Genre.byKey[key]?.let { it to ids } }
        .sortedByDescending { it.second.size }
        .map { (genre, ids) -> genre to ids.firstOrNull(used::add)?.let(index.byId::get) }
}

/** Test tags: the search field, the header of the result list, the discoveries shelf. */
internal const val SEARCH_TAG = "search"
internal const val RESULTS_TAG = "results"
internal const val DISCOVERIES_TAG = "discoveries"

private const val SEARCH_HINT = "Фильмы, люди, сюжеты"

/**
 * Screen 04, laid out after the search tabs of the App Store and Apple Music: the large title with the filter button,
 * a grey search field with «Отменить», the applied conditions as removable capsules, then [browse] (genre tiles and
 * shelves) while nothing is searched, and the matching films as one inset grouped list under their count. Items pad
 * themselves: shelves and the genre row scroll to the screen edges, so the list has no padding of its own.
 */
internal fun LazyListScope.catalogItems(
    lib: Library, query: String, onQuery: (String) -> Unit, filter: CatalogFilter, onFilter: (CatalogFilter) -> Unit,
    results: List<Film>, openFilters: () -> Unit, open: (Int) -> Unit, plotResults: List<Film> = emptyList(),
    browse: (LazyListScope.() -> Unit)? = null,
) {
    val padded = Modifier.padding(horizontal = ScreenPadding)
    item(key = "title") {
        Row(padded, verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle("Каталог", modifier = Modifier.weight(1f))
            FilterButton(filter.count, openFilters)
        }
    }
    item(key = "search") { SearchField(query, onQuery, padded.padding(top = Space.s)) }
    if (filter.count > 0) item(key = "conditions") { Conditions(filter, onFilter, Modifier.padding(top = Space.s)) }
    if (browse != null && query.isBlank() && filter.count == 0) browse()
    if (results.isNotEmpty()) {
        item(key = "count") {
            val count: @Composable (Modifier) -> Unit = {
                Text(filmCount(results.size), it.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            // At a large font «11 198 фильмов» and the order do not share a line: the order goes under the count.
            if (LocalDensity.current.fontScale > 1.3f) Column(padded.padding(top = Space.l).testTag(RESULTS_TAG)) {
                count(Modifier)
                SortMenu(filter.sort, alignEnd = false) { onFilter(filter.copy(sort = it)) }
            } else Row(padded.padding(top = Space.l).testTag(RESULTS_TAG), verticalAlignment = Alignment.CenterVertically) {
                count(Modifier.weight(1f))
                SortMenu(filter.sort) { onFilter(filter.copy(sort = it)) }
            }
        }
        // One inset grouped list across lazy items, as «Вся подборка».
        itemsIndexed(results, key = { _, film -> film.id }) { index, film ->
            Column(padded.clip(groupShape(index, results.lastIndex)).background(SurfaceColor)) {
                if (index > 0) GroupDivider(RowTextStart)
                // Two lines, title and «year · genre · ★»: the user's own scores are in «Коллекция», a second star line here misreads.
                FilmRow(film, null, { open(film.id) }, showtime = false)
            }
        }
    }
    if (plotResults.isNotEmpty()) item(key = "plots") {
        Shelf("В описании сюжета", plotResults, open, Modifier.padding(top = Space.l), ratings = lib.ratings, saved = lib.saved)
    }
    if (results.isEmpty() && plotResults.isEmpty()) item(key = "empty") {
        val searched = query.isNotBlank()
        val filtered = filter.count > 0
        Box(padded) {
            EmptyState(R.drawable.search, "Ничего не найдено",
                when { searched && filtered -> "Проверьте написание или фильтры"; searched -> "Проверьте написание"; else -> "Измените фильтры" },
                "Сбросить " + listOfNotNull("поиск".takeIf { searched }, "фильтры".takeIf { filtered }).joinToString(" и "),
                { onQuery(""); onFilter(CatalogFilter(sort = filter.sort)) })
        }
    }
}

/** The filter button at the large title's right, as the profile button of «Для вас»; filled in the accent with a count when conditions apply. */
@Composable
private fun FilterButton(count: Int, onClick: () -> Unit) {
    val active = count > 0
    // No clip on the 48 dp target: it would cut the count badge at the corner; the ripple stays round without it.
    Box(Modifier.size(TouchTarget).clickable(remember { MutableInteractionSource() }, ripple(bounded = false, radius = TouchTarget / 2),
        role = Role.Button, onClick = onClick)
        .semantics { contentDescription = if (active) "Фильтры, активных: $count" else "Фильтры" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(if (active) Accent else SurfaceColor), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.filter), null, Modifier.size(22.dp), tint = if (active) Ground else Accent)
        }
        // Grows with the font instead of clipping the digit.
        if (active) Box(Modifier.align(Alignment.TopEnd).defaultMinSize(18.dp, 18.dp).clip(Radius.pill).background(TextMain)
            .padding(horizontal = Space.xs),
            contentAlignment = Alignment.Center) {
            // Fixed size: a badge scaled with the font covers the icon. The count is also in the button's description
            // and in the capsules under the search field, which do scale.
            val size = with(LocalDensity.current) { 11.dp.toSp() }
            Text("$count", color = Ground, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                fontSize = size, lineHeight = size, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

/**
 * iOS search field: a grey rounded field with a magnifier, no outline; × clears the text, «Отменить» beside the field
 * clears it and closes the keyboard. The hint is one line, cut with an ellipsis at a large font rather than wrapped.
 */
@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier, hint: String = SEARCH_HINT) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodyLarge.copy(color = TextMain)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(query, onQuery, Modifier.weight(1f).testTag(SEARCH_TAG).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = hint }, textStyle = style, singleLine = true, cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })) { field ->
            Row(Modifier.heightIn(min = TouchTarget).clip(Radius.m).background(FillColor).padding(start = Space.m),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Icon(painterResource(R.drawable.search), null, Modifier.size(20.dp), tint = TextMuted)
                Box(Modifier.weight(1f).padding(vertical = Space.s)) {
                    if (query.isEmpty()) Text(hint, Modifier.clearAndSetSemantics { }, style = style, color = TextMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (query.isEmpty()) Spacer(Modifier.width(Space.xs))
                else Box(Modifier.size(TouchTarget).clip(CircleShape).clickable(role = Role.Button) { onQuery("") }
                    .semantics { contentDescription = "Очистить поиск" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(TextMuted), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Close, null, Modifier.size(14.dp), tint = FillColor)
                    }
                }
            }
        }
        if (focused || query.isNotEmpty()) QuietButton("Отменить", { onQuery(""); focus.clearFocus() }, Modifier.offset(x = QuietInset))
    }
}

/** Applied conditions as accent capsules in one sideways line; a tap removes one. «Сбросить» ends the line when there are several. */
@Composable
private fun Conditions(filter: CatalogFilter, onFilter: (CatalogFilter) -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
        filter.genres.forEach { g ->
            RemovableCapsule(genreLabel(g), "Убрать жанр") { onFilter(filter.copy(genres = filter.genres - g)) }
        }
        if (filter.yearLabel.isNotEmpty()) RemovableCapsule(filter.yearLabel, "Убрать условие по году") {
            onFilter(filter.copy(from = "", to = ""))
        }
        if (filter.hideRated) RemovableCapsule("Без оценённых", "Показывать оценённые") { onFilter(filter.copy(hideRated = false)) }
        if (filter.count > 1) QuietButton("Сбросить", { onFilter(CatalogFilter(sort = filter.sort)) })
    }
}

@Composable
private fun RemovableCapsule(text: String, removeLabel: String, remove: () -> Unit) {
    Box(Modifier.minimumInteractiveComponentSize().clip(Radius.pill).clickable(role = Role.Button, onClickLabel = removeLabel, onClick = remove),
        contentAlignment = Alignment.Center) {
        Row(Modifier.clip(Radius.pill).background(AccentTint).padding(start = 14.dp, end = 10.dp, top = Space.s, bottom = Space.s),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(text, color = Accent, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Default.Close, null, Modifier.size(16.dp), tint = Accent)
        }
    }
}

/**
 * Order of the list: the current one in the accent with a chevron; an iOS pull-down menu on the raised grey. The label,
 * not the button's padding, lines up with the content edge: the right one, or the left one when not [alignEnd].
 */
@Composable
private fun SortMenu(current: Sort, alignEnd: Boolean = true, choose: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.offset(x = if (alignEnd) QuietInset else -QuietInset)) {
        TextButton({ open = true }, Modifier.heightIn(min = TouchTarget), shape = ButtonShape,
            colors = ButtonDefaults.textButtonColors(contentColor = Accent),
            contentPadding = PaddingValues(start = QuietInset, end = QuietInset - Space.xs, top = Space.s, bottom = Space.s)) {
            Text(current.label, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Default.KeyboardArrowDown, "Порядок: ${current.label}. Изменить", Modifier.size(20.dp))
        }
        DropdownMenu(open, { open = false }, shape = Radius.m, containerColor = RaisedColor) {
            Sort.entries.forEach { sort ->
                DropdownMenuItem({ Text(sort.label, style = MaterialTheme.typography.bodyLarge) }, { choose(sort); open = false },
                    trailingIcon = if (sort == current) ({ Icon(Icons.Default.Check, null, tint = Accent) }) else null)
            }
        }
    }
}

internal class BrowseActions(val open: (Int) -> Unit, val genre: (String) -> Unit, val shelf: (Shelf) -> Unit)

/**
 * What the catalogue offers before a search, as the browse part of Apple Music's search tab: genre tiles, discoveries for
 * the user's ratings, films with favourite people and the editorial shelves (moved from «Для вас» in 0.8). Titles only:
 * why a discovery was picked is on its film page.
 */
internal fun LazyListScope.browseItems(lib: Library, state: Recommendations, actions: BrowseActions) {
    item(key = "genres") { GenreTiles(lib.index, actions.genre, Modifier.padding(top = Space.l)) }
    if (state.discoveries.isNotEmpty()) item(key = "discoveries") {
        val films = remember(state.discoveries) { state.discoveries.map { it.film } }
        Shelf("Открытия", films, actions.open, Modifier.padding(top = Space.l).testTag(DISCOVERIES_TAG),
            ratings = lib.ratings, saved = lib.saved)
    }
    if (lib.favorites.isNotEmpty()) item(key = "favorites") {
        val films = remember(lib.index, lib.favorites, lib.ratings.keys) { lib.index.favoriteFilms(lib.favorites, lib.ratings.keys) }
        if (films.isNotEmpty()) Shelf("С вашими любимыми", films, actions.open, Modifier.padding(top = Space.l),
            ratings = lib.ratings, saved = lib.saved)
    }
    shelves.forEach { shelf ->
        if (shelf.genre in lib.index.byGenre) item(key = "shelf-" + shelf.genre) {
            val selection = remember(lib.index, shelf) { lib.index.shelfFilms(shelf) }
            if (selection.isNotEmpty()) Shelf(shelf.title, selection, actions.open, Modifier.padding(top = Space.l),
                action = "Все", onAction = { actions.shelf(shelf) }, ratings = lib.ratings, saved = lib.saved)
        }
    }
}

/** Genre tiles two rows high, scrolling sideways to the screen edges; a tap filters the catalogue by the genre. */
@Composable
private fun GenreTiles(index: FilmIndex, open: (String) -> Unit, modifier: Modifier) {
    val tiles = remember(index) { genreTiles(index) }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val width = (156.dp * scale).coerceAtMost(260.dp)
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        tiles.chunked(2).forEach { column ->
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                column.forEach { (genre, film) -> GenreTile(genre, film.takeIf { scale <= 1.3f }, width) { open(genre.key) } }
            }
        }
    }
}

/**
 * A genre in its own tone with the label at the top and a tilted poster peeking from the lower corner, as the category
 * tiles of Apple Music. The tone keeps TextMain at ≥ 7:1 (GenreArtTest); at a large font the poster is left out, so a
 * wrapped label never runs over it.
 */
@Composable
private fun GenreTile(genre: Genre, film: Film?, width: Dp, open: () -> Unit) {
    Box(Modifier.width(width).heightIn(min = 84.dp).clip(Radius.m).background(genre.tone)
        .clickable(role = Role.Button, onClickLabel = "Показать фильмы", onClick = open)) {
        if (film != null) Poster(film, Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 16.dp).size(44.dp, 66.dp)
            .graphicsLayer { rotationZ = 16f }.clip(Radius.s).clearAndSetSemantics { })
        Text(genre.label, Modifier.padding(Space.m),
            style = MaterialTheme.typography.titleSmall, color = TextMain)
    }
}
