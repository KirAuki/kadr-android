package ru.kadr.mobile

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val clock = DateTimeFormatter.ofPattern("HH:mm")

/** Running time as printed: «1 ч 53 мин», «45 мин», «2 ч». */
internal fun formatDuration(minutes: Int): String {
    require(minutes > 0) { "running time must be positive: $minutes" }
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> "$rest мин"
        rest == 0 -> "$hours ч"
        else -> "$hours ч $rest мин"
    }
}

/** Running time as a screen reader should say it: «1 час 53 минуты»; «ч» and «мин» are read letter by letter. */
internal fun spokenDuration(minutes: Int): String {
    require(minutes > 0) { "running time must be positive: $minutes" }
    val hours = (minutes / 60).takeIf { it > 0 }?.let { plural(it, "час", "часа", "часов") }
    val rest = (minutes % 60).takeIf { it > 0 }?.let { plural(it, "минута", "минуты", "минут") }
    return listOfNotNull(hours, rest).joinToString(" ")
}

/** Clock time a film started at [start] ends: «22:13»; past midnight it wraps to «00:47». */
internal fun endsAt(start: LocalTime, minutes: Int): String = start.plusMinutes(minutes.toLong()).format(clock)

/** «1 ч 53 мин · до 22:13», or only the duration when [now] is unknown. Plain text, for tests and descriptions. */
internal fun showtime(minutes: Int, now: LocalTime?): String =
    formatDuration(minutes) + (now?.let { " · до ${endsAt(it, minutes)}" } ?: "")

/**
 * «**1 ч 53 мин** · до 22:13»: the duration in semibold, the end time from [now]. Read aloud as
 * «1 час 53 минуты, закончится в 22:13».
 */
@Composable
internal fun ShowtimeLine(minutes: Int, now: LocalTime?, modifier: Modifier = Modifier, color: Color = TextMain,
                          style: TextStyle = MaterialTheme.typography.bodyMedium) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(formatDuration(minutes)) }
        if (now != null) append(" · до ${endsAt(now, minutes)}")
    }
    val spoken = spokenDuration(minutes) + (now?.let { ", закончится в ${endsAt(it, minutes)}" } ?: "")
    Text(text, modifier.semantics { contentDescription = spoken }, color = color, style = style, maxLines = 2)
}

/** Current time to the minute, recomposing on each new minute; the screens pass it to [ShowtimeLine]. */
@Composable
internal fun currentMinute(): LocalTime {
    var now by remember { mutableStateOf(LocalTime.now().truncatedTo(ChronoUnit.MINUTES)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = LocalTime.now().truncatedTo(ChronoUnit.MINUTES)
        }
    }
    return now
}
