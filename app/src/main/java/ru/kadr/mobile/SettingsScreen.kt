package ru.kadr.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal class SettingsActions(
    val mode: (Mode) -> Unit, val storageInfo: () -> Unit, val reset: () -> Unit,
    val research: () -> Unit, val personal: (Boolean) -> Unit, val import: () -> Unit, val hidden: () -> Unit,
    val demo: () -> Unit,
)

/** Screen 10. Research controls are visible only in the debug (research) build. */
internal fun LazyListScope.settingsItems(lib: Library, importing: Boolean, actions: SettingsActions) {
    item { ScreenTitle("Настройки") }
    item { SectionTitle("Режим подбора") }
    item {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Mode.entries.forEach { m -> ModeOption(m, lib.mode == m) { actions.mode(m) } }
        }
    }
    item { SectionTitle("Ваши данные") }
    item {
        Column {
            SettingsRow("Хранятся на устройстве", onClick = actions.storageInfo) {
                Icon(Icons.Default.Info, "Подробнее о хранении", tint = TextMain)
            }
            SettingsRow("Скрытые из подборки", value = lib.hiddenOrder.size.toString(), onClick = actions.hidden) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = TextMain)
            }
            SettingsRow("Каталог", value = "MovieLens 32M · " + plural(lib.index.catalog.size, "фильм", "фильма", "фильмов"))
            SettingsRow("Сбросить оценки и коллекцию", color = Danger, onClick = actions.reset) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Danger)
            }
        }
    }
    if (BuildConfig.DEBUG) {
        item { SectionTitle("Исследовательская сборка") }
        item {
            Column {
                SettingsRow("Версия каталога", value = lib.availableVersion)
                SettingsRow("Стенд исследования", onClick = actions.research) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = TextMain)
                }
                SettingsRow("Учитывать мои оценки", onClick = { actions.personal(!lib.personal) }) {
                    Switch(lib.personal, actions.personal)
                }
                SettingsRow(if (importing) "Обновление…" else "Обновить каталог из файла",
                    onClick = if (importing) null else actions.import)
                SettingsRow("Заполнить демо-профилем", onClick = actions.demo) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = TextMain)
                }
            }
        }
    }
    item {
        Text("Кадр ${BuildConfig.VERSION_NAME} · MovieLens 32M (GroupLens) · Wikidata (CC0) · Википедия (CC BY-SA 4.0) · " +
            "постеры: TMDB (приложение использует TMDB API, но не одобрено и не сертифицировано TMDB) · " +
            "шрифты Onest и Literata (SIL OFL 1.1) · " +
            "машинный перевод сюжетов: OPUS-MT tc-big en-zle, Helsinki-NLP (CC BY 4.0)",
            style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ModeOption(mode: Mode, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(SurfaceColor).border(1.dp, if (selected) Accent.copy(alpha = 0.6f) else LineColor, shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        RadioButton(selected, null)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(mode.label, fontWeight = FontWeight.SemiBold)
            Text(mode.description, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
}

@Composable
private fun SettingsRow(title: String, value: String? = null, color: Color = TextMain, onClick: (() -> Unit)? = null,
                        trailing: (@Composable () -> Unit)? = null) {
    Column {
        Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .heightIn(min = 56.dp).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.weight(1f), color = color)
            if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = TextMuted, textAlign = TextAlign.End)
            trailing?.invoke()
        }
        HorizontalDivider(color = LineColor)
    }
}
