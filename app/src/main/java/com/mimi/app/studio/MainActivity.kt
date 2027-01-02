package com.mimi.app.studio

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mimi.app.studio.crash.CrashReporter
import com.mimi.app.studio.ui.LogsScreen
import com.mimi.app.studio.ui.MainScreen
import com.mimi.app.studio.ui.MimiViewModel
import com.mimi.app.studio.ui.ModelCatalogScreen
import com.mimi.app.studio.ui.PermissionHubScreen
import com.mimi.app.studio.ui.SettingsScreen
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import com.mimi.app.studio.ui.theme.MimiTheme

class MainActivity : ComponentActivity() {
    private val assistRequests = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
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
                        color = com.mimi.app.studio.ui.theme.MimiBlack,
                    ) {
                        MimiRoot(assistRequests = assistRequests.intValue)
                    }
                }
            }
        } catch (t: Throwable) {
            CrashReporter.log(this, "MainActivity.onCreate failed", t)
            runCatching { finish() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        try {
            super.onNewIntent(intent)
            setIntent(intent)
            handleIntent(intent)
        } catch (t: Throwable) {
            CrashReporter.log(this, "MainActivity.onNewIntent failed", t)
        }
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_ASSIST || action == Intent.ACTION_VOICE_COMMAND) {
            assistRequests.intValue = assistRequests.intValue + 1
            CrashReporter.log(this, "Assist intent opened main screen")
        }
    }
}

@Composable
private fun MimiRoot(assistRequests: Int) {
    val viewModel: MimiViewModel = viewModel(factory = MimiViewModel.Factory)
    var screen by rememberSaveable { mutableStateOf("main") }
    var handledAssist by rememberSaveable { mutableIntStateOf(0) }
    var assistTick by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    var crashReport by remember { mutableStateOf(CrashReporter.readReport(context)) }

    LaunchedEffect(assistRequests) {
        if (assistRequests > handledAssist) {
            handledAssist = assistRequests
            assistTick++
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
            assistTick = assistTick,
        )
    }

    val report = crashReport
    if (report != null) {
        CrashDialog(
            report = report,
            onCopy = {
                CrashReporter.copyToClipboard(context, report)
                crashReport = null
            },
            onClear = {
                CrashReporter.clear(context)
                crashReport = null
            },
        )
    }
}

@Composable
private fun CrashDialog(
    report: String,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        containerColor = MimiCharcoal,
        titleContentColor = MimiTextPrimary,
        textContentColor = MimiTextSecondary,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "கடைசியா ஆப் crash ஆச்சு / Mimi crashed last time.",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = report,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onCopy) {
                Text("Copy report", color = MimiCyan, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onClear) {
                Text("Clear", color = MimiTextSecondary)
            }
        },
    )
}
