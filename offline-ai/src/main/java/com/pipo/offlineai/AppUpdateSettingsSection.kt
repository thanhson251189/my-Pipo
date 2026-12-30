package com.pipo.offlineai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp

@Composable
fun AppUpdateSettingsSection(
    cardColor: Color = Color(0xFF17202A),
    cardHighlightColor: Color = Color(0xFF22303D),
    accentColor: Color = Color(0xFF8FF5E2),
    textColor: Color = Color(0xFFEDF3F7),
    mutedColor: Color = Color(0xFF93A5B5),
) {
    val ctx = LocalContext.current
    val currentVersion = remember(ctx) { AppUpdater.currentVersionName(ctx) }
    val autoCheck by remember(ctx) { UpdatePrefs.observeAutoCheck(ctx) }.collectAsState()
    val state by AppUpdater.state.collectAsState()
    var infoDialog by remember { mutableStateOf<Pair<String, String>?>(null) }

    val busy = state is UpdateState.Checking || state is UpdateState.Downloading

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(cardColor)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Cập nhật ứng dụng (GitHub)",
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
            )
            InfoBadge(
                title = "Cập nhật ứng dụng (GitHub)",
                body = "Tự động kiểm tra bản phát hành mới nhất (Releases) từ repo GitHub của bạn, tải file .apk qua HTTPS và mở trình cài đặt Android. Lần đầu cài đặt, Android sẽ xin quyền 'Cài đặt ứng dụng không xác định' một lần.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Phiên bản hiện tại: v$currentVersion · Repo: $DEFAULT_GITHUB_REPO",
            color = mutedColor,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tự động kiểm tra bản mới", color = textColor)
            InfoBadge(
                title = "Tự động kiểm tra bản mới",
                body = "Khi mở My Pipo, ứng dụng sẽ kiểm tra GitHub Releases tối đa mỗi 6 giờ một lần. Nếu không có mạng hoặc chưa có bản release nào, ứng dụng im lặng bỏ qua.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
            Spacer(Modifier.weight(1f))
            Switch(
                checked = autoCheck,
                onCheckedChange = { UpdatePrefs.setAutoCheckEnabled(ctx, it) },
                colors = SwitchDefaults.colors(checkedThumbColor = accentColor),
            )
        }

        Spacer(Modifier.height(6.dp))
        Button(
            enabled = !busy,
            onClick = { AppUpdater.checkForUpdates(ctx) },
            colors = ButtonDefaults.buttonColors(
                containerColor = cardHighlightColor,
                contentColor = accentColor,
            ),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(if (state is UpdateState.Checking) "Đang kiểm tra…" else "Kiểm tra cập nhật")
        }

        when (val s = state) {
            UpdateState.Idle -> Unit
            UpdateState.Checking -> {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = accentColor,
                    trackColor = cardHighlightColor,
                )
                Spacer(Modifier.height(4.dp))
                Text("Đang kiểm tra GitHub Releases...", color = mutedColor, style = MaterialTheme.typography.bodySmall)
            }
            is UpdateState.UpToDate -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Bạn đang dùng bản mới nhất (v${s.currentVersion}).",
                    color = accentColor,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            is UpdateState.Available -> {
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardHighlightColor)
                        .padding(12.dp),
                ) {
                    Text(
                        "Có bản mới: ${s.release.title}",
                        color = accentColor,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val sizeText = if (s.release.apkSizeBytes > 0L) {
                        " · ${formatMb(s.release.apkSizeBytes)}"
                    } else {
                        ""
                    }
                    Text(
                        "${s.release.apkName}$sizeText",
                        color = mutedColor,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (s.release.notes.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            s.release.notes.take(400),
                            color = textColor,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { AppUpdater.downloadAndInstall(ctx, s.release) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = Color(0xFF0F2A2A),
                        ),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Tải & cài đặt")
                    }
                }
            }
            is UpdateState.Downloading -> {
                Spacer(Modifier.height(10.dp))
                val progress = if (s.totalBytes > 0L) {
                    (s.downloadedBytes.toFloat() / s.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    null
                }
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = accentColor,
                        trackColor = cardHighlightColor,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = accentColor,
                        trackColor = cardHighlightColor,
                    )
                }
                Spacer(Modifier.height(4.dp))
                val progressText = if (s.totalBytes > 0L) {
                    "Đang tải ${formatMb(s.downloadedBytes)} / ${formatMb(s.totalBytes)}"
                } else {
                    "Đang tải ${formatMb(s.downloadedBytes)}…"
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(progressText, color = textColor, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { AppUpdater.cancelDownload() }) {
                        Text("Hủy", color = Color(0xFFFF8A7A))
                    }
                }
            }
            is UpdateState.ReadyToInstall -> {
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardHighlightColor)
                        .padding(12.dp),
                ) {
                    Text(
                        "Đã tải xong ${s.release.tagName}.",
                        color = accentColor,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (s.needsInstallPermission) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Hãy bật 'Cho phép từ nguồn này' cho My Pipo rồi bấm 'Cài đặt bản đã tải' bên dưới.",
                            color = textColor,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { AppUpdater.launchInstaller(ctx, s.release, s.apkFile) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = Color(0xFF0F2A2A),
                        ),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Cài đặt bản đã tải")
                    }
                }
            }
            is UpdateState.Error -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    s.message,
                    color = Color(0xFFFF8A7A),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    infoDialog?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { infoDialog = null },
            confirmButton = { TextButton({ infoDialog = null }) { Text("Đã hiểu") } },
            title = { Text(title) },
            text = { Text(body) },
        )
    }
}

private fun formatMb(bytes: Long): String = "%.1f MB".format(bytes / (1024f * 1024f))
