package ru.kadr.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** TMDB image paths per MovieLens id, from assets/film-images.tsv (research/fetch_posters.py). */
internal class FilmImages(private val posters: Map<Int, String>, private val backdrops: Map<Int, String>) {
    fun poster(filmId: Int): String? = posters[filmId - IMPORT_OFFSET]
    fun backdrop(filmId: Int): String? = backdrops[filmId - IMPORT_OFFSET]

    companion object {
        const val ASSET = "film-images.tsv"

        fun read(input: InputStream): FilmImages {
            val posters = HashMap<Int, String>(24_000)
            val backdrops = HashMap<Int, String>(24_000)
            // id<TAB>poster<TAB>backdrop; cut by tab positions, without a list of parts per line.
            input.bufferedReader().forEachLine { line ->
                val first = line.indexOf('\t')
                val id = (if (first < 0) line else line.substring(0, first)).toIntOrNull() ?: return@forEachLine
                if (first < 0) return@forEachLine
                val second = line.indexOf('\t', first + 1).let { if (it < 0) line.length else it }
                if (second > first + 1) posters[id] = line.substring(first + 1, second)
                if (line.length > second + 1) backdrops[id] = line.substring(second + 1, line.indexOf('\t', second + 1).let { if (it < 0) line.length else it })
            }
            return FilmImages(posters, backdrops)
        }
    }
}

/** Image widths TMDB serves; the smallest that covers the slot is used. */
internal enum class ImageSize(val path: String) { Small("w185"), Medium("w342"), Wide("w780") }

/**
 * Loads TMDB posters with a memory cache, a disk cache in cacheDir/posters and at most four downloads at once.
 * New TLS connections to TMDB are often reset on some networks (research/experiments/2026-12-11-tmdb-posters.md), so a
 * download is retried with a growing pause and connections are left to HttpURLConnection's keep-alive pool.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class PosterRepository private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(4))
    private val directory = File(app.cacheDir, "posters")
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val ambient = ConcurrentHashMap<Int, Int>()
    private val inFlight = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    private val index: Deferred<FilmImages?> = scope.async {
        runCatching { app.assets.open(FilmImages.ASSET).use(FilmImages::read) }.getOrNull()
    }

    init {
        scope.launch { trimDisk() }
    }

    /** Already decoded poster, without waiting: lets a screen show a cached poster on its first frame. */
    fun cached(filmId: Int, size: ImageSize): Bitmap? {
        val images = if (index.isCompleted) index.getCompleted() else null
        return images?.poster(filmId)?.let { memory.get("${size.path}/$it") }
    }

    suspend fun poster(filmId: Int, size: ImageSize): Bitmap? =
        index.await()?.poster(filmId)?.let { load(it, size) }?.also { bitmap ->
            ambient.computeIfAbsent(filmId) { ambientColor(bitmap) }
        }

    suspend fun backdrop(filmId: Int): Bitmap? = index.await()?.backdrop(filmId)?.let { load(it, ImageSize.Wide) }

    /** Already decoded wide still, without waiting, as [cached] for posters. */
    fun cachedBackdrop(filmId: Int): Bitmap? {
        val images = if (index.isCompleted) index.getCompleted() else null
        return images?.backdrop(filmId)?.let { memory.get("${ImageSize.Wide.path}/$it") }
    }

    /** Dark tone of the poster's main colour, for the film's own background; null until its poster has loaded. */
    fun ambient(filmId: Int): Color? = ambient[filmId]?.let(::Color)

    private suspend fun load(path: String, size: ImageSize): Bitmap? {
        val key = "${size.path}/$path"
        memory.get(key)?.let { return it }
        // One download per image: the first caller registers a lazy job, later callers await the same one.
        val job = inFlight[key] ?: run {
            val created = scope.async(start = CoroutineStart.LAZY) { fetch(path, size)?.also { memory.put(key, it) } }
            inFlight.putIfAbsent(key, created) ?: created.also {
                it.invokeOnCompletion { inFlight.remove(key) }
                it.start()
            }
        }
        return job.await()
    }

    private suspend fun fetch(path: String, size: ImageSize): Bitmap? {
        val file = File(directory, "${size.path}-$path.jpg")
        if (!file.exists() && !download("https://image.tmdb.org/t/p/${size.path}/$path.jpg", file)) return null
        file.setLastModified(System.currentTimeMillis())
        return BitmapFactory.decodeFile(file.path) ?: run { file.delete(); null }
    }

    private suspend fun download(url: String, target: File): Boolean {
        directory.mkdirs()
        repeat(4) { attempt ->
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "kadr-study-app")
                when (val code = connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val part = File(target.path + ".part")
                        connection.inputStream.use { input -> part.outputStream().use(input::copyTo) }
                        return part.renameTo(target)
                    }
                    HttpURLConnection.HTTP_NOT_FOUND -> { connection.errorStream?.close(); return false }
                    else -> { connection.errorStream?.close(); throw IOException("HTTP $code") }
                }
            } catch (_: IOException) {
                delay(400L * (attempt + 1))
            }
        }
        return false
    }

    /** Keeps the disk cache under 150 MB by dropping the least recently used files down to 100 MB. */
    private fun trimDisk() {
        val files = directory.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        if (total <= 150L shl 20) return
        for (file in files) {
            if (total <= 100L shl 20) break
            total -= file.length()
            file.delete()
        }
    }

    companion object {
        @Volatile private var instance: PosterRepository? = null

        fun get(context: Context): PosterRepository = instance ?: synchronized(this) {
            instance ?: PosterRepository(context.applicationContext).also { instance = it }
        }
    }
}

/**
 * Main colour of a poster as a dark background tone: the most common saturated mid-light colour, lightness set to 0.2,
 * so text in TextMain stays above 10:1 on it.
 */
internal fun ambientColor(bitmap: Bitmap): Int {
    val small = Bitmap.createScaledBitmap(bitmap, 16, 24, true)
    val buckets = HashMap<Int, FloatArray>()
    val hsl = FloatArray(3)
    for (y in 0 until small.height) for (x in 0 until small.width) {
        androidx.core.graphics.ColorUtils.colorToHSL(small.getPixel(x, y), hsl)
        if (hsl[2] < 0.12f || hsl[2] > 0.88f) continue
        val bucket = (hsl[0] / 30f).toInt().coerceIn(0, 11)
        val sum = buckets.getOrPut(bucket) { FloatArray(3) }
        sum[0] += hsl[1]; sum[1] += 1f; sum[2] += hsl[0]
    }
    val best = buckets.maxByOrNull { (_, sum) -> sum[0] } ?: return RaisedColor.toArgb()
    val (_, sum) = best
    val hue = sum[2] / sum[1]
    val saturation = (sum[0] / sum[1]).coerceIn(0.3f, 0.5f)
    return androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hue, saturation, 0.2f))
}

/** True when the system setting «Удалить анимации» is on: transitions then jump to their end. */
@Composable
internal fun reducedMotion(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * A film's poster from TMDB over its typographic cover. The cover shows while the poster loads, offline and for the
 * 0.2 % of films TMDB has no poster for; the poster fades in over 220 ms, or at once with animations off.
 */
@Composable
fun Poster(film: Film, modifier: Modifier, large: Boolean = false, description: String? = null) {
    val preview = LocalInspectionMode.current
    val context = LocalContext.current
    val repository = remember { if (preview) null else PosterRepository.get(context) }
    BoxWithConstraints(modifier.clip(if (large) Radius.l else Radius.m)
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        val size = if (maxWidth > 100.dp) ImageSize.Medium else ImageSize.Small
        var image by remember(film.id, size) { mutableStateOf(repository?.cached(film.id, size)?.asImageBitmap()) }
        LaunchedEffect(film.id, size) {
            if (image == null && repository != null) image = repository.poster(film.id, size)?.asImageBitmap()
        }
        val instant = reducedMotion()
        val alpha by animateFloatAsState(if (image != null) 1f else 0f, tween(if (instant) 0 else 220), label = "poster")
        // Below 100 dp (scaled with the font) a title breaks mid-word: such covers show the monogram instead.
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (alpha < 1f) FilmCover(film, Modifier.fillMaxSize(), compact = maxWidth < 100.dp * fontScale,
            narrow = maxWidth < 160.dp * fontScale)
        image?.let { PosterImage(it, alpha) }
    }
}

@Composable
private fun PosterImage(image: ImageBitmap, alpha: Float) =
    Image(image, null, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }, contentScale = ContentScale.Crop)

/**
 * A wide still of the film (TMDB backdrop, 780 px) for the large card; the poster, cropped, for films without one; the
 * genre's tone while either loads. Decorative: the card prints the title and facts itself.
 */
@Composable
internal fun Backdrop(film: Film, modifier: Modifier) {
    val preview = LocalInspectionMode.current
    val context = LocalContext.current
    val repository = remember { if (preview) null else PosterRepository.get(context) }
    var image by remember(film.id) { mutableStateOf(repository?.cachedBackdrop(film.id)?.asImageBitmap()) }
    LaunchedEffect(film.id) {
        if (image == null && repository != null)
            image = (repository.backdrop(film.id) ?: repository.poster(film.id, ImageSize.Medium))?.asImageBitmap()
    }
    val instant = reducedMotion()
    val alpha by animateFloatAsState(if (image != null) 1f else 0f, tween(if (instant) 0 else 220), label = "backdrop")
    val tone = film.mainGenre()?.tone ?: RaisedColor
    Box(modifier.clearAndSetSemantics {}.background(Brush.verticalGradient(listOf(tone, SurfaceColor)))) {
        image?.let { PosterImage(it, alpha) }
    }
}

/** The film's own background tone, taken from its poster once it has loaded; [fallback] until then. */
@Composable
internal fun rememberAmbient(film: Film, fallback: Color = SurfaceColor): Color {
    val preview = LocalInspectionMode.current
    val context = LocalContext.current
    var color by remember(film.id) { mutableStateOf(if (preview) null else PosterRepository.get(context).ambient(film.id)) }
    LaunchedEffect(film.id) {
        if (color == null && !preview) {
            val repository = PosterRepository.get(context)
            repository.poster(film.id, ImageSize.Medium)
            color = repository.ambient(film.id)
        }
    }
    return color ?: fallback
}

/**
 * Typographic cover: the title on the genre's tone; a monogram when the slot is too narrow for a title. Decorative:
 * hidden from accessibility services, because the title is always printed next to the cover as well.
 */
@Composable
internal fun FilmCover(film: Film, modifier: Modifier, compact: Boolean = false, narrow: Boolean = false) {
    val tone = film.mainGenre()?.tone ?: RaisedColor
    Box(modifier.clearAndSetSemantics {}.background(Brush.verticalGradient(listOf(tone, SurfaceColor)))
        .padding(if (compact) Space.xs else Space.m)) {
        if (compact) Text(monogram(film.title), Modifier.align(Alignment.Center), style = MaterialTheme.typography.headlineSmall,
            color = TextMain, maxLines = 1)
        else Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Narrow covers take a smaller size and hyphenate, so long Russian words do not split at random letters.
            val style = MaterialTheme.typography.headlineSmall
            Text(film.title, style = if (narrow) style.copy(fontSize = 17.sp, lineHeight = 21.sp, hyphens = Hyphens.Auto, localeList = LocaleList("ru")) else style,
                color = TextMain, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (film.year > 0) Text(film.year.toString(), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
}

/** First letters of the first two words: «Унесённые призраками» → «УП», «Фарго» → «Ф». */
internal fun monogram(title: String): String =
    title.split(' ', '-', ':').filter { word -> word.firstOrNull()?.isLetterOrDigit() == true }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
