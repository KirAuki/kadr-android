package ru.kadr.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun FirstRatings(lib: Library, close: () -> Unit, rate: (Int, Int) -> Unit) {
    val starters = remember(lib.index) {
        val highlights = listOf(1, 2571, 318, 2, 858, 1270, 480, 356, 2019, 904, 260, 296, 50, 3114, 589, 1097)
            .mapNotNull { lib.index.byId[IMPORT_OFFSET + it] }
        (highlights + lib.index.popular.take(16)).distinctBy { it.id }.take(16)
    }
    var editing by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(editing == 0, onBack = close)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(20.dp)) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { TextButton(close) { Text("‹  Назад") } }
                item { Text("Что вы уже смотрели?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
                item { Text("Оценено: " + lib.catalogRatings.size) }
                items(starters, key = { it.id }) { f ->
                    MovieRow(f,lib.ratings[f.id],f.id in lib.saved) { editing = f.id }
                }
            }
            Button(close, Modifier.fillMaxWidth()) { Text(if (lib.catalogRatings.isEmpty()) "Вернуться к подборке" else "Готово, показать подборку") }
        }
        lib.index.byId[editing]?.let { f -> RatingSheet(f.title,lib.ratings[f.id],{ editing = 0 }) { rate(f.id,it); editing = 0 } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FiltersSheet(available: List<String>, genres: List<String>, from: String, to: String, hide: Boolean,
                 close: () -> Unit, apply: (List<String>, String, String, Boolean) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(ArrayList(genres)) }
    var start by rememberSaveable { mutableStateOf(from) }
    var end by rememberSaveable { mutableStateOf(to) }
    var hidden by rememberSaveable { mutableStateOf(hide) }
    val valid = listOf(start,end).all { it.isEmpty() || it.length == 4 } &&
        (start.toIntOrNull() ?: 0) <= (end.toIntOrNull() ?: 9999)
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Фильтры", style = MaterialTheme.typography.headlineSmall)
            Text("Жанры", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                available.forEach { g -> FilterChip(g in chosen, { chosen = ArrayList(if (g in chosen) chosen - g else chosen + g) },
                    label = { Text(genreLabel(g)) }) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < 220.dp * LocalDensity.current.fontScale
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    maxItemsInEachRow = if (stacked) 1 else 2) {
                    OutlinedTextField(start, { start = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f),
                        singleLine = true,label = { Text("Год от") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(end, { end = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f),
                        singleLine = true,label = { Text("Год до") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            }
            if (!valid) Text("Укажите годы из четырёх цифр, от меньшего к большему.", color = MaterialTheme.colorScheme.error)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Скрыть оценённые",Modifier.weight(1f))
                Switch(hidden,{ hidden = it })
            }
            Button({ apply(chosen,start,end,hidden) }, Modifier.fillMaxWidth(), enabled = valid) { Text("Показать фильмы") }
            TextButton({ chosen = arrayListOf(); start = ""; end = ""; hidden = false }) { Text("Сбросить условия") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Explanation(pick: Pick, close: () -> Unit, open: (Int) -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Почему этот фильм?", style = MaterialTheme.typography.headlineSmall)
            Text(pick.film.title, style = MaterialTheme.typography.titleLarge)
            Text(pick.reason)
            pick.source?.let { TextButton({ open(it) }) { Text("Открыть фильм-основание") } }
            Button(close,Modifier.fillMaxWidth()) { Text("Понятно") }
        }
    }
}
