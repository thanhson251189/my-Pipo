package com.pipo.offlineai

/**
 * Incrementally extracts completed sentences from streamed LLM text so TTS can begin speaking
 * the first sentence while subsequent tokens are still generating.
 */
class SentenceStreamSplitter(
    private val minSentenceChars: Int = 14,
    private val softClauseChars: Int = 48,
) {
    private var cursor = 0

    fun push(accumulatedText: String): List<String> {
        if (accumulatedText.length < cursor) return emptyList()
        val ready = mutableListOf<String>()
        var i = cursor
        while (i < accumulatedText.length) {
            val ch = accumulatedText[i]
            val isNewlineBoundary = ch == '\n' && (i - cursor) >= minSentenceChars
            val isPunctBoundary = (ch == '.' || ch == '!' || ch == '?' || ch == '…') &&
                i + 1 < accumulatedText.length &&
                accumulatedText[i + 1].isWhitespace()
            val isSoftClauseBoundary = (ch == ',' || ch == ';' || ch == ':') &&
                (i - cursor) >= softClauseChars &&
                i + 1 < accumulatedText.length &&
                accumulatedText[i + 1].isWhitespace() &&
                !(ch == ',' && i > 0 && accumulatedText[i - 1].isDigit())

            if (isNewlineBoundary) {
                val sentence = accumulatedText.substring(cursor, i).trim()
                if (sentence.isNotEmpty()) {
                    ready.add(sentence)
                    cursor = i + 1
                }
            } else if ((isPunctBoundary && shouldSplitAt(accumulatedText, cursor, i)) || isSoftClauseBoundary) {
                val candidate = accumulatedText.substring(cursor, i + 1).trim()
                if (candidate.length >= minSentenceChars || ch == '!' || ch == '?') {
                    ready.add(candidate)
                    var next = i + 1
                    while (next < accumulatedText.length && accumulatedText[next].isWhitespace()) next++
                    cursor = next
                    i = next - 1
                }
            }
            i++
        }
        return ready
    }

    fun flush(finalText: String): List<String> {
        if (finalText.length <= cursor) {
            cursor = finalText.length
            return emptyList()
        }
        val tail = finalText.substring(cursor).trim()
        cursor = finalText.length
        return if (tail.isNotEmpty()) listOf(tail) else emptyList()
    }

    fun reset() {
        cursor = 0
    }

    private fun shouldSplitAt(text: String, start: Int, dotIndex: Int): Boolean {
        val ch = text[dotIndex]
        if (ch != '.') return true
        // Skip ellipses ("...") and decimal numbers ("3.5").
        if (dotIndex > 0 && text[dotIndex - 1] == '.') return false
        if (dotIndex + 1 < text.length && text[dotIndex + 1] == '.') return false
        if (dotIndex > 0 && dotIndex + 1 < text.length && text[dotIndex - 1].isDigit() && text[dotIndex + 1].isDigit()) {
            return false
        }
        val slice = text.substring(start, dotIndex).trimEnd()
        val lastWord = slice.substringAfterLast(' ').substringAfterLast('\n').lowercase()
        if (lastWord in ABBREVIATIONS) return false
        // Skip short numbered list prefixes like "1." or "2.".
        if (lastWord.length <= 2 && lastWord.all { it.isDigit() }) return false
        return true
    }

    private companion object {
        val ABBREVIATIONS = setOf("mr", "mrs", "ms", "dr", "st", "jr", "sr", "no")
    }
}
