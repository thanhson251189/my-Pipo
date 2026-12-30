package com.pipo.offlineai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Subtle top-left status pill showing when the local AI model is loading/thinking or an update is available. */
@Composable
fun OfflineAiStatusPill(
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val status by LiteRtLmEngine.status.collectAsState()
    val isThinking by LiteRtLmEngine.thinking.collectAsState()
    val updateState by AppUpdater.state.collectAsState()
    var dismissedTag by remember { mutableStateOf<String?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }

    val isLoading = status is EngineStatus.Loading
    val updateRelease = when (val u = updateState) {
        is UpdateState.Available -> u.release
        is UpdateState.ReadyToInstall -> u.release
        else -> null
    }
    val pillRelease = updateRelease?.takeIf { !isThinking && !isLoading && dismissedTag != it.tagName }

    val label: String
    val dotColor: Color
    when {
        isThinking && isLoading -> {
            label = "Đang nạp AI…"
            dotColor = Color(0xFFFFC97A)
        }
        isThinking -> {
            label = "Pipo đang nghĩ…"
            dotColor = Color(0xFF8FF5E2)
        }
        isLoading -> {
            label = "Đang chuẩn bị AI…"
            dotColor = Color(0xFFFFC97A)
        }
        pillRelease != null -> {
            label = "Có bản mới ${pillRelease.tagName}"
            dotColor = Color(0xFF8FF5E2)
        }
        else -> return
    }

    val clickModifier = if (pillRelease != null) {
        Modifier.clickable { showUpdateDialog = true }
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xCC17202A))
            .then(clickModifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            color = Color(0xFFEDF3F7),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }

    if (showUpdateDialog && updateRelease != null) {
        val ready = updateState as? UpdateState.ReadyToInstall
        val body = if (updateRelease.notes.isNotBlank()) {
            updateRelease.notes.take(400)
        } else {
            "Phiên bản ${updateRelease.tagName} đã sẵn sàng trên GitHub."
        }
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            confirmButton = {
                TextButton(onClick = {
                    showUpdateDialog = false
                    if (ready != null) {
                        AppUpdater.launchInstaller(ctx, ready.release, ready.apkFile)
                    } else {
                        AppUpdater.downloadAndInstall(ctx, updateRelease)
                    }
                }) {
                    Text(if (ready != null) "Cài đặt" else "Tải & cài đặt")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showUpdateDialog = false
                    dismissedTag = updateRelease.tagName
                }) {
                    Text("Để sau")
                }
            },
            title = { Text("Bản cập nhật ${updateRelease.tagName}") },
            text = { Text(body) },
        )
    }
}
