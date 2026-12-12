package ru.kadr.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal class SettingsActions(
    val mode: (Mode) -> Unit, val storageInfo: () -> Unit, val reset: () -> Unit,
    val research: () -> Unit, val personal: (Boolean) -> Unit, val import: () -> Unit, val hidden: () -> Unit,
    val demo: () -> Unit,
)

/** Data sources and licences, one per line; TMDB asks for its notice word for word. */
internal val Credits = listOf(
    "MovieLens 32M — GroupLens",
    "Wikidata — CC0",
    "Википедия — CC BY-SA 4.0",
    "Постеры — TMDB. Приложение использует TMDB API, но не одобрено и не сертифицировано TMDB",
    "Шрифт Onest — SIL OFL 1.1",
    "Перевод сюжетов — OPUS-MT tc-big en-zle, Helsinki-NLP, CC BY 4.0",
)

/**
 * Screen 10, laid out as iOS Settings: inset groups under small headers. The mode is a list with a check mark and the
 * chosen mode's description under it; reset is a red row in a group of its own; sources and licences open on a tap
 * instead of filling the bottom of the screen. Research controls are visible only in the debug (research) build.
 */
internal fun LazyListScope.settingsItems(lib: Library, importing: Boolean, actions: SettingsActions) {
    item { ScreenTitle("Настройки") }
    item {
        SettingsGroup("Режим подбора", footer = lib.mode.description, groupModifier = Modifier.selectableGroup()) {
            Mode.entries.forEachIndexed { i, m ->
                if (i > 0) GroupDivider()
                val selected = lib.mode == m
                SettingsRow(m.label, Modifier.selectable(selected, role = Role.RadioButton) { actions.mode(m) }) {
                    if (selected) Icon(Icons.Default.Check, null, Modifier.size(22.dp), tint = Accent)
                }
            }
        }
    }
    item {
        SettingsGroup("Ваши данные") {
            SettingsRow("Хранение данных", Modifier.clickable(onClick = actions.storageInfo), value = "На устройстве", chevron = true)
            GroupDivider()
            SettingsRow("Скрытые из подборки", Modifier.clickable(onClick = actions.hidden), value = lib.hiddenOrder.size.toString(),
                chevron = true)
        }
    }
    item {
        SettingsGroup {
            SettingsRow("Сбросить оценки и коллекцию", Modifier.clickable(role = Role.Button, onClick = actions.reset), color = Danger)
        }
    }
    if (BuildConfig.DEBUG) item {
        SettingsGroup("Исследовательская сборка") {
            SettingsRow("Версия каталога", value = lib.availableVersion)
            GroupDivider()
            SettingsRow("Стенд исследования", Modifier.clickable(onClick = actions.research), chevron = true)
            GroupDivider()
            SettingsRow("Учитывать мои оценки", Modifier.toggleable(lib.personal, role = Role.Switch, onValueChange = actions.personal)) {
                Switch(lib.personal, null)
            }
            GroupDivider()
            SettingsRow(if (importing) "Обновление…" else "Обновить каталог из файла",
                Modifier.clickable(enabled = !importing, role = Role.Button, onClick = actions.import),
                color = if (importing) TextMuted else Accent)
            GroupDivider()
            SettingsRow("Заполнить демо-профилем", Modifier.clickable(role = Role.Button, onClick = actions.demo), color = Accent)
        }
    }
    item {
        var credits by remember { mutableStateOf(false) }
        SettingsGroup("О приложении", footer = "Кадр ${BuildConfig.VERSION_NAME}") {
            SettingsRow("Каталог", value = filmCount(lib.index.catalog.size))
            GroupDivider()
            SettingsRow("Источники и лицензии", Modifier.clickable { credits = true }, chevron = true)
        }
        if (credits) AlertDialog(onDismissRequest = { credits = false }, title = { Text("Источники и лицензии") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Credits.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            },
            confirmButton = { QuietButton("Готово", { credits = false }) })
    }
}

/**
 * An iOS settings section: a small muted [header], the rows on the surface colour, and a [footer] note under them.
 * The header is a heading for screen readers, so TalkBack can jump from section to section.
 */
@Composable
private fun SettingsGroup(header: String? = null, footer: String? = null, groupModifier: Modifier = Modifier,
                          rows: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = Space.s)) {
        if (header != null) Text(header, Modifier.padding(start = Space.l, bottom = Space.s).semantics { heading() },
            style = MaterialTheme.typography.labelLarge, color = TextMuted)
        InsetGroup(groupModifier, rows)
        if (footer != null) Text(footer, Modifier.padding(start = Space.l, end = Space.l, top = Space.s),
            style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/**
 * A row of a [SettingsGroup]: the title, a muted [value] on the right, then [trailing] (a check mark, a switch) or a
 * chevron. [modifier] carries the row's one target (click, radio or switch), so the whole row is one 48 dp+ control.
 * At a large font the value moves under the title, as in iOS, instead of squeezing the title into broken words.
 */
@Composable
private fun SettingsRow(title: String, modifier: Modifier = Modifier, value: String? = null, color: Color = TextMain,
                        chevron: Boolean = false, trailing: (@Composable () -> Unit)? = null) {
    val stacked = value != null && LocalDensity.current.fontScale > 1.3f
    Row(Modifier.fillMaxWidth().heightIn(min = TouchTarget).then(modifier)
        .padding(start = Space.l, end = if (chevron) Space.s else Space.l, top = Space.m, bottom = Space.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = color)
            if (stacked && value != null) Text(value, style = MaterialTheme.typography.bodyLarge, color = TextMuted)
        }
        if (value != null && !stacked) Text(value, style = MaterialTheme.typography.bodyLarge, color = TextMuted, textAlign = TextAlign.End)
        trailing?.invoke()
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = TextMuted)
    }
}
