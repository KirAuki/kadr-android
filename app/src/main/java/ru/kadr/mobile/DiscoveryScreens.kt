package ru.kadr.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Screen 01, shown once. Both actions are allowed without any ratings. */
@Composable
internal fun WelcomeScreen(lib: Library, pickFilms: () -> Unit, browse: () -> Unit) {
    val covers = remember(lib.index) {
        listOf(1270, 2571, 1).mapNotNull { lib.index.byId[IMPORT_OFFSET + it] }.takeIf { it.size == 3 } ?: lib.index.popular.take(3)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = ScreenPadding, vertical = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Brand()
            Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
                covers.forEachIndexed { i, film ->
                    val side = i - 1
                    Poster(film, Modifier.width(if (side == 0) 150.dp else 132.dp).aspectRatio(0.78f)
                        .graphicsLayer { translationX = side * 105.dp.toPx(); translationY = if (side == 0) 0f else 18.dp.toPx(); rotationZ = side * 9f }
                        .zIndex(if (side == 0) 1f else 0f).shadow(12.dp, RoundedCornerShape(12.dp)))
                }
            }
            Text("ВАШ ВКУС. ВАШ ВЫБОР.", color = Lime, fontSize = 11.sp, letterSpacing = 1.4.sp)
            Text(buildAnnotatedString {
                append("Всё начинается\nс ")
                withStyle(SpanStyle(color = Lime, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal)) {
                    append("хорошего кино.")
                }
            }, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
            Text("Оцените знакомые фильмы.\nНайдите те, что станут любимыми.", style = MaterialTheme.typography.bodyLarge, color = TextMuted)
        }
        PrimaryButton("Подобрать фильмы", pickFilms, Modifier.fillMaxWidth().padding(top = 12.dp),
            trailing = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp)) })
        TextButton(browse, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Пока посмотреть каталог", color = TextMuted) }
    }
}

/**
 * Screen 02. A varied starter grid with inline stars, plus search over the whole catalogue.
 * A failed write keeps the chosen stars on the card and asks to tap again.
 */
@Composable
internal fun FirstRatings(lib: Library, back: () -> Unit, done: () -> Unit, save: suspend (Int, Int) -> Unit) {
    val starters = remember(lib.index) {
        val highlights = listOf(1, 2571, 318, 2, 858, 1270, 480, 356, 2019, 904, 260, 296, 50, 3114, 589, 1097)
            .mapNotNull { lib.index.byId[IMPORT_OFFSET + it] }
        (highlights + lib.index.popular.take(20)).distinctBy { it.id }.take(20)
    }
    var query by rememberSaveable { mutableStateOf("") }
    val films = remember(lib.index, query) {
        val search = query.trim().lowercase().replace('ё', 'е')
        if (search.isEmpty()) starters else lib.index.catalog.filter { it.searchableTitle.contains(search) }.take(40)
    }
    val drafts = remember { mutableStateMapOf<Int, Int>() }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun rate(id: Int, score: Int) {
        drafts[id] = score
        failed = false
        scope.launch {
            try { save(id, score); if (drafts[id] == score) drafts.remove(id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = true }
        }
    }
    BackHandler(onBack = back)
    val minCell = 150.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        LazyVerticalGrid(GridCells.Adaptive(minCell), Modifier.weight(1f),
            contentPadding = PaddingValues(ScreenPadding, 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) { BackHeader("Знакомство · 1 шаг", back) }
            item(span = { GridItemSpan(maxLineSpan) }) { ScreenTitle("Что вы уже смотрели?", "Оцените знакомые фильмы. Можно начать с нескольких.") }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill("Оценено: " + lib.catalogRatings.size, Lavender)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("Найти фильм") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton({ query = "" }) { Icon(Icons.Default.Close, "Очистить поиск") }
                    }))
            }
            if (failed) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Не удалось сохранить оценку. Выбор отмечен на карточке, нажмите звезду ещё раз.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (films.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Ничего не найдено. Попробуйте другое название.", color = TextMuted)
            }
            items(films, key = { it.id }) { film ->
                StarterCard(film, drafts[film.id] ?: lib.ratings[film.id] ?: 0) { rate(film.id, it) }
            }
        }
        Column(Modifier.fillMaxWidth().background(Ink).padding(horizontal = ScreenPadding, vertical = 8.dp)) {
            HorizontalDivider(color = LineColor, modifier = Modifier.padding(bottom = 10.dp))
            PrimaryButton("Готово, показать подборку", done, Modifier.fillMaxWidth())
            TextButton(done, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Продолжить без новых оценок", color = TextMuted) }
        }
    }
}

@Composable
private fun StarterCard(film: Film, score: Int, rate: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Poster(film, Modifier.fillMaxWidth().aspectRatio(0.82f))
        Text(film.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(film.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        StarPicker(score, rate, Modifier.fillMaxWidth(), starSize = 24, describe = { "«${film.title}»: оценка $it из 5" })
    }
}
