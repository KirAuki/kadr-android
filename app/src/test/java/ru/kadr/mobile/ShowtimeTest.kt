package ru.kadr.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class ShowtimeTest {
    @Test fun durationIsPrintedInHoursAndMinutes() {
        assertEquals("1 ч 53 мин", formatDuration(113))
        assertEquals("45 мин", formatDuration(45))
        assertEquals("2 ч", formatDuration(120))
        assertEquals("2 ч 5 мин", formatDuration(125))
        assertEquals("1 мин", formatDuration(1))
    }

    @Test(expected = IllegalArgumentException::class) fun zeroDurationIsRejected() { formatDuration(0) }

    @Test fun durationIsSpokenInFullWords() {
        assertEquals("1 час 53 минуты", spokenDuration(113))
        assertEquals("2 часа", spokenDuration(120))
        assertEquals("5 часов 1 минута", spokenDuration(301))
        assertEquals("11 минут", spokenDuration(11))
        assertEquals("21 минута", spokenDuration(21))
    }

    @Test fun endTimeComesFromTheStart() {
        assertEquals("22:13", endsAt(LocalTime.of(20, 20), 113))
        assertEquals("21:58", endsAt(LocalTime.of(20, 20), 98))
        assertEquals("02:07", endsAt(LocalTime.of(22, 40), 207))
        assertEquals("00:00", endsAt(LocalTime.of(23, 0), 60))
    }

    @Test fun showtimeJoinsDurationAndEnd() {
        assertEquals("1 ч 53 мин · до 22:13", showtime(113, LocalTime.of(20, 20)))
        assertEquals("1 ч 38 мин", showtime(98, null))
    }

    @Test fun audienceScoreUsesRussianDecimalComma() {
        assertEquals("4,1", audienceScore(SampleFilms.memento))
        assertEquals("4,4", audienceScore(SampleFilms.shawshank))
        assertNull(audienceScore(Film(1, "Без оценок", 2000, "Drama", "")))
    }
}
