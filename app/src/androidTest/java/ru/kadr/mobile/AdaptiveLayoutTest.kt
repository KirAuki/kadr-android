package ru.kadr.mobile

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AdaptiveLayoutTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun longMovieLensTitleWrapsAndRatingIsReachableAtDoubleFontSize() {
        val film = Film(IMPORT_OFFSET + 3636, "Those Who Love Me Can Take the Train (Ceux qui m'aiment prendront le train)",
            1998, "Drama", 0, "")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                check(activity.packageName.endsWith(".qa"))
                activity.setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                        MaterialTheme {
                            var showRating by remember { mutableStateOf(false) }
                            var rating by remember { mutableStateOf<Int?>(null) }
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.widthIn(max = 320.dp).fillMaxSize()) {
                                    FilmDetail(Modifier.fillMaxSize(), film, false, rating, {}, {}, { showRating = true }, null)
                                }
                            }
                            if (showRating) RatingSheet(film.title, rating, { showRating = false }) {
                                rating = it
                                showRating = false
                            }
                        }
                    }
                }
            }
            val layouts = mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(film.title).performScrollTo().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue(layouts.single().lineCount > 1)
            assertFalse(layouts.single().hasVisualOverflow)
            ui.onNodeWithText("Оценить фильм").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Оценка 5 из 5").performScrollTo().performClick()
            ui.onNodeWithText("Сохранить оценку").performScrollTo().performClick()
            ui.onNodeWithText("Ваша оценка: 5 из 5").performScrollTo().assertIsDisplayed()
        }
    }
}
