package ru.kadr.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Poster(film: Film, modifier: Modifier, large: Boolean = false, description: String? = null) {
    val resource = remember(film) { posterResource(film) }
    Image(painterResource(resource), description, modifier.clip(RoundedCornerShape(if (large) 18.dp else 12.dp)),
        contentScale = ContentScale.Crop)
}

@Composable
fun PosterTile(film: Film, modifier: Modifier, saved: Boolean, rating: Int?, open: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = open)) {
        Box {
            Poster(film, Modifier.fillMaxWidth().aspectRatio(0.82f))
            if (rating != null) Surface(modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                color = Color(0xED1A1920), shape = RoundedCornerShape(8.dp)) {
                Text("★ $rating", Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            }
            if (saved) Surface(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                color = Color(0xE51A1920), shape = RoundedCornerShape(8.dp)) {
                Icon(painterResource(R.drawable.bookmark_on), "В коллекции", Modifier.padding(5.dp).size(18.dp),
                    tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(film.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(film.metadata(compact = true), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun FilmShelf(title: String, films: List<Film>, saved: Set<Int>, ratings: Map<Int, Int>,
                       open: (Int) -> Unit, showAll: (() -> Unit)? = null) {
    val width = (136.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).coerceAtMost(220.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (showAll != null) TextButton(showAll) { Text("Все фильмы") }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(films, key = { it.id }) { film ->
                PosterTile(film, Modifier.width(width), film.id in saved, ratings[film.id]) { open(film.id) }
            }
        }
    }
}

@Composable
fun FeaturedFilm(film: Film, saved: Boolean, reason: String, why: () -> Unit, toggle: () -> Unit, open: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column {
            Box {
                Poster(film, Modifier.fillMaxWidth().heightIn(max = 300.dp).aspectRatio(1.8f)
                    .clickable(onClickLabel = "О фильме", onClick = open), large = true, description = film.title)
                FilledTonalIconToggleButton(checked = saved, onCheckedChange = { toggle() },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    colors = IconButtonDefaults.filledTonalIconToggleButtonColors(containerColor = Color(0xE51A1920))) {
                    Icon(painterResource(if (saved) R.drawable.bookmark_on else R.drawable.bookmark),
                        if (saved) "Убрать из коллекции" else "Сохранить в коллекцию")
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(film.metadata(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(film.summary.ifBlank { reason }, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = why) { Text("Почему этот фильм?") }
                Button(onClick = open, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text("О фильме", Modifier.weight(1f))
                    Text("→", fontSize = 20.sp)
                }
            }
        }
    }
}
