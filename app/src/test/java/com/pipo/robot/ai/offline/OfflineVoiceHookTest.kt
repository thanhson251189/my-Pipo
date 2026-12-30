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
}
