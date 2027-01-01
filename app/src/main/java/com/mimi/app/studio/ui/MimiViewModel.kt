package com.mimi.app.studio.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mimi.app.studio.MimiApp
import com.mimi.app.studio.data.ChatMessageEntity
import com.mimi.app.studio.data.LogEntity
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.data.MimiSettings
import com.mimi.app.studio.reply.ReplyEngine
import com.mimi.app.studio.reply.RuleReplyEngine
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MimiViewModel(private val app: MimiApp) : ViewModel() {
    private val settingsRepository = app.settingsRepository
    private val chatRepository = app.chatRepository
    private val logRepository = app.logRepository
    private val replyEngine: ReplyEngine =
        RuleReplyEngine(
            app,
            app.database.pendingActionDao(),
            app.database.reminderDao(),
            app.logRepository,
        )

    val settings: StateFlow<MimiSettings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = MimiSettings(),
    )

    val messages: StateFlow<List<ChatMessageEntity>> = chatRepository.messages().stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    private val _input = MutableStateFlow("")
    val input: StateFlow<String> = _input.asStateFlow()

    private val _speech = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val speech: SharedFlow<String> = _speech.asSharedFlow()

    var ttsDialogShown: Boolean = false

    private val _logFilter = MutableStateFlow(LogLevels.FILTER_ALL)
    val logFilter: StateFlow<String> = _logFilter.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val logs: StateFlow<List<LogEntity>> = _logFilter.flatMapLatest { level ->
        if (level == LogLevels.FILTER_ALL) {
            logRepository.recent()
        } else {
            logRepository.byLevel(level)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    init {
        viewModelScope.launch {
            logRepository.log(LogLevels.INFO, "App", "Mimi started")
        }
    }

    fun onInputChange(value: String) {
        _input.value = value
    }

    fun sendTypedMessage() {
        val text = _input.value.trim()
        if (text.isEmpty()) return
        _input.value = ""
        sendMessage(text)
    }

    fun sendMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            logRepository.log(LogLevels.INFO, "Chat", "User: $clean")
            chatRepository.addMessage("user", clean)
            val reply = replyEngine.reply(clean)
            chatRepository.addMessage("mimi", reply)
            logRepository.log(LogLevels.INFO, "Chat", "Mimi: $reply")
            _speech.tryEmit(reply)
        }
    }

    fun addMimiMessage(text: String) {
        viewModelScope.launch {
            chatRepository.addMessage("mimi", text)
            logRepository.log(LogLevels.INFO, "Chat", "Mimi: $text")
        }
    }

    fun useCatalogModel(fileName: String, filePath: String) {
        viewModelScope.launch {
            settingsRepository.setModel(fileName, filePath)
            logRepository.log(LogLevels.INFO, "Model", "Selected model: $fileName")
        }
    }

    fun setOnboardingDone(value: Boolean) = updateSetting("Onboarding done", value.toString()) {
        settingsRepository.setOnboardingDone(value)
    }

    fun setPocoAutostartConfirmed(value: Boolean) =
        updateSetting("Poco autostart", value.toString()) {
            settingsRepository.setPocoAutostartConfirmed(value)
        }

    fun logEvent(tag: String, message: String, level: String = LogLevels.INFO) {
        viewModelScope.launch {
            logRepository.log(level, tag, message)
        }
    }

    fun onModelPicked(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }.onFailure { error ->
                logRepository.log(
                    LogLevels.WARN,
                    "Model",
                    "Could not persist file permission: ${error.message ?: "unknown error"}",
                )
            }
            val fileName = withContext(Dispatchers.IO) { resolveDisplayName(uri) }
            settingsRepository.setModel(fileName, uri.toString())
            logRepository.log(LogLevels.INFO, "Model", "Selected model: $fileName")
        }
    }

    fun clearModel() {
        viewModelScope.launch {
            val savedUri = settings.value.chipUri
            if (savedUri.isNotBlank()) {
                runCatching {
                    app.contentResolver.releasePersistableUriPermission(
                        Uri.parse(savedUri),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            settingsRepository.clearModel()
            logRepository.log(LogLevels.INFO, "Model", "Selected model cleared")
        }
    }

    fun setActive(value: Boolean) = updateSetting("Mimi Active", value.toString()) {
        settingsRepository.setActive(value)
    }

    fun setSensitivity(value: String) = updateSetting("Wake sensitivity", value) {
        settingsRepository.setSensitivity(value)
    }

    fun setGreeting(value: String) = updateSetting("Greeting text", value) {
        settingsRepository.setGreetingText(value)
    }

    fun setVoiceLanguage(value: String) = updateSetting("Voice language", value) {
        settingsRepository.setVoiceLanguage(value)
    }

    fun setTtsSpeed(value: Float) = updateSetting(
        "TTS speed",
        String.format(Locale.US, "%.2fx", value),
    ) {
        settingsRepository.setTtsSpeed(value)
    }

    fun setOnlineMode(value: Boolean) = updateSetting(
        "Mode",
        if (value) "Online" else "Offline",
    ) {
        settingsRepository.setOnlineMode(value)
    }

    fun setCapsuleShown(value: Boolean) = updateSetting("Show capsule", value.toString()) {
        settingsRepository.setCapsuleShown(value)
    }

    fun setCapsuleOnLockScreen(value: Boolean) = updateSetting(
        "Show capsule on lock screen",
        value.toString(),
    ) {
        settingsRepository.setCapsuleShownOnLockScreen(value)
    }

    fun requestCapsulePositionReset() = updateSetting("Capsule position reset", "requested") {
        settingsRepository.setCapsulePositionReset(true)
    }

    fun clearChat() {
        viewModelScope.launch {
            chatRepository.clear()
            logRepository.log(LogLevels.INFO, "Data", "Chat history cleared")
        }
    }

    fun resetMimi() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.database.clearAllTables() }
            settingsRepository.resetAll()
            _logFilter.value = LogLevels.FILTER_ALL
        }
    }

    fun setLogFilter(level: String) {
        if (level in LogLevels.filters) {
            _logFilter.value = level
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            logRepository.clear()
        }
    }

    private fun updateSetting(label: String, value: String, write: suspend () -> Unit) {
        viewModelScope.launch {
            write()
            logRepository.log(LogLevels.INFO, "Settings", "$label = $value")
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        return try {
            app.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "selected-model"
        } catch (error: Exception) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "selected-model"
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as MimiApp
                MimiViewModel(app)
            }
        }
    }
}
