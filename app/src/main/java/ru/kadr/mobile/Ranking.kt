package ru.kadr.mobile

import kotlin.math.sqrt
import java.util.PriorityQueue

const val RANKING_VERSION = "kadr-rank-4"

/** Films per page of the selection; the research bench always measures the first page. */
const val PAGE_SIZE = 10

/** Weights of the components that take part in a score; absent components are left out of the average. */
internal const val GENRE_WEIGHT = 0.5
internal const val NEIGHBOR_WEIGHT = 0.5
internal const val CONTENT_WEIGHT = 0.1

/** The head of the catalogue: the most rated films that together hold this share of training ratings. */
internal const val HEAD_SHARE = 0.8

/** Added to films with a favourite person. Not part of the MovieLens evaluation: the dataset has no favourites. */
internal const val FAVORITE_BONUS = 0.2

enum class Method(val label: String) {
    Hybrid("Гибрид"), Genre("Жанры"), Neighbors("Похожие по оценкам"), Content("Сюжет и люди"), Popularity("Популярность")
}

enum class Mode(val label: String, val description: String) {
    Auto("Автоматически", "Приложение выбирает объём поиска."),
    Economy("Экономный", "Рассматривать меньше вариантов."),
    Full("Расширенный", "Рассматривать больше вариантов.")
}

/**
 * In-memory catalogue. [neighbors] are item-item edges from co-ratings of the training users, [similar] are edges
 * from plots, people and topics, computed offline without ratings. [popularity] is the smoothed training mean on 0..1.
 */
class FilmIndex(val catalog: List<Film>, val neighbors: Map<Int, List<Neighbor>>, val popularity: Map<Int, Double>,
                val similar: Map<Int, List<Neighbor>> = emptyMap()) {
    val byId = catalog.associateBy { it.id }
    val popular = catalog.sortedWith(compareByDescending<Film> { popularity[it.id] ?: 0.0 }.thenBy { it.id })
    /** Empty for a film without genres: it stays in the catalogue and search but never enters a selection. */
    val genres = catalog.associate { it.id to if (it.genre.isBlank()) emptyList() else it.genre.split(" · ") }
    val byGenre = popular.flatMap { film -> genres.getValue(film.id).map { it to film.id } }.groupBy({ it.first }, { it.second })
    /**
     * The most rated films that together hold [HEAD_SHARE] of the training ratings (Abdollahpouri et al. 2019).
     * Empty when the catalogue carries no rating counts, e.g. an imported package of another edition.
     */
    val head: Set<Int> by lazy {
        val counts = catalog.map { it.facts.voteCount }.sortedDescending()
        val target = HEAD_SHARE * counts.sumOf { it.toLong() }
        var total = 0L
        val threshold = counts.firstOrNull { total += it; total >= target } ?: 0
        if (threshold == 0) emptySet() else catalog.filter { it.facts.voteCount >= threshold }.mapTo(HashSet()) { it.id }
    }
    /** Person ID → films in popularity order. */
    val byPerson: Map<String, List<Int>> by lazy {
        popular.flatMap { film -> film.facts.people.map { it.id to film.id } }.groupBy({ it.first }, { it.second })
            .mapValues { (_, ids) -> ids.distinct() }
    }
}

/**
 * One recommended film. [source] is the rated film shown as the basis. [genre] is set only when the genre component
 * contributed positively, [similarTo] only when the co-rating neighbours did, [alike] only when plot/people neighbours
 * did, [person] when a favourite person takes part in the film. [personal] is false when nothing personal influenced
 * the score, so the pick is explained by popularity alone.
 */
data class Pick(val film: Film, val score: Double, val reason: String, val source: Int? = null,
                val genre: String? = null, val similarTo: Int? = null, val personal: Boolean = false,
                val alike: Int? = null, val person: Credit? = null, val discovery: Boolean = false)
data class Ranking(val picks: List<Pick>, val candidates: Int, val visits: Int, val edges: Int,
                   val history: Int, val limit: Int, val depth: Int, val elapsedNs: Long, val accumulatorBytes: Long,
                   val requested: Int = PAGE_SIZE) {
    /** The candidate pool holds no further films: asking for another page would return the same list. */
    val exhausted get() = picks.size < requested
}

private data class Candidate(val id: Int, val slot: Int, val score: Double, val prior: Double)
private val bestFirst = compareByDescending<Candidate> { it.score }.thenByDescending { it.prior }.thenBy { it.id }

/**
 * kadr-rank-4: kadr-rank-3 with half-star ratings (0.5…5, 3 is neutral) and without films that have no genres.
 * Candidates come from the edges of liked films layer by layer, then films of favourite people, films of
 * liked genres and popular films, up to the budget. Each candidate gets the weighted average of the available
 * components: genre cosine on 0..1, Σ(rating−3)·similarity over co-rating edges and over content edges, each divided by
 * its maximum over the pool. [count] films are returned; a larger count is a longer prefix of the same order.
 *
 * [discovery] ranks only films outside [FilmIndex.head] that edges of liked films reach and recommend: positive
 * weighted co-rating plus content evidence. Popular and genre fill-ins are left out, so the list may be short.
 */
fun rank(index: FilmIndex, ratings: Map<Int, Double>, personal: Boolean, mode: Mode,
         method: Method = Method.Hybrid, count: Int = PAGE_SIZE, favorites: Set<String> = emptySet(),
         discovery: Boolean = false, checkpoint: () -> Unit = {}): Ranking {
    val start = System.nanoTime()
    val history = ratings.filterKeys { it in index.byId }.toSortedMap()
    val cap = when (mode) {
        Mode.Economy -> 100
        Mode.Full -> 1000
        Mode.Auto -> if (history.size < 5) 100 else 300
    }
    val depth = when (mode) { Mode.Economy -> 10; Mode.Full -> 32; Mode.Auto -> if (history.size < 5) 10 else 20 }
    val genreWeights = mutableMapOf<String, Double>()
    val genreSource = mutableMapOf<String, Int>()
    val slots = LinkedHashMap<Int, Int>()
    val neighborSum = DoubleArray(cap)
    val neighborBest = DoubleArray(cap)
    val neighborSource = IntArray(cap)
    val contentSum = DoubleArray(cap)
    val contentBest = DoubleArray(cap)
    val contentSource = IntArray(cap)
    var edges = 0
    var visits = 0
    fun slot(id: Int): Int? {
        visits++
        if (id in history || index.genres[id].isNullOrEmpty() || discovery && id in index.head) return null
        return slots[id] ?: if (slots.size < cap) slots.size.also { slots[id] = it } else null
    }
    val useGenre = personal && (method == Method.Genre || method == Method.Hybrid)
    val useNeighbors = personal && index.neighbors.isNotEmpty() && (method == Method.Neighbors || method == Method.Hybrid)
    val useContent = personal && index.similar.isNotEmpty() && (method == Method.Content || method == Method.Hybrid)
    val useFavorites = personal && favorites.isNotEmpty() && method == Method.Hybrid
    val fill = !discovery
    if (useGenre) for ((id, rating) in history) {
        checkpoint()
        val weight = rating - 3
        if (weight == 0.0) continue
        val genres = index.genres.getValue(id)
        for (genre in genres) {
            genreWeights[genre] = (genreWeights[genre] ?: 0.0) + weight / sqrt(genres.size.toDouble())
            if (weight > 0) genreSource.putIfAbsent(genre, id)
        }
    }
    if (useNeighbors || useContent) {
        // Give each liked film its nearest neighbour before visiting the next layer.
        val liked = history.entries.filter { it.value > 3 }
            .sortedWith(compareByDescending<Map.Entry<Int, Double>> { it.value }.thenBy { it.key })
        val rows = (if (useNeighbors) liked.mapNotNull { index.neighbors[it.key] } else emptyList()) +
            (if (useContent) liked.mapNotNull { index.similar[it.key] } else emptyList())
        layers@ for (position in 0 until depth) {
            checkpoint()
            for (row in rows) {
                if (slots.size >= cap) break@layers
                val edge = row.getOrNull(position) ?: continue
                edges++
                slot(edge.target)
            }
        }
    }
    if (useFavorites && fill) for (person in favorites.sorted()) for (id in index.byPerson[person].orEmpty()) {
        if (slots.size >= cap) break
        slot(id)
    }
    if (fill) for (genre in genreWeights.keys.sortedWith(compareByDescending<String> { genreWeights[it] }.thenBy { it })) {
        if (genreWeights.getValue(genre) <= 0) continue
        for (id in index.byGenre[genre].orEmpty()) {
            if (slots.size >= cap) break
            slot(id)
        }
    }
    if (fill) for (film in index.popular) {
        if (slots.size >= cap) break
        slot(film.id)
    }
    // Score the final candidate set using both positive and negative ratings.
    fun accumulate(rows: Map<Int, List<Neighbor>>, sum: DoubleArray, best: DoubleArray, source: IntArray) {
        for ((id, rating) in history) {
            checkpoint()
            val weight = rating - 3
            if (weight == 0.0) continue
            val row = rows[id].orEmpty()
            for (i in 0 until minOf(depth, row.size)) {
                val edge = row[i]
                edges++
                val pos = slots[edge.target] ?: continue
                val contribution = weight * edge.similarity
                sum[pos] += contribution
                if (contribution > best[pos]) { best[pos] = contribution; source[pos] = id }
            }
        }
    }
    if (useNeighbors) accumulate(index.neighbors, neighborSum, neighborBest, neighborSource)
    if (useContent) accumulate(index.similar, contentSum, contentBest, contentSource)
    fun scale(sum: DoubleArray): Double = (0 until slots.size).maxOfOrNull { sum[it] }?.takeIf { it > 0 } ?: 1.0
    val neighborScale = scale(neighborSum)
    val contentScale = scale(contentSum)
    val norm = sqrt(genreWeights.values.sumOf { it * it })
    val hasGenre = useGenre && norm > 0
    val totalWeight = (if (hasGenre) GENRE_WEIGHT else 0.0) + (if (useNeighbors) NEIGHBOR_WEIGHT else 0.0) +
        (if (useContent) CONTENT_WEIGHT else 0.0)
    val top = PriorityQueue(count.coerceAtLeast(1), bestFirst.reversed())
    for ((id, pos) in slots) {
        checkpoint()
        if (discovery) {
            val evidence = (if (useNeighbors) NEIGHBOR_WEIGHT * neighborSum[pos] / neighborScale else 0.0) +
                (if (useContent) CONTENT_WEIGHT * contentSum[pos] / contentScale else 0.0)
            if (evidence <= 0) continue
        }
        val prior = index.popularity.getValue(id)
        var score = if (totalWeight == 0.0) prior else {
            var sum = 0.0
            if (hasGenre) {
                val genres = index.genres.getValue(id)
                sum += GENRE_WEIGHT * (1 + genres.sumOf { genreWeights[it] ?: 0.0 } / (norm * sqrt(genres.size.toDouble()))) / 2
            }
            if (useNeighbors) sum += NEIGHBOR_WEIGHT * neighborSum[pos] / neighborScale
            if (useContent) sum += CONTENT_WEIGHT * contentSum[pos] / contentScale
            sum / totalWeight
        }
        if (useFavorites && index.byId.getValue(id).facts.people.any { it.id in favorites }) score += FAVORITE_BONUS
        val candidate = Candidate(id, pos, score, prior)
        if (top.size < count) top.add(candidate)
        else if (count > 0 && bestFirst.compare(candidate, top.peek()) < 0) {
            top.remove()
            top.add(candidate)
        }
    }
    val picks = top.sortedWith(bestFirst).map { (id, pos, score) ->
        val film = index.byId.getValue(id)
        val genres = index.genres.getValue(id)
        val matching = if (!hasGenre) null else genres.filter { (genreWeights[it] ?: 0.0) > 0 }.maxByOrNull { genreWeights.getValue(it) }
        val similarTo = neighborSource[pos].takeIf { it != 0 }
        val alike = contentSource[pos].takeIf { it != 0 }
        val person = if (useFavorites) film.facts.people.firstOrNull { it.id in favorites } else null
        val basis = similarTo ?: alike ?: genreSource[matching]
        val influenced = hasGenre || neighborSum[pos] != 0.0 || contentSum[pos] != 0.0 || person != null
        val reason = when {
            person != null -> "В фильме ${person.roleLabel.lowercase()} из ваших любимых: ${person.name}."
            similarTo != null -> "По оценкам зрителей фильм похож на «" + index.byId.getValue(similarTo).title + "», который вам понравился."
            alike != null -> "Сюжет, авторы или актёры близки к фильму «" + index.byId.getValue(alike).title + "», который вам понравился."
            matching != null && basis != null -> "Вам понравился фильм «" + index.byId.getValue(basis).title + "». Общий жанр: " + genreLabel(matching).lowercase() + "."
            influenced -> "Место в подборке рассчитано по вашим оценкам и доступным признакам фильма."
            id >= IMPORT_OFFSET -> "Фильм попал в подборку по оценкам зрителей MovieLens."
            else -> "Из стартовой подборки «Кадра»."
        }
        Pick(film, score, reason, basis, matching, similarTo, influenced, alike, person, discovery)
    }
    return Ranking(picks, slots.size, visits, edges, history.size, cap, depth, System.nanoTime() - start, cap * 40L, count)
}

/**
 * The last [slots] places of every page of [PAGE_SIZE] go to [extra] while it lasts, the rest to [main]; a film appears
 * once. When one list runs out the other fills in. A larger [count] is a longer prefix of the same order.
 */
fun <T> blend(main: List<T>, extra: List<T>, count: Int, slots: Int, key: (T) -> Any?): List<T> {
    val out = ArrayList<T>(count)
    val used = HashSet<Any?>()
    var m = 0
    var e = 0
    fun next(list: List<T>, from: Int): Int { var i = from; while (i < list.size && key(list[i]) in used) i++; return i }
    while (out.size < count) {
        e = next(extra, e)
        m = next(main, m)
        val wantExtra = out.size % PAGE_SIZE >= PAGE_SIZE - slots
        val pick = when {
            wantExtra && e < extra.size -> extra[e]
            m < main.size -> main[m]
            e < extra.size -> extra[e]
            else -> break
        }
        out += pick
        used += key(pick)
    }
    return out
}
