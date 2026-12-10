package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.json.JSONArray
import java.io.File

class RankingTest {
    private fun movie(id: Int) = Film(id, "Film $id", 2000, "Drama", 0, "")

    @Test fun demoUsesRealEvidenceAndExcludesRatedFilms() {
        val index = FilmIndex(films,emptyMap(),films.associate { it.id to 1.0/it.id })
        val result = rank(index,mapOf(3 to 5.0),true,Mode.Auto)
        assertEquals(8,result.picks.first().film.id)
        assertEquals(3,result.picks.first().source)
        assertFalse(result.picks.any { it.film.id == 3 })
        assertEquals(1,rank(index,mapOf(3 to 5.0),false,Mode.Auto).picks.first().film.id)
    }

    @Test fun similarityStrengthAndNegativeRatingsAffectScores() {
        val index = FilmIndex((1..4).map(::movie), mapOf(1 to listOf(
            Neighbor(1, 0, 3, 0.9), Neighbor(1, 1, 2, 0.1)
        )), (1..4).associateWith { 0.6 })
        fun picks(rating: Double, method: Method) = rank(index, mapOf(1 to rating), true, Mode.Auto, method).picks
        // kadr-rank-3/4: Σ(rating − 3)·similarity, divided by the largest positive sum in the pool.
        val liked = picks(5.0, Method.Neighbors)
        assertEquals(listOf(3, 2, 4), liked.map { it.film.id })
        assertEquals(1.0, liked.first().score, 1e-12)
        assertEquals(0.2 / 1.8, liked[1].score, 1e-12)
        assertEquals(1, liked.first().source)
        val disliked = picks(1.0, Method.Neighbors)
        assertEquals(listOf(4, 2, 3), disliked.map { it.film.id })
        assertEquals(-1.8, disliked.last().score, 1e-12)
        assertTrue(disliked.all { it.source == null })
        // Every film is a drama, so the genre component is 1 for all of them.
        val hybrid = picks(5.0, Method.Hybrid)
        assertEquals((GENRE_WEIGHT + NEIGHBOR_WEIGHT) / (GENRE_WEIGHT + NEIGHBOR_WEIGHT), hybrid.first().score, 1e-12)
        assertEquals(GENRE_WEIGHT / (GENRE_WEIGHT + NEIGHBOR_WEIGHT), hybrid.last().score, 1e-12)
    }

    @Test fun explanationListsOnlyContributingComponents() {
        val catalog = listOf(Film(1, "Liked", 2000, "Drama", 0, ""), Film(2, "Close", 2000, "Comedy", 0, ""),
            Film(3, "Same genre", 2000, "Drama", 0, ""), Film(4, "Other", 2000, "Horror", 0, ""))
        val index = FilmIndex(catalog, mapOf(1 to listOf(Neighbor(1, 0, 2, 0.8))), (1..4).associateWith { 0.5 })
        val picks = rank(index, mapOf(1 to 5.0), true, Mode.Auto).picks.associateBy { it.film.id }
        assertEquals(1, picks.getValue(2).similarTo)
        assertNull(picks.getValue(2).genre)
        assertEquals("Drama", picks.getValue(3).genre)
        assertNull(picks.getValue(3).similarTo)
        val other = picks.getValue(4)
        assertTrue(other.personal && other.genre == null && other.similarTo == null)
        assertEquals("Подобран по вашим оценкам", shortReason(other))
        assertEquals("Похож на «Liked»", shortReason(picks.getValue(2)) { index.byId[it]?.title })
        val cold = rank(index, emptyMap(), true, Mode.Auto).picks
        assertTrue(cold.none { it.personal || it.genre != null || it.similarTo != null })
        assertEquals("Нравится многим зрителям", shortReason(cold.first()))
    }

    @Test fun coldNeutralDisabledAndExhaustedProfiles() {
        val index = FilmIndex((1..12).map(::movie), emptyMap(), (1..12).associateWith { if (it >= 5) 0.8 else 0.4 })
        val neutral = mapOf(1 to 3.0, 99 to 5.0)
        val ranking = rank(index, neutral, true, Mode.Auto)
        assertEquals(1, ranking.history)
        assertEquals(10, ranking.picks.size)
        assertEquals(listOf(5, 6, 7, 8, 9, 10, 11, 12, 2, 3), ranking.picks.map { it.film.id })
        assertTrue(ranking.picks.all { it.source == null })
        assertEquals(ranking.picks, rank(index, mapOf(1 to 5.0), false, Mode.Full).picks)
        assertEquals(100, rank(index, (1..4).associateWith { 4.0 }, true, Mode.Auto).limit)
        assertEquals(300, rank(index, (1..5).associateWith { 4.0 }, true, Mode.Auto).limit)
        val empty = rank(index, (1..12).associateWith { 3.0 }, true, Mode.Auto)
        assertEquals(0, empty.candidates)
        assertTrue(empty.picks.isEmpty())
    }

    @Test fun cappedCandidateSetIncludesNearestNeighborsFromLaterSources() {
        val sources = 1..11
        val rows = sources.associateWith { id -> (0 until 10).map { position ->
            Neighbor(id, position, 1000 + (id - 1) * 10 + position, if (position == 0 && id == 11) 1.0 else 0.1)
        } }
        val ids = sources.toList() + rows.values.flatten().map { it.target }
        val index = FilmIndex(ids.map(::movie), rows, ids.associateWith { 0.4 })
        val result = rank(index, sources.associateWith { 5.0 }, true, Mode.Economy, Method.Neighbors)
        assertEquals(100, result.candidates)
        assertEquals(1100, result.picks.first().film.id)
        assertEquals(11, result.picks.first().source)
        assertEquals(result.picks, rank(index, sources.reversed().associateWith { 5.0 }, true, Mode.Economy, Method.Neighbors).picks)
    }

    @Test fun pagesExtendTheSameOrderUntilThePoolIsExhausted() {
        val index = FilmIndex((1..40).map(::movie), mapOf(1 to (2..40).mapIndexed { p, t -> Neighbor(1, p, t, 1.0 / t) }),
            (1..40).associateWith { 0.5 })
        val first = rank(index, mapOf(1 to 5.0), true, Mode.Economy)
        val two = rank(index, mapOf(1 to 5.0), true, Mode.Economy, count = 2 * PAGE_SIZE)
        assertEquals(first.picks, two.picks.take(PAGE_SIZE))
        assertEquals(2 * PAGE_SIZE, two.picks.size)
        assertFalse(two.exhausted)
        val all = rank(index, mapOf(1 to 5.0), true, Mode.Economy, count = 10 * PAGE_SIZE)
        assertEquals(39, all.picks.size)
        assertTrue(all.exhausted)
    }

    @Test fun contentEdgesExplainAndRankOnTheirOwn() {
        val catalog = listOf(Film(1, "Liked", 2000, "Drama", 0, ""), Film(2, "Same plot", 2000, "Comedy", 0, ""),
            Film(3, "Other", 2000, "Comedy", 0, ""))
        val index = FilmIndex(catalog, emptyMap(), (1..3).associateWith { 0.5 }, mapOf(1 to listOf(Neighbor(1, 0, 2, 0.7))))
        val picks = rank(index, mapOf(1 to 5.0), true, Mode.Auto, Method.Content).picks
        assertEquals(listOf(2, 3), picks.map { it.film.id })
        assertEquals(1, picks.first().alike)
        assertNull(picks.first().similarTo)
        assertEquals("Сюжет и люди как в «Liked»", shortReason(picks.first()) { index.byId[it]?.title })
        assertTrue(rank(index, mapOf(1 to 5.0), true, Mode.Auto, Method.Neighbors).picks.none { it.alike != null })
    }

    @Test fun favouritePeopleLiftTheirFilmsOnlyInTheHybrid() {
        val star = Credit("Q1", "Star", Role.Actor)
        val catalog = (1..12).map { Film(it, "Film $it", 2000, "Drama", 0, "",
            facts = FilmFacts(people = if (it == 12) listOf(star) else emptyList())) }
        val index = FilmIndex(catalog, emptyMap(), (1..12).associateWith { 1.0 - it / 100.0 })
        val plain = rank(index, emptyMap(), true, Mode.Auto)
        assertFalse(plain.picks.any { it.film.id == 12 })
        val lifted = rank(index, emptyMap(), true, Mode.Auto, favorites = setOf("Q1"))
        assertEquals(12, lifted.picks.first().film.id)
        assertEquals(star, lifted.picks.first().person)
        assertEquals("Актёр: Star ♥", shortReason(lifted.picks.first()))
        assertEquals(plain.picks, rank(index, emptyMap(), true, Mode.Auto, Method.Genre, favorites = setOf("Q1")).picks)
    }

    @Test fun notInterestedCountsAsAMildDislikeAndLeavesTheSelection() {
        val index = FilmIndex((1..5).map(::movie), emptyMap(), (1..5).associateWith { 0.5 })
        val lib = Library(index, emptySet(), mapOf(1 to 5.0), true, Mode.Auto, "v", hiddenOrder = listOf(2, 1, 99))
        assertEquals(mapOf(1 to 5.0, 2 to 2.0), lib.rankingHistory)
        assertTrue(rank(index, lib.rankingHistory, true, Mode.Auto).picks.none { it.film.id == 2 })
    }

    @Test fun halfStarsCountByTheirDistanceFromThree() {
        val index = FilmIndex((1..4).map(::movie), mapOf(1 to listOf(Neighbor(1, 0, 3, 0.5)), 2 to listOf(Neighbor(2, 0, 3, 0.5))),
            (1..4).associateWith { 0.5 })
        // 3.5 is a mild like: its neighbour gets half the evidence of a 4, and the film is a source of candidates.
        val mild = rank(index, mapOf(1 to 3.5), true, Mode.Auto, Method.Neighbors)
        assertEquals(3, mild.picks.first().film.id)
        assertEquals(1, mild.picks.first().similarTo)
        val both = rank(index, mapOf(1 to 3.5, 2 to 2.5), true, Mode.Auto, Method.Neighbors)
        // +0.5·0.5 − 0.5·0.5 = 0: the like and the dislike cancel out.
        assertEquals(0.0, both.picks.single { it.film.id == 3 }.score, 1e-12)
        assertEquals(4.5, halfStars(4.4), 0.0)
        assertEquals(0.5, halfStars(0.3), 0.0)
        assertEquals(0.0, halfStars(-1.0), 0.0)
        assertEquals(5.0, halfStars(7.0), 0.0)
    }

    @Test fun filmsWithoutGenresAreNeverRecommended() {
        val catalog = listOf(Film(1, "Liked", 2000, "Drama", 0, ""), Film(2, "No genre", 2000, "", 0, ""),
            Film(3, "Drama", 2000, "Drama", 0, ""))
        val index = FilmIndex(catalog, mapOf(1 to listOf(Neighbor(1, 0, 2, 0.9), Neighbor(1, 1, 3, 0.1))),
            mapOf(1 to 0.5, 2 to 0.99, 3 to 0.1))
        assertEquals(emptyList<String>(), index.genres.getValue(2))
        for (method in Method.entries) for (mode in Mode.entries) {
            val picks = rank(index, mapOf(1 to 5.0), true, mode, method).picks
            assertTrue("$mode / $method", picks.none { it.film.id == 2 })
        }
        assertTrue(rank(index, emptyMap(), false, Mode.Full).picks.none { it.film.id == 2 })
        // As a rated film it still supplies its neighbours.
        val index2 = FilmIndex(catalog, mapOf(2 to listOf(Neighbor(2, 0, 3, 0.4))), mapOf(1 to 0.9, 2 to 0.5, 3 to 0.1))
        assertEquals(3, rank(index2, mapOf(2 to 5.0), true, Mode.Auto, Method.Neighbors).picks.first().film.id)
    }

    private fun counted(id: Int, votes: Int) = Film(id, "Film $id", 2000, "Drama", 0, "", facts = FilmFacts(votes = listOf(votes)))

    @Test fun headHoldsTheMostRatedFilmsWithEightyPercentOfRatings() {
        // 50 + 30 = 80 of 100 ratings.
        val index = FilmIndex(listOf(counted(1, 50), counted(2, 30), counted(3, 15), counted(4, 5)), emptyMap(),
            (1..4).associateWith { 0.5 })
        assertEquals(setOf(1, 2), index.head)
        assertEquals(emptySet<Int>(), FilmIndex((1..3).map(::movie), emptyMap(), (1..3).associateWith { 0.5 }).head)
    }

    @Test fun discoveriesAreRecommendedFilmsOutsideTheHead() {
        // Film 1 is liked; its edges reach head film 2, tail films 3 and 4; film 5 is only reachable by popularity.
        val index = FilmIndex(listOf(counted(1, 900), counted(2, 1000), counted(3, 40), counted(4, 30), counted(5, 30)),
            mapOf(1 to listOf(Neighbor(1, 0, 2, 0.9), Neighbor(1, 1, 3, 0.5), Neighbor(1, 2, 4, 0.2)),
                6 to listOf(Neighbor(6, 0, 4, 0.9))),
            (1..5).associateWith { 0.5 } + (6 to 0.5))
        assertEquals(setOf(1, 2), index.head)
        val found = rank(index, mapOf(1 to 5.0), true, Mode.Auto, discovery = true)
        assertEquals(listOf(3, 4), found.picks.map { it.film.id })
        assertTrue(found.picks.all { it.discovery })
        assertTrue(found.exhausted)
        // A disliked film's edges are evidence against, so nothing is recommended.
        assertEquals(emptyList<Pick>(), rank(index, mapOf(1 to 1.0), true, Mode.Auto, discovery = true).picks)
        assertEquals(emptyList<Pick>(), rank(index, mapOf(1 to 5.0), false, Mode.Auto, discovery = true).picks)
    }

    @Test fun blendGivesTheLastPlacesOfEveryPageToDiscoveries() {
        val main = (1..40).toList()
        val extra = listOf(101, 25, 102, 3)
        val one = blend(main, extra, 30, 1) { it }
        // Film 25 takes the slot of page 2, so the regular list skips it on page 3.
        assertEquals((1..9) + 101 + (10..18) + 25 + (19..24) + (26..28) + 102, one)
        assertEquals(one.take(10), blend(main, extra, 10, 1) { it })
        // Film 3 already holds a regular place and is not repeated.
        assertEquals((1..8) + listOf(101, 25) + (9..16) + 102 + 17, blend(main, extra, 20, 2) { it })
        // An exhausted list is replaced by the other one.
        assertEquals(listOf(1, 2, 101, 25, 102, 3), blend(listOf(1, 2), extra, 10, 1) { it })
        assertEquals(main.take(10), blend(main, emptyList(), 10, 3) { it })
    }

    @Test fun realPackageMatchesIndependentPythonReference() {
        val local = listOf(File("../research/local"),File("research/local")).firstOrNull { File(it,"parity.json").isFile }
        assumeTrue("Run research/prepare32.mjs and research/evaluate.py first",local != null)
        val pack = File(local, CATALOG_ASSET).inputStream().use(::readCatalog)
        val known = pack.movies.mapTo(HashSet()) { it.id }
        val similar = listOf(File("src/main/assets/film-similar.json"), File("app/src/main/assets/film-similar.json"))
            .firstOrNull { it.isFile }?.inputStream()?.use { parseSimilar(it, known) }.orEmpty()
        // Rating counts define the head that discoveries leave out.
        val stats = org.json.JSONObject(File(local, STATS_ASSET).readText()).getJSONObject("votes")
        fun votes(id: Int) = stats.optJSONArray((id - IMPORT_OFFSET).toString())?.let { row -> List(row.length(), row::getInt) }.orEmpty()
        val index = FilmIndex(pack.movies.map { Film(it.id,it.title,it.year,it.genre,0,"", facts = FilmFacts(votes = votes(it.id))) },
            pack.edges.groupBy { it.source },pack.movies.associate { it.id to it.popularity }, similar)
        val cases = JSONArray(File(local,"parity.json").readText())
        assertTrue(cases.length() >= 2)
        for (i in 0 until cases.length()) {
            val row=cases.getJSONObject(i)
            assertEquals(RANKING_VERSION, row.getString("rank_version"))
            val h=row.getJSONArray("history")
            val history=(0 until h.length()).associate {
                val pair=h.getJSONArray(it)
                (pair.getInt(0)+IMPORT_OFFSET) to pair.getDouble(1)
            }
            val runs = row.getJSONArray("runs")
            assertEquals(Mode.entries.size * (Method.entries.size + 3), runs.length())
            for (j in 0 until runs.length()) {
                val run = runs.getJSONObject(j)
                val mode = Mode.valueOf(run.getString("mode"))
                val method = Method.valueOf(run.getString("method"))
                val discovery = run.optBoolean("discovery")
                val result = rank(index, history, true, mode, method, count = run.optInt("count", PAGE_SIZE), discovery = discovery)
                val top = run.getJSONArray("top")
                val case = "profile $i / $mode / $method" + if (discovery) " / discovery" else ""
                if (discovery) assertTrue(case, result.picks.none { it.film.id in index.head })
                assertEquals(case, run.getInt("candidates"), result.candidates)
                assertEquals(case, top.length(), result.picks.size)
                result.picks.forEachIndexed { k, pick ->
                    val expected = top.getJSONArray(k)
                    assertEquals(case, expected.getInt(0) + IMPORT_OFFSET, pick.film.id)
                    assertEquals(case, expected.getDouble(1), pick.score, 1e-10)
                }
            }
        }
    }
}
