package ru.kadr.mobile

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.annotation.DrawableRes
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val lime = Color(0xFFD9F68B)
private val ink = Color(0xFF101014)
private val palette = darkColorScheme(primary = lime, onPrimary = ink, background = ink,
    surface = ink, surfaceVariant = Color(0xFF1D1D25), secondary = Color(0xFFB9A8FF),
    onSurface = Color(0xFFF5F4F8), onSurfaceVariant = Color(0xFFBBB8C6))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            MaterialTheme(colorScheme = palette) {
                val model: LibraryModel = viewModel()
                val library by model.library.collectAsState()
                val message by model.message.collectAsState()
                Surface(Modifier.fillMaxSize()) {
                    val lib = library
                    if (lib == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (message.isEmpty()) CircularProgressIndicator() else Button({ model.message.value = ""; model.load() }) { Text("Повторить загрузку") }
                    } else key(lib.imported, lib.availableVersion) {
                        var startCatalog by rememberSaveable { mutableStateOf(false) }
                        if (!lib.welcomed) Introduction(lib, { catalog ->
                            startCatalog = catalog
                            model.set("welcome","true")
                        }, model::rate)
                        else Kadr(lib,model,startCatalog)
                    }
                    if (message.isNotEmpty()) AlertDialog(onDismissRequest = { model.message.value = "" },
                        text = { Text(message) }, confirmButton = { TextButton({ model.message.value = "" }) { Text("Закрыть") } })
                }
            }
        }
    }
}

private enum class Section(val label: String, @DrawableRes val icon: Int) {
    Home("Для вас", R.drawable.nav_home), Catalog("Каталог", R.drawable.nav_catalog),
    Collection("Коллекция", R.drawable.bookmark), Settings("Настройки", R.drawable.nav_settings)
}

@Composable
private fun SectionBar(current: Section, onSelect: (Section) -> Unit) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 3.dp)
            .background(Color(0xFF1B1B23), RoundedCornerShape(21.dp))
            .border(1.dp, Color(0x0BFFFFFF), RoundedCornerShape(21.dp))
            .selectableGroup().padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Section.entries.forEach { item ->
            val selected = item == current
            val color = if (selected) lime else Color(0xFF9996A7)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                    .background(if (selected) Color(0x13D9F68B) else Color.Transparent)
                    .selectable(selected, role = Role.Tab, onClick = { onSelect(item) })
                    .heightIn(min = 56.dp).padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
            ) {
                Icon(painterResource(item.icon), null, Modifier.size(20.dp), tint = color)
                Text(item.label, color = color, fontSize = 10.sp, lineHeight = 12.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Kadr(lib: Library, model: LibraryModel, startCatalog: Boolean) {
    val films = lib.index.catalog
    val saved = lib.saved
    val ratings = lib.ratings
    val prioritizeGenres = lib.personal
    val toggle = model::toggle
    val rate = model::rate
    var section by rememberSaveable { mutableStateOf(if (startCatalog) Section.Catalog else Section.Home) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var returnFilm by rememberSaveable { mutableIntStateOf(0) }
    fun leaveFilm() { selected = returnFilm; returnFilm = 0 }
    var query by rememberSaveable { mutableStateOf("") }
    var genres by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    var hideRated by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var explanation by rememberSaveable { mutableIntStateOf(0) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var research by rememberSaveable { mutableStateOf(false) }
    val importing by model.importing.collectAsState()
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::import) }
    val ranking = key(lib.index,ratings,prioritizeGenres,lib.mode) {
        produceState<Ranking?>(initialValue = null) {
            value = withContext(Dispatchers.Default) {
                val ctx = currentCoroutineContext()
                rank(lib.index,ratings,prioritizeGenres,lib.mode) { ctx.ensureActive() }
            }
        }.value
    }
    val available = remember(lib.index) { lib.index.byGenre.keys.sorted() }
    val catalog = remember(lib.index,query,genres,from,to,hideRated,ratings) {
        films.filter { f ->
            f.title.contains(query.trim(),ignoreCase = true) && (!hideRated || f.id !in ratings) &&
            (genres.isEmpty() || lib.index.genres.getValue(f.id).any { it in genres }) &&
            f.year in (from.toIntOrNull() ?: 0)..(to.toIntOrNull() ?: 9999)
        }
    }
    if (research && BuildConfig.DEBUG) { ResearchScreen(lib) { research = false }; return }
    var showRated by rememberSaveable { mutableStateOf(false) }
    var showRating by rememberSaveable { mutableStateOf(false) }
    val film = lib.index.byId[selected]
    val listState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    BackHandler(enabled = !showRating && !filtering && explanation == 0 && !confirming && (film != null || section != Section.Home)) {
        if (film != null) leaveFilm() else section = Section.Home
    }
    Scaffold(bottomBar = {
        if (film == null) SectionBar(section) { section = it }
    }) { padding ->
        val body = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)
        if (film != null) {
            FilmDetail(body, film, film.id in saved, ratings[film.id], ::leaveFilm,
                { toggle(film.id) }, { showRating = true }, if (ranking?.picks?.any { it.film.id == film.id } == true) ({ explanation = film.id }) else null)
        } else listState.SaveableStateProvider(section.name) {
            val picks = ranking?.picks.orEmpty().map { it.film }
            LazyColumn(body, contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.kadr), null, Modifier.size(32.dp), tint = Color.Unspecified)
                        Text("Кадр", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (section == Section.Home) {
                            Text(if (ratings.isEmpty()) "ПОДБОРКА НА СЕГОДНЯ" else "ПОДБОРКА ДЛЯ ВАС",
                                color = lime, fontSize = 11.sp, letterSpacing = 1.4.sp)
                        }
                        val title = buildAnnotatedString {
                            when (section) {
                                Section.Home -> { append("Ваш "); withStyle(SpanStyle(color = lime)) { append("вечер.") } }
                                Section.Catalog -> append("Найдите свой фильм")
                                Section.Collection -> append("Моя коллекция")
                                Section.Settings -> append(section.label)
                            }
                        }
                        Text(title, fontSize = 35.sp, lineHeight = 38.sp, letterSpacing = (-1.3).sp, fontWeight = FontWeight.Bold)
                    }
                }
                when (section) {
                    Section.Home -> {
                        val first = picks.firstOrNull()
                        if (first != null) {
                            item {
                                FeaturedFilm(first, first.id in saved,
                                    ranking!!.picks.first().reason, why = { explanation = first.id },
                                    toggle = { toggle(first.id) }, open = { selected = first.id })
                            }
                            if (picks.size > 1) {
                                item {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Ещё может понравиться", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        TextButton(onClick = { section = Section.Catalog }) { Text("Все фильмы") }
                                    }
                                }
                                item {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        items(picks.drop(1), key = { it.id }) { movie ->
                                            PosterTile(movie, Modifier.width(136.dp), movie.id in saved, ratings[movie.id]) { selected = movie.id }
                                        }
                                    }
                                }
                            }
                        } else if (ranking == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) } else item { Empty("Вы оценили весь каталог.", "Открыть коллекцию") { showRated = true; section = Section.Collection } }
                    }
                    Section.Catalog -> {
                        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Название фильма") }, leadingIcon = { Icon(Icons.Default.Search, null) }) }
                        item {
                            val count = genres.size + listOf(from.isNotEmpty(),to.isNotEmpty(),hideRated).count { it }
                            OutlinedButton({ filtering = true }) { Text(if (count == 0) "Фильтры" else "Фильтры · " + count) }
                            Text("Найдено: " + catalog.size, style = MaterialTheme.typography.bodySmall)
                        }
                        if (catalog.isEmpty()) item { Empty("Фильмы не найдены", "Сбросить поиск и фильтр") {
                            query = ""; genres = arrayListOf(); from = ""; to = ""; hideRated = false
                        } }
                        items(catalog.chunked(2)) { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { movie -> PosterTile(movie, Modifier.weight(1f), movie.id in saved, ratings[movie.id]) { selected = movie.id } }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    Section.Collection -> {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!showRated, { showRated = false }, label = { Text("Посмотреть · " + saved.size) })
                                FilterChip(showRated, { showRated = true }, label = { Text("Оценки · " + ratings.size) })
                            }
                        }
                        val collection = films.filter { if (showRated) it.id in ratings else it.id in saved }
                        if (collection.isEmpty()) item { Empty(if (showRated) "Здесь появятся оценённые фильмы." else "Сохраните первый фильм на вечер.", "Перейти в каталог") { section = Section.Catalog } }
                        items(collection, key = { it.id }) { MovieRow(it, ratings[it.id], it.id in saved) { selected = it.id } }
                    }
                    Section.Settings -> {
                        item { Text("Каталог на устройстве", style = MaterialTheme.typography.titleLarge) }
                        item { Text(if (lib.imported) "MovieLens 1M · ${films.size} фильмов · ${lib.availableVersion}" else "Авторский каталог · ${films.size} фильмов") }
                        item { OutlinedButton({ importer.launch(arrayOf("*/*")) }, enabled = !importing) { Text(if (importing) "Импорт…" else "Импортировать каталог") } }
                        if (lib.availableVersion.isNotEmpty()) item {
                            TextButton({ model.set("active", if (lib.imported) "demo" else "ml-1m") }, enabled = !importing) { Text(if (lib.imported) "Открыть авторский каталог" else "Открыть MovieLens") }
                        }
                        item { ListItem(headlineContent = { Text("Учитывать мои оценки") }, trailingContent = {
                            Switch(prioritizeGenres,{ model.set("personal",it.toString()) })
                        }) }
                        item { Text("Режим подбора", style = MaterialTheme.typography.titleLarge) }
                        item { Column { Mode.entries.forEach { m ->
                            FilterChip(lib.mode == m, { model.set("mode",m.name) }, label = { Text(m.label) })
                        } } }
                        item { Text("Режим задаёт число кандидатов и глубину поиска похожих фильмов. В автоматическом режиме бюджет зависит от размера истории.") }
                        if (BuildConfig.DEBUG) item { OutlinedButton({ research = true }) { Text("Стенд исследования") } }
                        item { TextButton({ confirming = true }) { Text("Сбросить личные данные") } }
                    }
                }
            }
        }
    }
    if (filtering) FiltersSheet(available,genres,from,to,hideRated,{ filtering = false }) { g,a,b,h ->
        genres = ArrayList(g); from = a; to = b; hideRated = h; filtering = false
    }
    ranking?.picks?.find { it.film.id == explanation }?.let { pick ->
        Explanation(pick,{ explanation = 0 }) { id -> returnFilm = selected; selected = id; explanation = 0 }
    }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Сбросить личные данные?") },
        text = { Text("Оценки и закладки обоих каталогов будут удалены. Подбор вернётся в автоматический режим.") },
        confirmButton = { TextButton({ model.reset(); confirming = false }) { Text("Сбросить") } },
        dismissButton = { TextButton({ confirming = false }) { Text("Отмена") } })
    if (showRating && film != null) {
        RatingSheet(film.title, ratings[film.id], { showRating = false }) {
            rate(film.id, it)
            showRating = false
        }
    }
}

@Composable
private fun FilmDetail(modifier: Modifier, film: Film, saved: Boolean, rating: Int?, back: () -> Unit, toggle: () -> Unit, rate: () -> Unit, why: (() -> Unit)?) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = back) { Text("‹  Назад") }
        Poster(film, Modifier.fillMaxWidth().height(240.dp), large = true)
        Text(film.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(film.genre + "  ·  " + film.year, color = lime)
        if (film.summary.isNotBlank()) Text(film.summary, style = MaterialTheme.typography.bodyLarge)
        if (why != null) TextButton(why) { Text("Почему этот фильм?") }
        Button(onClick = toggle, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "✓  В списке · убрать" else "Добавить в «Посмотреть»") }
        OutlinedButton(onClick = rate, modifier = Modifier.fillMaxWidth()) { Text(rating?.let { "Ваша оценка: $it из 5" } ?: "Оценить фильм") }
    }
}

@Composable
internal fun MovieRow(film: Film, rating: Int?, saved: Boolean, open: () -> Unit) {
    Surface(onClick = open, color = palette.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(film, Modifier.size(64.dp, 80.dp), showTitle = false)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleMedium)
                Text(film.genre + " · " + film.year, style = MaterialTheme.typography.bodySmall)
                if (rating != null) Text("★ $rating / 5", color = lime)
            }
            if (saved) Icon(painterResource(R.drawable.bookmark_on), "В списке «Посмотреть»", tint = lime)
        }
    }
}

@Composable
private fun Empty(message: String, action: String, click: () -> Unit) {
    Surface(color = palette.surfaceVariant, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.bookmark), null, Modifier.size(32.dp), tint = palette.secondary)
            Text(message, style = MaterialTheme.typography.titleMedium)
            FilledTonalButton(click) { Text(action) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RatingSheet(title: String, current: Int?, dismiss: () -> Unit, commit: (Int) -> Unit) {
    var score by rememberSaveable(title) { mutableIntStateOf(current ?: 0) }
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Оценить фильм", style = MaterialTheme.typography.headlineSmall)
            Text(title)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                (1..5).forEach { n ->
                    IconToggleButton(checked = score >= n, onCheckedChange = { score = n }) {
                        Icon(Icons.Default.Star, "Оценка $n из 5", tint = if (n <= score) lime else Color.Gray)
                    }
                }
            }
            Button(onClick = { commit(score) }, enabled = score > 0, modifier = Modifier.fillMaxWidth()) { Text("Сохранить оценку") }
            if (current != null) TextButton(onClick = { commit(0) }) { Text("Удалить оценку") }
        }
    }
}
