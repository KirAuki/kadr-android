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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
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
internal fun audienceScore(film: Film): String? = audienceScore(film.facts)

internal fun audienceScore(facts: FilmFacts): String? = facts.average?.let { String.format(russian, "%.1f", it) }

/** «1996 · Криминал · ★ 4,1» for rows; the star is accent, the rest muted. Spoken without the symbol. One line; two
 * at a large font, so the score is not cut off. Without [withScore] only «1996 · Криминал». */
@Composable
private fun RowMeta(film: Film, withScore: Boolean = true) {
    val score = if (withScore) audienceScore(film) else null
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
        color = TextMuted, maxLines = if (LocalDensity.current.fontScale > 1.3f) 2 else 1, overflow = TextOverflow.Ellipsis)
}

// --- Large: the evening's film ------------------------------------------------------------------------------------

/** Height of the fade from the still into the card's colour above the overlaid text. */
private val HeroFade = 56.dp

/**
 * Large card, after the App Store «Сегодня» cards: a wide still of the film with [caption] (why it was picked) and the
 * title over its lower part, then a bar in the poster's own colour with the running time and the actions. Text over
 * the still sits on a fade that reaches 92 % of the card colour where the text begins, so even a white still leaves
 * TextMain above 6:1. The still opens the film for touch only: screen readers get «О фильме», not the action twice.
 */
@Composable
internal fun FilmHeroCard(film: Film, now: LocalTime?, saved: Boolean, open: () -> Unit, toggleSaved: () -> Unit,
                          modifier: Modifier = Modifier, caption: String? = null, why: (() -> Unit)? = null) {
    val target = rememberAmbient(film, fallback = film.mainGenre()?.tone ?: RaisedColor)
    val ambient by animateColorAsState(target, tween(if (reducedMotion()) 0 else 400), label = "ambient")
    Column(modifier.fillMaxWidth().clip(Radius.xl).background(ambient)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().heightIn(min = maxWidth * 9 / 16), contentAlignment = Alignment.BottomStart) {
                Backdrop(film, Modifier.matchParentSize())
                // Under the text: plain text lets a tap through to it, only «Почему?» takes its own.
                Box(Modifier.matchParentSize().clickable(onClick = open).semantics { hideFromAccessibility() })
                Column(Modifier.fillMaxWidth().drawBehind {
                    val fade = (HeroFade.toPx() / size.height).coerceIn(0f, 1f)
                    drawRect(Brush.verticalGradient(0f to Color.Transparent, fade to ambient.copy(alpha = 0.92f), 1f to ambient))
                }.padding(start = Space.l, end = Space.l, top = HeroFade), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (caption != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(caption, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = TextMain,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (why != null) WhyPill(why)
                    }
                    Text(film.title, style = MaterialTheme.typography.headlineMedium, color = TextMain, maxLines = 3,
                        overflow = TextOverflow.Ellipsis)
                    Text(film.metadata(compact = true), style = MaterialTheme.typography.bodyMedium, color = TextMain, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
        HeroBar(film, now, saved, open, toggleSaved)
    }
}

/** «Почему?» on the still: accent on the dark veil (6.8:1 whatever the picture), in a 48 dp target. */
@Composable
private fun WhyPill(why: () -> Unit) {
    Box(Modifier.minimumInteractiveComponentSize().clip(Radius.pill)
        .clickable(role = Role.Button, onClickLabel = "Почему этот фильм?", onClick = why), contentAlignment = Alignment.Center) {
        Text("Почему?", Modifier.clip(Radius.pill).background(Scrim).padding(horizontal = Space.m, vertical = 6.dp),
            color = Accent, style = MaterialTheme.typography.labelMedium)
    }
}

/** Facts and actions under the still: one row, or facts above the buttons at a large font. */
@Composable
private fun HeroBar(film: Film, now: LocalTime?, saved: Boolean, open: () -> Unit, toggleSaved: () -> Unit) {
    if (LocalDensity.current.fontScale > 1.3f) Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.s, bottom = Space.l),
        verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { HeroFacts(film, now) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            PrimaryButton("О фильме", open, Modifier.weight(1f))
            BookmarkButton(saved, film.title, toggleSaved)
        }
    } else Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.m, top = Space.s, bottom = Space.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { HeroFacts(film, now) }
        BookmarkButton(saved, film.title, toggleSaved)
        PrimaryButton("О фильме", open)
    }
}

@Composable
private fun HeroFacts(film: Film, now: LocalTime?) {
    film.facts.minutes?.let { ShowtimeLine(it, now) }
    audienceScore(film)?.let { score ->
        val text = buildAnnotatedString {
            withStyle(SpanStyle(color = Accent)) { append("★ ") }
            append(score)
        }
        Text(text, Modifier.semantics { contentDescription = "Оценка зрителей: $score из 5" },
            style = MaterialTheme.typography.bodyMedium)
    }
}

// --- Swipe to hide ------------------------------------------------------------------------------------------------

/**
 * Swipe right to left to hide a film from the selection, as a destructive swipe in iOS Mail: as the card moves, a red
 * field with a bin and «Скрыть» shows under it; let go past 40 % of the width and the film is hidden ([hide] offers
 * «Отменить»), short of that it springs back. A swipe cannot be found or performed by a screen reader, so the same
 * action is on the card as the accessibility action «Не интересно». [surface] fills the card while it moves.
 */
@Composable
internal fun SwipeToHide(filmId: Int, hide: () -> Unit, modifier: Modifier = Modifier, shape: Shape = Radius.m,
                         surface: Color = Ground, content: @Composable () -> Unit) = key(filmId) {
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { it * 0.4f })
    LaunchedEffect(state.currentValue) { if (state.currentValue == SwipeToDismissBoxValue.EndToStart) hide() }
    SwipeToDismissBox(state, backgroundContent = {
        val moving = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
        Row(Modifier.fillMaxSize().clip(shape).background(if (moving) DestructiveFill else Color.Transparent).padding(horizontal = Space.xl),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.End)) {
            if (moving) {
                Icon(Icons.Default.Delete, null, Modifier.size(22.dp), tint = Color.White)
                Text("Скрыть", color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }, modifier.semantics { customActions = listOf(CustomAccessibilityAction("Не интересно") { hide(); true }) },
        enableDismissFromStartToEnd = false) {
        Box(Modifier.clip(shape).background(surface)) { content() }
    }
}

// --- Medium: a list row -------------------------------------------------------------------------------------------

private val RowPoster = DpSize(52.dp, 78.dp)
/** Where a row's text starts: the indent of the hairline between rows of an [InsetGroup]. */
internal val RowTextStart = Space.l + RowPoster.width + Space.m

/**
 * Medium card: one row of an [InsetGroup]. Title, then one line of «year · genre · ★ score», then [caption] if given
 * (why it was picked) or else, with [showtime], the running time with the end time. The whole row is one target and one
 * announcement; [trailing] replaces the chevron, e.g. with a bookmark. Without [score] the meta line leaves out the
 * audience score, for rows whose trailing control shows the user's own.
 */
@Composable
internal fun FilmRow(film: Film, now: LocalTime?, open: () -> Unit, modifier: Modifier = Modifier, userRating: Double? = null,
                     caption: String? = null, showtime: Boolean = true, score: Boolean = true,
                     trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().clickable(onClickLabel = "О фильме", onClick = open)
        .padding(start = Space.l, end = if (trailing != null) Space.xs else Space.m, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Poster(film, Modifier.size(RowPoster))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(film.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            RowMeta(film, score)
            when {
                caption != null -> Text(caption, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                showtime && film.facts.minutes != null -> ShowtimeLine(film.facts.minutes, now, style = MaterialTheme.typography.bodySmall)
            }
            if (userRating != null) StarLine(userRating)
        }
        if (trailing != null) trailing()
        else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = TextMuted)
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
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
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
    Column(Modifier.fillMaxWidth().clip(Radius.xl).background(SurfaceColor)) {
        Bone(Modifier.fillMaxWidth().aspectRatio(16f / 9f), RectangleShape)
        Row(Modifier.padding(Space.l), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Bone(Modifier.fillMaxWidth(0.7f).height(16.dp))
                Bone(Modifier.fillMaxWidth(0.5f).height(14.dp))
            }
            Bone(Modifier.size(TouchTarget), CircleShape)
            Bone(Modifier.size(112.dp, TouchTarget), Radius.m)
        }
    }
}

@Composable
internal fun FilmRowBones() {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Bone(Modifier.size(RowPoster))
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
