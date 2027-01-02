package com.radafiq.reminders

import android.annotation.SuppressLint
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.radafiq.MainActivity
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import com.radafiq.R

class DueReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val ownerId = inputData.getString(KEY_OWNER_ID) ?: return Result.success()
        val accountId = inputData.getString(KEY_ACCOUNT_ID) ?: return Result.success()
        val dueDate = inputData.getString(KEY_DUE_DATE) ?: return Result.success()
        val day = inputData.getString(KEY_REMINDER_DATE) ?: return Result.success()
        val today = LocalDate.now()
        val due = runCatching { LocalDate.parse(dueDate) }.getOrNull() ?: return Result.success()
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser?.uid != ownerId || day != today.toString() ||
            due.isBefore(today) || !canPostNotifications()
        ) return Result.success()

        val account = try {
            FirebaseFirestore.getInstance().collection("users").document(ownerId)
                .collection("accounts").document(accountId).get(Source.SERVER).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Result.retry()
        }
        if (account.getBoolean("remindersEnabled") != true || account.getString("dueDate") != dueDate ||
            auth.currentUser?.uid != ownerId
        ) return Result.success()
        val accountName = account.getString("name").orEmpty()
        val daysLeft = ChronoUnit.DAYS.between(today, due)
        val title = if (daysLeft == 0L) "$accountName due today"
            else "$accountName due in $daysLeft day${if (daysLeft == 1L) "" else "s"}"
        val message = "Due date $dueDate. Open Radafiq to review the pending amount."
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        createChannel()
        val privatePreview = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentTitle("Radafiq")
            .setContentText("You have an account reminder.")
            .build()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(privatePreview)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        if (auth.currentUser?.uid == ownerId) postNotification("$ownerId/$accountId", notification)
        return Result.success()
    }

    @SuppressLint("MissingPermission")
    private fun postNotification(tag: String, notification: android.app.Notification) {
        runCatching { NotificationManagerCompat.from(applicationContext).notify(tag, 0, notification) }
    }

    private fun canPostNotifications(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Due reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Daily due reminders from 5 days before the due date"
            }

            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "Radafiq_due_reminders"
        const val KEY_ACCOUNT_ID = "account_id"
        const val KEY_OWNER_ID = "owner_id"
        const val KEY_DUE_DATE = "due_date"
        const val KEY_REMINDER_DATE = "reminder_date"
    }
}
