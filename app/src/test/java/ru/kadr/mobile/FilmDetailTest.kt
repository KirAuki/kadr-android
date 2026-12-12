package ru.kadr.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class FilmDetailTest {
    @Test fun halfStarsCountTowardsTheStarAbove() {
        // MovieLens grades 0,5 … 5 in ten steps.
        val facts = FilmFacts(votes = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10))
        assertEquals(listOf(1 + 2, 3 + 4, 5 + 6, 7 + 8, 9 + 10), starBuckets(facts))
        assertEquals(facts.voteCount, starBuckets(facts).sum())
    }

    @Test fun voteCountGroupsThousandsAndAgreesWithTheNumber() {
        fun spaced(n: Int) = voteCountLabel(n).replace(' ', ' ').replace(' ', ' ')
        assertEquals("78 684 оценки", spaced(78684))
        assertEquals("1 оценка", spaced(1))
        assertEquals("11 оценок", spaced(11))
    }
}
