package com.pipo.robot.ai.offline

import com.pipo.offlineai.ChatMode
import com.pipo.offlineai.EnglishLevel
import com.pipo.offlineai.GenerationRequest
import com.pipo.offlineai.OfflineAiSettings
import com.pipo.offlineai.ResponseLanguage
import com.pipo.robot.ai.BrainContext
import com.pipo.robot.ai.Turn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineChatBrainTest {

    private val baseCtx = BrainContext(
        mood = "curious",
        personality = "curiosity 0.8",
        userName = "Minh",
        activity = "reading a book",
        memories = emptyList(),
        localReply = "",
        history = listOf(
            Turn("turn 1", "reply 1"),
            Turn("turn 2", "reply 2"),
            Turn("Hi Pipo", "Beep hi!"),
        ),
    )

    @Test
    fun isVietnameseText_detectsDiacritics() {
        assertTrue(isVietnameseText("Chào Pipo, hôm nay cậu thế nào?"))
        assertTrue(isVietnameseText("Đẹp quá đi!"))
        assertFalse(isVietnameseText("Hey Pipo, how are you?"))
    }

    @Test
    fun buildOfflineSystemPrompt_selectsCompactLanguagePrompt() {
        val forcedVi = buildOfflineSystemPrompt(baseCtx, ResponseLanguage.VIETNAMESE, "Hello")
        assertTrue(forcedVi.contains("Bạn là Pipo"))
        assertTrue(forcedVi.contains("tiếng Việt"))

        val autoVi = buildOfflineSystemPrompt(baseCtx, ResponseLanguage.AUTO, "Chào Pipo, hôm nay cậu thế nào?")
        assertTrue(autoVi.contains("Bạn là Pipo"))

        val autoEn = buildOfflineSystemPrompt(baseCtx, ResponseLanguage.AUTO, "Hey Pipo")
        assertTrue(autoEn.contains("You are Pipo"))

        val hugeCtx = baseCtx.copy(
            world = List(20) { "fact number $it with extra descriptive room context" },
            memories = List(20) { "memory number $it about something that happened yesterday" },
        )
        val compactVi = buildOfflineSystemPrompt(hugeCtx, ResponseLanguage.VIETNAMESE, "Chào")
        assertTrue("Expected compact prompt < 900 chars, got ${compactVi.length}", compactVi.length < 900)
    }

    @Test
    fun buildOfflineSystemPrompt_supportsEnglishTutorModesAndLevels() {
        val basic = buildOfflineSystemPrompt(
            baseCtx, ResponseLanguage.ENGLISH, "I go to school yesterday",
            chatMode = ChatMode.ENGLISH_TUTOR, englishLevel = EnglishLevel.BASIC,
        )
        assertTrue(basic.contains("A1-A2"))
        assertTrue(basic.contains("Vietnamese"))
        assertTrue("Expected compact prompt < 900 chars, got ${basic.length}", basic.length < 900)

        val inter = buildOfflineSystemPrompt(
            baseCtx, ResponseLanguage.ENGLISH, "I want improve my speaking",
            chatMode = ChatMode.ENGLISH_TUTOR, englishLevel = EnglishLevel.INTERMEDIATE,
        )
        assertTrue(inter.contains("B1-B2"))

        val autoViQuestion = buildOfflineSystemPrompt(
            baseCtx, ResponseLanguage.AUTO, "Từ 'curious' nghĩa là gì?",
            chatMode = ChatMode.ENGLISH_TUTOR, englishLevel = EnglishLevel.AUTO,
        )
        assertTrue(autoViQuestion.contains("asked in Vietnamese"))
        assertTrue(autoViQuestion.contains("example sentence"))
    }

    @Test
    fun visibleStreamingText_hidesThinkTagsAndPreservesSpaces() {
        assertEquals("", visibleStreamingText("<think>hmm let me think"))
        assertEquals(
            "Chào bạn! Hôm nay trời đẹp.",
            visibleStreamingText("<think>ok</think>  Chào bạn! Hôm nay trời đẹp."),
        )
        assertEquals(
            "Hello friend! ",
            visibleStreamingText("Hello friend! <think>unfinished"),
        )
        assertEquals(
            "Look at that cat!",
            visibleStreamingText("*waves* Look at that cat!"),
        )
    }

    @Test
    fun sanitizeOfflineReply_stripsThinkBlocksAndRejectsAssistantPhrasing() {
        val raw = "<think>user asked in Vietnamese, respond playfully</think>\nChào Minh! Hôm nay Pipo vừa đọc sách xong nè."
        assertEquals(
            "Chào Minh! Hôm nay Pipo vừa đọc sách xong nè.",
            sanitizeOfflineReply(raw, baseCtx),
        )
        assertNull(sanitizeOfflineReply("<think>unclosed reasoning trace", baseCtx))
        assertNull(sanitizeOfflineReply("As an AI language model, how can I assist you?", baseCtx))
        assertNull(sanitizeOfflineReply("Xin chào, tôi là trợ lý ảo của bạn. Tôi có thể giúp gì?", baseCtx))
    }

    @Test
    fun replyStreaming_emitsCleanPartialsUsesStableSessionKeyAndHandlesFailure() = runBlocking {
        val requests = mutableListOf<GenerationRequest>()
        val emitted = mutableListOf<String>()
        val brain = OfflineChatBrain(
            generateFn = { req, onPartial ->
                requests.add(req)
                onPartial?.invoke("<think>thinking")
                onPartial?.invoke("<think>thinking</think>Chào")
                onPartial?.invoke("<think>thinking</think>Chào Minh!")
                onPartial?.invoke("<think>thinking</think>Chào Minh! Hôm nay vui.")
                Result.success("<think>thinking</think>Chào Minh! Hôm nay vui.")
            },
            settingsProvider = {
                OfflineAiSettings(
                    language = ResponseLanguage.VIETNAMESE,
                    chatMode = ChatMode.NORMAL,
                )
            },
        )
        val first = brain.replyStreaming("Chào Pipo", baseCtx) { emitted.add(it) }
        val second = brain.replyStreaming("Kể chuyện đi", baseCtx) { }
        assertEquals("Chào Minh! Hôm nay vui.", first)
        assertEquals("Chào Minh! Hôm nay vui.", second)
        assertEquals(2, requests.size)
        assertNotNull(requests[0].sessionKey)
        assertEquals(requests[0].sessionKey, requests[1].sessionKey)
        assertEquals(2, requests[0].history.size)
        assertTrue(emitted.isNotEmpty())
        assertTrue(emitted.none { it.contains("<think>") })
        assertEquals("Chào Minh! Hôm nay vui.", emitted.last())

        val tutorBrain = OfflineChatBrain(
            generateFn = { req, _ ->
                requests.add(req)
                Result.success("Good try! Say: I went to school yesterday.")
            },
            settingsProvider = {
                OfflineAiSettings(
                    language = ResponseLanguage.AUTO,
                    chatMode = ChatMode.ENGLISH_TUTOR,
                    englishLevel = EnglishLevel.BASIC,
                )
            },
        )
        assertNotNull(tutorBrain.reply("I go to school yesterday", baseCtx))
        assertEquals(160, requests.last().maxTokens)
        assertTrue(requests.last().sessionKey != requests[0].sessionKey)

        val failBrain = OfflineChatBrain(
            generateFn = { _, _ -> Result.failure(IllegalStateException("boom")) },
            settingsProvider = { OfflineAiSettings() },
        )
        assertNull(failBrain.reply("Hello", baseCtx))
    }

    @Test
    fun offlineVisionBrain_parsesJsonAndFallsBackToPlainTextTags() {
        val jsonSight = OfflineVisionBrain.parseOfflineSight(
            """<think>check</think>{"line":"Ooh, a cute cat by the book!","summary":"a cat near a book","tags":["cat","book","invalid"]}""",
            baseCtx,
        )
        assertNotNull(jsonSight)
        assertEquals("Ooh, a cute cat by the book!", jsonSight!!.line)
        assertEquals(setOf("cat", "book"), jsonSight.tags)

        val proseSight = OfflineVisionBrain.parseOfflineSight(
            "<think>look</think>Whoa! I see a little dog playing with a red ball!",
            baseCtx,
        )
        assertNotNull(proseSight)
        assertTrue(proseSight!!.tags.contains("dog"))
        assertTrue(proseSight.tags.contains("ball"))

        assertNull(OfflineVisionBrain.parseOfflineSight("<think>only thinking", baseCtx))
    }

    @Test
    fun preferredSpeechLocaleTag_syncsWithModeAndLanguage() {
        assertNull(OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(chatMode = ChatMode.ENGLISH_TUTOR, language = ResponseLanguage.AUTO)))
        assertEquals("en-US", OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.ENGLISH)))
        assertEquals("vi-VN", OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.VIETNAMESE)))
        assertEquals("vi-VN", OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(chatMode = ChatMode.ENGLISH_TUTOR, language = ResponseLanguage.ENGLISH, voiceInputLanguage = com.pipo.offlineai.VoiceInputLanguage.VIETNAMESE)))
        assertEquals("en-US", OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.VIETNAMESE, voiceInputLanguage = com.pipo.offlineai.VoiceInputLanguage.ENGLISH)))
        assertNull(OfflineVoiceHook.preferredSpeechLocaleTag(OfflineAiSettings(chatMode = ChatMode.NORMAL, language = ResponseLanguage.AUTO)))
    }

    @Test
    fun markdownFormattingPreservesVocabularyWordsWhileStrippingStageDirections() {
        assertEquals(
            "Quả cam trong tiếng Anh là orange.",
            sanitizeOfflineReply("Quả cam trong tiếng Anh là **orange**.", baseCtx, unwrapSingleAsterisks = true),
        )
        assertEquals(
            "Quả cam trong tiếng Anh là orange.",
            sanitizeOfflineReply("Quả cam trong tiếng Anh là *orange*.", baseCtx),
        )
        assertEquals(
            "Quả cam trong tiếng Anh là orange.",
            sanitizeOfflineReply("Quả cam trong tiếng Anh là `orange`.", baseCtx),
        )
        assertEquals(
            "Look at that cat!",
            sanitizeOfflineReply("*waves* Look at that cat!", baseCtx),
        )
        assertEquals(
            "Quả cam là orange.",
            visibleStreamingText("Quả cam là **orange**."),
        )
        assertEquals(
            "Quả cam là orange.",
            visibleStreamingText("Quả cam là *orange*.", unwrapSingleAsterisks = true),
        )
    }

    @Test
    fun replyStreaming_savesVocabNoteOnlyInEnglishTutorMode() = runBlocking {
        val saved = mutableListOf<Pair<String, String>>()
        val normalBrain = OfflineChatBrain(
            generateFn = { _, _ -> Result.success("Chào Minh! Hôm nay trời đẹp quá.") },
            settingsProvider = { OfflineAiSettings(chatMode = ChatMode.NORMAL) },
            onTutorNote = { p, r -> saved.add(p to r) },
        )
        normalBrain.replyStreaming("Chào", baseCtx, null)
        assertTrue(saved.isEmpty())

        val tutorBrain = OfflineChatBrain(
            generateFn = { _, _ -> Result.success("Say: I went to school yesterday.") },
            settingsProvider = { OfflineAiSettings(chatMode = ChatMode.ENGLISH_TUTOR) },
            onTutorNote = { p, r -> saved.add(p to r) },
        )
        tutorBrain.replyStreaming("I go to school yesterday", baseCtx, null)
        assertEquals(1, saved.size)
        assertEquals("I go to school yesterday", saved.first().first)
    }

    @Test
    fun kidFriendlyPromptAndStreamedSentenceGuard() {
        val viKid = buildOfflineSystemPrompt(
            baseCtx, ResponseLanguage.VIETNAMESE, "Kể chuyện đi",
            chatMode = ChatMode.NORMAL, kidFriendlyVoice = true,
        )
        assertTrue(viKid.contains("bạn nhỏ"))

        val tutorKid = buildOfflineSystemPrompt(
            baseCtx, ResponseLanguage.ENGLISH, "I like cat",
            chatMode = ChatMode.ENGLISH_TUTOR, englishLevel = EnglishLevel.BASIC, kidFriendlyVoice = true,
        )
        assertTrue(tutorKid.contains("child (ages 5-10)"))

        assertTrue(OfflineChatBrain.isSafeStreamedSentence("Hôm nay trời đẹp quá!"))
        assertTrue(OfflineChatBrain.isSafeStreamedSentence("Great job! Say: I like cats."))
        assertFalse(OfflineChatBrain.isSafeStreamedSentence("Tôi là trợ lý ảo của bạn."))
        assertFalse(OfflineChatBrain.isSafeStreamedSentence("As an AI, I cannot do that."))
        assertFalse(OfflineChatBrain.isSafeStreamedSentence("<think>secret reasoning"))
    }
}
