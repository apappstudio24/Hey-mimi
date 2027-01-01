package com.mimi.app.studio.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Wraps Android SpeechRecognizer. All recognizer calls run on the main thread.
 */
class VoiceInputController(
    context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onListeningChanged(listening: Boolean)
        fun onPartial(text: String)
        fun onLevel(level: Float)
        fun onFinal(text: String)
        fun onError(message: String)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var languageTag = "ta-IN"
    private var listening = false

    fun setLanguage(tag: String) {
        languageTag = tag
    }

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun start() {
        runOnMain { startOnMain() }
    }

    fun stop() {
        runOnMain {
            if (listening) {
                runCatching { recognizer?.stopListening() }
            }
        }
    }

    fun cancel() {
        runOnMain {
            if (listening) {
                runCatching { recognizer?.cancel() }
                finish()
            }
        }
    }

    fun destroy() {
        runOnMain {
            runCatching { recognizer?.destroy() }
            recognizer = null
            listening = false
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun startOnMain() {
        val created = runCatching {
            val existing = recognizer ?: SpeechRecognizer
                .createSpeechRecognizer(appContext)
                .also { recognizer = it }
            existing.setRecognitionListener(recognitionListener)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }
            listening = true
            listener.onListeningChanged(true)
            existing.startListening(intent)
        }
        if (created.isFailure) {
            listening = false
            listener.onListeningChanged(false)
            listener.onError(MSG_ERROR_GENERIC)
        }
    }

    private fun finish() {
        listening = false
        listener.onLevel(0f)
        listener.onListeningChanged(false)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit

        override fun onBeginningOfSpeech() {
            listener.onLevel(0.4f)
        }

        override fun onRmsChanged(rmsdB: Float) {
            val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            listener.onLevel(level)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            listener.onLevel(0f)
        }

        override fun onError(error: Int) {
            finish()
            listener.onError(errorMessage(error))
        }

        override fun onResults(results: Bundle?) {
            val text = firstResult(results).orEmpty()
            finish()
            if (text.isBlank()) {
                listener.onError(MSG_NO_SPEECH)
            } else {
                listener.onFinal(text)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            firstResult(partialResults)?.takeIf { it.isNotBlank() }?.let {
                listener.onPartial(it)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun firstResult(bundle: Bundle?): String? {
        val list = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        return list?.firstOrNull()?.trim()
    }

    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        -> MSG_NO_SPEECH

        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        SpeechRecognizer.ERROR_SERVER,
        -> MSG_NETWORK

        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
        -> MSG_LANGUAGE

        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        -> MSG_BUSY

        else -> MSG_ERROR_GENERIC
    }

    companion object {
        const val MSG_NO_SPEECH = "பாஸ், பேச்சு கேக்கல. இன்னொரு தடவை சொல்லுங்க."
        const val MSG_NETWORK = "நெட்வொர்க் இல்ல பாஸ், குரல் புரியல."
        const val MSG_LANGUAGE = "இந்த மொழி குரல் வசதி இந்த போன்ல இல்ல பாஸ்."
        const val MSG_BUSY = "குரல் சேவை பிசியா இருக்கு பாஸ். சின்ன நேரம் கழிச்சு முயற்சி பண்ணுங்க."
        const val MSG_ERROR_GENERIC = "குரல் கேக்கல பாஸ். மறுபடி முயற்சி பண்ணுங்க."
    }
}
