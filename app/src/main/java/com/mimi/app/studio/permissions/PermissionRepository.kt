package com.mimi.app.studio.permissions

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.mimi.app.studio.service.MimiAccessibilityService
import com.mimi.app.studio.service.MimiNotificationListener

class PermissionRepository(private val context: Context) {

    private val appContext = context.applicationContext

    fun isGranted(id: PermissionId, pocoAutostart: Boolean): PermissionState = when (id) {
        PermissionId.MICROPHONE -> runtimeState(Manifest.permission.RECORD_AUDIO)
        PermissionId.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runtimeState(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                PermissionState.NOT_APPLICABLE
            }
        PermissionId.CONTACTS -> runtimeState(Manifest.permission.READ_CONTACTS)
        PermissionId.PHONE_CALLS -> runtimeState(Manifest.permission.CALL_PHONE)
        PermissionId.LOCATION -> runtimeState(Manifest.permission.ACCESS_FINE_LOCATION)
        PermissionId.OVERLAY -> if (Settings.canDrawOverlays(appContext)) {
            PermissionState.GRANTED
        } else {
            PermissionState.MISSING
        }
        PermissionId.ACCESSIBILITY -> if (isAccessibilityEnabled()) {
            PermissionState.GRANTED
        } else {
            PermissionState.MISSING
        }
        PermissionId.NOTIFICATION_ACCESS -> if (isNotificationListenerEnabled()) {
            PermissionState.GRANTED
        } else {
            PermissionState.MISSING
        }
        PermissionId.USAGE_ACCESS -> if (hasUsageAccess()) {
            PermissionState.GRANTED
        } else {
            PermissionState.MISSING
        }
        PermissionId.EXACT_ALARM ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val alarms = appContext.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
                if (alarms.canScheduleExactAlarms()) PermissionState.GRANTED else PermissionState.MISSING
            } else {
                PermissionState.NOT_APPLICABLE
            }
        PermissionId.BATTERY_OPTIMIZATION -> if (isIgnoringBatteryOptimizations()) {
            PermissionState.GRANTED
        } else {
            PermissionState.MISSING
        }
        PermissionId.ASSISTANT_ROLE -> when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> PermissionState.NOT_APPLICABLE
            !assistantRoleManager().isRoleAvailable(RoleManager.ROLE_ASSISTANT) ->
                PermissionState.NOT_APPLICABLE
            assistantRoleManager().isRoleHeld(RoleManager.ROLE_ASSISTANT) -> PermissionState.GRANTED
            else -> PermissionState.MISSING
        }
        // There is no API to read autostart. This is the user's manual answer only.
        PermissionId.AUTOSTART -> if (pocoAutostart) {
            PermissionState.GRANTED
        } else {
            PermissionState.MISSING
        }
    }

    fun essentialMissing(pocoAutostart: Boolean = false): Boolean {
        return isGranted(PermissionId.MICROPHONE, pocoAutostart) == PermissionState.MISSING ||
            isGranted(PermissionId.NOTIFICATIONS, pocoAutostart) == PermissionState.MISSING
    }

    fun isRuntimePermission(id: PermissionId): Boolean = when (id) {
        PermissionId.MICROPHONE,
        PermissionId.NOTIFICATIONS,
        PermissionId.CONTACTS,
        PermissionId.PHONE_CALLS,
        PermissionId.LOCATION,
        -> true
        else -> false
    }

    fun runtimePermission(id: PermissionId): String? = when (id) {
        PermissionId.MICROPHONE -> Manifest.permission.RECORD_AUDIO
        PermissionId.NOTIFICATIONS -> Manifest.permission.POST_NOTIFICATIONS
        PermissionId.CONTACTS -> Manifest.permission.READ_CONTACTS
        PermissionId.PHONE_CALLS -> Manifest.permission.CALL_PHONE
        PermissionId.LOCATION -> Manifest.permission.ACCESS_FINE_LOCATION
        else -> null
    }

    private fun runtimeState(permission: String): PermissionState {
        val granted = ContextCompat.checkSelfPermission(appContext, permission) ==
            PackageManager.PERMISSION_GRANTED
        return if (granted) PermissionState.GRANTED else PermissionState.MISSING
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(appContext, MimiAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        val listed = enabled.split(':').any { entry ->
            entry.equals(expected.flattenToString(), ignoreCase = true) ||
                entry.equals(expected.flattenToShortString(), ignoreCase = true)
        }
        return listed && MimiAccessibilityService.isConnected
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val expected = ComponentName(appContext, MimiNotificationListener::class.java)
        val enabled = Settings.Secure.getString(
            appContext.contentResolver,
            "enabled_notification_listeners",
        ).orEmpty()
        val listed = enabled.split(':').any { entry ->
            entry.equals(expected.flattenToString(), ignoreCase = true) ||
                entry.equals(expected.flattenToShortString(), ignoreCase = true)
        }
        if (listed) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager =
                appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            return notificationManager.isNotificationListenerAccessGranted(expected)
        }
        return false
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val power = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(appContext.packageName)
    }

    fun openOverlaySettings() = start(
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${appContext.packageName}"),
        ),
    )

    fun openAccessibilitySettings() = start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openNotificationListenerSettings() =
        start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    fun openUsageAccessSettings() = start(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            start(
                Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:${appContext.packageName}"),
                ),
            )
        }
    }

    fun requestIgnoreBatteryOptimization() {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${appContext.packageName}"),
        )
        if (direct.resolveActivity(appContext.packageManager) != null) {
            start(direct)
        } else {
            start(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    fun openAppDetailsSettings() = start(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${appContext.packageName}"),
        ),
    )

    fun openAutostartSettings() {
        val miui = Intent().setComponent(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
        )
        if (miui.resolveActivity(appContext.packageManager) != null) {
            start(miui)
        } else {
            openAppDetailsSettings()
        }
    }

    fun assistantRoleIntent(): Intent? {
        if (!isAssistantRoleAvailable()) return null
        return assistantRoleManager().createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
    }

    fun isAssistantRoleAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return assistantRoleManager().isRoleAvailable(RoleManager.ROLE_ASSISTANT)
    }

    fun openVoiceInputSettings() = start(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))

    private fun assistantRoleManager(): RoleManager =
        appContext.getSystemService(Context.ROLE_SERVICE) as RoleManager

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun shouldShowRationale(activity: Activity?, permission: String): Boolean {
        if (activity == null) return false
        return activity.shouldShowRequestPermissionRationale(permission)
    }

    private fun start(intent: Intent) {
        val safe = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(safe) }
    }
}
