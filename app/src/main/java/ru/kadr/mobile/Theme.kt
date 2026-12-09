package ru.kadr.mobile

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Palette from project-plan/02-product-and-screens.md, «Визуальная концепция».
internal val Lime = Color(0xFFD9F68B)
internal val Ink = Color(0xFF101014)
internal val CardColor = Color(0xFF1B1B23)
internal val RaisedColor = Color(0xFF24242E)
internal val LineColor = Color(0xFF30303B)
internal val TextMain = Color(0xFFF5F4F8)
internal val TextMuted = Color(0xFFAAA8BA)
internal val Lavender = Color(0xFFB9A8FF)
internal val LimeTint = Color(0xFF2B311F)
internal val Danger = Color(0xFFF2A7B8)
private val StarOff = Color(0xFF55536A)

internal val KadrColors = darkColorScheme(
    primary = Lime, onPrimary = Ink, background = Ink, onBackground = TextMain, surface = Ink, onSurface = TextMain,
    surfaceVariant = CardColor, onSurfaceVariant = TextMuted, secondary = Lavender, onSecondary = Ink,
    secondaryContainer = LimeTint, onSecondaryContainer = Lime, outline = LineColor, outlineVariant = LineColor,
    surfaceContainerLowest = Ink, surfaceContainerLow = CardColor, surfaceContainer = CardColor,
    surfaceContainerHigh = RaisedColor, surfaceContainerHighest = RaisedColor, error = Danger, onError = Ink)

internal val ScreenPadding = 20.dp
internal val ButtonShape = RoundedCornerShape(16.dp)

@Composable
internal fun KadrTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = KadrColors, content = content)

@Composable
internal fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = TextMuted)
    }
}

@Composable
internal fun Brand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(R.drawable.kadr), null, Modifier.size(32.dp), tint = Color.Unspecified)
        Text("Кадр", fontSize = 23.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SquareButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                          tint: Color = TextMain, container: Color = CardColor) {
    FilledIconButton(onClick, modifier.size(48.dp), shape = RoundedCornerShape(14.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = tint)) {
        Icon(painterResource(icon), description, Modifier.size(22.dp))
    }
}

@Composable
internal fun SquareButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                          tint: Color = TextMain, container: Color = CardColor) {
    FilledIconButton(onClick, modifier.size(48.dp), shape = RoundedCornerShape(14.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = tint)) {
        Icon(icon, description, Modifier.size(22.dp))
    }
}

/** Header of secondary pages: back button and a short caption, as in screens 02, 11 and 12 of the mockup. */
@Composable
internal fun BackHeader(caption: String, back: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        SquareButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", back)
        Text(caption, style = MaterialTheme.typography.labelLarge, color = TextMuted)
    }
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                           leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Button(onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(disabledContainerColor = Lime.copy(alpha = 0.35f), disabledContentColor = Ink.copy(alpha = 0.7f)),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        if (leading != null) { leading(); Spacer(Modifier.width(8.dp)) }
        Text(text, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}

@Composable
internal fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                             leading: (@Composable () -> Unit)? = null) {
    Button(onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(containerColor = RaisedColor, contentColor = TextMain),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        if (leading != null) { leading(); Spacer(Modifier.width(8.dp)) }
        Text(text, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Pill(text: String, color: Color = TextMain, modifier: Modifier = Modifier) {
    Text(text, modifier.border(1.dp, LineColor, RoundedCornerShape(50)).background(CardColor, RoundedCornerShape(50))
        .padding(horizontal = 12.dp, vertical = 6.dp), color = color, style = MaterialTheme.typography.labelMedium)
}

/** Title row of the bottom sheets with an explicit close button. */
@Composable
internal fun SheetHeader(title: String, close: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
        IconButton(close) { Icon(Icons.Default.Close, "Закрыть") }
    }
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, border: Color = LineColor, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardColor)
        .border(1.dp, border, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun EmptyState(@DrawableRes icon: Int, title: String, text: String, action: String, onAction: () -> Unit,
                        secondary: String? = null, onSecondary: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(CardColor), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(28.dp), tint = Lavender)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TextMuted, textAlign = TextAlign.Center)
        PrimaryButton(action, onAction)
        if (secondary != null) TextButton(onSecondary) { Text(secondary) }
    }
}

/** A rating in Russian notation: 4 → «4», 3.5 → «3,5». */
internal fun formatStars(rating: Double): String =
    if (rating % 1.0 == 0.0) rating.toInt().toString() else rating.toString().replace('.', ',')

/** Star [n] (1…5) filled for [rating]: whole, the left half, or not at all. */
@Composable
private fun RatingStar(n: Int, rating: Double, size: Int) {
    Box {
        Icon(Icons.Default.Star, null, Modifier.size(size.dp), tint = if (n <= rating) Lime else StarOff)
        if (n - 0.5 == rating) Icon(Icons.Default.Star, null, Modifier.size(size.dp).drawWithContent {
            clipRect(right = this.size.width / 2) { this@drawWithContent.drawContent() }
        }, tint = Lime)
    }
}

/** Read-only stars, e.g. «★★★★½ · 4,5 из 5». */
@Composable
internal fun StarLine(rating: Double) {
    Row(Modifier.clearAndSetSemantics { contentDescription = "Ваша оценка: ${formatStars(rating)} из 5" },
        verticalAlignment = Alignment.CenterVertically) {
        for (n in 1..5) RatingStar(n, rating, 14)
        Text("  ·  ${formatStars(rating)} из 5", style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/**
 * Interactive stars in half steps. A tap on star n gives n; a second tap on the same star gives n − ½, a third gives
 * n again. Each star stays one 48 dp target, a separate radio-like control for screen readers.
 */
@Composable
internal fun StarPicker(score: Double, onPick: (Double) -> Unit, modifier: Modifier = Modifier, starSize: Int = 40,
                        enabled: Boolean = true, describe: (Int) -> String = { "Оценка $it из 5" }) {
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween) {
        for (n in 1..5) {
            val half = n - 0.5
            val selected = score == n.toDouble() || score == half
            fun pick() = onPick(if (score == n.toDouble()) half else n.toDouble())
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = ::pick)
                .semantics {
                    contentDescription = describe(n)
                    if (score == half) stateDescription = "выбрано ${formatStars(half)}"
                    onClick(label = if (score == n.toDouble()) "поставить ${formatStars(half)}" else "поставить $n") { pick(); true }
                }, contentAlignment = Alignment.Center) {
                RatingStar(n, score, starSize)
            }
        }
    }
}

/** What a rating means for the selection: below 3 lowers similar films, 3 is neutral, above 3 raises them. */
internal fun ratingLabel(score: Double): String = when {
    score == 0.0 -> "Выберите оценку"
    else -> formatStars(score) + " — " + when {
        score <= 1.0 -> "не понравилось"
        score <= 2.0 -> "скорее не понравилось"
        score < 3.0 -> "так себе"
        score == 3.0 -> "нормально"
        score < 4.0 -> "неплохо"
        score < 4.5 -> "понравилось"
        else -> "очень понравилось"
    }
}

/** Russian plural: plural(3883, "фильм", "фильма", "фильмов"). */
internal fun plural(n: Int, one: String, few: String, many: String): String {
    val tens = n % 100
    val word = when {
        tens in 11..14 -> many
        n % 10 == 1 -> one
        n % 10 in 2..4 -> few
        else -> many
    }
    return "$n $word"
}
