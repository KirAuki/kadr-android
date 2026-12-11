package ru.kadr.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val OverlayColor = Color(0xE51A1920)

@Composable
fun Poster(film: Film, modifier: Modifier, large: Boolean = false, description: String? = null) {
    val resource = remember(film) { posterResource(film) }
    Image(painterResource(resource), description, modifier.clip(RoundedCornerShape(if (large) 18.dp else 12.dp)),
        contentScale = ContentScale.Crop)
}

/** Bookmark toggle drawn over artwork: the same control on the hero card, tiles and the film page. */
@Composable
internal fun BookmarkButton(saved: Boolean, title: String, toggle: () -> Unit, modifier: Modifier = Modifier) {
    SquareButton(if (saved) R.drawable.bookmark_on else R.drawable.bookmark,
        if (saved) "Убрать «$title» из списка «Посмотреть»" else "Сохранить «$title» в «Посмотреть»",
        toggle, modifier, tint = if (saved) Accent else TextMain, container = OverlayColor)
}

@Composable
internal fun tileWidth(): Dp = (136.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).coerceAtMost(220.dp)

/** Title under a poster: always two lines tall, so neighbouring tiles stay aligned. */
@Composable
internal fun TileTitle(title: String) = Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)

/** Year and genre under a poster: always one line. */
@Composable
internal fun TileMeta(film: Film) = Text(film.metadata(compact = true), color = TextMuted,
    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun PosterTile(film: Film, modifier: Modifier, saved: Boolean, rating: Double?, toggle: (() -> Unit)? = null,
               why: (() -> Unit)? = null, open: () -> Unit) {
    Column(modifier) {
        Box {
            Poster(film, Modifier.fillMaxWidth().aspectRatio(0.82f).clip(RoundedCornerShape(12.dp)).clickable(onClick = open))
            if (rating != null) Surface(modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                color = OverlayColor, shape = RoundedCornerShape(8.dp)) {
                Text("★ ${formatStars(rating)}", Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    .semantics { contentDescription = "Ваша оценка: ${formatStars(rating)} из 5" },
                    color = Accent, style = MaterialTheme.typography.labelMedium)
            }
            if (toggle != null) BookmarkButton(saved, film.title, toggle, Modifier.align(Alignment.TopEnd).padding(6.dp))
            else if (saved) Surface(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                color = OverlayColor, shape = RoundedCornerShape(8.dp)) {
                Icon(painterResource(R.drawable.bookmark_on), "В списке «Посмотреть»", Modifier.padding(5.dp).size(18.dp), tint = Accent)
            }
        }
        // Fixed line counts keep every tile in a row the same height, so «Почему?» lines up whatever the title length.
        Column(Modifier.clickable(onClick = open).padding(top = 6.dp)) {
            TileTitle(film.title)
            TileMeta(film)
        }
        if (why != null) Text("Почему?", Modifier.heightIn(min = 40.dp).clickable(role = Role.Button,
            onClickLabel = "Почему этот фильм?", onClick = why).wrapContentHeight(Alignment.CenterVertically),
            color = Accent, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun FilmShelf(title: String, films: List<Film>, saved: Set<Int>, ratings: Map<Int, Double>,
                       open: (Int) -> Unit, showAll: (() -> Unit)? = null, action: String = "Все фильмы") {
    val width = tileWidth()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfHeader(title, showAll, action)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(films, key = { it.id }) { film ->
                PosterTile(film, Modifier.width(width), film.id in saved, ratings[film.id]) { open(film.id) }
            }
        }
    }
}

@Composable
internal fun ShelfHeader(title: String, showAll: (() -> Unit)?, action: String = "Все фильмы") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (showAll != null) TextButton(showAll) { Text(action) }
    }
}

/** Large first pick of screen 03: artwork, title, genres, one short reason and «О фильме». */
@Composable
internal fun FeaturedFilm(pick: Pick, reason: String, saved: Boolean, why: () -> Unit, toggle: () -> Unit, open: () -> Unit,
                          hide: (() -> Unit)? = null) {
    val film = pick.film
    Surface(shape = RoundedCornerShape(22.dp), color = SurfaceColor, contentColor = TextMain) {
        Column {
            Box {
                Poster(film, Modifier.fillMaxWidth().heightIn(max = 300.dp).aspectRatio(1.6f)
                    .clickable(onClickLabel = "О фильме", onClick = open), large = true, description = film.title)
                BookmarkButton(saved, film.title, toggle, Modifier.align(Alignment.TopEnd).padding(10.dp))
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(film.metadata(), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                ReasonLine(reason, why)
                PrimaryButton("О фильме", open, Modifier.fillMaxWidth(),
                    trailing = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp)) })
                if (hide != null) TextButton(hide, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Не интересно", color = TextMuted)
                }
            }
        }
    }
}

/** «✧ reason · Почему?» row; the whole row opens the explanation sheet. */
@Composable
internal fun ReasonLine(reason: String, why: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClickLabel = "Почему этот фильм?", onClick = why)
        .heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(R.drawable.spark), null, Modifier.size(20.dp), tint = Sand)
        Text(reason, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Почему?", color = Accent, style = MaterialTheme.typography.labelLarge)
    }
}

/** One-line reason built from the components that actually contributed to the score. */
internal fun shortReason(pick: Pick, titleOf: (Int) -> String? = { null }): String {
    val similar = pick.similarTo?.let(titleOf)
    return when {
        pick.person != null -> "${pick.person.roleLabel}: ${pick.person.name} ♥"
        similar != null -> "Похож на «$similar»"
        pick.similarTo != null -> "Похож на фильм, который вам понравился"
        pick.alike != null -> pick.alike.let(titleOf)?.let { "Сюжет и люди как в «$it»" } ?: "Похож по сюжету и людям"
        pick.genre != null -> "Вам нравится жанр «${genreLabel(pick.genre).lowercase()}»"
        pick.personal -> "Подобран по вашим оценкам"
        else -> "Нравится многим зрителям"
    }
}

/** Placeholder of the first calculation: shapes of the hero card and a row of tiles. */
@Composable
internal fun RecommendationSkeleton() {
    val block = Modifier.clip(RoundedCornerShape(16.dp)).background(SurfaceColor)
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "Подборка рассчитывается" },
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(block.fillMaxWidth().aspectRatio(1.1f))
        Box(block.fillMaxWidth(0.6f).height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) { Box(block.width(tileWidth()).aspectRatio(0.82f)) }
        }
    }
}
