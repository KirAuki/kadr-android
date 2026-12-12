package ru.kadr.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import java.time.LocalTime

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            KadrTheme {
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
                            Brand()
                            CircularProgressIndicator()
                            Text("Подготавливаем каталог фильмов", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                        } else Column(
                            Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Не удалось открыть каталог", style = MaterialTheme.typography.titleLarge)
                            Text(message, color = TextMuted)
                            PrimaryButton("Повторить подготовку", { model.message.value = ""; model.load() })
                        }
                    } else key(lib.availableVersion) { Kadr(lib, model, intent.getIntExtra(REMINDER_FILM, 0)) { firstContent = true } }
                    if (lib != null && message.isNotEmpty()) AlertDialog(onDismissRequest = { model.message.value = "" },
                        text = { Text(message) }, confirmButton = { TextButton({ model.message.value = "" }) { Text("Закрыть") } })
                }
            }
        }
    }
}

private fun endTime(minute: Int): LocalTime? = if (minute < 0) null else LocalTime.of(minute / 60, minute % 60)

private enum class Section(val label: String, @DrawableRes val icon: Int) {
    Home("Для вас", R.drawable.nav_home), Catalog("Каталог", R.drawable.nav_catalog),
    Collection("Коллекция", R.drawable.bookmark), Settings("Настройки", R.drawable.nav_settings)
}

/**
 * iOS tab bar: full width on the surface colour, a hairline on top. Opaque: without iOS's blur a see-through bar
 * shows the text under it as a ghost. The chosen tab is in the accent
 * and its label bold, so it differs by more than hue. If the labels do not fit four in a row (large font), two rows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionBar(current: Section, onSelect: (Section) -> Unit) {
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp)
    val measurer = rememberTextMeasurer()
    val pixel = with(LocalDensity.current) { 1.toDp() }
    Column(Modifier.fillMaxWidth().background(SurfaceColor)) {
        Box(Modifier.fillMaxWidth().height(pixel).background(DividerColor))
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.xs).selectableGroup()) {
            val available = with(LocalDensity.current) { (maxWidth / 4).roundToPx() }
            val bold = labelStyle.copy(fontWeight = FontWeight.Bold)
            val columns = if (Section.entries.all { measurer.measure(it.label, bold).size.width <= available }) 4 else 2
            FlowRow(maxItemsInEachRow = columns) {
                Section.entries.forEach { item ->
                    val selected = item == current
                    val color = if (selected) Accent else TextMuted
                    Column(
                        Modifier.weight(1f).selectable(selected, role = Role.Tab, onClick = { onSelect(item) })
                            .heightIn(min = 56.dp).padding(top = 7.dp, bottom = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                    ) {
                        Icon(painterResource(item.icon), null, Modifier.size(24.dp), tint = color)
                        Text(item.label, color = color, style = if (selected) bold else labelStyle)
                    }
                }
            }
        }
    }
}

/** Navigation host: four sections, the film stack, onboarding, the research pages and the bottom sheets. */
@Composable
private fun Kadr(lib: Library, model: LibraryModel, initialFilm: Int, onReady: () -> Unit) {
    val recommendations by model.recommendations.collectAsState()
    val importing by model.importing.collectAsState()
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::import) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var section by rememberSaveable { mutableStateOf(Section.Home) }
    var onboarding by rememberSaveable { mutableStateOf(false) }
    var introDismissed by rememberSaveable { mutableStateOf(false) }
    var research by rememberSaveable { mutableStateOf(false) }
    var filmPath by rememberSaveable { mutableStateOf(if (initialFilm > 0 && lib.film(initialFilm) != null) intArrayOf(initialFilm) else intArrayOf()) }
    var intentChecked by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(stateSaver = CatalogFilter.saver) { mutableStateOf(CatalogFilter()) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var explanation by rememberSaveable { mutableIntStateOf(0) }
    var ratingFor by rememberSaveable { mutableIntStateOf(0) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var storageInfo by rememberSaveable { mutableStateOf(false) }
    var collectionTab by rememberSaveable { mutableStateOf(CollectionTab.Saved) }
    var allPicks by rememberSaveable { mutableStateOf(false) }
    var timeLimit by rememberSaveable { mutableIntStateOf(0) }
    var endMinute by rememberSaveable { mutableIntStateOf(-1) }    // the user's own end time, minute of the day
    var pickingEnd by rememberSaveable { mutableStateOf(false) }
    var personFor by rememberSaveable { mutableStateOf("") }
    var hiddenList by rememberSaveable { mutableStateOf(false) }
    var demoAsked by rememberSaveable { mutableStateOf(false) }
    val detailState = rememberSaveableStateHolder()
    val listState = rememberSaveableStateHolder()

    val selected = filmPath.lastOrNull() ?: 0
    val film = lib.film(selected)
    fun openFilm(id: Int) { if (id != selected) filmPath += id }
    fun leaveFilm() {
        filmPath = filmPath.copyOf((filmPath.size - 1).coerceAtLeast(0))
        if (selected !in filmPath) detailState.removeState(selected)
    }
    fun openGenre(key: String, years: IntRange?) {
        filmPath.forEach { detailState.removeState(it) }
        filmPath = intArrayOf()
        query = ""
        filter = CatalogFilter(listOf(key), years?.first?.toString().orEmpty(), years?.last?.toString().orEmpty())
        listState.removeState(Section.Catalog.name)
        allPicks = false
        personFor = ""
        section = Section.Catalog
    }
    fun showCollection(tab: CollectionTab) { collectionTab = tab; allPicks = false; section = Section.Collection }
    fun hide(item: Film) {
        model.hide(item.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar("«${item.title}» скрыт из подборки", "Отменить", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) model.unhide(item.id)
        }
    }
    fun unsave(item: Film) {
        val savedAt = lib.savedAt[item.id] ?: 0L
        model.toggle(item.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar("«${item.title}» убран из списка", "Отменить", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) model.restoreSaved(item.id, savedAt)
        }
    }
    fun finishIntro() { if (!lib.introDone) { introDismissed = true; model.finishIntro() } }

    if (!intentChecked) SideEffect {
        intentChecked = true
        if (initialFilm > 0 && lib.film(initialFilm) == null) {
            model.message.value = "Фильм из напоминания не найден в каталоге. Открыт каталог."
            section = Section.Catalog
        }
    }
    val pickedIds = recommendations.ranking?.picks
    if (pickedIds != null || selected != 0) SideEffect(onReady)

    if (research && BuildConfig.DEBUG) { ResearchScreen(lib) { research = false }; return }
    if (onboarding) {
        FirstRatings(lib, back = { onboarding = false },
            done = { onboarding = false; finishIntro(); section = Section.Home }, save = model::saveRating)
        return
    }
    if (!lib.introDone && !introDismissed && film == null) {
        SideEffect(onReady)
        WelcomeScreen(lib, pickFilms = { onboarding = true }, browse = { finishIntro(); section = Section.Catalog })
        return
    }

    val anySheet = ratingFor != 0 || filtering || explanation != 0 || confirming || storageInfo || personFor.isNotEmpty() || hiddenList ||
        demoAsked
    BackHandler(enabled = !anySheet && (film != null || section != Section.Home)) {
        if (film != null) leaveFilm() else section = Section.Home
    }
    val ranking = recommendations.ranking
    fun pickOf(id: Int) = ranking?.picks?.find { it.film.id == id } ?: recommendations.discoveries.find { it.film.id == id }
    fun reasonOf(pick: Pick) = shortReason(pick) { lib.film(it)?.title }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, bottomBar = { if (film == null) SectionBar(section) { allPicks = false; section = it } }) { padding ->
        if (film != null) {
            detailState.SaveableStateProvider(film.id) {
                val related = remember(lib.index, film.id) { lib.index.related(film) }
                val alike = remember(lib.index, film.id) { lib.index.alike(film) }
                val plot by produceState<Plot?>(null, film.id) { value = model.plot(film.id) }
                val pick = pickOf(film.id)
                FilmDetail(Modifier.fillMaxSize().padding(padding), film, film.id in lib.saved, lib.ratings[film.id],
                    ::leaveFilm, { model.toggle(film.id) }, { ratingFor = film.id },
                    pick?.let(::reasonOf), { explanation = film.id },
                    if (film.id in lib.index.byId) ({ key -> openGenre(key, null) }) else null,
                    plot, lib.favoriteIds, { personFor = it.id }) {
                    if (alike.isNotEmpty()) Shelf("Похожие по сюжету и людям", alike, ::openFilm, ratings = lib.ratings, saved = lib.saved)
                    if (related.isNotEmpty()) Shelf(
                        if (lib.index.neighbors[film.id].isNullOrEmpty()) "В тех же жанрах" else "Похожие по оценкам зрителей",
                        related, ::openFilm, ratings = lib.ratings, saved = lib.saved)
                }
            }
        } else if (allPicks) {
            AllPicksScreen(Modifier.fillMaxSize().padding(padding), lib, recommendations,
                PickActions(::openFilm, model::toggle, { explanation = it }, ::hide, model::showMore, model::refreshRecommendations)) {
                allPicks = false
            }
        } else if (section == Section.Collection) {
            CollectionScreen(Modifier.fillMaxSize().padding(padding), lib, collectionTab, { collectionTab = it }, CollectionActions(
                open = ::openFilm, unsave = ::unsave, editRating = { ratingFor = it }, findFilm = { section = Section.Catalog },
                rateFirst = { onboarding = true }, openPerson = { personFor = it },
                removePerson = { model.toggleFavorite(Credit(it.id, it.name, ru.kadr.mobile.Role.Actor)) }))
        } else listState.SaveableStateProvider(section.name) {
            // The catalogue pads its own items: its shelves and genre row scroll to the screen edges, and its inset
            // grouped list must not have gaps between rows.
            val catalog = section == Section.Catalog
            if (catalog) LaunchedEffect(lib.index) { model.prepareSearch(lib.index) }
            Box(Modifier.fillMaxSize().padding(padding).padding(horizontal = if (catalog) 0.dp else ScreenPadding)) {
                val results = remember(lib.index, query, filter, lib.ratings.keys) {
                    filterCatalog(lib.index, query, filter, lib.ratings.keys)
                }
                // Plots are searched once typing pauses; the previous matches stay until then.
                val plotIds by produceState(emptyList<Int>(), query) {
                    val text = query.trim()
                    if (text.length < PLOT_QUERY_MIN) { value = emptyList(); return@produceState }
                    kotlinx.coroutines.delay(300)
                    value = model.plotMatches(text)
                }
                val plotResults = remember(lib.index, plotIds, filter, lib.ratings.keys, results) {
                    filterPlotMatches(lib.index, plotIds, filter, lib.ratings.keys, results)
                }
                val now = currentMinute()
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (catalog) 0.dp else 14.dp)) {
                    when (section) {
                        Section.Home -> homeItems(lib, recommendations, timeLimit, endTime(endMinute), now, HomeActions(
                            open = ::openFilm, toggle = model::toggle, why = { explanation = it },
                            rateFirst = { onboarding = true }, showRatings = { showCollection(CollectionTab.Rated) },
                            catalog = { section = Section.Catalog }, retry = model::refreshRecommendations,
                            allPicks = { allPicks = true }, hide = ::hide, more = model::showMore, setLimit = { timeLimit = it },
                            pickEnd = { pickingEnd = true }))
                        Section.Catalog -> catalogItems(lib, query, { query = it }, filter, { filter = it }, results,
                            { filtering = true }, ::openFilm, plotResults) {
                            browseItems(lib, recommendations, BrowseActions(::openFilm, { openGenre(it, null) },
                                { openGenre(it.genre, it.years) }))
                        }
                        Section.Collection -> Unit    // drawn above: its lists sit side by side in a pager
                        Section.Settings -> settingsItems(lib, importing, SettingsActions(
                            mode = { model.set("mode", it.name) }, storageInfo = { storageInfo = true }, reset = { confirming = true },
                            research = { research = true }, personal = { model.set("personal", it.toString()) },
                            import = { importer.launch(arrayOf("*/*")) }, hidden = { hiddenList = true }, demo = { demoAsked = true }))
                    }
                }
            }
        }
    }

    if (filtering) {
        val available = remember(lib.index) { filterGenres(lib.index) }
        FiltersSheet(available, filter, { filtering = false }) { filter = it; filtering = false }
    }
    pickOf(explanation)?.let { pick ->
        val basis = pick.source?.let(lib::film)
        Explanation(pick, basis, basis?.let { lib.ratings[it.id] }, { explanation = 0 }) { id -> explanation = 0; openFilm(id) }
    }
    if (personFor.isNotEmpty()) {
        val person = remember(lib.index, personFor) {
            lib.index.credit(personFor) ?: lib.favorites.find { it.id == personFor }?.let { Credit(it.id, it.name, ru.kadr.mobile.Role.Actor) }
        }
        if (person == null) SideEffect { personFor = "" }
        else PersonSheet(person, lib, { model.toggleFavorite(person) }, { id -> personFor = ""; openFilm(id) }) { personFor = "" }
    }
    if (hiddenList) HiddenSheet(lib, model::unhide) { hiddenList = false }
    if (pickingEnd) EndTimeDialog(endTime(endMinute) ?: suggestedEnd(LocalTime.now()), confirm = {
        endMinute = it.hour * 60 + it.minute
        timeLimit = CUSTOM_LIMIT
        pickingEnd = false
    }) { pickingEnd = false }
    lib.film(ratingFor)?.let { target ->
        RatingSheet(target, lib.ratings[target.id], { ratingFor = 0 }) { model.saveRating(target.id, it) }
    }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Сбросить оценки и коллекцию?") },
        text = { Text("Оценки, список «Посмотреть» и напоминания будут удалены. Каталог фильмов останется, подбор вернётся в автоматический режим.") },
        confirmButton = { TextButton({ model.reset(); confirming = false }) { Text("Сбросить", color = Danger) } },
        dismissButton = { TextButton({ confirming = false }) { Text("Отмена") } })
    if (demoAsked) AlertDialog(onDismissRequest = { demoAsked = false }, title = { Text("Демо-профиль") },
        text = { Text("${plural(DemoProfile.ratings.size, "оценка", "оценки", "оценок")}, ${filmCount(DemoProfile.saved.size)} " +
            "в «Посмотреть» и ${DemoProfile.favoriteDirectorsOf.size} любимых режиссёра. Текущие оценки и коллекция будут заменены.") },
        confirmButton = { TextButton({ model.fillDemo(); demoAsked = false; collectionTab = CollectionTab.Saved }) { Text("Заполнить") } },
        dismissButton = { TextButton({ demoAsked = false }) { Text("Отмена") } })
    if (storageInfo) AlertDialog(onDismissRequest = { storageInfo = false }, title = { Text("Данные на устройстве") },
        text = { Text("Оценки, список «Посмотреть» и настройки хранятся только в памяти телефона. " +
            "Приложение работает без интернета и никуда их не отправляет. Подборка рассчитывается на устройстве.") },
        confirmButton = { TextButton({ storageInfo = false }) { Text("Понятно") } })
}
