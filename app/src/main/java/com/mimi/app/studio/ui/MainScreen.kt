package com.mimi.app.studio.ui

import android.net.Uri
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
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimi.app.studio.data.ChatMessageEntity
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary

@Composable
fun MainScreen(
    viewModel: MimiViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val input by viewModel.input.collectAsStateWithLifecycle()

    var textMode by rememberSaveable { mutableStateOf(false) }
    var voicePreviewActive by rememberSaveable { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            viewModel.onModelPicked(uri)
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
                    voicePreviewActive = false
                    keyboardController?.hide()
                },
            )
        } else {
            VoiceInputBar(
                greeting = settings.greetingText.trim().ifEmpty { "சொல்லுங்க பாஸ்" },
                previewActive = voicePreviewActive,
                onKeyboardClick = {
                    textMode = true
                    voicePreviewActive = false
                },
                onMicClick = { voicePreviewActive = !voicePreviewActive },
            )
        }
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
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelChip(
            text = chipText,
            onClick = onChipClick,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        ActiveToggle(
            active = active,
            onToggle = onActiveChange,
        )
        Spacer(Modifier.width(8.dp))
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
    previewActive: Boolean,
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
            active = previewActive,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        MicButton(
            active = previewActive,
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
