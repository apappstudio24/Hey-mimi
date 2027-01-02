package com.mimi.app.studio.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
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
import com.mimi.app.studio.llm.LlmEngine
import com.mimi.app.studio.llm.MediaPipeLlmEngine
import com.mimi.app.studio.permissions.PermissionRepository
import com.mimi.app.studio.reply.ReplyEngine
import com.mimi.app.studio.reply.RuleReplyEngine
import com.mimi.app.studio.service.MimiOverlayService
import com.mimi.app.studio.wake.MimiWakeService
import com.mimi.app.studio.wake.WakeWordConfig
import java.io.File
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MimiViewModel(private val app: MimiApp) : ViewModel() {
    private val settingsRepository = app.settingsRepository
    private val chatRepository = app.chatRepository
    private val logRepository = app.logRepository
    private val llmEngine: LlmEngine = MediaPipeLlmEngine(app)

    private val _speech = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val speech: SharedFlow<String> = _speech.asSharedFlow()

    private val replyEngine: ReplyEngine by lazy {
        RuleReplyEngine(
            app,
            app.database.pendingActionDao(),
            app.database.reminderDao(),
            app.logRepository,
            llmEngine,
            app.database.behaviorRuleDao(),
            onFlowTimeout = { message ->
                chatRepository.addMessage("mimi", message)
                logRepository.log(LogLevels.INFO, "Chat", "Mimi: $message")
                _speech.tryEmit(message)
            },
        )
    }

    private val _modelStatus = MutableStateFlow(MODEL_NOT_LOADED)
    val modelStatus: StateFlow<String> = _modelStatus.asStateFlow()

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

    private var tamilFallbackNoticeShown: Boolean = false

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
            val saved = runCatching { settingsRepository.settings.first() }.getOrNull()
            if (saved != null && saved.chipFileName.isNotBlank()) {
                loadModel(saved.chipFileName, saved.chipUri)
            }
            // No service is started from here. The user turns features on from Settings.
        }
    }

    suspend fun hasPendingFlow(): Boolean {
        return runCatching { replyEngine.hasPendingFlow() }.getOrDefault(false)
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

    /** Says once in chat that Tamil voice data is missing, so Mimi speaks with the English voice. */
    fun onTamilVoiceMissing() {
        if (tamilFallbackNoticeShown) return
        tamilFallbackNoticeShown = true
        viewModelScope.launch {
            val message = TAMIL_VOICE_MISSING_MSG
            chatRepository.addMessage("mimi", message)
            logRepository.log(LogLevels.WARN, "TTS", "Tamil voice missing; using English voice")
            logRepository.log(LogLevels.INFO, "Chat", "Mimi: $message")
        }
    }

    fun useCatalogModel(fileName: String, filePath: String) {
        viewModelScope.launch {
            if (!fileName.endsWith(".task", ignoreCase = true)) {
                logRepository.log(LogLevels.WARN, "Model", "Rejected non-.task model: $fileName")
                return@launch
            }
            settingsRepository.setModel(fileName, filePath)
            logRepository.log(LogLevels.INFO, "Model", "Selected model: $fileName")
            loadModel(fileName, filePath)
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
            val fileName = withContext(Dispatchers.IO) { resolveDisplayName(uri) }
            if (!fileName.endsWith(".task", ignoreCase = true)) {
                logRepository.log(LogLevels.WARN, "Model", "Rejected model format: $fileName")
                val message = if (fileName.endsWith(".gguf", ignoreCase = true)) {
                    MODEL_FORMAT_MSG
                } else {
                    MODEL_NOT_TASK_MSG
                }
                chatRepository.addMessage("mimi", message)
                logRepository.log(LogLevels.INFO, "Chat", "Mimi: $message")
                _speech.tryEmit(message)
                return@launch
            }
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
            settingsRepository.setModel(fileName, uri.toString())
            logRepository.log(LogLevels.INFO, "Model", "Selected model: $fileName")
            loadModel(fileName, uri.toString())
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
            llmEngine.close()
            _modelStatus.value = MODEL_NOT_LOADED
            settingsRepository.clearModel()
            logRepository.log(LogLevels.INFO, "Model", "Selected model cleared")
        }
    }

    private suspend fun loadModel(fileName: String, uri: String) {
        if (!fileName.endsWith(".task", ignoreCase = true)) {
            _modelStatus.value = MODEL_NOT_LOADED
            return
        }
        _modelStatus.value = MODEL_LOADING
        logRepository.log(LogLevels.INFO, "Model", "Model load started: $fileName")
        val path = withContext(Dispatchers.IO) { privateModelFile(uri) }
        if (path == null) {
            _modelStatus.value = MODEL_FAILED
            logRepository.log(LogLevels.ERROR, "Model", "Model load failed: $fileName (file not readable)")
            return
        }
        val loaded = runCatching { llmEngine.load(path) }.getOrDefault(false)
        if (loaded) {
            _modelStatus.value = MODEL_LOADED
            logRepository.log(LogLevels.INFO, "Model", "Model loaded: $fileName")
        } else {
            _modelStatus.value = MODEL_FAILED
            logRepository.log(LogLevels.ERROR, "Model", "Model load failed: $fileName")
        }
    }

    private fun privateModelFile(uri: String): String? {
        return runCatching {
            val parsed = Uri.parse(uri)
            if (parsed.scheme == "file") return parsed.path
            val target = File(app.filesDir, "selected_model.task")
            val input = app.contentResolver.openInputStream(parsed) ?: return null
            input.use { source ->
                target.outputStream().use { output -> source.copyTo(output) }
            }
            target.absolutePath
        }.getOrNull()
    }

    fun setActive(value: Boolean) {
        viewModelScope.launch {
            runCatching { settingsRepository.setActive(value) }
            logRepository.log(LogLevels.INFO, "Settings", "Mimi Active = $value")
            if (!value) {
                MimiWakeService.stop(app)
                return@launch
            }
            val configured = runCatching { WakeWordConfig.isConfigured(app) }.getOrDefault(false)
            val micGranted = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!configured || !micGranted) {
                logRepository.log(LogLevels.WARN, "Wake", "Wake word not configured")
            } else {
                MimiWakeService.start(app)
            }
        }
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

    fun setHandsFree(value: Boolean) = updateSetting("Hands-free", value.toString()) {
        settingsRepository.setHandsFree(value)
    }

    fun setCapsuleShown(value: Boolean) = updateSetting("Show capsule", value.toString()) {
        settingsRepository.setCapsuleShown(value)
        MimiOverlayService.sync(app, value)
    }

    fun setCapsuleOnLockScreen(value: Boolean) = updateSetting(
        "Show capsule on lock screen",
        value.toString(),
    ) {
        settingsRepository.setCapsuleShownOnLockScreen(value)
    }

    /** Starts the capsule service again if Show capsule is on and the permission exists. */
    fun syncOverlay() {
        if (settings.value.capsuleShown && PermissionRepository.overlayAllowed(app)) {
            MimiOverlayService.start(app)
        }
    }

    fun setCapsulePermissionHintShown(value: Boolean) {
        viewModelScope.launch {
            settingsRepository.setCapsulePermissionHintShown(value)
        }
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
            MimiWakeService.stop(app)
            MimiOverlayService.stop(app)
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
        const val MODEL_NOT_LOADED = "Not loaded"
        const val MODEL_LOADING = "Loading..."
        const val MODEL_LOADED = "Loaded"
        const val MODEL_FAILED = "Load failed"
        const val MODEL_FORMAT_MSG =
            "இந்த .gguf file-ஐ Mimi ஏற்கல பாஸ். .task மாடல் மட்டுமே தேவை."
        const val MODEL_NOT_TASK_MSG =
            "இந்த file .task மாடல் இல்ல பாஸ். .task file-ஐ தேர்வு செய்யுங்க."
        const val TAMIL_VOICE_MISSING_MSG =
            "தமிழ் குரல் பேக் இல்ல பாஸ். அதனால இப்போ English குரல்ல பேசுறேன். " +
                "Settings-ல Tamil voice-ஐ install பண்ணுங்க."
        const val CAPSULE_PERMISSION_MSG =
            "Capsule காட்ட 'Display over other apps' permission வேணும் பாஸ். " +
                "Permission Hub-ல அதை allow பண்ணுங்க."

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as MimiApp
                MimiViewModel(app)
            }
        }
    }
}
