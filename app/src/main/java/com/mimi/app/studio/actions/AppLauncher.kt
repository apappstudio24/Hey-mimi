package com.mimi.app.studio.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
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
