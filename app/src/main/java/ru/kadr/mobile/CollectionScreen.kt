package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalTime

internal enum class CollectionTab(val label: String) { Saved("Посмотреть"), Rated("Оценки"), People("Люди") }

/** Test tag of the collection's segmented control. */
internal const val COLLECTION_TAG = "collection"

internal class CollectionActions(
    val open: (Int) -> Unit, val unsave: (Film) -> Unit, val editRating: (Int) -> Unit, val findFilm: () -> Unit,
    val rateFirst: () -> Unit, val openPerson: (String) -> Unit, val removePerson: (FavoritePerson) -> Unit,
)

/**
 * Screens 08 and 09, after the library of Apple Music: the large title, a segmented control «Посмотреть · Оценки ·
 * Люди» and the three lists side by side; a swipe moves between them and the control's thumb follows the finger. Labels
 * carry no counts, so the three fit one line; the count closes each list in small grey letters, as in iOS. [tab] is
 * kept by the host, so «Мои оценки» on «Для вас» can open the ratings.
 */
@Composable
internal fun CollectionScreen(modifier: Modifier, lib: Library, tab: CollectionTab, onTab: (CollectionTab) -> Unit,
                              actions: CollectionActions) {
    val tabs = CollectionTab.entries
    val pager = rememberPagerState(tab.ordinal) { tabs.size }
    val still = reducedMotion()
    val currentOnTab by rememberUpdatedState(onTab)
    // The host's tab moves the pager (a tap on the control, or another screen) ...
    LaunchedEffect(tab) {
        if (pager.currentPage != tab.ordinal) {
            if (still) pager.scrollToPage(tab.ordinal) else pager.animateScrollToPage(tab.ordinal)
        }
    }
    // ... and a swipe that settles on another list moves the host's tab.
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { currentOnTab(tabs[it]) } }
    val now = currentMinute()
    Column(modifier) {
        Column(Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 16.dp), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            ScreenTitle("Коллекция")
            SegmentedControl(tabs.map { it.label }, tab.ordinal, { onTab(tabs[it]) }, Modifier.testTag(COLLECTION_TAG),
                position = pager.currentPage + pager.currentPageOffsetFraction)
        }
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { tabs[it].name }) { page ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding,
                top = Space.l, bottom = Space.l)) {
                when (tabs[page]) {
                    CollectionTab.Saved -> savedItems(lib, now, actions)
                    CollectionTab.Rated -> ratedItems(lib, actions)
                    CollectionTab.People -> peopleItems(lib, actions)
                }
            }
        }
    }
}

/** The watchlist: what is left of the evening for each film («до 23:30») and the bookmark that removes it. */
private fun LazyListScope.savedItems(lib: Library, now: LocalTime, actions: CollectionActions) {
    val films = lib.savedOrder.mapNotNull(lib::film)
    if (films.isEmpty()) item {
        EmptyState(R.drawable.bookmark, "Здесь будут планы на вечер", "Сохраняйте фильмы на потом.", "Найти фильм", actions.findFilm)
    }
    grouped(films, "s") { film ->
        FilmRow(film, now, { actions.open(film.id) }) {
            BookmarkButton(true, film.title, { actions.unsave(film) }, style = IconStyle.Plain)
        }
    }
    if (films.isNotEmpty()) item(key = "s-count") { Footer(filmCount(films.size)) }
}

/** Rated films, latest first; the user's score is an accent capsule at the end of the row that reopens the stars. */
private fun LazyListScope.ratedItems(lib: Library, actions: CollectionActions) {
    val films = lib.ratingOrder.mapNotNull(lib::film)
    if (films.isEmpty()) item {
        EmptyState(R.drawable.spark, "Пока без оценок", "По ним строится подборка.", "Оценить знакомые фильмы", actions.rateFirst)
    }
    grouped(films, "r") { film ->
        // Without the audience score in the meta line: two stars side by side would read as one number.
        FilmRow(film, null, { actions.open(film.id) }, showtime = false, score = false) {
            lib.ratings[film.id]?.let { ScoreButton(it, film.title) { actions.editRating(film.id) } }
        }
    }
    if (films.isNotEmpty()) item(key = "r-count") { Footer(plural(films.size, "оценка", "оценки", "оценок")) }
}

/** Favourite people: initials, how many of their films the catalogue has, the heart that removes them. */
private fun LazyListScope.peopleItems(lib: Library, actions: CollectionActions) {
    val people = lib.favorites
    if (people.isEmpty()) item {
        EmptyState(R.drawable.spark, "Пока нет любимых", "Нажмите на актёра или режиссёра в карточке фильма.", "Найти фильм", actions.findFilm)
    }
    itemsIndexed(people, key = { _, person -> "p" + person.id }) { index, person ->
        Column(Modifier.clip(groupShape(index, people.lastIndex)).background(SurfaceColor)) {
            if (index > 0) GroupDivider(Space.l + Avatar + Space.m)
            PersonRow(person, lib.index.byPerson[person.id]?.size ?: 0, { actions.openPerson(person.id) }) { actions.removePerson(person) }
        }
    }
    if (people.isNotEmpty()) item(key = "p-count") { Footer(plural(people.size, "человек", "человека", "человек")) }
}

/** Films as one inset grouped list across lazy items, as «Вся подборка». */
private fun LazyListScope.grouped(films: List<Film>, prefix: String, row: @Composable (Film) -> Unit) =
    itemsIndexed(films, key = { _, film -> prefix + film.id }) { index, film ->
        Column(Modifier.clip(groupShape(index, films.lastIndex)).background(SurfaceColor)) {
            if (index > 0) GroupDivider(RowTextStart)
            row(film)
        }
    }

/** «4 фильма» under a list, as the count at the end of an iOS library list. */
@Composable
private fun Footer(text: String) =
    Text(text, Modifier.fillMaxWidth().padding(top = Space.m), style = MaterialTheme.typography.bodySmall, color = TextMuted,
        textAlign = TextAlign.Center)

/** «★ 4,5» on the accent tint; a tap reopens the rating sheet. Read as the score, then the action. */
@Composable
private fun ScoreButton(rating: Double, title: String, edit: () -> Unit) {
    val score = formatStars(rating)
    Box(Modifier.minimumInteractiveComponentSize().clip(Radius.pill)
        .clickable(role = Role.Button, onClickLabel = "Изменить оценку", onClick = edit)
        .semantics { contentDescription = "Ваша оценка: $score из 5. Изменить оценку «$title»" }, contentAlignment = Alignment.Center) {
        Row(Modifier.clip(Radius.pill).background(AccentTint).padding(horizontal = Space.m, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            Icon(Icons.Default.Star, null, Modifier.size(16.dp), tint = Accent)
            Text(score, color = Accent, style = MaterialTheme.typography.labelLarge)
        }
    }
    Spacer(Modifier.width(Space.xs))
}

private val Avatar = 44.dp

/** Initials on a grey circle, as a contact without a photo in iOS: «Квентин Тарантино» → «КТ». */
internal fun initials(name: String): String =
    name.split(' ', '-').filter { it.isNotBlank() }.let { listOfNotNull(it.firstOrNull(), it.drop(1).lastOrNull()) }
        .joinToString("") { it.first().uppercase() }

@Composable
private fun PersonRow(person: FavoritePerson, films: Int, open: () -> Unit, remove: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Фильмы", onClick = open).padding(start = Space.l, end = Space.xs, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Box(Modifier.size(Avatar).clip(CircleShape).background(RaisedColor), contentAlignment = Alignment.Center) {
            Text(initials(person.name), style = MaterialTheme.typography.titleSmall, color = TextMuted)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(person.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(filmCount(films), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        IconButton(remove) { Icon(Icons.Default.Favorite, "Убрать «${person.name}» из любимых", tint = Accent) }
    }
}
