package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Films for the previews and the component screenshots (androidTest ComponentShots). Real MovieLens ids, so a device
 * loads their TMDB posters; Android Studio's preview shows the typographic covers instead.
 */
internal object SampleFilms {
    val memento = film(4226, "Помни", 2000, "Mystery · Thriller", 113, 4.1)
    val fargo = film(608, "Фарго", 1996, "Comedy · Crime · Drama · Thriller", 98, 4.1)
    val spirited = film(5618, "Унесённые призраками", 2001, "Adventure · Animation · Fantasy", 125, 4.2)
    val shawshank = film(318, "Побег из Шоушенка", 1994, "Crime · Drama", 142, 4.4)
    val matrix = film(2571, "Матрица", 1999, "Action · Sci-Fi · Thriller", 136, 4.2)
    val amelie = film(4973, "Амели", 2001, "Comedy · Romance", 122, 4.1)
    val samurai = film(2019, "Семь самураев", 1954, "Action · Adventure · Drama", 207, 4.3)
    val shelf = listOf(spirited, matrix, amelie, samurai, shawshank)
    val all = listOf(memento, fargo) + shelf
    /** «Сейчас 20:20» of the concept: Memento then ends at 22:13. */
    val evening: LocalTime = LocalTime.of(20, 20)

    private fun film(id: Int, title: String, year: Int, genre: String, minutes: Int, average: Double) =
        Film(IMPORT_OFFSET + id, title, year, genre, "", facts = FilmFacts(minutes = minutes, votes = votesAround(average)))

    /** Ten half-star bins with mean [average]: the two neighbouring grades in the matching proportion. */
    private fun votesAround(average: Double): List<Int> {
        val upper = floor(average * 2).toInt()          // grade(i) = (i + 1) / 2, so bin upper − 1 is the lower grade
        val share = average * 2 - upper
        return List(10) { i ->
            when (i) { upper - 1 -> ((1 - share) * 100).roundToInt(); upper -> (share * 100).roundToInt(); else -> 0 }
        }
    }
}

/** Every component preview at the normal font and at 2×, the largest system font size the app supports. */
@Preview(name = "Шрифт 1×", widthDp = 360, showBackground = true, backgroundColor = 0xFF15100E)
@Preview(name = "Шрифт 2×", widthDp = 360, fontScale = 2f, showBackground = true, backgroundColor = 0xFF15100E)
internal annotation class KadrPreviews

/** Frame of one specimen: theme, background, screen padding and a small caption naming the component. */
@Composable
internal fun Specimen(caption: String, padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) = KadrTheme {
    Surface(color = Ground, contentColor = TextMain) {
        Column(Modifier.fillMaxWidth().padding(vertical = ScreenPadding), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            Caption(caption, Modifier.padding(horizontal = ScreenPadding))
            Column(Modifier.padding(horizontal = if (padded) ScreenPadding else 0.dp),
                verticalArrangement = Arrangement.spacedBy(Space.m), content = content)
        }
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), modifier, style = MaterialTheme.typography.labelSmall, color = TextMuted)

@KadrPreviews
@Composable
internal fun ButtonsPreview() = Specimen("Кнопки") {
    PrimaryButton("О фильме", {}, Modifier.fillMaxWidth())
    PrimaryButton("Сохранить оценку", {}, Modifier.fillMaxWidth(), enabled = false)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        SecondaryButton("Сбросить", {}, Modifier.weight(1f))
        OutlineButton("30 оценок", {}, Modifier.weight(1f))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        QuietButton("Почему?", {})
        QuietButton("Не интересно", {}, color = TextMuted)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        BookmarkButton(false, "Помни", {}, style = IconStyle.Outline)
        BookmarkButton(true, "Помни", {}, style = IconStyle.Outline)
        RoundIconButton(rememberVectorPainter(Icons.Default.Close), "Закрыть", {}, style = IconStyle.Filled)
        Box(Modifier.size(64.dp, 96.dp)) {
            Poster(SampleFilms.matrix, Modifier.fillMaxSize())
            BookmarkButton(false, SampleFilms.matrix.title, {}, Modifier.align(Alignment.Center))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@KadrPreviews
@Composable
internal fun ChipsPreview() = Specimen("Чипы") {
    var time by remember { mutableIntStateOf(0) }
    SegmentedControl(limitLabels(java.time.LocalTime.of(23, 30)), time, { time = it })
    ChoiceGroup(listOf("Драма", "Комедия", "Нуар"), time, { time = it })
    val genres = listOf("Драма", "Комедия", "Фантастика", "Нуар")
    val chosen = remember { mutableStateListOf("Драма", "Фантастика") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        genres.forEach { name -> ToggleChip(name, name in chosen, { if (it) chosen += name else chosen -= name }) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Pill("Детектив")
        Pill("113 мин")
        Pill("США", color = TextMuted)
    }
}

@KadrPreviews
@Composable
internal fun FilmHeroPreview() = Specimen("Карточка · большая") {
    FilmHeroCard(SampleFilms.memento, SampleFilms.evening, saved = false, open = {}, toggleSaved = {},
        caption = "Похож на «Побег из Шоушенка»", why = {})
}

@KadrPreviews
@Composable
internal fun FilmRowPreview() = Specimen("Карточка · строка") {
    InsetGroup {
        FilmRow(SampleFilms.fargo, SampleFilms.evening, {})
        GroupDivider(RowTextStart)
        FilmRow(SampleFilms.spirited, null, {}, caption = "Похож на «Помни»") {
            BookmarkButton(true, SampleFilms.spirited.title, {}, style = IconStyle.Plain)
        }
        GroupDivider(RowTextStart)
        FilmRow(SampleFilms.shawshank, null, {}, userRating = 4.5)
    }
}

@KadrPreviews
@Composable
internal fun ShelfPreview() = Specimen("Карточка · плитка, полка", padded = false) {
    Shelf("Мир анимации", SampleFilms.shelf, {}, action = "Все", onAction = {},
        ratings = mapOf(SampleFilms.matrix.id to 4.5), saved = setOf(SampleFilms.spirited.id))
}

/** Sheets open in a window of their own; the preview draws the same surface, shape and handle in place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetFrame(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(SheetShape).background(SurfaceColor)) {
        BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally), color = LineColor)
        Column(Modifier.padding(start = ScreenPadding, end = ScreenPadding, bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }

@KadrPreviews
@Composable
internal fun SheetPreview() = Specimen("Лист", padded = false) {
    var score by remember { mutableDoubleStateOf(4.5) }
    SheetFrame {
        SheetHeader("Ваше впечатление") {}
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Poster(SampleFilms.memento, Modifier.size(56.dp, 84.dp))
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(SampleFilms.memento.title, style = MaterialTheme.typography.titleMedium)
                Text(SampleFilms.memento.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        StarPicker(score, { score = it }, Modifier.fillMaxWidth())
        Text(ratingLabel(score), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = TextMuted)
        PrimaryButton("Сохранить оценку", {}, Modifier.fillMaxWidth())
    }
}

@KadrPreviews
@Composable
internal fun EmptyPreview() = Specimen("Пустое состояние") {
    EmptyState(R.drawable.bookmark, "Здесь пока пусто",
        "Сохраняйте фильмы на потом: нажмите на закладку на карточке.", "Открыть каталог", {},
        secondary = "Как это работает", onSecondary = {})
}

@KadrPreviews
@Composable
internal fun LoadingPreview() = Specimen("Загрузка") {
    Placeholder("Подборка рассчитывается") {
        FilmHeroBones()
        FilmRowBones()
        Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) { repeat(3) { FilmTileBones(96.dp) } }
    }
}

@KadrPreviews
@Composable
internal fun ShowtimePreview() = Specimen("Время сеанса") {
    val late = LocalTime.of(22, 40)
    ShowtimeLine(113, SampleFilms.evening)
    ShowtimeLine(45, SampleFilms.evening)
    ShowtimeLine(120, SampleFilms.evening)
    ShowtimeLine(207, late)
    ShowtimeLine(98, null, color = TextMuted)
}

/** The specimens in the order of the screenshot sheet: file name and composable. */
internal val componentSpecimens: List<Pair<String, @Composable () -> Unit>> = listOf(
    "01-buttons" to { ButtonsPreview() },
    "02-chips" to { ChipsPreview() },
    "03-hero" to { FilmHeroPreview() },
    "04-rows" to { FilmRowPreview() },
    "05-shelf" to { ShelfPreview() },
    "06-sheet" to { SheetPreview() },
    "07-empty" to { EmptyPreview() },
    "08-loading" to { LoadingPreview() },
    "09-showtime" to { ShowtimePreview() },
)
