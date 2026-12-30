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
        assertEquals("", cleanAsrTranscript("  ♪  "))
        assertEquals("chơi đi", cleanAsrTranscript("  [cough] chơi đi  "))
        assertEquals("có", cleanAsrTranscript("có"))
        assertEquals("apple", cleanAsrTranscript("apple"))
        assertEquals("Thank you Pipo!", cleanAsrTranscript("Thank you Pipo!"))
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
}
