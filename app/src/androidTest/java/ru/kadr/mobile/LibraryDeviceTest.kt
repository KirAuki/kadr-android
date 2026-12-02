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
            val original = until { it.welcomed && 3 in it.saved && it.ratings[3] == 5 }
            assertEquals(8,original.index.catalog.size)
            val real = File(app.filesDir,"test-package.json")
            val file = if (real.isFile) real else File(app.cacheDir,"fixture.json").apply {
                val payload = """{"schema":1,"dataset":"ml-1m","movies":[[1,"Fixture",2000,"Drama",0.5]],"neighbors":[]}"""
                val sum = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
                writeText(JSONObject().put("payload",payload).put("sha256",sum).toString())
            }
            model.import(Uri.fromFile(file))
            val imported = until { it.imported }
            assertEquals(if (real.isFile) 3883 else 1,imported.index.catalog.size)
            assertTrue(imported.saved.isEmpty())
            val id = imported.index.catalog.first().id
            model.toggle(id); model.rate(id,4)
            until { id in it.saved && it.ratings[id]==4 }
            model.import(Uri.fromFile(file))
            withTimeout(30000) { model.importing.first { !it } }
            assertEquals(4,model.library.value!!.ratings[id])
            val bad = File(app.cacheDir,"invalid-package.json").apply { writeText("{}") }
            model.import(Uri.fromFile(bad))
            withTimeout(30000) { model.importing.first { !it } }
            assertTrue(model.library.value!!.imported)
            assertEquals(4,model.library.value!!.ratings[id])
            model.set("active","demo")
            until { !it.imported && 3 in it.saved && it.ratings[3]==5 }
            model.reset()
            until { it.ratings.isEmpty() && it.saved.isEmpty() }
            model.set("active","ml-1m")
            until { it.imported && it.ratings.isEmpty() && it.saved.isEmpty() }
            assertTrue(until { it.imported }.welcomed)
        } finally { InstrumentationRegistry.getInstrumentation().runOnMainSync { store.clear() }; database.close() }
        Unit
    }
}
