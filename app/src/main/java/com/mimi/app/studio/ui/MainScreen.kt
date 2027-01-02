package com.mimi.app.studio.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimi.app.studio.data.ChatMessageEntity
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.overlay.OverlayUiState
import com.mimi.app.studio.permissions.PermissionId
import com.mimi.app.studio.permissions.PermissionRepository
import com.mimi.app.studio.permissions.PermissionState
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiGreen
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import com.mimi.app.studio.voice.TamilTtsController
import com.mimi.app.studio.voice.VoiceInputController
import com.mimi.app.studio.voice.VoiceStatus
import com.mimi.app.studio.wake.AudioHandoffController
import kotlinx.coroutines.delay

@Composable
fun MainScreen(
    viewModel: MimiViewModel,
    onOpenSettings: () -> Unit,
    onOpenPermissions: () -> Unit,
    assistTick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val input by viewModel.input.collectAsStateWithLifecycle()

    var textMode by rememberSaveable { mutableStateOf(false) }
    var refreshTick by rememberSaveable { mutableIntStateOf(0) }
    var micRequestedOnce by rememberSaveable { mutableStateOf(false) }
    var micPurpose by rememberSaveable { mutableStateOf("chat") }
    var isListening by remember { mutableStateOf(false) }
    var partialText by remember { mutableStateOf("") }
    var rmsLevel by remember { mutableFloatStateOf(0f) }
    var voiceSettingsHint by remember { mutableStateOf(false) }
    var handledAssistTick by rememberSaveable { mutableIntStateOf(0) }
    var expectFollowUp by remember { mutableStateOf(false) }
    var quietRetryUsed by remember { mutableStateOf(false) }
    var speakDoneTick by remember { mutableIntStateOf(0) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val permissionRepository = remember(context) { PermissionRepository(context) }
    val handsFree by rememberUpdatedState(settings.handsFree)
    val textModeNow by rememberUpdatedState(textMode)
    var startListen by remember { mutableStateOf<() -> Unit>({}) }

    val voiceController = remember {
        VoiceInputController(
            context,
            object : VoiceInputController.Listener {
                override fun onListeningChanged(listening: Boolean) {
                    isListening = listening
                    OverlayUiState.setListening(listening)
                    if (!listening) {
                        partialText = ""
                        rmsLevel = 0f
                        AudioHandoffController.resumeAfterVoice()
                    }
                }

                override fun onPartial(text: String) {
                    partialText = text
                }

                override fun onLevel(level: Float) {
                    rmsLevel = level
                }

                override fun onFinal(text: String) {
                    partialText = ""
                    voiceSettingsHint = false
                    quietRetryUsed = false
                    viewModel.sendMessage(text)
                }

                override fun onError(message: String, openVoiceSettings: Boolean, retryable: Boolean) {
                    partialText = ""
                    voiceSettingsHint = openVoiceSettings
                    val micGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (retryable && handsFree && !textModeNow && micGranted && expectFollowUp && !quietRetryUsed) {
                        // Retry once quietly on ERROR_NO_MATCH / ERROR_SPEECH_TIMEOUT.
                        quietRetryUsed = true
                        viewModel.logEvent("VOICE", "quiet retry after retryable error")
                        startListen()
                        return
                    }
                    quietRetryUsed = false
                    viewModel.addMimiMessage(message)
                }
            },
            log = { level, message ->
                viewModel.logEvent(
                    "VOICE",
                    message,
                    if (level == LogLevels.WARN) LogLevels.WARN else LogLevels.INFO,
                )
            },
        )
    }

    val ttsController = remember {
        TamilTtsController(
            context,
            object : TamilTtsController.Listener {
                override fun onLanguageUnavailable(language: String) {
                    viewModel.logEvent("TTS", "Language not available: $language", LogLevels.WARN)
                    if (language.equals("Tamil", ignoreCase = true)) {
                        viewModel.onTamilVoiceMissing()
                    }
                }

                override fun onSpeakingFinished() {
                    speakDoneTick++
                }
            },
        )
    }

    fun startListeningInternal() {
        if (!voiceController.isAvailable()) {
            viewModel.addMimiMessage("இந்த போன்ல குரல் அங்கீகாரம் இல்ல பாஸ்.")
            viewModel.logEvent("Voice", "Speech recognizer not available on this device", LogLevels.WARN)
            return
        }
        ttsController.stop()
        partialText = ""
        rmsLevel = 0f
        voiceController.start(VoiceInputController.LISTEN_TIMEOUT_MS)
    }
    startListen = { startListeningInternal() }

    LaunchedEffect(settings.voiceLanguage) {
        voiceController.setLanguage(VoiceStatus.recognizerLanguage(settings.voiceLanguage))
        ttsController.setLanguage(VoiceStatus.ttsLanguage(settings.voiceLanguage))
    }

    LaunchedEffect(settings.ttsSpeed) {
        ttsController.setSpeed(settings.ttsSpeed)
    }

    LaunchedEffect(Unit) {
        viewModel.speech.collect { reply ->
            val pending = reply.trim().endsWith("?") || viewModel.hasPendingFlow()
            expectFollowUp = pending
            ttsController.speak(reply)
        }
    }

    // Hands-free: after the spoken reply finishes, listen again when Mimi asked a question
    // or a flow is still pending. Mic tap always works as a manual override.
    LaunchedEffect(speakDoneTick) {
        if (speakDoneTick <= 0) return@LaunchedEffect
        if (!expectFollowUp || !handsFree || textModeNow) return@LaunchedEffect
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!micGranted || !voiceController.isAvailable()) return@LaunchedEffect
        delay(250L)
        if (!isListening) {
            quietRetryUsed = false
            viewModel.logEvent("VOICE", "hands-free listen after question")
            startListeningInternal()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            OverlayUiState.setListening(false)
            voiceController.destroy()
            ttsController.shutdown()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
                viewModel.syncOverlay()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micState = remember(refreshTick) {
        permissionRepository.isGranted(PermissionId.MICROPHONE, false)
    }
    val notificationsState = remember(refreshTick) {
        permissionRepository.isGranted(PermissionId.NOTIFICATIONS, false)
    }
    val essentialMissing = micState == PermissionState.MISSING ||
        notificationsState == PermissionState.MISSING

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            viewModel.onModelPicked(uri)
        }
    }

    fun startListening() {
        quietRetryUsed = false
        startListeningInternal()
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        refreshTick++
        if (granted) {
            if (micPurpose == "chat") {
                startListening()
            }
        } else if (micPurpose == "chat") {
            val activity = context.findActivity()
            val permanentlyDenied = !permissionRepository.shouldShowRationale(
                activity,
                Manifest.permission.RECORD_AUDIO,
            )
            if (permanentlyDenied) {
                permissionRepository.openAppSettings(context)
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        refreshTick++
    }

    fun onMicTap() {
        if (isListening) {
            voiceController.stop()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startListening()
            return
        }
        val activity = context.findActivity()
        val permanentlyDenied = micRequestedOnce &&
            !permissionRepository.shouldShowRationale(activity, Manifest.permission.RECORD_AUDIO)
        if (permanentlyDenied) {
            permissionRepository.openAppSettings(context)
            return
        }
        micPurpose = "chat"
        micRequestedOnce = true
        micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Assist gesture: open the main screen, show the voice strip when the mic is granted,
    // and wait for the user to tap. Never start listening or a permission dialog from here.
    LaunchedEffect(assistTick) {
        if (assistTick > handledAssistTick) {
            handledAssistTick = assistTick
            val micGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (micGranted) {
                OverlayUiState.setListening(true)
                viewModel.logEvent("VOICE", "Assist intent: voice strip shown, waiting for tap")
            } else {
                viewModel.logEvent("VOICE", "Assist intent: microphone not granted, waiting for tap")
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MimiBlack)
            .safeDrawingPadding(),
    ) {
        MainTopBar(
            chipText = settings.chipFileName.ifBlank { "Pick downloaded AI model" },
            active = settings.active,
            onChipClick = { picker.launch(arrayOf("*/*")) },
            onActiveChange = viewModel::setActive,
            onSettingsClick = onOpenSettings,
        )

        if (!settings.onboardingDone) {
            OnboardingCard(
                micGranted = micState == PermissionState.GRANTED,
                notificationsGranted = notificationsState == PermissionState.GRANTED ||
                    notificationsState == PermissionState.NOT_APPLICABLE,
                onRequestMic = {
                    micPurpose = "onboarding"
                    micRequestedOnce = true
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onRequestNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onDismiss = { viewModel.setOnboardingDone(true) },
                onOpenPermissions = onOpenPermissions,
            )
        }

        if (essentialMissing) {
            PermissionBanner(onClick = onOpenPermissions)
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (messages.isEmpty()) {
                MainEmptyState()
            } else {
                ChatList(messages = messages)
            }
        }

        if (voiceSettingsHint) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF3A2A10))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "குரல் offline pack இல்ல பாஸ்.",
                    color = Color(0xFFFBBF24),
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    voiceSettingsHint = false
                    permissionRepository.openVoiceInputSettings()
                }) {
                    Text("Open voice settings", color = MimiCyan, fontSize = 12.sp)
                }
            }
        }

        if (textMode) {
            TextInputBar(
                value = input,
                onValueChange = viewModel::onInputChange,
                onSend = {
                    if (input.isNotBlank()) {
                        viewModel.sendTypedMessage()
                    }
                },
                onKeyboardClick = {
                    textMode = false
                    keyboardController?.hide()
                },
            )
        } else {
            VoiceInputBar(
                greeting = settings.greetingText.trim().ifEmpty { "சொல்லுங்க பாஸ்" },
                listening = isListening,
                partialText = partialText,
                level = rmsLevel,
                onKeyboardClick = {
                    voiceController.cancel()
                    textMode = true
                },
                onMicClick = { onMicTap() },
            )
        }
    }
}

@Composable
private fun OnboardingCard(
    micGranted: Boolean,
    notificationsGranted: Boolean,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onDismiss: () -> Unit,
    onOpenPermissions: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MimiCharcoal)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = "Set up Mimi",
            color = MimiTextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Step 1: allow microphone for voice. Step 2: allow notifications for reminders.",
            color = MimiTextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OnboardingStepButton(
                label = if (micGranted) "Microphone granted" else "1. Allow microphone",
                enabled = !micGranted,
                onClick = onRequestMic,
            )
            Spacer(Modifier.width(8.dp))
            OnboardingStepButton(
                label = if (notificationsGranted) "Notifications granted" else "2. Allow notifications",
                enabled = !notificationsGranted,
                onClick = onRequestNotifications,
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onOpenPermissions) {
                Text("Permission Hub", color = MimiCyan, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) {
                Text("Dismiss", color = MimiTextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun OnboardingStepButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) MimiCyan.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = if (enabled) MimiCyan else MimiGreen,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun PermissionBanner(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF3A2A10))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Essential permission missing. Tap to open Permission Hub.",
            color = Color(0xFFFBBF24),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MainTopBar(
    chipText: String,
    active: Boolean,
    onChipClick: () -> Unit,
    onActiveChange: (Boolean) -> Unit,
    onSettingsClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelChip(
            text = chipText,
            onClick = onChipClick,
        )
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        ActiveToggle(
            active = active,
            onToggle = onActiveChange,
        )
        Spacer(Modifier.width(6.dp))
        GradientGear(onClick = onSettingsClick)
    }
}

@Composable
private fun MainEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        RobotAvatar(size = 156.dp, glow = true)
        Spacer(Modifier.height(18.dp))
        MimiWordmark()
    }
}

@Composable
private fun ChatList(messages: List<ChatMessageEntity>) {
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(
            items = messages,
            key = { it.id },
        ) { message ->
            ChatBubble(message = message)
        }
    }
}

@Composable
private fun VoiceInputBar(
    greeting: String,
    listening: Boolean,
    partialText: String,
    level: Float,
    onKeyboardClick: () -> Unit,
    onMicClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyboardButton(
            textMode = false,
            onClick = onKeyboardClick,
        )
        Spacer(Modifier.width(10.dp))
        VoicePill(
            greeting = greeting,
            active = listening,
            partialText = partialText,
            level = level,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        MicButton(
            active = listening,
            onClick = onMicClick,
        )
    }
}

@Composable
private fun TextInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onKeyboardClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyboardButton(
            textMode = true,
            onClick = onKeyboardClick,
        )
        Spacer(Modifier.width(10.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            placeholder = {
                Text(
                    text = "Type a message",
                    color = MimiTextSecondary,
                    fontSize = 15.sp,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            textStyle = TextStyle(
                color = MimiTextPrimary,
                fontSize = 15.sp,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MimiTextPrimary,
                unfocusedTextColor = MimiTextPrimary,
                cursorColor = MimiCyan,
                focusedBorderColor = MimiCyan,
                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                focusedContainerColor = MimiCharcoal,
                unfocusedContainerColor = MimiCharcoal,
                focusedPlaceholderColor = MimiTextSecondary,
                unfocusedPlaceholderColor = MimiTextSecondary,
            ),
        )
        Spacer(Modifier.width(8.dp))
        val canSend = value.isNotBlank()
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (canSend) MimiCyan else MimiCharcoal)
                .clickable(
                    enabled = canSend,
                    role = Role.Button,
                    onClick = onSend,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = "Send message",
                tint = if (canSend) Color.Black else MimiTextSecondary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun KeyboardButton(
    textMode: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Keyboard,
            contentDescription = if (textMode) "Switch to voice input" else "Switch to text input",
            tint = MimiCyan,
            modifier = Modifier.size(28.dp),
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
