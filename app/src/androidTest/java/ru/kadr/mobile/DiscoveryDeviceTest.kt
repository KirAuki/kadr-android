package ru.kadr.mobile

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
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
            db.catalog().clearPersonal()
            db.catalog().put(Setting("welcome","false"))
            db.catalog().put(Setting("personal","true"))
            db.catalog().put(Setting("mode",Mode.Auto.name))
        }
    }

    private fun listScrollTo(text: String) {
        val vertical = hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        ui.onNode(vertical).performScrollToNode(hasText(text))
    }

    @Test fun firstRunRatingExplanationAndFilters() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            fun tap(text: String) = ui.onNodeWithText(text).performClick()
            fun await(text: String) = ui.waitUntil(20000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
            await("Ваш вечер.")
            listScrollTo("Оценить знакомые фильмы")
            tap("Оценить знакомые фильмы")
            tap("История игрушек")
            ui.onNodeWithContentDescription("Оценка 5 из 5").performClick()
            tap("Сохранить оценку")
            await("Готово, показать подборку")
            tap("Готово, показать подборку")
            listScrollTo("Почему этот фильм?")
            await("История игрушек 2")
            tap("Почему этот фильм?")
            await("Открыть фильм-основание")
            tap("Открыть фильм-основание")
            await("Ваша оценка: 5 из 5")
            ui.onNodeWithText("Посмотреть позже").performScrollTo().performClick()
            ui.onNodeWithText("‹  Назад").performScrollTo().performClick()
            tap("Коллекция")
            await("История игрушек")
            scenario.recreate()
            await("История игрушек")
            tap("Каталог")
            tap("Фильтры")
            ui.onNodeWithText("Триллер").performScrollTo().performClick()
            ui.onNodeWithText("Год от").performScrollTo().performTextInput("2024")
            ui.onNodeWithText("Год до").performScrollTo().performTextInput("2020")
            ui.onNodeWithText("Показать фильмы").assertIsNotEnabled()
            ui.onNodeWithText("Год от").performScrollTo().performTextReplacement("1995")
            ui.onNodeWithText("Год до").performScrollTo().performTextReplacement("1995")
            ui.onNodeWithText("Показать фильмы").performScrollTo().performClick()
            await("Найдено: 43")
            scenario.close()
            ActivityScenario.launch(MainActivity::class.java).use {
                await("Ваш вечер.")
                tap("Коллекция")
                await("История игрушек")
            }
        } finally { scenario.close() }
    }

    @Test fun defaultCatalogAndBenchmark() {
        ActivityScenario.launch(MainActivity::class.java).use {
            ui.waitUntil(20000) { ui.onAllNodesWithText("Ваш вечер.").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Каталог").performClick()
            ui.waitUntil(20000) { ui.onAllNodesWithText("Найдите свой фильм").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Найдено: 3883").assertExists()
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

    @Test fun searchRelatedFilmBackAndGenreBrowse() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.waitUntil(30000) { ui.onAllNodesWithText("Ваш вечер.").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Каталог").performClick()
            ui.onNodeWithText("Название фильма").performTextInput("Toy Story")
            ui.onNodeWithText("История игрушек").performClick()
            ui.onNodeWithText("Джон Лассетер").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Похожие фильмы").performScrollTo().assertIsDisplayed()
            // The tiles scroll horizontally. Reveal the last section in the vertical detail first.
            val detail = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            val range = detail.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            detail.performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> scroll(0f, range.maxValue() - range.value()) }
            ui.onNodeWithText("История игрушек 2").assertIsDisplayed().performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Toy Story 2").fetchSemanticsNodes().isNotEmpty() }
            scenario.recreate()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Toy Story 2").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("‹  Назад").performScrollTo().performClick()
            ui.onNodeWithText("Джон Лассетер").assertExists()
            ui.onNodeWithText("Анимация").performScrollTo().performClick()
            ui.onNodeWithText("Фильтры · 1").assertExists()
            ui.onNodeWithText("Найдите свой фильм").assertExists()
        }
    }

    @Test fun upgradingDemoDatabaseKeepsOldCollectionInMainCatalog() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".qa"))
        val db = CatalogDatabase.open(ctx)
        db.runInTransaction {
            db.catalog().clearEdges()
            db.catalog().clearImported()
            db.catalog().put(Setting("active", "demo"))
            db.catalog().put(Setting("welcome", "true"))
            db.catalog().put(Personal(3, true, 5))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            ui.waitUntil(45000) { ui.onAllNodesWithText("Побег из Шоушенка").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Коллекция").performClick()
            ui.onNodeWithText("Глубина").performClick()
            ui.onNodeWithText("Ваша оценка: 5 из 5").assertExists()
            ui.onNodeWithText("В списке · убрать").assertExists()
        }
    }
}
