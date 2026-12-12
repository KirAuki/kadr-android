package ru.kadr.mobile

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.concurrent.Executors

private val legacyFilms = films.associateBy { it.id }

/**
 * Immutable snapshot of the catalogue and the local profile.
 * [ratingOrder] and [savedOrder] list film IDs with the most recently changed first.
 * [introDone] is true once the welcome screen was passed or the profile already holds data.
 */
data class Library(val index: FilmIndex, val saved: Set<Int>, val ratings: Map<Int, Double>,
                   val personal: Boolean, val mode: Mode, val availableVersion: String,
                   val ratingOrder: List<Int> = emptyList(), val savedOrder: List<Int> = emptyList(),
                   val savedAt: Map<Int, Long> = emptyMap(), val introDone: Boolean = true,
                   val hiddenOrder: List<Int> = emptyList(), val favorites: List<FavoritePerson> = emptyList()) {
    val catalogRatings = ratings.filterKeys(index.byId::containsKey)
    val hidden = hiddenOrder.toSet()
    val favoriteIds = favorites.mapTo(HashSet()) { it.id }
    /**
     * Input of the ranking: ratings, plus «Не интересно» marks of unrated films counted as a rating of 2,
     * a mild negative signal that also keeps the film out of the selection.
     */
    val rankingHistory: Map<Int, Double> = catalogRatings + hiddenOrder.filter { it in index.byId && it !in ratings }.associateWith { 2.0 }
    fun film(id: Int): Film? = index.byId[id] ?: legacyFilms[id]
}

/**
 * Home screen state: the last finished ranking stays visible while a newer one is computed. [discoveries] is the
 * «Открытия» shelf: films outside the head of the catalogue that the profile recommends, minus the first page.
 */
data class Recommendations(val ranking: Ranking? = null, val computing: Boolean = true, val failed: Boolean = false,
                           val discoveries: List<Pick> = emptyList())

private data class RankingInput(val index: FilmIndex, val ratings: Map<Int, Double>, val personal: Boolean, val mode: Mode,
                                val favorites: Set<String>)

class LibraryModel(app: Application, private val db: CatalogDatabase, private val prefs: android.content.SharedPreferences,
                   private val clock: () -> Long = System::currentTimeMillis) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, CatalogDatabase.open(app), app.getSharedPreferences("collection", 0))
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val dao = db.catalog()
    private val mutableLibrary = MutableStateFlow<Library?>(null)
    val library = mutableLibrary.asStateFlow()
    val message = MutableStateFlow("")
    val importing = MutableStateFlow(false)
    private var currentIndex: FilmIndex? = null
    /**
     * Version of the bundled catalogue. The parsed asset (FilmContent) is read on the worker thread when an index is
     * built and dropped afterwards: the index keeps what it needs, and the rest of the package would stay in the heap
     * for the life of the process. Declared before init: load() runs on the worker right away.
     */
    @Volatile private var bundledVersion: String? = null
    private fun readBundle(): FilmContent = bundledContent(getApplication<Application>().assets).also { bundledVersion = it.version }
    private val bundleVersion: String get() = bundledVersion ?: readBundle().version
    private val retry = MutableStateFlow(0)
    /** Pages of the selection requested by the list; profile changes keep the depth so the list does not jump. */
    private val pages = MutableStateFlow(1)
    private val mutableRecommendations = MutableStateFlow(Recommendations())
    val recommendations = mutableRecommendations.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            mutableLibrary.filterNotNull()
                .map { RankingInput(it.index, it.rankingHistory, it.personal, it.mode, it.favoriteIds) }
                .distinctUntilChanged()
                .combine(retry) { input, _ -> input }
                .combine(pages) { input, count -> input to count }
                // collectLatest cancels a running ranking as soon as the profile changes again.
                .collectLatest { (input, count) -> recommend(input, count * PAGE_SIZE) }
        }
    }

    private suspend fun recommend(input: RankingInput, count: Int) {
        mutableRecommendations.update { it.copy(computing = true, failed = false) }
        try {
            val (ranking, discoveries) = withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                val checkpoint = { job.ensureActive() }
                val ranking = rank(input.index, input.ratings, input.personal, input.mode, count = count,
                    favorites = input.favorites, checkpoint = checkpoint)
                ranking to discoveries(input, ranking, checkpoint)
            }
            mutableRecommendations.value = Recommendations(ranking, computing = false, discoveries = discoveries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableRecommendations.update { it.copy(computing = false, failed = true) }
        }
    }

    /**
     * Up to a page of discoveries that the first page of [ranking] does not already show (research/evaluate32.py
     * main+shelf@full). The scan always goes 32 edges deep: most near neighbours of a liked film are in the head.
     */
    private fun discoveries(input: RankingInput, ranking: Ranking, checkpoint: () -> Unit): List<Pick> {
        if (!input.personal) return emptyList()
        val shown = ranking.picks.take(PAGE_SIZE).mapTo(HashSet()) { it.film.id }
        return rank(input.index, input.ratings, true, Mode.Full, count = 2 * PAGE_SIZE, favorites = input.favorites,
            discovery = true, checkpoint = checkpoint).picks.filter { it.film.id !in shown }.take(PAGE_SIZE)
    }

    private var searchPrepared: FilmIndex? = null

    /**
     * Builds the search text of every film (Film.searchableTitle, searchablePeople) on a background thread when the
     * catalogue opens. Start-up no longer builds it, and without this the first typed letter would build it for 11 198
     * films on the main thread (a 98 ms frame). Called from the main thread; a letter typed before the work ends only
     * builds the films not reached yet.
     */
    fun prepareSearch(index: FilmIndex) {
        if (searchPrepared === index) return
        searchPrepared = index
        viewModelScope.launch(Dispatchers.Default) {
            for (film in index.catalog) { film.searchableTitle; film.searchablePeople }
        }
    }

    /** Recomputes the selection with the current profile, e.g. after a failure. */
    fun refreshRecommendations() { retry.update { it + 1 } }

    /** Asks for one more page unless a calculation is running or the pool is exhausted. */
    fun showMore() {
        val state = recommendations.value
        val ranking = state.ranking ?: return
        if (state.computing || ranking.exhausted || ranking.requested < pages.value * PAGE_SIZE) return
        pages.update { it + 1 }
    }

    private val plots = object : LinkedHashMap<Int, Plot?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Plot?>) = size > 32
    }

    /** Read on the first plot search: 3.5 MB, about 50k words. */
    private val plotSearch = viewModelScope.async(Dispatchers.IO, CoroutineStart.LAZY) {
        getApplication<Application>().assets.open(PLOT_INDEX_ASSET).use(PlotSearch::read)
    }

    /** Film IDs whose plots match [query] best (BM25), or none when the index cannot be read. */
    suspend fun plotMatches(query: String, count: Int = 60): List<Int> = try {
        val search = plotSearch.await()
        withContext(Dispatchers.Default) { search.search(query, count).map { it.first + IMPORT_OFFSET } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    /** Plot of a film from the offline Wikipedia snapshot, or null when there is none. */
    suspend fun plot(id: Int): Plot? {
        synchronized(plots) { if (plots.containsKey(id)) return plots[id] }
        val plot = withContext(Dispatchers.IO) { readPlot(getApplication<Application>().assets, id) }
        synchronized(plots) { plots[id] = plot }
        return plot
    }

    private fun execute(action: () -> Unit) {
        viewModelScope.launch(worker) {
            try { action() } catch (e: Exception) {
                if (e is CancellationException) throw e
                message.value = e.localizedMessage ?: "Не удалось выполнить операцию"
            }
        }
    }

    /**
     * The bundled catalogue is read from the APK asset, never copied into Room; the database keeps the profile and an
     * imported catalogue. An app update with another bundled catalogue (0.6 → 0.7: MovieLens 1M → 32M) switches to it
     * once and drops an imported one. Ratings, the watchlist and marks are kept: MovieLens IDs are the same in both
     * editions. Builds up to 0.7 stored the bundled catalogue in Room as well; those rows are removed once.
     */
    fun load() = execute {
        val content = readBundle()
        val bundled = content.version
        var compact = false
        db.runInTransaction {
            if (dao.setting("bundled") != bundled) {
                compact = dao.hasCatalogue()
                dao.clearEdges()
                dao.clearImported()
                dao.put(Setting("version", bundled))
                dao.put(Setting("bundled", bundled))
            } else if (dao.setting("version") == bundled && dao.hasCatalogue()) {
                compact = true
                dao.clearEdges()
                dao.clearImported()
            }
            if (dao.setting("welcome") == null) {
                for (f in films) {
                    val row = Personal(f.id, prefs.getBoolean("saved_" + f.id, false),
                        prefs.getInt("rating_" + f.id, 0).coerceIn(0,5).toDouble())
                    if (row.saved || row.rating > 0) dao.put(row)
                }
                dao.put(Setting("personal", prefs.getBoolean("prioritize_genres", true).toString()))
                dao.put(Setting("welcome", "true"))
            }
        }
        // The 0.7 catalogue rows took about 15 MB of the database file.
        if (compact) db.openHelper.writableDatabase.execSQL("VACUUM")
        refresh(true, content)
    }

    /** [content] is the bundled catalogue when the caller has just read it; otherwise a rebuild reads it again. */
    private fun refresh(rebuild: Boolean = false, content: FilmContent? = null) {
        val settings = dao.settings().associate { it.name to it.value }
        val version = settings.getValue("version")
        if (rebuild || currentIndex == null) {
            val bundle = content ?: readBundle()
            val bundled = version == bundle.version
            val rows = if (bundled) bundle.movies else dao.movies()
            val edges = if (bundled) bundle.neighbors else dao.edges().groupBy { it.source }
            currentIndex = FilmIndex(catalogFilms(rows, version, bundle), edges, rows.associate { it.id to it.popularity },
                bundle.similar(rows.mapTo(HashSet()) { it.id }))
        }
        val index = checkNotNull(currentIndex)
        val profile = dao.profile().filter { it.id in index.byId || it.id in legacyFilms }
        val rated = profile.filter { it.rating != 0.0 }.sortedWith(compareByDescending<Personal> { it.ratedAt }.thenBy { it.id })
        val saved = profile.filter { it.saved }.sortedWith(compareByDescending<Personal> { it.savedAt }.thenBy { it.id })
        val hidden = profile.filter { it.hidden }.sortedWith(compareByDescending<Personal> { it.hiddenAt }.thenBy { it.id })
        mutableLibrary.value = Library(index, saved.map { it.id }.toSet(), rated.associate { it.id to it.rating },
            settings["personal"] != "false", Mode.entries.find { it.name == settings["mode"] } ?: Mode.Auto,
            version, rated.map { it.id }, saved.map { it.id }, saved.associate { it.id to it.savedAt },
            introDone = settings["intro"] != null || profile.isNotEmpty(),
            hiddenOrder = hidden.map { it.id }, favorites = dao.favorites())
    }

    private fun change(id: Int, edit: (Personal) -> Personal) {
        if (mutableLibrary.value?.film(id) == null) return
        val previous = dao.person(id) ?: Personal(id)
        val next = edit(previous)
        dao.put(next)
        if (previous.saved && !next.saved) cancelFilmReminder(getApplication(), id)
        refresh()
    }

    private fun rated(score: Double): (Personal) -> Personal = { row ->
        val value = halfStars(score)
        row.copy(rating = value, ratedAt = if (value == 0.0) 0 else clock())
    }

    /** Fire-and-forget rating; failures appear in [message]. */
    fun rate(id: Int, score: Double) = execute { change(id, rated(score)) }

    /** Rating for sheets that stay open on failure: throws instead of reporting through [message]. 0 removes it. */
    suspend fun saveRating(id: Int, score: Double) = withContext(worker) { change(id, rated(score)) }

    fun toggle(id: Int) = execute {
        change(id) { if (it.saved) it.copy(saved = false, savedAt = 0) else it.copy(saved = true, savedAt = clock()) }
    }

    /** «Не интересно»: the film leaves the selection; [hiddenAt] restores an earlier mark on «Отменить». */
    fun hide(id: Int, hiddenAt: Long = clock()) = execute { change(id) { it.copy(hidden = true, hiddenAt = hiddenAt) } }

    fun unhide(id: Int) = execute { change(id) { it.copy(hidden = false, hiddenAt = 0) } }

    fun toggleFavorite(person: Credit) = execute {
        if (dao.favorites().any { it.id == person.id }) dao.removeFavorite(person.id)
        else dao.put(FavoritePerson(person.id, person.name, clock()))
        refresh()
    }

    /** Puts a film back into the watchlist at its former position, used by «Отменить». */
    fun restoreSaved(id: Int, savedAt: Long) = execute { change(id) { it.copy(saved = true, savedAt = savedAt) } }

    fun finishIntro() = execute { dao.put(Setting("intro", "done")); refresh() }

    fun set(name: String, value: String) = execute { dao.put(Setting(name,value)); refresh() }
    fun reset() = execute {
        db.runInTransaction {
            dao.clearPersonal()
            dao.clearFavorites()
            dao.put(Setting("personal","true"))
            dao.put(Setting("mode",Mode.Auto.name))
        }
        clearFilmReminders(getApplication())
        pages.value = 1
        refresh()
    }
    /**
     * Debug builds: replaces ratings, the watchlist, marks and favourites with [DemoProfile], newest first in the
     * profile's order, as if the user had rated them a minute apart. Films missing from the catalogue are skipped.
     */
    fun fillDemo() = execute {
        val index = checkNotNull(currentIndex)
        val now = clock()
        fun at(i: Int) = now - i * 60_000L
        db.runInTransaction {
            dao.clearPersonal()
            dao.clearFavorites()
            DemoProfile.ratings.entries.forEachIndexed { i, (raw, score) ->
                val id = IMPORT_OFFSET + raw
                if (id in index.byId) dao.put(Personal(id, rating = score, ratedAt = at(i)))
            }
            DemoProfile.saved.forEachIndexed { i, raw ->
                val id = IMPORT_OFFSET + raw
                if (id in index.byId) dao.put((dao.person(id) ?: Personal(id)).copy(saved = true, savedAt = at(i)))
            }
            DemoProfile.favoriteDirectorsOf.forEachIndexed { i, raw ->
                index.byId[IMPORT_OFFSET + raw]?.facts?.directors?.firstOrNull()?.let { dao.put(FavoritePerson(it.id, it.name, at(i))) }
            }
            dao.put(Setting("intro", "done"))
        }
        clearFilmReminders(getApplication())
        pages.value = 1
        refresh()
    }

    fun import(uri: Uri) {
        if (!importing.compareAndSet(false,true)) return
        execute {
            try {
                val pack = getApplication<Application>().contentResolver.openInputStream(uri)?.use(::readCatalog)
                    ?: error("Не удалось открыть файл")
                db.runInTransaction {
                    if (dao.setting("version") != pack.version) {
                        dao.clearEdges()
                        dao.clearImported()
                        // The bundled package itself only switches back to the APK catalogue.
                        if (pack.version != bundleVersion) {
                            dao.insertMovies(pack.movies)
                            dao.insertEdges(pack.edges)
                        }
                        dao.put(Setting("version", pack.version))
                    }
                }
                refresh(true)
                message.value = "Загружено фильмов: " + pack.movies.size
            } finally { importing.value = false }
        }
    }
    override fun onCleared() { worker.close(); super.onCleared() }
}

/** Rounds to the nearest half star within 0…5; 0 means no rating. */
internal fun halfStars(score: Double): Double = (Math.round(score.coerceIn(0.0, 5.0) * 2) / 2.0)
