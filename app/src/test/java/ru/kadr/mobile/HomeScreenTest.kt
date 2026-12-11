package ru.kadr.mobile

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

class HomeScreenTest {
    private fun pick(id: Int, minutes: Int?, score: Double) =
        Pick(Film(id, "Фильм $id", 2000, "Drama", "", facts = FilmFacts(minutes = minutes)), score, "")

    private val picks = listOf(pick(1, 150, 0.9), pick(2, 95, 0.8), pick(3, null, 0.7), pick(4, 88, 0.6), pick(5, 120, 0.5))

    @Test fun anyTimeKeepsTheWholeRankingInOrder() {
        assertEquals(listOf(1, 2, 3, 4, 5), fitting(picks, null).map { it.film.id })
    }

    @Test fun limitSelectsWithoutReordering() {
        assertEquals(listOf(2, 4, 5), fitting(picks, 120).map { it.film.id })
        assertEquals(listOf(4), fitting(picks, 90).map { it.film.id })
    }

    @Test fun unknownLengthNeverPassesALimit() {
        assertEquals(emptyList<Int>(), fitting(listOf(pick(3, null, 1.0)), 600).map { it.film.id })
    }

    @Test fun filterOptionsMatchTheirLabels() {
        assertEquals(listOf("Любое время" to null, "До 2 ч" to 120, "До 1,5 ч" to 90), timeLimits)
    }

    @Test fun subtitleNamesTheClockAndTheSource() {
        val now = LocalTime.of(20, 5)
        assertEquals("Сейчас 20:05 · популярное для начала", homeSubtitle(now, starting = true, updating = false))
        assertEquals("Сейчас 20:05 · по вашим оценкам", homeSubtitle(now, starting = false, updating = false))
        assertEquals("Сейчас 20:05 · обновляем подборку…", homeSubtitle(now, starting = false, updating = true))
    }
}
