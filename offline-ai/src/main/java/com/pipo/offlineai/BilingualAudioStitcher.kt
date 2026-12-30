package com.pipo.offlineai

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class RawSpeechSegment(
    val pcm16: ShortArray,
    val sampleRate: Int,
    val playbackShift: Float,
    val isEnglish: Boolean,
)

/**
 * Resamples, trims excessive TTS padding, balances loudness (RMS), and concatenates mixed
 * Vietnamese + English speech segments into one seamless 24 kHz mono PCM stream.
 */
object BilingualAudioStitcher {
    const val OUTPUT_SAMPLE_RATE = 24_000

    fun trimSilence(
        pcm: ShortArray,
        sampleRate: Int,
        keepHeadMs: Int,
        keepTailMs: Int,
        threshold: Int = 260,
    ): ShortArray {
        if (pcm.isEmpty() || sampleRate <= 0) return pcm
        val safeThresh = threshold.coerceAtLeast(1)
        var first = -1
        for (i in pcm.indices) {
            if (abs(pcm[i].toInt()) >= safeThresh) {
                first = i
                break
            }
        }
        if (first < 0) return ShortArray(0)
        var last = first
        for (i in pcm.lastIndex downTo first) {
            if (abs(pcm[i].toInt()) >= safeThresh) {
                last = i
                break
            }
        }
        val headMargin = (sampleRate.toLong() * keepHeadMs.coerceAtLeast(0) / 1000L).toInt()
        val tailMargin = (sampleRate.toLong() * keepTailMs.coerceAtLeast(0) / 1000L).toInt()
        val start = (first - headMargin).coerceAtLeast(0)
        val end = (last + 1 + tailMargin).coerceAtMost(pcm.size)
        return if (start == 0 && end == pcm.size) pcm else pcm.copyOfRange(start, end)
    }

    fun resampleLinear(pcm: ShortArray, srcRate: Int, dstRate: Int): ShortArray {
        if (pcm.isEmpty() || srcRate <= 0 || dstRate <= 0) return ShortArray(0)
        if (srcRate == dstRate) return pcm
        val outLen = ((pcm.size.toLong() * dstRate.toLong()) / srcRate.toLong()).toInt().coerceAtLeast(1)
        if (pcm.size == 1) return ShortArray(outLen) { pcm[0] }
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        return ShortArray(outLen) { i ->
            val srcPos = i * ratio
            val idx = srcPos.toInt().coerceIn(0, pcm.lastIndex)
            val nextIdx = (idx + 1).coerceIn(0, pcm.lastIndex)
            val frac = (srcPos - idx).toFloat()
            val s0 = pcm[idx].toFloat()
            val s1 = pcm[nextIdx].toFloat()
            (s0 + (s1 - s0) * frac)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    /** Computes active-sample RMS normalized to [0, 1], ignoring near-silent pauses. */
    fun computePcmRms(pcm: ShortArray): Float {
        if (pcm.isEmpty()) return 0f
        var sumSq = 0.0
        var active = 0
        for (s in pcm) {
            val v = s / 32768.0
            if (abs(s.toInt()) >= 120) {
                sumSq += v * v
                active++
            }
        }
        val denom = if (active >= 32) active else pcm.size
        if (active < 32) {
            sumSq = 0.0
            for (s in pcm) {
                val v = s / 32768.0
                sumSq += v * v
            }
        }
        return sqrt(sumSq / denom).toFloat().coerceIn(0f, 1f)
    }

    /** Scales PCM loudness toward [targetRms] with bounded gain and soft saturation clamping. */
    fun scaleToTargetRms(
        pcm: ShortArray,
        targetRms: Float,
        minGain: Float = 0.55f,
        maxGain: Float = 1.85f,
    ): ShortArray {
        if (pcm.isEmpty() || targetRms <= 0f) return pcm
        val currentRms = computePcmRms(pcm)
        if (currentRms < 0.005f) return pcm
        val gain = (targetRms / currentRms).coerceIn(minGain, maxGain)
        if (abs(gain - 1f) < 0.04f) return pcm
        return ShortArray(pcm.size) { i ->
            val scaled = pcm[i] * gain
            val clamped = when {
                scaled > 30_000f -> 30_000f + (scaled - 30_000f) * 0.15f
                scaled < -30_000f -> -30_000f + (scaled + 30_000f) * 0.15f
                else -> scaled
            }
            clamped.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    fun applyEdgeFades(
        pcm: ShortArray,
        sampleRate: Int,
        fadeInMs: Int = 8,
        fadeOutMs: Int = 18,
    ): ShortArray {
        if (pcm.isEmpty() || sampleRate <= 0) return pcm
        val out = pcm.copyOf()
        val fadeInSamples = min(out.size / 2, (sampleRate.toLong() * fadeInMs.coerceAtLeast(0) / 1000L).toInt())
        val fadeOutSamples = min(out.size / 2, (sampleRate.toLong() * fadeOutMs.coerceAtLeast(0) / 1000L).toInt())
        for (i in 0 until fadeInSamples) {
            val g = i.toFloat() / fadeInSamples
            out[i] = (out[i] * g).roundToInt().toShort()
        }
        for (i in 0 until fadeOutSamples) {
            val idx = out.size - fadeOutSamples + i
            val progress = if (fadeOutSamples > 1) i.toDouble() / (fadeOutSamples - 1) else 1.0
            val g = (0.5 * (1.0 + cos(PI * progress))).toFloat()
            out[idx] = (out[idx] * g).roundToInt().toShort()
        }
        return out
    }

    fun stitch(
        segments: List<RawSpeechSegment>,
        gapMs: Int = 45,
        finalTailSilenceMs: Int = 120,
    ): SynthesizedSpeech {
        if (segments.isEmpty()) return SynthesizedSpeech(ShortArray(0), OUTPUT_SAMPLE_RATE)

        val prepared = mutableListOf<Pair<Boolean, ShortArray>>()
        val lastIdx = segments.lastIndex
        for ((idx, seg) in segments.withIndex()) {
            if (seg.pcm16.isEmpty() || seg.sampleRate <= 0) continue
            val effectiveRate = (seg.sampleRate * seg.playbackShift.coerceIn(0.6f, 1.8f))
                .roundToInt()
                .coerceAtLeast(8_000)
            val resampled = resampleLinear(seg.pcm16, effectiveRate, OUTPUT_SAMPLE_RATE)
            val keepHead = if (idx == 0) 25 else 15
            val keepTail = if (idx == lastIdx) 55 else 20
            val trimmed = trimSilence(resampled, OUTPUT_SAMPLE_RATE, keepHeadMs = keepHead, keepTailMs = keepTail)
            if (trimmed.isNotEmpty()) {
                prepared.add(seg.isEnglish to trimmed)
            }
        }
        if (prepared.isEmpty()) return SynthesizedSpeech(ShortArray(0), OUTPUT_SAMPLE_RATE)

        val viRmsValues = prepared.filter { !it.first }.map { computePcmRms(it.second) }.filter { it >= 0.01f }
        val refRms = if (viRmsValues.isNotEmpty()) {
            viRmsValues.average().toFloat().coerceIn(0.06f, 0.24f)
        } else {
            null
        }

        val normalized = prepared.map { (isEn, pcm) ->
            val leveled = if (isEn && refRms != null) scaleToTargetRms(pcm, refRms) else pcm
            applyEdgeFades(leveled, OUTPUT_SAMPLE_RATE)
        }

        val gapSamples = (OUTPUT_SAMPLE_RATE.toLong() * gapMs.coerceAtLeast(0) / 1000L).toInt()
        val tailSamples = (OUTPUT_SAMPLE_RATE.toLong() * finalTailSilenceMs.coerceAtLeast(0) / 1000L).toInt()
        val totalLen = normalized.sumOf { it.size } +
            gapSamples * (normalized.size - 1).coerceAtLeast(0) +
            tailSamples
        val merged = ShortArray(totalLen)
        var offset = 0
        for ((idx, pcm) in normalized.withIndex()) {
            System.arraycopy(pcm, 0, merged, offset, pcm.size)
            offset += pcm.size
            if (idx < normalized.lastIndex) {
                offset += gapSamples
            }
        }
        return SynthesizedSpeech(pcm16 = merged, sampleRate = OUTPUT_SAMPLE_RATE)
    }
}
