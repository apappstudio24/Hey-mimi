package com.mimi.app.studio.actions

import android.content.Context
import android.content.Intent
import android.provider.Settings
import java.util.Locale

/**
 * Opens common phone apps from simple spoken commands.
 */
object AppLauncher {
    enum class Target(val label: String) {
        WHATSAPP("வாட்ஸ்அப்"),
        YOUTUBE("யூடியூப்"),
        DIALER("போன்"),
        SETTINGS("செட்டிங்ஸ்"),
    }

    private val triggers: Map<Target, List<String>> = mapOf(
        Target.WHATSAPP to listOf(
            "open whatsapp",
            "whatsapp open pannu",
            "whatsapp open",
            "whatsapp thira",
            "வாட்ஸ்அப் ஓபன் பண்ணு",
            "வாட்ஸ்அப்பைத் திறக்கவும்",
            "வாட்ஸ்அப் ஓபன்",
            "வாட்ஸ்அப் திற",
        ),
        Target.YOUTUBE to listOf(
            "open youtube",
            "youtube open pannu",
            "youtube open",
            "youtube thira",
            "யூடியூப் ஓபன் பண்ணு",
            "யூடியூப்பைத் திறக்கவும்",
            "யூடியூப் ஓபன்",
            "யூடியூப் திற",
        ),
        Target.DIALER to listOf(
            "open dialer",
            "dialer open pannu",
            "open phone app",
            "open phone dialer",
            "டயலர் ஓபன் பண்ணு",
            "டயலரைத் திறக்கவும்",
            "டயலர் ஓபன்",
            "போன் அப்பைத் திற",
            "போனைத் திற",
        ),
        Target.SETTINGS to listOf(
            "open settings",
            "open phone settings",
            "settings open pannu",
            "செட்டிங்ஸ் ஓபன் பண்ணு",
            "செட்டிங்ஸைத் திறக்கவும்",
            "செட்டிங்ஸ் ஓபன்",
            "செட்டிங்ஸ் திற",
        ),
    )

    private val normalizedTriggers: List<Pair<Target, String>> by lazy {
        triggers.flatMap { (target, phrases) ->
            phrases.map { phrase -> target to normalize(phrase) }
        }
    }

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

    fun open(context: Context, target: Target): String {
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
        val launched = runCatching {
            if (intent == null) {
                false
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }
        }.getOrDefault(false)
        return if (launched) {
            "${target.label} ஓபன் பண்ணிட்டேன் பாஸ்."
        } else {
            "${target.label} இந்த போன்ல இல்ல பாஸ்."
        }
    }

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
