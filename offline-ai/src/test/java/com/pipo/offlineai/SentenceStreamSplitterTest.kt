package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceStreamSplitterTest {

    @Test
    fun splitsEnglishAndVietnameseSentencesIncrementally() {
        val splitter = SentenceStreamSplitter()
        assertTrue(splitter.push("Chào bạn nhỏ").isEmpty())

        val first = splitter.push("Chào bạn nhỏ! Hôm nay bé")
        assertEquals(listOf("Chào bạn nhỏ!"), first)

        val second = splitter.push("Chào bạn nhỏ! Hôm nay bé muốn chơi trò gì nào? Kể")
        assertEquals(listOf("Hôm nay bé muốn chơi trò gì nào?"), second)

        val tail = splitter.flush("Chào bạn nhỏ! Hôm nay bé muốn chơi trò gì nào? Kể Pipo nghe đi")
        assertEquals(listOf("Kể Pipo nghe đi"), tail)
    }

    @Test
    fun preservesAbbreviationsDecimalsAndEllipses() {
        val splitter = SentenceStreamSplitter()
        val text = "Dr. Smith has 3.5 apples... Really cool! Let us count together now."
        val sentences = splitter.push(text) + splitter.flush(text)
        assertEquals(
            listOf(
                "Dr. Smith has 3.5 apples... Really cool!",
                "Let us count together now.",
            ),
            sentences,
        )
    }

    @Test
    fun handlesResetAndNonMonotonicUpdatesSafely() {
        val splitter = SentenceStreamSplitter()
        val first = splitter.push("Hello little friend! Ready")
        assertEquals(listOf("Hello little friend!"), first)
        assertTrue(splitter.push("Hello").isEmpty())

        splitter.reset()
        val afterReset = splitter.push("New topic starts now. Great")
        assertEquals(listOf("New topic starts now."), afterReset)
    }

    @Test
    fun splitsLongNewlineChunks() {
        val splitter = SentenceStreamSplitter(minSentenceChars = 10)
        val emitted = splitter.push("First short line\nSecond line continues")
        assertEquals(listOf("First short line"), emitted)
    }

    @Test
    fun splitsLongClauseAtCommaWithoutBreakingNumbers() {
        val splitter = SentenceStreamSplitter(minSentenceChars = 14, softClauseChars = 48)
        val text = "There are more than 1,000 bright stars shining in the night sky, and Pipo loves counting them together"
        val emitted = splitter.push(text)
        assertEquals(
            listOf("There are more than 1,000 bright stars shining in the night sky,"),
            emitted,
        )
    }

    @Test
    fun flushAlignsAfterWhitespaceNormalizationAndQuoteTrim() {
        val splitter = SentenceStreamSplitter()
        val first = splitter.push("Chào bé!\n\nHôm nay trời rất đẹp.")
        assertEquals(listOf("Chào bé!"), first)
        val tail = splitter.flush("Chào bé! Hôm nay trời rất đẹp.")
        assertEquals(listOf("Hôm nay trời rất đẹp."), tail)

        val quoteSplitter = SentenceStreamSplitter()
        val quoteFirst = quoteSplitter.push("\"Chào bé!\"   Hôm nay trời đẹp.")
        assertEquals(listOf("\"Chào bé!\""), quoteFirst)
        val quoteTail = quoteSplitter.flush("Chào bé!\" Hôm nay trời đẹp.")
        assertEquals(listOf("Hôm nay trời đẹp."), quoteTail)
    }
}
