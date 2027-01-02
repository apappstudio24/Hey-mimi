package com.mimi.app.studio.ui

import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimi.app.studio.BuildConfig
import com.mimi.app.studio.crash.CrashReporter
import com.mimi.app.studio.data.MimiSettings
import com.mimi.app.studio.permissions.PermissionRepository
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiBlue
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiMagenta
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import com.mimi.app.studio.voice.VoiceStatus
import com.mimi.app.studio.wake.MimiWakeService
import com.mimi.app.studio.wake.WakeWordConfig
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: MimiViewModel,
    onBack: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenModelCatalog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val modelStatus by viewModel.modelStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tamilInstalled by remember { mutableStateOf<Boolean?>(null) }
    val offlineSpeechReady = remember { VoiceStatus.isOfflineSpeechReady(context) }
    val wakeConfigured = remember { WakeWordConfig.isConfigured(context) }
    val wakeRunning = MimiWakeService.isRunning
    LaunchedEffect(Unit) {
        VoiceStatus.isTamilVoiceInstalled(context) { installed -> tamilInstalled = installed }
    }
    var confirmClearChat by remember { mutableStateOf(false) }
    var confirmResetMimi by remember { mutableStateOf(false) }
    var crashReport by remember { mutableStateOf<String?>(null) }
    var showCrashDialog by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            viewModel.onModelPicked(uri)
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
                text = "Settings",
                color = MimiTextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsGroup(title = "Assistant") {
                    SettingRow(
                        title = "Mimi Active",
                        subtitle = "Wake listening on or off",
                    ) {
                        Switch(
                            checked = settings.active,
                            onCheckedChange = viewModel::setActive,
                            colors = mimiSwitchColors(),
                        )
                    }
                    SettingDivider()
                    OptionSetting(
                        title = "Wake sensitivity",
                        options = listOf("low", "normal", "high"),
                        selected = settings.sensitivity,
                        onSelect = viewModel::setSensitivity,
                    )
                    SettingDivider()
                    GreetingSetting(
                        value = settings.greetingText,
                        onValueChange = viewModel::setGreeting,
                    )
                    SettingDivider()
                    SettingRow(
                        title = "Hands-free",
                        subtitle = "Listen again after Mimi asks a question",
                    ) {
                        Switch(
                            checked = settings.handsFree,
                            onCheckedChange = viewModel::setHandsFree,
                            colors = mimiSwitchColors(),
                        )
                    }
                    SettingDivider()
                    VoiceLanguageSetting(
                        selected = settings.voiceLanguage,
                        onSelect = viewModel::setVoiceLanguage,
                    )
                    SettingDivider()
                    TtsSpeedSetting(
                        speed = settings.ttsSpeed,
                        onCommit = viewModel::setTtsSpeed,
                    )
                    SettingDivider()
                    VoiceStatusBlock(
                        offlineSpeechReady = offlineSpeechReady,
                        tamilInstalled = tamilInstalled,
                        wakeConfigured = wakeConfigured,
                        wakeActive = settings.active && wakeRunning,
                        onOpenVoiceSettings = { VoiceStatus.openVoiceInputSettings(context) },
                        onOpenTtsSettings = { VoiceStatus.openTtsSettings(context) },
                    )
                }
            }

            item {
                SettingsGroup(title = "Capsule") {
                    SettingRow(
                        title = "Show capsule",
                        subtitle = "Floating capsule over other apps",
                    ) {
                        Switch(
                            checked = settings.capsuleShown,
                            onCheckedChange = { checked ->
                                if (checked && !PermissionRepository.overlayAllowed(context)) {
                                    if (!settings.capsulePermissionHintShown) {
                                        viewModel.addMimiMessage(MimiViewModel.CAPSULE_PERMISSION_MSG)
                                        viewModel.setCapsulePermissionHintShown(true)
                                    }
                                    viewModel.setCapsuleShown(true)
                                    onOpenPermissions()
                                } else {
                                    viewModel.setCapsuleShown(checked)
                                }
                            },
                            colors = mimiSwitchColors(),
                        )
                    }
                    SettingDivider()
                    SettingRow(
                        title = "Show capsule on lock screen",
                        subtitle = "Keep the capsule visible while locked",
                    ) {
                        Switch(
                            checked = settings.capsuleShownOnLockScreen,
                            onCheckedChange = viewModel::setCapsuleOnLockScreen,
                            colors = mimiSwitchColors(),
                        )
                    }
                }
            }

            item {
                SettingsGroup(title = "Model") {
                    SettingRow(
                        title = "Pick model",
                        subtitle = settings.chipFileName.ifBlank { "No model selected" },
                    ) {
                        TextButton(
                            onClick = { picker.launch(arrayOf("*/*")) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MimiCyan),
                        ) {
                            Text("Pick", fontWeight = FontWeight.Medium)
                        }
                    }
                    SettingDivider()
                    SettingRow(
                        title = "Clear model",
                        subtitle = "Remove the selected model",
                    ) {
                        TextButton(
                            onClick = viewModel::clearModel,
                            enabled = settings.chipFileName.isNotBlank(),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MimiCyan,
                                disabledContentColor = MimiTextSecondary.copy(alpha = 0.4f),
                            ),
                        ) {
                            Text("Clear", fontWeight = FontWeight.Medium)
                        }
                    }
                    SettingDivider()
                    SettingRow(
                        title = "Model status",
                        subtitle = modelStatus,
                    ) {}
                    SettingDivider()
                    NavigationRow(
                        title = "Preset models",
                        subtitle = "Browse models you can download",
                        onClick = onOpenModelCatalog,
                    )
                }
            }

            item {
                SettingsGroup(title = "Data") {
                    SettingRow(
                        title = "Clear chat history",
                        subtitle = "Delete all chat bubbles",
                    ) {
                        TextButton(onClick = { confirmClearChat = true }) {
                            Text(
                                text = "Clear",
                                color = MimiCyan,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            item {
                SettingsGroup(title = "Permissions") {
                    NavigationRow(
                        title = "Permission Hub",
                        subtitle = "Check and grant required permissions",
                        onClick = onOpenPermissions,
                    )
                }
            }

            item {
                SettingsGroup(title = "Logs") {
                    NavigationRow(
                        title = "Logs",
                        subtitle = "View recent app events",
                        onClick = onOpenLogs,
                    )
                    SettingDivider()
                    NavigationRow(
                        title = "Last crash report",
                        subtitle = "View the last crash text",
                        onClick = {
                            crashReport = CrashReporter.readReport(context)
                            showCrashDialog = true
                        },
                    )
                }
            }

            if (BuildConfig.DEBUG) {
                item {
                    SettingsGroup(title = "Debug") {
                        SettingRow(
                            title = "Test crash",
                            subtitle = "Debug build only. Forces a crash for the crash dialog test.",
                        ) {
                            TextButton(onClick = { CrashReporter.crashNow() }) {
                                Text(
                                    text = "Crash",
                                    color = MimiDangerRed,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingsGroup(title = "Danger zone") {
                    SettingRow(
                        title = "Reset Mimi",
                        subtitle = "Clear all tables and preferences",
                    ) {
                        TextButton(onClick = { confirmResetMimi = true }) {
                            Text(
                                text = "Reset",
                                color = MimiDangerRed,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmClearChat) {
        ConfirmDialog(
            title = "Clear chat history?",
            text = "This removes all messages. It cannot be undone.",
            confirmLabel = "Clear",
            onConfirm = {
                confirmClearChat = false
                viewModel.clearChat()
            },
            onDismiss = { confirmClearChat = false },
        )
    }

    if (confirmResetMimi) {
        ConfirmDialog(
            title = "Reset Mimi?",
            text = "This clears all tables and preferences. It cannot be undone.",
            confirmLabel = "Reset",
            confirmColor = MimiDangerRed,
            onConfirm = {
                confirmResetMimi = false
                viewModel.resetMimi()
            },
            onDismiss = { confirmResetMimi = false },
        )
    }

    if (showCrashDialog) {
        val report = crashReport ?: "No crash report."
        AlertDialog(
            onDismissRequest = { showCrashDialog = false },
            containerColor = MimiCharcoal,
            titleContentColor = MimiTextPrimary,
            textContentColor = MimiTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "Last crash report",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = report,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    CrashReporter.copyToClipboard(context, report)
                    showCrashDialog = false
                }) {
                    Text(
                        text = "Copy report",
                        color = MimiCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    CrashReporter.clear(context)
                    crashReport = null
                    showCrashDialog = false
                }) {
                    Text(
                        text = "Clear",
                        color = MimiTextSecondary,
                    )
                }
            },
        )
    }
}

private val MimiDangerRed = Color(0xFFF87171)

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = MimiTextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.7.sp,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MimiCharcoal,
            contentColor = MimiTextPrimary,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                color = MimiTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = MimiTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

@Composable
private fun SettingDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = Color.White.copy(alpha = 0.06f),
    )
}

@Composable
private fun OptionSetting(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(
            text = title,
            color = MimiTextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                val isSelected = option.equals(selected, ignoreCase = true)
                val shape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(shape)
                        .background(if (isSelected) MimiBlue.copy(alpha = 0.26f) else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (isSelected) MimiCyan else Color.White.copy(alpha = 0.10f),
                            shape = shape,
                        )
                        .clickable(role = Role.RadioButton) { onSelect(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = option.replaceFirstChar { it.uppercase(Locale.ROOT) },
                        color = if (isSelected) MimiTextPrimary else MimiTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceLanguageSetting(
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(
            text = "Voice language",
            color = MimiTextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(8.dp))
        VoiceStatus.voiceLanguageOptions.forEach { option ->
            val isSelected = option.equals(selected, ignoreCase = true)
            val shape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .height(38.dp)
                    .clip(shape)
                    .background(if (isSelected) MimiBlue.copy(alpha = 0.26f) else Color.Transparent)
                    .border(
                        width = 1.dp,
                        color = if (isSelected) MimiCyan else Color.White.copy(alpha = 0.10f),
                        shape = shape,
                    )
                    .clickable(role = Role.RadioButton) { onSelect(option) },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = VoiceStatus.label(option),
                    color = if (isSelected) MimiTextPrimary else MimiTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun VoiceStatusBlock(
    offlineSpeechReady: Boolean,
    tamilInstalled: Boolean?,
    wakeConfigured: Boolean,
    wakeActive: Boolean,
    onOpenVoiceSettings: () -> Unit,
    onOpenTtsSettings: () -> Unit,
) {
    SettingRow(
        title = "Speech recognizer",
        subtitle = if (offlineSpeechReady) "Offline ready" else "Needs internet",
    ) {
        if (!offlineSpeechReady) {
            TextButton(
                onClick = onOpenVoiceSettings,
                colors = ButtonDefaults.textButtonColors(contentColor = MimiCyan),
            ) {
                Text("Open", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            }
        }
    }
    SettingDivider()
    SettingRow(
        title = "Tamil voice",
        subtitle = when (tamilInstalled) {
            true -> "Installed"
            false -> "Missing"
            null -> "Checking..."
        },
    ) {
        if (tamilInstalled == false) {
            TextButton(
                onClick = onOpenTtsSettings,
                colors = ButtonDefaults.textButtonColors(contentColor = MimiCyan),
            ) {
                Text("Install", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            }
        }
    }
    if (tamilInstalled == false) {
        Text(
            text = VoiceStatus.TAMIL_VOICE_NOTE,
            color = Color(0xFFFBBF24),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        )
    }
    SettingDivider()
    SettingRow(
        title = "Wake word",
        subtitle = when {
            !wakeConfigured -> "Wake word not configured"
            wakeActive -> "Listening"
            else -> "Ready"
        },
    ) {}
}

@Composable
private fun GreetingSetting(
    value: String,
    onValueChange: (String) -> Unit,
) {
    var draft by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (draft != value) draft = value
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(
            text = "Greeting text",
            color = MimiTextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = draft,
            onValueChange = {
                draft = it
                onValueChange(it)
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            textStyle = TextStyle(color = MimiTextPrimary, fontSize = 15.sp),
            placeholder = {
                Text(
                    text = "சொல்லுங்க பாஸ்",
                    color = MimiTextSecondary,
                    fontSize = 15.sp,
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MimiTextPrimary,
                unfocusedTextColor = MimiTextPrimary,
                cursorColor = MimiCyan,
                focusedBorderColor = MimiCyan,
                unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                focusedContainerColor = Color.Black.copy(alpha = 0.28f),
                unfocusedContainerColor = Color.Black.copy(alpha = 0.28f),
                focusedPlaceholderColor = MimiTextSecondary,
                unfocusedPlaceholderColor = MimiTextSecondary,
            ),
        )
    }
}

@Composable
private fun TtsSpeedSetting(
    speed: Float,
    onCommit: (Float) -> Unit,
) {
    var draft by remember { mutableFloatStateOf(speed) }
    LaunchedEffect(speed) {
        draft = speed
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "TTS speed",
                color = MimiTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = String.format(Locale.US, "%.1fx", draft),
                color = MimiCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = draft.coerceIn(0.8f, 1.2f),
            onValueChange = { draft = it },
            onValueChangeFinished = { onCommit(draft) },
            valueRange = 0.8f..1.2f,
            steps = 3,
            colors = SliderDefaults.colors(
                thumbColor = MimiCyan,
                activeTrackColor = MimiCyan,
                inactiveTrackColor = Color.White.copy(alpha = 0.12f),
                activeTickColor = Color.Black.copy(alpha = 0.35f),
                inactiveTickColor = MimiTextSecondary.copy(alpha = 0.5f),
            ),
        )
    }
}

@Composable
private fun NavigationRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MimiTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MimiTextSecondary,
                fontSize = 12.sp,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MimiTextSecondary,
        )
    }
}

@Composable
private fun mimiSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = MimiBlue,
    uncheckedThumbColor = MimiTextSecondary,
    uncheckedTrackColor = Color(0xFF2C2C2E),
    uncheckedBorderColor = Color.White.copy(alpha = 0.12f),
)

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    confirmColor: Color = MimiMagenta,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MimiCharcoal,
        titleContentColor = MimiTextPrimary,
        textContentColor = MimiTextSecondary,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = title,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Text(
                text = text,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = confirmColor,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Cancel",
                    color = MimiTextSecondary,
                )
            }
        },
    )
}
