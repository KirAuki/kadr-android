package ru.kadr.mobile

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/** Outlined pill: a secondary choice that must not compete with the primary action, e.g. «30 оценок». */
@Composable
internal fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(onClick, modifier.heightIn(min = TouchTarget), enabled = enabled, shape = ButtonShape,
        border = BorderStroke(1.dp, if (enabled) LineColor else LineColor.copy(alpha = 0.38f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain), contentPadding = ButtonPadding) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Horizontal inset of [QuietButton]'s label; an action at a row's end is shifted out by it to align with the edge. */
internal val QuietInset = Space.m
private val QuietPadding = PaddingValues(horizontal = QuietInset, vertical = Space.s)

/** Text-only action: «Почему?», «Все фильмы», «Не интересно». Unlike a bare TextButton it keeps a 48 dp target. */
@Composable
internal fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Accent,
                         enabled: Boolean = true) {
    TextButton(onClick, modifier.heightIn(min = TouchTarget), enabled = enabled, shape = ButtonShape,
        colors = ButtonDefaults.textButtonColors(contentColor = color), contentPadding = QuietPadding) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Outline on a plain background, Filled on a card, Overlay over a poster (a dark scrim, so the icon stays readable),
 * Plain at the end of a list row (the icon alone, as iOS row accessories).
 */
internal enum class IconStyle { Outline, Filled, Overlay, Plain }

/** Round 48 dp icon button. [description] is required: an icon alone tells a screen reader nothing. */
@Composable
internal fun RoundIconButton(icon: Painter, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                             style: IconStyle = IconStyle.Outline, tint: Color = TextMain) {
    val content: @Composable () -> Unit = { Icon(icon, description, Modifier.size(22.dp)) }
    when (style) {
        IconStyle.Outline -> OutlinedIconButton(onClick, modifier.size(TouchTarget), shape = CircleShape,
            border = BorderStroke(1.dp, LineColor), colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = tint),
            content = content)
        IconStyle.Plain -> IconButton(onClick, modifier.size(TouchTarget),
            colors = IconButtonDefaults.iconButtonColors(contentColor = tint), content = content)
        IconStyle.Filled, IconStyle.Overlay -> FilledIconButton(onClick, modifier.size(TouchTarget), shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (style == IconStyle.Filled) RaisedColor else Scrim, contentColor = tint),
            content = content)
    }
}

/**
 * Pill drawn 40 dp tall inside a 48 dp touch target. Selected chips swap to a filled look, never colour alone: the
 * radio chip inverts, the toggle chip adds a check mark.
 */
@Composable
private fun ChipBody(text: String, modifier: Modifier, container: Color, border: Color, content: Color, checked: Boolean) {
    Row(modifier.heightIn(min = 40.dp).clip(Radius.pill).background(container).border(1.dp, border, Radius.pill)
        .padding(horizontal = Space.l, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (checked) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = content)
        Text(text, color = content, style = MaterialTheme.typography.labelLarge)
    }
}

/** One of a few mutually exclusive options, e.g. «Любое время · До 2 ч · До 1,5 ч». Put it in a [ChoiceGroup]. */
@Composable
internal fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) =
    ChipBody(text, modifier.minimumInteractiveComponentSize().clip(Radius.pill)
        .selectable(selected, role = Role.RadioButton, onClick = onClick),
        container = if (selected) TextMain else Color.Transparent, border = if (selected) TextMain else LineColor,
        content = if (selected) Ground else TextMain, checked = false)

/** An independent on/off option, e.g. a genre in the filters. */
@Composable
internal fun ToggleChip(text: String, checked: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    ChipBody(text, modifier.minimumInteractiveComponentSize().clip(Radius.pill)
        .toggleable(checked, role = Role.Checkbox, onValueChange = onToggle),
        container = if (checked) AccentTint else Color.Transparent, border = if (checked) Accent else LineColor,
        content = if (checked) Accent else TextMain, checked = checked)

/** Radio group of [ChoiceChip]s; wraps to the next line at large font sizes instead of clipping. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceGroup(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.s),
        verticalArrangement = Arrangement.spacedBy(Space.s)) {
        options.forEachIndexed { index, option -> ChoiceChip(option, index == selected, { onSelect(index) }) }
    }
}

/**
 * Widths in px of segments laid out in one row of [total] px: equal when every label fits an equal share, otherwise
 * each as wide as its label and an equal part of what is left; null when even that does not fit and the segments must
 * wrap. [labels] are the label widths, [padding] the horizontal padding of one segment, [gap] the space between them.
 */
internal fun segmentWidths(labels: List<Int>, padding: Int, gap: Int, total: Int): List<Int>? {
    val room = total - gap * (labels.size - 1)
    val equal = room / labels.size
    val widths = when {
        labels.all { it + padding <= equal } -> List(labels.size) { equal }
        labels.sum() + padding * labels.size <= room -> {
            val spare = (room - labels.sum() - padding * labels.size) / labels.size
            labels.map { it + padding + spare }
        }
        else -> return null
    }
    // Rounding leftovers go to the last segment, so the row ends flush with the track.
    return widths.dropLast(1) + (room - widths.dropLast(1).sum())
}

/**
 * iOS segmented control: options side by side on a grey track, the chosen one on an accent thumb that slides between
 * them (it jumps with animations off). The thumb is 6:1 against the track and its label changes weight, so the choice
 * does not rest on hue alone (WCAG 1.4.1, 1.4.11). The segments are 48 dp tall. [position] lets a pager drive the thumb
 * while the user swipes: 1.4 is 40 % of the way from the second option to the third. At a large font the segments
 * first give up equal widths ([segmentWidths]) to stay on one line; only when that fails do they go two per row, or
 * one, instead of breaking words, and the thumb then sits in the chosen cell.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
                              position: Float? = null) {
    val style = MaterialTheme.typography.labelLarge
    val bold = style.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val still = reducedMotion()
    BoxWithConstraints(modifier.fillMaxWidth().clip(Radius.m).background(FillColor).padding(3.dp).selectableGroup()) {
        val gap = 3.dp
        val density = LocalDensity.current
        val labels = options.map { measurer.measure(it, bold).size.width }
        val widths = with(density) { segmentWidths(labels, (Space.xs * 2).roundToPx(), gap.roundToPx(), maxWidth.roundToPx()) }
        @Composable
        fun Segment(index: Int, option: String, chosen: Boolean, fill: Color, modifier: Modifier) =
            Box(modifier.heightIn(min = TouchTarget).clip(SegmentShape).background(fill)
                .selectable(chosen, role = Role.RadioButton, onClick = { onSelect(index) }).padding(horizontal = Space.xs, vertical = 6.dp),
                contentAlignment = Alignment.Center) {
                Text(option, color = if (chosen) Ground else TextMain, textAlign = TextAlign.Center, style = if (chosen) bold else style,
                    maxLines = 1, softWrap = false)
            }
        if (widths != null) {
            val target = position ?: selected.toFloat()
            // A pager already moves smoothly; only a tap needs the spring.
            val at by animateFloatAsState(target, if (still || position != null) snap() else spring(stiffness = Spring.StiffnessMediumLow),
                label = "thumb")
            val lit = if (position != null) Math.round(position) else selected
            val gapPx = with(density) { gap.roundToPx() }
            val starts = widths.runningFold(0) { x, w -> x + w + gapPx }
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.matchParentSize()) {
                    // Between two segments of different widths the thumb moves and resizes in step.
                    val from = at.toInt().coerceIn(0, options.lastIndex)
                    val to = (from + 1).coerceAtMost(options.lastIndex)
                    val f = (at - from).coerceIn(0f, 1f)
                    val x = starts[from] + (starts[to] - starts[from]) * f
                    val w = widths[from] + (widths[to] - widths[from]) * f
                    Box(Modifier.offset { IntOffset(Math.round(x), 0) }.width(with(density) { w.toDp() }).fillMaxHeight()
                        .clip(SegmentShape).background(Accent))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    options.forEachIndexed { index, option ->
                        Segment(index, option, index == lit, Color.Transparent, Modifier.width(with(density) { widths[index].toDp() }))
                    }
                }
            }
        } else {
            val columns = if (with(density) { ((maxWidth - gap) / 2 - Space.s).roundToPx() } >= labels.max()) 2 else 1
            FlowRow(maxItemsInEachRow = columns, horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap)) {
                options.forEachIndexed { index, option ->
                    val chosen = index == selected
                    Segment(index, option, chosen, if (chosen) Accent else Color.Transparent, Modifier.weight(1f))
                }
            }
        }
    }
}

private val SegmentShape = RoundedCornerShape(9.dp)

/**
 * iOS inset grouped list: rows on one rounded surface, split by hairlines. The rows supply their own padding; put
 * [GroupDivider] between them.
 */
@Composable
internal fun InsetGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(Radius.m).background(SurfaceColor), content = content)

/** One-pixel separator of an [InsetGroup], indented to where the row's text starts, as in iOS. */
@Composable
internal fun GroupDivider(start: Dp = Space.l) {
    val pixel = with(LocalDensity.current) { 1.toDp() }
    Box(Modifier.padding(start = start).fillMaxWidth().height(pixel).background(DividerColor))
}

/**
 * Row of an [InsetGroup] that leads somewhere, as in iOS Settings: an icon on a tinted tile, the title (with a small
 * [caption] above it), and a chevron. The whole row is one 48 dp+ target.
 */
@Composable
internal fun GroupRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Painter? = null,
                      caption: String? = null, onClickLabel: String? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = TouchTarget).clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
        .padding(start = Space.l, end = Space.m, top = Space.m, bottom = Space.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        if (icon != null) Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(AccentTint), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = Accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (caption != null) Text(caption, style = MaterialTheme.typography.labelMedium, color = TextMuted)
            Text(title, style = MaterialTheme.typography.bodyLarge)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = TextMuted)
    }
}

/** Grey capsule that leads somewhere, e.g. a genre or a person on the film page; [leading] marks a favourite. */
@Composable
internal fun CapsuleButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, leading: Painter? = null,
                           description: String? = null) {
    Box(modifier.minimumInteractiveComponentSize().clip(Radius.pill).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Row(Modifier.clip(Radius.pill).background(FillColor).padding(horizontal = 14.dp, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (leading != null) Icon(leading, description, Modifier.size(16.dp), tint = Accent)
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
