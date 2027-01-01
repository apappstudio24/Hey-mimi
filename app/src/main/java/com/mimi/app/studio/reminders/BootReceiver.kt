package com.mimi.app.studio.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mimi.app.studio.MimiApp
import com.mimi.app.studio.data.LogLevels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules all enabled reminders after the phone boots.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = appContext as? MimiApp
                val dao = app?.database?.reminderDao()
                val reminders = runCatching { dao?.enabled() }.getOrNull().orEmpty()
                var rescheduled = 0
                for (reminder in reminders) {
                    val result = ReminderScheduler.schedule(
                        appContext,
                        reminder.id,
                        reminder.timeEpoch,
                        reminder.title,
                    )
                    if (result.scheduled) rescheduled++
                }
                reminderLog(
                    appContext,
                    LogLevels.INFO,
                    "Boot: rescheduled $rescheduled of ${reminders.size} reminders",
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
