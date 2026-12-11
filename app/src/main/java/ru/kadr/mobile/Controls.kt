package ru.kadr.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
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

/** Outline on a plain background, Filled on a card, Overlay over a poster (a dark scrim, so the icon stays readable). */
internal enum class IconStyle { Outline, Filled, Overlay }

/** Round 48 dp icon button. [description] is required: an icon alone tells a screen reader nothing. */
@Composable
internal fun RoundIconButton(icon: Painter, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                             style: IconStyle = IconStyle.Outline, tint: Color = TextMain) {
    val content: @Composable () -> Unit = { Icon(icon, description, Modifier.size(22.dp)) }
    when (style) {
        IconStyle.Outline -> OutlinedIconButton(onClick, modifier.size(TouchTarget), shape = CircleShape,
            border = BorderStroke(1.dp, LineColor), colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = tint),
            content = content)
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
