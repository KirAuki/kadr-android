package ru.kadr.mobile

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.concurrent.Executors

private val legacyFilms = films.associateBy { it.id }

data class Library(val index: FilmIndex, val saved: Set<Int>, val ratings: Map<Int,Int>,
                   val personal: Boolean, val mode: Mode, val availableVersion: String) {
    val catalogRatings = ratings.filterKeys(index.byId::containsKey)
    fun film(id: Int): Film? = index.byId[id] ?: legacyFilms[id]
}

class LibraryModel(app: Application, private val db: CatalogDatabase, private val prefs: android.content.SharedPreferences) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, CatalogDatabase.open(app), app.getSharedPreferences("collection", 0))
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val dao = db.catalog()
    private val mutableLibrary = MutableStateFlow<Library?>(null)
    val library = mutableLibrary.asStateFlow()
    val message = MutableStateFlow("")
    val importing = MutableStateFlow(false)
    private var currentIndex: FilmIndex? = null

    init { load() }

    private fun execute(action: () -> Unit) {
        viewModelScope.launch(worker) {
            try { action() } catch (e: Exception) {
                if (e is CancellationException) throw e
                message.value = e.localizedMessage ?: "Не удалось выполнить операцию"
            }
        }
    }

    fun load() = execute {
        val seed = if (dao.hasMovieLens()) null else getApplication<Application>().assets.open("ml-1m.kadr.json").use(::readCatalog)
        db.runInTransaction {
            if (seed != null && !dao.hasMovieLens()) writeCatalog(seed)
            if (dao.setting("welcome") == null) {
                for (f in films) {
                    val row = Personal(f.id, prefs.getBoolean("saved_" + f.id, false),
                        prefs.getInt("rating_" + f.id, 0).coerceIn(0,5))
                    if (row.saved || row.rating > 0) dao.put(row)
                }
                dao.put(Setting("personal", prefs.getBoolean("prioritize_genres", true).toString()))
                dao.put(Setting("welcome", "true"))
            }
        }
        refresh(true)
    }

    private fun writeCatalog(pack: CatalogPackage) {
        dao.clearEdges()
        dao.clearImported()
        dao.insertMovies(pack.movies)
        dao.insertEdges(pack.edges)
        dao.put(Setting("version", pack.version))
    }

    private fun refresh(rebuild: Boolean = false) {
        val settings = dao.settings().associate { it.name to it.value }
        if (rebuild || currentIndex == null) {
            val rows = dao.movies()
            val catalog = catalogFilms(rows, settings.getValue("version"), getApplication<Application>().assets)
            currentIndex = FilmIndex(catalog, dao.edges().groupBy { it.source },
                rows.associate { it.id to it.popularity })
        }
        val index = checkNotNull(currentIndex)
        val profile = dao.profile().filter { it.id in index.byId || it.id in legacyFilms }
        mutableLibrary.value = Library(index, profile.filter { it.saved }.map { it.id }.toSet(),
            profile.filter { it.rating != 0 }.associate { it.id to it.rating },
            settings["personal"] != "false", Mode.entries.find { it.name == settings["mode"] } ?: Mode.Auto,
            settings.getValue("version"))
    }

    private fun update(id: Int, change: (Personal) -> Personal) = execute {
        if (mutableLibrary.value?.film(id) != null) {
            val previous = dao.person(id) ?: Personal(id)
            val next = change(previous)
            dao.put(next)
            if (previous.saved && !next.saved) cancelFilmReminder(getApplication(), id)
            refresh()
        }
    }
    fun rate(id: Int, score: Int) = update(id) { it.copy(rating = score.coerceIn(0,5)) }
    fun toggle(id: Int) = update(id) { it.copy(saved = !it.saved) }
    fun set(name: String, value: String) = execute { dao.put(Setting(name,value)); refresh() }
    fun reset() = execute {
        db.runInTransaction {
            dao.clearPersonal()
            dao.put(Setting("personal","true"))
            dao.put(Setting("mode",Mode.Auto.name))
        }
        clearFilmReminders(getApplication())
        refresh()
    }
    fun import(uri: Uri) {
        if (!importing.compareAndSet(false,true)) return
        execute {
            try {
                val pack = getApplication<Application>().contentResolver.openInputStream(uri)?.use(::readCatalog)
                    ?: error("Не удалось открыть файл")
                db.runInTransaction {
                    if (dao.setting("version") != pack.version) writeCatalog(pack)
                }
                refresh(true)
                message.value = "Загружено фильмов: " + pack.movies.size
            } finally { importing.value = false }
        }
    }
    override fun onCleared() { worker.close(); super.onCleared() }
}
