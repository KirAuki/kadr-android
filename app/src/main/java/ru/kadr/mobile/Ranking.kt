package ru.kadr.mobile

import kotlin.math.sqrt
import java.util.PriorityQueue

const val RANKING_VERSION = "kadr-rank-2"

enum class Method(val label: String) { Hybrid("Гибрид"), Genre("Жанры"), Neighbors("Похожие фильмы"), Popularity("Популярность") }

enum class Mode(val label: String, val description: String) {
    Auto("Автоматически", "Приложение выбирает объём поиска."),
    Economy("Экономный", "Рассматривать меньше вариантов."),
    Full("Расширенный", "Рассматривать больше вариантов.")
}

class FilmIndex(val catalog: List<Film>, val neighbors: Map<Int, List<Neighbor>>, val popularity: Map<Int, Double>) {
    val byId = catalog.associateBy { it.id }
    val popular = catalog.sortedWith(compareByDescending<Film> { popularity[it.id] ?: 0.0 }.thenBy { it.id })
    val genres = catalog.associate { it.id to it.genre.split(" · ") }
    val byGenre = popular.flatMap { film -> genres.getValue(film.id).map { it to film.id } }.groupBy({ it.first }, { it.second })
}

/**
 * One recommended film. [source] is the rated film shown as the basis. [genre] is set only when the genre
 * component contributed positively, [similarTo] only when the neighbour component did. [personal] is false
 * when no rating influenced the score, so the pick is explained by popularity alone.
 */
data class Pick(val film: Film, val score: Double, val reason: String, val source: Int? = null,
                val genre: String? = null, val similarTo: Int? = null, val personal: Boolean = false)
data class Ranking(val picks: List<Pick>, val candidates: Int, val visits: Int, val edges: Int,
                   val history: Int, val limit: Int, val depth: Int, val elapsedNs: Long, val accumulatorBytes: Long)

private data class Candidate(val id: Int, val slot: Int, val score: Double, val prior: Double)
private val bestFirst = compareByDescending<Candidate> { it.score }.thenByDescending { it.prior }.thenBy { it.id }

fun rank(index: FilmIndex, ratings: Map<Int, Int>, personal: Boolean, mode: Mode,
         method: Method = Method.Hybrid, checkpoint: () -> Unit = {}): Ranking {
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
    val weightedRatings = DoubleArray(cap)
    val support = DoubleArray(cap)
    val strongest = DoubleArray(cap)
    val source = IntArray(cap)
    var edges = 0
    var visits = 0
    fun slot(id: Int): Int? {
        visits++
        if (id in history) return null
        return slots[id] ?: if (slots.size < cap) slots.size.also { slots[id] = it } else null
    }
    val useGenre = personal && (method == Method.Genre || method == Method.Hybrid)
    val useNeighbors = personal && index.neighbors.isNotEmpty() && (method == Method.Neighbors || method == Method.Hybrid)
    if (useGenre) for ((id, rating) in history) {
        checkpoint()
        val weight = rating - 3
        if (weight == 0) continue
        val genres = index.genres.getValue(id)
        for (genre in genres) {
            genreWeights[genre] = (genreWeights[genre] ?: 0.0) + weight / sqrt(genres.size.toDouble())
            if (weight > 0) genreSource.putIfAbsent(genre, id)
        }
    }
    if (useNeighbors) {
        // Give each liked film its nearest neighbor before visiting the next layer.
        val liked = history.entries.filter { it.value > 3 }
            .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
            .mapNotNull { index.neighbors[it.key] }
        layers@ for (position in 0 until depth) {
            checkpoint()
            for (row in liked) {
                if (slots.size >= cap) break@layers
                val edge = row.getOrNull(position) ?: continue
                edges++
                slot(edge.target)
            }
        }
    }
    for (genre in genreWeights.keys.sortedWith(compareByDescending<String> { genreWeights[it] }.thenBy { it })) {
        if (genreWeights.getValue(genre) <= 0) continue
        for (id in index.byGenre[genre].orEmpty()) {
            if (slots.size >= cap) break
            slot(id)
        }
    }
    for (film in index.popular) {
        if (slots.size >= cap) break
        slot(film.id)
    }
    // Score the final candidate set using both positive and negative ratings.
    if (useNeighbors) for ((id, rating) in history) {
        checkpoint()
        val weight = rating - 3
        if (weight == 0) continue
        val row = index.neighbors[id].orEmpty()
        for (i in 0 until minOf(depth, row.size)) {
            val edge = row[i]
            edges++
            val pos = slots[edge.target] ?: continue
            val contribution = weight * edge.similarity
            weightedRatings[pos] += (rating / 5.0) * edge.similarity
            support[pos] += edge.similarity
            if (contribution > strongest[pos]) { strongest[pos] = contribution; source[pos] = id }
        }
    }
    val norm = sqrt(genreWeights.values.sumOf { it * it })
    val top = PriorityQueue(10, bestFirst.reversed())
    for ((id, pos) in slots) {
        checkpoint()
        val genres = index.genres.getValue(id)
        val content = if (norm > 0) (1 + genres.sumOf { genreWeights[it] ?: 0.0 } / (norm * sqrt(genres.size.toDouble()))) / 2 else null
        val prior = index.popularity.getValue(id)
        // One prior observation on the same 0..1 scale as the training mean.
        val neighbors = (prior + weightedRatings[pos]) / (1 + support[pos])
        val score = when {
            content != null && useNeighbors -> (content + neighbors) / 2
            content != null -> content
            else -> neighbors
        }
        val candidate = Candidate(id, pos, score, prior)
        if (top.size < 10) top.add(candidate)
        else if (bestFirst.compare(candidate, top.peek()) < 0) {
            top.remove()
            top.add(candidate)
        }
    }
    val picks = top.sortedWith(bestFirst).map { (id, pos, score) ->
        val film = index.byId.getValue(id)
        val genres = index.genres.getValue(id)
        val matching = genres.filter { (genreWeights[it] ?: 0.0) > 0 }.maxByOrNull { genreWeights.getValue(it) }
        val basis = if (source[pos] != 0) source[pos] else genreSource[matching]
        val reason = when {
            source[pos] != 0 -> "По оценкам зрителей фильм похож на «" + index.byId.getValue(source[pos]).title + "», который вам понравился."
            matching != null && basis != null -> "Вам понравился фильм «" + index.byId.getValue(basis).title + "». Общий жанр: " + genreLabel(matching).lowercase() + "."
            norm > 0 || support[pos] > 0 -> "Место в подборке рассчитано по вашим оценкам и доступным признакам фильма."
            id >= IMPORT_OFFSET -> "Фильм попал в подборку по оценкам зрителей MovieLens."
            else -> "Из стартовой подборки «Кадра»."
        }
        Pick(film, score, reason, basis, matching, source[pos].takeIf { it != 0 }, norm > 0 || support[pos] > 0)
    }
    return Ranking(picks, slots.size, visits, edges, history.size, cap, depth, System.nanoTime()-start, cap * 28L)
}
