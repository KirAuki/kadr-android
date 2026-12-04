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
            assertTrue("Джон Лассетер" in toy.facts.directors)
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
