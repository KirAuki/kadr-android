package ru.kadr.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** Loads the next page when fewer than this many rows remain below the visible ones. */
private const val PREFETCH_ROWS = 3

internal class PickActions(val open: (Int) -> Unit, val toggle: (Int) -> Unit, val why: (Int) -> Unit,
                           val hide: (Film) -> Unit, val more: () -> Unit, val retry: () -> Unit)

/**
 * The whole selection, PAGE_SIZE films at a time. Scrolling near the end asks the model for the next page; the
 * list already shown stays while it is calculated, and the end of the candidate pool is stated plainly.
 */
@Composable
internal fun AllPicksScreen(modifier: Modifier, lib: Library, state: Recommendations, actions: PickActions, back: () -> Unit) {
    BackHandler(onBack = back)
    val picks = state.ranking?.picks.orEmpty()
    val list = rememberLazyListState()
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - PREFETCH_ROWS } }
            .distinctUntilChanged().filter { it }.collect { actions.more() }
    }
    // A page that arrives while the end is still visible must trigger the next check as well.
    LaunchedEffect(picks.size, state.computing) {
        val info = list.layoutInfo
        if (!state.computing && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - PREFETCH_ROWS) actions.more()
    }
    LazyColumn(modifier.padding(horizontal = ScreenPadding), list, PaddingValues(vertical = 16.dp)) {
        item { BackHeader("Для вас", back) }
        item { ScreenTitle("Вся подборка", modifier = Modifier.padding(top = Space.m, bottom = Space.l)) }
        // One inset grouped list across lazy items: the first row rounds the top corners, the last the bottom ones.
        itemsIndexed(picks, key = { _, pick -> pick.film.id }) { index, pick ->
            val shape = groupShape(index, picks.lastIndex)
            Column(Modifier.clip(shape).background(SurfaceColor)) {
                if (index > 0) GroupDivider(RowTextStart)
                PickRow(pick, shortReason(pick) { lib.film(it)?.title }, pick.film.id in lib.saved, actions)
            }
        }
        item(key = "footer") {
            Box(Modifier.fillMaxWidth().padding(top = Space.m).heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
                when {
                    state.failed -> TextButton(actions.retry) { Text("Не удалось рассчитать. Повторить") }
                    state.computing -> CircularProgressIndicator(Modifier.size(28.dp).semantics { contentDescription = "Загружаем ещё фильмы" })
                    state.ranking?.exhausted == true -> Text("Больше вариантов нет",
                        style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }
    }
}

/** Corners of row [index] of an inset group of rows 0…[last]. */
internal fun groupShape(index: Int, last: Int): Shape = when {
    last == 0 -> Radius.m
    index == 0 -> RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    index == last -> RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
    else -> RectangleShape
}

/** A film of the selection: title, «year · genre · ★», the reason in one line, the bookmark; swipe left to hide. */
@Composable
private fun PickRow(pick: Pick, reason: String, saved: Boolean, actions: PickActions) {
    val film = pick.film
    SwipeToHide(film.id, { actions.hide(film) }, shape = RectangleShape, surface = SurfaceColor) {
        FilmRow(film, null, { actions.open(film.id) }, caption = reason) {
            BookmarkButton(saved, film.title, { actions.toggle(film.id) }, style = IconStyle.Plain)
        }
    }
}

/** Directors, writers and the first actors of a film; a tap opens the person with their other films. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeopleBlock(facts: FilmFacts, favorites: Set<String>, open: (Credit) -> Unit) {
    val groups = listOf(
        (if (facts.directors.size == 1) "Режиссёр" else "Режиссёры") to facts.directors,
        (if (facts.writers.size == 1) "Сценарист" else "Сценаристы") to facts.writers.take(4),
        "В ролях" to facts.cast.take(8),
    ).filter { it.second.isNotEmpty() }
    if (groups.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        groups.forEach { (label, people) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    people.forEach { person ->
                        val favorite = person.id in favorites
                        AssistChip({ open(person) }, { Text(person.name) }, shape = RoundedCornerShape(50),
                            leadingIcon = if (favorite) ({
                                Icon(Icons.Default.Favorite, "В любимых", Modifier.size(16.dp), tint = Accent)
                            }) else null)
                    }
                }
            }
        }
    }
}

/** A person's films in the catalogue and the «В любимые» toggle that lifts them in the selection. */
@Composable
internal fun PersonSheet(person: Credit, lib: Library, toggle: () -> Unit, open: (Int) -> Unit, close: () -> Unit) {
    val films = remember(lib.index, person.id) { lib.index.byPerson[person.id].orEmpty().mapNotNull(lib.index.byId::get) }
    val favorite = person.id in lib.favoriteIds
    KadrSheet(close) {
        SheetHeader(person.name, close)
        Text(plural(films.size, "фильм", "фильма", "фильмов") + " в каталоге", color = TextMuted)
        if (favorite) SecondaryButton("♥ В любимых · убрать", toggle, Modifier.fillMaxWidth())
        else PrimaryButton("♡ Добавить в любимые", toggle, Modifier.fillMaxWidth())
        val width = tileWidth()
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(films, key = { it.id }) { film ->
                PosterTile(film, Modifier.width(width), film.id in lib.saved, lib.ratings[film.id]) { open(film.id) }
            }
        }
    }
}

/** Films marked «Не интересно», newest first, each with «Вернуть». */
@Composable
internal fun HiddenSheet(lib: Library, unhide: (Int) -> Unit, close: () -> Unit) {
    KadrSheet(close) {
        SheetHeader("Скрытые из подборки", close)
        val films = lib.hiddenOrder.mapNotNull(lib::film)
        if (films.isEmpty()) Text("Скрытых фильмов нет", color = TextMuted)
        films.forEach { film ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Poster(film, Modifier.size(48.dp, 60.dp))
                Column(Modifier.weight(1f)) {
                    Text(film.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(film.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                TextButton({ unhide(film.id) }) { Text("Вернуть") }
            }
        }
    }
}

/** Favourite people as a list for the collection tab. */
@Composable
internal fun FavoriteRow(person: FavoritePerson, films: Int, open: () -> Unit, remove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = open, Modifier.weight(1f), color = SurfaceColor, contentColor = TextMain, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text(person.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(plural(films, "фильм", "фильма", "фильмов") + " в каталоге", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        IconButton(remove) { Icon(Icons.Default.Favorite, "Убрать «${person.name}» из любимых", tint = Accent) }
    }
}
