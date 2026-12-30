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
        assertEquals(1.06f, boy.rate, 0.001f)
        assertEquals(1.0f, boy.volume, 0.001f)

        val natural = VietnameseVoiceTuning.tuneAndroidVietnamese(
            VietnameseVoiceStyle.NATURAL, 0.1f, 0.2f, -1f, isMaleVoice = false,
        )
        assertEquals(1.0f, natural.playbackShift, 0.001f)
        assertEquals(0.94f, natural.pitch, 0.001f)
        assertEquals(0.76f, natural.rate, 0.001f)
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

        assertEquals(1.14f, cute.playbackShift, 0.001f)
        assertEquals(1.20f, boy.playbackShift, 0.001f)
        assertEquals(1.0f, natural.playbackShift, 0.001f)
        assertTrue(boy.playbackShift > cute.playbackShift)
        assertTrue(maleCute.playbackShift > cute.playbackShift)
        assertTrue(maleBoy.playbackShift > maleCute.playbackShift)

        val effectiveRate = cute.synthesisSpeed * cute.playbackShift
        assertTrue("Expected calm effective rate 0.78..0.92, got $effectiveRate", effectiveRate in 0.78f..0.92f)

        val slow = VietnameseVoiceTuning.tuneNeuralVietnamese(
            VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, paceMultiplier = VietnameseSpeechPace.SLOW.multiplier,
        )
        val normal = VietnameseVoiceTuning.tuneNeuralVietnamese(
            VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, paceMultiplier = VietnameseSpeechPace.NORMAL.multiplier,
        )
        val brisk = VietnameseVoiceTuning.tuneNeuralVietnamese(
            VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, paceMultiplier = VietnameseSpeechPace.BRISK.multiplier,
        )
        assertTrue(slow.synthesisSpeed < normal.synthesisSpeed)
        assertTrue(normal.synthesisSpeed < brisk.synthesisSpeed)
    }

    @Test
    fun normalizeVietnameseForTtsCleansMarkupAndUnits() {
        val decomposed = Normalizer.normalize("Hôm nay *trời* 30°C... giảm 20% ({N})", Normalizer.Form.NFD)
        val out = VietnameseVoiceTuning.normalizeVietnameseForTts(decomposed)
        assertEquals(Normalizer.normalize("Hôm nay trời 30 độ xê, giảm 20 phần trăm.", Normalizer.Form.NFC), out)
        assertEquals("Bạn khỏe không?", VietnameseVoiceTuning.normalizeVietnameseForTts("Bạn khỏe không?"))
        assertEquals("Tuyệt vời!", VietnameseVoiceTuning.normalizeVietnameseForTts("Tuyệt vời!"))
    }

    @Test
    fun floatToPcm16ClampsAndFadesEdges() {
        val samples = FloatArray(4000) { if (it % 2 == 0) 1.5f else -1.5f }
        val sr = 22_050
        val tailSilence = (sr * 0.140f).toInt()
        val pcm = VietnameseVoiceTuning.floatToPcm16(samples, sampleRate = sr)
        assertEquals(4000 + tailSilence, pcm.size)
        assertEquals(0, pcm.first().toInt())
        assertEquals(0, pcm.last().toInt())
        assertEquals(Short.MAX_VALUE.toInt(), pcm[1500].toInt())
        assertEquals(-Short.MAX_VALUE.toInt(), pcm[1501].toInt())
        // Trailing silence zone should stay at zero for a smooth ending.
        assertEquals(0, pcm[4000].toInt())
        assertEquals(0, pcm[pcm.size - 1].toInt())

        val withNaN = VietnameseVoiceTuning.floatToPcm16(floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY), 0)
        assertEquals(0, withNaN[0].toInt())
        assertEquals(0, withNaN[1].toInt())
    }

    @Test
    fun floatToPcm16ChunkFadesEdgesWithoutTailSilence() {
        val samples = FloatArray(3000) { if (it % 2 == 0) 0.9f else -0.9f }
        val chunk = VietnameseVoiceTuning.floatToPcm16Chunk(samples, sampleRate = 22_050)
        assertEquals(3000, chunk.size)
        assertEquals(0, chunk.first().toInt())
        assertEquals(0, chunk.last().toInt())
        assertTrue(kotlin.math.abs(chunk[1500].toInt()) > 20_000)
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

    @Test
    fun normalizeWithoutTerminalPunctuationAvoidsMidSentenceDrop() {
        assertEquals(
            "Quả cam trong tiếng Anh là",
            VietnameseVoiceTuning.normalizeVietnameseForTts("Quả cam trong tiếng Anh là", appendTerminalPunctuation = false),
        )
        assertEquals(
            "Quả cam trong tiếng Anh là.",
            VietnameseVoiceTuning.normalizeVietnameseForTts("Quả cam trong tiếng Anh là", appendTerminalPunctuation = true),
        )
    }

    @Test
    fun bilingualEnglishTuningMatchesVietnameseVoiceStyleAndGender() {
        val femaleCute = VietnameseVoiceTuning.tuneBilingualEnglish(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = false,
        )
        assertTrue("Expected female shift < 1.18, got ${femaleCute.playbackShift}", femaleCute.playbackShift < 1.18f)
        assertTrue("Expected female pitch < 1.18, got ${femaleCute.pitch}", femaleCute.pitch < 1.18f)

        val maleCute = VietnameseVoiceTuning.tuneBilingualEnglish(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = true,
        )
        assertTrue(maleCute.playbackShift > femaleCute.playbackShift)
        assertTrue(maleCute.pitch > femaleCute.pitch)

        val natural = VietnameseVoiceTuning.tuneBilingualEnglish(
            style = VietnameseVoiceStyle.NATURAL,
            moodPitch = 1.75f,
            moodRate = 1.05f,
            volume = 1f,
            isMaleVoice = false,
        )
        assertEquals(1.0f, natural.playbackShift, 0.001f)

        assertTrue(VietnameseVoiceTuning.isMaleEnglishVoiceName("en-us-x-iom-local"))
        assertTrue(VietnameseVoiceTuning.isMaleEnglishVoiceName("en-us-male-network"))
        assertFalse(VietnameseVoiceTuning.isMaleEnglishVoiceName("en-us-x-sfg-female-local"))
    }

    @Test
    fun snapSpeechRateClampsAndRoundsToTenthSteps() {
        assertEquals(0.5f, snapSpeechRate(0.1f), 0.001f)
        assertEquals(0.5f, snapSpeechRate(0.5f), 0.001f)
        assertEquals(1.2f, snapSpeechRate(1.24f), 0.001f)
        assertEquals(1.3f, snapSpeechRate(1.26f), 0.001f)
        assertEquals(3.0f, snapSpeechRate(2.99f), 0.001f)
        assertEquals(3.0f, snapSpeechRate(4.5f), 0.001f)
    }

    @Test
    fun speechRateRangeZeroPointFiveToThreeScalesMonotonicallyAndExtendsWatchdog() {
        val rates = listOf(0.5f, 1.0f, 2.0f, 3.0f)
        val neuralSpeeds = rates.map {
            VietnameseVoiceTuning.tuneNeuralVietnamese(VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, paceMultiplier = it).synthesisSpeed
        }
        val androidRates = rates.map {
            VietnameseVoiceTuning.tuneAndroidVietnamese(VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, isMaleVoice = false, paceMultiplier = it).rate
        }
        val bilingualEnRates = rates.map {
            VietnameseVoiceTuning.tuneBilingualEnglish(VietnameseVoiceStyle.CUTE_ROBOT, 1.75f, 1.05f, 1f, isMaleVoice = false, paceMultiplier = it).rate
        }
        for (i in 0 until rates.lastIndex) {
            assertTrue("Expected neural speed increase: $neuralSpeeds", neuralSpeeds[i] < neuralSpeeds[i + 1])
            assertTrue("Expected android rate increase: $androidRates", androidRates[i] < androidRates[i + 1])
            assertTrue("Expected bilingual EN rate increase: $bilingualEnRates", bilingualEnRates[i] < bilingualEnRates[i + 1])
        }
        val wdSlow = VietnameseVoiceTuning.watchdogMsFor(textLength = 60, paceMs = 4_000L, speechRate = 0.5f)
        val wdNormal = VietnameseVoiceTuning.watchdogMsFor(textLength = 60, paceMs = 4_000L, speechRate = 1.0f)
        assertTrue("Expected slow watchdog ($wdSlow) > normal ($wdNormal)", wdSlow > wdNormal)
    }
}
