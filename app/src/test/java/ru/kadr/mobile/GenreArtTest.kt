package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test

class GenreArtTest {
    @Test fun searchMatchesLocalizedAndOriginalNamesAndRatingsUseActualVotes() {
        val film = Film(IMPORT_OFFSET + 858, "Крёстный отец", 1972, "Drama", 0, "", "Godfather, The")
        assertTrue("крестный отец" in film.searchableTitle)
        assertTrue("the godfather" in film.searchableTitle)
        assertEquals("The Film (alternate title)", displayCatalogTitle("Film, The (alternate title)"))
        assertNull(FilmFacts(votes = listOf(0, 0, 0, 0, 0)).average)
        val votes = FilmFacts(votes = listOf(0, 0, 1, 0, 3))
        assertEquals(4, votes.voteCount)
        assertEquals(4.5, votes.average!!, 1e-12)
    }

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
