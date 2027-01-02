package com.mimi.app.studio.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Read-only checks for the voice setup shown in Settings.
 */
object VoiceStatus {
    val voiceLanguageOptions = listOf("Tanglish", "Tamil", "English")

    const val TAMIL_VOICE_NOTE =
        "Google Text-to-speech-ல Tamil voice data install பண்ணுங்க பாஸ்."

    fun label(value: String): String = when (value.lowercase(Locale.ROOT)) {
        "tamil" -> "Tamil (ta-IN)"
        "english" -> "English (en-IN)"
        else -> "Tanglish (English letters, en-IN)"
    }

    /** Tanglish and English commands use the English recognizer, because the command words are English. */
    fun recognizerLanguage(value: String): String =
        if (value.equals("Tamil", ignoreCase = true)) "ta-IN" else "en-IN"

    fun ttsLanguage(value: String): String =
        if (value.equals("English", ignoreCase = true)) "English" else "Tamil"

    fun isOfflineSpeechReady(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    }

    /**
     * Checks the Android TTS engine for the Tamil (ta-IN) voice:
     * isLanguageAvailable(ta_IN) and the tts.voices list. Result is delivered on the main thread.
     */
    fun isTamilVoiceInstalled(context: Context, onResult: (Boolean) -> Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        var engineRef: TextToSpeech? = null
        val ready = runCatching {
            var answered = false
            val engine = TextToSpeech(context.applicationContext) { status ->
                if (answered) return@TextToSpeech
                answered = true
                val available = if (status == TextToSpeech.SUCCESS) {
                    val current = engineRef
                    val result = runCatching {
                        current?.isLanguageAvailable(Locale("ta", "IN"))
                    }.getOrNull()
                    val voices = runCatching { current?.voices }.getOrNull().orEmpty()
                    val hasVoice = voices.any { it.locale.language.equals("ta", ignoreCase = true) }
                    result != null && result >= TextToSpeech.LANG_AVAILABLE &&
                        (voices.isEmpty() || hasVoice)
                } else {
                    false
                }
                mainHandler.post { onResult(available) }
                runCatching { engineRef?.shutdown() }
            }
            engineRef = engine
            true
        }.getOrDefault(false)
        if (!ready) {
            mainHandler.post { onResult(false) }
        }
    }

    fun openVoiceInputSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** Opens the system text-to-speech settings screen, then the voice input settings as a fallback. */
    fun openTtsSettings(context: Context) {
        val appContext = context.applicationContext
        val candidates = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching {
                intent.resolveActivity(appContext.packageManager) != null
            }.getOrDefault(false)
            if (!resolved) continue
            val opened = runCatching { appContext.startActivity(intent) }.isSuccess
            if (opened) return
        }
    }
}
