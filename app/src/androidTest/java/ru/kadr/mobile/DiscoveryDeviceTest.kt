package ru.kadr.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DiscoveryDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Before fun freshProfile() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".qa"))
        val db = CatalogDatabase.open(ctx)
        db.runInTransaction {
            if (db.catalog().movies().isEmpty()) db.catalog().insertMovies(films.map { MovieRecord(it.id,it.title,it.year,it.genre,1.0 / it.id) })
            db.catalog().clearPersonal()
            db.catalog().put(Setting("active","demo"))
            db.catalog().put(Setting("welcome","false"))
            db.catalog().put(Setting("personal","true"))
            db.catalog().put(Setting("mode",Mode.Auto.name))
        }
    }

    @Test fun firstRunRatingExplanationAndFilters() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            fun tap(text: String) = ui.onNodeWithText(text).performClick()
            fun await(text: String) = ui.waitUntil(20000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
            await("Подобрать фильмы")
            tap("Подобрать фильмы")
            tap("Глубина")
            ui.onNodeWithContentDescription("Оценка 5 из 5").performClick()
            tap("Сохранить оценку")
            await("Готово, показать подборку")
            tap("Готово, показать подборку")
            await("Почему этот фильм?")
            tap("Почему этот фильм?")
            await("Открыть фильм-основание")
            tap("Открыть фильм-основание")
            await("Ваша оценка: 5 из 5")
            tap("Добавить в «Посмотреть»")
            tap("‹  Назад")
            tap("Коллекция")
            await("Глубина")
            scenario.recreate()
            await("Глубина")
            tap("Каталог")
            tap("Фильтры")
            tap("Триллер")
            ui.onNodeWithText("Год от").performTextInput("2024")
            ui.onNodeWithText("Год до").performTextInput("2020")
            ui.onNodeWithText("Показать фильмы").assertIsNotEnabled()
            ui.onNodeWithText("Год от").performTextReplacement("2022")
            ui.onNodeWithText("Год до").performTextReplacement("2022")
            ui.onNodeWithText("Показать фильмы").performClick()
            await("Найдено: 2")
            scenario.close()
            ActivityScenario.launch(MainActivity::class.java).use {
                await("Ваш вечер.")
                tap("Коллекция")
                await("Глубина")
            }
        } finally { scenario.close() }
    }

    @Test fun skipAndMeasure() {
        ActivityScenario.launch(MainActivity::class.java).use {
            ui.waitUntil(20000) { ui.onAllNodesWithText("Пока посмотреть каталог").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Пока посмотреть каталог").performClick()
            ui.waitUntil(20000) { ui.onAllNodesWithText("Найдите свой фильм").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Настройки").performClick()
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Стенд исследования"))
            ui.onNodeWithText("Стенд исследования").performClick()
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Запустить измерение"))
            ui.onNodeWithText("Запустить измерение").performClick()
            ui.waitUntil(20000) { ui.onAllNodesWithText("Экспорт CSV").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Результаты").assertExists()
            ui.onNodeWithText("Медиана:",substring = true).assertExists()
        }
    }
}
