package com.mimi.app.studio.reminders

import android.content.Context
import android.util.Log
import com.mimi.app.studio.MimiApp

/**
 * Writes a reminder log line to logcat and to the in-app Logs screen.
 */
internal suspend fun reminderLog(
    context: Context,
    level: String,
    message: String,
    tag: String = "Reminder",
) {
    Log.i(tag, message)
    val app = context.applicationContext as? MimiApp
    runCatching { app?.logRepository?.log(level, tag, message) }
}
