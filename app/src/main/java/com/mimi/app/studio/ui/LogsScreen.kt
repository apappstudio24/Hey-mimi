package com.mimi.app.studio.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mimi.app.studio.data.LogEntity
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiBlue
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiMagenta
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val LogTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm:ss", Locale.US).withZone(ZoneId.systemDefault())

@Composable
fun LogsScreen(
    viewModel: MimiViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.logFilter.collectAsStateWithLifecycle()
    val context = LocalContext.current

    BackHandler(onBack = onBack)

    val shareText = remember(logs) {
        logs.joinToString(separator = "\n") { entry ->
            "${formatLogTime(entry.createdAt)} ${entry.level}/${entry.tag}: ${entry.message}"
        }.ifBlank { "(no logs)" }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MimiBlack)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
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
                text = "Logs",
                color = MimiTextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Mimi logs\n\n$shareText")
                    }
                    context.startActivity(Intent.createChooser(intent, "Share logs"))
                },
                enabled = logs.isNotEmpty(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share logs",
                    tint = if (logs.isNotEmpty()) MimiCyan else MimiTextSecondary.copy(alpha = 0.4f),
                )
            }
            IconButton(
                onClick = viewModel::clearLogs,
                enabled = logs.isNotEmpty(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Clear logs",
                    tint = if (logs.isNotEmpty()) MimiCyan else MimiTextSecondary.copy(alpha = 0.4f),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LogLevels.filters.forEach { level ->
                val isSelected = level == selectedFilter
                val shape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(shape)
                        .background(if (isSelected) MimiBlue.copy(alpha = 0.28f) else MimiCharcoal)
                        .border(
                            width = 1.dp,
                            color = if (isSelected) MimiCyan else Color.White.copy(alpha = 0.08f),
                            shape = shape,
                        )
                        .clickable(role = Role.RadioButton) { viewModel.setLogFilter(level) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (level == LogLevels.FILTER_ALL) "All" else level,
                        color = if (isSelected) MimiTextPrimary else MimiTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No logs yet.",
                    color = MimiTextSecondary,
                    fontSize = 15.sp,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = logs,
                    key = { it.id },
                ) { entry ->
                    LogRow(entry = entry)
                }
            }
        }
    }
}

@Composable
private fun LogRow(entry: LogEntity) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MimiCharcoal)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.level,
                color = levelColor(entry.level),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = entry.tag,
                color = MimiTextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatLogTime(entry.createdAt),
                color = MimiTextSecondary,
                fontSize = 10.sp,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = entry.message,
            color = MimiTextPrimary,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        )
    }
}

private fun levelColor(level: String): Color = when (level) {
    LogLevels.WARN -> Color(0xFFFBBF24)
    LogLevels.ERROR -> Color(0xFFF87171)
    else -> MimiCyan
}

private fun formatLogTime(epochMillis: Long): String =
    LogTimeFormatter.format(Instant.ofEpochMilli(epochMillis))
