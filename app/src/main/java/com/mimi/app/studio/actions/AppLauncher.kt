package com.mimi.app.studio.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONObject

/**
 * Opens phone apps from spoken commands. App names, labels and package names come from
 * assets/app_aliases.json, so new apps can be added without code changes.
 */
object AppLauncher {
    data class AppTarget(
        val key: String,
        val label: String,
        val packages: List<String>,
        val aliases: List<String>,
        val special: String = "",
    )

    data class LaunchResult(
        val target: AppTarget,
        val success: Boolean,
        val packageName: String,
        val message: String,
    )

    private const val APPS_ASSET = "app_aliases.json"

    private val commandWords = setOf(
        "open", "please", "app", "pannu", "panu", "pannunga", "thira", "thirakka",
        "ஓபன்", "திற", "திறக்க", "திறக்கவும்", "பண்ணு", "பணு", "பண்ணுங்க",
        "அப்", "தயவுசெய்து",
    )

    private val youtubeWords = setOf(
        "youtube", "யூடியூப்", "யூடியூப்ல", "யூடியூப்பில்", "யூடியூபில்",
    )

    private val youtubeStopWords = setOf(
        "open", "youtube", "யூடியூப்", "யூடியூப்ல", "யூடியூப்பில்", "யூடியூபில்",
        "search", "play", "please",
        "தேடு", "தேடுங்க", "தேடணும்", "தேடி", "தேட",
        "pannu", "panu", "பண்ணு", "பணு", "பண்ணுங்க",
        "la", "ல",
    )

    private val spokenNumbers = mapOf(
        "zero" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4",
        "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9",
        "ten" to "10", "eleven" to "11", "twelve" to "12", "thirteen" to "13",
        "fourteen" to "14", "fifteen" to "15", "sixteen" to "16", "seventeen" to "17",
        "eighteen" to "18", "nineteen" to "19", "twenty" to "20", "thirty" to "30",
        "forty" to "40", "fifty" to "50", "sixty" to "60", "seventy" to "70",
        "eighty" to "80", "ninety" to "90", "hundred" to "100", "thousand" to "1000",
    )

    private var cachedApps: List<AppTarget>? = null
    private var cachedFor: Context? = null

    private fun apps(context: Context): List<AppTarget> {
        val appContext = context.applicationContext
        val existing = cachedApps
        if (existing != null && cachedFor === appContext) return existing
        val loaded = runCatching {
            val raw = appContext.assets.open(APPS_ASSET).bufferedReader().use { it.readText() }
            val array = JSONObject(raw).optJSONArray("apps") ?: return emptyList()
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val key = item.optString("key")
                val label = item.optString("label").ifBlank { key }
                val packagesArray = item.optJSONArray("packages")
                val packages = if (packagesArray != null) {
                    (0 until packagesArray.length()).map { packagesArray.optString(it) }
                        .filter { it.isNotBlank() }
                } else {
                    emptyList()
                }
                val aliasesArray = item.optJSONArray("aliases")
                val aliases = if (aliasesArray != null) {
                    (0 until aliasesArray.length()).map { aliasesArray.optString(it) }
                        .filter { it.isNotBlank() }
                } else {
                    emptyList()
                }
                AppTarget(
                    key = key,
                    label = label,
                    packages = packages,
                    aliases = aliases,
                    special = item.optString("special"),
                )
            }
        }.getOrDefault(emptyList())
        cachedApps = loaded
        cachedFor = appContext
        return loaded
    }

    /** Returns the app for "open <app>" style commands, or an unknown-app target for other "open <x>" commands. */
    fun match(context: Context, input: String): AppTarget? {
        val compact = normalize(input)
        if (compact.isEmpty()) return null
        for (app in apps(context)) {
            for (rawAlias in app.aliases) {
                val alias = normalize(rawAlias)
                if (alias.isEmpty()) continue
                if (matchesAlias(compact, alias)) return app
            }
        }
        val openMatch = Regex("^(?:please |தயவுசெய்து )?open (.+)$").find(compact)
        if (openMatch != null) {
            val rest = openMatch.groupValues[1]
            val cleaned = rest.split(" ")
                .filter { it.isNotBlank() && it !in commandWords }
                .joinToString(" ")
                .trim()
            if (cleaned.isNotEmpty() && cleaned.split(" ").size <= 4) {
                return AppTarget(
                    key = "unknown",
                    label = cleaned,
                    packages = emptyList(),
                    aliases = listOf(cleaned),
                    special = "missing",
                )
            }
        }
        return null
    }

    private fun matchesAlias(compact: String, alias: String): Boolean {
        if (compact == alias) return true
        if (!" $compact ".contains(" $alias ")) return false
        val leftover = compact.split(" ")
            .filter { it.isNotBlank() && it !in commandWords }
            .joinToString(" ")
        return leftover == alias
    }

    /**
     * Returns the cleaned YouTube search query for commands such as
     * "open YouTube search song", "youtube la song search pannu", "யூடியூப்ல <query> தேடு"
     * and "youtube song". Returns null when the input is not a YouTube search command
     * (for example plain "open YouTube").
     */
    fun matchYouTubeSearch(input: String): String? {
        val compact = normalize(input)
        if (compact.isEmpty()) return null
        val tokens = compact.split(" ")
        val hasYouTube = tokens.any { it in youtubeWords } ||
            compact.contains("youtube") || compact.contains("யூடியூப்")
        if (!hasYouTube) return null
        val queryTokens = tokens
            .filter { it.isNotEmpty() && it !in youtubeStopWords && it !in youtubeWords }
            .map { token -> spokenNumbers[token] ?: token }
        val query = queryTokens.joinToString(" ").trim()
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
    fun open(context: Context, target: AppTarget): LaunchResult {
        val appContext = context.applicationContext
        if (target.special == "missing" || (target.packages.isEmpty() && target.special.isEmpty())) {
            return LaunchResult(target, false, "", missingMessage(appContext, target))
        }
        val intent: Intent? = when (target.special) {
            "dial" -> Intent(Intent.ACTION_DIAL)
            "settings" -> Intent(Settings.ACTION_SETTINGS)
            else -> packageLaunchIntent(appContext, target.packages)
        }
        if (intent == null) {
            return LaunchResult(target, false, target.packages.firstOrNull().orEmpty(), missingMessage(appContext, target))
        }
        val launched = try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (error: ActivityNotFoundException) {
            false
        } catch (error: Exception) {
            false
        }
        val pkg = intent.component?.packageName
            ?: intent.`package`
            ?: target.packages.firstOrNull().orEmpty()
        return if (launched) {
            LaunchResult(target, true, pkg, "சரி பாஸ், ${target.label} திறக்கிறேன்.")
        } else {
            LaunchResult(target, false, pkg, missingMessage(appContext, target))
        }
    }

    private fun missingMessage(context: Context, target: AppTarget): String {
        val name = if (target.key == "unknown") target.label else target.label
        return "$name இந்த ஃபோன்ல கண்டுபிடிக்க முடியல பாஸ்."
    }

    private fun packageLaunchIntent(context: Context, packages: List<String>): Intent? {
        val manager = context.packageManager
        for (pkg in packages) {
            val intent = runCatching { manager.getLaunchIntentForPackage(pkg) }.getOrNull()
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
