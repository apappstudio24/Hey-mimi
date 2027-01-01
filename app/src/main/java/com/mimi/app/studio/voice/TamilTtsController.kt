package com.mimi.app.studio.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Wraps Android TextToSpeech. Language and speed follow the app settings.
 */
class TamilTtsController(
    context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onLanguageUnavailable(language: String)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var language = "Tamil"
    private var speed = 1.0f
    private var pendingText: String? = null
    private var warnedLanguage: String? = null
    private var pendingTamilCheck: ((Boolean) -> Unit)? = null

    init {
        runOnMain { createEngine() }
    }

    fun setLanguage(value: String) {
        language = value
        warnedLanguage = null
        runOnMain { applyLanguage() }
    }

    fun setSpeed(value: Float) {
        speed = value
        runOnMain { applySpeed() }
    }

    /** Calls isLanguageAvailable(Locale("ta", "IN")) and reports the result on the main thread. */
    fun checkTamilAvailable(onResult: (Boolean) -> Unit) {
        runOnMain {
            val current = engine
            if (!ready || current == null) {
                pendingTamilCheck = onResult
                return@runOnMain
            }
            onResult(isTamilInstalled(current))
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        runOnMain {
            val current = engine
            if (!ready || current == null) {
                pendingText = text
                return@runOnMain
            }
            runCatching {
                current.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mimi_reply")
            }
        }
    }

    fun stop() {
        pendingText = null
        runOnMain { runCatching { engine?.stop() } }
    }

    fun shutdown() {
        pendingText = null
        runOnMain {
            runCatching { engine?.stop() }
            runCatching { engine?.shutdown() }
            engine = null
            ready = false
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun createEngine() {
        if (engine != null) return
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                applyLanguage()
                applySpeed()
                val queued = pendingText
                pendingText = null
                if (queued != null) {
                    runCatching {
                        engine?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "mimi_reply")
                    }
                }
                val check = pendingTamilCheck
                pendingTamilCheck = null
                if (check != null) {
                    val current = engine
                    check(current != null && isTamilInstalled(current))
                }
            }
        }
    }

    private fun isTamilInstalled(current: TextToSpeech): Boolean {
        val result = runCatching { current.isLanguageAvailable(Locale("ta", "IN")) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return result >= TextToSpeech.LANG_AVAILABLE
    }

    private fun applyLanguage() {
        val current = engine ?: return
        if (!ready) return
        val locale = if (language.equals("English", ignoreCase = true)) {
            Locale("en", "IN")
        } else {
            Locale("ta", "IN")
        }
        val result = runCatching { current.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (warnedLanguage != language) {
                warnedLanguage = language
                listener.onLanguageUnavailable(language)
            }
        }
    }

    private fun applySpeed() {
        val current = engine ?: return
        if (!ready) return
        runCatching { current.setSpeechRate(speed.coerceIn(0.5f, 2.0f)) }
    }
}
