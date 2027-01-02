package com.mimi.app.studio.ui

import android.content.Context
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.mimi.app.studio.data.ModelDownloadWorker
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiGreen
import com.mimi.app.studio.ui.theme.MimiMagenta
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import com.mimi.app.studio.voice.VoiceStatus
import org.json.JSONObject

private data class CatalogModel(
    val id: String,
    val name: String,
    val purpose: String,
    val type: String,
    val sizeMb: Int,
    val url: String,
    val fileName: String,
    val verified: Boolean,
    val notes: String,
)

@Composable
fun ModelCatalogScreen(
    viewModel: MimiViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val workManager = remember(context) { WorkManager.getInstance(context.applicationContext) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var pendingDownload by remember { mutableStateOf<CatalogModel?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val models = remember { loadCatalog(context) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
                text = "Preset models",
                color = MimiTextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (message != null) {
            Text(
                text = message.orEmpty(),
                color = Color(0xFFFBBF24),
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(models.size) { index ->
                val model = models[index]
                val workInfos by workManager
                    .getWorkInfosForUniqueWorkFlow("model_download_${model.id}")
                    .collectAsState(initial = emptyList())
                val workInfo = workInfos.firstOrNull()
                val fileExists = remember(refreshTick, workInfo?.state, model.fileName) {
                    model.fileName.isNotBlank() &&
                        ModelDownloadWorker.modelFile(context, model.fileName).exists()
                }
                CatalogRow(
                    model = model,
                    workInfo = workInfo,
                    fileExists = fileExists,
                    context = context,
                    onUse = {
                        val file = ModelDownloadWorker.modelFile(context, model.fileName)
                        viewModel.useCatalogModel(model.fileName, file.absolutePath)
                        message = "${model.name} is now the selected model."
                    },
                    onDownload = {
                        message = null
                        pendingDownload = model
                    },
                    onCancel = {
                        workManager.cancelUniqueWork("model_download_${model.id}")
                        viewModel.logEvent("Model", "Download cancelled: ${model.name}")
                        message = "Download cancelled for ${model.name}."
                    },
                )
            }
            item {
                Text(
                    text = "Downloads use WorkManager, show progress, resume from a partial file, " +
                        "and save into app-private storage. Only checked links have a Download button. " +
                        "Only .task models are accepted.",
                    color = MimiTextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp),
                )
            }
        }
    }

    val toDownload = pendingDownload
    if (toDownload != null) {
        val freeMb = remember(toDownload.id) { freeStorageMb(context) }
        AlertDialog(
            onDismissRequest = { pendingDownload = null },
            containerColor = MimiCharcoal,
            titleContentColor = MimiTextPrimary,
            textContentColor = MimiTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "Download ${toDownload.name}?",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = "Size: about ${toDownload.sizeMb} MB.\nFree storage: about $freeMb MB.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDownload = null
                        val neededMb = toDownload.sizeMb + 100
                        if (freeMb < neededMb) {
                            message = "Not enough free storage for ${toDownload.name}."
                        } else {
                            enqueueDownload(context, toDownload)
                            viewModel.logEvent("Model", "Download started: ${toDownload.name}")
                            message = "Download started for ${toDownload.name}."
                        }
                    },
                ) {
                    Text("Download", color = MimiMagenta, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownload = null }) {
                    Text("Cancel", color = MimiTextSecondary)
                }
            },
        )
    }
}

@Composable
private fun CatalogRow(
    model: CatalogModel,
    workInfo: WorkInfo?,
    fileExists: Boolean,
    context: Context,
    onUse: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    val isSystemVoice = model.type == "system_voice"
    var tamilInstalled by remember { mutableStateOf<Boolean?>(null) }
    if (isSystemVoice) {
        LaunchedEffect(model.id) {
            VoiceStatus.isTamilVoiceInstalled(context) { installed -> tamilInstalled = installed }
        }
    }
    val running = workInfo?.state == WorkInfo.State.RUNNING || workInfo?.state == WorkInfo.State.ENQUEUED
    val progress = workInfo?.progress?.getInt(ModelDownloadWorker.KEY_PROGRESS, -1) ?: -1
    val statusText = when {
        isSystemVoice -> when (tamilInstalled) {
            true -> "Installed"
            false -> "Missing"
            null -> "Checking..."
        }
        running -> if (progress >= 0) "Downloading $progress%" else "Downloading..."
        workInfo?.state == WorkInfo.State.SUCCEEDED || fileExists -> "Installed"
        workInfo?.state == WorkInfo.State.FAILED -> "Failed"
        else -> "Not downloaded"
    }
    val statusColor = when {
        statusText == "Installed" -> MimiGreen
        statusText == "Failed" || statusText == "Missing" -> Color(0xFFF87171)
        running -> MimiCyan
        else -> MimiTextSecondary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MimiCharcoal,
        contentColor = MimiTextPrimary,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = model.name,
                    color = MimiTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (model.sizeMb > 0) "${model.sizeMb} MB" else "No download",
                    color = MimiTextSecondary,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Purpose: ${model.purpose}" +
                        if (isSystemVoice) " (system voice)" else "",
                    color = MimiCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = statusText,
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = model.notes,
                color = MimiTextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            if (isSystemVoice && tamilInstalled == false) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = VoiceStatus.TAMIL_VOICE_NOTE,
                    color = Color(0xFFFBBF24),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    isSystemVoice -> {
                        if (tamilInstalled == false) {
                            TextButton(
                                onClick = { VoiceStatus.openTtsSettings(context) },
                                colors = ButtonDefaults.textButtonColors(contentColor = MimiCyan),
                            ) {
                                Text("Open TTS settings", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            }
                        }
                    }
                    !model.verified -> {
                        UnverifiedLabel()
                    }
                    running -> {
                        TextButton(
                            onClick = onCancel,
                            colors = ButtonDefaults.textButtonColors(contentColor = MimiMagenta),
                        ) {
                            Text("Cancel", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        }
                    }
                    else -> {
                        val installed = workInfo?.state == WorkInfo.State.SUCCEEDED || fileExists
                        if (installed) {
                            TextButton(
                                onClick = onUse,
                                colors = ButtonDefaults.textButtonColors(contentColor = MimiGreen),
                            ) {
                                Text("Use", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        TextButton(
                            onClick = onDownload,
                            colors = ButtonDefaults.textButtonColors(contentColor = MimiCyan),
                        ) {
                            Text(
                                text = if (installed) "Download again" else "Download",
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnverifiedLabel() {
    Text(
        text = "Link not verified yet",
        color = Color(0xFFFBBF24),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .border(1.dp, Color(0xFFFBBF24).copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun loadCatalog(context: Context): List<CatalogModel> {
    return runCatching {
        val raw = context.assets.open("model_catalog.json")
            .bufferedReader()
            .use { it.readText() }
        val array = JSONObject(raw).optJSONArray("models") ?: return emptyList()
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            CatalogModel(
                id = item.optString("id"),
                name = item.optString("name"),
                purpose = item.optString("purpose"),
                type = item.optString("type", "model"),
                sizeMb = item.optInt("size_mb", 0),
                url = item.optString("url"),
                fileName = item.optString("file_name"),
                verified = item.optBoolean("verified", false),
                notes = item.optString("notes"),
            )
        }
    }.getOrDefault(emptyList())
}

private fun freeStorageMb(context: Context): Long {
    return runCatching {
        val dir = context.filesDir
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes / (1024L * 1024L)
    }.getOrDefault(0L)
}

private fun enqueueDownload(context: Context, model: CatalogModel) {
    val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
        .setInputData(
            workDataOf(
                ModelDownloadWorker.KEY_URL to model.url,
                ModelDownloadWorker.KEY_FILE_NAME to model.fileName,
            ),
        )
        .setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build(),
        )
        .build()
    WorkManager.getInstance(context.applicationContext)
        .enqueueUniqueWork("model_download_${model.id}", ExistingWorkPolicy.KEEP, request)
}
