package com.mimi.app.studio.crash

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import com.mimi.app.studio.BuildConfig
import com.mimi.app.studio.MimiApp
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.permissions.PermissionId
import com.mimi.app.studio.permissions.PermissionRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.runBlocking

/**
 * Crash reporter. Writes the last uncaught crash to filesDir/crash/last_crash.txt
 * and adds one line to the Logs table with tag CRASH. Nothing is sent anywhere.
 */
object CrashReporter {
    const val TAG = "CRASH"
    private const val DIR_NAME = "crash"
    private const val FILE_NAME = "last_crash.txt"

    private val permissionIds = listOf(
        PermissionId.MICROPHONE,
        PermissionId.NOTIFICATIONS,
        PermissionId.CONTACTS,
        PermissionId.PHONE_CALLS,
        PermissionId.LOCATION,
        PermissionId.OVERLAY,
        PermissionId.ACCESSIBILITY,
        PermissionId.NOTIFICATION_ACCESS,
        PermissionId.USAGE_ACCESS,
        PermissionId.EXACT_ALARM,
        PermissionId.BATTERY_OPTIMIZATION,
        PermissionId.ASSISTANT_ROLE,
    )

    /** Chains a crash handler in front of the default Android handler. */
    fun install(app: Application) {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeCrash(app, thread, throwable) }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    fun crashFile(context: Context): File =
        File(File(context.applicationContext.filesDir, DIR_NAME), FILE_NAME)

    fun hasCrash(context: Context): Boolean =
        runCatching { crashFile(context).exists() }.getOrDefault(false)

    fun readReport(context: Context): String? = runCatching {
        val file = crashFile(context)
        if (file.exists()) file.readText() else null
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { crashFile(context).delete() }
    }

    /** Writes a caught launch error to logcat and to the Logs table (tag CRASH). */
    fun log(context: Context, message: String, throwable: Throwable? = null) {
        val line = if (throwable == null) {
            message
        } else {
            "$message: ${throwable.javaClass.name}: ${throwable.message.orEmpty()}"
        }
        runCatching {
            if (throwable == null) {
                android.util.Log.e(TAG, line)
            } else {
                android.util.Log.e(TAG, line, throwable)
            }
        }
        runCatching {
            val app = context.applicationContext as? MimiApp ?: return
            Thread {
                runCatching {
                    runBlocking { app.logRepository.log(LogLevels.ERROR, TAG, line) }
                }
            }.start()
        }
    }

    /** Debug-only crash test. Throws on the calling thread so the crash handler runs. */
    fun crashNow(message: String = "Test crash from debug button") {
        throw RuntimeException(message)
    }

    fun copyToClipboard(context: Context, text: String): Boolean = runCatching {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        manager.setPrimaryClip(ClipData.newPlainText("Mimi crash report", text))
        true
    }.getOrDefault(false)

    private fun writeCrash(app: Application, thread: Thread, throwable: Throwable) {
        val report = buildReport(app, thread, throwable)
        runCatching {
            val file = crashFile(app)
            file.parentFile?.mkdirs()
            file.writeText(report)
        }
        val summary = buildSummary(throwable)
        runCatching { android.util.Log.e(TAG, report) }
        runCatching {
            val mimi = app as? MimiApp ?: return@runCatching
            val worker = Thread {
                runCatching {
                    runBlocking { mimi.logRepository.log(LogLevels.ERROR, TAG, summary) }
                }
            }
            worker.start()
            worker.join(1500)
        }
    }

    private fun buildSummary(throwable: Throwable): String {
        val top = throwable.stackTrace.firstOrNull()?.let { "${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }
            .orEmpty()
        return "Crash: ${throwable.javaClass.name}: ${throwable.message.orEmpty()} at $top"
    }

    private fun buildReport(app: Application, thread: Thread, throwable: Throwable): String =
        buildString {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            appendLine("Mimi crash report")
            appendLine("time: $stamp")
            appendLine("versionCode: ${BuildConfig.VERSION_CODE}")
            appendLine("androidSdk: ${Build.VERSION.SDK_INT}")
            appendLine("device: ${Build.BRAND} ${Build.MODEL}")
            appendLine("thread: ${thread.name}")
            appendLine("exception: ${throwable.javaClass.name}")
            appendLine("message: ${throwable.message.orEmpty()}")
            appendLine("permissions:")
            val repository = PermissionRepository(app)
            for (id in permissionIds) {
                val state = runCatching {
                    repository.isGranted(id, false).name
                }.getOrDefault("UNKNOWN")
                appendLine("  ${id.name}: $state")
            }
            appendLine("stack trace:")
            appendLine(throwable.stackTraceToString())
        }
}
