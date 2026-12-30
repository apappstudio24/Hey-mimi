package com.mimi.app.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mimi.app.studio.ui.LogsScreen
import com.mimi.app.studio.ui.MainScreen
import com.mimi.app.studio.ui.MimiViewModel
import com.mimi.app.studio.ui.SettingsScreen
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import com.mimi.app.studio.ui.theme.MimiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )
        setContent {
            MimiTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MimiBlack,
                ) {
                    MimiRoot()
                }
            }
        }
    }
}

@Composable
private fun MimiRoot() {
    val viewModel: MimiViewModel = viewModel(factory = MimiViewModel.Factory)
    var screen by rememberSaveable { mutableStateOf("main") }

    when (screen) {
        "settings" -> SettingsScreen(
            viewModel = viewModel,
            onBack = { screen = "main" },
            onOpenPermissions = { screen = "permissions" },
            onOpenLogs = { screen = "logs" },
        )

        "logs" -> LogsScreen(
            viewModel = viewModel,
            onBack = { screen = "settings" },
        )

        "permissions" -> PermissionHubPlaceholder(
            onBack = { screen = "settings" },
        )

        else -> MainScreen(
            viewModel = viewModel,
            onOpenSettings = { screen = "settings" },
        )
    }
}

@Composable
private fun PermissionHubPlaceholder(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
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
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Permission Hub is added in Commit 2.",
                color = MimiTextSecondary,
                fontSize = 15.sp,
            )
        }
    }
}
