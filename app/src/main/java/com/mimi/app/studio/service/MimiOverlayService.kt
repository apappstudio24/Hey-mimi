package com.mimi.app.studio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mimi.app.studio.MainActivity
import com.mimi.app.studio.MimiApp
import com.mimi.app.studio.R
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.data.SettingsRepository
import com.mimi.app.studio.permissions.PermissionRepository
import com.mimi.app.studio.overlay.BottomVoiceStrip
import com.mimi.app.studio.overlay.CapsuleComposeView
import com.mimi.app.studio.overlay.CapsuleOverlayContent
import com.mimi.app.studio.overlay.OverlayUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Foreground service (type specialUse) that shows the Mimi capsule over other apps.
 * Starts when "Show capsule" is ON and the overlay permission is granted, stops when it is OFF.
 */
class MimiOverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private lateinit var repository: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var capsuleView: CapsuleComposeView? = null
    private var stripView: CapsuleComposeView? = null
    private var capsuleParams: WindowManager.LayoutParams? = null
    private var stripAdded = false
    private var showOnLock = true
    private var positionLoaded = false
    private var positionX = Int.MIN_VALUE
    private var positionY = Int.MIN_VALUE
    private var expandedState = MutableStateFlow(false)
    private var collapseRunnable: Runnable? = null
    private var logging = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        repository = SettingsRepository(this)
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startInForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!PermissionRepository.overlayAllowed(this)) {
            log("Overlay permission missing; capsule not shown")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!logging) {
            logging = true
            scope.launch {
                repository.settings.collect { settings ->
                    if (!settings.capsuleShown) {
                        stopSelf()
                        return@collect
                    }
                    showOnLock = settings.capsuleShownOnLockScreen
                    if (!positionLoaded) {
                        positionLoaded = true
                        positionX = settings.capsuleX
                        positionY = settings.capsuleY
                        if (capsuleView == null) addCapsuleWindow()
                    }
                    updateLockFlag()
                }
            }
            scope.launch {
                OverlayUiState.listening.collect { listening ->
                    if (listening) showStrip() else hideStrip()
                }
            }
            log("Capsule shown")
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
        runCatching { capsuleView?.let { windowManager.removeView(it) } }
        runCatching { stripView?.let { windowManager.removeView(it) } }
        capsuleView?.destroyComposition()
        stripView?.destroyComposition()
        capsuleView = null
        stripView = null
        stripAdded = false
        scope.cancel()
        log("Capsule hidden")
        super.onDestroy()
    }

    private fun startInForeground(): Boolean {
        return try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Mimi Capsule",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Floating Mimi capsule"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
            val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Mimi Capsule")
                .setContentText("Capsule is shown over other apps")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(
                    android.app.PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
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

    private fun addCapsuleWindow() {
        val view = CapsuleComposeView(this) {
            val expanded by expandedState.collectAsState()
            CapsuleOverlayContent(
                expanded = expanded,
                onTap = { toggleExpanded() },
                onDrag = { delta -> moveCapsule(delta.x, delta.y) },
                onDragEnd = { savePosition() },
            )
        }
        val params = baseParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            gravity = Gravity.TOP or Gravity.START,
            x = currentX(),
            y = currentY(),
        )
        capsuleParams = params
        capsuleView = view
        runCatching { windowManager.addView(view, params) }.onFailure {
            log("Capsule add failed: ${it.message ?: it.javaClass.simpleName}")
            capsuleView = null
            capsuleParams = null
            stopSelf()
            return
        }
        view.post {
            clampIntoBounds()
            updateLayout()
        }
    }

    private fun toggleExpanded() {
        val next = !expandedState.value
        expandedState.value = next
        clampIntoBounds()
        updateLayout()
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
        if (next) {
            val runnable = Runnable {
                expandedState.value = false
                clampIntoBounds()
                updateLayout()
            }
            collapseRunnable = runnable
            mainHandler.postDelayed(runnable, 6_000L)
        }
    }

    private fun moveCapsule(dx: Float, dy: Float) {
        positionX = currentX() + dx.roundToInt()
        positionY = currentY() + dy.roundToInt()
        clampIntoBounds()
        updateLayout()
    }

    private fun savePosition() {
        val x = currentX()
        val y = currentY()
        scope.launch {
            runCatching { repository.setCapsulePosition(x, y) }
        }
    }

    private fun currentX(): Int =
        if (positionX == Int.MIN_VALUE) defaultX() else positionX

    private fun currentY(): Int =
        if (positionY == Int.MIN_VALUE) defaultY() else positionY

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun defaultX(): Int {
        val (width, _) = screenSize()
        return (width - dp(180) - dp(12)).coerceAtLeast(0)
    }

    private fun defaultY(): Int = statusBarHeight() + dp(12)

    private fun capsuleWidthPx(): Int = dp(if (expandedState.value) 330 else 180)

    private fun capsuleHeightPx(): Int = dp(if (expandedState.value) 64 else 36)

    private fun clampIntoBounds() {
        val (width, height) = screenSize()
        val minX = 0
        val maxX = (width - capsuleWidthPx()).coerceAtLeast(0)
        val minY = statusBarHeight()
        val maxY = (height - capsuleHeightPx()).coerceAtLeast(minY)
        positionX = currentX().coerceIn(minX, maxX)
        positionY = currentY().coerceIn(minY, maxY)
    }

    private fun updateLayout() {
        val view = capsuleView ?: return
        val params = capsuleParams ?: return
        params.x = currentX()
        params.y = currentY()
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun updateLockFlag() {
        val params = capsuleParams ?: return
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            (if (showOnLock) WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED else 0)
        if (params.flags != flags) {
            params.flags = flags
            capsuleView?.let { runCatching { windowManager.updateViewLayout(it, params) } }
        }
    }

    private fun showStrip() {
        if (stripAdded || stripView != null) return
        val view = CapsuleComposeView(this) {
            BottomVoiceStrip()
        }
        val params = baseParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            x = 0,
            y = dp(96),
        )
        val added = runCatching { windowManager.addView(view, params) }.isSuccess
        if (added) {
            stripView = view
            stripAdded = true
            log("Bottom voice strip shown")
        }
    }

    private fun hideStrip() {
        val view = stripView ?: return
        stripAdded = false
        stripView = null
        runCatching { windowManager.removeView(view) }
        view.destroyComposition()
        log("Bottom voice strip hidden")
    }

    private fun baseParams(width: Int, height: Int, gravity: Int, x: Int, y: Int): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            (if (showOnLock) WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED else 0)
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            this.x = x
            this.y = y
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun log(message: String) {
        android.util.Log.i(TAG, message)
        val app = applicationContext as? MimiApp ?: return
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { app.logRepository.log(LogLevels.INFO, TAG, message) }
        }
    }

    companion object {
        const val TAG = "Overlay"
        private const val CHANNEL_ID = "mimi_capsule"
        private const val NOTIFICATION_ID = 4303

        @Volatile
        var isRunning: Boolean = false
            private set

        /** Starts the capsule service only when the overlay permission exists. */
        fun start(context: Context) {
            if (!PermissionRepository.overlayAllowed(context)) {
                logEvent(context, "Overlay permission missing; capsule not started")
                return
            }
            val intent = Intent(context, MimiOverlayService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: SecurityException) {
                logEvent(context, "Capsule start blocked: SecurityException ${e.message.orEmpty()}")
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is android.app.ForegroundServiceStartNotAllowedException
                ) {
                    logEvent(context, "Capsule start not allowed: ${e.message.orEmpty()}")
                } else {
                    logEvent(context, "Capsule start failed: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, MimiOverlayService::class.java)) }
        }

        /** Syncs the service with the "Show capsule" setting. */
        fun sync(context: Context, shown: Boolean) {
            if (shown) start(context) else stop(context)
        }

        private fun logEvent(context: Context, message: String) {
            android.util.Log.i(TAG, message)
            val app = context.applicationContext as? MimiApp ?: return
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { app.logRepository.log(LogLevels.INFO, TAG, message) }
            }
        }
    }
}
