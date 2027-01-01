package com.mimi.app.studio.llm

/**
 * Offline language model interface. Answers general questions when no script or rule matches.
 */
interface LlmEngine {
    val isLoaded: Boolean

    /** Loads a model file. Returns true when the model is ready. Never throws. */
    suspend fun load(modelPath: String): Boolean

    /** Returns the model answer, or null when the model is missing, fails, or times out. Never throws. */
    suspend fun answer(prompt: String): String?

    fun close()
}
