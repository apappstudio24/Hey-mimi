package com.mimi.app.studio

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mimi.app.studio.ui.LogsScreen
import com.mimi.app.studio.ui.MainScreen
import com.mimi.app.studio.ui.MimiViewModel
import com.mimi.app.studio.ui.ModelCatalogScreen
import com.mimi.app.studio.ui.PermissionHubScreen
import com.mimi.app.studio.ui.SettingsScreen
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiTheme

class MainActivity : ComponentActivity() {
    private val assistRequests = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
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
                    MimiRoot(assistRequests = assistRequests.intValue)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_ASSIST || action == Intent.ACTION_VOICE_COMMAND) {
            assistRequests.intValue = assistRequests.intValue + 1
        }
    }
}

@Composable
private fun MimiRoot(assistRequests: Int) {
    val viewModel: MimiViewModel = viewModel(factory = MimiViewModel.Factory)
    var screen by rememberSaveable { mutableStateOf("main") }
    var handledAssist by rememberSaveable { mutableIntStateOf(0) }
    var voiceStartTick by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(assistRequests) {
        if (assistRequests > handledAssist) {
            handledAssist = assistRequests
            voiceStartTick++
            screen = "main"
        }
    }

    when (screen) {
        "settings" -> SettingsScreen(
            viewModel = viewModel,
            onBack = { screen = "main" },
            onOpenPermissions = { screen = "permissions" },
            onOpenLogs = { screen = "logs" },
            onOpenModelCatalog = { screen = "catalog" },
        )

        "logs" -> LogsScreen(
            viewModel = viewModel,
            onBack = { screen = "settings" },
        )

        "permissions" -> PermissionHubScreen(
            viewModel = viewModel,
            onBack = { screen = "settings" },
        )

        "catalog" -> ModelCatalogScreen(
            viewModel = viewModel,
            onBack = { screen = "settings" },
        )

        else -> MainScreen(
            viewModel = viewModel,
            onOpenSettings = { screen = "settings" },
            onOpenPermissions = { screen = "permissions" },
            voiceStartTick = voiceStartTick,
        )
    }
}
