package ru.kadr.mobile

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Times every step that builds the in-memory index at start-up (LibraryModel.refresh), run one after another, five
 * times; the first run is cold for the asset and database caches. Results go to logcat under "KadrStartup" and to the
 * instrumentation status. Enabled with -Pandroid.testInstrumentationRunnerArguments.kadrStartup=true, so the ordinary device run stays short.
 */
class StartupBreakdownTest {
    @Test fun breakdown() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Run with -Pandroid.testInstrumentationRunnerArguments.kadrStartup=true", args.getString("kadrStartup") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = CatalogDatabase.open(context)
        val dao = db.catalog()
        val assets = context.assets
        val report = Bundle()
        repeat(5) { run ->
            val times = LinkedHashMap<String, Long>()
            fun <T> step(name: String, block: () -> T): T {
                val start = SystemClock.elapsedRealtimeNanos()
                return block().also { times[name] = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000 }
            }
            val total = SystemClock.elapsedRealtimeNanos()
            val settings = step("settings") { dao.settings().associate { it.name to it.value } }
            step("profile") { dao.profile().size }
            val content = step("content asset") { bundledContent(assets) }
            // A fresh test installation has no settings yet; the app would write the bundled version first.
            val version = settings["version"] ?: content.version
            val rows = content.movies
            val films = step("films") { catalogFilms(rows, version, content) }
            val similar = step("similar") { content.similar(rows.mapTo(HashSet()) { it.id }) }
            val index = step("index") { FilmIndex(films, content.neighbors, rows.associate { it.id to it.popularity }, similar) }
            step("head") { index.head.size }
            times["total"] = (SystemClock.elapsedRealtimeNanos() - total) / 1_000_000
            val line = "run $run: " + times.entries.joinToString { "${it.key} ${it.value} ms" }
            Log.i("KadrStartup", line)
            report.putString("run$run", line)
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, report)
    }
}
