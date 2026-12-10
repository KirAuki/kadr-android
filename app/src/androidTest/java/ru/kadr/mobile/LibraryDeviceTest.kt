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
    /** The JSON package of the bundled catalogue, carried by the test APK only. */
    private val testAssets get() = InstrumentationRegistry.getInstrumentation().context.assets

    private fun model(app: Application, database: CatalogDatabase, store: ViewModelStore, prefs: String): LibraryModel {
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                LibraryModel(app, database, app.getSharedPreferences(prefs, 0)) as T
        }
        return ViewModelProvider(owner, factory)[LibraryModel::class.java]
    }

    /** A new installation reads the catalogue from the APK asset and keeps only the profile in Room. */
    @Test fun freshDatabaseUsesTheBundledCatalogue() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName.endsWith(".qa"))
        val name = "fresh-test-" + java.util.UUID.randomUUID() + ".db"
        val expected = testAssets.open(CATALOG_ASSET).use(::readCatalog)
        val store = ViewModelStore()
        var database = CatalogDatabase.builder(app, name).build()
        try {
            val library = withTimeout(30000) {
                model(app, database, store, "fresh-test").library.filterNotNull().first()
            }
            assertEquals(expected.movies.size, library.index.catalog.size)
            assertEquals(expected.version, library.availableVersion)
            assertEquals(expected.version, database.catalog().setting("bundled"))
            assertEquals(expected.edges.groupBy { it.source }, library.index.neighbors)
            assertFalse(database.catalog().hasCatalogue())
            database.catalog().put(Personal(IMPORT_OFFSET + 1, saved = true, rating = 4.5))
            InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
            database.close()
            database = CatalogDatabase.builder(app, name).build()
            assertEquals(Personal(IMPORT_OFFSET + 1, true, 4.5), database.catalog().person(IMPORT_OFFSET + 1))
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
            database.close()
            app.deleteDatabase(name)
        }
    }

    /**
     * 0.7 → this build: 0.7 copied the bundled catalogue into Room (11 198 films, 358 336 edges). The first start drops
     * that copy, compacts the file and keeps the profile. The time to the first library goes to logcat "KadrStartup".
     * Building the 0.7 database takes about 1.5 minutes, so it runs with the start-up measurements only
     * (-Pandroid.testInstrumentationRunnerArguments.kadrStartup=true).
     */
    @Test fun versionSevenDatabaseDropsTheCopiedCatalogue() = runBlocking {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("kadrStartup") == "true")
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName.endsWith(".qa"))
        val name = "copy-test-" + java.util.UUID.randomUUID() + ".db"
        val expected = testAssets.open(CATALOG_ASSET).use(::readCatalog)
        val toy = IMPORT_OFFSET + 1
        var database = CatalogDatabase.builder(app, name).build()
        val store = ViewModelStore()
        try {
            database.runInTransaction {
                val dao = database.catalog()
                dao.insertMovies(expected.movies)
                dao.insertEdges(expected.edges)
                dao.put(Setting("version", expected.version))
                dao.put(Setting("bundled", expected.version))
                dao.put(Setting("welcome", "true"))
                dao.put(Personal(toy, saved = true, rating = 3.5, ratedAt = 1, savedAt = 2))
            }
            database.close()
            val before = app.getDatabasePath(name).length()
            database = CatalogDatabase.builder(app, name).build()
            val start = android.os.SystemClock.elapsedRealtime()
            val library = withTimeout(60000) { model(app, database, store, "copy-test").library.filterNotNull().first() }
            val elapsed = android.os.SystemClock.elapsedRealtime() - start
            android.util.Log.i("KadrStartup", "0.7 upgrade: $elapsed ms to the library, database ${before / 1024} KiB → " +
                "${app.getDatabasePath(name).length() / 1024} KiB")
            assertEquals(expected.movies.size, library.index.catalog.size)
            assertEquals(3.5, library.catalogRatings.getValue(toy), 0.0)
            assertTrue(toy in library.saved)
            assertFalse(database.catalog().hasCatalogue())
            assertTrue(app.getDatabasePath(name).length() < before / 4)
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
            database.close()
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
            assertEquals(Personal(IMPORT_OFFSET + 1, saved = true, rating = 4.0), database.catalog().person(IMPORT_OFFSET + 1))
            database.catalog().put(Personal(IMPORT_OFFSET + 2, rating = 5.0, ratedAt = 42))
            assertEquals(42L, database.catalog().person(IMPORT_OFFSET + 2)?.ratedAt)
            // Version 3: «Не интересно» marks and favourite people.
            database.catalog().put(Personal(IMPORT_OFFSET + 3, hidden = true, hiddenAt = 7))
            assertEquals(7L, database.catalog().person(IMPORT_OFFSET + 3)?.hiddenAt)
            database.catalog().put(FavoritePerson("Q1", "Имя", 9))
            assertEquals(listOf(FavoritePerson("Q1", "Имя", 9)), database.catalog().favorites())
            // Version 4: half stars.
            database.catalog().put(Personal(IMPORT_OFFSET + 4, rating = 3.5, ratedAt = 1))
            assertEquals(3.5, database.catalog().person(IMPORT_OFFSET + 4)!!.rating, 0.0)
        } finally {
            database.close()
            app.deleteDatabase(name)
        }
    }

    /** 0.6 → 0.7: a version 3 database with the MovieLens 1M catalogue gets the bundled catalogue and keeps the profile. */
    @Test fun versionThreeDatabaseGetsTheNewCatalogueAndKeepsRatings() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName.endsWith(".qa"))
        val name = "upgrade-test-" + java.util.UUID.randomUUID() + ".db"
        val file = app.getDatabasePath(name).apply { parentFile?.mkdirs() }
        val toy = IMPORT_OFFSET + 1
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            old.execSQL("CREATE TABLE movies (id INTEGER NOT NULL PRIMARY KEY, title TEXT NOT NULL, year INTEGER NOT NULL, genre TEXT NOT NULL, popularity REAL NOT NULL)")
            old.execSQL("CREATE TABLE neighbors (source INTEGER NOT NULL, position INTEGER NOT NULL, target INTEGER NOT NULL, similarity REAL NOT NULL, PRIMARY KEY (source, position))")
            old.execSQL("CREATE TABLE personal (id INTEGER NOT NULL PRIMARY KEY, saved INTEGER NOT NULL, rating INTEGER NOT NULL, ratedAt INTEGER NOT NULL DEFAULT 0, savedAt INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0, hiddenAt INTEGER NOT NULL DEFAULT 0)")
            old.execSQL("CREATE TABLE favorites (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, addedAt INTEGER NOT NULL DEFAULT 0)")
            old.execSQL("CREATE TABLE settings (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
            old.execSQL("INSERT INTO movies VALUES ($toy, 'Toy Story', 1995, 'Animation · Children''s · Comedy', 0.8)")
            old.execSQL("INSERT INTO movies VALUES (${IMPORT_OFFSET + 2}, 'Jumanji', 1995, 'Adventure', 0.6)")
            old.execSQL("INSERT INTO neighbors VALUES ($toy, 0, ${IMPORT_OFFSET + 2}, 0.3)")
            old.execSQL("INSERT INTO personal VALUES ($toy, 1, 4, 5, 6, 0, 0)")
            old.execSQL("INSERT INTO settings VALUES ('version', 'e6a8d1532d69'), ('welcome', 'true'), ('intro', 'done')")
            old.version = 3
        }
        val database = CatalogDatabase.builder(app, name).build()
        val store = ViewModelStore()
        try {
            val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                    LibraryModel(app, database, app.getSharedPreferences("upgrade-test", 0)) as T
            }
            val model = ViewModelProvider(owner, factory)[LibraryModel::class.java]
            val expected = testAssets.open(CATALOG_ASSET).use(::readCatalog)
            val upgraded = withTimeout(60000) { model.library.filterNotNull().first { it.index.catalog.size == expected.movies.size } }
            assertEquals(expected.version, upgraded.availableVersion)
            assertEquals(expected.version, database.catalog().setting("bundled"))
            assertEquals(4.0, upgraded.catalogRatings.getValue(toy), 0.0)
            assertTrue(toy in upgraded.saved)
            assertEquals(10, upgraded.index.byId.getValue(toy).facts.votes.size)
            // The MovieLens 1M rows of 0.6 are gone: the catalogue is read from the APK.
            assertFalse(database.catalog().hasCatalogue())
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }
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
        val size = testAssets.open(CATALOG_ASSET).use(::readCatalog).movies.size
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
            val seeded = until { it.index.catalog.size == size }
            assertEquals(3, seeded.film(3)?.id)
            assertTrue(3 in seeded.saved)
            assertEquals(5.0, seeded.ratings.getValue(3), 0.0)
            assertTrue(seeded.catalogRatings.isEmpty())
            assertFalse(3 in seeded.index.byId)
            val toy = seeded.index.byId.getValue(id)
            assertEquals("История игрушек", toy.title)
            assertEquals("Toy Story", toy.catalogTitle)
            assertEquals(listOf(416, 660, 415, 1652, 1399, 8708, 5467, 18054, 5418, 12866), toy.facts.votes)
            assertTrue("Джон Лассетер" in toy.facts.directors.map { it.name })
            assertEquals("История игрушек 2", seeded.index.related(toy).first().title)

            model.toggle(id); model.rate(id, 4.5)
            until { id in it.saved && it.catalogRatings[id] == 4.5 }
            val source = File(app.cacheDir, "default-package.json")
            testAssets.open(CATALOG_ASSET).use { input -> source.outputStream().use { input.copyTo(it) } }
            suspend fun importFile(file: File) {
                model.import(Uri.fromFile(file))
                withTimeout(30000) { model.importing.first { !it } }
            }
            importFile(source)
            val bad = File(app.cacheDir,"invalid-package.json").apply { writeText("{}") }
            importFile(bad)
            assertEquals(size, model.library.value!!.index.catalog.size)
            assertEquals(4.5, model.library.value!!.catalogRatings.getValue(id), 0.0)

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
            val restored = until { it.index.catalog.size == size }
            assertEquals(4.5, restored.ratings.getValue(id), 0.0)
            assertTrue(3 in restored.saved && id in restored.saved)
            database.catalog().put(Setting("active","demo"))
            val second = ViewModelProvider(owner, factory)["reopened", LibraryModel::class.java]
            val reopened = withTimeout(30000) { second.library.filterNotNull().first() }
            assertEquals(size, reopened.index.catalog.size)
            assertEquals(restored.saved, reopened.saved)
            assertEquals(restored.ratings, reopened.ratings)
            model.reset()
            until { it.ratings.isEmpty() && it.saved.isEmpty() }
        } finally { InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }; database.close() }
        Unit
    }
}
