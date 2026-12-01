package ru.kadr.mobile

import android.content.Context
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
        val prefs = getSharedPreferences("collection", Context.MODE_PRIVATE)
        val saved = mutableStateListOf<Int>()
        val ratings = mutableStateMapOf<Int, Int>()
        films.forEach { film ->
            if (prefs.getBoolean("saved_" + film.id, false)) saved.add(film.id)
            prefs.getInt("rating_" + film.id, 0).takeIf { it in 1..5 }?.let { ratings[film.id] = it }
        }
        setContent {
            MaterialTheme(colorScheme = palette) {
                var prioritizeGenres by remember { mutableStateOf(prefs.getBoolean("prioritize_genres", true)) }
                Kadr(saved, ratings, prioritizeGenres, { enabled ->
                    prioritizeGenres = enabled
                    prefs.edit().putBoolean("prioritize_genres", enabled).apply()
                }, toggle = { id ->
                    if (!saved.remove(id)) saved.add(id)
                    prefs.edit().putBoolean("saved_" + id, id in saved).apply()
                }, rate = { id, score ->
                    if (score == 0) ratings.remove(id) else ratings[id] = score
                    prefs.edit().putInt("rating_" + id, score).apply()
                })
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
private fun Kadr(saved: List<Int>, ratings: Map<Int, Int>, prioritizeGenres: Boolean, setPrioritizeGenres: (Boolean) -> Unit, toggle: (Int) -> Unit, rate: (Int, Int) -> Unit) {
    var section by rememberSaveable { mutableStateOf(Section.Home) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("Все") }
    var showRated by rememberSaveable { mutableStateOf(false) }
    var showRating by rememberSaveable { mutableStateOf(false) }
    val film = films.find { it.id == selected }
    val listState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    BackHandler(enabled = !showRating && (film != null || section != Section.Home)) {
        if (film != null) selected = 0 else section = Section.Home
    }
    Scaffold(bottomBar = {
        if (film == null) SectionBar(section) { section = it }
    }) { padding ->
        val body = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)
        if (film != null) {
            FilmDetail(body, film, film.id in saved, ratings[film.id], { selected = 0 },
                { toggle(film.id) }, { showRating = true })
        } else listState.SaveableStateProvider(section.name) {
            val favorites = films.filter { (ratings[it.id] ?: 0) >= 4 }.map { it.genre }.toSet()
            val picks = films.filter { it.id !in ratings }.sortedByDescending { prioritizeGenres && it.genre in favorites }
            val catalog = films.filter { it.title.contains(query.trim(), ignoreCase = true) && (genre == "Все" || genre == it.genre) }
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
                                    if (prioritizeGenres && first.genre in favorites) "Вы высоко оценили фильм этого жанра." else "Один из фильмов нашего каталога.",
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
                        } else item { Empty("Вы оценили весь каталог.", "Открыть коллекцию") { showRated = true; section = Section.Collection } }
                    }
                    Section.Catalog -> {
                        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Название фильма") }, leadingIcon = { Icon(Icons.Default.Search, null) }) }
                        item {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                (listOf("Все") + films.map { it.genre }.distinct()).forEach {
                                    FilterChip(genre == it, { genre = it }, label = { Text(it) })
                                }
                            }
                        }
                        if (catalog.isEmpty()) item { Empty("Фильмы не найдены", "Сбросить поиск и фильтр") { query = ""; genre = "Все" } }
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
                        item { Text("О приложении", style = MaterialTheme.typography.titleLarge) }
                        item { Text("Учебный каталог из восьми вымышленных фильмов. Оценки и список «Посмотреть» хранятся на этом устройстве.") }
                        item {
                            ListItem(headlineContent = { Text("Учитывать любимые жанры") },
                                trailingContent = { Switch(checked = prioritizeGenres, onCheckedChange = setPrioritizeGenres) })
                        }
                        item { Text("При включённой настройке выше показываются фильмы тех жанров, которым вы поставили 4 или 5 звёзд. Уже оценённые фильмы доступны в коллекции.") }
                    }
                }
            }
        }
    }
    if (showRating && film != null) {
        RatingSheet(film.title, ratings[film.id], { showRating = false }) {
            rate(film.id, it)
            showRating = false
        }
    }
}

@Composable
private fun FilmDetail(modifier: Modifier, film: Film, saved: Boolean, rating: Int?, back: () -> Unit, toggle: () -> Unit, rate: () -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = back) { Text("‹  Назад") }
        Poster(film, Modifier.fillMaxWidth().height(240.dp), large = true)
        Text(film.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(film.genre + "  ·  " + film.year, color = lime)
        Text(film.summary, style = MaterialTheme.typography.bodyLarge)
        Button(onClick = toggle, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "✓  В списке · убрать" else "Добавить в «Посмотреть»") }
        OutlinedButton(onClick = rate, modifier = Modifier.fillMaxWidth()) { Text(rating?.let { "Ваша оценка: $it из 5" } ?: "Оценить фильм") }
    }
}

@Composable
private fun MovieRow(film: Film, rating: Int?, saved: Boolean, open: () -> Unit) {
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
private fun RatingSheet(title: String, current: Int?, dismiss: () -> Unit, commit: (Int) -> Unit) {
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
