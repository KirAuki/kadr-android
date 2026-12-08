package ru.kadr.mobile

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val REPEATS = 5

/** One raw measurement in the column order of `measurements.csv` from project-plan/05-experiment-protocol.md. */
data class LabRecord(val repeat: Int, val warmup: Boolean, val ranking: Ranking)

data class LabConfig(val method: Method = Method.Hybrid, val mode: Mode = Mode.Auto, val history: Int = 0) {
    /** 0 means the whole available history. */
    fun historyLabel(available: Int) = if (history == 0 || history >= available) "все оценки ($available)"
        else plural(history, "оценка", "оценки", "оценок")
}

enum class LabStatus(val csv: String, val label: String) {
    Running("running", "Выполняется"), Completed("completed", "Завершён"),
    Cancelled("cancelled", "Остановлен · частичные записи"), Failed("failed", "Ошибка")
}

data class LabRun(val id: String, val config: LabConfig, val dataset: String, val history: Int,
                  val records: List<LabRecord> = emptyList(), val status: LabStatus = LabStatus.Running, val error: String = "") {
    val measured get() = records.filter { !it.warmup }
    val medianNs get() = measured.map { it.ranking.elapsedNs }.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
}

data class LabState(val config: LabConfig = LabConfig(), val runs: List<LabRun> = emptyList()) {
    val running get() = runs.lastOrNull()?.status == LabStatus.Running
    val last get() = runs.lastOrNull()
}

internal val environment: String = run {
    val emulator = Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu") || Build.MODEL.contains("sdk_gphone")
    (if (emulator) "Эмулятор" else Build.MODEL) + " · API " + Build.VERSION.SDK_INT
}

/**
 * Screens 11–12. Runs one warm-up and [REPEATS] measurements of the ranking core on a fixed snapshot of the profile.
 * The configuration is locked while a run is active; «Остановить» keeps the finished records marked `cancelled`.
 */
class ResearchModel : ViewModel() {
    private val mutableState = MutableStateFlow(LabState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    fun configure(change: (LabConfig) -> LabConfig) {
        if (!state.value.running) mutableState.update { it.copy(config = change(it.config)) }
    }

    fun start(lib: Library) {
        if (state.value.running) return
        val config = state.value.config
        // Oldest ratings first, as the protocol builds a history prefix by timestamp.
        val ordered = lib.ratingOrder.asReversed().filter { it in lib.catalogRatings }
        val snapshot = ordered.take(if (config.history == 0) ordered.size else config.history).associateWith { lib.catalogRatings.getValue(it) }
        val id = "r" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        mutableState.update { it.copy(runs = it.runs + LabRun(id, config, lib.availableVersion, snapshot.size)) }
        fun finish(status: LabStatus, error: String = "") = mutableState.update { s ->
            s.copy(runs = s.runs.map { if (it.id == id) it.copy(status = status, error = error) else it })
        }
        job = viewModelScope.launch {
            try {
                for (repeat in 0..REPEATS) {
                    val ranking = withContext(Dispatchers.Default) {
                        val ctx = currentCoroutineContext()
                        rank(lib.index, snapshot, true, config.mode, config.method) { ctx.ensureActive() }
                    }
                    mutableState.update { s ->
                        s.copy(runs = s.runs.map { if (it.id == id) it.copy(records = it.records + LabRecord(repeat, repeat == 0, ranking)) else it })
                    }
                }
                finish(LabStatus.Completed)
            } catch (e: CancellationException) {
                finish(LabStatus.Cancelled)
                throw e
            } catch (e: Exception) {
                finish(LabStatus.Failed, e.localizedMessage.orEmpty())
            }
        }
    }

    fun stop() { job?.cancel() }

    /** Raw records of every run; unknown values stay empty rather than zero. */
    fun csv(): String = buildString {
        appendLine("run_id,query_id,repeat,method,dataset,split_id,history_size,budget_id,warmup,cache_state,chosen_c,chosen_l," +
            "elapsed_ns,adaptation_ns,generated_candidates,scored_candidates,visited_edges,operations,working_set_bytes," +
            "status,budget_exceeded,top_ids,rank_version,environment")
        for (run in state.value.runs) for (r in run.records) {
            val k = r.ranking
            appendLine(listOf(run.id, 1, r.repeat, run.config.method.name, run.dataset, "", k.history, run.config.mode.name,
                r.warmup, "warm", k.limit, k.depth, k.elapsedNs, "", k.candidates, k.candidates, k.edges, k.visits + k.edges,
                k.accumulatorBytes, run.status.csv, false, k.picks.joinToString("|") { it.film.id.toString() }, RANKING_VERSION,
                "\"$environment\"").joinToString(","))
        }
    }

    fun manifest(): String {
        val runs = state.value.runs.joinToString(",\n") { r ->
            """    {"run_id": "${r.id}", "method": "${r.config.method.name}", "budget_id": "${r.config.mode.name}", """ +
                """"history_size": ${r.history}, "records": ${r.records.size}, "status": "${r.status.csv}"}"""
        }
        return """{
  "app_version": "${BuildConfig.VERSION_NAME}",
  "build_type": "${if (BuildConfig.DEBUG) "debug" else "release"}",
  "rank_version": "$RANKING_VERSION",
  "dataset": "${state.value.runs.firstOrNull()?.dataset.orEmpty()}",
  "environment": "$environment",
  "device": "${Build.MANUFACTURER} ${Build.MODEL}",
  "sdk": ${Build.VERSION.SDK_INT},
  "repeats": $REPEATS,
  "warmup_runs": 1,
  "runs": [
$runs
  ]
}
"""
    }
}

@Composable
fun ResearchScreen(lib: Library, close: () -> Unit) {
    val model: ResearchModel = viewModel()
    val state by model.state.collectAsState()
    var results by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun saver(produce: () -> String) = { uri: Uri? ->
        if (uri != null) scope.launch {
            notice = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(produce()) } ?: error("Файл недоступен")
                }
                "Файл сохранён"
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e.localizedMessage.orEmpty() }
        }
        Unit
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv"), saver(model::csv))
    val exportManifest = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), saver(model::manifest))
    BackHandler { if (results) results = false else close() }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(ScreenPadding, 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { BackHeader("Служебный раздел") { if (results) results = false else close() } }
        if (!results) labItems(lib, state, model, { results = true })
        else resultItems(state, { exportCsv.launch("kadr-measurements.csv") }, { exportManifest.launch("kadr-manifest.json") }) { results = false }
        if (notice.isNotBlank()) item { Text(notice, color = TextMuted) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.labItems(lib: Library, state: LabState, model: ResearchModel, showResults: () -> Unit) {
    val config = state.config
    val available = lib.catalogRatings.size
    item { Pill("Исследовательская сборка", Lavender) }
    item { ScreenTitle("Один профиль.\nРазные бюджеты.", "Настройка воспроизводимого сравнения.") }
    item {
        Panel {
            Choice("Метод", Method.entries, config.method, { it.label }, !state.running) { m -> model.configure { it.copy(method = m) } }
            Choice("Бюджет", Mode.entries, config.mode, { it.label + budgetHint(it, config, available) }, !state.running) { m ->
                model.configure { it.copy(mode = m) }
            }
            val sizes = listOf(0) + listOf(10, 5, 3, 1).filter { it < available }
            Choice("Доступная история", sizes, config.history.takeIf { it in sizes } ?: 0, { config.copy(history = it).historyLabel(available) },
                !state.running) { h -> model.configure { it.copy(history = h) } }
        }
    }
    item {
        Panel {
            InfoRow("Пакет исследования", lib.availableVersion)
            InfoRow("Среда", environment)
            InfoRow("Фильмов в индексе", lib.index.catalog.size.toString())
            InfoRow("Сырые измерения", state.runs.sumOf { it.records.size }.takeIf { it > 0 }?.let { "Записей: $it" } ?: "Нет данных")
        }
    }
    val last = state.last
    item {
        val status = when {
            last == null -> if (available == 0) "Готов к запуску. Оценок нет: ядро вернёт популярную подборку." else "Готов к запуску."
            last.status == LabStatus.Running -> "Выполняется: ${last.records.size} из ${REPEATS + 1} (с прогревом)"
            last.status == LabStatus.Failed -> "Ошибка: " + last.error
            else -> last.status.label
        }
        Text(status, color = if (last?.status == LabStatus.Failed) Danger else TextMuted)
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryButton("Запустить", { model.start(lib) }, Modifier.weight(1f), enabled = !state.running)
            SecondaryButton("Остановить", model::stop, Modifier.weight(1f), enabled = state.running)
        }
    }
    item { TextButton(showResults, Modifier.fillMaxWidth(), enabled = state.runs.isNotEmpty()) { Text("Результаты →") } }
}

private fun budgetHint(mode: Mode, config: LabConfig, available: Int): String {
    val history = if (config.history == 0) available else minOf(config.history, available)
    return when (mode) {
        Mode.Economy -> " · C 100, L 10"
        Mode.Full -> " · C 1000, L 32"
        Mode.Auto -> if (history < 5) " · C 100, L 10" else " · C 300, L 20"
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.resultItems(state: LabState, csv: () -> Unit, manifest: () -> Unit, back: () -> Unit) {
    val run = state.last
    item { ScreenTitle("Результаты", if (run == null) "Здесь появятся данные реального запуска." else "Запуск ${run.id}") }
    item { Pill(run?.status?.label ?: "Эксперимент ещё не выполнен", Lavender) }
    if (run != null) item {
        Text("${run.config.method.label} · ${run.config.mode.label} · история ${run.history} · ${run.dataset}",
            style = MaterialTheme.typography.bodyMedium, color = TextMuted)
    }
    val record = run?.measured?.lastOrNull()?.ranking
    item {
        val median = run?.medianNs
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Metric(median?.let { String.format(Locale.ROOT, "%.3f", it / 1e6) }, "Время расчёта",
                    if (run == null) "мс" else "мс, медиана из ${run.measured.size}", Modifier.weight(1f))
                Metric(record?.accumulatorBytes?.toString(), "Рабочий набор", "байт, массивы ядра", Modifier.weight(1f))
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Metric(record?.edges?.toString(), "Просмотрено рёбер", "шт.", Modifier.weight(1f))
                Metric(null, "NDCG@10", "по test, считается на ноутбуке", Modifier.weight(1f))
            }
        }
    }
    if (state.runs.isNotEmpty()) {
        item { Text("Сравнение запусков", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item {
            Panel {
                Row { listOf("Метод · бюджет", "мс", "рёбра", "C").forEachIndexed { i, h -> TableCell(h, i, header = true) } }
                state.runs.asReversed().forEach { r ->
                    HorizontalDivider(color = LineColor)
                    Row {
                        TableCell("${r.config.method.label} · ${r.config.mode.label}, h=${r.history}" +
                            if (r.status == LabStatus.Completed) "" else " (${r.status.csv})", 0)
                        TableCell(r.medianNs?.let { String.format(Locale.ROOT, "%.2f", it / 1e6) } ?: "нет данных", 1)
                        TableCell(r.measured.lastOrNull()?.ranking?.edges?.toString() ?: "—", 2)
                        TableCell(r.measured.lastOrNull()?.ranking?.limit?.toString() ?: "—", 3)
                    }
                }
            }
        }
    }
    item {
        Panel {
            Text("Время зависит от устройства или эмулятора ($environment) и не переносится на другие телефоны. " +
                "Число рёбер, кандидатов и размер массивов — алгоритмические счётчики. Метрики качества требуют отложенных оценок и считаются скриптом research/evaluate.py.",
                style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
    item {
        val hasData = state.runs.any { it.records.isNotEmpty() }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(if (hasData) "Экспорт CSV" else "Экспорт CSV · нет данных", csv, Modifier.fillMaxWidth(), enabled = hasData)
            SecondaryButton("Экспорт manifest", manifest, Modifier.fillMaxWidth(), enabled = hasData)
            TextButton(back, Modifier.fillMaxWidth()) { Text("Вернуться к настройке") }
        }
    }
}

@Composable
private fun Metric(value: String?, label: String, unit: String, modifier: Modifier) {
    Panel(modifier.fillMaxHeight()) {
        Text(value ?: "—", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(if (value == null && label == "NDCG@10") "нет данных · $unit" else unit, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

@Composable
private fun RowScope.TableCell(text: String, column: Int, header: Boolean = false) {
    Text(text, Modifier.weight(if (column == 0) 2.2f else 1f).padding(vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = if (header) TextMuted else TextMain,
        textAlign = if (column == 0) TextAlign.Start else TextAlign.End)
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}

/** Labelled drop-down built on DropdownMenu, so it does not depend on the experimental exposed menu API. */
@Composable
private fun <T> Choice(label: String, options: List<T>, selected: T, text: (T) -> String, enabled: Boolean, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = TextMuted)
        Box {
            Surface(onClick = { open = true }, enabled = enabled, shape = RoundedCornerShape(12.dp), color = RaisedColor,
                modifier = Modifier.fillMaxWidth().border(1.dp, LineColor, RoundedCornerShape(12.dp))) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text(selected), Modifier.weight(1f), color = if (enabled) TextMain else TextMuted)
                    Icon(Icons.Default.ArrowDropDown, null)
                }
            }
            DropdownMenu(open, { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem({ Text(text(option)) }, { choose(option); open = false })
                }
            }
        }
    }
}
