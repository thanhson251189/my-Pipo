package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilingualSpeechSegmenterTest {

    @Test
    fun splitsOrangeSentenceWithAndWithoutLexicon() {
        val sample = "Quả cam trong tiếng Anh là orange."
        val expected = listOf(
            BilingualSpeechChunk("Quả cam trong tiếng Anh là", isEnglish = false),
            BilingualSpeechChunk("orange.", isEnglish = true),
        )
        assertEquals(expected, BilingualSpeechSegmenter.split(sample))
        val lexicon = setOf("cam", "trong", "anh")
        assertEquals(expected, BilingualSpeechSegmenter.split(sample, lexicon))
    }

    @Test
    fun splitsQuotedEnglishWordInsideVietnameseSentence() {
        val sample = "Từ 'orange' nghĩa là quả cam nhé!"
        assertEquals(
            listOf(
                BilingualSpeechChunk("Từ", isEnglish = false),
                BilingualSpeechChunk("orange", isEnglish = true),
                BilingualSpeechChunk("nghĩa là quả cam nhé!", isEnglish = false),
            ),
            BilingualSpeechSegmenter.split(sample),
        )
    }

    @Test
    fun keepsEnglishExamplePhraseGroupedTogether() {
        val sample = "Ví dụ: I love eating a sweet orange!"
        assertEquals(
            listOf(
                BilingualSpeechChunk("Ví dụ:", isEnglish = false),
                BilingualSpeechChunk("I love eating a sweet orange!", isEnglish = true),
            ),
            BilingualSpeechSegmenter.split(sample),
        )
    }

    @Test
    fun preservesPureVietnameseAndPureEnglishAsSingleChunk() {
        val vi = "Hôm nay trời mát quá, mình chơi cùng nhau nhé."
        assertEquals(listOf(BilingualSpeechChunk(vi, isEnglish = false)), BilingualSpeechSegmenter.split(vi))

        val en = "Hello Pipo, I like oranges!"
        assertEquals(listOf(BilingualSpeechChunk(en, isEnglish = true)), BilingualSpeechSegmenter.split(en))

        assertTrue(BilingualSpeechSegmenter.split("   ").isEmpty())
    }

    @Test
    fun keepsVietnameseSentenceIntactWithPipoNibAndCommonWords() {
        val viLexicon = setOf(
            "xin", "chào", "mình", "là", "nè", "hôm", "nay", "bé", "thấy", "thế", "nào",
            "và", "đang", "chơi", "dưới", "bụi", "cam", "trong", "anh",
        )
        val greet = "Xin chào! Mình là Pipo nè, hôm nay bé thấy thế nào?"
        assertEquals(
            listOf(BilingualSpeechChunk(greet, isEnglish = false)),
            BilingualSpeechSegmenter.split(greet, viLexicon),
        )
        assertEquals(
            listOf(BilingualSpeechChunk(greet, isEnglish = false)),
            BilingualSpeechSegmenter.split(greet),
        )

        val playful = "Pipo và Nib đang chơi dưới bụi tre nè! Haha!"
        assertEquals(
            listOf(BilingualSpeechChunk(playful, isEnglish = false)),
            BilingualSpeechSegmenter.split(playful, viLexicon),
        )
        assertEquals(
            listOf(BilingualSpeechChunk(playful, isEnglish = false)),
            BilingualSpeechSegmenter.split(playful),
        )

        // Ensure mixed English words still split properly.
        assertEquals(
            listOf(
                BilingualSpeechChunk("Quả cam trong tiếng Anh là", isEnglish = false),
                BilingualSpeechChunk("orange.", isEnglish = true),
            ),
            BilingualSpeechSegmenter.split("Quả cam trong tiếng Anh là orange.", viLexicon),
        )
        assertEquals(
            listOf(
                BilingualSpeechChunk("Từ", isEnglish = false),
                BilingualSpeechChunk("orange", isEnglish = true),
                BilingualSpeechChunk("nghĩa là quả cam nhé!", isEnglish = false),
            ),
            BilingualSpeechSegmenter.split("Từ 'orange' nghĩa là quả cam nhé!", viLexicon),
        )
    }
}
