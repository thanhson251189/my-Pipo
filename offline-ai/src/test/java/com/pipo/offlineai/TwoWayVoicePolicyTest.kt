package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoWayVoicePolicyTest {

    @Test
    fun bargeInDetectorRespectsGracePeriodAndAecThresholds() {
        val detector = BargeInDetector(
            graceMs = 400L,
            requiredSpeechFrames = 3,
            rmsThresholdWithAec = 0.08f,
            rmsThresholdNoAec = 0.16f,
        )
        detector.onSpeechStarted(1_000L)

        // During grace period, even loud speech is ignored.
        assertFalse(detector.onFrame(1_100L, vadSpeech = true, rms = 0.3f, hasAec = true))
        assertFalse(detector.onFrame(1_200L, vadSpeech = true, rms = 0.3f, hasAec = true))
        assertFalse(detector.onFrame(1_300L, vadSpeech = true, rms = 0.3f, hasAec = true))

        // Without AEC, 0.10 RMS is below the stricter 0.16 threshold.
        assertFalse(detector.onFrame(1_500L, vadSpeech = true, rms = 0.10f, hasAec = false))
        assertFalse(detector.onFrame(1_532L, vadSpeech = true, rms = 0.10f, hasAec = false))
        assertFalse(detector.onFrame(1_564L, vadSpeech = true, rms = 0.10f, hasAec = false))

        // With AEC, 3 consecutive frames >= 0.08 trigger once.
        assertFalse(detector.onFrame(1_600L, vadSpeech = true, rms = 0.10f, hasAec = true))
        assertFalse(detector.onFrame(1_632L, vadSpeech = true, rms = 0.10f, hasAec = true))
        assertTrue(detector.onFrame(1_664L, vadSpeech = true, rms = 0.10f, hasAec = true))
        assertFalse(detector.onFrame(1_696L, vadSpeech = true, rms = 0.30f, hasAec = true))

        detector.reset()
        detector.onSpeechStarted(2_000L)
        assertFalse(detector.onFrame(2_500L, vadSpeech = true, rms = 0.25f, hasAec = false))
    }

    @Test
    fun silenceNudgeTrackerHandlesKidFriendlyAndStandardModes() {
        val tracker = SilenceNudgeTracker(nudgeAfterMs = 10_000L, maxNudges = 1)
        tracker.onListeningStarted(0L)
        assertEquals(SilenceNudgeTracker.SilenceAction.NONE, tracker.poll(5_000L, kidFriendly = true))
        assertEquals(SilenceNudgeTracker.SilenceAction.GENTLE_NUDGE, tracker.poll(10_000L, kidFriendly = true))
        assertEquals(SilenceNudgeTracker.SilenceAction.IDLE_GOODBYE, tracker.poll(20_000L, kidFriendly = true))

        tracker.onUserSpoke(21_000L)
        assertEquals(SilenceNudgeTracker.SilenceAction.GENTLE_NUDGE, tracker.poll(31_000L, kidFriendly = true))

        val standardTracker = SilenceNudgeTracker(nudgeAfterMs = 10_000L, maxNudges = 1)
        standardTracker.onListeningStarted(0L)
        assertEquals(SilenceNudgeTracker.SilenceAction.IDLE_GOODBYE, standardTracker.poll(10_000L, kidFriendly = false))
    }

    @Test
    fun cleanAsrTranscriptRemovesTagsAndHallucinationsButKeepsKidSpeech() {
        assertEquals("", cleanAsrTranscript("[BLANK_AUDIO]"))
        assertEquals("", cleanAsrTranscript("(music)"))
        assertEquals("", cleanAsrTranscript("Thank you."))
        assertEquals("", cleanAsrTranscript("Thanks for watching!"))
        assertEquals("", cleanAsrTranscript("Hãy đăng ký kênh!"))
        assertEquals("", cleanAsrTranscript("Cảm ơn các bạn đã lắng nghe."))
        assertEquals("", cleanAsrTranscript("  ♪  "))
        assertEquals("chơi đi", cleanAsrTranscript("  [cough] chơi đi  "))
        assertEquals("có", cleanAsrTranscript("có"))
        assertEquals("apple", cleanAsrTranscript("apple"))
        assertEquals("Thank you Pipo!", cleanAsrTranscript("Thank you Pipo!"))
        assertEquals("Hôm nay bé muốn chơi cùng không", cleanAsrTranscript("HÔM NAY BÉ MUỐN CHƠI CÙNG KHÔNG"))
        assertEquals("Có", cleanAsrTranscript("CÓ"))
        assertEquals("OK", cleanAsrTranscript("OK"))
        assertEquals("AI", cleanAsrTranscript("AI"))
        assertEquals("Xin chào Pipo", cleanAsrTranscript("Xin chào Pipo"))
    }

    @Test
    fun prepareSamplesForAsrPadsSilenceAndBoostsQuietSpeechOnly() {
        val sampleRate = 16_000
        val expectedPad = (sampleRate * 200 / 1000) + (sampleRate * 250 / 1000)
        assertEquals(7_200, expectedPad)

        val quiet010 = FloatArray(1_000) { if (it % 2 == 0) 0.10f else -0.10f }
        val prepared010 = prepareSamplesForAsr(quiet010, sampleRate)
        assertEquals(1_000 + expectedPad, prepared010.size)
        assertEquals(0f, prepared010[0], 0.0001f)
        assertEquals(0f, prepared010[prepared010.lastIndex], 0.0001f)
        assertEquals(0.40f, prepared010[3_200], 0.001f)

        val quiet020 = FloatArray(1_000) { 0.20f }
        val prepared020 = prepareSamplesForAsr(quiet020, sampleRate)
        assertEquals(0.70f, prepared020[3_200], 0.001f)

        val noise = FloatArray(1_000) { 0.01f }
        val preparedNoise = prepareSamplesForAsr(noise, sampleRate)
        assertEquals(0.01f, preparedNoise[3_200], 0.0001f)

        val loud = FloatArray(1_000) { 0.60f }
        val preparedLoud = prepareSamplesForAsr(loud, sampleRate)
        assertEquals(0.60f, preparedLoud[3_200], 0.0001f)
    }

    @Test
    fun selectEffectiveSttModelIdRoutesByLanguage() {
        val zipId = "zipformer-vi-30m-int8"
        val baseId = "whisper-base-multilingual"
        val tinyId = "whisper-tiny-multilingual"
        val allThree = setOf(zipId, baseId, tinyId)

        assertEquals(
            zipId,
            SherpaOfflineSttEngine.selectEffectiveSttModelId(
                baseId,
                allThree,
                OfflineAiSettings(voiceInputLanguage = VoiceInputLanguage.VIETNAMESE),
            ),
        )
        assertEquals(
            zipId,
            SherpaOfflineSttEngine.selectEffectiveSttModelId(
                tinyId,
                allThree,
                OfflineAiSettings(voiceInputLanguage = VoiceInputLanguage.AUTO, language = ResponseLanguage.VIETNAMESE),
            ),
        )
        assertEquals(
            tinyId,
            SherpaOfflineSttEngine.selectEffectiveSttModelId(
                tinyId,
                allThree,
                OfflineAiSettings(voiceInputLanguage = VoiceInputLanguage.ENGLISH),
            ),
        )
        assertEquals(
            baseId,
            SherpaOfflineSttEngine.selectEffectiveSttModelId(
                zipId,
                allThree,
                OfflineAiSettings(voiceInputLanguage = VoiceInputLanguage.ENGLISH),
            ),
        )
        assertEquals(
            null,
            SherpaOfflineSttEngine.selectEffectiveSttModelId(
                zipId,
                setOf(zipId),
                OfflineAiSettings(voiceInputLanguage = VoiceInputLanguage.ENGLISH),
            ),
        )
        assertEquals(
            baseId,
            SherpaOfflineSttEngine.selectEffectiveSttModelId(
                baseId,
                setOf(baseId, tinyId),
                OfflineAiSettings(voiceInputLanguage = VoiceInputLanguage.VIETNAMESE),
            ),
        )
    }

    @Test
    fun resolveWhisperLanguageCodeFollowsSettings() {
        assertEquals("", SherpaOfflineSttEngine.resolveWhisperLanguageCode(OfflineAiSettings(chatMode = ChatMode.ENGLISH_TUTOR, language = ResponseLanguage.AUTO, voiceInputLanguage = VoiceInputLanguage.AUTO)))
        assertEquals("en", SherpaOfflineSttEngine.resolveWhisperLanguageCode(OfflineAiSettings(language = ResponseLanguage.ENGLISH)))
        assertEquals("vi", SherpaOfflineSttEngine.resolveWhisperLanguageCode(OfflineAiSettings(language = ResponseLanguage.VIETNAMESE)))
        assertEquals("vi", SherpaOfflineSttEngine.resolveWhisperLanguageCode(OfflineAiSettings(chatMode = ChatMode.ENGLISH_TUTOR, language = ResponseLanguage.ENGLISH, voiceInputLanguage = VoiceInputLanguage.VIETNAMESE)))
        assertEquals("en", SherpaOfflineSttEngine.resolveWhisperLanguageCode(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.VIETNAMESE, voiceInputLanguage = VoiceInputLanguage.ENGLISH)))
        assertEquals("", SherpaOfflineSttEngine.resolveWhisperLanguageCode(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.AUTO)))
    }

    @Test
    fun preferredAudioSourcesFallbackOrder() {
        val withBargeIn = TwoWayVoiceController.preferredAudioSources(bargeInEnabled = true)
        assertEquals(3, withBargeIn.size)
        val withoutBargeIn = TwoWayVoiceController.preferredAudioSources(bargeInEnabled = false)
        assertEquals(2, withoutBargeIn.size)
        assertEquals(withBargeIn[1], withoutBargeIn[0])
        assertEquals(withBargeIn[2], withoutBargeIn[1])
    }

    @Test
    fun syncGuardProtectsBargeInTranscriptAndNudgeFromStaleSync() {
        val guard = TwoWaySyncGuard(holdMs = 800L)

        // Barge-in ignores stale speaking=true until speaking=false arrives or hold expires.
        guard.onBargeIn(nowMs = 1_000L)
        assertEquals(false to false, guard.reconcile(1_050L, incomingSpeaking = true, incomingThinking = false))
        assertEquals(false to false, guard.reconcile(1_100L, incomingSpeaking = false, incomingThinking = false))
        assertEquals(true to false, guard.reconcile(1_120L, incomingSpeaking = true, incomingThinking = false))

        // Transcript holds thinking=true against stale false/false until Main starts thinking/speaking or timeout.
        guard.onTranscript(nowMs = 2_000L)
        assertEquals(false to true, guard.reconcile(2_050L, incomingSpeaking = false, incomingThinking = false))
        assertEquals(false to true, guard.reconcile(2_120L, incomingSpeaking = false, incomingThinking = true))
        assertEquals(false to false, guard.reconcile(2_200L, incomingSpeaking = false, incomingThinking = false))

        // Transcript hold also releases after holdMs even if Main never sets thinking.
        guard.onTranscript(nowMs = 2_300L)
        assertEquals(false to true, guard.reconcile(2_900L, incomingSpeaking = false, incomingThinking = false))
        assertEquals(false to false, guard.reconcile(3_100L, incomingSpeaking = false, incomingThinking = false))

        // Gentle nudge holds speaking=true until speaking=true arrives or hold expires.
        guard.onGentleNudge(nowMs = 4_000L)
        assertEquals(true to false, guard.reconcile(4_050L, incomingSpeaking = false, incomingThinking = false))
        assertEquals(true to false, guard.reconcile(4_150L, incomingSpeaking = true, incomingThinking = false))
        assertEquals(false to false, guard.reconcile(4_200L, incomingSpeaking = false, incomingThinking = false))
    }
}
