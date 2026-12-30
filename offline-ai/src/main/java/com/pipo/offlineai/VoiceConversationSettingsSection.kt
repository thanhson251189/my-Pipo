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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun VoiceConversationSettingsSection(
    cardColor: Color = Color(0xFF17202A),
    cardHighlightColor: Color = Color(0xFF22303D),
    accentColor: Color = Color(0xFF8FF5E2),
    textColor: Color = Color(0xFFEDF3F7),
    mutedColor: Color = Color(0xFF93A5B5),
) {
    val ctx = LocalContext.current
    val settings by remember(ctx) { OfflineAiPrefs.observe(ctx) }.collectAsState()
    val transfer by OfflineSttStorage.state.collectAsState()
    val sttStatus by SherpaOfflineSttEngine.status.collectAsState()
    var installed by remember(transfer, settings.activeSttModelId) {
        mutableStateOf(OfflineSttStorage.listInstalled(ctx))
    }
    var infoDialog by remember { mutableStateOf<Pair<String, String>?>(null) }

    val installedIds = remember(installed) { installed.mapTo(linkedSetOf()) { it.id } }
    val effectiveModelId = remember(installedIds, settings.activeSttModelId, settings.voiceInputLanguage, settings.language) {
        SherpaOfflineSttEngine.selectEffectiveSttModelId(settings.activeSttModelId, installedIds, settings)
    }
    val effectiveName = remember(effectiveModelId, settings.activeSttModelId, settings.activeSttModelName) {
        if (effectiveModelId == null) {
            null
        } else if (effectiveModelId == settings.activeSttModelId && !settings.activeSttModelName.isNullOrBlank()) {
            settings.activeSttModelName
        } else {
            OfflineSttCatalog.presetById(effectiveModelId)?.name ?: effectiveModelId
        }
    }
    val activeInstalled = settings.activeSttModelId != null &&
        settings.activeSttModelId in installedIds
    val statusText = when {
        !settings.offlineSttEnabled ->
            "Đang tắt nghe offline — Pipo dùng micro hệ thống Android (vẫn hỗ trợ đọc ngay theo câu)."
        sttStatus is SttEngineStatus.Loading ->
            "Đang nạp model nghe offline..."
        sttStatus is SttEngineStatus.Error ->
            (sttStatus as SttEngineStatus.Error).message
        effectiveModelId != null && effectiveModelId != settings.activeSttModelId ->
            "Sẵn sàng nghe offline: $effectiveName (tự động chọn theo ngôn ngữ micro)"
        activeInstalled ->
            "Sẵn sàng nghe offline: ${settings.activeSttModelName ?: settings.activeSttModelId}"
        else ->
            "Chưa cài gói nghe offline — tạm dùng micro hệ thống Android (vẫn hỗ trợ đọc theo câu)."
    }
    val effectivePreset = effectiveModelId?.let { OfflineSttCatalog.presetById(it) }
    val targetLang = SherpaOfflineSttEngine.resolveTargetSttLanguage(settings)
    val shouldRecommendZipformer = settings.offlineSttEnabled &&
        effectivePreset?.engineType == OfflineSttEngineType.WHISPER &&
        settings.chatMode == ChatMode.NORMAL &&
        (targetLang == SherpaOfflineSttEngine.TargetSttLanguage.VIETNAMESE || targetLang == SherpaOfflineSttEngine.TargetSttLanguage.AUTO) &&
        "zipformer-vi-30m-int8" !in installedIds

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
                "Hội thoại giọng nói 2 chiều (Offline)",
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
            )
            InfoBadge(
                title = "Hội thoại giọng nói 2 chiều (Offline)",
                body = "Cho phép bé trò chuyện rảnh tay bằng cả tiếng Việt và tiếng Anh ngay trên điện thoại: tự phát hiện lúc bắt đầu/kết thúc câu nói, đọc ngay từng câu trả lời và hỗ trợ nói chen để ngắt lời Pipo.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(statusText, color = mutedColor, style = MaterialTheme.typography.bodyMedium)
        if (shouldRecommendZipformer) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Gợi ý: Cài thêm Zipformer Tiếng Việt 30M (~33 MB) bên dưới để nhận diện tiếng Việt chính xác hơn — app sẽ tự chọn Zipformer khi nói tiếng Việt.",
                color = accentColor,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ngôn ngữ micro (nói vào)", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Ngôn ngữ micro (nói vào)",
                body = "Tự động theo cài đặt ngôn ngữ trả lời; chọn Tiếng Việt khi bé muốn hỏi tiếng Việt (kể cả trong Luyện tiếng Anh), hoặc chọn English khi luyện phát âm tiếng Anh. Bạn cũng có thể đổi nhanh 1 chạm ngay trên thanh micro.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        SegmentedChoice(
            options = VoiceInputLanguage.entries,
            selected = settings.voiceInputLanguage,
            label = { it.label },
            bgColor = cardHighlightColor,
            accentColor = accentColor,
            textColor = textColor,
            onPick = { lang ->
                OfflineAiPrefs.update(ctx) { it.copy(voiceInputLanguage = lang) }
                SherpaOfflineSttEngine.invalidateForSettingsAsync(ctx)
            },
        )

        Spacer(Modifier.height(10.dp))
        ToggleRow(
            label = "Nghe giọng nói offline (Sherpa-ONNX)",
            checked = settings.offlineSttEnabled,
            accentColor = accentColor,
            textColor = textColor,
            mutedColor = mutedColor,
            infoTitle = "Nghe giọng nói offline",
            infoBody = "Dùng bộ phát hiện giọng nói Silero VAD và model Whisper/Zipformer chạy trực tiếp trên máy, không tiếng bíp hệ thống, không gửi giọng bé ra ngoài. Khi chưa cài hoặc model không hỗ trợ ngôn ngữ đang chọn, Pipo tự chuyển về micro Android.",
            onShowInfo = { t, b -> infoDialog = t to b },
            onToggle = { enabled ->
                OfflineAiPrefs.update(ctx) { it.copy(offlineSttEnabled = enabled) }
                if (!enabled) {
                    TwoWayVoiceController.stop()
                    SherpaOfflineSttEngine.unloadAsync()
                }
            },
        )
        ToggleRow(
            label = "Tự động ngắt lời khi đang nói (Barge-in)",
            checked = settings.bargeInEnabled,
            accentColor = accentColor,
            textColor = textColor,
            mutedColor = mutedColor,
            infoTitle = "Tự động ngắt lời (Barge-in)",
            infoBody = "Khi dùng micro offline, Pipo bật khử tiếng vọng loa điện thoại để bé có thể nói chen ngắt lời Pipo tự nhiên mà không cần bấm màn hình.",
            onShowInfo = { t, b -> infoDialog = t to b },
            onToggle = { enabled -> OfflineAiPrefs.update(ctx) { it.copy(bargeInEnabled = enabled) } },
        )
        ToggleRow(
            label = "Đọc ngay theo từng câu (giảm độ trễ)",
            checked = settings.sentenceStreamingEnabled,
            accentColor = accentColor,
            textColor = textColor,
            mutedColor = mutedColor,
            infoTitle = "Đọc ngay theo từng câu",
            infoBody = "AI offline vừa viết xong câu đầu là Pipo cất tiếng đọc ngay trong lúc AI nghĩ tiếp câu sau, giúp trò chuyện nhanh và tự nhiên hơn.",
            onShowInfo = { t, b -> infoDialog = t to b },
            onToggle = { enabled -> OfflineAiPrefs.update(ctx) { it.copy(sentenceStreamingEnabled = enabled) } },
        )
        ToggleRow(
            label = "Chế độ thân thiện trẻ em",
            checked = settings.kidFriendlyVoice,
            accentColor = accentColor,
            textColor = textColor,
            mutedColor = mutedColor,
            infoTitle = "Chế độ thân thiện trẻ em",
            infoBody = "Kiên nhẫn chờ lâu hơn khi bé ngập ngừng, nhẹ nhàng gợi mở nếu bé im lặng thay vì tự tắt ngang, trả lời ngắn gọn, ấm áp và lọc nội dung không phù hợp cho trẻ em.",
            onShowInfo = { t, b -> infoDialog = t to b },
            onToggle = { enabled -> OfflineAiPrefs.update(ctx) { it.copy(kidFriendlyVoice = enabled) } },
        )

        when (val t = transfer) {
            is TransferState.Working -> {
                Spacer(Modifier.height(10.dp))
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
                TextButton({ OfflineSttStorage.cancelTransfer() }) { Text("Hủy", color = Color(0xFFFF8A7A)) }
            }
            is TransferState.Error -> {
                Spacer(Modifier.height(8.dp))
                Text(t.message, color = Color(0xFFFF8A7A), style = MaterialTheme.typography.bodyMedium)
                TextButton({ OfflineSttStorage.clearError() }) { Text("Ẩn thông báo", color = mutedColor) }
            }
            TransferState.Idle -> Unit
        }

        if (installed.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Gói nghe offline đã cài", color = textColor, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            installed.forEach { model ->
                val active = settings.activeSttModelId == model.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardHighlightColor)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            model.name,
                            color = textColor,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(ModelStorage.formatSize(model.sizeBytes), color = mutedColor, style = MaterialTheme.typography.labelSmall)
                    }
                    if (active) {
                        Text("Đang dùng", color = accentColor, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 6.dp))
                    } else {
                        TextButton({ OfflineSttStorage.selectModel(ctx, model.id, model.name) }) {
                            Text("Chọn", color = accentColor)
                        }
                    }
                    TextButton({
                        OfflineSttStorage.deleteModel(ctx, model.id)
                        installed = OfflineSttStorage.listInstalled(ctx)
                    }) {
                        Text("Xóa", color = Color(0xFFFF8A7A))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Gói model nghe offline (kèm Silero VAD)", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Gói model nghe offline",
                body = "Chạy bằng Sherpa-ONNX (Apache 2.0) có sẵn trong app. Lần tải đầu sẽ tự tải kèm file Silero VAD (~0.6 MB). Bản Whisper chỉ giữ file int8 sau giải nén để tiết kiệm bộ nhớ.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(4.dp))
        OfflineSttCatalog.presets.forEach { preset ->
            val matched = installed.firstOrNull { it.id == preset.id }
            val active = matched != null && settings.activeSttModelId == matched.id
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
                            buildString {
                                if (matched != null) {
                                    append("Đã cài · ${ModelStorage.formatSize(matched.sizeBytes)}")
                                } else {
                                    append("Tải ~${preset.approxSizeMb} MB · lưu ~${preset.approxDiskMb} MB")
                                }
                            },
                            color = if (active) accentColor else mutedColor,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    when {
                        active -> Text("Đang dùng", color = accentColor, style = MaterialTheme.typography.labelMedium)
                        matched != null -> TextButton({
                            OfflineSttStorage.selectModel(ctx, matched.id, preset.name)
                        }) { Text("Dùng", color = accentColor) }
                        else -> TextButton(
                            enabled = transfer !is TransferState.Working,
                            onClick = { OfflineSttStorage.downloadPreset(ctx, preset) },
                        ) {
                            Text(
                                "Tải",
                                color = if (transfer is TransferState.Working) mutedColor else accentColor,
                            )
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

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    accentColor: Color,
    textColor: Color,
    mutedColor: Color,
    infoTitle: String,
    infoBody: String,
    onShowInfo: (String, String) -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = textColor, modifier = Modifier.weight(1f, fill = false))
            InfoBadge(
                title = infoTitle,
                body = infoBody,
                tint = mutedColor,
                onShow = onShowInfo,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedTrackColor = accentColor, checkedThumbColor = Color(0xFF0F2A2A)),
        )
    }
}
