package com.mimi.app.studio.llm

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Loads the MediaPipe LLM Inference .task model by reflection, so the app builds
 * and runs even when the MediaPipe library is missing. Every call catches Throwable.
 */
class MediaPipeLlmEngine(context: Context) : LlmEngine {
    private val appContext = context.applicationContext

    @Volatile
    private var inference: Any? = null

    override val isLoaded: Boolean
        get() = inference != null

    override suspend fun load(modelPath: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val llmClass = Class.forName(LLM_CLASS)
            val optionsClass = Class.forName(OPTIONS_CLASS)
            val builderClass = Class.forName(BUILDER_CLASS)
            val builder = optionsClass.getMethod("builder").invoke(null)
            builderClass.getMethod("setModelPath", String::class.java).invoke(builder, modelPath)
            runCatching {
                builderClass.getMethod("setMaxTokens", Int::class.javaPrimitiveType).invoke(builder, MAX_TOKENS)
            }
            val options = builderClass.getMethod("build").invoke(builder)
            val instance = llmClass
                .getMethod("createFromOptions", Context::class.java, optionsClass)
                .invoke(null, appContext, options)
            inference = instance
            instance != null
        } catch (t: Throwable) {
            inference = null
            false
        }
    }

    override suspend fun answer(prompt: String): String? {
        val current = inference ?: return null
        if (prompt.isBlank()) return null
        return withTimeoutOrNull(TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                try {
                    val result = current.javaClass
                        .getMethod("generateResponse", String::class.java)
                        .invoke(current, prompt) as? String
                    result?.trim()?.takeIf { it.isNotEmpty() }
                } catch (t: Throwable) {
                    null
                }
            }
        }
    }

    override fun close() {
        val current = inference
        inference = null
        if (current != null) {
            runCatching { current.javaClass.getMethod("close").invoke(current) }
        }
    }

    companion object {
        private const val LLM_CLASS =
            "com.google.mediapipe.tasks.genai.llminference.LlmInference"
        private const val OPTIONS_CLASS =
            "com.google.mediapipe.tasks.genai.llminference.LlmInference\$LlmInferenceOptions"
        private const val BUILDER_CLASS =
            "com.google.mediapipe.tasks.genai.llminference.LlmInference\$LlmInferenceOptions\$Builder"
        private const val MAX_TOKENS = 512
        private const val TIMEOUT_MS = 20_000L
    }
}
