package ru.kadr.mobile

import android.Manifest
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.os.Build
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class ReminderDeviceTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun savedFilmSchedulesCancelsAndPosts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        check(app.packageName.endsWith(".qa"))
        val id = IMPORT_OFFSET + 1
        val jobs = app.getSystemService(JobScheduler::class.java)
        val notifications = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33)
            instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        cancelFilmReminder(app, id)
        val dao = CatalogDatabase.open(app).catalog()
        dao.put(Personal(id, saved = true))
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                ui.waitUntil(30000) { ui.onAllNodesWithText("Сегодня вечером").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithText("Каталог").performClick()
                ui.onNodeWithText("Название, имя или сюжет").performTextInput("Toy Story")
                ui.onNodeWithText("История игрушек").performClick()
                fun reminder(action: String) {
                    ui.onNodeWithText("Напоминание на вечер").performScrollTo().performClick()
                    ui.onNodeWithText(action).performClick()
                }
                reminder("Напомнить")
                ui.waitUntil { jobs.getPendingJob(id) != null }
                reminder("Снять напоминание")
                ui.waitUntil { jobs.getPendingJob(id) == null }
                reminder("Напомнить")
                ui.waitUntil { jobs.getPendingJob(id) != null }
                // Exercise Android delivery without waiting until evening.
                instrumentation.uiAutomation.executeShellCommand("cmd jobscheduler run -f ${app.packageName} $id").use {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                }
                ui.waitUntil(10000) { notifications.activeNotifications.any { it.id == id } }
                val notice = notifications.activeNotifications.first { it.id == id }.notification
                org.junit.Assert.assertEquals("История игрушек", notice.extras.getString(android.app.Notification.EXTRA_TEXT))
                org.junit.Assert.assertNotNull(notice.contentIntent)
            }
        } finally {
            cancelFilmReminder(app, id)
            dao.put(Personal(id))
        }
    }
}
