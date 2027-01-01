package com.mimi.app.studio.reminders

import android.Manifest
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mimi.app.studio.MimiApp
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.data.ReminderDao
import com.mimi.app.studio.voice.TamilTtsController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Runs at the alarm time. Posts the reminder notification with Done and
 * Snooze actions, and speaks the reminder when TTS is ready.
 */
class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: ReminderScheduler.ACTION_FIRE
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, -1L)
        val extraTitle = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty()
        if (id <= 0L) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = appContext as? MimiApp
                val dao = app?.database?.reminderDao()
                when (action) {
                    ReminderScheduler.ACTION_DONE -> handleDone(appContext, dao, id)
                    ReminderScheduler.ACTION_SNOOZE -> handleSnooze(appContext, dao, id, extraTitle)
                    else -> handleFire(appContext, dao, id, extraTitle)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleDone(context: Context, dao: ReminderDao?, id: Long) {
        runCatching { dao?.setEnabled(id, false) }
        ReminderScheduler.cancel(context, id)
        NotificationManagerCompat.from(context).cancel(notificationId(id))
        reminderLog(context, LogLevels.INFO, "Done id=$id enabled=false")
    }

    private suspend fun handleSnooze(
        context: Context,
        dao: ReminderDao?,
        id: Long,
        extraTitle: String,
    ) {
        val reminder = runCatching { dao?.getById(id) }.getOrNull()
        val title = reminder?.title ?: extraTitle.ifBlank { "நினைவூட்டல்" }
        val nextAt = System.currentTimeMillis() + SNOOZE_MILLIS
        runCatching { dao?.updateTime(id, nextAt) }
        runCatching { dao?.setEnabled(id, true) }
        val result = ReminderScheduler.schedule(context, id, nextAt, title)
        NotificationManagerCompat.from(context).cancel(notificationId(id))
        reminderLog(
            context,
            LogLevels.INFO,
            "Snooze id=$id next=${ReminderTimeParser.label(nextAt)} scheduled=${result.scheduled} exact=${result.exact}",
        )
        if (result.scheduled && !result.exact) {
            reminderLog(
                context,
                LogLevels.WARN,
                "Exact alarm not allowed; downgraded to setAndAllowWhileIdle",
            )
        }
    }

    private suspend fun handleFire(
        context: Context,
        dao: ReminderDao?,
        id: Long,
        extraTitle: String,
    ) {
        val reminder = runCatching { dao?.getById(id) }.getOrNull()
        if (reminder != null && !reminder.enabled) {
            reminderLog(context, LogLevels.INFO, "Skip disabled id=$id")
            return
        }
        val title = reminder?.title ?: extraTitle.ifBlank { "நினைவூட்டல்" }
        ReminderScheduler.ensureChannel(context)
        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        if (canNotify) {
            runCatching {
                NotificationManagerCompat.from(context)
                    .notify(notificationId(id), buildNotification(context, id, title))
            }.onFailure { error ->
                reminderLog(context, LogLevels.ERROR, "Notify failed id=$id: ${error.message}")
            }
        } else {
            reminderLog(
                context,
                LogLevels.WARN,
                "Notification permission missing; reminder id=$id not shown",
            )
        }
        reminderLog(context, LogLevels.INFO, "Fired id=$id title=\"$title\"")
        speakReminder(context, title)
    }

    private suspend fun speakReminder(context: Context, title: String) {
        val app = context.applicationContext as? MimiApp
        val settings = runCatching { app?.settingsRepository?.settings?.first() }.getOrNull()
        val tts = TamilTtsController(
            context,
            object : TamilTtsController.Listener {
                override fun onLanguageUnavailable(language: String) {
                    CoroutineScope(Dispatchers.IO).launch {
                        reminderLog(
                            context,
                            LogLevels.WARN,
                            "TTS language not available: $language",
                            tag = "TTS",
                        )
                    }
                }
            },
        )
        if (settings != null) {
            tts.setLanguage(settings.voiceLanguage)
            tts.setSpeed(settings.ttsSpeed)
        }
        tts.speak("நினைவூட்டல்: $title")
        CoroutineScope(Dispatchers.Default).launch {
            delay(TTS_LIFETIME_MILLIS)
            tts.shutdown()
        }
    }

    private fun buildNotification(context: Context, id: Long, title: String): Notification {
        return NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("நினைவூட்டல்: $title")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(ReminderScheduler.openAppPendingIntent(context, id))
            .addAction(
                0,
                "Done",
                ReminderScheduler.actionPendingIntent(context, id, title, ReminderScheduler.ACTION_DONE),
            )
            .addAction(
                0,
                "Snooze 10 min",
                ReminderScheduler.actionPendingIntent(context, id, title, ReminderScheduler.ACTION_SNOOZE),
            )
            .build()
    }

    private fun notificationId(id: Long): Int = NOTIFICATION_BASE + id.toInt()

    companion object {
        private const val NOTIFICATION_BASE = 7_000
        private const val SNOOZE_MILLIS = 10 * 60 * 1000L
        private const val TTS_LIFETIME_MILLIS = 25_000L
    }
}
