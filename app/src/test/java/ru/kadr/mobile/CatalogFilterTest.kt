package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test

class CatalogFilterTest {
    private val index = FilmIndex(listOf(
        Film(1, "Альфа", 1990, "Drama", ""),
        Film(2, "Бета", 1995, "Comedy · Drama", ""),
        Film(3, "Гамма", 1999, "Thriller", ""),
        Film(4, "Ёлка", 2005, "Comedy", ""),
    ), emptyMap(), (1..4).associateWith { 0.5 })

    private fun ids(filter: CatalogFilter, query: String = "", rated: Set<Int> = emptySet()) =
        filterCatalog(index, query, filter, rated).map { it.id }

    @Test fun genresJoinWithOrOtherConditionsWithAnd() {
        assertEquals(listOf(1, 2, 3), ids(CatalogFilter(listOf("Drama", "Thriller"))))
        assertEquals(listOf(2, 3), ids(CatalogFilter(listOf("Drama", "Thriller"), from = "1995")))
        assertEquals(listOf(3), ids(CatalogFilter(listOf("Drama", "Thriller"), from = "1995", hideRated = true), rated = setOf(2)))
        assertEquals(listOf(4), ids(CatalogFilter(), query = "елка"))
        assertEquals(emptyList<Int>(), ids(CatalogFilter(listOf("Thriller")), query = "альфа"))
    }

    @Test fun sortOrdersAndPeopleSearch() {
        val director = Credit("Q7", "Ёжиков Пётр", Role.Director)
        val films = listOf(
            Film(1, "Бета", 1990, "Drama", "", facts = FilmFacts(votes = listOf(0, 0, 0, 0, 5))),
            Film(2, "Альфа", 2005, "Drama", "", facts = FilmFacts(votes = listOf(0, 0, 0, 0, 50), people = listOf(director))),
            Film(3, "Гамма", 0, "Drama", ""))
        val index = FilmIndex(films, emptyMap(), mapOf(1 to 0.9, 2 to 0.4, 3 to 0.6))
        fun order(sort: Sort) = filterCatalog(index, "", CatalogFilter(sort = sort), emptySet()).map { it.id }
        assertEquals(listOf(2, 1, 3), order(Sort.Popular))
        assertEquals(listOf(1, 3, 2), order(Sort.Rated))
        assertEquals(listOf(2, 1, 3), order(Sort.Newest))
        assertEquals(listOf(1, 2, 3), order(Sort.Oldest))
        assertEquals(listOf(2, 1, 3), order(Sort.Title))
        // «е» and «ё» match each other, and a person's name finds their films.
        assertEquals(listOf(2), filterCatalog(index, "ежиков", CatalogFilter(), emptySet()).map { it.id })
    }

    @Test fun countAndValidation() {
        assertEquals(0, CatalogFilter().count)
        assertEquals(4, CatalogFilter(listOf("Drama", "Comedy"), "1990", "1999", true).count)
        assertEquals(1, CatalogFilter(to = "2000").count)
        assertNull(CatalogFilter(from = "1990", to = "1990").yearError())
        assertNotNull(CatalogFilter(from = "199").yearError())
        assertNotNull(CatalogFilter(from = "2024", to = "2020").yearError())
        assertEquals("1990–1999", CatalogFilter(from = "1990", to = "1999").yearLabel)
    }

    @Test fun russianPlural() {
        assertEquals("1 фильм", plural(1, "фильм", "фильма", "фильмов"))
        assertEquals("3883 фильма", plural(3883, "фильм", "фильма", "фильмов"))
        assertEquals("11 фильмов", plural(11, "фильм", "фильма", "фильмов"))
        assertEquals("112 фильмов", plural(112, "фильм", "фильма", "фильмов"))
        assertEquals("21 фильм", plural(21, "фильм", "фильма", "фильмов"))
    }

    @Test fun filmCountGroupsDigitsFromTenThousand() {
        assertEquals("45 фильмов", filmCount(45))
        assertEquals("1 фильм", filmCount(1))
        assertEquals("3883 фильма", filmCount(3883))
        assertEquals("11\u00A0198 фильмов", filmCount(11198))
        assertEquals("100\u00A0001 фильм", filmCount(100001))
    }

    @Test fun genreTilesBiggestFirstWithoutRepeatedPosters() {
        val tiles = genreTiles(index)
        // Drama and Comedy have two films each, Thriller one; the sort is stable, so Drama (first seen) leads.
        assertEquals(listOf(Genre.Drama, Genre.Comedy, Genre.Thriller), tiles.map { it.first })
        val posters = tiles.mapNotNull { it.second?.id }
        assertEquals(posters.distinct(), posters)
        val withImax = FilmIndex(listOf(Film(1, "А", 2000, "IMAX · Drama", ""), Film(2, "Б", 2000, "Action", "")),
            emptyMap(), mapOf(1 to 0.5, 2 to 0.5))
        assertFalse(genreTiles(withImax).any { it.first.key == "IMAX" })
        assertEquals(listOf("Drama", "Action", "IMAX").sortedWith(compareBy<String> { it == "IMAX" }.thenBy(::genreLabel)),
            filterGenres(withImax))
        assertEquals("IMAX", filterGenres(withImax).last())
    }
}
