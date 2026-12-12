package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")

/** Height of the fade from the still into the page above the title. */
private val TitleFade = 72.dp

/**
 * Screen 06, after the film pages of Apple TV: the film's wide still across the top with the title on its fade, the
 * running time with the end time and the audience score right under it, two buttons, then the reason and the reminder
 * as rows of an inset grouped list, the plot, the people and genres as grey capsules, the audience ratings and the
 * shelves of similar films across the full width. [reason] is set when the film is part of the current selection.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilmDetail(modifier: Modifier, film: Film, saved: Boolean, rating: Double?, back: () -> Unit,
                        toggle: () -> Unit, rate: () -> Unit, reason: String? = null, why: () -> Unit = {},
                        onGenre: ((String) -> Unit)? = null, plot: Plot? = null, favorites: Set<String> = emptySet(),
                        openPerson: (Credit) -> Unit = {}, related: @Composable () -> Unit = {}) {
    val type = MaterialTheme.typography
    val now = currentMinute()
    Column(modifier.verticalScroll(rememberScrollState())) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().heightIn(min = (maxWidth * 11 / 16).coerceAtMost(380.dp)), contentAlignment = Alignment.BottomStart) {
                Backdrop(film, Modifier.matchParentSize())
                // A dark band at the top keeps the round buttons apart from a bright still.
                Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.3f to Color.Transparent)))
                Column(Modifier.fillMaxWidth().drawBehind {
                    val fade = (TitleFade.toPx() / size.height).coerceIn(0f, 1f)
                    drawRect(Brush.verticalGradient(0f to Color.Transparent, fade to Ground.copy(alpha = 0.92f), 1f to Ground))
                }.padding(start = ScreenPadding, end = ScreenPadding, top = TitleFade), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(film.title, Modifier.semantics { heading() }, style = type.headlineMedium)
                    val otherTitle = displayCatalogTitle(film.catalogTitle)
                    if (otherTitle.isNotBlank() && !otherTitle.equals(film.title, ignoreCase = true))
                        Text(otherTitle, style = type.bodyMedium, color = TextMuted)
                    val meta = film.metadata(compact = true)
                    if (meta.isNotBlank()) Text(meta, style = type.bodyMedium, color = TextMain)
                }
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(Space.m), horizontalArrangement = Arrangement.SpaceBetween) {
                    RoundIconButton(rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowLeft), "Назад", back, style = IconStyle.Overlay)
                    BookmarkButton(saved, film.title, toggle)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, top = Space.m),
            verticalArrangement = Arrangement.spacedBy(Space.l)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.l), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                film.facts.minutes?.let { ShowtimeLine(it, now) }
                audienceScore(film)?.let { score ->
                    Text(buildAnnotatedString { withStyle(SpanStyle(color = Accent)) { append("★ ") }; append(score) },
                        Modifier.semantics { contentDescription = "Оценка зрителей: $score из 5" }, style = type.bodyMedium)
                }
            }
            val rateLabel = rating?.let { "★ Ваша оценка: ${formatStars(it)}" } ?: "☆ Оценить"
            val saveLabel = if (saved) "✓ В списке" else "Посмотреть позже"
            val measurer = rememberTextMeasurer()
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Side by side only if both labels fit one line of a half-width button; else one under the other.
                val half = with(LocalDensity.current) { ((maxWidth - Space.s) / 2 - Space.xl * 2).roundToPx() }
                val fits = listOf(rateLabel, saveLabel).all { measurer.measure(it, type.labelLarge).size.width <= half }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s),
                    maxItemsInEachRow = if (fits) 2 else 1) {
                    PrimaryButton(rateLabel, rate, Modifier.weight(1f))
                    SecondaryButton(saveLabel, toggle, Modifier.weight(1f))
                }
            }
            if (reason != null || saved) InsetGroup {
                if (reason != null) GroupRow(reason, why, icon = painterResource(R.drawable.spark), caption = "Почему в подборке",
                    onClickLabel = "Почему этот фильм?")
                if (reason != null && saved) GroupDivider(Space.l + 30.dp + Space.m)
                if (saved) FilmReminderButton(film)
            }
            val story = film.summary.ifBlank { plot?.text.orEmpty() }
            // An English plot keeps its language, so TalkBack reads it with an English voice.
            val english = film.summary.isBlank() && plot?.language == "en"
            if (story.isNotBlank()) {
                var expanded by rememberSaveable(film.id) { mutableStateOf(false) }
                // The toggle appears only when the collapsed text was actually cut, whatever the font scale.
                var cut by remember(story) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    SectionTitle("Сюжет")
                    Text(story, style = if (english) type.bodyLarge.copy(localeList = LocaleList("en")) else type.bodyLarge,
                        maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) cut = it.hasVisualOverflow })
                    if (expanded || cut) QuietButton(if (expanded) "Свернуть" else "Читать полностью · спойлеры", { expanded = !expanded },
                        Modifier.offset(x = -QuietInset))
                    if (film.summary.isBlank() && plot != null) Text(plot.source, style = type.bodySmall, color = TextMuted)
                }
            }
            val facts = film.facts
            if (facts.people.isNotEmpty()) PeopleBlock(facts, favorites, openPerson)
            val genres = film.genre.split(" · ").filter { it.isNotBlank() }
            if (genres.isNotEmpty() || facts.countries.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                if (genres.isNotEmpty()) {
                    Text(if (genres.size == 1) "Жанр" else "Жанры", style = type.labelMedium, color = TextMuted)
                    CapsuleRow {
                        genres.forEach { key ->
                            if (onGenre == null) Pill(genreLabel(key), modifier = Modifier.padding(vertical = Space.xs))
                            else CapsuleButton(genreLabel(key), { onGenre(key) })
                        }
                    }
                }
                if (facts.countries.isNotEmpty()) FactLine(if (facts.countries.size == 1) "Страна" else "Страны", facts.countries)
            }
            if (facts.voteCount > 0) AudienceRatings(facts)
        }
        // Shelves run to the screen edges, so they sit outside the padded column.
        Column(Modifier.padding(top = Space.xl, bottom = Space.xxl), verticalArrangement = Arrangement.spacedBy(Space.l)) { related() }
    }
}

/**
 * One line of capsules that scrolls sideways, as the cast row of Apple TV, instead of wrapping into a block of buttons.
 * It stays inside the screen padding: a row drawn wider than its own bounds breaks scrolling a capsule into view.
 */
@Composable
internal fun CapsuleRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.s),
        content = content)

/** Title of a section of the film page, as «Сюжет». */
@Composable
private fun SectionTitle(text: String) =
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun FactLine(label: String, values: List<String>) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = TextMuted)
        Text(values.joinToString(", "), style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * Votes per whole star, 1★…5★, as the App Store shows ratings. A half-star grade counts towards the star above it
 * (0,5 → 1★, 4,5 → 5★): MovieLens stores half steps, the bars show five.
 */
internal fun starBuckets(facts: FilmFacts): List<Int> {
    val buckets = IntArray(5)
    facts.votes.forEachIndexed { index, count -> buckets[(Math.ceil(facts.grade(index)).toInt() - 1).coerceIn(0, 4)] += count }
    return buckets.toList()
}

/** «78 684 оценки»: thousands grouped, the word agreeing with the number. */
internal fun voteCountLabel(count: Int): String =
    String.format(russian, "%,d", count) + " " + plural(count, "оценка", "оценки", "оценок").substringAfter(' ')

/** The average and five bars, 5★ on top. Counts are not printed: each bar tells them to screen readers. */
@Composable
private fun AudienceRatings(facts: FilmFacts) {
    val type = MaterialTheme.typography
    val buckets = starBuckets(facts)
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        SectionTitle("Оценки зрителей")
        Row(Modifier.fillMaxWidth().clip(Radius.m).background(SurfaceColor).padding(Space.l),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(audienceScore(facts).orEmpty(), style = type.displaySmall, color = TextMain)
                Text("из 5", style = type.labelMedium, color = TextMuted)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                for (stars in 5 downTo 1) {
                    val count = buckets[stars - 1]
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                        contentDescription = "${plural(stars, "звезда", "звезды", "звёзд")}: ${voteCountLabel(count)}"
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        Text("$stars ★", Modifier.widthIn(min = 28.dp * LocalDensity.current.fontScale), style = type.labelSmall,
                            color = TextMuted)
                        Box(Modifier.weight(1f).height(6.dp).clip(Radius.pill).background(FillColor)) {
                            Spacer(Modifier.fillMaxHeight().fillMaxWidth(count.toFloat() / facts.voteCount).background(Accent))
                        }
                    }
                }
                Text(voteCountLabel(facts.voteCount), Modifier.align(Alignment.End), style = type.labelSmall, color = TextMuted)
            }
        }
    }
}
