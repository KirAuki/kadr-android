package ru.kadr.mobile

import kotlin.math.sqrt

enum class Method(val label: String) { Hybrid("Гибрид"), Genre("Жанры"), Neighbors("Похожие фильмы"), Popularity("Популярность") }

enum class Mode(val label: String) { Auto("Автоматический"), Economy("Экономный"), Full("Расширенный") }

class FilmIndex(val catalog: List<Film>, val neighbors: Map<Int, List<Neighbor>>, val popularity: Map<Int, Double>) {
    val byId = catalog.associateBy { it.id }
    val popular = catalog.sortedWith(compareByDescending<Film> { popularity[it.id] ?: 0.0 }.thenBy { it.id })
    val genres = catalog.associate { it.id to it.genre.split(" · ") }
    val byGenre = popular.flatMap { film -> genres.getValue(film.id).map { it to film.id } }.groupBy({ it.first }, { it.second })
}

data class Pick(val film: Film, val score: Double, val reason: String, val source: Int? = null)
data class Ranking(val picks: List<Pick>, val candidates: Int, val visits: Int, val edges: Int,
                   val history: Int, val limit: Int, val depth: Int, val elapsedNs: Long, val accumulatorBytes: Long)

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
    val numer = DoubleArray(cap)
    val denom = DoubleArray(cap)
    val strongest = DoubleArray(cap)
    val source = IntArray(cap)
    var edges = 0
    var visits = 0
    fun slot(id: Int): Int? {
        visits++
        if (id in history) return null
        return slots[id] ?: if (slots.size < cap) slots.size.also { slots[id] = it } else null
    }
    val useGenre = personal && method in setOf(Method.Genre,Method.Hybrid)
    val useNeighbors = personal && method in setOf(Method.Neighbors,Method.Hybrid)
    if (useGenre || useNeighbors) for ((id, rating) in history) {
        checkpoint()
        val weight = rating - 3
        if (weight == 0) continue
        val genres = index.genres.getValue(id)
        if (useGenre) for (genre in genres) {
            genreWeights[genre] = (genreWeights[genre] ?: 0.0) + weight / sqrt(genres.size.toDouble())
            if (weight > 0) genreSource.putIfAbsent(genre, id)
        }
        if (useNeighbors && weight > 0) for (edge in index.neighbors[id].orEmpty().take(depth)) {
            if (slots.size >= cap) break
            edges++
            slot(edge.target)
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
        for (edge in index.neighbors[id].orEmpty().take(depth)) {
            edges++
            val pos = slots[edge.target] ?: continue
            val contribution = weight * edge.similarity
            numer[pos] += contribution
            denom[pos] += 2 * edge.similarity
            if (contribution > strongest[pos]) { strongest[pos] = contribution; source[pos] = id }
        }
    }
    val norm = sqrt(genreWeights.values.sumOf { it * it })
    val picks = slots.map { (id, pos) ->
        checkpoint()
        val film = index.byId.getValue(id)
        val genres = index.genres.getValue(id)
        val content = if (norm > 0) (1 + genres.sumOf { genreWeights[it] ?: 0.0 } / (norm * sqrt(genres.size.toDouble()))) / 2 else null
        val collab = if (denom[pos] > 0) (1 + numer[pos] / denom[pos]) / 2 else null
        val score = if (content != null && collab != null) (content + collab) / 2 else content ?: collab ?: index.popularity.getValue(id)
        val matching = genres.filter { (genreWeights[it] ?: 0.0) > 0 }.maxByOrNull { genreWeights.getValue(it) }
        val basis = if (source[pos] != 0) source[pos] else genreSource[matching]
        val reason = when {
            source[pos] != 0 -> "По оценкам зрителей фильм похож на «" + index.byId.getValue(source[pos]).title + "», который вам понравился."
            matching != null && basis != null -> "Вам понравился фильм «" + index.byId.getValue(basis).title + "». Общий жанр: " + matching.lowercase() + "."
            content != null || collab != null -> "Место в подборке рассчитано по вашим оценкам и доступным признакам фильма."
            id >= IMPORT_OFFSET -> "Стартовая подборка по популярности в обучающей части MovieLens."
            else -> "Из стартовой подборки «Кадра»."
        }
        Pick(film, score, reason, basis)
    }.sortedWith(compareByDescending<Pick> { it.score }.thenBy { it.film.id }).take(10)
    return Ranking(picks, slots.size, visits, edges, history.size, cap, depth, System.nanoTime()-start, cap * 28L)
}
