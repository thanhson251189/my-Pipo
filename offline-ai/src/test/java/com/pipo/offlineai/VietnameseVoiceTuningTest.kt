package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

class VietnameseVoiceTuningTest {
    @Test
    fun androidFemaleCuteRobotStaysClearAndNotShrill() {
        val d = VietnameseVoiceTuning.tuneAndroidVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.95f,
            moodRate = 1.22f,
            volume = 1f,
            isMaleVoice = false,
        )
        assertTrue("shift too high: ${d.playbackShift}", d.playbackShift in 1.10f..1.18f)
        assertTrue("pitch too high: ${d.pitch}", d.pitch in 0.98f..1.18f)
        assertTrue("rate out of range: ${d.rate}", d.rate in 0.68f..1.12f)
    }

    @Test
    fun androidMaleCuteRobotShiftsHigherThanFemale() {
        val female = VietnameseVoiceTuning.tuneAndroidVietnamese(
            VietnameseVoiceStyle.CUTE_ROBOT, 1.7f, 1.02f, 1f, isMaleVoice = false,
        )
        val male = VietnameseVoiceTuning.tuneAndroidVietnamese(
            VietnameseVoiceStyle.CUTE_ROBOT, 1.7f, 1.02f, 1f, isMaleVoice = true,
        )
        assertTrue(male.playbackShift > female.playbackShift)
        assertTrue(male.pitch > female.pitch)
    }

    @Test
    fun androidPlayfulBoyDiffersFromNaturalAndClampsExtremes() {
        val boy = VietnameseVoiceTuning.tuneAndroidVietnamese(
            VietnameseVoiceStyle.PLAYFUL_BOY, 9.0f, 3.0f, 2.0f, isMaleVoice = false,
        )
        assertEquals(1.23f, boy.playbackShift, 0.001f)
        assertEquals(1.05f, boy.pitch, 0.001f)
        assertEquals(1.12f, boy.rate, 0.001f)
        assertEquals(1.0f, boy.volume, 0.001f)

        val natural = VietnameseVoiceTuning.tuneAndroidVietnamese(
            VietnameseVoiceStyle.NATURAL, 0.1f, 0.2f, -1f, isMaleVoice = false,
        )
        assertEquals(1.0f, natural.playbackShift, 0.001f)
        assertEquals(0.94f, natural.pitch, 0.001f)
        assertEquals(0.82f, natural.rate, 0.001f)
        assertEquals(0.0f, natural.volume, 0.001f)
    }

    @Test
    fun neuralTuningProducesExpectedShiftPerStyle() {
        val cute = VietnameseVoiceTuning.tuneNeuralVietnamese(VietnameseVoiceStyle.CUTE_ROBOT, 1.65f, 1.0f, 1f)
        val boy = VietnameseVoiceTuning.tuneNeuralVietnamese(VietnameseVoiceStyle.PLAYFUL_BOY, 1.65f, 1.0f, 1f)
        val natural = VietnameseVoiceTuning.tuneNeuralVietnamese(VietnameseVoiceStyle.NATURAL, 1.65f, 1.0f, 1f)
        val maleCute = VietnameseVoiceTuning.tuneNeuralVietnamese(
            VietnameseVoiceStyle.CUTE_ROBOT, 1.65f, 1.0f, 1f, isMaleVoice = true,
        )
        val maleBoy = VietnameseVoiceTuning.tuneNeuralVietnamese(
            VietnameseVoiceStyle.PLAYFUL_BOY, 1.65f, 1.0f, 1f, isMaleVoice = true,
        )

        assertEquals(1.16f, cute.playbackShift, 0.001f)
        assertEquals(1.22f, boy.playbackShift, 0.001f)
        assertEquals(1.0f, natural.playbackShift, 0.001f)
        assertTrue(boy.playbackShift > cute.playbackShift)
        assertTrue(maleCute.playbackShift > cute.playbackShift)
        assertTrue(maleBoy.playbackShift > maleCute.playbackShift)
    }

    @Test
    fun normalizeVietnameseForTtsCleansMarkupAndUnits() {
        val decomposed = Normalizer.normalize("Hôm nay *trời* 30°C... giảm 20% ({N})", Normalizer.Form.NFD)
        val out = VietnameseVoiceTuning.normalizeVietnameseForTts(decomposed)
        assertEquals(Normalizer.normalize("Hôm nay trời 30 độ xê, giảm 20 phần trăm", Normalizer.Form.NFC), out)
    }

    @Test
    fun floatToPcm16ClampsAndFadesEdges() {
        val samples = FloatArray(400) { if (it % 2 == 0) 1.5f else -1.5f }
        val pcm = VietnameseVoiceTuning.floatToPcm16(samples, sampleRate = 22_050)
        assertEquals(400, pcm.size)
        assertEquals(0, pcm.first().toInt())
        assertEquals(0, pcm.last().toInt())
        assertEquals(Short.MAX_VALUE.toInt(), pcm[200].toInt())
        assertEquals(-Short.MAX_VALUE.toInt(), pcm[201].toInt())

        val withNaN = VietnameseVoiceTuning.floatToPcm16(floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY), 0)
        assertEquals(0, withNaN[0].toInt())
        assertEquals(0, withNaN[1].toInt())
    }

    @Test
    fun maleVoiceNameDetectionIgnoresFemale() {
        assertTrue(VietnameseVoiceTuning.isMaleVietnameseVoiceName("vi-vn-x-vnb-local"))
        assertTrue(VietnameseVoiceTuning.isMaleVietnameseVoiceName("vi-vn-male-network"))
        assertTrue(VietnameseVoiceTuning.isMaleVietnameseVoiceName("Minh Hoang"))
        assertFalse(VietnameseVoiceTuning.isMaleVietnameseVoiceName("vi-vn-x-vie-female-local"))
        assertFalse(VietnameseVoiceTuning.isMaleVietnameseVoiceName("vi-vn-x-gft-network"))
    }

    @Test
    fun watchdogScalesWithReplyLengthAndCapsSafely() {
        val shortMs = VietnameseVoiceTuning.watchdogMsFor(textLength = 25, paceMs = 2_000L)
        val mediumMs = VietnameseVoiceTuning.watchdogMsFor(textLength = 200, paceMs = 6_000L)
        val hugeMs = VietnameseVoiceTuning.watchdogMsFor(textLength = 2_000, paceMs = 6_000L)
        assertTrue("Expected short watchdog >= 22000, got $shortMs", shortMs >= 22_000L)
        assertTrue("Expected medium watchdog >= 40000, got $mediumMs", mediumMs >= 40_000L)
        assertTrue("Expected capped watchdog <= 77000, got $hugeMs", hugeMs <= 77_000L)
    }
}
