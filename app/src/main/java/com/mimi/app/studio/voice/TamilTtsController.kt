package com.mimi.app.studio.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Wraps Android TextToSpeech. Language and speed follow the app settings.
 * When Tamil voice data is missing, it speaks with the English voice and tells the listener once.
 */
class TamilTtsController(
    context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onLanguageUnavailable(language: String)
        fun onSpeakingFinished() {}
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
    private var speaking = false
    private var utteranceCounter = 0
    private var currentUtteranceId: String? = null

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
            val utteranceId = "mimi_reply_${++utteranceCounter}"
            currentUtteranceId = utteranceId
            speaking = true
            runCatching {
                current.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            }
        }
    }

    fun stop() {
        pendingText = null
        speaking = false
        currentUtteranceId = null
        runOnMain { runCatching { engine?.stop() } }
    }

    fun shutdown() {
        pendingText = null
        speaking = false
        currentUtteranceId = null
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
                    val utteranceId = "mimi_reply_${++utteranceCounter}"
                    currentUtteranceId = utteranceId
                    speaking = true
                    runCatching {
                        engine?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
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
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                notifyDone(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                notifyDone(utteranceId)
            }

            override fun onDone(utteranceId: String?) {
                notifyDone(utteranceId)
            }
        })
    }

    private fun notifyDone(utteranceId: String?) {
        mainHandler.post {
            if (!speaking) return@post
            if (utteranceId != null && currentUtteranceId != null && utteranceId != currentUtteranceId) {
                return@post
            }
            speaking = false
            currentUtteranceId = null
            listener.onSpeakingFinished()
        }
    }

    private fun isTamilInstalled(current: TextToSpeech): Boolean {
        val result = runCatching { current.isLanguageAvailable(Locale("ta", "IN")) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result < TextToSpeech.LANG_AVAILABLE) return false
        val voices = runCatching { current.voices }.getOrNull().orEmpty()
        if (voices.isEmpty()) return true
        return voices.any { it.locale.language.equals("ta", ignoreCase = true) }
    }

    private fun applyLanguage() {
        val current = engine ?: return
        if (!ready) return
        val wantsEnglish = language.equals("English", ignoreCase = true)
        val locale = if (wantsEnglish) Locale("en", "IN") else Locale("ta", "IN")
        var result = runCatching { current.setLanguage(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (!wantsEnglish) {
                // Tamil voice missing: speak with the English voice and tell the listener once.
                runCatching { current.setLanguage(Locale("en", "IN")) }
                if (warnedLanguage != "Tamil") {
                    warnedLanguage = "Tamil"
                    listener.onLanguageUnavailable("Tamil")
                }
            } else if (warnedLanguage != "English") {
                warnedLanguage = "English"
                result = runCatching { current.setLanguage(Locale.US) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                listener.onLanguageUnavailable("English")
            }
        }
    }

    private fun applySpeed() {
        val current = engine ?: return
        if (!ready) return
        runCatching { current.setSpeechRate(speed.coerceIn(0.5f, 2.0f)) }
    }
}
