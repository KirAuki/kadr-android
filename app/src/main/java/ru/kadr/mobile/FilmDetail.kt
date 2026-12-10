package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")

/**
 * Screen 06. [reason] is set when the film is part of the current selection and shows the «Почему в подборке» block.
 * A plot is shown only when the local data has one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilmDetail(modifier: Modifier, film: Film, saved: Boolean, rating: Double?, back: () -> Unit,
                        toggle: () -> Unit, rate: () -> Unit, reason: String? = null, why: () -> Unit = {},
                        onGenre: ((String) -> Unit)? = null, plot: Plot? = null, favorites: Set<String> = emptySet(),
                        openPerson: (Credit) -> Unit = {}, related: @Composable () -> Unit = {}) {
    val type = MaterialTheme.typography
    Column(modifier.verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().heightIn(max = 350.dp).aspectRatio(1.3f)) {
            Poster(film, Modifier.fillMaxSize(), large = true, description =
                if (film.cover == 0) "Жанровая иллюстрация" else "Иллюстрация к фильму «${film.title}»")
            Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.25f), 0.6f to Color.Transparent, 1f to Ink)))
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                SquareButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", back, container = Color(0xE51A1920))
                BookmarkButton(saved, film.title, toggle)
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(film.title, style = type.headlineLarge, fontWeight = FontWeight.Bold)
                val otherTitle = displayCatalogTitle(film.catalogTitle)
                if (otherTitle.isNotBlank() && !otherTitle.equals(film.title, ignoreCase = true))
                    Text(otherTitle, style = type.bodyMedium, color = TextMuted)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (film.year > 0) Pill(film.year.toString(), modifier = Modifier.align(Alignment.CenterVertically))
                film.facts.minutes?.let { Pill("$it мин", modifier = Modifier.align(Alignment.CenterVertically)) }
                film.genre.split(" · ").forEach { key ->
                    if (onGenre == null) Pill(genreLabel(key), Lavender, Modifier.align(Alignment.CenterVertically))
                    else SuggestionChip(onClick = { onGenre(key) }, label = { Text(genreLabel(key), color = Lavender) },
                        shape = RoundedCornerShape(50))
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth < 320.dp * LocalDensity.current.fontScale) 1 else 2
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = columns) {
                    PrimaryButton(rating?.let { "★ Ваша оценка: ${formatStars(it)}" } ?: "☆ Оценить", rate, Modifier.weight(1f))
                    SecondaryButton(if (saved) "✓ В списке" else "Посмотреть позже", toggle, Modifier.weight(1f))
                }
            }
            if (saved) FilmReminderButton(film)
            if (reason != null) Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(R.drawable.spark), null, Modifier.size(20.dp), tint = Lavender)
                    Text(reason, Modifier.weight(1f), style = type.bodyMedium)
                    TextButton(why) { Text("Почему?") }
                }
            }
            val story = film.summary.ifBlank { plot?.text.orEmpty() }
            // An English plot keeps its language, so TalkBack reads it with an English voice.
            val english = film.summary.isBlank() && plot?.language == "en"
            if (story.isNotBlank()) {
                var expanded by rememberSaveable(film.id) { mutableStateOf(false) }
                // The toggle appears only when the collapsed text was actually cut, whatever the font scale.
                var cut by remember(story) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Сюжет", style = type.titleLarge, fontWeight = FontWeight.Bold)
                    Text(story, style = if (english) type.bodyLarge.copy(localeList = LocaleList("en")) else type.bodyLarge,
                        maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis, onTextLayout = { if (!expanded) cut = it.hasVisualOverflow })
                    if (expanded || cut) TextButton({ expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                        Text(if (expanded) "Свернуть" else "Читать полностью · спойлеры")
                    }
                    if (film.summary.isBlank() && plot != null) Text(plot.source,
                        style = type.bodySmall, color = TextMuted)
                }
            }
            val facts = film.facts
            if (facts.people.isNotEmpty() || facts.countries.isNotEmpty()) {
                HorizontalDivider(color = LineColor)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PeopleBlock(facts, favorites, openPerson)
                    if (facts.countries.isNotEmpty()) FactLine(if (facts.countries.size == 1) "Страна" else "Страны", facts.countries)
                }
            }
            if (facts.voteCount > 0) AudienceRatings(facts)
            related()
        }
    }
}



@Composable
private fun FactLine(label: String, values: List<String>) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(values.joinToString(", "), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AudienceRatings(facts: FilmFacts) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = colors.surfaceVariant) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Оценки зрителей", style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(String.format(russian, "%.2f", facts.average), style = type.headlineMedium,
                    fontWeight = FontWeight.Bold, color = colors.primary)
                Text(plural(facts.voteCount, "оценка", "оценки", "оценок"), Modifier.padding(bottom = 4.dp),
                    style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            for (index in facts.votes.indices.reversed()) {
                val count = facts.votes[index]
                val grade = formatStars(facts.grade(index))
                val fraction = count.toFloat() / facts.voteCount
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                    contentDescription = "Баллов: $grade, оценок: $count"
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$grade ★", Modifier.widthIn(min = 40.dp * LocalDensity.current.fontScale), style = type.labelSmall)
                    Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(colors.onSurface.copy(alpha = 0.1f))) {
                        Spacer(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(colors.primary))
                    }
                    Text(count.toString(), Modifier.widthIn(min = 32.dp * LocalDensity.current.fontScale),
                        textAlign = TextAlign.End, style = type.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
