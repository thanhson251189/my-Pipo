package com.pipo.offlineai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VietnameseVoiceSettingsSection(
    cardColor: Color = Color(0xFF17202A),
    cardHighlightColor: Color = Color(0xFF22303D),
    accentColor: Color = Color(0xFF8FF5E2),
    textColor: Color = Color(0xFFEDF3F7),
    mutedColor: Color = Color(0xFF93A5B5),
) {
    val ctx = LocalContext.current
    val settings by remember(ctx) { OfflineAiPrefs.observe(ctx) }.collectAsState()
    val transfer by VietnameseVoiceStorage.state.collectAsState()
    val engineStatus by SherpaVietnameseTtsEngine.status.collectAsState()
    val isPreviewPlaying by VietnameseVoicePreviewPlayer.playing.collectAsState()
    val previewMessage by VietnameseVoicePreviewPlayer.message.collectAsState()
    var installed by remember(transfer, settings.activeViVoiceId) {
        mutableStateOf(VietnameseVoiceStorage.listInstalled(ctx))
    }
    var infoDialog by remember { mutableStateOf<Pair<String, String>?>(null) }

    DisposableEffect(Unit) {
        onDispose { VietnameseVoicePreviewPlayer.stop() }
    }

    val neuralReady = settings.activeViVoiceId != null &&
        installed.any { it.id == settings.activeViVoiceId }
    val statusText = when {
        settings.viTtsEngine == VietnameseTtsEngine.ANDROID_TTS ->
            "Đang chọn giọng Hệ thống Android (đã tinh chỉnh riêng cho tiếng Việt)."
        engineStatus is VoiceEngineStatus.Loading ->
            "Đang nạp gói giọng Neural offline..."
        engineStatus is VoiceEngineStatus.Error ->
            (engineStatus as VoiceEngineStatus.Error).message
        neuralReady ->
            "Sẵn sàng Neural offline: ${settings.activeViVoiceName ?: settings.activeViVoiceId} (tự dự phòng về Hệ thống nếu lỗi)."
        settings.viTtsEngine == VietnameseTtsEngine.NEURAL_OFFLINE ->
            "Chưa tải gói giọng Neural. Hãy tải một gói bên dưới để dùng chế độ này (hiện sẽ tạm dùng giọng Hệ thống)."
        else ->
            "Chưa tải gói giọng Neural — Pipo đang dùng giọng Hệ thống Android (đã chỉnh êm hơn cho tiếng Việt)."
    }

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
                "Giọng đọc Tiếng Việt (Offline)",
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
            )
            InfoBadge(
                title = "Giọng đọc Tiếng Việt (Offline)",
                body = "Kết hợp tinh chỉnh cao độ/tốc độ riêng cho tiếng Việt (không chói, rõ dấu) và tùy chọn tải giọng thần kinh Piper/VITS chạy bằng Sherpa-ONNX ngay trên điện thoại, không cần internet.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(statusText, color = mutedColor, style = MaterialTheme.typography.bodyMedium)

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Phong cách giọng Việt", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Phong cách giọng Việt",
                body = "Bé robot dễ thương: nâng tông nhẹ, trong trẻo kiểu robot hoạt hình. Bé trai tinh nghịch: ấm hơn, nhanh nhẹn hơn. Tự nhiên: giữ nguyên chất giọng gốc.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        SegmentedChoice(
            options = VietnameseVoiceStyle.entries,
            selected = settings.viVoiceStyle,
            label = { it.label },
            bgColor = cardHighlightColor,
            accentColor = accentColor,
            textColor = textColor,
            onPick = { style ->
                OfflineAiPrefs.update(ctx) { it.copy(viVoiceStyle = style) }
            },
        )

        val activePreset = VietnameseVoiceCatalog.presetById(settings.activeViVoiceId)
        val activeSpeakers = activePreset?.speakers.orEmpty()
        if (neuralReady && activeSpeakers.size > 1) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Nhân vật giọng đọc", color = textColor, fontWeight = FontWeight.Medium)
                InfoBadge(
                    title = "Nhân vật giọng đọc",
                    body = "Chọn nhân vật trong gói giọng đa người nói. Gợi ý: Yến Nhi hoặc Minh Anh kết hợp Bé robot dễ thương, hoặc Quang Huy (Nam) kết hợp Bé trai tinh nghịch.",
                    tint = mutedColor,
                    onShow = { t, b -> infoDialog = t to b },
                )
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                activeSpeakers.forEach { speaker ->
                    val chosen = settings.activeViSpeakerId == speaker.id
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (chosen) accentColor else cardHighlightColor)
                            .clickable {
                                OfflineAiPrefs.update(ctx) { it.copy(activeViSpeakerId = speaker.id) }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            speaker.name,
                            color = if (chosen) Color(0xFF0F2A2A) else textColor,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tốc độ đọc", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Tốc độ đọc",
                body = "Kéo thanh trượt từ 0.5x (rất chậm, rõ chữ cho bé) đến 3.0x (rất nhanh), từng nấc 0.1. Mặc định là 1.0x. Áp dụng cho cả giọng Việt và câu song ngữ Anh–Việt.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
            Spacer(Modifier.weight(1f))
            if (abs(settings.speechRate - DEFAULT_SPEECH_RATE) > 0.01f) {
                Text(
                    "Đặt lại",
                    color = mutedColor,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { OfflineAiPrefs.update(ctx) { it.copy(speechRate = DEFAULT_SPEECH_RATE) } }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Text(
                String.format(Locale.US, "%.1fx", settings.speechRate),
                color = accentColor,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Slider(
            value = settings.speechRate,
            onValueChange = { raw ->
                val snapped = snapSpeechRate(raw)
                if (abs(snapped - settings.speechRate) > 0.01f) {
                    OfflineAiPrefs.update(ctx) { it.copy(speechRate = snapped) }
                }
            },
            valueRange = MIN_SPEECH_RATE..MAX_SPEECH_RATE,
            steps = 24,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = cardHighlightColor,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f).forEach { mark ->
                val active = abs(settings.speechRate - mark) < 0.01f
                Text(
                    String.format(Locale.US, "%.1fx", mark),
                    color = if (active) accentColor else mutedColor,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { OfflineAiPrefs.update(ctx) { it.copy(speechRate = mark) } }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bộ phát giọng Việt", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Bộ phát giọng Việt",
                body = "Tự động: ưu tiên giọng Neural offline nếu đã tải, chưa tải hoặc lỗi thì dùng giọng Hệ thống Android. Neural offline: ép dùng gói Piper/VITS đã tải. Hệ thống: dùng giọng Google/Samsung sẵn trên máy.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        SegmentedChoice(
            options = VietnameseTtsEngine.entries,
            selected = settings.viTtsEngine,
            label = { it.label },
            bgColor = cardHighlightColor,
            accentColor = accentColor,
            textColor = textColor,
            onPick = { engine ->
                OfflineAiPrefs.update(ctx) { it.copy(viTtsEngine = engine) }
            },
        )

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    if (isPreviewPlaying) VietnameseVoicePreviewPlayer.stop()
                    else VietnameseVoicePreviewPlayer.play(ctx)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isPreviewPlaying) Color(0xFFFF8A7A) else accentColor,
                    contentColor = Color(0xFF0F2A2A),
                ),
            ) {
                Text(if (isPreviewPlaying) "Dừng nghe thử" else "Nghe thử giọng Pipo", fontWeight = FontWeight.SemiBold)
            }
        }
        previewMessage?.let { msg ->
            Spacer(Modifier.height(6.dp))
            Text(msg, color = mutedColor, style = MaterialTheme.typography.bodySmall)
        }

        when (val t = transfer) {
            is TransferState.Working -> {
                Spacer(Modifier.height(12.dp))
                Text(
                    buildString {
                        append(t.label)
                        t.progressPercent?.let { append(" · $it%") }
                        if (t.bytesDone > 0L) {
                            append(" (${ModelStorage.formatSize(t.bytesDone)}")
                            t.bytesTotal?.let { append(" / ${ModelStorage.formatSize(it)}") }
                            append(")")
                        }
                    },
                    color = accentColor,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(4.dp))
                if (t.progressPercent != null) {
                    LinearProgressIndicator(
                        progress = { t.progressPercent / 100f },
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
                TextButton({ VietnameseVoiceStorage.cancelTransfer() }) { Text("Hủy", color = Color(0xFFFF8A7A)) }
            }
            is TransferState.Error -> {
                Spacer(Modifier.height(8.dp))
                Text(t.message, color = Color(0xFFFF8A7A), style = MaterialTheme.typography.bodyMedium)
                TextButton({ VietnameseVoiceStorage.clearError() }) { Text("Ẩn thông báo", color = mutedColor) }
            }
            TransferState.Idle -> Unit
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Gói giọng Neural offline (Sherpa-ONNX)", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Gói giọng Neural offline",
                body = "Chạy bằng thư viện mã nguồn mở Sherpa-ONNX (Apache 2.0) và model Piper/VITS tiếng Việt (CC BY 4.0). Lần tải đầu sẽ tự tải kèm từ điển đọc tiếng Việt (~400 KB) và quy tắc đọc số/ngày (~65 KB).",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(4.dp))
        VietnameseVoiceCatalog.presets.forEach { preset ->
            val matched = installed.firstOrNull { it.id == preset.id }
            val active = matched != null && settings.activeViVoiceId == matched.id
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cardHighlightColor)
                    .padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            buildString {
                                append(preset.name)
                                if (preset.recommended) append(" ★")
                            },
                            color = textColor,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (matched != null) "Đã cài · ${ModelStorage.formatSize(matched.sizeBytes)}"
                            else "~${preset.approxSizeMb} MB",
                            color = if (active) accentColor else mutedColor,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    when {
                        active -> Text("Đang dùng", color = accentColor, style = MaterialTheme.typography.labelMedium)
                        matched != null -> TextButton({
                            VietnameseVoiceStorage.selectVoice(ctx, matched.id, preset.name)
                        }) { Text("Dùng", color = accentColor) }
                        else -> TextButton(
                            enabled = transfer !is TransferState.Working,
                            onClick = { VietnameseVoiceStorage.downloadPreset(ctx, preset) },
                        ) {
                            Text(
                                "Tải",
                                color = if (transfer is TransferState.Working) mutedColor else accentColor,
                            )
                        }
                    }
                    if (matched != null) {
                        TextButton({
                            VietnameseVoiceStorage.deleteVoice(ctx, matched.id)
                            installed = VietnameseVoiceStorage.listInstalled(ctx)
                        }) {
                            Text("Xóa", color = Color(0xFFFF8A7A))
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(preset.summary, color = mutedColor, style = MaterialTheme.typography.bodySmall)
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
