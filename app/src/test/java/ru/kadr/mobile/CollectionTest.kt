package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test

class CollectionTest {
    @Test fun initialsOfFirstAndLastName() {
        assertEquals("КТ", initials("Квентин Тарантино"))
        assertEquals("ЖЖ", initials("Жан-Пьер Жёне"))
        assertEquals("М", initials("Мадонна"))
        assertEquals("", initials(" "))
    }

    @Test fun demoProfileIsValid() {
        // Half stars from ½ to 5, as the rating sheet allows; saved and favourite films are among the rated ones or not,
        // but never repeated.
        assertTrue(DemoProfile.ratings.values.all { it in 0.5..5.0 && it * 2 == Math.rint(it * 2) })
        assertEquals(30, DemoProfile.ratings.size)
        assertEquals(DemoProfile.saved.distinct(), DemoProfile.saved)
        assertTrue(DemoProfile.favoriteDirectorsOf.all { it in DemoProfile.ratings })
    }

    @Test fun segmentsGiveUpEqualWidthsBeforeWrapping() {
        // Equal when every label fits a third.
        assertEquals(listOf(100, 100, 100), segmentWidths(listOf(60, 50, 40), 8, 0, 300))
        // «Посмотреть» does not fit a third, all three fit by their own widths: the spare is shared equally.
        assertEquals(listOf(160, 100, 80), segmentWidths(listOf(150, 90, 70), 8, 0, 340))
        // Gaps count, the row ends flush.
        assertEquals(352, segmentWidths(listOf(150, 90, 70), 8, 3, 352)!!.sum() + 2 * 3)
        // Too wide even so: wrap.
        assertNull(segmentWidths(listOf(200, 150, 100), 8, 3, 352))
    }
}
