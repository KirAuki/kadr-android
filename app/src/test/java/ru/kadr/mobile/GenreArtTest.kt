package ru.kadr.mobile

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class GenreArtTest {
    @Test fun searchMatchesLocalizedAndOriginalNamesAndRatingsUseActualVotes() {
        val film = Film(IMPORT_OFFSET + 858, "Крёстный отец", 1972, "Drama", "", "Godfather, The")
        assertTrue("крестный отец" in film.searchableTitle)
        assertTrue("the godfather" in film.searchableTitle)
        assertEquals("The Film (alternate title)", displayCatalogTitle("Film, The (alternate title)"))
        assertNull(FilmFacts(votes = listOf(0, 0, 0, 0, 0)).average)
        val votes = FilmFacts(votes = listOf(0, 0, 1, 0, 3))
        assertEquals(4, votes.voteCount)
        assertEquals(4.5, votes.average!!, 1e-12)
    }

    @Test fun mainGenreFollowsPriorityNotTheFilmId() {
        val movie = Film(IMPORT_OFFSET + 1, "Toy Story", 1995, "Animation · Children's · Comedy", "")
        assertEquals(Genre.Animation, movie.mainGenre())
        assertEquals("1995 · Анимация", movie.metadata(compact = true))
        assertEquals("1995 · Анимация · Детский · Комедия", movie.metadata())
        // 0.7 picked the genre by id modulo: Pulp Fiction (296) came out as a comedy.
        val pulp = Film(IMPORT_OFFSET + 296, "Криминальное чтиво", 1994, "Comedy · Crime · Drama · Thriller", "")
        assertEquals("1994 · Криминал", pulp.metadata(compact = true))
        assertEquals(Genre.Children, movie.copy(genre = "Children").mainGenre())
        assertNull(movie.copy(genre = "Other").mainGenre())
        assertEquals("1995 · Other", movie.copy(genre = "Other").metadata(compact = true))
    }

    @Test fun everyMovieLensGenreHasALabelAndACoverToneReadableWithMainText() {
        val keys = "Action|Adventure|Animation|Children's|Comedy|Crime|Documentary|Drama|Fantasy|Film-Noir|Horror|Musical|Mystery|Romance|Sci-Fi|Thriller|War|Western".split('|')
        val genres = keys.map { Genre.byKey.getValue(it) }
        assertEquals(18, genres.distinct().size)
        assertEquals(18, genres.map { it.tone }.distinct().size)
        for (genre in genres) assertTrue("${genre.label}: ${contrast(TextMain, genre.tone)}", contrast(TextMain, genre.tone) >= 7.0)
    }

    @Test fun monogramTakesTheFirstLettersOfTwoWords() {
        assertEquals("УП", monogram("Унесённые призраками"))
        assertEquals("Ф", monogram("Фарго"))
        assertEquals("ЧП", monogram("Человек-паук: Через вселенные"))
        assertEquals("?", monogram("…"))
    }

    private fun contrast(a: Color, b: Color): Double {
        fun channel(c: Float) = if (c <= 0.04045f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        fun luminance(c: Color) = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }
}
