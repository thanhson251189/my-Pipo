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
    private val emitted = mutableListOf<String>()

    fun push(accumulatedText: String): List<String> {
        if (accumulatedText.length < cursor) return emptyList()
        val ready = mutableListOf<String>()
        var i = cursor
        while (i < accumulatedText.length) {
            val ch = accumulatedText[i]
            val isNewlineBoundary = ch == '\n' && (i - cursor) >= minSentenceChars
            var boundaryEnd = i
            if (ch == '.' || ch == '!' || ch == '?' || ch == '…') {
                while (boundaryEnd + 1 < accumulatedText.length && accumulatedText[boundaryEnd + 1] in CLOSING_MARKS) {
                    boundaryEnd++
                }
            }
            val isPunctBoundary = (ch == '.' || ch == '!' || ch == '?' || ch == '…') &&
                boundaryEnd + 1 < accumulatedText.length &&
                accumulatedText[boundaryEnd + 1].isWhitespace()
            val isSoftClauseBoundary = (ch == ',' || ch == ';' || ch == ':') &&
                (i - cursor) >= softClauseChars &&
                i + 1 < accumulatedText.length &&
                accumulatedText[i + 1].isWhitespace() &&
                !(ch == ',' && i > 0 && accumulatedText[i - 1].isDigit())

            if (isNewlineBoundary) {
                val sentence = accumulatedText.substring(cursor, i).trim()
                if (sentence.isNotEmpty()) {
                    ready.add(sentence)
                    emitted.add(sentence)
                    cursor = i + 1
                }
            } else if ((isPunctBoundary && shouldSplitAt(accumulatedText, cursor, i)) || isSoftClauseBoundary) {
                val candidate = accumulatedText.substring(cursor, boundaryEnd + 1).trim()
                if (candidate.length >= minSentenceChars || ch == '!' || ch == '?') {
                    ready.add(candidate)
                    emitted.add(candidate)
                    var next = boundaryEnd + 1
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
        if (emitted.isEmpty()) {
            val tail = finalText.trim()
            cursor = finalText.length
            return if (tail.isNotEmpty()) listOf(tail) else emptyList()
        }
        var pos = 0
        var allMatched = true
        for (sentence in emitted) {
            val end = matchEmittedEnd(finalText, pos, sentence)
            if (end < 0) {
                allMatched = false
                break
            }
            pos = end
        }
        val tail = if (allMatched) {
            while (pos < finalText.length && finalText[pos].isWhitespace()) pos++
            finalText.substring(pos).trim()
        } else if (finalText.length > cursor) {
            finalText.substring(cursor).trim()
        } else {
            ""
        }
        cursor = finalText.length
        return if (tail.isNotEmpty()) listOf(tail) else emptyList()
    }

    fun reset() {
        cursor = 0
        emitted.clear()
    }

    // Aligns previously streamed sentences onto finalText even after whitespace folding or quote trimming.
    private fun matchEmittedEnd(finalText: String, startPos: Int, sentence: String): Int {
        var i = startPos
        var j = 0
        while (i < finalText.length && finalText[i].isWhitespace()) i++
        while (j < sentence.length && sentence[j].isWhitespace()) j++
        if (j < sentence.length && sentence[j] == '"' && (i >= finalText.length || finalText[i] != '"')) {
            j++
        }
        while (j < sentence.length) {
            val sc = sentence[j]
            if (sc.isWhitespace()) {
                while (j < sentence.length && sentence[j].isWhitespace()) j++
                while (i < finalText.length && finalText[i].isWhitespace()) i++
                continue
            }
            if (i >= finalText.length) {
                if (sc == '"' && j == sentence.lastIndex) {
                    j++
                    continue
                }
                return -1
            }
            if (finalText[i] == sc) {
                i++
                j++
            } else if (sc == '"' && j == sentence.lastIndex) {
                j++
            } else {
                return -1
            }
        }
        return i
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
        val CLOSING_MARKS = setOf('"', '\'', '”', '’', ')')
    }
}
