package ru.kadr.mobile

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A dark palette. Contrast (WCAG 2.1, worst of ground, surface and raised): text ≥ 13, muted ≥ 5.4, accent ≥ 6.0,
 * line ≥ 3.0 (non-text, 1.4.11). research/experiments/2026-12-11-home-screen.md.
 */
internal class KadrPalette(
    val name: String, val label: String, val ground: Color, val surface: Color, val raised: Color, val line: Color,
    val divider: Color, val text: Color, val muted: Color, val accent: Color, val accentTint: Color, val sand: Color,
    val danger: Color,
)

internal val palettes = listOf(
    // The chosen palette (2026-12-12): «Бордо» with the ground taken down to near-black, as the user asked.
    KadrPalette("bordeaux", "Бордо", Color(0xFF070506), Color(0xFF151013), Color(0xFF211A1E), Color(0xFF7E6A74),
        Color(0xFF261D22), Color(0xFFF7EEF2), Color(0xFFC2AFB8), Color(0xFFFF7A88), Color(0xFF3D1C24), Color(0xFFF2C9A0),
        Color(0xFFFFB4A8)),
    KadrPalette("warm", "Тёплый зал", Color(0xFF15100E), Color(0xFF221A17), Color(0xFF2E2420), Color(0xFF7D6C63),
        Color(0xFF30251F), Color(0xFFF6EEE8), Color(0xFFBFAFA5), Color(0xFFFF8A65), Color(0xFF3A2219), Color(0xFFE9C9A8),
        Color(0xFFF2A7B8)),
    KadrPalette("graphite", "Графит и лайм", Color(0xFF101014), Color(0xFF1B1B23), Color(0xFF24242E), Color(0xFF6E6D80),
        Color(0xFF2A2A34), Color(0xFFF5F4F8), Color(0xFFAAA8BA), Color(0xFFD9F68B), Color(0xFF2B311F), Color(0xFFB9A8FF),
        Color(0xFFF2A7B8)),
    KadrPalette("midnight", "Полночь и янтарь", Color(0xFF0D1117), Color(0xFF161C26), Color(0xFF202836), Color(0xFF63728A),
        Color(0xFF232B38), Color(0xFFEEF2F8), Color(0xFFA9B4C6), Color(0xFFFFB547), Color(0xFF3A2D12), Color(0xFF9CC3FF),
        Color(0xFFF2A7B8)),
    // Neutrals of the iOS dark appearance (pure black, grouped greys), with the app's own coral as the tint.
    KadrPalette("ios", "Как в iOS", Color(0xFF000000), Color(0xFF1C1C1E), Color(0xFF2C2C2E), Color(0xFF7C7C80),
        Color(0xFF38383A), Color(0xFFFFFFFF), Color(0xFFA1A1A6), Color(0xFFFF8A65), Color(0xFF3A2219), Color(0xFFE9C9A8),
        Color(0xFFF2A7B8)),
)

/**
 * The palette of this process. Release builds always use the first; debug builds accept the system property
 * kadr.palette (set by the screenshot harness before any screen is drawn) to compare palettes on real screens.
 */
internal val palette: KadrPalette =
    (if (BuildConfig.DEBUG) palettes.find { it.name == System.getProperty("kadr.palette") } else null) ?: palettes[0]

internal val Accent get() = palette.accent
internal val Ground get() = palette.ground
internal val SurfaceColor get() = palette.surface
internal val RaisedColor get() = palette.raised
/** Borders of controls (fields, chips, outlined buttons): must stay ≥ 3:1, WCAG 1.4.11. */
internal val LineColor get() = palette.line
/** Decorative separators only: never the sole outline of a control. */
internal val DividerColor get() = palette.divider
internal val TextMain get() = palette.text
internal val TextMuted get() = palette.muted
internal val Sand get() = palette.sand
internal val AccentTint get() = palette.accentTint
internal val Danger get() = palette.danger
/** Dark veil under controls drawn over posters: keeps their icons at ≥ 3:1 whatever the picture. */
internal val Scrim get() = palette.ground.copy(alpha = 0.9f)
private val StarOff get() = palette.line
/** Fill behind the swipe-to-hide action, as iOS's destructive swipe: white text 5.3:1, against the ground 3.6:1. */
internal val DestructiveFill = Color(0xFFC8303A)
/** Track of segmented controls and fill of grey (iOS «gray») buttons. */
internal val FillColor get() = palette.raised

internal val KadrColors by lazy { darkColorScheme(
    primary = Accent, onPrimary = Ground, background = Ground, onBackground = TextMain, surface = Ground, onSurface = TextMain,
    surfaceVariant = SurfaceColor, onSurfaceVariant = TextMuted, secondary = Sand, onSecondary = Ground,
    secondaryContainer = AccentTint, onSecondaryContainer = Accent, primaryContainer = AccentTint, onPrimaryContainer = Accent,
    tertiary = Sand, onTertiary = Ground, tertiaryContainer = AccentTint, onTertiaryContainer = Accent, outline = LineColor, outlineVariant = DividerColor,
    surfaceContainerLowest = Ground, surfaceContainerLow = SurfaceColor, surfaceContainer = SurfaceColor,
    surfaceContainerHigh = RaisedColor, surfaceContainerHighest = RaisedColor, error = Danger, onError = Ground) }

/** Static Latin + Cyrillic cuts made by research/design/subset_fonts.py (3 × 37 KB). */
internal val Onest = FontFamily(Font(R.font.onest_regular, FontWeight.Normal), Font(R.font.onest_semibold, FontWeight.SemiBold),
    Font(R.font.onest_bold, FontWeight.Bold))

/**
 * One grotesque throughout, sized after the iOS text styles: display = Large Title (34), headlineMedium = Title 1,
 * headlineSmall = Title 2, titleLarge = Title 3, titleMedium = Headline. Bold and tight for titles, as in Apple's apps.
 */
internal val KadrType = Typography(
    displaySmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 33.sp, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 27.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp))

/** Spacing scale: every gap and padding is one of these. */
internal object Space {
    val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 20.dp; val xxl = 28.dp
}

/** Corner radii: small parts, posters, cards, hero blocks, and fully rounded pills. */
internal object Radius {
    val s = RoundedCornerShape(8.dp); val m = RoundedCornerShape(12.dp); val l = RoundedCornerShape(16.dp)
    val xl = RoundedCornerShape(22.dp); val pill = RoundedCornerShape(50)
}

/** Minimum touch target, WCAG 2.5.8 and Material: every tappable element is at least this tall and wide. */
internal val TouchTarget = 48.dp

internal val ScreenPadding = Space.xl
/** Buttons are rounded rectangles, as the large buttons of Apple Music and the App Store. */
internal val ButtonShape = Radius.m
internal val ButtonPadding = PaddingValues(horizontal = Space.xl, vertical = Space.s)
/** Bottom sheets: the large radius on the top corners only. */
internal val SheetShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)

@Composable
internal fun KadrTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = KadrColors, typography = KadrType, shapes = Shapes(
        extraSmall = Radius.s, small = Radius.m, medium = Radius.l, large = Radius.xl, extraLarge = Radius.xl), content = content)

/**
 * Large title of a section, as in iOS. [caption] goes above it in small muted letters, as the date over «Сегодня» in
 * the App Store; [subtitle] goes under it.
 */
@Composable
internal fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier, caption: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (caption != null) Text(caption, style = MaterialTheme.typography.labelMedium, color = TextMuted)
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = TextMuted)
    }
}

@Composable
internal fun Brand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        // The bracket К in the accent colour on a surface tile: follows the palette without a second drawable.
        Box(Modifier.size(32.dp).clip(Radius.s).background(SurfaceColor), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.kadr), null, Modifier.size(26.dp), tint = Accent)
        }
        Text("Кадр", style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun SquareButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                          tint: Color = TextMain, container: Color = SurfaceColor) {
    FilledIconButton(onClick, modifier.size(48.dp), shape = RoundedCornerShape(14.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = tint)) {
        Icon(painterResource(icon), description, Modifier.size(22.dp))
    }
}

@Composable
internal fun SquareButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                          tint: Color = TextMain, container: Color = SurfaceColor) {
    FilledIconButton(onClick, modifier.size(48.dp), shape = RoundedCornerShape(14.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = tint)) {
        Icon(icon, description, Modifier.size(22.dp))
    }
}

/** iOS back button of secondary pages: a chevron and the previous page's name, in the accent, «‹ Для вас». */
@Composable
internal fun BackHeader(caption: String, back: () -> Unit) {
    Row(Modifier.offset(x = (-Space.s)).heightIn(min = TouchTarget).clip(Radius.s)
        .clickable(role = Role.Button, onClick = back).clearAndSetSemantics { contentDescription = "Назад" }
        .padding(end = Space.s), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, Modifier.size(32.dp), tint = Accent)
        Text(caption, style = MaterialTheme.typography.bodyLarge, color = Accent)
    }
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                           leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    // Disabled keeps the accent hue at low alpha, so it still reads as «the main action, not yet available».
    Button(onClick, modifier.heightIn(min = TouchTarget), enabled = enabled, shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(disabledContainerColor = Accent.copy(alpha = 0.3f), disabledContentColor = TextMain.copy(alpha = 0.6f)),
        contentPadding = ButtonPadding) {
        if (leading != null) { leading(); Spacer(Modifier.width(Space.s)) }
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        if (trailing != null) { Spacer(Modifier.width(Space.s)); trailing() }
    }
}

/** Grey button with an accent label, as «Воспроизвести · Перемешать» in Apple Music. */
@Composable
internal fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                             leading: (@Composable () -> Unit)? = null) {
    Button(onClick, modifier.heightIn(min = TouchTarget), enabled = enabled, shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(containerColor = FillColor, contentColor = Accent),
        contentPadding = ButtonPadding) {
        if (leading != null) { leading(); Spacer(Modifier.width(Space.s)) }
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Pill(text: String, color: Color = TextMain, modifier: Modifier = Modifier) {
    Text(text, modifier.border(1.dp, LineColor, RoundedCornerShape(50)).background(SurfaceColor, RoundedCornerShape(50))
        .padding(horizontal = 12.dp, vertical = 6.dp), color = color, style = MaterialTheme.typography.labelMedium)
}

/** Title row of the bottom sheets with an explicit close button. */
@Composable
internal fun SheetHeader(title: String, close: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        // iOS close: a small grey circle with a cross, inside a full 48 dp target.
        IconButton(close, Modifier.size(TouchTarget).offset(x = Space.s)) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(FillColor), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Close, "Закрыть", Modifier.size(18.dp), tint = TextMuted)
            }
        }
    }
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, border: Color = LineColor, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SurfaceColor)
        .border(1.dp, border, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun EmptyState(@DrawableRes icon: Int, title: String, text: String, action: String, onAction: () -> Unit,
                        secondary: String? = null, onSecondary: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = Space.xxl, horizontal = Space.s),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(AccentTint), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(30.dp), tint = Accent)
        }
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(text, Modifier.widthIn(max = 340.dp), style = MaterialTheme.typography.bodyMedium, color = TextMuted,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(Space.xs))
        PrimaryButton(action, onAction)
        if (secondary != null) QuietButton(secondary, onSecondary, color = TextMuted)
    }
}

/** A rating in Russian notation: 4 → «4», 3.5 → «3,5». */
internal fun formatStars(rating: Double): String =
    if (rating % 1.0 == 0.0) rating.toInt().toString() else rating.toString().replace('.', ',')

/** Star [n] (1…5) filled for [rating]: whole, the left half, or not at all. */
@Composable
private fun RatingStar(n: Int, rating: Double, size: Int) {
    Box {
        Icon(Icons.Default.Star, null, Modifier.size(size.dp), tint = if (n <= rating) Accent else StarOff)
        if (n - 0.5 == rating) Icon(Icons.Default.Star, null, Modifier.size(size.dp).drawWithContent {
            clipRect(right = this.size.width / 2) { this@drawWithContent.drawContent() }
        }, tint = Accent)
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
