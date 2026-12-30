package com.pipo.offlineai

import java.text.Normalizer
import kotlin.math.PI
import kotlin.math.cos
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
    private val maleEnTokenRegex = Regex(
        "smtm|-iol-|-iom-|-tpd-|-gbd-|-rjs-|(?<!fe)male",
        RegexOption.IGNORE_CASE,
    )
    private val whitespaceRegex = Regex("\\s+")

    fun tuneAndroidVietnamese(
        style: VietnameseVoiceStyle,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        isMaleVoice: Boolean,
        paceMultiplier: Float = 1.0f,
    ): AndroidViDelivery {
        val moodDelta = ((moodPitch - 1.65f) / 0.45f).coerceIn(-1f, 1f)
        val safeVolume = volume.coerceIn(0f, 1f)
        val safePace = paceMultiplier.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        return when (style) {
            VietnameseVoiceStyle.CUTE_ROBOT -> if (isMaleVoice) {
                val shift = (1.28f + moodDelta * 0.04f).coerceIn(1.22f, 1.34f)
                val pitch = (1.28f + moodDelta * 0.12f).coerceIn(1.14f, 1.44f)
                val baseRate = (moodRate * 0.88f / shift).coerceIn(0.58f, 1.04f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.14f + moodDelta * 0.03f).coerceIn(1.10f, 1.18f)
                val pitch = (1.08f + moodDelta * 0.08f).coerceIn(0.98f, 1.18f)
                val baseRate = (moodRate * 0.88f / shift).coerceIn(0.62f, 1.06f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.PLAYFUL_BOY -> if (isMaleVoice) {
                val shift = (1.35f + moodDelta * 0.04f).coerceIn(1.28f, 1.40f)
                val pitch = (1.32f + moodDelta * 0.12f).coerceIn(1.18f, 1.48f)
                val baseRate = (moodRate * 0.90f / shift).coerceIn(0.58f, 1.04f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.20f + moodDelta * 0.03f).coerceIn(1.15f, 1.24f)
                val pitch = (0.98f + moodDelta * 0.07f).coerceIn(0.90f, 1.08f)
                val baseRate = (moodRate * 0.92f / shift).coerceIn(0.62f, 1.06f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.NATURAL -> {
                val pitch = (1.0f + moodDelta * 0.06f).coerceIn(0.92f, 1.08f)
                val baseRate = (moodRate * 0.94f).coerceIn(0.76f, 1.14f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = 1.0f, volume = safeVolume)
            }
        }
    }

    fun tuneNeuralVietnamese(
        style: VietnameseVoiceStyle,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        isMaleVoice: Boolean = false,
        paceMultiplier: Float = 1.0f,
    ): NeuralViDelivery {
        val moodDelta = ((moodPitch - 1.65f) / 0.45f).coerceIn(-1f, 1f)
        val safeVolume = volume.coerceIn(0f, 1f)
        val safePace = paceMultiplier.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        return when (style) {
            VietnameseVoiceStyle.CUTE_ROBOT -> if (isMaleVoice) {
                val shift = (1.28f + moodDelta * 0.04f).coerceIn(1.22f, 1.34f)
                val baseSpeed = (moodRate * 0.80f / shift).coerceIn(0.52f, 0.94f)
                NeuralViDelivery(synthesisSpeed = (baseSpeed * safePace).coerceIn(0.35f, 3.0f), playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.14f + moodDelta * 0.03f).coerceIn(1.10f, 1.18f)
                val baseSpeed = (moodRate * 0.80f / shift).coerceIn(0.54f, 0.96f)
                NeuralViDelivery(synthesisSpeed = (baseSpeed * safePace).coerceIn(0.35f, 3.0f), playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.PLAYFUL_BOY -> if (isMaleVoice) {
                val shift = (1.35f + moodDelta * 0.04f).coerceIn(1.28f, 1.40f)
                val baseSpeed = (moodRate * 0.84f / shift).coerceIn(0.54f, 0.96f)
                NeuralViDelivery(synthesisSpeed = (baseSpeed * safePace).coerceIn(0.35f, 3.0f), playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.20f + moodDelta * 0.03f).coerceIn(1.15f, 1.24f)
                val baseSpeed = (moodRate * 0.84f / shift).coerceIn(0.56f, 0.98f)
                NeuralViDelivery(synthesisSpeed = (baseSpeed * safePace).coerceIn(0.35f, 3.0f), playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.NATURAL -> {
                val baseSpeed = (moodRate * 0.88f).coerceIn(0.68f, 1.12f)
                NeuralViDelivery(synthesisSpeed = (baseSpeed * safePace).coerceIn(0.35f, 3.0f), playbackShift = 1.0f, volume = safeVolume)
            }
        }
    }

    /**
     * Shapes English Android TTS delivery to blend with the active Vietnamese voice style and
     * speaker gender instead of jumping to upstream ToddlerVoice's shrill 1.45x shift.
     */
    fun tuneBilingualEnglish(
        style: VietnameseVoiceStyle,
        moodPitch: Float,
        moodRate: Float,
        volume: Float,
        isMaleVoice: Boolean,
        paceMultiplier: Float = 1.0f,
    ): AndroidViDelivery {
        val moodDelta = ((moodPitch - 1.65f) / 0.45f).coerceIn(-1f, 1f)
        val safeVolume = volume.coerceIn(0f, 1f)
        val safePace = paceMultiplier.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        return when (style) {
            VietnameseVoiceStyle.CUTE_ROBOT -> if (isMaleVoice) {
                val shift = (1.22f + moodDelta * 0.04f).coerceIn(1.18f, 1.28f)
                val pitch = (1.18f + moodDelta * 0.10f).coerceIn(1.08f, 1.30f)
                val baseRate = (moodRate * 0.88f / shift).coerceIn(0.60f, 1.00f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.10f + moodDelta * 0.03f).coerceIn(1.06f, 1.14f)
                val pitch = (1.06f + moodDelta * 0.06f).coerceIn(0.98f, 1.14f)
                val baseRate = (moodRate * 0.88f / shift).coerceIn(0.64f, 1.04f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.PLAYFUL_BOY -> if (isMaleVoice) {
                val shift = (1.28f + moodDelta * 0.04f).coerceIn(1.22f, 1.34f)
                val pitch = (1.22f + moodDelta * 0.10f).coerceIn(1.12f, 1.34f)
                val baseRate = (moodRate * 0.90f / shift).coerceIn(0.60f, 1.00f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            } else {
                val shift = (1.15f + moodDelta * 0.03f).coerceIn(1.11f, 1.19f)
                val pitch = (0.98f + moodDelta * 0.06f).coerceIn(0.92f, 1.06f)
                val baseRate = (moodRate * 0.90f / shift).coerceIn(0.64f, 1.04f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = shift, volume = safeVolume)
            }
            VietnameseVoiceStyle.NATURAL -> {
                val pitch = (1.0f + moodDelta * 0.05f).coerceIn(0.94f, 1.06f)
                val baseRate = (moodRate * 0.92f).coerceIn(0.74f, 1.10f)
                AndroidViDelivery(pitch = pitch, rate = (baseRate * safePace).coerceIn(0.30f, 3.0f), playbackShift = 1.0f, volume = safeVolume)
            }
        }
    }

    fun normalizeVietnameseForTts(raw: String, appendTerminalPunctuation: Boolean = true): String {
        val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
        val cleaned = nfc
            .replace("*", "")
            .replace("{N}", "")
            .replace("...", ", ")
            .replace("°C", " độ xê")
            .replace("%", " phần trăm")
            .replace("(", "")
            .replace(")", "")
            .replace(whitespaceRegex, " ")
            .trim()
        if (cleaned.isEmpty() || !appendTerminalPunctuation) return cleaned
        // Ensure Piper VITS always sees sentence-ending punctuation for a softer closing cadence.
        val last = cleaned.last()
        return if (last in ".!?…:;") cleaned else "$cleaned."
    }

    /**
     * Converts normalized [-1, 1] float samples into 16-bit PCM with an 8 ms fade-in and smooth
     * cosine fade-out (no trailing silence), suited for streaming sentence chunks.
     */
    fun floatToPcm16Chunk(
        samples: FloatArray,
        sampleRate: Int,
        fadeOutMs: Float = 28f,
    ): ShortArray {
        if (samples.isEmpty()) return ShortArray(0)
        val fadeInSamples = if (sampleRate > 0) min(samples.size / 2, (sampleRate * 0.008f).roundToInt()) else 0
        val fadeOutSamples = if (sampleRate > 0 && samples.size > 2) {
            min(samples.size / 2, (sampleRate * (fadeOutMs / 1000f)).roundToInt())
        } else {
            0
        }
        return ShortArray(samples.size) { idx ->
            var v = samples[idx].let { if (it.isFinite()) it.coerceIn(-1f, 1f) else 0f }
            if (fadeInSamples > 0 && idx < fadeInSamples) {
                v *= idx.toFloat() / fadeInSamples
            }
            if (fadeOutSamples > 0 && idx >= samples.size - fadeOutSamples) {
                val distFromStart = idx - (samples.size - fadeOutSamples)
                val progress = if (fadeOutSamples > 1) distFromStart.toDouble() / (fadeOutSamples - 1) else 1.0
                v *= (0.5 * (1.0 + cos(PI * progress))).toFloat()
            }
            (v * Short.MAX_VALUE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    /**
     * Converts normalized [-1, 1] float audio into 16-bit PCM with an 8 ms fade-in, a gentle
     * 45 ms cosine fade-out, and 140 ms trailing silence so endings settle warmly instead of cutting off.
     */
    fun floatToPcm16(samples: FloatArray, sampleRate: Int): ShortArray {
        if (samples.isEmpty()) return ShortArray(0)
        val body = floatToPcm16Chunk(samples, sampleRate, fadeOutMs = 45f)
        val tailSilenceSamples = if (sampleRate > 0) (sampleRate * 0.140f).roundToInt() else 0
        if (tailSilenceSamples <= 0) return body
        return ShortArray(body.size + tailSilenceSamples) { idx ->
            if (idx < body.size) body[idx] else 0
        }
    }

    fun isMaleVietnameseVoiceName(name: String): Boolean = maleViTokenRegex.containsMatchIn(name)

    fun isMaleEnglishVoiceName(name: String): Boolean = maleEnTokenRegex.containsMatchIn(name)

    /** Scales speech watchdog with text length and slow playback rates so replies are never cut mid-sentence. */
    fun watchdogMsFor(textLength: Int, paceMs: Long, speechRate: Float = 1.0f): Long {
        val safeRate = speechRate.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        val slowFactor = if (safeRate < 1.0f) 1f / safeRate else 1f
        val byLength = (textLength.coerceAtLeast(0) * 160L).coerceIn(10_000L, 65_000L)
        val base = maxOf(paceMs * 2 + 8_000L, byLength + 12_000L)
        return (base * slowFactor).roundToInt().toLong().coerceAtMost(120_000L)
    }
}
