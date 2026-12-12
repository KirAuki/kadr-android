package ru.kadr.mobile

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Times every step that builds the in-memory index at start-up (LibraryModel.refresh), then the first selection for the
 * demo profile (rank and the «Открытия» shelf, as LibraryModel.recommend), run one after another, five times; the first
 * run is cold for the asset and database caches. Each step also reports the bytes it allocated (ART's cumulative
 * allocation counter), and every run the heap kept after a full GC: by the index and the parsed package, then by the
 * index alone. Results go to logcat under "KadrStartup" and to the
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
        val ratings = DemoProfile.ratings.mapKeys { it.key + IMPORT_OFFSET }
        fun allocated() = Debug.getRuntimeStat("art.gc.bytes-allocated").toLong()
        fun liveHeap(): Long {
            repeat(2) { Runtime.getRuntime().gc(); System.runFinalization() }
            return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        }
        repeat(5) { run ->
            val times = LinkedHashMap<String, String>()
            val baseline = liveHeap()
            fun <T> step(name: String, block: () -> T): T {
                val bytes = allocated()
                val start = SystemClock.elapsedRealtimeNanos()
                return block().also {
                    val ms = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
                    times[name] = "$ms ms ${(allocated() - bytes) shr 20} MiB"
                }
            }
            val total = SystemClock.elapsedRealtimeNanos()
            // In a function, so that nothing but the returned pair keeps the package and the index alive.
            fun build(): Pair<FilmIndex, FilmContent> {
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
                return index to content
            }
            var built: Pair<FilmIndex, FilmContent>? = build()
            val index = built!!.first
            step("images") { context.assets.open(FilmImages.ASSET).use(FilmImages::read) }
            val ranking = step("rank") { rank(index, ratings, true, Mode.Auto) }
            step("discoveries") {
                rank(index, ratings, true, Mode.Full, count = 2 * PAGE_SIZE, discovery = true).picks.size + ranking.picks.size
            }
            times["total"] = "${(SystemClock.elapsedRealtimeNanos() - total) / 1_000_000} ms"
            val withPackage = liveHeap()
            built = null
            times["kept"] = "${(withPackage - baseline) shr 20} MiB with the package, ${(liveHeap() - baseline) shr 20} MiB index only"
            check(built == null && index.catalog.isNotEmpty())
            val line = "run $run: " + times.entries.joinToString { "${it.key} ${it.value}" }
            Log.i("KadrStartup", line)
            report.putString("run$run", line)
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, report)
    }
}
