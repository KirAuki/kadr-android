package ru.kadr.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Poster(film: Film, modifier: Modifier, showTitle: Boolean = true) {
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF22232A))) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Brush.linearGradient(listOf(film.tint, film.tint.copy(alpha = 0.18f))))
            val w = size.width
            val h = size.height
            val center = Offset(w * (0.50f + film.id % 3 * 0.12f), h * 0.36f)
            val radius = size.minDimension * 0.31f
            drawCircle(Color(0xFF171921), radius, center)
            for (ring in 1..5) {
                drawCircle(film.tint.copy(alpha = 0.65f), radius * (0.3f + ring * 0.24f),
                    center + Offset(w * 0.13f, -h * 0.09f), style = Stroke(size.minDimension * 0.009f))
            }
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))))
        }
        if (showTitle) Text(film.title, Modifier.align(Alignment.BottomStart).padding(18.dp),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 32.sp)
    }
}
