package ru.kadr.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Screen 01, shown once, as the welcome pages of iOS apps: three posters fanned out, a centred title, one line on what
 * happens next, the main action at the bottom and the quiet way out under it. Both actions are allowed without ratings.
 */
@Composable
internal fun WelcomeScreen(lib: Library, pickFilms: () -> Unit, browse: () -> Unit) {
    val covers = remember(lib.index) {
        listOf(1270, 2571, 1).mapNotNull { lib.index.byId[IMPORT_OFFSET + it] }.takeIf { it.size == 3 } ?: lib.index.popular.take(3)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = ScreenPadding, vertical = Space.l)) {
        Brand(Modifier.align(Alignment.CenterHorizontally))
        // Centred in the space left over; scrolls instead once a large font makes it taller than that.
        BoxWithConstraints(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.l, Alignment.CenterVertically)) {
                CoverFan(covers, Modifier.padding(bottom = Space.l))
                Text("Кино под ваш вкус", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall,
                    textAlign = TextAlign.Center)
                // No-break space: the dash never starts a line.
                Text("Оцените знакомые фильмы\u00A0— подберём новые", style = MaterialTheme.typography.bodyLarge,
                    color = TextMuted, textAlign = TextAlign.Center)
            }
        }
        PrimaryButton("Подобрать фильмы", pickFilms, Modifier.fillMaxWidth().padding(top = Space.m))
        QuietButton("Пока посмотреть каталог", browse, Modifier.align(Alignment.CenterHorizontally).padding(top = Space.xs))
    }
}

/** The middle poster in front, the side ones tilted out behind it. Fixed in dp: it is a picture, not text. */
@Composable
private fun CoverFan(covers: List<Film>, modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
        covers.forEachIndexed { i, film ->
            val side = i - 1
            Poster(film, Modifier.width(if (side == 0) 150.dp else 128.dp).aspectRatio(2f / 3f)
                .graphicsLayer { translationX = side * 100.dp.toPx(); translationY = if (side == 0) 0f else 16.dp.toPx(); rotationZ = side * 8f }
                .zIndex(if (side == 0) 1f else 0f).shadow(16.dp, RoundedCornerShape(12.dp)))
        }
    }
}

private val StarterPoster = 60.dp
private val StarterTextStart = Space.l + StarterPoster + Space.m

/**
 * Screen 02. Familiar films as one inset grouped list with stars in every row, and the iOS search field over the whole
 * catalogue. The count of ratings replaces the subtitle once there is one; the single button at the bottom skips while
 * nothing is rated and shows the selection after. A failed write keeps the chosen stars on the row and asks to tap again.
 */
@Composable
internal fun FirstRatings(lib: Library, back: () -> Unit, done: () -> Unit, save: suspend (Int, Double) -> Unit) {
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
    val drafts = remember { mutableStateMapOf<Int, Double>() }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun rate(id: Int, score: Double) {
        drafts[id] = score
        failed = false
        scope.launch {
            try { save(id, score); if (drafts[id] == score) drafts.remove(id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = true }
        }
    }
    BackHandler(onBack = back)
    val rated = lib.catalogRatings.size
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = Space.l)) {
            item(key = "back") { BackHeader("Назад", back) }
            item(key = "title") {
                ScreenTitle("Что вы уже смотрели?", if (rated == 0) "Хватит нескольких оценок" else "Оценено: $rated")
            }
            item(key = "search") { SearchField(query, { query = it }, Modifier.padding(top = Space.m, bottom = Space.l), hint = "Найти фильм") }
            if (failed) item(key = "failed") {
                Text("Не сохранилось. Коснитесь звезды ещё раз.", Modifier.padding(bottom = Space.m),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (films.isEmpty()) item(key = "empty") {
                Text("Ничего не найдено", Modifier.fillMaxWidth().padding(top = Space.xxl), color = TextMuted,
                    style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            }
            itemsIndexed(films, key = { _, film -> film.id }) { i, film ->
                Column(Modifier.clip(groupShape(i, films.lastIndex)).background(SurfaceColor)) {
                    if (i > 0) GroupDivider(StarterTextStart)
                    StarterRow(film, drafts[film.id] ?: lib.ratings[film.id] ?: 0.0) { rate(film.id, it) }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Ground)) {
            HorizontalDivider(color = LineColor)
            val finish = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = Space.m)
            if (rated == 0) SecondaryButton("Пропустить", done, finish) else PrimaryButton("Показать подборку", done, finish)
        }
    }
}

/**
 * A row of [FirstRatings]: poster, title, «year · genre», and the stars under the text. Five 48 dp targets side by
 * side, shifted left by the star's inner margin so the first star lines up with the title.
 */
@Composable
private fun StarterRow(film: Film, score: Double, rate: (Double) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.m, top = Space.m, bottom = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Poster(film, Modifier.width(StarterPoster).aspectRatio(2f / 3f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(film.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(film.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            StarPicker(score, rate, Modifier.width(TouchTarget * 5).offset(x = -(TouchTarget - StarSize.dp) / 2), starSize = StarSize,
                describe = { "«${film.title}»: оценка $it из 5" })
        }
    }
}

private const val StarSize = 28
