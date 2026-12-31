package com.mimi.app.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
        )
    }
}
