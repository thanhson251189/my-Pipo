package com.pipo.robot.ai.offline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pipo.offlineai.OfflineAiPrefs
import com.pipo.offlineai.TwoWayVoicePhase
import com.pipo.robot.ui.common.Glyph
import com.pipo.robot.ui.common.RoundButton
import com.pipo.robot.ui.home.HomeViewModel
import com.pipo.robot.ui.theme.PipoPalette
import kotlin.math.abs
import kotlin.math.sin

/**
 * Kid-friendly bottom bar shown during a continuous two-way voice conversation.
 */
@Composable
fun TwoWayVoiceBar(
    vm: HomeViewModel,
    onInterrupt: () -> Unit,
    onStop: () -> Unit,
    onCycleMicLang: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val settings by remember(ctx) { OfflineAiPrefs.observe(ctx) }.collectAsState()
    val offlinePhase by OfflineVoiceHook.twoWayPhase.collectAsState()
    val offlineActive by OfflineVoiceHook.usingOfflineStt.collectAsState()
    val offlineLevel by OfflineVoiceHook.twoWayMicLevel.collectAsState()

    val effectivePhase = if (offlineActive) {
        offlinePhase
    } else {
        when {
            vm.listening -> if (vm.heard.isNotBlank()) TwoWayVoicePhase.HEARING else TwoWayVoicePhase.LISTENING
            else -> TwoWayVoicePhase.SPEAKING
        }
    }
    val level = if (offlineActive) offlineLevel else vm.micLevel

    val isVietnamese = OfflineVoiceHook.shouldSpeakVietnamesePrompt(settings)
    val dotColor = when (effectivePhase) {
        TwoWayVoicePhase.LISTENING, TwoWayVoicePhase.HEARING -> PipoPalette.mint
        TwoWayVoicePhase.TRANSCRIBING, TwoWayVoicePhase.THINKING -> Color(0xFFFFC97A)
        TwoWayVoicePhase.SPEAKING -> Color(0xFF7CC4FF)
        TwoWayVoicePhase.IDLE -> PipoPalette.muted
    }
    val statusText = when {
        !offlineActive && vm.heard.isNotBlank() -> vm.heard
        isVietnamese -> when (effectivePhase) {
            TwoWayVoicePhase.LISTENING -> "Đang nghe bé nói…"
            TwoWayVoicePhase.HEARING -> "Nghe rõ lắm nè…"
            TwoWayVoicePhase.TRANSCRIBING -> "Đang nghe hiểu…"
            TwoWayVoicePhase.THINKING -> "Pipo đang nghĩ…"
            TwoWayVoicePhase.SPEAKING -> "Pipo đang nói…"
            TwoWayVoicePhase.IDLE -> "Sẵn sàng nghe…"
        }
        else -> when (effectivePhase) {
            TwoWayVoicePhase.LISTENING -> "Pipo is listening…"
            TwoWayVoicePhase.HEARING -> "I hear you…"
            TwoWayVoicePhase.TRANSCRIBING -> "Understanding…"
            TwoWayVoicePhase.THINKING -> "Pipo is thinking…"
            TwoWayVoicePhase.SPEAKING -> "Pipo is speaking…"
            TwoWayVoicePhase.IDLE -> "Ready to listen…"
        }
    }
    val modeHint = when {
        offlineActive && settings.bargeInEnabled ->
            if (isVietnamese) "Offline · nói to để ngắt lời" else "Offline · speak to interrupt"
        offlineActive ->
            if (isVietnamese) "Offline · chạm để ngắt lời" else "Offline · tap to interrupt"
        else ->
            if (isVietnamese) "Mic hệ thống" else "System mic"
    }
    val canInterrupt = effectivePhase == TwoWayVoicePhase.SPEAKING || effectivePhase == TwoWayVoicePhase.THINKING

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(PipoPalette.card)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.width(8.dp))
        Canvas(Modifier.width(34.dp).height(22.dp)) {
            @Suppress("UNUSED_VARIABLE") val tick = vm.frame
            val barLevel = if (effectivePhase == TwoWayVoicePhase.LISTENING || effectivePhase == TwoWayVoicePhase.HEARING) level else 0.25f
            for (i in 0 until 5) {
                val h = size.height * (0.2f + 0.8f * barLevel * (0.45f + 0.55f * abs(sin(vm.clock * 8f + i))))
                drawRoundRect(
                    color = dotColor,
                    topLeft = Offset(i * size.width / 5f + 1.5f, (size.height - h) / 2f),
                    size = Size(size.width / 5f - 3f, h),
                    cornerRadius = CornerRadius(4f, 4f),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                statusText,
                color = PipoPalette.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                modeHint,
                color = PipoPalette.muted,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
        if (canInterrupt) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(PipoPalette.mint)
                    .clickable(onClick = onInterrupt)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (isVietnamese) "Ngắt lời" else "Interrupt",
                    color = Color(0xFF0F2A2A),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(PipoPalette.cardHi)
                .clickable(onClick = onCycleMicLang)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                settings.voiceInputLanguage.shortLabel,
                color = PipoPalette.mint,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(6.dp))
        RoundButton(
            g = Glyph.STOP,
            onClick = onStop,
            size = 44.dp,
            bg = PipoPalette.cardHi,
            description = "Stop two-way voice",
        )
    }
}
