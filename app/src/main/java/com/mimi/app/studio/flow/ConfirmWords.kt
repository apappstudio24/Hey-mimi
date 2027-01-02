package com.mimi.app.studio.flow

import android.content.Context
import java.util.Locale
import org.json.JSONObject

/**
 * Loads assets/confirm_words.json and classifies short yes/no answers.
 * Input is normalized first: lowercase, punctuation removed, trimmed.
 */
object ConfirmWords {
    enum class Answer { YES, NO }

    private const val ASSET = "confirm_words.json"
    private val FILLER_WORDS = setOf("பாஸ்", "பா", "boss", "pa", "please", "தயவுசெய்து")

    @Volatile
    private var yesWords: List<String> = emptyList()

    @Volatile
    private var noWords: List<String> = emptyList()

    @Volatile
    private var loaded = false

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        runCatching {
            val raw = context.applicationContext.assets.open(ASSET)
                .bufferedReader()
                .use { it.readText() }
            val groups = JSONObject(raw).optJSONObject("groups")
            fun read(key: String): List<String> {
                val array = groups?.optJSONArray(key) ?: return emptyList()
                return (0 until array.length())
                    .map { normalize(array.optString(it)) }
                    .filter { it.isNotEmpty() }
            }
            yesWords = read("YES")
            noWords = read("NO")
        }
        loaded = true
    }

    fun classify(context: Context, text: String): Answer? {
        load(context)
        val normalized = normalize(text)
        if (normalized.isEmpty()) return null
        val trimmed = stripFillers(normalized)
        if (trimmed.isEmpty()) return null
        if (yesWords.any { it == trimmed || it == normalized }) return Answer.YES
        if (noWords.any { it == trimmed || it == normalized }) return Answer.NO
        return null
    }

    fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun stripFillers(normalized: String): String =
        normalized.split(" ")
            .filter { it.isNotEmpty() && it !in FILLER_WORDS }
            .joinToString(" ")
}
