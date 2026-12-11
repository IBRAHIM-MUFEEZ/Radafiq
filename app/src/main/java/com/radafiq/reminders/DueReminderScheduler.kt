package com.radafiq.reminders

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class DueReminderScheduler(private val context: Context) {
    private val applicationContext = context.applicationContext
    private val workManager by lazy { WorkManager.getInstance(applicationContext) }

    fun schedule(ownerId: String, accountId: String, dueDate: String) {
        val due = runCatching { LocalDate.parse(dueDate) }.getOrNull() ?: return
        val now = ZonedDateTime.now()
        for (day in reminderDays(due, now.toLocalDate())) {
            val reminderTime = day.atTime(9, 0).atZone(now.zone)
            if (reminderTime < now) continue
            val request = OneTimeWorkRequestBuilder<DueReminderWorker>()
                .setInputData(
                    Data.Builder()
                        .putString(DueReminderWorker.KEY_OWNER_ID, ownerId)
                        .putString(DueReminderWorker.KEY_ACCOUNT_ID, accountId)
                        .putString(DueReminderWorker.KEY_DUE_DATE, dueDate)
                        .putString(DueReminderWorker.KEY_REMINDER_DATE, day.toString())
                        .build()
                )
                .setInitialDelay(Duration.between(now, reminderTime).toMillis(), TimeUnit.MILLISECONDS)
                .addTag(ownerTag(ownerId))
                .build()
            val key = "due_reminder/${ownerId}/${accountId}/${dueDate}/${day}"
            workManager.enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, request)
        }
    }

    fun cancelForUser(ownerId: String) {
        workManager.cancelAllWorkByTag(ownerTag(ownerId))
        NotificationManagerCompat.from(applicationContext).cancelAll()
    }

    private fun ownerTag(ownerId: String): String = "due_reminder/$ownerId"
}

internal fun reminderDays(due: LocalDate, today: LocalDate): List<LocalDate> =
    (5L downTo 0L).map { due.minusDays(it) }.filterNot { it.isBefore(today) }
