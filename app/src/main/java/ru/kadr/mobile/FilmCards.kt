package ru.kadr.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")

/** Average audience score in Russian notation, «4,1»; null when nobody has rated the film. */
internal fun audienceScore(film: Film): String? = film.facts.average?.let { String.format(russian, "%.1f", it) }

/** «1996 · Криминал · ★ 4,1» for rows; the star is accent, the rest muted. Spoken without the symbol. Wraps rather
 * than cuts off the score at a large font. */
@Composable
private fun RowMeta(film: Film) {
    val score = audienceScore(film)
    val text = buildAnnotatedString {
        append(film.metadata(compact = true))
        if (score != null) {
            append(" · ")
            withStyle(SpanStyle(color = Accent)) { append("★") }
            append("\u00A0$score")    // no-break space: the star never wraps away from its number
        }
    }
    val spoken = film.metadata(compact = true).replace(" · ", ", ") + (score?.let { ", оценка зрителей $it" } ?: "")
    Text(text, Modifier.semantics { contentDescription = spoken }, style = MaterialTheme.typography.bodySmall,
        color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

// --- Large: the evening's film ------------------------------------------------------------------------------------

private val HeroPoster = DpSize(128.dp, 192.dp)
private val HeroPosterStacked = DpSize(96.dp, 144.dp)

/**
 * Large card: the one film for tonight. The card takes the poster's own colour and fades it into the surface; with a
 * large font the details move under the poster instead of squeezing into a narrow column. The poster opens the film
 * too, but only for touch: screen readers get the «О фильме» button, so the action is not announced twice.
 */
@Composable
internal fun FilmHeroCard(film: Film, now: LocalTime?, saved: Boolean, open: () -> Unit, toggleSaved: () -> Unit,
                          modifier: Modifier = Modifier) {
    val target = rememberAmbient(film, fallback = film.mainGenre()?.tone ?: RaisedColor)
    val ambient by animateColorAsState(target, tween(if (reducedMotion()) 0 else 400), label = "ambient")
    BoxWithConstraints(modifier.fillMaxWidth().clip(Radius.xl).drawBehind {
        drawRect(Brush.linearGradient(0f to ambient, 0.75f to SurfaceColor, start = Offset.Zero, end = Offset(size.width, size.height)))
    }.padding(Space.m)) {
        val stacked = maxWidth - HeroPoster.width - Space.l < 140.dp * LocalDensity.current.fontScale
        val poster = @Composable { size: DpSize ->
            Poster(film, Modifier.size(size).clip(Radius.m).clickable(onClick = open).semantics { hideFromAccessibility() })
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.l)) {
                poster(HeroPosterStacked)
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) { HeroTitle(film) }
            }
            HeroFacts(film, now)
            HeroActions(film, saved, open, toggleSaved)
        } else Row(horizontalArrangement = Arrangement.spacedBy(Space.l)) {
            poster(HeroPoster)
            // The minimum height pins the buttons to the poster's bottom edge; a long title may push them lower.
            Column(Modifier.weight(1f).heightIn(min = HeroPoster.height), verticalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    HeroTitle(film)
                    HeroFacts(film, now)
                }
                Spacer(Modifier.height(Space.s))
                HeroActions(film, saved, open, toggleSaved)
            }
        }
    }
}

@Composable
private fun HeroTitle(film: Film) {
    Text(film.title, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Text(film.metadata(), style = MaterialTheme.typography.bodyMedium, color = TextMuted, maxLines = 2,
        overflow = TextOverflow.Ellipsis)
}

@Composable
private fun HeroFacts(film: Film, now: LocalTime?) {
    film.facts.minutes?.let { ShowtimeLine(it, now) }
    audienceScore(film)?.let { score ->
        val text = buildAnnotatedString {
            withStyle(SpanStyle(color = Accent)) { append("★ ") }
            append(score)
            withStyle(SpanStyle(color = TextMuted)) { append(" у зрителей") }
        }
        Text(text, Modifier.semantics { contentDescription = "Оценка зрителей: $score из 5" },
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun HeroActions(film: Film, saved: Boolean, open: () -> Unit, toggleSaved: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        PrimaryButton("О фильме", open, Modifier.weight(1f))
        BookmarkButton(saved, film.title, toggleSaved, style = IconStyle.Outline)
    }
}

// --- Swipe to hide ------------------------------------------------------------------------------------------------

/** Under a card being swiped away: a tint of the danger colour, which stays ≥ 6:1 on it. */
private val HideTint get() = lerp(Ground, Danger, 0.16f)

/**
 * Swipe right to left to hide a film from the selection. As the card moves, a bin and «Скрыть» show under it; let go
 * past 40 % of the width and the film is hidden ([hide] offers «Отменить»), short of that it springs back. A swipe
 * cannot be found or performed by a screen reader, so the same action is on the card as the accessibility action
 * «Не интересно». [surface] fills the card while it moves, so the bin never shows through a transparent row.
 */
@Composable
internal fun SwipeToHide(filmId: Int, hide: () -> Unit, modifier: Modifier = Modifier, shape: Shape = Radius.m,
                         surface: Color = Ground, content: @Composable () -> Unit) = key(filmId) {
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { it * 0.4f })
    LaunchedEffect(state.currentValue) { if (state.currentValue == SwipeToDismissBoxValue.EndToStart) hide() }
    SwipeToDismissBox(state, backgroundContent = {
        val moving = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
        Row(Modifier.fillMaxSize().clip(shape).background(if (moving) HideTint else Color.Transparent).padding(horizontal = Space.xl),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.End)) {
            if (moving) {
                Icon(Icons.Default.Delete, null, Modifier.size(22.dp), tint = Danger)
                Text("Скрыть", color = Danger, style = MaterialTheme.typography.labelLarge)
            }
        }
    }, modifier.semantics { customActions = listOf(CustomAccessibilityAction("Не интересно") { hide(); true }) },
        enableDismissFromStartToEnd = false) {
        Box(Modifier.clip(shape).background(surface)) { content() }
    }
}

// --- Medium: a list row -------------------------------------------------------------------------------------------

/**
 * Medium card: one row of a list, «or one of these». The whole row is one target and one announcement:
 * title, year and genre, audience score, running time and end time.
 */
@Composable
internal fun FilmRow(film: Film, now: LocalTime?, open: () -> Unit, modifier: Modifier = Modifier, userRating: Double? = null) {
    Row(modifier.fillMaxWidth().clip(Radius.m).clickable(onClickLabel = "О фильме", onClick = open).padding(vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Poster(film, Modifier.size(56.dp, 84.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(film.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            RowMeta(film)
            film.facts.minutes?.let { ShowtimeLine(it, now, style = MaterialTheme.typography.bodySmall) }
            if (userRating != null) StarLine(userRating)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = TextMuted)
    }
}

// --- Small: a poster tile -----------------------------------------------------------------------------------------

/** Poster badge: the user's own score (top left) or the saved mark (top right). */
@Composable
private fun Badge(modifier: Modifier, content: @Composable () -> Unit) =
    Surface(modifier.padding(6.dp), color = Scrim, shape = Radius.s, contentColor = Accent) { content() }

/**
 * Small card: a poster with the title and year under it, for shelves and grids. Title is always two lines tall and the
 * meta one line, so tiles in a row line up. Badges show the user's score and the saved mark.
 */
@Composable
internal fun FilmTile(film: Film, open: () -> Unit, modifier: Modifier = Modifier, width: Dp = tileWidth(),
                      userRating: Double? = null, saved: Boolean = false) {
    Column(modifier.width(width).clip(Radius.m).clickable(onClickLabel = "О фильме", onClick = open),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box {
            Poster(film, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
            if (userRating != null) Badge(Modifier.align(Alignment.TopStart)) {
                Text("★ ${formatStars(userRating)}", Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    .semantics { contentDescription = "Ваша оценка: ${formatStars(userRating)} из 5" },
                    style = MaterialTheme.typography.labelMedium)
            }
            if (saved) Badge(Modifier.align(Alignment.TopEnd)) {
                Icon(painterResource(R.drawable.bookmark_on), "В списке «Посмотреть»", Modifier.padding(5.dp).size(18.dp))
            }
        }
        Spacer(Modifier.height(Space.xs))
        TileTitle(film.title)
        TileMeta(film)
    }
}

// --- Shelf --------------------------------------------------------------------------------------------------------

/** Section title with an optional text action on the right, e.g. «Или один из этих · Вся подборка». */
@Composable
internal fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = TouchTarget), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        // The label, not the button's padding, lines up with the right edge of the content below.
        if (action != null && onAction != null) QuietButton(action, onAction, Modifier.offset(x = QuietInset))
    }
}

/**
 * Horizontal shelf of [FilmTile]s under a [SectionHeader]. The row scrolls to the screen edge: [edge] pads the header
 * and the first and last tile, so the tiles do not stop short at the screen padding.
 */
@Composable
internal fun Shelf(title: String, films: List<Film>, open: (Int) -> Unit, modifier: Modifier = Modifier,
                   action: String? = null, onAction: (() -> Unit)? = null, edge: Dp = ScreenPadding,
                   ratings: Map<Int, Double> = emptyMap(), saved: Set<Int> = emptySet()) {
    Column(modifier) {
        SectionHeader(title, Modifier.padding(horizontal = edge), action, onAction)
        LazyRow(contentPadding = PaddingValues(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            items(films, key = { it.id }) { film ->
                FilmTile(film, { open(film.id) }, userRating = ratings[film.id], saved = film.id in saved)
            }
        }
    }
}

// --- Loading ------------------------------------------------------------------------------------------------------

/**
 * Loading placeholder: grey shapes of the content to come, pulsing gently (steady with animations off). Announced once
 * as [description]; the shapes themselves are hidden from screen readers.
 */
@Composable
internal fun Placeholder(description: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val pulse = if (reducedMotion()) null else rememberInfiniteTransition("placeholder")
        .animateFloat(0.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Column(modifier.clearAndSetSemantics { contentDescription = description }.graphicsLayer { alpha = pulse?.value ?: 1f },
        verticalArrangement = Arrangement.spacedBy(Space.m), content = content)
}

@Composable
private fun Bone(modifier: Modifier, shape: Shape = Radius.s) = Box(modifier.clip(shape).background(BoneColor))

/** Placeholder shapes: a step lighter than RaisedColor, so they stay visible on a surface card at the pulse's low point. */
private val BoneColor get() = lerp(RaisedColor, TextMain, 0.07f)

@Composable
internal fun FilmHeroBones() {
    Row(Modifier.fillMaxWidth().clip(Radius.xl).background(SurfaceColor).padding(Space.m),
        horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        Bone(Modifier.size(HeroPoster), Radius.m)
        Column(Modifier.weight(1f).height(HeroPoster.height), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Bone(Modifier.fillMaxWidth(0.8f).height(28.dp))
                Bone(Modifier.fillMaxWidth(0.6f).height(16.dp))
                Bone(Modifier.fillMaxWidth(0.7f).height(16.dp))
            }
            Bone(Modifier.fillMaxWidth().height(TouchTarget), Radius.pill)
        }
    }
}

@Composable
internal fun FilmRowBones() {
    Row(Modifier.fillMaxWidth().padding(vertical = Space.s), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Bone(Modifier.size(56.dp, 84.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Bone(Modifier.fillMaxWidth(0.7f).height(18.dp))
            Bone(Modifier.fillMaxWidth(0.5f).height(14.dp))
            Bone(Modifier.fillMaxWidth(0.4f).height(14.dp))
        }
    }
}

@Composable
internal fun FilmTileBones(width: Dp = tileWidth()) {
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Bone(Modifier.fillMaxWidth().aspectRatio(2f / 3f), Radius.m)
        Bone(Modifier.fillMaxWidth(0.9f).height(16.dp))
        Bone(Modifier.fillMaxWidth(0.6f).height(12.dp))
    }
}
