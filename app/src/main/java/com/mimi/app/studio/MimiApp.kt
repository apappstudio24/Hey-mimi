package com.mimi.app.studio

import android.app.Application
import com.mimi.app.studio.crash.CrashReporter
import com.mimi.app.studio.data.AppDatabase
import com.mimi.app.studio.data.ChatRepository
import com.mimi.app.studio.data.LogRepository
import com.mimi.app.studio.data.SettingsRepository

class MimiApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val chatRepository: ChatRepository by lazy { ChatRepository(database.chatMessageDao()) }
    val logRepository: LogRepository by lazy { LogRepository(database.logDao()) }

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
    }
}
