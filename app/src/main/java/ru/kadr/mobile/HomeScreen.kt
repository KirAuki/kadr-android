package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Fixed options of the evening filter: label and the longest running time in minutes; null is any length. After them
 * comes [CUSTOM_LIMIT], «До 23:30», an end time the user picks. Labels are short so the four fit one line.
 */
internal val timeLimits = listOf("Любое" to null, "До 2 ч" to 120, "До 1,5 ч" to 90)

/** Index of the user's own end time in the segmented control, after [timeLimits]. */
internal val CUSTOM_LIMIT = timeLimits.size

private val clock = DateTimeFormatter.ofPattern("HH:mm")

/** Minutes from [now] to the next [end]: 20:20 → 23:30 is 190; 23:50 → 01:00 is 70, past midnight. */
internal fun minutesUntil(now: LocalTime, end: LocalTime): Int =
    Math.floorMod(end.toSecondOfDay() / 60 - now.toSecondOfDay() / 60, 24 * 60)

/** The running-time limit of option [index]: fixed, or the time left until [end] for the custom one; null is none. */
internal fun limitMinutes(index: Int, now: LocalTime, end: LocalTime?): Int? =
    if (index == CUSTOM_LIMIT) end?.let { minutesUntil(now, it) } else timeLimits[index].second

/** Labels of the segmented control: the fixed options and «До 23:30», or «До …» before a time is picked. */
internal fun limitLabels(end: LocalTime?): List<String> = timeLimits.map { it.first } + (end?.let { "До ${it.format(clock)}" } ?: "До …")

/** First time offered by the picker: two and a half hours from now, rounded up to the half hour. */
internal fun suggestedEnd(now: LocalTime): LocalTime {
    val minutes = now.toSecondOfDay() / 60 + 150
    return LocalTime.of(0, 0).plusMinutes(((minutes + 29) / 30 * 30).toLong())
}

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
    "Сейчас ${now.format(clock)} · " + when {
        updating -> "обновляем подборку…"
        starting -> "популярное для начала"
        else -> "по вашим оценкам"
    }

internal class HomeActions(
    val open: (Int) -> Unit, val toggle: (Int) -> Unit, val why: (Int) -> Unit, val rateFirst: () -> Unit,
    val showRatings: () -> Unit, val catalog: () -> Unit, val retry: () -> Unit, val allPicks: () -> Unit,
    val hide: (Film) -> Unit, val more: () -> Unit, val setLimit: (Int) -> Unit, val pickEnd: () -> Unit,
)

/**
 * Screen 03, «Для вас», laid out after the App Store «Сегодня» tab: a caption over the large title, the profile mark at
 * its right, an iOS segmented control for the time limit, one large card for tonight and two backups in an inset
 * grouped list. It fits one phone screen and scrolls only at large font sizes. The last finished selection stays on
 * screen while a new one is calculated; the first calculation shows a placeholder; a failed one offers «Повторить».
 */
internal fun LazyListScope.homeItems(lib: Library, state: Recommendations, limitIndex: Int, end: LocalTime?, now: LocalTime,
                                     actions: HomeActions) {
    val ranking = state.ranking
    val picks = ranking?.picks.orEmpty()
    val limit = limitMinutes(limitIndex, now, end)
    val labels = limitLabels(end)
    val shown = fitting(picks, limit)
    val count = lib.ratings.size
    // A short limit can leave fewer than three films on the loaded pages: load more until there are, or none are left.
    val searching = limit != null && shown.size < HOME_FILMS && ranking != null && !ranking.exhausted
    item(key = "title") {
        LaunchedEffect(searching, picks.size, state.computing) { if (searching && !state.computing) actions.more() }
        Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            Row(verticalAlignment = Alignment.Bottom) {
                ScreenTitle("Сегодня вечером", modifier = Modifier.weight(1f),
                    caption = homeSubtitle(now, starting = lib.catalogRatings.isEmpty(), updating = state.computing && ranking != null))
                ProfileButton(if (count == 0) "Оценить фильмы" else "Мои оценки: $count",
                    if (count == 0) actions.rateFirst else actions.showRatings)
            }
            // The custom segment always opens the picker, also when chosen already: that is how the time is changed.
            SegmentedControl(labels, limitIndex, { if (it == CUSTOM_LIMIT) actions.pickEnd() else actions.setLimit(it) })
        }
    }
    val first = shown.firstOrNull()
    when {
        first != null -> {
            item(key = "hero") {
                // «Не интересно» is a swipe: the next film takes the place, with «Отменить» in the snackbar.
                SwipeToHide(first.film.id, { actions.hide(first.film) }, shape = Radius.xl, surface = SurfaceColor) {
                    FilmHeroCard(first.film, now, first.film.id in lib.saved, { actions.open(first.film.id) },
                        { actions.toggle(first.film.id) }, caption = shortReason(first) { lib.film(it)?.title },
                        why = { actions.why(first.film.id) })
                }
            }
            if (count == 0) item(key = "rate") { RateFirst(actions.rateFirst) }
            val backups = shown.drop(1).take(HOME_FILMS - 1)
            if (backups.isNotEmpty()) item(key = "backups") {
                Column {
                    SectionHeader("Или один из этих", action = "Вся подборка", onAction = actions.allPicks)
                    InsetGroup {
                        backups.forEachIndexed { index, pick ->
                            if (index > 0) GroupDivider(RowTextStart)
                            SwipeToHide(pick.film.id, { actions.hide(pick.film) }, shape = RectangleShape, surface = SurfaceColor) {
                                FilmRow(pick.film, now, { actions.open(pick.film.id) }, userRating = lib.ratings[pick.film.id])
                            }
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
                InsetGroup {
                    FilmRowBones()
                    FilmRowBones()
                }
            }
        }
        limit != null -> item(key = "none-fit") {
            EmptyState(R.drawable.spark, "Нет фильмов ${labels[limitIndex].lowercase()}",
                if (limitIndex == CUSTOM_LIMIT) "Ни один фильм подборки не успеет закончиться к этому времени."
                else "В подборке не осталось фильмов такой длины.", "Любое время", { actions.setLimit(0) })
        }
        else -> item(key = "done") {
            EmptyState(R.drawable.spark, "Вы оценили весь каталог", "Новых фильмов для подборки не осталось.",
                "Открыть оценки", actions.showRatings)
        }
    }
}

/** The bracket К in a round tile at the large title's right, as the account button of Apple's apps. */
@Composable
private fun ProfileButton(description: String, onClick: () -> Unit) {
    Box(Modifier.size(TouchTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(SurfaceColor), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.kadr), null, Modifier.size(28.dp), tint = Accent)
        }
    }
}

/** For a new user only: the selection is generic until they rate a few films. */
@Composable
private fun RateFirst(rate: () -> Unit) {
    InsetGroup {
        Row(Modifier.padding(start = Space.l, end = Space.m, top = Space.m, bottom = Space.m),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            Text("Оцените несколько фильмов — подборка станет вашей", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium)
            SecondaryButton("Оценить фильмы", rate)
        }
    }
}

/** «До какого времени?»: a 24-hour clock picker for the end of the evening. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EndTimeDialog(initial: LocalTime, confirm: (LocalTime) -> Unit, dismiss: () -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    AlertDialog(onDismissRequest = dismiss, containerColor = SurfaceColor,
        title = { Text("До какого времени смотреть?", Modifier.semantics { heading() }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.l)) {
                Text("Покажем фильмы, которые успеют закончиться.", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                TimePicker(state, colors = TimePickerDefaults.colors(clockDialColor = RaisedColor))
            }
        },
        confirmButton = { QuietButton("Готово", { confirm(LocalTime.of(state.hour, state.minute)) }) },
        dismissButton = { QuietButton("Отмена", dismiss, color = TextMuted) })
}
