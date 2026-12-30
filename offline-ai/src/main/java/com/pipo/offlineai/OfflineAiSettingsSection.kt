package com.pipo.offlineai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun OfflineAiSettingsSection(
    cardColor: Color = Color(0xFF17202A),
    cardHighlightColor: Color = Color(0xFF22303D),
    accentColor: Color = Color(0xFF8FF5E2),
    textColor: Color = Color(0xFFEDF3F7),
    mutedColor: Color = Color(0xFF93A5B5),
) {
    val ctx = LocalContext.current
    val settings by remember(ctx) { OfflineAiPrefs.observe(ctx) }.collectAsState()
    val transfer by ModelStorage.state.collectAsState()
    val engineStatus by LiteRtLmEngine.status.collectAsState()
    val vocabNotes by remember(ctx) { VocabNotebook.observe(ctx) }.collectAsState()
    var installed by remember(transfer, settings.activeModelPath) { mutableStateOf(ModelStorage.listInstalled(ctx)) }
    var activeCaps by remember { mutableStateOf<ModelCapabilities?>(null) }
    var showVocab by remember { mutableStateOf(false) }
    var infoDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var sessionResetMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings.activeModelPath) {
        val path = settings.activeModelPath
        activeCaps = if (path != null) {
            withContext(Dispatchers.IO) { LiteRtLmEngine.inspectModel(path) }
        } else {
            null
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            ModelStorage.importFromUri(ctx, uri)
            installed = ModelStorage.listInstalled(ctx)
        }
    }

    val statusText = when {
        !settings.enabled -> "Đang tắt — Pipo dùng lời thoại có sẵn (hoặc Online AI nếu bật)."
        settings.activeModelPath == null -> "Chưa chọn model. Hãy tải một model gợi ý hoặc nhập file .litertlm bên dưới."
        engineStatus is EngineStatus.Loading -> "Đang nạp model vào bộ nhớ..."
        engineStatus is EngineStatus.Ready -> "Sẵn sàng trên ${(engineStatus as EngineStatus.Ready).backendLabel}."
        engineStatus is EngineStatus.Error -> (engineStatus as EngineStatus.Error).message
        else -> "Đã chọn: ${settings.activeModelName ?: "model offline"} (sẽ tự nạp khi bạn nhắn tin)."
    }

    Column(Modifier.fillMaxWidth()) {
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
                "Offline AI (LiteRT-LM)",
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
            )
            InfoBadge(
                title = "Offline AI (LiteRT-LM)",
                body = "Chạy mô hình ngôn ngữ AI ngay trên điện thoại, không cần internet và không gửi nội dung chat ra ngoài. Khi chưa cài model hoặc model gặp lỗi, Pipo tự quay về lời thoại có sẵn.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Bật AI offline", color = textColor, modifier = Modifier.weight(1f))
            Switch(
                checked = settings.enabled,
                onCheckedChange = { want ->
                    OfflineAiPrefs.update(ctx) { it.copy(enabled = want) }
                    if (!want) LiteRtLmEngine.unload()
                },
                colors = SwitchDefaults.colors(checkedTrackColor = accentColor, checkedThumbColor = Color(0xFF0F2A2A)),
            )
        }
        Text(statusText, color = mutedColor, style = MaterialTheme.typography.bodyMedium)
        activeCaps?.let { caps ->
            Spacer(Modifier.height(2.dp))
            Text(
                if (caps.supportsVision) "Hỗ trợ: Chat + Xem ảnh offline (Pipo, look!)"
                else "Hỗ trợ: Chat (nạp model có nhãn Xem ảnh để dùng Pipo, look! offline)",
                color = if (caps.supportsVision) accentColor else mutedColor,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({
                LiteRtLmEngine.resetConversation()
                sessionResetMessage = "Đã làm mới bộ nhớ hội thoại tạm."
            }) { Text("Làm mới hội thoại", color = accentColor) }
            InfoBadge(
                title = "Làm mới hội thoại",
                body = "Xóa bộ nhớ ngữ cảnh tạm (KV-cache) để Pipo bắt đầu chủ đề mới mà không phải nạp lại model từ đầu.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        sessionResetMessage?.let { msg ->
            Text(msg, color = mutedColor, style = MaterialTheme.typography.labelSmall)
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Chế độ trò chuyện", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Chế độ trò chuyện",
                body = "Pipo thường giữ tính cách bé robot tinh nghịch. Luyện tiếng Anh biến Pipo thành bạn luyện giao tiếp: sửa nhẹ lỗi câu tiếng Anh của bạn, giải thích từ mới khi bạn hỏi bằng tiếng Việt và gợi câu hỏi ngắn để luyện phản xạ. Nút micro 🎙 cũng tự nhận diện tiếng Anh trong chế độ này. Nên dùng model từ 1.5B trở lên.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        SegmentedChoice(
            options = ChatMode.entries,
            selected = settings.chatMode,
            label = { it.label },
            bgColor = cardHighlightColor,
            accentColor = accentColor,
            textColor = textColor,
            onPick = { mode ->
                OfflineAiPrefs.update(ctx) { it.copy(chatMode = mode) }
                LiteRtLmEngine.resetConversation()
            },
        )

        if (settings.chatMode == ChatMode.ENGLISH_TUTOR) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Trình độ tiếng Anh", color = textColor, fontWeight = FontWeight.Medium)
                InfoBadge(
                    title = "Trình độ tiếng Anh",
                    body = "Tự điều chỉnh: Pipo tự khớp độ khó theo câu bạn nhắn. Cơ bản: dùng từ vựng đơn giản, câu ngắn và giải thích lỗi bằng tiếng Việt dễ hiểu. Trung cấp: câu tự nhiên hơn và gợi ý cách diễn đạt giống người bản xứ.",
                    tint = mutedColor,
                    onShow = { t, b -> infoDialog = t to b },
                )
            }
            Spacer(Modifier.height(6.dp))
            SegmentedChoice(
                options = EnglishLevel.entries,
                selected = settings.englishLevel,
                label = { it.label },
                bgColor = cardHighlightColor,
                accentColor = accentColor,
                textColor = textColor,
                onPick = { level ->
                    OfflineAiPrefs.update(ctx) { it.copy(englishLevel = level) }
                    LiteRtLmEngine.resetConversation()
                },
            )
            val modelLabel = (settings.activeModelName.orEmpty() + " " + settings.activeModelPath.orEmpty())
            if (modelLabel.contains("0.6b", ignoreCase = true)) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Gợi ý: model 0.6B khá nhỏ để sửa ngữ pháp — hãy chọn Qwen 2.5 1.5B trở lên để học tiếng Anh chính xác hơn.",
                    color = mutedColor,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ngôn ngữ trả lời", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Ngôn ngữ trả lời",
                body = "Chế độ Auto (EN / VI) tự nhận ngôn ngữ bạn vừa nhắn để Pipo đáp cùng ngôn ngữ. Khi chọn cố định Tiếng Việt hoặc English, cả câu trả lời lẫn nút micro 🎙 đều tự chuyển theo ngôn ngữ đó.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        SegmentedChoice(
            options = ResponseLanguage.entries,
            selected = settings.language,
            label = { it.label },
            bgColor = cardHighlightColor,
            accentColor = accentColor,
            textColor = textColor,
            onPick = { lang ->
                OfflineAiPrefs.update(ctx) { it.copy(language = lang) }
                LiteRtLmEngine.resetConversation()
            },
        )

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bộ xử lý (GPU / CPU)", color = textColor, fontWeight = FontWeight.Medium)
            InfoBadge(
                title = "Bộ xử lý (GPU / CPU)",
                body = "GPU chạy mượt với model 4-bit nhỏ (≤ 1.1 GB, nhất là ở phòng 2D). Với model lớn hơn trên máy 8 GB RAM, app tự giữ CPU (4 luồng) để tránh bị hệ thống đóng app vì thiếu RAM.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
        Spacer(Modifier.height(6.dp))
        SegmentedChoice(
            options = Accelerator.entries,
            selected = settings.accelerator,
            label = { it.label },
            bgColor = cardHighlightColor,
            accentColor = accentColor,
            textColor = textColor,
            onPick = { accel -> OfflineAiPrefs.update(ctx) { it.copy(accelerator = accel) } },
        )

        when (val t = transfer) {
            is TransferState.Working -> {
                Spacer(Modifier.height(12.dp))
                Text(
                    buildString {
                        append(t.label)
                        t.progressPercent?.let { append(" · $it%") }
                        append(" (${ModelStorage.formatSize(t.bytesDone)}")
                        t.bytesTotal?.let { append(" / ${ModelStorage.formatSize(it)}") }
                        append(")")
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
                TextButton({ ModelStorage.cancelTransfer() }) { Text("Hủy", color = Color(0xFFFF8A7A)) }
            }
            is TransferState.Error -> {
                Spacer(Modifier.height(8.dp))
                Text(t.message, color = Color(0xFFFF8A7A), style = MaterialTheme.typography.bodyMedium)
                TextButton({ ModelStorage.clearError() }) { Text("Ẩn thông báo", color = mutedColor) }
            }
            TransferState.Idle -> Unit
        }

        if (installed.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Model đã cài trên máy", color = textColor, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            installed.forEach { model ->
                val active = settings.activeModelPath == model.path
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
                        TextButton({ ModelStorage.selectModel(ctx, model.path, model.name.removeSuffix(".litertlm")) }) {
                            Text("Chọn", color = accentColor)
                        }
                    }
                    TextButton({
                        ModelStorage.deleteModel(ctx, model.path)
                        installed = ModelStorage.listInstalled(ctx)
                    }) {
                        Text("Xóa", color = Color(0xFFFF8A7A))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Model gợi ý (máy 8 GB RAM)", color = textColor, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        OfflineModelCatalog.presets.forEach { preset ->
            val matched = installed.firstOrNull { it.name.equals(preset.fileName, ignoreCase = true) }
            val active = matched != null && settings.activeModelPath == matched.path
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
                        )
                        Text(
                            buildString {
                                append("~${preset.approxSizeMb} MB")
                                if (preset.supportsVision) append(" · Xem ảnh")
                            },
                            color = if (preset.supportsVision) accentColor else mutedColor,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    when {
                        active -> Text("Đang dùng", color = accentColor, style = MaterialTheme.typography.labelMedium)
                        matched != null -> TextButton({ ModelStorage.selectModel(ctx, matched.path, preset.name) }) {
                            Text("Dùng", color = accentColor)
                        }
                        else -> TextButton(
                            enabled = transfer !is TransferState.Working,
                            onClick = { ModelStorage.downloadPreset(ctx, preset) },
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

        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Sổ tay Luyện tiếng Anh (${vocabNotes.size})",
                color = textColor,
                fontWeight = FontWeight.Medium,
            )
            InfoBadge(
                title = "Sổ tay Luyện tiếng Anh",
                body = "Tự động lưu các câu sửa ngữ pháp và giải thích từ mới khi bạn dùng chế độ Luyện tiếng Anh. Toàn bộ lưu cục bộ trên máy, tối đa 50 mục gần nhất.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
            Spacer(Modifier.weight(1f))
            if (vocabNotes.isNotEmpty()) {
                TextButton({ showVocab = !showVocab }) {
                    Text(if (showVocab) "Thu gọn" else "Xem", color = accentColor)
                }
            }
        }
        if (vocabNotes.isEmpty()) {
            Text(
                "Chưa có ghi chú. Khi bật chế độ Luyện tiếng Anh, các câu Pipo sửa/giải thích sẽ tự lưu tại đây.",
                color = mutedColor,
                style = MaterialTheme.typography.bodySmall,
            )
        } else if (showVocab) {
            Spacer(Modifier.height(4.dp))
            vocabNotes.forEach { note ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardHighlightColor)
                        .padding(12.dp),
                ) {
                    Text("Bạn: ${note.prompt}", color = mutedColor, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(3.dp))
                    Text("Pipo: ${note.reply}", color = textColor, style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton({ VocabNotebook.delete(ctx, note.id) }) {
                            Text("Xóa", color = Color(0xFFFF8A7A))
                        }
                    }
                }
            }
            TextButton({
                VocabNotebook.clear(ctx)
                showVocab = false
            }) { Text("Xóa tất cả ghi chú", color = Color(0xFFFF8A7A)) }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
            TextButton(
                enabled = transfer !is TransferState.Working,
                onClick = { picker.launch(arrayOf("*/*")) },
            ) { Text("Chọn file .litertlm từ máy", color = accentColor) }
            InfoBadge(
                title = "Chọn file .litertlm từ máy",
                body = "Bạn có thể tự tải file model định dạng .litertlm từ huggingface.co/litert-community về bộ nhớ điện thoại rồi chọn tại đây để dùng ngay.",
                tint = mutedColor,
                onShow = { t, b -> infoDialog = t to b },
            )
        }
    }
    VietnameseVoiceSettingsSection(
        cardColor = cardColor,
        cardHighlightColor = cardHighlightColor,
        accentColor = accentColor,
        textColor = textColor,
        mutedColor = mutedColor,
    )
    VoiceConversationSettingsSection(
        cardColor = cardColor,
        cardHighlightColor = cardHighlightColor,
        accentColor = accentColor,
        textColor = textColor,
        mutedColor = mutedColor,
    )
    AppUpdateSettingsSection(
        cardColor = cardColor,
        cardHighlightColor = cardHighlightColor,
        accentColor = accentColor,
        textColor = textColor,
        mutedColor = mutedColor,
    )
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
internal fun InfoBadge(
    title: String,
    body: String,
    tint: Color,
    onShow: (String, String) -> Unit,
) {
    Spacer(Modifier.width(6.dp))
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .clickable { onShow(title, body) }
            .semantics { contentDescription = "Giải thích về $title" },
        contentAlignment = Alignment.Center,
    ) {
        Text("ⓘ", color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    bgColor: Color,
    accentColor: Color,
    textColor: Color,
    onPick: (T) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .padding(4.dp),
    ) {
        options.forEach { option ->
            val chosen = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (chosen) accentColor else Color.Transparent)
                    .clickable { onPick(option) }
                    .padding(horizontal = 8.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    color = if (chosen) Color(0xFF0F2A2A) else textColor,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
