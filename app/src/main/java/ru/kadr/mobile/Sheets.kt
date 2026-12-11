package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Test tag of the content of every bottom sheet. */
internal const val SHEET_TAG = "sheet"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KadrSheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        shape = SheetShape, containerColor = SurfaceColor, contentColor = TextMain,
        dragHandle = { BottomSheetDefaults.DragHandle(color = LineColor) }) {
        Column(Modifier.fillMaxWidth().testTag(SHEET_TAG).imePadding().verticalScroll(rememberScrollState())
            .padding(start = ScreenPadding, end = ScreenPadding, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

/**
 * Screen 07. Saving is guarded against repeated taps; a storage error keeps the sheet and the chosen score.
 * [save] receives 0.5–5 in half stars, or 0 to delete the rating.
 */
@Composable
internal fun RatingSheet(film: Film, current: Double?, dismiss: () -> Unit, save: suspend (Double) -> Unit) {
    var score by rememberSaveable(film.id) { mutableDoubleStateOf(current ?: 0.0) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun commit(value: Double) {
        if (saving) return
        saving = true; failed = false
        scope.launch {
            try { save(value); dismiss() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = true }
            finally { saving = false }
        }
    }
    KadrSheet(dismiss) {
        SheetHeader("Ваше впечатление", dismiss)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Poster(film, Modifier.size(64.dp, 80.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(film.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        StarPicker(score, { score = it }, Modifier.fillMaxWidth(), enabled = !saving)
        Text(ratingLabel(score), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            textAlign = TextAlign.Center, color = TextMuted)
        Text("Нажмите на звезду ещё раз, чтобы поставить половину.", Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center, color = TextMuted, style = MaterialTheme.typography.bodySmall)
        if (failed) Text("Не удалось сохранить оценку. Выбор сохранён, попробуйте ещё раз.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        PrimaryButton(if (saving) "Сохраняем…" else "Сохранить оценку", { commit(score) }, Modifier.fillMaxWidth(),
            enabled = score > 0.0 && !saving)
        if (current != null) TextButton({ commit(0.0) }, Modifier.align(Alignment.CenterHorizontally), enabled = !saving) {
            Text("Удалить оценку", color = Danger)
        }
    }
}

/**
 * Screen 05. Genres combine with «ИЛИ», the year range and «Скрыть оценённые» with «И».
 * Closing without «Показать» keeps the conditions applied before.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FiltersSheet(available: List<String>, filter: CatalogFilter, close: () -> Unit, apply: (CatalogFilter) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(ArrayList(filter.genres)) }
    var start by rememberSaveable { mutableStateOf(filter.from) }
    var end by rememberSaveable { mutableStateOf(filter.to) }
    var hidden by rememberSaveable { mutableStateOf(filter.hideRated) }
    val draft = filter.copy(genres = chosen, from = start, to = end, hideRated = hidden)
    val error = draft.yearError()
    KadrSheet(close) {
        SheetHeader("Фильтры", close)
        Text("Жанры", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            available.forEach { g ->
                FilterChip(g in chosen, { chosen = ArrayList(if (g in chosen) chosen - g else chosen + g) },
                    label = { Text(genreLabel(g)) }, shape = RoundedCornerShape(50))
            }
        }
        Text("Год выпуска", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 220.dp * LocalDensity.current.fontScale
            // Row with weights fixes the width; OutlinedTextField would otherwise ask for 280 dp each and wrap.
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                YearField("От", start, error != null, Modifier.fillMaxWidth()) { start = it }
                YearField("До", end, error != null, Modifier.fillMaxWidth()) { end = it }
            } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                YearField("От", start, error != null, Modifier.weight(1f)) { start = it }
                YearField("До", end, error != null, Modifier.weight(1f)) { end = it }
            }
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Скрыть оценённые", Modifier.weight(1f))
            Switch(hidden, { hidden = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Сбросить", { chosen = arrayListOf(); start = ""; end = ""; hidden = false }, Modifier.weight(1f))
            PrimaryButton("Показать", { apply(draft) }, Modifier.weight(1f), enabled = error == null)
        }
    }
}

@Composable
private fun YearField(label: String, value: String, isError: Boolean, modifier: Modifier, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.filter(Char::isDigit).take(4)) }, modifier, singleLine = true, isError = isError,
        label = { Text(label) }, placeholder = { Text("Любой") }, shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

/**
 * Screen 13. Shows only the components that took part in the calculation: the genre block when the genre
 * contribution was positive, the neighbour block when a liked film supplied similarity, popularity otherwise.
 */
@Composable
internal fun Explanation(pick: Pick, basis: Film?, basisRating: Double?, close: () -> Unit, open: (Int) -> Unit) {
    KadrSheet(close) {
        SheetHeader("Почему этот фильм?", close)
        Text(pick.film.title, color = TextMuted, style = MaterialTheme.typography.bodyLarge)
        val similar = pick.similarTo?.let { if (it == basis?.id) basis.title else null }
        val alike = pick.alike?.let { if (it == basis?.id) basis.title else null }
        if (pick.discovery) ExplanationStep(R.drawable.spark, "Открытие",
            "Этот фильм оценили " + plural(pick.film.facts.voteCount, "зритель", "зрителя", "зрителей") +
                " MovieLens: он известен меньше, чем самые популярные фильмы каталога. В «Открытия» попадают такие фильмы, " +
                "если на них указывают ваши оценки.")
        if (pick.person != null) ExplanationStep(R.drawable.spark, "Ваши любимые",
            "${pick.person.roleLabel} ${pick.person.name} в ваших любимых.")
        if (pick.genre != null) ExplanationStep(R.drawable.spark, "Близкие вам жанры",
            "Вы высоко оценили фильмы в жанре «${genreLabel(pick.genre).lowercase()}». Этот фильм тоже к нему относится.")
        if (pick.similarTo != null) ExplanationStep(R.drawable.nav_catalog, "Связь с любимыми фильмами",
            if (similar != null) "Зрители MovieLens, которым понравился «$similar», часто высоко оценивали и этот фильм."
            else "Зрители MovieLens, которым понравились ваши любимые фильмы, часто высоко оценивали и этот.")
        if (pick.alike != null) ExplanationStep(R.drawable.nav_catalog, "Похожий сюжет и люди",
            if (alike != null) "По описанию, авторам, актёрам и темам фильм близок к «$alike», который вам понравился."
            else "По описанию, авторам, актёрам и темам фильм близок к тем, что вам понравились.")
        if (pick.genre == null && pick.similarTo == null && pick.alike == null && pick.person == null) {
            if (pick.personal) ExplanationStep(R.drawable.spark, "Подобран по вашим оценкам",
                "Место в подборке рассчитано по вашим оценкам и общим признакам фильма.")
            else ExplanationStep(R.drawable.nav_home, "Нравится многим зрителям",
                "Ваших оценок пока мало, поэтому здесь фильмы, которые высоко оценили зрители MovieLens.")
        }
        if (basis != null) Panel {
            Text("Основание", color = Sand, fontWeight = FontWeight.Bold)
            Text("«${basis.title}»" + (basisRating?.let { " · ваша оценка: ${formatStars(it)}" } ?: ""))
            TextButton({ open(basis.id) }, contentPadding = PaddingValues(0.dp)) { Text("Открыть фильм →") }
        }
        PrimaryButton("Понятно", close, Modifier.fillMaxWidth())
    }
}

@Composable
private fun ExplanationStep(icon: Int, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(RaisedColor), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = Sand)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        }
    }
}
