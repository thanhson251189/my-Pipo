package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class BilingualAudioStitcherTest {

    private fun tone(sampleRate: Int, durationMs: Int, amp: Double, freqHz: Double = 440.0): ShortArray {
        val count = (sampleRate * durationMs) / 1000
        return ShortArray(count) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * amp * Short.MAX_VALUE).toInt().toShort()
        }
    }

    @Test
    fun trimSilenceRemovesExcessPaddingAndKeepsMargins() {
        val sr = 24_000
        val headPad = ShortArray(sr * 300 / 1000)
        val body = tone(sr, 200, 0.5)
        val tailPad = ShortArray(sr * 300 / 1000)
        val combined = headPad + body + tailPad

        val trimmed = BilingualAudioStitcher.trimSilence(combined, sr, keepHeadMs = 20, keepTailMs = 30)
        val expected = body.size + (sr * 50 / 1000)
        assertTrue(
            "Expected trimmed size near $expected, got ${trimmed.size}",
            abs(trimmed.size - expected) <= 80,
        )
    }

    @Test
    fun resampleLinearPreservesDurationForPlaybackShift() {
        val baseRate = 22_050
        val shift = 1.14f
        val effectiveRate = (baseRate * shift).toInt()
        val src = tone(baseRate, 1_000, 0.4)
        val dst = BilingualAudioStitcher.resampleLinear(src, effectiveRate, BilingualAudioStitcher.OUTPUT_SAMPLE_RATE)
        val expected = (src.size.toDouble() * BilingualAudioStitcher.OUTPUT_SAMPLE_RATE / effectiveRate).toInt()
        assertTrue("Expected size near $expected, got ${dst.size}", abs(dst.size - expected) <= 4)
    }

    @Test
    fun scaleToTargetRmsBalancesLoudnessWithoutClipping() {
        val medium = tone(24_000, 200, 0.18)
        val loud = tone(24_000, 200, 0.30)
        val targetRms = BilingualAudioStitcher.computePcmRms(loud)
        val leveled = BilingualAudioStitcher.scaleToTargetRms(medium, targetRms)
        val leveledRms = BilingualAudioStitcher.computePcmRms(leveled)
        assertTrue("Expected leveled RMS near $targetRms, got $leveledRms", abs(leveledRms - targetRms) < 0.01f)
        assertTrue(leveled.all { it.toInt() in Short.MIN_VALUE..Short.MAX_VALUE })

        // Extreme quiet input is bounded by maxGain (1.85x) instead of amplifying noise uncontrollably.
        val quiet = tone(24_000, 200, 0.10)
        val quietRms = BilingualAudioStitcher.computePcmRms(quiet)
        val cappedRms = BilingualAudioStitcher.computePcmRms(BilingualAudioStitcher.scaleToTargetRms(quiet, targetRms))
        assertTrue("Expected capped gain <= 1.85x, got ${cappedRms / quietRms}", cappedRms / quietRms <= 1.86f)
    }

    @Test
    fun stitchConcatenatesThreeSegmentsAtUnified24kHzWithTightGaps() {
        val vi1 = RawSpeechSegment(
            pcm16 = ShortArray(4_000) + tone(22_050, 250, 0.25) + ShortArray(4_000),
            sampleRate = 22_050,
            playbackShift = 1.14f,
            isEnglish = false,
        )
        val en = RawSpeechSegment(
            pcm16 = ShortArray(7_200) + tone(24_000, 220, 0.10) + ShortArray(7_200),
            sampleRate = 24_000,
            playbackShift = 1.10f,
            isEnglish = true,
        )
        val vi2 = RawSpeechSegment(
            pcm16 = ShortArray(3_000) + tone(22_050, 200, 0.25) + ShortArray(3_000),
            sampleRate = 22_050,
            playbackShift = 1.14f,
            isEnglish = false,
        )

        val merged = BilingualAudioStitcher.stitch(listOf(vi1, en, vi2), gapMs = 45, finalTailSilenceMs = 120)
        assertEquals(BilingualAudioStitcher.OUTPUT_SAMPLE_RATE, merged.sampleRate)
        val durationMs = merged.pcm16.size * 1000L / merged.sampleRate
        // Effective active speech (~219 + 200 + 175 = 594 ms) + margins (~145 ms) + gaps (90 ms) + final tail (120 ms) ≈ 949 ms
        assertTrue("Expected compact stitched duration 800..1150 ms, got ${durationMs} ms", durationMs in 800L..1150L)
        assertEquals(0, merged.pcm16.first().toInt())
        assertEquals(0, merged.pcm16.last().toInt())
    }
}
