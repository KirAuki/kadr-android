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

    private val db get() = CatalogDatabase.open(InstrumentationRegistry.getInstrumentation().targetContext)

    @Before fun freshProfile() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".qa"))
        db.runInTransaction {
            db.catalog().clearPersonal()
            db.catalog().put(Setting("welcome","false"))
            db.catalog().put(Setting("intro","done"))
            db.catalog().put(Setting("personal","true"))
            db.catalog().put(Setting("mode",Mode.Auto.name))
        }
    }

    private fun await(text: String, timeout: Long = 20000) =
        ui.waitUntil(timeout) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun inSheet(text: String) = ui.onNode(hasText(text) and hasAnyAncestor(hasTestTag(SHEET_TAG)))

    @Test fun welcomeIsShownOnceAndCanBeSkipped() {
        db.catalog().clearSetting("intro")
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Подобрать фильмы")
            tap("Пока посмотреть каталог")
            await("Найдите свой фильм")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Ваш вечер.")
            ui.onNodeWithText("Подобрать фильмы").assertDoesNotExist()
        }
    }

    @Test fun firstRunRatingExplanationAndFilters() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            await("Ваш вечер.")
            await("ПОПУЛЯРНОЕ ДЛЯ НАЧАЛА")
            tap("Оценить фильмы")
            await("Что вы уже смотрели?")
            ui.onNodeWithContentDescription("«История игрушек»: оценка 5 из 5").performClick()
            await("Оценено: 1")
            tap("Готово, показать подборку")
            await("ПОДБОРКА ПО ВАШИМ ОЦЕНКАМ")
            await("История игрушек 2", 30000)
            ui.onAllNodesWithText("Почему?").onFirst().performClick()
            inSheet("Связь с любимыми фильмами").assertExists()
            inSheet("Открыть фильм →").performScrollTo().performClick()
            await("★ Ваша оценка: 5")
            ui.onNodeWithText("Посмотреть позже").performScrollTo().performClick()
            await("✓ В списке")
            ui.onNodeWithContentDescription("Назад").performClick()
            tap("Коллекция")
            await("История игрушек")
            scenario.recreate()
            await("История игрушек")
            tap("Оценки · 1")
            ui.onNodeWithContentDescription("Изменить оценку «История игрушек»").performClick()
            inSheet("5 — очень понравилось").assertExists()
            val four = ui.onNode(hasContentDescription("Оценка 4 из 5") and hasAnyAncestor(hasTestTag(SHEET_TAG)))
            four.performClick()
            inSheet("4 — понравилось").assertExists()
            // A second tap on the same star gives the half below it.
            four.performClick()
            inSheet("3,5 — неплохо").assertExists()
            inSheet("Сохранить оценку").performScrollTo().performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("Ваша оценка: 3,5 из 5").fetchSemanticsNodes().isNotEmpty() }
            tap("Каталог")
            ui.onNodeWithContentDescription("Фильтры").performClick()
            inSheet("Триллер").performScrollTo().performClick()
            inSheet("От").performScrollTo().performTextInput("2024")
            inSheet("До").performScrollTo().performTextInput("2020")
            inSheet("Показать").performScrollTo().assertIsNotEnabled()
            inSheet("Год «от» не может быть больше года «до».").assertExists()
            inSheet("От").performScrollTo().performTextReplacement("1995")
            inSheet("До").performScrollTo().performTextReplacement("1995")
            inSheet("Показать").performScrollTo().performClick()
            await("Найдено: 45")
            ui.onNodeWithContentDescription("Фильтры, активных: 2").assertExists()
            scenario.close()
            ActivityScenario.launch(MainActivity::class.java).use {
                await("Ваш вечер.")
                tap("Коллекция")
                await("История игрушек")
            }
        } finally { scenario.close() }
    }

    @Test fun discoveriesShelfShowsLesserKnownFilmsWithAnExplanation() {
        db.catalog().put(Personal(IMPORT_OFFSET + 1, rating = 5.0, ratedAt = 1))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("ПОДБОРКА ПО ВАШИМ ОЦЕНКАМ")
            // The first scrollable node is the screen's column; the shelves inside it are rows.
            ui.waitUntil(30000) {
                runCatching { ui.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText("Открытия")) }.isSuccess
            }
            val why = ui.onAllNodes(hasText("Почему?") and hasAnyAncestor(hasTestTag(DISCOVERIES_TAG)))
            why.onFirst().performClick()
            inSheet("Открытие").assertExists()
        }
    }

    @Test fun searchFindsFilmsByTheirPlot() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Ваш вечер.", 30000)
            tap("Каталог")
            ui.onNodeWithText("Название, имя или сюжет").performTextInput("путешествие во времени")
            await("В описании сюжета")
            ui.onNodeWithText("Ничего не найдено").assertDoesNotExist()
        }
    }

    @Test fun watchlistRemovalCanBeUndone() {
        db.catalog().put(Personal(IMPORT_OFFSET + 1, saved = true, savedAt = 1))
        db.catalog().put(Personal(IMPORT_OFFSET + 2, saved = true, savedAt = 2))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Ваш вечер.")
            tap("Коллекция")
            await("Посмотреть · 2")
            ui.onNodeWithContentDescription("Убрать «История игрушек» из списка").performClick()
            await("Посмотреть · 1")
            tap("Отменить")
            await("Посмотреть · 2")
            ui.onNodeWithContentDescription("Убрать «История игрушек» из списка").assertExists()
        }
    }

    @Test fun defaultCatalogAndBenchmark() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Ваш вечер.")
            tap("Каталог")
            await("Найдите свой фильм")
            val size = InstrumentationRegistry.getInstrumentation().targetContext.assets.open(CATALOG_ASSET).use(::readCatalog).movies.size
            ui.onNodeWithText("Найдено: $size").assertExists()
            tap("Настройки")
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Стенд исследования"))
            tap("Стенд исследования")
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Запустить"))
            tap("Запустить")
            await("Завершён")
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Результаты →"))
            tap("Результаты →")
            await("Экспорт CSV")
            ui.onNodeWithText("Результаты").assertExists()
            ui.onNodeWithText("мс, медиана из 5").assertExists()
        }
    }

    @Test fun searchRelatedFilmBackAndGenreBrowse() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            await("Ваш вечер.", 30000)
            tap("Каталог")
            ui.onNodeWithText("Название, имя или сюжет").performTextInput("Toy Story")
            tap("История игрушек")
            ui.onNodeWithText("Джон Лассетер").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Похожие по оценкам зрителей").performScrollTo().assertIsDisplayed()
            // The tiles scroll horizontally. Reveal the last section in the vertical detail first.
            val detail = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            val range = detail.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            detail.performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> scroll(0f, range.maxValue() - range.value()) }
            // The sequel may sit in both shelves; the co-rating shelf is the last one.
            ui.onAllNodesWithText("История игрушек 2").onLast().assertIsDisplayed().performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Toy Story 2").fetchSemanticsNodes().isNotEmpty() }
            scenario.recreate()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Toy Story 2").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithContentDescription("Назад").performScrollTo().performClick()
            ui.onNodeWithText("Джон Лассетер").assertExists()
            ui.onNodeWithText("Анимация").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Фильтры, активных: 1").assertExists()
            ui.onNodeWithText("Найдите свой фильм").assertExists()
        }
    }

    @Test fun upgradingDemoDatabaseKeepsOldCollectionInMainCatalog() {
        db.runInTransaction {
            db.catalog().clearEdges()
            db.catalog().clearImported()
            db.catalog().clearSetting("intro")
            db.catalog().put(Setting("active", "demo"))
            db.catalog().put(Setting("welcome", "true"))
            db.catalog().put(Personal(3, true, 5.0))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Побег из Шоушенка", 45000)
            tap("Коллекция")
            tap("Глубина")
            ui.onNodeWithText("★ Ваша оценка: 5").assertExists()
            ui.onNodeWithText("✓ В списке").assertExists()
        }
    }
}
