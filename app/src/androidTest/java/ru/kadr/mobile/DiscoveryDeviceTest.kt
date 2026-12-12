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
            // The demo profile adds favourite people; they change the selection of the tests that follow.
            db.catalog().clearFavorites()
            db.catalog().put(Setting("welcome","false"))
            db.catalog().put(Setting("intro","done"))
            db.catalog().put(Setting("personal","true"))
            db.catalog().put(Setting("mode",Mode.Auto.name))
        }
    }

    private fun await(text: String, timeout: Long = 20000, substring: Boolean = false) =
        ui.waitUntil(timeout) { ui.onAllNodesWithText(text, substring).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun awaitCatalog() = ui.waitUntil(20000) { ui.onAllNodesWithTag(SEARCH_TAG).fetchSemanticsNodes().isNotEmpty() }
    private fun search(text: String) = ui.onNodeWithTag(SEARCH_TAG).performTextInput(text)
    private fun inSheet(text: String) = ui.onNode(hasText(text) and hasAnyAncestor(hasTestTag(SHEET_TAG)))

    @Test fun welcomeIsShownOnceAndCanBeSkipped() {
        db.catalog().clearSetting("intro")
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Подобрать фильмы")
            tap("Пока посмотреть каталог")
            awaitCatalog()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Сегодня вечером")
            ui.onNodeWithText("Подобрать фильмы").assertDoesNotExist()
        }
    }

    @Test fun firstRunRatingExplanationAndFilters() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            await("Сегодня вечером")
            await("популярное для начала", substring = true)
            tap("Оценить фильмы")
            await("Что вы уже смотрели?")
            ui.onNodeWithContentDescription("«История игрушек»: оценка 5 из 5").performClick()
            await("Оценено: 1")
            tap("Готово, показать подборку")
            await("по вашим оценкам", substring = true)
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
            tap("Оценки")
            ui.onNodeWithContentDescription("Изменить оценку «История игрушек»", substring = true).performClick()
            inSheet("5 — очень понравилось").assertExists()
            val four = ui.onNode(hasContentDescription("Оценка 4 из 5") and hasAnyAncestor(hasTestTag(SHEET_TAG)))
            four.performClick()
            inSheet("4 — понравилось").assertExists()
            // A second tap on the same star gives the half below it.
            four.performClick()
            inSheet("3,5 — неплохо").assertExists()
            inSheet("Сохранить оценку").performScrollTo().performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("Ваша оценка: 3,5 из 5", substring = true).fetchSemanticsNodes().isNotEmpty() }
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
            await(filmCount(45))
            ui.onNodeWithContentDescription("Фильтры, активных: 2").assertExists()
            scenario.close()
            ActivityScenario.launch(MainActivity::class.java).use {
                await("Сегодня вечером")
                tap("Коллекция")
                await("История игрушек")
            }
        } finally { scenario.close() }
    }

    @Test fun discoveriesShelfShowsLesserKnownFilmsWithAnExplanation() {
        db.catalog().put(Personal(IMPORT_OFFSET + 1, rating = 5.0, ratedAt = 1))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("по вашим оценкам", substring = true)
            // Since 0.8 the shelves are in the catalogue. Its first scrollable node is the screen's column.
            tap("Каталог")
            ui.waitUntil(30000) {
                runCatching { ui.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasTestTag(DISCOVERIES_TAG)) }.isSuccess
            }
            // The tiles carry titles only; why a discovery was picked is on its film page.
            ui.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(DISCOVERIES_TAG))).onFirst().performClick()
            ui.onNodeWithText("Почему в подборке").performScrollTo().performClick()
            inSheet("Открытие").assertExists()
        }
    }

    @Test fun swipeHidesTheFilmAndCanBeUndone() {
        db.catalog().put(Personal(IMPORT_OFFSET + 1, rating = 5.0, ratedAt = 1))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("О фильме", 30000)
            fun actionsOf(node: androidx.compose.ui.semantics.SemanticsNode) =
                node.config.getOrElse(SemanticsActions.CustomActions) { emptyList() }
            val hideable = SemanticsMatcher("has «Не интересно»") { node -> actionsOf(node).any { it.label == "Не интересно" } }
            // The first is the main film: swipe it away from right to left.
            ui.onAllNodes(hideable).onFirst().performTouchInput { swipeLeft() }
            await("скрыт из подборки", substring = true)
            tap("Отменить")
            // The same action without a gesture, as TalkBack offers it.
            val card = ui.onAllNodes(hideable).onFirst().fetchSemanticsNode()
            ui.runOnUiThread { actionsOf(card).first { it.label == "Не интересно" }.action() }
            await("скрыт из подборки", substring = true)
        }
    }

    @Test fun searchFindsFilmsByTheirPlot() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Сегодня вечером", 30000)
            tap("Каталог")
            search("путешествие во времени")
            await("В описании сюжета")
            ui.onNodeWithText("Ничего не найдено").assertDoesNotExist()
        }
    }

    @Test fun watchlistRemovalCanBeUndone() {
        db.catalog().put(Personal(IMPORT_OFFSET + 1, saved = true, savedAt = 1))
        db.catalog().put(Personal(IMPORT_OFFSET + 2, saved = true, savedAt = 2))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Сегодня вечером")
            tap("Коллекция")
            await(filmCount(2))
            ui.onNodeWithContentDescription("Убрать «История игрушек» из списка «Посмотреть»").performClick()
            await(filmCount(1))
            tap("Отменить")
            await(filmCount(2))
            ui.onNodeWithContentDescription("Убрать «История игрушек» из списка «Посмотреть»").assertExists()
        }
    }

    @Test fun demoProfileFillsRatingsWatchlistAndPeople() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Сегодня вечером", 30000)
            tap("Настройки")
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Заполнить демо-профилем"))
            tap("Заполнить демо-профилем")
            tap("Заполнить")
            tap("Коллекция")
            await("Амели")
            tap("Оценки")
            // The latest rating is first; the count closes the list of 30 and is not composed yet.
            await("История игрушек")
            ui.onNodeWithContentDescription("Ваша оценка: 5 из 5. Изменить оценку «История игрушек»").assertExists()
            tap("Люди")
            await("Квентин Тарантино")
        }
    }

    @Test fun defaultCatalogAndBenchmark() {
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Сегодня вечером")
            tap("Каталог")
            awaitCatalog()
            val size = InstrumentationRegistry.getInstrumentation().context.assets.open(CATALOG_ASSET).use(::readCatalog).movies.size
            // Since 0.8 the count sits under the catalogue's shelves.
            ui.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText(filmCount(size)))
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
            await("Сегодня вечером", 30000)
            tap("Каталог")
            search("Toy Story")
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
            // Genres sit in a sideways row: bring their heading into view first, then tap.
            ui.onNodeWithText("Жанры").performScrollTo()
            ui.onNodeWithText("Анимация").performClick()
            ui.onNodeWithContentDescription("Фильтры, активных: 1").assertExists()
            ui.onNodeWithTag(SEARCH_TAG).assertExists()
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
            // The selection appears once the main catalogue has been imported (0.8 home shows three films, not shelves).
            await("О фильме", 45000)
            tap("Коллекция")
            tap("Глубина")
            ui.onNodeWithText("★ Ваша оценка: 5").assertExists()
            ui.onNodeWithText("✓ В списке").assertExists()
        }
    }
}
