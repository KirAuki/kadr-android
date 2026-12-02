package ru.kadr.mobile

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.concurrent.Executors

data class Library(val index: FilmIndex, val saved: Set<Int>, val ratings: Map<Int,Int>, val welcomed: Boolean,
                   val personal: Boolean, val mode: Mode, val imported: Boolean, val availableVersion: String)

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
        if (!dao.hasMovies()) db.runInTransaction {
            dao.insertMovies(films.map { MovieRecord(it.id, it.title, it.year, it.genre, 1.0 / it.id) })
            for (f in films) {
                val row = Personal(f.id, prefs.getBoolean("saved_" + f.id, false),
                    prefs.getInt("rating_" + f.id, 0).coerceIn(0,5))
                if (row.saved || row.rating > 0) dao.put(row)
            }
            dao.put(Setting("personal", prefs.getBoolean("prioritize_genres", true).toString()))
            dao.put(Setting("welcome", prefs.all.isNotEmpty().toString()))
        }
        refresh(true)
    }

    private fun refresh(rebuild: Boolean = false) {
        val settings = dao.settings().associate { it.name to it.value }
        val imported = settings["active"] == "ml-1m"
        if (rebuild || currentIndex == null) {
            val rows = dao.movies().filter { (it.id >= IMPORT_OFFSET) == imported }
            val catalog = if (imported) rows.map { Film(it.id,it.title,it.year,it.genre,0,"") } else films
            currentIndex = FilmIndex(catalog, if (imported) dao.edges().groupBy { it.source } else emptyMap(),
                rows.associate { it.id to it.popularity })
        }
        val profile = dao.profile().filter { it.id in currentIndex!!.byId }
        mutableLibrary.value = Library(currentIndex!!, profile.filter { it.saved }.map { it.id }.toSet(),
            profile.filter { it.rating != 0 }.associate { it.id to it.rating }, settings["welcome"] == "true",
            settings["personal"] != "false", Mode.entries.find { it.name == settings["mode"] } ?: Mode.Auto,
            imported, settings["version"].orEmpty())
    }

    private fun update(id: Int, change: (Personal) -> Personal) = execute {
        if (id in currentIndex!!.byId) {
            dao.put(change(dao.person(id) ?: Personal(id)))
            refresh()
        }
    }
    fun rate(id: Int, score: Int) = update(id) { it.copy(rating = score.coerceIn(0,5)) }
    fun toggle(id: Int) = update(id) { it.copy(saved = !it.saved) }
    fun set(name: String, value: String) = execute { dao.put(Setting(name,value)); refresh(name == "active") }
    fun reset() = execute {
        db.runInTransaction {
            dao.clearPersonal()
            dao.put(Setting("personal","true"))
            dao.put(Setting("mode",Mode.Auto.name))
        }
        refresh()
    }
    fun import(uri: Uri) {
        if (!importing.compareAndSet(false,true)) return
        execute {
            try {
                val pack = getApplication<Application>().contentResolver.openInputStream(uri)?.use(::readCatalog)
                    ?: error("Не удалось открыть файл")
                db.runInTransaction {
                    dao.clearEdges()
                    dao.clearImported()
                    dao.insertMovies(pack.movies)
                    dao.insertEdges(pack.edges)
                    dao.put(Setting("version",pack.version))
                    dao.put(Setting("active","ml-1m"))
                }
                refresh(true)
                message.value = "Загружено фильмов: " + pack.movies.size
            } finally { importing.value = false }
        }
    }
    override fun onCleared() { worker.close(); super.onCleared() }
}
