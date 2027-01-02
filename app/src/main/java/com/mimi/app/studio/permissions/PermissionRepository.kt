package com.mimi.app.studio.permissions

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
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
        PermissionId.OVERLAY -> grantedState(overlayAllowed(appContext))
        PermissionId.ACCESSIBILITY -> grantedState(isAccessibilityEnabled())
        PermissionId.NOTIFICATION_ACCESS -> grantedState(isNotificationListenerEnabled())
        PermissionId.USAGE_ACCESS -> grantedState(hasUsageAccess())
        PermissionId.EXACT_ALARM ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val canExact = runCatching {
                    val alarms = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    alarms?.canScheduleExactAlarms() ?: false
                }.getOrDefault(false)
                grantedState(canExact)
            } else {
                PermissionState.NOT_APPLICABLE
            }
        PermissionId.BATTERY_OPTIMIZATION -> grantedState(isIgnoringBatteryOptimizations())
        PermissionId.ASSISTANT_ROLE -> assistantRoleState()
        // There is no API to read autostart. This is the user's manual answer only.
        PermissionId.AUTOSTART -> grantedState(pocoAutostart)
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

    private fun grantedState(granted: Boolean): PermissionState =
        if (granted) PermissionState.GRANTED else PermissionState.MISSING

    private fun runtimeState(permission: String): PermissionState {
        val granted = runCatching {
            ContextCompat.checkSelfPermission(appContext, permission) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return grantedState(granted)
    }

    /** Status from the system setting only. The service object may not exist yet. */
    private fun isAccessibilityEnabled(): Boolean = runCatching {
        val expected = ComponentName(appContext, MimiAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        enabled.split(':').any { entry ->
            entry.equals(expected.flattenToString(), ignoreCase = true) ||
                entry.equals(expected.flattenToShortString(), ignoreCase = true)
        }
    }.getOrDefault(false)

    /** Status from the system setting first. The listener object is not required. */
    private fun isNotificationListenerEnabled(): Boolean {
        val listed = runCatching {
            val expected = ComponentName(appContext, MimiNotificationListener::class.java)
            val enabled = Settings.Secure.getString(
                appContext.contentResolver,
                "enabled_notification_listeners",
            ).orEmpty()
            enabled.split(':').any { entry ->
                entry.equals(expected.flattenToString(), ignoreCase = true) ||
                    entry.equals(expected.flattenToShortString(), ignoreCase = true)
            }
        }.getOrDefault(false)
        if (listed) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return runCatching {
                val expected = ComponentName(appContext, MimiNotificationListener::class.java)
                val notificationManager =
                    appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                notificationManager?.isNotificationListenerAccessGranted(expected) ?: false
            }.getOrDefault(false)
        }
        return false
    }

    private fun hasUsageAccess(): Boolean = runCatching {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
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
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private fun isIgnoringBatteryOptimizations(): Boolean = runCatching {
        val power = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        power.isIgnoringBatteryOptimizations(appContext.packageName)
    }.getOrDefault(false)

    private fun assistantRoleState(): PermissionState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return PermissionState.NOT_APPLICABLE
        return runCatching {
            val manager = appContext.getSystemService(Context.ROLE_SERVICE) as? RoleManager
                ?: return PermissionState.NOT_APPLICABLE
            when {
                !manager.isRoleAvailable(RoleManager.ROLE_ASSISTANT) -> PermissionState.NOT_APPLICABLE
                manager.isRoleHeld(RoleManager.ROLE_ASSISTANT) -> PermissionState.GRANTED
                else -> PermissionState.MISSING
            }
        }.getOrDefault(PermissionState.NOT_APPLICABLE)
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
        if (runCatching { direct.resolveActivity(appContext.packageManager) != null }
                .getOrDefault(false)
        ) {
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
        if (runCatching { miui.resolveActivity(appContext.packageManager) != null }
                .getOrDefault(false)
        ) {
            start(miui)
        } else {
            openAppDetailsSettings()
        }
    }

    fun assistantRoleIntent(): Intent? {
        if (!isAssistantRoleAvailable()) return null
        return runCatching {
            val manager = appContext.getSystemService(Context.ROLE_SERVICE) as? RoleManager
            manager?.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
        }.getOrNull()
    }

    fun isAssistantRoleAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val manager = appContext.getSystemService(Context.ROLE_SERVICE) as? RoleManager
            manager?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) ?: false
        }.getOrDefault(false)
    }

    fun openVoiceInputSettings() = start(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun shouldShowRationale(activity: Activity?, permission: String): Boolean {
        if (activity == null) return false
        return runCatching {
            activity.shouldShowRequestPermissionRationale(permission)
        }.getOrDefault(false)
    }

    private fun start(intent: Intent) {
        val safe = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(safe) }
    }

    companion object {
        /** Safe overlay permission check. Never throws. */
        fun overlayAllowed(context: Context): Boolean =
            runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

        /** Safe microphone permission check. Never throws. */
        fun microphoneGranted(context: Context): Boolean = runCatching {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }
}
