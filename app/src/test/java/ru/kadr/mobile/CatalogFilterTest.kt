package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test

class CatalogFilterTest {
    private val index = FilmIndex(listOf(
        Film(1, "Альфа", 1990, "Drama", 0, ""),
        Film(2, "Бета", 1995, "Comedy · Drama", 0, ""),
        Film(3, "Гамма", 1999, "Thriller", 0, ""),
        Film(4, "Ёлка", 2005, "Comedy", 0, ""),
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
}
