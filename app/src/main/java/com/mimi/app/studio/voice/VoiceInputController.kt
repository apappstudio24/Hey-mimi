package com.mimi.app.studio.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Wraps Android SpeechRecognizer. All recognizer calls run on the main thread.
 * Offline first: prefers the on-device recognizer when the phone supports it.
 * One listen window is at most LISTEN_TIMEOUT_MS; silence ends it earlier.
 */
class VoiceInputController(
    context: Context,
    private val listener: Listener,
    private val log: (level: String, message: String) -> Unit = { _, _ -> },
) {
    interface Listener {
        fun onListeningChanged(listening: Boolean)
        fun onPartial(text: String)
        fun onLevel(level: Float)
        fun onFinal(text: String)

        /** retryable is true for ERROR_NO_MATCH and ERROR_SPEECH_TIMEOUT. */
        fun onError(message: String, openVoiceSettings: Boolean, retryable: Boolean)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var onDevice = false
    private var languageTag = "en-IN"
    private var listening = false

    private val timeoutRunnable = Runnable {
        if (listening) {
            log("INFO", "listen window timeout")
            runCatching { recognizer?.stopListening() }
        }
    }

    fun setLanguage(tag: String) {
        languageTag = tag
    }

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    /** Starts one listen window of at most [timeoutMs]. Stops on silence. */
    fun start(timeoutMs: Long = LISTEN_TIMEOUT_MS) {
        runOnMain { startOnMain(timeoutMs) }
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
            mainHandler.removeCallbacks(timeoutRunnable)
            if (listening) {
                runCatching { recognizer?.cancel() }
                finish()
            }
        }
    }

    fun destroy() {
        runOnMain {
            mainHandler.removeCallbacks(timeoutRunnable)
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

    private fun startOnMain(timeoutMs: Long) {
        mainHandler.removeCallbacks(timeoutRunnable)
        val created = runCatching {
            val existing = recognizer ?: createRecognizer().also { recognizer = it }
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
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }
            log("INFO", "start lang=$languageTag onDevice=$onDevice preferOffline=true maxMs=$timeoutMs")
            listening = true
            listener.onListeningChanged(true)
            existing.startListening(intent)
            mainHandler.postDelayed(timeoutRunnable, timeoutMs)
        }
        if (created.isFailure) {
            listening = false
            mainHandler.removeCallbacks(timeoutRunnable)
            listener.onListeningChanged(false)
            listener.onError(MSG_GENERIC, false, false)
        }
    }

    private fun createRecognizer(): SpeechRecognizer {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        ) {
            onDevice = true
            return SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        }
        onDevice = false
        return SpeechRecognizer.createSpeechRecognizer(appContext)
    }

    private fun finish() {
        mainHandler.removeCallbacks(timeoutRunnable)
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
            val (message, openVoiceSettings) = errorMessage(error)
            val retryable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            log("WARN", "error=$error name=${errorName(error)} -> $message")
            finish()
            listener.onError(message, openVoiceSettings, retryable)
        }

        override fun onResults(results: Bundle?) {
            val text = firstResult(results).orEmpty()
            finish()
            if (text.isBlank()) {
                listener.onError(MSG_NO_SPEECH, false, true)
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

    private fun errorMessage(error: Int): Pair<String, Boolean> = when (error) {
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        -> MSG_NETWORK to true

        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
        -> MSG_LANGUAGE to false

        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        -> MSG_NO_SPEECH to false

        else -> MSG_GENERIC to false
    }

    private fun errorName(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "ERROR_LANGUAGE_NOT_SUPPORTED"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "ERROR_LANGUAGE_UNAVAILABLE"
        SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
        SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
        SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO"
        else -> "ERROR_OTHER"
    }

    companion object {
        const val LISTEN_TIMEOUT_MS = 8_000L
        const val MSG_NO_SPEECH = "குரல் கேக்கல பாஸ், மறுபடி சொல்லுங்க."
        const val MSG_NETWORK =
            "இணையம் இல்ல பாஸ். குரல் offline pack-ஐ Settings-ல install பண்ணுங்க."
        const val MSG_LANGUAGE =
            "இந்த மொழி குரல் pack போன்ல இல்ல பாஸ். Settings-ல மொழியை மாத்துங்க."
        const val MSG_GENERIC = "குரல் வேலை செய்யல பாஸ்."
    }
}
