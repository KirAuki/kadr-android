package ru.kadr.mobile

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.annotation.DrawableRes
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
                    var firstContent by remember { mutableStateOf(false) }
                    ReportDrawnWhen { firstContent || (lib == null && message.isNotEmpty()) }
                    if (lib == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (message.isEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            CircularProgressIndicator()
                            Text("Открываем каталог фильмов", style = MaterialTheme.typography.bodyMedium)
                        } else Column(
                            Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(message)
                            Button({ model.message.value = ""; model.load() }) { Text("Повторить загрузку") }
                        }
                    } else key(lib.availableVersion) { Kadr(lib, model, intent.getIntExtra(REMINDER_FILM, 0)) { firstContent = true } }
                    if (lib != null && message.isNotEmpty()) AlertDialog(onDismissRequest = { model.message.value = "" },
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionBar(current: Section, onSelect: (Section) -> Unit) {
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 3.dp)
            .background(Color(0xFF1B1B23), RoundedCornerShape(21.dp))
            .border(1.dp, Color(0x0BFFFFFF), RoundedCornerShape(21.dp))
            .selectableGroup().padding(5.dp)
    ) {
        val cellWidth = (maxWidth - 9.dp) / 4
        val available = with(LocalDensity.current) { cellWidth.roundToPx() }
        val columns = if (Section.entries.all { measurer.measure(it.label, labelStyle).size.width <= available }) 4 else 2
        FlowRow(maxItemsInEachRow = columns, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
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
                    Text(item.label, color = color, style = labelStyle)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Kadr(lib: Library, model: LibraryModel, initialFilm: Int, onReady: () -> Unit) {
    val films = lib.index.catalog
    val saved = lib.saved
    val ratings = lib.ratings
    val prioritizeGenres = lib.personal
    val toggle = model::toggle
    val rate = model::rate
    var section by rememberSaveable { mutableStateOf(Section.Home) }
    var firstRatings by rememberSaveable { mutableStateOf(false) }
    var filmPath by rememberSaveable { mutableStateOf(if (initialFilm > 0 && lib.film(initialFilm) != null) intArrayOf(initialFilm) else intArrayOf()) }
    val selected = filmPath.lastOrNull() ?: 0
    val detailState = rememberSaveableStateHolder()
    fun openFilm(id: Int) { if (id != selected) filmPath += id }
    fun leaveFilm() {
        filmPath = filmPath.copyOf((filmPath.size - 1).coerceAtLeast(0))
        if (selected !in filmPath) detailState.removeState(selected)
    }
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
    val ranking = key(lib.index,lib.catalogRatings,prioritizeGenres,lib.mode) {
        produceState<Ranking?>(initialValue = null) {
            value = withContext(Dispatchers.Default) {
                val ctx = currentCoroutineContext()
                rank(lib.index,lib.catalogRatings,prioritizeGenres,lib.mode) { ctx.ensureActive() }
            }
        }.value
    }
    if (ranking != null || selected != 0) SideEffect(onReady)
    val available = remember(lib.index) { lib.index.byGenre.keys.sortedBy(::genreLabel) }
    val excluded = if (hideRated) ratings.keys else emptySet()
    val catalog = remember(lib.index, query, genres, from, to, excluded) {
        val search = query.trim().lowercase().replace('ё', 'е')
        if (search.isEmpty() && genres.isEmpty() && from.isEmpty() && to.isEmpty() && excluded.isEmpty()) return@remember films
        val years = (from.toIntOrNull() ?: 0)..(to.toIntOrNull() ?: 9999)
        films.filter { f ->
            f.id !in excluded && f.year in years && f.searchableTitle.contains(search) &&
                (genres.isEmpty() || lib.index.genres.getValue(f.id).any { it in genres })
        }
    }
    var showRated by rememberSaveable { mutableStateOf(false) }
    var showRating by rememberSaveable { mutableStateOf(false) }
    val film = lib.film(selected)
    val listState = rememberSaveableStateHolder()
    if (research && BuildConfig.DEBUG) { ResearchScreen(lib) { research = false }; return }
    if (firstRatings) { FirstRatings(lib, { firstRatings = false }, rate); return }
    fun openGenre(key: String, years: IntRange?) {
        filmPath.forEach { detailState.removeState(it) }
        filmPath = intArrayOf()
        query = ""; genres = arrayListOf(key); hideRated = false
        from = years?.first?.toString().orEmpty(); to = years?.last?.toString().orEmpty()
        listState.removeState(Section.Catalog.name)
        section = Section.Catalog
    }
    BackHandler(enabled = !showRating && !filtering && explanation == 0 && !confirming && (film != null || section != Section.Home)) {
        if (film != null) leaveFilm() else section = Section.Home
    }
    Scaffold(bottomBar = {
        if (film == null) SectionBar(section) { section = it }
    }) { padding ->
        val body = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)
        if (film != null) {
            detailState.SaveableStateProvider(film.id) {
                val related = remember(lib.index, film.id) { lib.index.related(film) }
                FilmDetail(Modifier.fillMaxSize().padding(padding), film, film.id in saved, ratings[film.id],
                    ::leaveFilm, { toggle(film.id) }, { showRating = true },
                    if (ranking?.picks?.any { it.film.id == film.id } == true) ({ explanation = film.id }) else null,
                    if (film.id in lib.index.byId) ({ key -> openGenre(key, null) }) else null) {
                    if (related.isNotEmpty()) FilmShelf(
                        if (lib.index.neighbors[film.id].isNullOrEmpty()) "В тех же жанрах" else "Похожие фильмы",
                        related, saved, ratings, ::openFilm)
                }
            }
        } else listState.SaveableStateProvider(section.name) {
            val picks = ranking?.picks.orEmpty()
            BoxWithConstraints(body) {
                val tileWidth = 136.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val columns = ((maxWidth + 12.dp) / (tileWidth + 12.dp)).toInt().coerceIn(1, 4)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.kadr), null, Modifier.size(32.dp), tint = Color.Unspecified)
                            Text("Кадр", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (section == Section.Home) {
                                Text(if (lib.catalogRatings.isEmpty()) "ПОДБОРКА НА СЕГОДНЯ" else "ПОДБОРКА ДЛЯ ВАС",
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
                                    FeaturedFilm(first.film, first.film.id in saved, first.reason,
                                        why = { explanation = first.film.id }, toggle = { toggle(first.film.id) },
                                        open = { openFilm(first.film.id) })
                                }
                                if (lib.catalogRatings.isEmpty()) item {
                                    OutlinedButton({ firstRatings = true }, Modifier.fillMaxWidth()) { Text("Оценить знакомые фильмы") }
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
                                            items(picks.drop(1), key = { it.film.id }) { pick ->
                                                val movie = pick.film
                                                PosterTile(movie, Modifier.width(tileWidth.coerceAtMost(220.dp)), movie.id in saved, ratings[movie.id]) { openFilm(movie.id) }
                                            }
                                        }
                                    }
                                }
                            } else if (ranking == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) } else item { Empty("Вы оценили весь каталог.", "Открыть коллекцию") { showRated = true; section = Section.Collection } }
                            shelves.forEach { shelf ->
                                if (shelf.genre in lib.index.byGenre) item(key = shelf.genre) {
                                    val selection = remember(lib.index, shelf) { lib.index.shelfFilms(shelf) }
                                    if (selection.isNotEmpty()) FilmShelf(shelf.title, selection, saved, ratings, ::openFilm) {
                                        openGenre(shelf.genre, shelf.years)
                                    }
                                }
                            }
                        }
                        Section.Catalog -> {
                            item {
                                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                                    shape = RoundedCornerShape(14.dp), label = { Text("Название фильма") },
                                    leadingIcon = { Icon(Icons.Default.Search, null) },
                                    trailingIcon = if (query.isEmpty()) null else ({
                                        IconButton({ query = "" }) { Icon(Icons.Default.Close, "Очистить поиск") }
                                    }))
                            }
                            item {
                                val count = genres.size + listOf(from.isNotEmpty(),to.isNotEmpty(),hideRated).count { it }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton({ filtering = true }) {
                                        Icon(painterResource(R.drawable.nav_settings), null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (count == 0) "Фильтры" else "Фильтры · $count")
                                    }
                                    Text("Найдено: " + catalog.size, Modifier.align(Alignment.CenterVertically),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (catalog.isEmpty()) item { Empty("Фильмы не найдены", "Сбросить поиск и фильтр") {
                                query = ""; genres = arrayListOf(); from = ""; to = ""; hideRated = false
                            } }
                            if (columns == 1) {
                                items(catalog, key = { it.id }) { movie ->
                                    MovieRow(movie, ratings[movie.id], movie.id in saved) { openFilm(movie.id) }
                                }
                            } else items((catalog.size + columns - 1) / columns, key = { catalog[it * columns].id }) { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    repeat(columns) { col ->
                                        val movie = catalog.getOrNull(row * columns + col)
                                        if (movie == null) Spacer(Modifier.weight(1f))
                                        else PosterTile(movie, Modifier.weight(1f), movie.id in saved, ratings[movie.id]) { openFilm(movie.id) }
                                    }
                                }
                            }
                        }
                        Section.Collection -> {
                            item {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(!showRated, { showRated = false }, label = { Text("Посмотреть · " + saved.size) })
                                    FilterChip(showRated, { showRated = true }, label = { Text("Оценки · " + ratings.size) })
                                }
                            }
                            val collection = (if (showRated) ratings.keys else saved).sorted().mapNotNull(lib::film)
                            if (collection.isEmpty()) item { Empty(if (showRated) "Здесь появятся оценённые фильмы." else "Сохраните первый фильм на вечер.", "Перейти в каталог") { section = Section.Catalog } }
                            items(collection, key = { it.id }) { MovieRow(it, ratings[it.id], it.id in saved) { openFilm(it.id) } }
                        }
                        Section.Settings -> {
                            item { Text("Каталог на устройстве", style = MaterialTheme.typography.titleLarge) }
                            item { Text("MovieLens 1M · ${films.size} фильмов") }
                            item { ListItem(headlineContent = { Text("Учитывать мои оценки") }, trailingContent = {
                                Switch(prioritizeGenres,{ model.set("personal",it.toString()) })
                            }) }
                            item { Text("Режим подбора", style = MaterialTheme.typography.titleLarge) }
                            item { Column { Mode.entries.forEach { m ->
                                FilterChip(lib.mode == m, { model.set("mode",m.name) }, label = { Text(m.label) })
                            } } }
                            item { Text("Режим задаёт число кандидатов и глубину поиска похожих фильмов. В автоматическом режиме бюджет зависит от размера истории.") }
                            if (BuildConfig.DEBUG) item { OutlinedButton({ research = true }) { Text("Стенд исследования") } }
                            item { TextButton({ importer.launch(arrayOf("*/*")) }, enabled = !importing) {
                                Text(if (importing) "Обновление…" else "Обновить каталог из файла")
                            } }
                            item { TextButton({ confirming = true }) { Text("Сбросить личные данные") } }
                        }
                    }
                }
            }
        }
    }
    if (filtering) FiltersSheet(available,genres,from,to,hideRated,{ filtering = false }) { g,a,b,h ->
        genres = ArrayList(g); from = a; to = b; hideRated = h; filtering = false
    }
    ranking?.picks?.find { it.film.id == explanation }?.let { pick ->
        Explanation(pick,{ explanation = 0 }) { id -> openFilm(id); explanation = 0 }
    }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Сбросить личные данные?") },
        text = { Text("Оценки и закладки будут удалены. Подбор вернётся в автоматический режим.") },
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
internal fun MovieRow(film: Film, rating: Int?, saved: Boolean, open: () -> Unit) {
    Surface(onClick = open, color = palette.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(film, Modifier.size(64.dp, 80.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(film.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(film.metadata(compact = true), style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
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
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
