package ru.kadr.mobile

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResearchScreen(lib: Library, close: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(Mode.Auto) }
    var method by rememberSaveable { mutableStateOf(Method.Hybrid) }
    var output by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri,"wt")?.bufferedWriter()?.use { it.write(output) } ?: error("Файл недоступен") }
                error = "CSV сохранён"
            } catch (e: java.io.IOException) { error = e.localizedMessage.orEmpty() }
              catch (e: RuntimeException) { if (e is CancellationException) throw e; error = e.localizedMessage.orEmpty() }
        }
    }
    BackHandler { if (result.isNotEmpty()) result = "" else close() }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton({ if (result.isNotEmpty()) result = "" else close() }) { Text("‹  Назад") } }
        item { Text(if (result.isEmpty()) "Стенд исследования" else "Результаты", style = MaterialTheme.typography.headlineMedium) }
        if (result.isEmpty()) {
            item { Text("Фильмов: ${lib.index.catalog.size} · Оценок: ${lib.ratings.size}") }
            item { Text("Один прогрев и пять измерений на текущем профиле. Измеряется ранжирование по индексу в памяти.") }
            item { Text("Метод",style = MaterialTheme.typography.titleMedium) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Method.entries.forEach { m ->
                        FilterChip(method == m, { method = m }, enabled = !running, label = { Text(m.label) })
                    }
                }
            }
            item { Text("Бюджет",style = MaterialTheme.typography.titleMedium) }
            item { Mode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, enabled = !running, label = { Text(m.label) }); Spacer(Modifier.height(4.dp)) } }
            item { Button(enabled = !running, onClick = {
                running = true; error = ""
                scope.launch {
                    try {
                        val runs = withContext(Dispatchers.Default) {
                            val ctx = currentCoroutineContext()
                            rank(lib.index,lib.ratings,true,mode,method) { ctx.ensureActive() }
                            List(5) { rank(lib.index,lib.ratings,true,mode,method) { ctx.ensureActive() } }
                        }
                        val r = runs.first()
                        val ms = runs.map { it.elapsedNs }.sorted()[2] / 1e6
                        val version = if (lib.imported) lib.availableVersion else "demo-v1"
                        output = buildString {
                            appendLine("run,dataset,mode,method,history,C,L,candidates,visits,edges,accumulator_bytes,elapsed_ns,top_ids,rank_version")
                            runs.forEachIndexed { i,v -> appendLine(listOf(i+1,version,mode.name,method.name,v.history,v.limit,v.depth,v.candidates,v.visits,v.edges,v.accumulatorBytes,v.elapsedNs,v.picks.joinToString("|"){it.film.id.toString()},RANKING_VERSION).joinToString(",")) }
                        }
                        result = method.label + " · " + mode.label + "\nМедиана: " + String.format(Locale.getDefault(),"%.3f мс",ms) +
                            "\n\nКандидатов: ${r.candidates} из лимита ${r.limit}\nГлубина соседей: ${r.depth}\nПросмотрено рёбер: ${r.edges}\nОбращений к кандидатам: ${r.visits}\nЧисловые массивы накопления: ${r.accumulatorBytes} байт\n\nПодборка: " + runs.first().picks.joinToString { it.film.title }
                    } finally { running = false }
                }
            }) { Text(if (running) "Идёт измерение…" else "Запустить измерение") } }
        } else {
            item { Text(result) }
            item { Text("Размер массивов рассчитан по их ёмкости. Полная память процесса и качество на отложенных данных измеряются отдельно.") }
            item { Button({ export.launch("kadr-results.csv") }) { Text("Экспорт CSV") } }
        }
        if (error.isNotBlank()) item { Text(error) }
    }
}
