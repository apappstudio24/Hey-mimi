package com.mimi.app.studio.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimi.app.studio.permissions.PermissionId
import com.mimi.app.studio.permissions.PermissionRepository
import com.mimi.app.studio.permissions.PermissionState
import com.mimi.app.studio.permissions.PermissionStatus
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiBlue
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiGreen
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary

private data class HubRowDef(
    val id: PermissionId,
    val name: String,
    val reason: String,
)

private val HubRows = listOf(
    HubRowDef(PermissionId.MICROPHONE, "Microphone", "For voice input with Mimi"),
    HubRowDef(PermissionId.NOTIFICATIONS, "Notifications", "For reminders and check-ins"),
    HubRowDef(PermissionId.CONTACTS, "Contacts", "To find people you ask Mimi to call"),
    HubRowDef(PermissionId.PHONE_CALLS, "Phone calls", "To place calls you confirm"),
    HubRowDef(PermissionId.LOCATION, "Location", "For location replies. Background location is not asked."),
    HubRowDef(PermissionId.OVERLAY, "Display over other apps", "For the floating capsule"),
    HubRowDef(PermissionId.ACCESSIBILITY, "Accessibility service", "Status check only. No actions in this version."),
    HubRowDef(PermissionId.NOTIFICATION_ACCESS, "Notification access", "Reads notifications into memory only"),
    HubRowDef(PermissionId.USAGE_ACCESS, "Usage access", "To check app usage when you ask"),
    HubRowDef(PermissionId.EXACT_ALARM, "Exact alarms", "For reminders at an exact time"),
    HubRowDef(PermissionId.BATTERY_OPTIMIZATION, "Battery optimization", "So Mimi is not stopped in the background"),
    HubRowDef(PermissionId.ASSISTANT_ROLE, "Default digital assistant", "To become your phone's assistant"),
)

@Composable
fun PermissionHubScreen(
    viewModel: MimiViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val repository = remember(context) { PermissionRepository(context) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var pendingPermission by remember { mutableStateOf<PermissionId?>(null) }
    var deniedNow by remember { mutableStateOf(setOf<PermissionId>()) }
    var assistantNote by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        refreshTick++
        val id = pendingPermission
        if (!granted && id != null) {
            val activity = context.findActivity()
            val permission = repository.runtimePermission(id)
            val permanentlyDenied = permission != null &&
                !repository.shouldShowRationale(activity, permission)
            if (permanentlyDenied) {
                deniedNow = deniedNow + id
            }
        }
        pendingPermission = null
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        refreshTick++
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.logEvent("Permissions", "Default assistant role granted")
        }
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MimiBlack)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MimiTextPrimary,
                )
            }
            Text(
                text = "Permission Hub",
                color = MimiTextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(HubRows.size) { index ->
                val def = HubRows[index]
                val state = remember(refreshTick, settings.pocoAutostartConfirmed, deniedNow) {
                    repository.isGranted(def.id, settings.pocoAutostartConfirmed)
                }
                val status = PermissionStatus(def.id, def.name, def.reason, state)
                HubRow(
                    status = status,
                    note = if (def.id == PermissionId.ASSISTANT_ROLE && assistantNote) {
                        "Settings-ல Digital assistant app-ஐ Mimi-ஆ மாத்துங்க."
                    } else {
                        null
                    },
                    buttonLabel = when {
                        def.id == PermissionId.ASSISTANT_ROLE && state != PermissionState.GRANTED -> "Open"
                        state != PermissionState.MISSING -> null
                        repository.isRuntimePermission(def.id) ->
                            if (deniedNow.contains(def.id)) "Settings" else "Grant"
                        else -> "Open"
                    },
                    onAction = {
                        when {
                            repository.isRuntimePermission(def.id) -> {
                                val permission = repository.runtimePermission(def.id)
                                if (permission != null) {
                                    if (deniedNow.contains(def.id)) {
                                        repository.openAppDetailsSettings()
                                    } else {
                                        pendingPermission = def.id
                                        permissionLauncher.launch(permission)
                                    }
                                }
                            }
                            def.id == PermissionId.OVERLAY -> repository.openOverlaySettings()
                            def.id == PermissionId.ACCESSIBILITY -> repository.openAccessibilitySettings()
                            def.id == PermissionId.NOTIFICATION_ACCESS -> repository.openNotificationListenerSettings()
                            def.id == PermissionId.USAGE_ACCESS -> repository.openUsageAccessSettings()
                            def.id == PermissionId.EXACT_ALARM -> repository.openExactAlarmSettings()
                            def.id == PermissionId.BATTERY_OPTIMIZATION -> repository.requestIgnoreBatteryOptimization()
                            def.id == PermissionId.ASSISTANT_ROLE -> {
                                if (repository.isAssistantRoleAvailable()) {
                                    val intent = repository.assistantRoleIntent()
                                    if (intent != null) {
                                        roleLauncher.launch(intent)
                                    } else {
                                        repository.openVoiceInputSettings()
                                        assistantNote = true
                                    }
                                } else {
                                    repository.openVoiceInputSettings()
                                    assistantNote = true
                                    viewModel.logEvent(
                                        "Permissions",
                                        "Assistant role not available; opened voice input settings",
                                    )
                                }
                            }
                        }
                    },
                )
            }

            item {
                AutostartCard(
                    confirmed = settings.pocoAutostartConfirmed,
                    onConfirmedChange = { value ->
                        viewModel.setPocoAutostartConfirmed(value)
                    },
                    onOpenSettings = { repository.openAutostartSettings() },
                )
            }
        }
    }
}

@Composable
private fun HubRow(
    status: PermissionStatus,
    buttonLabel: String?,
    onAction: () -> Unit,
    note: String? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MimiCharcoal,
        contentColor = MimiTextPrimary,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = status.name,
                        color = MimiTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusChip(status.state)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = status.reason,
                    color = MimiTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                if (note != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = note,
                        color = Color(0xFFFBBF24),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
            if (buttonLabel != null) {
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = onAction,
                    colors = ButtonDefaults.textButtonColors(contentColor = MimiCyan),
                ) {
                    Text(buttonLabel, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun StatusChip(state: PermissionState) {
    val (label, color) = when (state) {
        PermissionState.GRANTED -> "Granted" to MimiGreen
        PermissionState.MISSING -> "Missing" to Color(0xFFFBBF24)
        PermissionState.NOT_APPLICABLE -> "Not applicable" to MimiTextSecondary
    }
    Box(
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun AutostartCard(
    confirmed: Boolean,
    onConfirmedChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MimiCharcoal,
        contentColor = MimiTextPrimary,
        border = BorderStroke(1.dp, Color(0xFFFBBF24).copy(alpha = 0.25f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Poco / HyperOS autostart",
                    color = MimiTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    state = if (confirmed) PermissionState.GRANTED else PermissionState.MISSING,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Android has no API to read autostart. This is your own answer, not a system check. " +
                    "Open autostart settings, allow Mimi, then turn on the switch below.",
                color = MimiTextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "I enabled autostart for Mimi",
                    color = MimiTextPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = confirmed,
                    onCheckedChange = onConfirmedChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MimiBlue,
                        uncheckedThumbColor = MimiTextSecondary,
                        uncheckedTrackColor = Color(0xFF2C2C2E),
                        uncheckedBorderColor = Color.White.copy(alpha = 0.12f),
                    ),
                )
            }
            TextButton(onClick = onOpenSettings) {
                Text("Open autostart settings", color = MimiCyan, fontSize = 13.sp)
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
