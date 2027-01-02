package com.mimi.app.studio.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mimi.app.studio.MainActivity
import com.mimi.app.studio.MimiApp
import com.mimi.app.studio.data.LogLevels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
    private const val TAG = "Reminder"

    data class ScheduleResult(val scheduled: Boolean, val exact: Boolean)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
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
        runCatching { ensureChannel(context) }
        val alarms = runCatching {
            context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        }.getOrNull() ?: return ScheduleResult(false, false)
        val pending = runCatching { alarmPendingIntent(context, id, title) }.getOrNull()
            ?: return ScheduleResult(false, false)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { alarms.canScheduleExactAlarms() }.getOrDefault(false)
        if (canExact) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                return ScheduleResult(true, true)
            } catch (e: SecurityException) {
                logLine(
                    context,
                    LogLevels.WARN,
                    "Exact alarm not allowed; falling back to inexact alarm id=$id",
                )
            } catch (t: Throwable) {
                logLine(
                    context,
                    LogLevels.WARN,
                    "Exact alarm failed; falling back to inexact alarm id=$id: " +
                        (t.message ?: t.javaClass.simpleName),
                )
            }
        } else {
            logLine(
                context,
                LogLevels.WARN,
                "Exact alarm not allowed; using inexact alarm id=$id",
            )
        }
        return try {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            ScheduleResult(true, false)
        } catch (e: SecurityException) {
            logLine(context, LogLevels.ERROR, "Inexact alarm blocked id=$id: SecurityException")
            ScheduleResult(false, false)
        } catch (t: Throwable) {
            logLine(
                context,
                LogLevels.ERROR,
                "Inexact alarm failed id=$id: ${t.message ?: t.javaClass.simpleName}",
            )
            ScheduleResult(false, false)
        }
    }

    fun cancel(context: Context, id: Long) {
        runCatching {
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alarms?.cancel(alarmPendingIntent(context, id, null))
        }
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

    private fun logLine(context: Context, level: String, message: String) {
        android.util.Log.i(TAG, message)
        val app = context.applicationContext as? MimiApp ?: return
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { app.logRepository.log(level, TAG, message) }
        }
    }
}
