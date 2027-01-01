package com.mimi.app.studio.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import java.net.URLEncoder
import java.util.Locale

/**
 * Opens common phone apps from simple spoken commands.
 */
object AppLauncher {
    enum class Target(val label: String, val packageName: String) {
        WHATSAPP("வாட்ஸ்அப்", "com.whatsapp"),
        YOUTUBE("யூடியூப்", "com.google.android.youtube"),
        DIALER("டயலர்", "com.google.android.dialer"),
        SETTINGS("செட்டிங்ஸ்", "com.android.settings"),
    }

    data class LaunchResult(
        val target: Target,
        val success: Boolean,
        val packageName: String,
        val message: String,
    )

    private val triggers: Map<Target, List<String>> = mapOf(
        Target.WHATSAPP to listOf(
            "open whatsapp",
            "whatsapp open pannu",
            "whatsapp open panu",
            "whatsapp open",
            "whatsapp thira",
            "whatsapp thirakka",
            "வாட்ஸ்அப் ஓபன் பண்ணு",
            "வாட்ஸ்அப் ஓபன் பணு",
            "வாட்ஸ்அப்பைத் திறக்கவும்",
            "வாட்ஸ்அப் ஓபன்",
            "வாட்ஸ்அப் திற",
            "வாட்ஸ்அப் திறக்க",
        ),
        Target.YOUTUBE to listOf(
            "open youtube",
            "youtube open pannu",
            "youtube open panu",
            "youtube open",
            "youtube thira",
            "youtube thirakka",
            "யூடியூப் ஓபன் பண்ணு",
            "யூடியூப் ஓபன் பணு",
            "யூடியூப்பைத் திறக்கவும்",
            "யூடியூப் ஓபன்",
            "யூடியூப் திற",
            "யூடியூப் திறக்க",
        ),
        Target.DIALER to listOf(
            "open dialer",
            "dialer open pannu",
            "open phone app",
            "open phone dialer",
            "phone dialer thira",
            "டயலர் ஓபன் பண்ணு",
            "டயலர் ஓபன்",
            "டயலர் திற",
            "டயலரைத் திறக்கவும்",
            "போன் அப்பைத் திற",
            "போன் அப் திற",
            "போன் திற",
        ),
        Target.SETTINGS to listOf(
            "open settings",
            "open phone settings",
            "phone settings open",
            "phone settings thira",
            "settings open pannu",
            "settings thira",
            "செட்டிங்ஸ் ஓபன் பண்ணு",
            "செட்டிங்ஸ் ஓபன்",
            "செட்டிங்ஸ் திற",
            "செட்டிங்ஸைத் திறக்கவும்",
            "ஃபோன் செட்டிங்ஸ் திற",
            "ஃபோன் செட்டிங்ஸ் ஓபன்",
            "ஃபோன் செட்டிங்ஸ்",
        ),
    )

    private val normalizedTriggers: List<Pair<Target, String>> by lazy {
        triggers.flatMap { (target, phrases) ->
            phrases.map { phrase -> target to normalize(phrase) }
        }
    }

    private val youtubeWords = setOf("youtube", "யூடியூப்", "யூடியூப்ல", "யூடியூப்பில்", "யூடியூபில்")

    private val youtubeStopWords = setOf(
        "open", "youtube", "யூடியூப்", "யூடியூப்ல", "யூடியூப்பில்", "யூடியூபில்",
        "search", "தேடு", "தேடுங்க", "தேடணும்", "தேடி", "தேட",
        "pannu", "panu", "பண்ணு", "பணு", "பண்ணுங்க",
        "la", "ல", "in", "on", "the", "please", "for", "me",
    )

    fun match(input: String): Target? {
        val compact = normalize(input)
        if (compact.isEmpty()) return null
        return normalizedTriggers.firstOrNull { (_, trigger) ->
            if (trigger.isEmpty()) return@firstOrNull false
            compact == trigger ||
                compact.startsWith("$trigger ") ||
                compact.endsWith(" $trigger") ||
                compact.contains(" $trigger ") ||
                (trigger.any { it.code > 127 } && compact.contains(trigger))
        }?.first
    }

    /**
     * Returns the YouTube search query for commands such as "open YouTube search song",
     * "youtube la song search pannu" and "யூடியூப்ல <query> தேடு". Returns null when the
     * input is not a YouTube search command.
     */
    fun matchYouTubeSearch(input: String): String? {
        val lowered = input.lowercase(Locale.ROOT)
        val tokens = lowered.split(Regex("[\\s,.;:!?\"']+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        val compact = normalize(input)
        val hasYouTube = tokens.any { normalize(it) in youtubeWords } ||
            compact.contains("youtube") || compact.contains("யூடியூப்")
        if (!hasYouTube) return null
        val hasSearch = compact.contains("search") || compact.contains("தேட")
        if (!hasSearch) return null
        val query = compact.split(" ")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in youtubeStopWords }
            .joinToString(" ")
        return query.takeIf { it.isNotBlank() }
    }

    /** Opens YouTube search results. Falls back to the browser when YouTube is not installed. */
    fun openYouTubeSearch(context: Context, query: String): Boolean {
        val encoded = runCatching { URLEncoder.encode(query, "UTF-8") }.getOrNull() ?: query
        val url = "https://www.youtube.com/results?search_query=$encoded"
        val youtube = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = try {
            context.startActivity(youtube)
            true
        } catch (error: ActivityNotFoundException) {
            false
        } catch (error: Exception) {
            false
        }
        if (opened) return true
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(browser)
            true
        } catch (error: Exception) {
            false
        }
    }

    /**
     * Launches the target app. Returns the real result. Never reports success
     * when the launch failed.
     */
    fun open(context: Context, target: Target): LaunchResult {
        val intent = when (target) {
            Target.WHATSAPP -> packageLaunchIntent(
                context,
                listOf("com.whatsapp", "com.whatsapp.w4b"),
            )
            Target.YOUTUBE -> packageLaunchIntent(
                context,
                listOf("com.google.android.youtube"),
            )
            Target.DIALER -> Intent(Intent.ACTION_DIAL)
            Target.SETTINGS -> Intent(Settings.ACTION_SETTINGS)
        }
        if (intent == null) {
            return LaunchResult(target, false, target.packageName, failMessage(target))
        }
        val launched = try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (error: ActivityNotFoundException) {
            false
        } catch (error: Exception) {
            false
        }
        val pkg = intent.component?.packageName ?: intent.`package` ?: target.packageName
        return if (launched) {
            LaunchResult(target, true, pkg, successMessage(target))
        } else {
            LaunchResult(target, false, pkg, failMessage(target))
        }
    }

    private fun successMessage(target: Target): String =
        "சரி பாஸ், ${target.label} திறக்கிறேன்."

    private fun failMessage(target: Target): String =
        "${target.label} இந்த ஃபோன்ல இல்ல பாஸ்."

    private fun packageLaunchIntent(context: Context, packages: List<String>): Intent? {
        val manager = context.packageManager
        for (pkg in packages) {
            val intent = manager.getLaunchIntentForPackage(pkg)
            if (intent != null) return intent
        }
        return null
    }

    private fun normalize(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }
}
