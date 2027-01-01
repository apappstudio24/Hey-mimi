package com.mimi.app.studio.wake

import android.content.Context
import com.mimi.app.studio.BuildConfig
import java.io.File

/**
 * Wake word setup: Picovoice AccessKey from BuildConfig (local.properties) and
 * the custom keyword file assets/mimi.ppn. Both are optional for the build.
 */
object WakeWordConfig {
    const val KEYWORD_ASSET = "mimi.ppn"
    private const val KEYWORD_FILE = "mimi.ppn"

    fun accessKey(): String = BuildConfig.PICOVOICE_ACCESS_KEY

    fun hasKey(): Boolean = accessKey().isNotBlank()

    fun hasKeywordFile(context: Context): Boolean = runCatching {
        context.assets.open(KEYWORD_ASSET).use { it.read() }
        true
    }.getOrDefault(false)

    fun isConfigured(context: Context): Boolean = hasKey() && hasKeywordFile(context)

    fun copyKeywordToFiles(context: Context): File? = runCatching {
        val target = File(context.filesDir, KEYWORD_FILE)
        if (!target.exists() || target.length() == 0L) {
            context.assets.open(KEYWORD_ASSET).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        target
    }.getOrNull()
}
