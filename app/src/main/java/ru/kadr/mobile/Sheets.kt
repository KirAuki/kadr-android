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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
        // As the App Store's rating prompt: the film in the middle, large stars under it, no title of its own.
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = TouchTarget), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Poster(film, Modifier.padding(bottom = Space.s).size(72.dp, 108.dp).clip(Radius.s))
                Text(film.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(film.metadata(compact = true), style = MaterialTheme.typography.bodyMedium, color = TextMuted, textAlign = TextAlign.Center)
            }
            SheetClose(dismiss, Modifier.align(Alignment.TopEnd))
        }
        StarPicker(score, { score = it }, Modifier.fillMaxWidth().padding(top = Space.s), starSize = 44, enabled = !saving)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(ratingLabel(score), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium, color = if (score > 0.0) TextMain else TextMuted)
            Text("Ещё касание — ползвезды", textAlign = TextAlign.Center, color = TextMuted,
                style = MaterialTheme.typography.bodySmall)
        }
        if (failed) Text("Не удалось сохранить оценку. Выбор сохранён, попробуйте ещё раз.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        // Until a star is chosen the button is grey, not a faded accent that looks broken.
        if (score > 0.0) PrimaryButton(if (saving) "Сохраняем…" else "Сохранить оценку", { commit(score) }, Modifier.fillMaxWidth(),
            enabled = !saving)
        else SecondaryButton("Сохранить оценку", {}, Modifier.fillMaxWidth(), enabled = false)
        if (current != null) QuietButton("Удалить оценку", { commit(0.0) }, Modifier.align(Alignment.CenterHorizontally),
            color = Danger, enabled = !saving)
    }
}

/**
 * Screen 05. Genres combine with «ИЛИ», the year range and «Скрыть оценённые» with «И».
 * Closing without «Показать» keeps the conditions applied before. Laid out as an iOS form: small muted section labels,
 * toggle chips, grey fields without outlines, the switch in an inset group.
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
        FormLabel("Жанры")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            available.forEach { g ->
                ToggleChip(genreLabel(g), g in chosen, { chosen = ArrayList(if (it) chosen + g else chosen - g) })
            }
        }
        FormLabel("Годы")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 220.dp * LocalDensity.current.fontScale
            // Row with weights fixes the width; a text field would otherwise ask for 280 dp each and wrap.
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                YearField("От", start, error != null, Modifier.fillMaxWidth()) { start = it }
                YearField("До", end, error != null, Modifier.fillMaxWidth()) { end = it }
            } else Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                YearField("От", start, error != null, Modifier.weight(1f)) { start = it }
                YearField("До", end, error != null, Modifier.weight(1f)) { end = it }
            }
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        // One row of a grouped list on the raised grey (the sheet itself is the surface colour); the whole row toggles.
        Row(Modifier.fillMaxWidth().heightIn(min = TouchTarget).clip(Radius.m).background(RaisedColor)
            .toggleable(hidden, role = Role.Switch) { hidden = it }.padding(horizontal = Space.l, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Скрыть оценённые", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(hidden, null, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = TextMain,
                uncheckedTrackColor = Ground, uncheckedThumbColor = TextMuted, uncheckedBorderColor = LineColor))
        }
        Row(Modifier.padding(top = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            SecondaryButton("Сбросить", { chosen = arrayListOf(); start = ""; end = ""; hidden = false }, Modifier.weight(1f))
            PrimaryButton("Показать", { apply(draft) }, Modifier.weight(1f), enabled = error == null)
        }
    }
}

/** Section label of a form, as the small grey headers of iOS grouped lists. */
@Composable
private fun FormLabel(text: String) =
    Text(text, Modifier.padding(top = Space.xs).semantics { heading() }, style = MaterialTheme.typography.labelMedium, color = TextMuted)

/** Grey filled field without an outline or underline, as iOS text fields; an error shows in the label and the text below. */
@Composable
private fun YearField(label: String, value: String, isError: Boolean, modifier: Modifier, change: (String) -> Unit) {
    val clear = Color.Transparent
    TextField(value, { change(it.filter(Char::isDigit).take(4)) }, modifier, singleLine = true, isError = isError,
        label = { Text(label) }, placeholder = { Text("Любой") }, shape = Radius.m,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = TextFieldDefaults.colors(focusedContainerColor = RaisedColor, unfocusedContainerColor = RaisedColor,
            errorContainerColor = RaisedColor, focusedIndicatorColor = clear, unfocusedIndicatorColor = clear,
            errorIndicatorColor = clear, focusedLabelColor = Accent, cursorColor = Accent))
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
