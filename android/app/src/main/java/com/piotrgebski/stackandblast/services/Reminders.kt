package com.piotrgebski.stackandblast.services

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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.piotrgebski.stackandblast.MainActivity
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.StackAndBlastApp
import com.piotrgebski.stackandblast.data.DailyProgress
import com.piotrgebski.stackandblast.data.Settings
import com.piotrgebski.stackandblast.model.DailyChallengeDate
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The optional evening reminder to play the Daily Challenge.
 *
 * One job per day is planned for the coming week, each time the app opens. So a player who
 * stopped playing gets at most seven reminders, not one every day for ever.
 */
class Reminders(private val context: Context, private val settings: Settings, private val daily: DailyProgress) {

    /** Whether Android lets the app show notifications. */
    val isAllowed: Boolean
        get() = (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED) && NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun setEnabled(enabled: Boolean) {
        settings.reminder = enabled
        reschedule()
    }

    /** Plan the coming days again. Call at launch and whenever a Daily Challenge starts. */
    fun reschedule() {
        val work = WorkManager.getInstance(context)
        val now = LocalDateTime.now()
        for (offset in 0 until DAYS_AHEAD) {
            val day = LocalDate.now().plusDays(offset.toLong())
            // Named by weekday, so planning again replaces the old job of that day
            val name = "daily-reminder-${day.dayOfWeek.value}"
            val delay = Duration.between(now, day.atTime(HOUR, 0))
            if (!settings.reminder || delay.isNegative || (offset == 0 && daily.isPlayedToday)) {
                work.cancelUniqueWork(name)
                continue
            }
            val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delay).setInputData(workDataOf(ReminderWorker.DAY to day.toString())).build()
            work.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
        }
    }

    private companion object {
        /** Evening, when there is still time to save the streak. */
        const val HOUR = 19
        const val DAYS_AHEAD = 7
    }
}

/** Shows the reminder, unless it came too late or isn't needed any more. */
class ReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as StackAndBlastApp).container
        // Android may run the job hours late; a reminder for yesterday helps nobody
        val isToday = inputData.getString(DAY) == DailyChallengeDate.key()
        if (!isToday || !container.settings.reminder || container.daily.isPlayedToday || !container.reminders.isAllowed) {
            return Result.success()
        }
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.reminder_title))
            .setContentText(context.getString(R.string.reminder_text))
            .setContentIntent(open).setAutoCancel(true).build()
        manager.notify(1, notification)
        return Result.success()
    }

    companion object {
        const val DAY = "day"
        private const val CHANNEL = "daily"
    }
}
