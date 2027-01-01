package com.mimi.app.studio.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mimi.app.studio.MainActivity

/**
 * Schedules reminder alarms with AlarmManager and owns the notification channel.
 */
object ReminderScheduler {
    const val CHANNEL_ID = "mimi_reminders"
    private const val CHANNEL_NAME = "Mimi reminders"
    const val ACTION_FIRE = "com.mimi.app.studio.action.REMINDER_FIRE"
    const val ACTION_DONE = "com.mimi.app.studio.action.REMINDER_DONE"
    const val ACTION_SNOOZE = "com.mimi.app.studio.action.REMINDER_SNOOZE"
    const val EXTRA_ID = "reminder_id"
    const val EXTRA_TITLE = "reminder_title"

    data class ScheduleResult(val scheduled: Boolean, val exact: Boolean)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Reminders from Mimi"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun schedule(context: Context, id: Long, triggerAt: Long, title: String): ScheduleResult {
        ensureChannel(context)
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = alarmPendingIntent(context, id, title)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        return runCatching {
            if (canExact) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
            ScheduleResult(true, canExact)
        }.getOrElse { ScheduleResult(false, false) }
    }

    fun cancel(context: Context, id: Long) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching { alarms.cancel(alarmPendingIntent(context, id, null)) }
    }

    private fun alarmPendingIntent(context: Context, id: Long, title: String?): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            putExtra(EXTRA_ID, id)
            if (title != null) putExtra(EXTRA_TITLE, title)
        }
        return PendingIntent.getBroadcast(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun openAppPendingIntent(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ID, id)
        }
        return PendingIntent.getActivity(
            context,
            10_000 + id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun actionPendingIntent(context: Context, id: Long, title: String, action: String): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_ID, id)
            putExtra(EXTRA_TITLE, title)
        }
        val offset = if (action == ACTION_DONE) 20_000 else 30_000
        return PendingIntent.getBroadcast(
            context,
            offset + id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
