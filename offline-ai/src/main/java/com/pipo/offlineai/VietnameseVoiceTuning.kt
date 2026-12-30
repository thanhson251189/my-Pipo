package com.pipo.offlineai

import java.text.Normalizer
import kotlin.math.min
import kotlin.math.roundToInt

data class AndroidViDelivery(
    val pitch: Float,
    val rate: Float,
    val playbackShift: Float,
    val volume: Float,
)

data class NeuralViDelivery(
    val synthesisSpeed: Float,
    val playbackShift: Float,
    val volume: Float,
)

/**
 * Pure voice-shaping parameters for Vietnamese TTS.
 *
 * Upstream ToddlerVoice is tuned for an adult male English voice (~120 Hz). Android and Piper
 * Vietnamese voices are usually female (~200-230 Hz), so applying the same shift sounds shrill
 * and blurs Vietnamese tones.
 */
object VietnameseVoiceTuning {
    private val maleViTokenRegex = Regex(
        "(?<!fe)male|-vnb-|-vnd-|\\b(nam|minh|hoang|tuan|hung|dung)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val whitespaceRegex = Regex("\\s+")

    fun tuneAndroidVietnamese(
        style: VietnameseVoiceStyle,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        isMaleVoice: Boolean,
    ): AndroidViDelivery {
        val moodDelta = ((moodPitch - 1.65f) / 0.45f).coerceIn(-1f, 1f)
        val safeVolume = volume.coerceIn(0f, 1f)
        return when (style) {
            VietnameseVoiceStyle.CUTE_ROBOT -> if (isMaleVoice) {
                val shift = (1.28f + moodDelta * 0.04f).coerceIn(1.22f, 1.34f)
                val pitch = (1.28f + moodDelta * 0.12f).coerceIn(1.14f, 1.44f)
                val rate = (moodRate * 0.96f / shift).coerceIn(0.62f, 1.08f)
                AndroidViDelivery(pitch = pitch, rate = rate, playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.14f + moodDelta * 0.03f).coerceIn(1.10f, 1.18f)
                val pitch = (1.08f + moodDelta * 0.08f).coerceIn(0.98f, 1.18f)
                val rate = (moodRate * 0.96f / shift).coerceIn(0.68f, 1.12f)
                AndroidViDelivery(pitch = pitch, rate = rate, playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.PLAYFUL_BOY -> if (isMaleVoice) {
                val shift = (1.35f + moodDelta * 0.04f).coerceIn(1.28f, 1.40f)
                val pitch = (1.32f + moodDelta * 0.12f).coerceIn(1.18f, 1.48f)
                val rate = (moodRate * 0.98f / shift).coerceIn(0.62f, 1.06f)
                AndroidViDelivery(pitch = pitch, rate = rate, playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.20f + moodDelta * 0.03f).coerceIn(1.15f, 1.24f)
                val pitch = (0.98f + moodDelta * 0.07f).coerceIn(0.90f, 1.08f)
                val rate = (moodRate * 1.00f / shift).coerceIn(0.68f, 1.12f)
                AndroidViDelivery(pitch = pitch, rate = rate, playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.NATURAL -> {
                val pitch = (1.0f + moodDelta * 0.06f).coerceIn(0.92f, 1.08f)
                val rate = moodRate.coerceIn(0.82f, 1.15f)
                AndroidViDelivery(pitch = pitch, rate = rate, playbackShift = 1.0f, volume = safeVolume)
            }
        }
    }

    fun tuneNeuralVietnamese(
        style: VietnameseVoiceStyle,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        isMaleVoice: Boolean = false,
    ): NeuralViDelivery {
        val moodDelta = ((moodPitch - 1.65f) / 0.45f).coerceIn(-1f, 1f)
        val safeVolume = volume.coerceIn(0f, 1f)
        return when (style) {
            VietnameseVoiceStyle.CUTE_ROBOT -> if (isMaleVoice) {
                val shift = (1.30f + moodDelta * 0.04f).coerceIn(1.24f, 1.36f)
                val speed = (moodRate * 0.96f / shift).coerceIn(0.66f, 1.06f)
                NeuralViDelivery(synthesisSpeed = speed, playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.16f + moodDelta * 0.03f).coerceIn(1.12f, 1.20f)
                val speed = (moodRate * 0.98f / shift).coerceIn(0.72f, 1.10f)
                NeuralViDelivery(synthesisSpeed = speed, playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.PLAYFUL_BOY -> if (isMaleVoice) {
                val shift = (1.36f + moodDelta * 0.04f).coerceIn(1.30f, 1.42f)
                val speed = (moodRate * 0.98f / shift).coerceIn(0.64f, 1.04f)
                NeuralViDelivery(synthesisSpeed = speed, playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.22f + moodDelta * 0.03f).coerceIn(1.18f, 1.26f)
                val speed = (moodRate * 1.00f / shift).coerceIn(0.72f, 1.10f)
                NeuralViDelivery(synthesisSpeed = speed, playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.NATURAL -> {
                val speed = moodRate.coerceIn(0.84f, 1.15f)
                NeuralViDelivery(synthesisSpeed = speed, playbackShift = 1.0f, volume = safeVolume)
            }
        }
    }

    fun normalizeVietnameseForTts(raw: String): String {
        val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
        return nfc
            .replace("*", "")
            .replace("{N}", "")
            .replace("...", ", ")
            .replace("°C", " độ xê")
            .replace("%", " phần trăm")
            .replace("(", "")
            .replace(")", "")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    /** Converts normalized [-1, 1] float audio into 16-bit PCM with a 3 ms edge fade to avoid clicks. */
    fun floatToPcm16(samples: FloatArray, sampleRate: Int): ShortArray {
        if (samples.isEmpty()) return ShortArray(0)
        val fadeSamples = if (sampleRate > 0) min(samples.size / 2, (sampleRate * 0.003f).roundToInt()) else 0
        return ShortArray(samples.size) { idx ->
            var v = samples[idx].let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
            if (fadeSamples > 0) {
                if (idx < fadeSamples) {
                    v *= idx.toFloat() / fadeSamples
                } else if (idx >= samples.size - fadeSamples) {
                    v *= (samples.size - 1 - idx).toFloat() / fadeSamples
                }
            }
            (v * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    fun isMaleVietnameseVoiceName(name: String): Boolean = maleViTokenRegex.containsMatchIn(name)

    /** Scales speech watchdog with text length so long replies are never cut mid-sentence. */
    fun watchdogMsFor(textLength: Int, paceMs: Long): Long {
        val byLength = (textLength.coerceAtLeast(0) * 160L).coerceIn(10_000L, 65_000L)
        return maxOf(paceMs * 2 + 8_000L, byLength + 12_000L)
    }
}
