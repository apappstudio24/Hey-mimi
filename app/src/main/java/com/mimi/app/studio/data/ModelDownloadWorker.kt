package com.mimi.app.studio.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Downloads a catalog model into app-private storage with WorkManager.
 * It does not load or run the model.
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
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 60_000
                instanceFollowRedirects = true
            }
            val code = connection.responseCode
            if (code !in 200..299) return@withContext if (code in 400..499) Result.failure() else Result.retry()

            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (temp.length() <= 0L) {
                temp.delete()
                return@withContext Result.retry()
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.delete()
                return@withContext Result.failure()
            }
            Result.success()
        } catch (error: IOException) {
            temp.delete()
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
        const val MODELS_DIR = "models"

        fun modelsDirectory(context: Context): File =
            File(context.applicationContext.filesDir, MODELS_DIR)

        fun modelFile(context: Context, fileName: String): File =
            File(modelsDirectory(context), fileName)
    }
}
