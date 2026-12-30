package com.pipo.robot.ai.offline

import com.pipo.offlineai.ChatMode
import com.pipo.offlineai.OfflineAiSettings
import com.pipo.offlineai.ResponseLanguage
import com.pipo.offlineai.VietnameseVoiceStyle
import com.pipo.offlineai.VietnameseVoiceTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineVoiceHookTest {
    @Test
    fun preferredSpeechLocaleMatchesSettings() {
        assertEquals(
            "vi-VN",
            OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(language = ResponseLanguage.VIETNAMESE)),
        )
        assertEquals(
            "en-US",
            OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(language = ResponseLanguage.ENGLISH)),
        )
        assertEquals(
            "vi-VN",
            OfflineVoiceHook.preferredSpeechLocaleTag(
                OfflineAiSettings(language = ResponseLanguage.VIETNAMESE, chatMode = ChatMode.ENGLISH_TUTOR),
            ),
        )
        assertNull(
            OfflineVoiceHook.preferredSpeechLocaleTag(
                OfflineAiSettings(language = ResponseLanguage.AUTO, chatMode = ChatMode.ENGLISH_TUTOR),
            ),
        )
        assertEquals(
            "en-US",
            OfflineVoiceHook.preferredSpeechLocaleTag(
                OfflineAiSettings(
                    language = ResponseLanguage.VIETNAMESE,
                    chatMode = ChatMode.ENGLISH_TUTOR,
                    voiceInputLanguage = com.pipo.offlineai.VoiceInputLanguage.ENGLISH,
                ),
            ),
        )
        assertNull(
            OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(language = ResponseLanguage.AUTO)),
        )
    }

    @Test
    fun vietnameseCuteRobotAvoidsUpstreamToddlerChipmunkPitch() {
        val tuned = VietnameseVoiceTuning.tuneAndroidVietnamese(
            style = VietnameseVoiceStyle.CUTE_ROBOT,
            moodPitch = 1.95f,
            moodRate = 1.22f,
            volume = 1f,
            isMaleVoice = false,
        )
        // Upstream ToddlerVoice pushes shift=1.45 and pitch up to 2.2 which is too shrill for female VI voices.
        assertTrue(tuned.playbackShift < 1.20f)
        assertTrue(tuned.pitch < 1.20f)
    }

    @Test
    fun shouldSpeakVietnamesePromptMatchesLanguageAndMode() {
        assertTrue(OfflineVoiceHook.shouldSpeakVietnamesePrompt(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.AUTO)))
        assertTrue(OfflineVoiceHook.shouldSpeakVietnamesePrompt(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.VIETNAMESE)))
        assertTrue(!OfflineVoiceHook.shouldSpeakVietnamesePrompt(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.ENGLISH)))
        assertTrue(!OfflineVoiceHook.shouldSpeakVietnamesePrompt(OfflineAiSettings(chatMode = ChatMode.ENGLISH_TUTOR, language = ResponseLanguage.AUTO)))
    }

    @Test
    fun decideSpeechRetryPreservesBusyRetryAndAvoidsPrematureOnlineFallback() {
        // BUSY (8) and CLIENT (5) retry offline first when retry=true, then fall back online if preferOffline=true.
        assertEquals(
            SpeechRetryAction.RETRY_OFFLINE,
            OfflineVoiceHook.decideSpeechRetry(error = 8, preferOffline = true, retry = true, elapsedMs = 200L, hasPartial = false),
        )
        assertEquals(
            SpeechRetryAction.RETRY_OFFLINE,
            OfflineVoiceHook.decideSpeechRetry(error = 5, preferOffline = true, retry = true, elapsedMs = 200L, hasPartial = false),
        )
        assertEquals(
            SpeechRetryAction.RETRY_ONLINE,
            OfflineVoiceHook.decideSpeechRetry(error = 8, preferOffline = true, retry = false, elapsedMs = 200L, hasPartial = false),
        )
        // Language unavailable (13) or network (2) falls back online immediately.
        assertEquals(
            SpeechRetryAction.RETRY_ONLINE,
            OfflineVoiceHook.decideSpeechRetry(error = 13, preferOffline = true, retry = true, elapsedMs = 1_500L, hasPartial = false),
        )
        assertEquals(
            SpeechRetryAction.RETRY_ONLINE,
            OfflineVoiceHook.decideSpeechRetry(error = 2, preferOffline = true, retry = true, elapsedMs = 1_500L, hasPartial = false),
        )
        // NO_MATCH (7) after user waited >= 800 ms must NOT send audio online.
        assertEquals(
            SpeechRetryAction.NONE,
            OfflineVoiceHook.decideSpeechRetry(error = 7, preferOffline = true, retry = true, elapsedMs = 1_800L, hasPartial = false),
        )
        assertEquals(
            SpeechRetryAction.RETRY_ONLINE,
            OfflineVoiceHook.decideSpeechRetry(error = 7, preferOffline = true, retry = true, elapsedMs = 300L, hasPartial = false),
        )
        // Permissions (9), audio (3), or partial speech already captured never retry.
        assertEquals(
            SpeechRetryAction.NONE,
            OfflineVoiceHook.decideSpeechRetry(error = 9, preferOffline = true, retry = true, elapsedMs = 100L, hasPartial = false),
        )
        assertEquals(
            SpeechRetryAction.NONE,
            OfflineVoiceHook.decideSpeechRetry(error = 3, preferOffline = true, retry = true, elapsedMs = 100L, hasPartial = false),
        )
        assertEquals(
            SpeechRetryAction.NONE,
            OfflineVoiceHook.decideSpeechRetry(error = 13, preferOffline = true, retry = true, elapsedMs = 100L, hasPartial = true),
        )
    }
}
