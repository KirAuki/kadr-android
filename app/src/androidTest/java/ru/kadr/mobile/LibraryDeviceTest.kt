package ru.kadr.mobile

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.Room
import org.json.JSONObject
import java.security.MessageDigest
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LibraryDeviceTest {
    @Test fun bundledDatabaseMatchesImportedCatalog() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName.endsWith(".qa"))
        val name = "seed-test-" + java.util.UUID.randomUUID() + ".db"
        val expected = app.assets.open("ml-1m.kadr.json").use(::readCatalog)
        fun withDatabase(check: (CatalogDatabase) -> Unit) {
            val database = CatalogDatabase.builder(app, name).build()
            try { check(database) } finally { database.close() }
        }
        try {
            withDatabase { database ->
                val dao = database.catalog()
                assertEquals(expected.version, dao.setting("version"))
                assertEquals(expected.movies.sortedBy { it.id }, dao.movies())
                assertEquals(expected.edges.sortedWith(compareBy(Neighbor::source, Neighbor::position)), dao.edges())
                assertTrue(dao.profile().isEmpty())
                dao.put(Personal(IMPORT_OFFSET + 1, saved = true, rating = 4))
                dao.put(Setting("mode", "custom"))
            }
            withDatabase { reopened ->
                assertEquals(Personal(IMPORT_OFFSET + 1, true, 4), reopened.catalog().person(IMPORT_OFFSET + 1))
                assertEquals("custom", reopened.catalog().setting("mode"))
            }
        } finally {
            app.deleteDatabase(name)
        }
    }

    @Test fun versionOneDatabaseKeepsProfileAfterMigration() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName.endsWith(".qa"))
        val name = "migration-test-" + java.util.UUID.randomUUID() + ".db"
        val file = app.getDatabasePath(name).apply { parentFile?.mkdirs() }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            old.execSQL("CREATE TABLE movies (id INTEGER NOT NULL PRIMARY KEY, title TEXT NOT NULL, year INTEGER NOT NULL, genre TEXT NOT NULL, popularity REAL NOT NULL)")
            old.execSQL("CREATE TABLE neighbors (source INTEGER NOT NULL, position INTEGER NOT NULL, target INTEGER NOT NULL, similarity REAL NOT NULL, PRIMARY KEY (source, position))")
            old.execSQL("CREATE TABLE personal (id INTEGER NOT NULL PRIMARY KEY, saved INTEGER NOT NULL, rating INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE settings (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
            old.execSQL("INSERT INTO personal VALUES (${IMPORT_OFFSET + 1}, 1, 4)")
            old.version = 1
        }
        val database = CatalogDatabase.builder(app, name).build()
        try {
            assertEquals(Personal(IMPORT_OFFSET + 1, saved = true, rating = 4), database.catalog().person(IMPORT_OFFSET + 1))
            database.catalog().put(Personal(IMPORT_OFFSET + 2, rating = 5, ratedAt = 42))
            assertEquals(42L, database.catalog().person(IMPORT_OFFSET + 2)?.ratedAt)
            // Version 3: «Не интересно» marks and favourite people.
            database.catalog().put(Personal(IMPORT_OFFSET + 3, hidden = true, hiddenAt = 7))
            assertEquals(7L, database.catalog().person(IMPORT_OFFSET + 3)?.hiddenAt)
            database.catalog().put(FavoritePerson("Q1", "Имя", 9))
            assertEquals(listOf(FavoritePerson("Q1", "Имя", 9)), database.catalog().favorites())
        } finally {
            database.close()
            app.deleteDatabase(name)
        }
    }

    @Test fun migrateImportReopenAndReset() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName.endsWith(".qa")) { "Use -PkadrIsolatedTest for device tests" }
        val database = Room.inMemoryDatabaseBuilder(app,CatalogDatabase::class.java).build()
        val preferences = app.getSharedPreferences("migration-test",0)
        preferences.edit().putBoolean("saved_3",true).putInt("rating_3",5).commit()
        val store = ViewModelStore()
        val owner = object: ViewModelStoreOwner { override val viewModelStore = store }
        val factory = object: ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T: androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = LibraryModel(app,database,preferences) as T
        }
        val model = ViewModelProvider(owner,factory)[LibraryModel::class.java]
        suspend fun until(test: (Library)->Boolean) = withTimeout(30000) { model.library.filterNotNull().first(test) }
        try {
            val id = IMPORT_OFFSET + 1
            val seeded = until { it.index.catalog.size == 3883 }
            assertEquals(3, seeded.film(3)?.id)
            assertTrue(3 in seeded.saved)
            assertEquals(5, seeded.ratings[3])
            assertTrue(seeded.catalogRatings.isEmpty())
            assertFalse(3 in seeded.index.byId)
            val toy = seeded.index.byId.getValue(id)
            assertEquals("История игрушек", toy.title)
            assertEquals("Toy Story", toy.catalogTitle)
            assertEquals(listOf(13, 49, 271, 679, 654), toy.facts.votes)
            assertTrue("Джон Лассетер" in toy.facts.directors.map { it.name })
            assertEquals("История игрушек 2", seeded.index.related(toy).first().title)

            model.toggle(id); model.rate(id,4)
            until { id in it.saved && it.catalogRatings[id] == 4 }
            val source = File(app.cacheDir, "default-package.json")
            app.assets.open("ml-1m.kadr.json").use { input -> source.outputStream().use { input.copyTo(it) } }
            suspend fun importFile(file: File) {
                model.import(Uri.fromFile(file))
                withTimeout(30000) { model.importing.first { !it } }
            }
            importFile(source)
            val bad = File(app.cacheDir,"invalid-package.json").apply { writeText("{}") }
            importFile(bad)
            assertEquals(3883, model.library.value!!.index.catalog.size)
            assertEquals(4, model.library.value!!.catalogRatings[id])

            val fixture = File(app.cacheDir, "fixture.json").apply {
                val payload = """{"schema":1,"dataset":"ml-1m","movies":[[1,"Fixture",2000,"Drama",0.5]],"neighbors":[]}"""
                val sum = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
                writeText(JSONObject().put("payload",payload).put("sha256",sum).toString())
            }
            importFile(fixture)
            val replacement = until { it.index.catalog.size == 1 }
            assertEquals("Fixture", replacement.film(id)?.title)
            assertEquals(0, replacement.film(id)?.facts?.voteCount)
            importFile(source)
            val restored = until { it.index.catalog.size == 3883 }
            assertEquals(4, restored.ratings[id])
            assertTrue(3 in restored.saved && id in restored.saved)
            database.catalog().put(Setting("active","demo"))
            val second = ViewModelProvider(owner, factory)["reopened", LibraryModel::class.java]
            val reopened = withTimeout(30000) { second.library.filterNotNull().first() }
            assertEquals(3883, reopened.index.catalog.size)
            assertEquals(restored.saved, reopened.saved)
            assertEquals(restored.ratings, reopened.ratings)
            model.reset()
            until { it.ratings.isEmpty() && it.saved.isEmpty() }
        } finally { InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }; database.close() }
        Unit
    }
}
