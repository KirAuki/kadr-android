package ru.kadr.mobile

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal const val DISCOVERIES_TAG = "discoveries"

internal class HomeActions(
    val open: (Int) -> Unit, val toggle: (Int) -> Unit, val why: (Int) -> Unit, val rateFirst: () -> Unit,
    val showRatings: () -> Unit, val catalog: () -> Unit, val retry: () -> Unit, val shelf: (Shelf) -> Unit,
    val allPicks: () -> Unit, val hide: (Film) -> Unit, val favorites: () -> Unit,
)

/**
 * Screen 03. The last finished selection stays on screen while a new one is calculated; the first calculation shows
 * a skeleton; a failed calculation offers «Повторить» and the catalogue.
 */
internal fun LazyListScope.homeItems(lib: Library, state: Recommendations, actions: HomeActions) {
    val ranking = state.ranking
    val picks = ranking?.picks.orEmpty()
    val starting = lib.catalogRatings.isEmpty()
    item {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Brand(Modifier.weight(1f))
            // Shortcut to the profile: the rating history, or the first ratings while it is empty.
            val count = lib.ratings.size
            Text(if (count == 0) "Оценить фильмы" else "Мои оценки · $count",
                Modifier.clip(RoundedCornerShape(50)).border(1.dp, LineColor, RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClick = if (count == 0) actions.rateFirst else actions.showRatings)
                    .heightIn(min = 40.dp).wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 14.dp),
                style = MaterialTheme.typography.labelMedium)
        }
    }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (starting) "ПОПУЛЯРНОЕ ДЛЯ НАЧАЛА" else "ПОДБОРКА ПО ВАШИМ ОЦЕНКАМ", Modifier.weight(1f),
                    color = Accent, fontSize = 11.sp, letterSpacing = 1.4.sp)
                if (state.computing && ranking != null) CircularProgressIndicator(
                    Modifier.size(16.dp).semantics { contentDescription = "Подборка обновляется" }, strokeWidth = 2.dp)
                else IconButton(actions.retry) { Icon(Icons.Default.Refresh, "Обновить подборку", tint = TextMuted) }
            }
            Text(buildAnnotatedString { append("Ваш "); withStyle(SpanStyle(color = Accent)) { append("вечер.") } },
                fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-1.2).sp, fontWeight = FontWeight.Bold)
        }
    }
    val first = picks.firstOrNull()
    when {
        first != null -> {
            item(key = "featured") {
                FeaturedFilm(first, shortReason(first) { lib.film(it)?.title }, first.film.id in lib.saved,
                    why = { actions.why(first.film.id) }, toggle = { actions.toggle(first.film.id) },
                    open = { actions.open(first.film.id) }, hide = { actions.hide(first.film) })
            }
            if (picks.size > 1) item(key = "more") {
                val width = tileWidth()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShelfHeader("Ещё может понравиться", actions.allPicks, "Вся подборка")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(picks.drop(1).take(PAGE_SIZE - 1), key = { it.film.id }) { pick ->
                            val movie = pick.film
                            PosterTile(movie, Modifier.width(width), movie.id in lib.saved, lib.ratings[movie.id],
                                toggle = { actions.toggle(movie.id) }, why = { actions.why(movie.id) }) { actions.open(movie.id) }
                        }
                    }
                }
            }
        }
        state.failed -> item {
            EmptyState(R.drawable.spark, "Не удалось рассчитать подборку", "Каталог и коллекция доступны. Попробуйте рассчитать ещё раз.",
                "Повторить", actions.retry, "Открыть каталог", actions.catalog)
        }
        ranking == null || state.computing -> item { RecommendationSkeleton() }
        else -> item {
            EmptyState(R.drawable.spark, "Вы оценили весь каталог", "Новых фильмов для подборки не осталось.",
                "Открыть оценки", actions.showRatings)
        }
    }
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
        if (shelf.genre in lib.index.byGenre) item(key = shelf.genre) {
            val selection = remember(lib.index, shelf) { lib.index.shelfFilms(shelf) }
            if (selection.isNotEmpty()) FilmShelf(shelf.title, selection, lib.saved, lib.ratings, actions.open, showAll = { actions.shelf(shelf) })
        }
    }
}
