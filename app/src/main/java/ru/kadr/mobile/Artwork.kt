package ru.kadr.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Poster(film: Film, modifier: Modifier, showTitle: Boolean = true, large: Boolean = false) {
    Box(modifier.clip(RoundedCornerShape(if (large) 18.dp else 12.dp))) {
        if (film.cover != 0) Image(painterResource(film.cover), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else Spacer(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(0xFF414153), Color(0xFF211F2A)))))
        if (showTitle || film.cover == 0) {
            Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)))))
            Text(film.title.uppercase(), Modifier.align(Alignment.BottomStart).padding(if (large) 18.dp else 10.dp),
                color = Color.White, fontWeight = FontWeight.SemiBold,
                fontSize = if (large) 31.sp else 17.sp, lineHeight = if (large) 32.sp else 18.sp,
                letterSpacing = (-0.5).sp)
        }
    }
}

@Composable
fun PosterTile(film: Film, modifier: Modifier, saved: Boolean, rating: Int?, open: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = open)) {
        Box {
            Poster(film, Modifier.fillMaxWidth().aspectRatio(0.82f))
            if (saved) Surface(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                color = Color(0xE51A1920), shape = RoundedCornerShape(8.dp)) {
                Icon(painterResource(R.drawable.bookmark_on), "В коллекции", Modifier.padding(5.dp).size(18.dp),
                    tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(film.title, style = MaterialTheme.typography.titleSmall)
        Text(listOfNotNull(film.year.toString(), film.genre, rating?.let { "★ $it" }).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun FeaturedFilm(film: Film, saved: Boolean, reason: String, why: () -> Unit, toggle: () -> Unit, open: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column {
            Box {
                Poster(film, Modifier.fillMaxWidth().height(202.dp).clickable(onClick = open), large = true)
                FilledTonalIconToggleButton(checked = saved, onCheckedChange = { toggle() },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    colors = IconButtonDefaults.filledTonalIconToggleButtonColors(containerColor = Color(0xE51A1920))) {
                    Icon(painterResource(if (saved) R.drawable.bookmark_on else R.drawable.bookmark),
                        if (saved) "Убрать из коллекции" else "Сохранить в коллекцию")
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("${film.year} · ${film.genre}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(reason, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = why) { Text("Почему этот фильм?") }
                Button(onClick = open, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text("О фильме", Modifier.weight(1f))
                    Text("→", fontSize = 20.sp)
                }
            }
        }
    }
}
