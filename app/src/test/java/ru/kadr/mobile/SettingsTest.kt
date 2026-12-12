package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SettingsTest {
    /** TMDB's terms ask for this sentence as is, wherever the app credits its sources. */
    @Test fun creditsKeepTmdbNoticeWordForWord() {
        assertTrue(Credits.any { "использует TMDB API, но не одобрено и не сертифицировано TMDB" in it })
    }

    /** Every bundled font family is credited, and Literata, removed in 0.8, no longer is. */
    @Test fun creditsNameExactlyTheBundledFonts() {
        val fonts = File("src/main/res/font").list().orEmpty()
            .map { it.substringBefore('_').replaceFirstChar(Char::uppercase) }.toSet()
        assertTrue("no fonts found", fonts.isNotEmpty())
        val credited = Credits.filter { it.startsWith("Шрифт") }.joinToString()
        fonts.forEach { assertTrue("$it is not credited", it in credited) }
        assertFalse("Literata is no longer bundled", "Literata" in credited)
    }
}
