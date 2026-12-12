package ru.kadr.mobile

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import java.time.ZonedDateTime
import java.time.Duration

private const val CHANNEL = "watch_later"
internal const val REMINDER_FILM = "reminder_film"

private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)

internal fun nextFilmEvening(now: ZonedDateTime): ZonedDateTime {
    val evening = now.toLocalDate().atTime(20, 0).atZone(now.zone)
    return if (now < evening) evening else evening.plusDays(1)
}

internal fun cancelFilmReminder(context: Context, id: Int) {
    scheduler(context).cancel(id)
    manager(context).cancel(CHANNEL, id)
}

internal fun clearFilmReminders(context: Context) {
    scheduler(context).allPendingJobs.filter {
        it.service == ComponentName(context, FilmReminderService::class.java)
    }.forEach { cancelFilmReminder(context, it.id) }
    manager(context).activeNotifications.filter { it.tag == CHANNEL }.forEach {
        manager(context).cancel(CHANNEL, it.id)
    }
}

private fun schedule(context: Context, film: Film): String {
    val notifications = manager(context)
    notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Фильмы на вечер", NotificationManager.IMPORTANCE_DEFAULT))
    if (!notifications.areNotificationsEnabled() || notifications.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE)
        return "Разрешите уведомления «Фильмы на вечер» в настройках Android."
    val now = ZonedDateTime.now()
    val due = nextFilmEvening(now)
    val extras = PersistableBundle().apply { putString("title", film.title) }
    val job = JobInfo.Builder(film.id, ComponentName(context, FilmReminderService::class.java))
        .setMinimumLatency(Duration.between(now, due).toMillis())
        .setPersisted(true).setExtras(extras).build()
    if (scheduler(context).schedule(job) != JobScheduler.RESULT_SUCCESS) return "Не удалось назначить напоминание."
    val day = if (due.toLocalDate() == now.toLocalDate()) "сегодня" else "завтра"
    return "Напомним $day после 20:00"
}

class FilmReminderService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val notifications = manager(this)
        if (!notifications.areNotificationsEnabled()) return false
        val id = params.jobId
        val intent = Intent(this, MainActivity::class.java).putExtra(REMINDER_FILM, id)
        val open = PendingIntent.getActivity(this, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.bookmark)
            .setContentTitle("Фильм на вечер")
            .setContentText(params.extras.getString("title"))
            .setContentIntent(open).setAutoCancel(true).build()
        notifications.notify(CHANNEL, id, notification)
        return false
    }

    override fun onStopJob(params: JobParameters) = false
}

@Composable
internal fun FilmReminderButton(film: Film) {
    val context = LocalContext.current
    var dialog by rememberSaveable(film.id) { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val message = if (allowed) schedule(context, film) else "Для напоминания нужно разрешить уведомления в настройках Android."
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
    GroupRow("Напоминание на вечер", { dialog = true }, icon = rememberVectorPainter(Icons.Default.Notifications))
    if (dialog) {
        val pending = scheduler(context).getPendingJob(film.id) != null
        AlertDialog(onDismissRequest = { dialog = false }, title = { Text("Напоминание на вечер") },
            text = { Text(if (pending) "Для этого фильма уже назначено напоминание." else "Напомнить о фильме «${film.title}» после ближайших 20:00 по местному времени?") },
            confirmButton = { TextButton(onClick = {
                dialog = false
                if (pending) cancelFilmReminder(context, film.id)
                else if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else Toast.makeText(context, schedule(context, film), Toast.LENGTH_LONG).show()
            }) { Text(if (pending) "Снять напоминание" else "Напомнить") } },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Закрыть") } })
    }
}
