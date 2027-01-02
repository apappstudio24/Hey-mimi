package com.mimi.app.studio.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Downloads a catalog model into app-private storage with WorkManager.
 * It reports progress, resumes from a partial .part file with an HTTP Range request,
 * and can be cancelled. It does not load or run the model.
 */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString(KEY_URL).orEmpty()
        val fileName = inputData.getString(KEY_FILE_NAME).orEmpty()
        if (url.isBlank() || fileName.isBlank()) return@withContext Result.failure()

        val directory = File(applicationContext.filesDir, MODELS_DIR)
        if (!directory.exists() && !directory.mkdirs()) return@withContext Result.failure()
        val target = File(directory, fileName)
        val temp = File(directory, "$fileName.part")

        var connection: HttpURLConnection? = null
        try {
            val resumeFrom = if (temp.exists() && temp.length() > 0L) temp.length() else 0L
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                if (resumeFrom > 0L) {
                    setRequestProperty("Range", "bytes=$resumeFrom-")
                }
            }
            val code = connection.responseCode
            val appending = code == HttpURLConnection.HTTP_PARTIAL && resumeFrom > 0L
            if (code == HttpURLConnection.HTTP_OK && resumeFrom > 0L) {
                // Server ignored the Range header: start again from zero.
                temp.delete()
            }
            if (code !in 200..299) {
                return@withContext if (code in 400..499) Result.failure() else Result.retry()
            }
            val startOffset = if (appending) resumeFrom else 0L
            val contentLength = connection.contentLengthLong
            val total = if (contentLength > 0L) startOffset + contentLength else -1L

            connection.inputStream.use { input ->
                temp.outputStream().use { fileOutput ->
                    val output = java.io.BufferedOutputStream(fileOutput)
                    val buffer = ByteArray(64 * 1024)
                    var written = startOffset
                    var lastPercent = -1
                    var lastReport = 0L
                    while (true) {
                        if (isStopped) break
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0L) {
                            val percent = ((written * 100L) / total).toInt().coerceIn(0, 100)
                            val now = System.currentTimeMillis()
                            if (percent != lastPercent && (percent == 100 || now - lastReport >= 400L)) {
                                lastPercent = percent
                                lastReport = now
                                setProgressAsync(workDataOf(KEY_PROGRESS to percent))
                            }
                        }
                    }
                    output.flush()
                }
            }
            if (isStopped) return@withContext Result.retry()
            if (temp.length() <= 0L) {
                temp.delete()
                return@withContext Result.retry()
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                return@withContext Result.failure()
            }
            setProgressAsync(workDataOf(KEY_PROGRESS to 100))
            Result.success()
        } catch (error: IOException) {
            // Keep the .part file so the next run resumes from it.
            Result.retry()
        } catch (error: Exception) {
            temp.delete()
            Result.failure()
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_PROGRESS = "progress"
        const val MODELS_DIR = "models"

        fun modelsDirectory(context: Context): File =
            File(context.applicationContext.filesDir, MODELS_DIR)

        fun modelFile(context: Context, fileName: String): File =
            File(modelsDirectory(context), fileName)
    }
}
