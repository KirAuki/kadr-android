package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilmDetail(modifier: Modifier, film: Film, saved: Boolean, rating: Int?, back: () -> Unit,
                        toggle: () -> Unit, rate: () -> Unit, why: (() -> Unit)?,
                        onGenre: ((String) -> Unit)? = null, related: @Composable () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(modifier.verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().heightIn(max = 350.dp).aspectRatio(1.7f)) {
            Poster(film, Modifier.fillMaxSize(), large = true, description =
                if (film.cover == 0) "Жанровая иллюстрация" else "Иллюстрация к фильму «${film.title}»")
            Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.18f), 0.65f to Color.Transparent, 1f to colors.surface)))
            FilledTonalButton(back, Modifier.align(Alignment.TopStart).padding(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xE622222B), contentColor = Color.White)) {
                Text("‹  Назад")
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val info = listOfNotNull(film.year.takeIf { it > 0 }?.toString(),
                    film.facts.minutes?.let { "$it мин" }).joinToString("  ·  ")
                if (info.isNotBlank()) Text(info, color = colors.primary, style = type.labelLarge)
                Text(film.title, style = type.headlineLarge, fontWeight = FontWeight.Bold)
                val otherTitle = displayCatalogTitle(film.catalogTitle)
                if (otherTitle.isNotBlank() && !otherTitle.equals(film.title, ignoreCase = true))
                    Text(otherTitle, style = type.bodyMedium, color = colors.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                film.genre.split(" · ").forEach { key ->
                    if (onGenre == null) Text(genreLabel(key), color = colors.primary, style = type.labelLarge)
                    else SuggestionChip(onClick = { onGenre(key) }, label = { Text(genreLabel(key)) })
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth < 320.dp * LocalDensity.current.fontScale) 1 else 2
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    maxItemsInEachRow = columns) {
                    val actionPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    Button(toggle, Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                        contentPadding = actionPadding) {
                        Icon(painterResource(if (saved) R.drawable.bookmark_on else R.drawable.bookmark), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (saved) "В списке · убрать" else "Посмотреть позже")
                    }
                    OutlinedButton(rate, Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                        contentPadding = actionPadding) {
                        Text(rating?.let { "Ваша оценка: $it из 5" } ?: "Оценить фильм")
                    }
                }
            }
            if (saved) FilmReminderButton(film)
            if (film.summary.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Сюжет", style = type.titleLarge, fontWeight = FontWeight.Bold)
                    Text(film.summary, style = type.bodyLarge)
                }
            }
            val facts = film.facts
            if (facts.directors.isNotEmpty() || facts.countries.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (facts.directors.isNotEmpty()) FactLine(if (facts.directors.size == 1) "Режиссёр" else "Режиссёры", facts.directors)
                    if (facts.countries.isNotEmpty()) FactLine(if (facts.countries.size == 1) "Страна" else "Страны", facts.countries)
                }
            }
            if (facts.voteCount > 0) AudienceRatings(facts)
            if (why != null) OutlinedButton(why) { Text("Почему этот фильм?") }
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
            Text("Оценки зрителей MovieLens", style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(String.format(russian, "%.2f из 5", facts.average), style = type.headlineMedium,
                fontWeight = FontWeight.Bold, color = colors.primary)
            Text("Оценок в выборке: " + NumberFormat.getIntegerInstance(russian).format(facts.voteCount),
                style = type.bodySmall, color = colors.onSurfaceVariant)
            for (star in 5 downTo 1) {
                val count = facts.votes[star - 1]
                val fraction = count.toFloat() / facts.voteCount
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                    contentDescription = "Баллов: $star, оценок: $count"
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$star ★", style = type.labelSmall)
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
