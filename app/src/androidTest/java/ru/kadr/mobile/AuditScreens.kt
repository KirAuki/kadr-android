package ru.kadr.mobile

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Screenshot and accessibility-tree harness for the design audit (research/experiments/2026-12-11-design-audit.md).
 * Skipped unless the run passes -Pandroid.testInstrumentationRunnerArguments.kadrAudit=<label>; the label names the
 * device configuration (font scale, window size), which research/audit/shoot.sh sets with adb before each run.
 *
 * Every shot writes /sdcard/Download/kadr-audit/<label>/<scene>.png and <scene>.tsv: the accessibility nodes TalkBack
 * would visit, in traversal order, with bounds in dp, so touch targets and labels can be checked without a person.
 */
class AuditScreens {
    @get:Rule val ui = createEmptyComposeRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val label: String? = InstrumentationRegistry.getArguments().getString("kadrAudit")
    private val dir get() = "/sdcard/Download/kadr-audit/$label"
    private val db get() = CatalogDatabase.open(instrumentation.targetContext)

    @Before fun gate() {
        // Before anything draws: the palette is fixed when Theme.kt is first touched (debug builds only).
        InstrumentationRegistry.getArguments().getString("kadrPalette")?.let { System.setProperty("kadr.palette", it) }
        assumeTrue("design audit runs only with -Pandroid.testInstrumentationRunnerArguments.kadrAudit", label != null)
        check(instrumentation.targetContext.packageName.endsWith(".qa"))
        shell("mkdir -p $dir")
        // Without this flag UiAutomation lists no windows, and the bottom sheets live in windows of their own.
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    // --- profiles -------------------------------------------------------------------------------------------------

    private fun profile(intro: Boolean, ratings: Map<Int, Double> = emptyMap(), saved: List<Int> = emptyList()) {
        val now = System.currentTimeMillis()
        db.runInTransaction {
            val dao = db.catalog()
            dao.clearPersonal(); dao.clearFavorites()
            dao.put(Setting("welcome", "false")); dao.put(Setting("personal", "true")); dao.put(Setting("mode", Mode.Auto.name))
            if (intro) dao.put(Setting("intro", "done")) else dao.clearSetting("intro")
            ratings.entries.forEachIndexed { i, (id, score) ->
                dao.put(Personal(IMPORT_OFFSET + id, rating = score, ratedAt = now - i * 60_000L))
            }
            saved.forEachIndexed { i, id ->
                val row = dao.person(IMPORT_OFFSET + id) ?: Personal(IMPORT_OFFSET + id)
                dao.put(row.copy(saved = true, savedAt = now - i * 60_000L))
            }
        }
    }

    /** The same taste as the debug «Заполнить демо-профилем». */
    private val many = DemoProfile.ratings

    // --- helpers --------------------------------------------------------------------------------------------------

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().readText()

    private fun write(path: String, text: String) {
        val (out, input) = instrumentation.uiAutomation.executeShellCommandRw("tee $path")
        ParcelFileDescriptor.AutoCloseOutputStream(input).use { it.write(text.toByteArray()) }
        ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() }
    }

    private fun await(text: String, timeout: Long = 30_000) =
        ui.waitUntil(timeout) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) = ui.onAllNodesWithText(text).onFirst().performClick()

    private fun catalog() {
        tap("Каталог")
        ui.waitUntil(30_000) { ui.onAllNodesWithTag(SEARCH_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun collection() {
        tap("Коллекция")
        ui.waitUntil(30_000) { ui.onAllNodesWithTag(COLLECTION_TAG).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun list() = ui.onAllNodes(hasScrollToIndexAction()).onFirst()

    private fun scrollTo(text: String) = runCatching { list().performScrollToNode(hasText(text, substring = true)) }

    /** Types into the only text field and closes the keyboard, so it does not cover the screenshot. */
    private fun type(text: String) {
        ui.onNode(hasSetTextAction()).performTextReplacement(text)
        runCatching { ui.onNode(hasSetTextAction()).performImeAction() }
    }

    private fun why() {
        scrollTo("Почему?")
        ui.onAllNodesWithText("Почему?", substring = true).onFirst().performClick()
        await("Почему этот фильм?")
    }

    private fun shot(scene: String, settle: Long = 700) {
        ui.waitForIdle()
        Thread.sleep(settle)
        shell("screencap -p $dir/$scene.png")
        write("$dir/$scene.tsv", accessibilityTree())
    }

    /** Nodes in TalkBack traversal order: what is read, whether it acts, and its size in dp. */
    private fun accessibilityTree(): String {
        val density = instrumentation.targetContext.resources.displayMetrics.density
        val rows = StringBuilder("depth\tclass\ttext\tdescription\tstate\tclickable\tchecked\tselected\theading\tw_dp\th_dp\tx_dp\ty_dp\n")
        val bounds = android.graphics.Rect()
        fun clean(s: CharSequence?) = s?.toString()?.replace('\n', ' ')?.replace('\t', ' ').orEmpty()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (!node.isVisibleToUser) return
            node.getBoundsInScreen(bounds)
            val clickable = node.isClickable || node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
            val worth = clickable || node.text != null || node.contentDescription != null || node.isCheckable
            if (worth) rows.append(depth).append('\t').append(node.className?.toString()?.substringAfterLast('.')).append('\t')
                .append(clean(node.text)).append('\t').append(clean(node.contentDescription)).append('\t')
                .append(clean(node.stateDescription)).append('\t').append(if (clickable) 1 else 0).append('\t')
                .append(if (node.isCheckable) (if (node.isChecked) "on" else "off") else "").append('\t')
                .append(if (node.isSelected) 1 else 0).append('\t').append(if (node.isHeading) 1 else 0).append('\t')
                .append((bounds.width() / density).toInt()).append('\t').append((bounds.height() / density).toInt()).append('\t')
                .append((bounds.left / density).toInt()).append('\t').append((bounds.top / density).toInt()).append('\n')
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, depth + 1) }
        }
        val windows = instrumentation.uiAutomation.windows
        if (windows.isEmpty()) instrumentation.uiAutomation.rootInActiveWindow?.let { visit(it, 0) }
        windows.forEach { window ->
            rows.append("# window ").append(window.type).append(' ').append(clean(window.title)).append('\n')
            window.root?.let { visit(it, 0) }
        }
        return rows.toString()
    }

    private fun launch(film: Int = 0): ActivityScenario<MainActivity> {
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java)
        if (film != 0) intent.putExtra(REMINDER_FILM, IMPORT_OFFSET + film)
        return ActivityScenario.launch(intent)
    }

    private fun closeSheet() = ui.onNodeWithContentDescription("Закрыть").performClick()

    // --- scenes ---------------------------------------------------------------------------------------------------

    @Test fun a_emptyProfile() {
        profile(intro = false)
        launch().use {
            shot("00-loading", settle = 0)
            await("Подобрать фильмы")
            shot("01-welcome")
            tap("Подобрать фильмы")
            await("Что вы уже смотрели?")
            shot("02-first-ratings")
            type("Матрица")
            shot("02-first-ratings-search")
            type("Щщщзз")
            shot("02-first-ratings-no-results")
            type("")
            tap("Пропустить")
            await("популярное для начала")
            shot("03-home-empty")
            catalog()
            shot("04-catalog-empty-profile")
            collection()
            shot("08-collection-saved-empty")
            tap("Оценки"); shot("09-collection-rated-empty")
            tap("Люди"); shot("09-collection-people-empty")
        }
    }

    @Test fun b_oneRating() {
        profile(intro = true, ratings = mapOf(1 to 5.0))
        launch().use {
            shot("03-home-one-computing", settle = 150)
            await("по вашим оценкам"); await("О фильме")
            shot("03-home-one", settle = 6000)    // posters load from the network
            why(); shot("13-why-one")
        }
    }

    @Test fun c_manyRatings() {
        profile(intro = true, ratings = many, saved = DemoProfile.saved)
        launch().use {
            await("по вашим оценкам"); await("О фильме")
            shot("03-home-many", settle = 6000)
            // 0.8: the time filter on the home screen; the shelves moved to the catalogue.
            tap("До 1,5 ч"); await("О фильме"); shot("03-home-many-short", settle = 6000)
            // 0.8: the user's own end time.
            tap("До …"); await("До какого времени смотреть?"); shot("03-home-end-picker")
            tap("Готово"); await("О фильме"); shot("03-home-own-end", settle = 6000)
            tap("Любое"); await("О фильме")
            catalog()
            scrollTo("Открытия"); shot("04-catalog-discoveries")
            scrollTo("Детективы"); shot("04-catalog-shelves")
            list().performScrollToNode(hasTestTag(RESULTS_TAG)); shot("04-catalog-list")
            list().performScrollToIndex(0)    // the catalogue keeps its scroll position for the later scenes
            tap("Для вас"); await("О фильме")
            scrollTo("Вся подборка")
            ui.onNodeWithText("Вся подборка").performClick()
            await("Вся подборка"); shot("03b-all-picks")
            list().performScrollToIndex(10); shot("03b-all-picks-scrolled")
            list().performScrollToIndex(0); ui.onNodeWithContentDescription("Назад").performClick()
            await("О фильме")
            why(); shot("13-why-many")
            closeSheet()
            scrollTo("О фильме"); tap("О фильме")
            await("Сюжет"); shot("06-detail-featured")
            ui.onNodeWithContentDescription("Назад").performClick()
            catalog()
            shot("04-catalog")
            type("Щщщзз")
            await("Ничего не найдено"); shot("04-search-no-results")
            type("подводная лодка")
            runCatching { await("В описании сюжета", 10_000) }; shot("04-search-plot")
            type("")
            ui.onNodeWithContentDescription("Фильтры", substring = true).performClick()
            await("Годы"); shot("05-filters")
            // 0.8: applied conditions as capsules under the search field, the filter button filled.
            ui.onNode(hasText("Триллер") and hasAnyAncestor(hasTestTag(SHEET_TAG))).performScrollTo().performClick()
            ui.onNode(hasText("Показать") and hasAnyAncestor(hasTestTag(SHEET_TAG))).performScrollTo().performClick()
            await("Триллер"); shot("04-catalog-filtered")
            runCatching { list().performScrollToNode(hasTestTag(RESULTS_TAG)) }    // under the catalogue's shelves since 0.8
            ui.onNodeWithContentDescription("Порядок", substring = true).performClick()
            shot("04-sort-menu")
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            ui.onNodeWithContentDescription("Фильтры, активных", substring = true).performScrollTo()
            ui.onNodeWithText("Триллер").performClick()
            collection()
            shot("08-collection-saved")
            tap("Оценки"); shot("09-collection-rated")
            tap("Настройки"); await("Режим подбора")
            shot("10-settings")
            scrollTo("Кадр 0"); shot("10-settings-bottom")
            // 0.8: sources and licences moved from the bottom of the screen into a dialog.
            tap("Источники и лицензии"); await("SIL OFL"); shot("10-credits"); tap("Готово")
            scrollTo("Скрытые из подборки")
            ui.onNodeWithText("Скрытые из подборки").performClick(); shot("10-hidden-sheet-empty")
        }
    }

    @Test fun f_demoProfile() {
        profile(intro = true)
        launch().use {
            await("Сегодня вечером")
            tap("Настройки"); await("Режим подбора")
            scrollTo("Заполнить демо-профилем"); tap("Заполнить демо-профилем")
            await("Демо-профиль"); shot("10-demo-confirm")
            tap("Заполнить")
            collection(); await("Амели")    // at 2× the count under the list is not composed yet
            shot("08-collection-demo-saved", settle = 3000)
            // The count closes the list of 30: not composed yet. The latest rating is first.
            tap("Оценки"); await("История игрушек"); shot("09-collection-demo-rated", settle = 3000)
            tap("Люди"); await("Квентин Тарантино"); shot("09-collection-demo-people")
            // Mid-swipe back from «Люди»: the thumb follows the finger towards «Оценки».
            val pager = ui.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange))
            pager.performTouchInput {
                down(centerLeft); moveBy(androidx.compose.ui.geometry.Offset(width * 0.4f, 0f))
            }
            shot("09-collection-demo-swipe", settle = 200)
            pager.performTouchInput { up() }
        }
    }

    @Test fun d_filmPages() {
        profile(intro = true, ratings = many)
        launch(296).use {
            await("Криминальное чтиво")
            shot("06-detail", settle = 5000)    // the wide still loads from the network
            ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Режиссёр")); shot("06-detail-people")
            ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Оценки зрителей")); shot("06-detail-audience")
            ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Похожие", substring = true)); shot("06-detail-related")
            ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Квентин Тарантино"))
            ui.onAllNodesWithText("Квентин Тарантино").onFirst().performClick()
            await("в каталоге"); shot("06-person-sheet")
            closeSheet()
            ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Ваша оценка", substring = true))
            ui.onNodeWithText("Ваша оценка", substring = true).performClick()
            await("Ещё касание"); shot("07-rating-sheet-rated")
        }
        launch(170355).use {
            await("Mulholland"); shot("06-detail-no-plot-english")
            ui.onNodeWithText("☆ Оценить").performClick()
            await("Ещё касание"); shot("07-rating-sheet-new")
            ui.onNodeWithContentDescription("Оценка 4 из 5").performClick().performClick()
            shot("07-rating-sheet-half")
        }
        launch(176601).use { await("Black Mirror"); shot("06-detail-no-year-genre") }
        launch(363).use { await("Riefenstahl"); shot("06-detail-long-title") }
    }
}
