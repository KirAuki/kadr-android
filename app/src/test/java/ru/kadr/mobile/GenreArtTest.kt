package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test

class GenreArtTest {
    @Test fun allMovieLensGenresHaveSeparateOfflineArtworkAndDemoKeepsItsOwn() {
        val keys = "Action|Adventure|Animation|Children's|Comedy|Crime|Documentary|Drama|Fantasy|Film-Noir|Horror|Musical|Mystery|Romance|Sci-Fi|Thriller|War|Western".split('|')
        val movie = Film(IMPORT_OFFSET + 1, "Toy Story", 1995, "Animation · Children's · Comedy", 0, "")
        val images = keys.map { posterResource(movie.copy(genre = it)) }
        assertEquals(18, images.distinct().size)
        assertFalse(0 in images)
        assertEquals("1995 · Анимация", movie.metadata(compact = true))
        assertEquals("1995 · Анимация · Детский · Комедия", movie.metadata())
        assertEquals(R.drawable.art_animation, posterResource(movie))
        assertEquals(films.first().cover, posterResource(films.first()))
        assertNotEquals(0, posterResource(movie.copy(genre = "Other")))
    }
}
