package com.mimi.app.studio.wake

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mimi.app.studio.MainActivity
import com.mimi.app.studio.R
import com.mimi.app.studio.data.LogLevels
import ai.picovoice.porcupine.Porcupine
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Foreground microphone service that listens for the "Mimi" wake word with Porcupine.
 * On detection it hands the microphone to the voice input screen and resumes afterwards.
 */
class MimiWakeService : Service() {
    private var porcupine: Porcupine? = null
    private var audioRecord: AudioRecord? = null
    private var worker: Thread? = null

    @Volatile
    private var running = false

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startInForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_STICKY
        if (!WakeWordConfig.isConfigured(this)) {
            log("Wake word not configured")
            stopSelf()
            return START_NOT_STICKY
        }
        val microphone = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!microphone) {
            log("Wake word stopped: microphone permission missing")
            stopSelf()
            return START_NOT_STICKY
        }
        return try {
            startEngine()
            START_STICKY
        } catch (t: Throwable) {
            log("Wake engine failed: ${t.message ?: t.javaClass.simpleName}")
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        AudioHandoffController.markActive(false)
        worker?.interrupt()
        runCatching { worker?.join(600) }
        worker = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { porcupine?.delete() }
        porcupine = null
        super.onDestroy()
    }

    private fun startInForeground(): Boolean {
        return try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Mimi Active",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Wake word listening"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
            val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Mimi Active")
                .setContentText("Wake word listening")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (t: Throwable) {
            log("Foreground start failed: ${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    private fun startEngine() {
        val keywordPath = WakeWordConfig.copyKeywordToFiles(this)
            ?: throw IllegalStateException("keyword file not readable")
        val engine = Porcupine.Builder()
            .setAccessKey(WakeWordConfig.accessKey())
            .setKeywordPath(keywordPath.absolutePath)
            .setSensitivity(SENSITIVITY)
            .build(this)
        porcupine = engine
        val sampleRate = engine.sampleRate
        val frameLength = engine.frameLength
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, frameLength * 2 * 2),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            throw IllegalStateException("AudioRecord not ready")
        }
        audioRecord = record
        record.startRecording()
        running = true
        isRunning = true
        AudioHandoffController.markActive(true)
        log("Wake word listening started")
        worker = thread(name = "MimiWake", isDaemon = true) {
            val buffer = ShortArray(frameLength)
            while (running && !Thread.currentThread().isInterrupted) {
                if (AudioHandoffController.paused) {
                    runCatching { Thread.sleep(100) }
                    continue
                }
                val read = runCatching { record.read(buffer, 0, frameLength) }.getOrDefault(-1)
                if (read < 0) break
                if (read == 0) continue
                val keywordIndex = runCatching { engine.process(buffer) }.getOrDefault(-1)
                if (keywordIndex >= 0) {
                    onWakeWord()
                }
            }
        }
    }

    private fun onWakeWord() {
        if (!running) return
        AudioHandoffController.pauseForVoice()
        log("Wake word detected")
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VOICE_COMMAND
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        runCatching { startActivity(intent) }.onFailure {
            AudioHandoffController.resumeAfterVoice()
        }
        // If the voice screen never starts, resume listening after 30 seconds.
        mainHandler.postDelayed({ AudioHandoffController.resumeAfterVoice() }, 30_000L)
    }

    private fun log(message: String) {
        android.util.Log.i("Wake", message)
        val app = applicationContext as? com.mimi.app.studio.MimiApp ?: return
        ioScope.launch {
            runCatching { app.logRepository.log(LogLevels.INFO, "Wake", message) }
        }
    }

    companion object {
        private const val CHANNEL_ID = "mimi_wake"
        private const val NOTIFICATION_ID = 4302
        private const val SENSITIVITY = 0.6f

        private val ioScope = CoroutineScope(Dispatchers.IO)

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val configured = runCatching { WakeWordConfig.isConfigured(context) }.getOrDefault(false)
            if (!configured) {
                logEvent(context, "Wake word not configured")
                return
            }
            val microphone = runCatching {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
            if (!microphone) {
                logEvent(context, "Wake word not configured: microphone not granted")
                return
            }
            val intent = Intent(context, MimiWakeService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: SecurityException) {
                logEvent(context, "Wake start blocked: SecurityException ${e.message.orEmpty()}")
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is android.app.ForegroundServiceStartNotAllowedException
                ) {
                    logEvent(context, "Wake start not allowed: ${e.message.orEmpty()}")
                } else {
                    logEvent(context, "Wake start failed: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }

        private fun logEvent(context: Context, message: String) {
            android.util.Log.i("Wake", message)
            val app = context.applicationContext as? com.mimi.app.studio.MimiApp ?: return
            ioScope.launch {
                runCatching { app.logRepository.log(LogLevels.INFO, "Wake", message) }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, MimiWakeService::class.java)) }
        }
    }
}
