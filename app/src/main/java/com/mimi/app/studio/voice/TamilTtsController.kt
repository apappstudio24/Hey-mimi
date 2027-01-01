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
            }
        }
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
