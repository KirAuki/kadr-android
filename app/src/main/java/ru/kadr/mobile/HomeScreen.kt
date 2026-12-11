package ru.kadr.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Options of the evening filter: label and the longest running time in minutes; null is any length. */
internal val timeLimits = listOf("Любое время" to null, "До 2 ч" to 120, "До 1,5 ч" to 90)

/** Films the home screen shows: the main one and the backups under it. */
internal const val HOME_FILMS = 3

/**
 * Picks that fit [limit] minutes, in ranking order. The filter only selects from the ranking and never reorders it.
 * A film of unknown length passes only without a limit: nobody can promise it ends in time.
 */
internal fun fitting(picks: List<Pick>, limit: Int?): List<Pick> =
    if (limit == null) picks else picks.filter { (it.film.facts.minutes ?: Int.MAX_VALUE) <= limit }

/** «Сейчас 20:20 · по вашим оценкам»: the clock the end times count from, and where the selection comes from. */
internal fun homeSubtitle(now: LocalTime, starting: Boolean, updating: Boolean): String =
    "Сейчас ${now.format(DateTimeFormatter.ofPattern("HH:mm"))} · " + when {
        updating -> "обновляем подборку…"
        starting -> "популярное для начала"
        else -> "по вашим оценкам"
    }

internal class HomeActions(
    val open: (Int) -> Unit, val toggle: (Int) -> Unit, val why: (Int) -> Unit, val rateFirst: () -> Unit,
    val showRatings: () -> Unit, val catalog: () -> Unit, val retry: () -> Unit, val allPicks: () -> Unit,
    val hide: (Film) -> Unit, val more: () -> Unit, val setLimit: (Int) -> Unit,
)

/**
 * Screen 03, «Для вас»: one film for tonight and two backups, sized to fit one phone screen without scrolling (it
 * scrolls only at large font sizes). The last finished selection stays on screen while a new one is calculated; the
 * first calculation shows a placeholder; a failed one offers «Повторить» and the catalogue. Shelves live in the catalogue.
 */
internal fun LazyListScope.homeItems(lib: Library, state: Recommendations, limitIndex: Int, now: LocalTime, actions: HomeActions) {
    val ranking = state.ranking
    val picks = ranking?.picks.orEmpty()
    val limit = timeLimits[limitIndex].second
    val shown = fitting(picks, limit)
    // A short limit can leave fewer than three films on the loaded pages: load more until there are, or none are left.
    val searching = limit != null && shown.size < HOME_FILMS && ranking != null && !ranking.exhausted
    item(key = "top") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Brand(Modifier.weight(1f))
            val count = lib.ratings.size
            if (count == 0) OutlineButton("Оценить фильмы", actions.rateFirst)
            else OutlineButton(plural(count, "оценка", "оценки", "оценок"), actions.showRatings)
        }
    }
    item(key = "title") {
        LaunchedEffect(searching, picks.size, state.computing) { if (searching && !state.computing) actions.more() }
        Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            ScreenTitle("Сегодня вечером",
                homeSubtitle(now, starting = lib.catalogRatings.isEmpty(), updating = state.computing && ranking != null))
            ChoiceGroup(timeLimits.map { it.first }, limitIndex, actions.setLimit)
        }
    }
    val first = shown.firstOrNull()
    when {
        first != null -> {
            item(key = "hero") {
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    // «Не интересно» is a swipe: the next film takes the place, with «Отменить» in the snackbar.
                    SwipeToHide(first.film.id, { actions.hide(first.film) }, shape = Radius.xl, surface = SurfaceColor) {
                        FilmHeroCard(first.film, now, first.film.id in lib.saved, { actions.open(first.film.id) },
                            { actions.toggle(first.film.id) })
                    }
                    ReasonLine(shortReason(first) { lib.film(it)?.title }) { actions.why(first.film.id) }
                }
            }
            val backups = shown.drop(1).take(HOME_FILMS - 1)
            if (backups.isNotEmpty()) item(key = "backups") {
                Column {
                    SectionHeader("Или один из этих", action = "Вся подборка", onAction = actions.allPicks)
                    backups.forEachIndexed { index, pick ->
                        if (index > 0) HorizontalDivider(color = DividerColor)
                        SwipeToHide(pick.film.id, { actions.hide(pick.film) }) {
                            FilmRow(pick.film, now, { actions.open(pick.film.id) }, userRating = lib.ratings[pick.film.id])
                        }
                    }
                }
            }
        }
        state.failed -> item(key = "failed") {
            EmptyState(R.drawable.spark, "Не удалось рассчитать подборку", "Каталог и коллекция доступны. Попробуйте рассчитать ещё раз.",
                "Повторить", actions.retry, "Открыть каталог", actions.catalog)
        }
        ranking == null || state.computing || searching -> item(key = "loading") {
            Placeholder("Подборка рассчитывается") {
                FilmHeroBones()
                FilmRowBones()
                FilmRowBones()
            }
        }
        limit != null -> item(key = "none-fit") {
            EmptyState(R.drawable.spark, "Нет фильмов ${timeLimits[limitIndex].first.lowercase()}",
                "В подборке не осталось фильмов такой длины.", "Любое время", { actions.setLimit(0) })
        }
        else -> item(key = "done") {
            EmptyState(R.drawable.spark, "Вы оценили весь каталог", "Новых фильмов для подборки не осталось.",
                "Открыть оценки", actions.showRatings)
        }
    }
}
