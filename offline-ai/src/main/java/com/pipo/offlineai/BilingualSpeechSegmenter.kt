package com.pipo.offlineai

import java.util.Locale

data class BilingualSpeechChunk(
    val text: String,
    val isEnglish: Boolean,
)

/**
 * Splits mixed Vietnamese + English utterances into language-tagged chunks so English words
 * are spoken by Android's US English TTS instead of being silently dropped by Piper's VI lexicon.
 */
object BilingualSpeechSegmenter {
    private val viDiacriticsRegex = Regex(
        "[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]",
        RegexOption.IGNORE_CASE,
    )
    private val asciiWordRegex = Regex("^[A-Za-z][A-Za-z'-]*$")
    private val nonViLettersRegex = Regex("[fjwz]", RegexOption.IGNORE_CASE)
    private val englishPatternRegex = Regex(
        "(ing|tion|sion|ment|ness)$|" +
            "^(bl|br|cl|cr|dr|fl|fr|gl|gr|pl|pr|sc|sk|sl|sm|sn|sp|st|sw|tw)|" +
            "(sh|wh|ck|oo|ee|ea|ou|ow|aw|ew|pp|tt|ll|ss|rr|dd|bb|gg)",
        RegexOption.IGNORE_CASE,
    )
    private val englishShortSuffixRegex = Regex(
        "(ge|ce|le|se|ze|ve|ke|re|ed|ly)$",
        RegexOption.IGNORE_CASE,
    )
    private val viKeepWords = setOf(
        "pipo", "nib", "bolt",
        "haha", "hihi", "huhu", "hehe", "hoho",
        "alo", "nha", "nhe", "nhi", "oi", "ui", "oa", "oai", "hm", "hmm", "uh", "um",
        "tre", "ve", "le", "ke", "re", "ghe", "khe", "me", "be", "de", "xe", "he", "che", "nghe",
    )
    private val leadingPunctRegex = Regex("^[\"'“”‘’(\\[{]+")
    private val trailingPunctRegex = Regex("[\"'“”‘’)\\]}.,!?;:…]+$")
    private val whitespaceRegex = Regex("\\s+")

    private val translationCues = listOf(
        "tieng anh la",
        "tiếng anh là",
        "la tu",
        "là từ",
        "doc la",
        "đọc là",
        "viet la",
        "viết là",
        "goi la",
        "gọi là",
        "nghia la",
        "nghĩa là",
        "ví dụ:",
        "vi du:",
    )

    private enum class TokenLang { VI, EN, AMBIGUOUS_ASCII, NEUTRAL }

    fun split(rawText: String, viLexicon: Set<String> = emptySet()): List<BilingualSpeechChunk> {
        val trimmed = rawText.replace(whitespaceRegex, " ").trim()
        if (trimmed.isEmpty()) return emptyList()
        if (!viDiacriticsRegex.containsMatchIn(trimmed)) {
            return listOf(BilingualSpeechChunk(trimmed, isEnglish = true))
        }

        val rawTokens = trimmed.split(' ').filter { it.isNotEmpty() }
        val tags = Array(rawTokens.size) { TokenLang.NEUTRAL }
        val cleanedTokens = Array(rawTokens.size) { rawTokens[it] }
        var inSingleQuote = false
        var inDoubleQuote = false

        for (i in rawTokens.indices) {
            val tok = rawTokens[i]
            val startsSingle = tok.startsWith("'") || tok.startsWith("‘")
            val endsSingle = tok.trimEnd('.', '!', '?', ',', ';', ':').let { it.endsWith("'") || it.endsWith("’") }
            val startsDouble = tok.startsWith("\"") || tok.startsWith("“")
            val endsDouble = tok.trimEnd('.', '!', '?', ',', ';', ':').let { it.endsWith("\"") || it.endsWith("”") }

            val quotedThis = inSingleQuote || inDoubleQuote || (startsSingle && endsSingle) || (startsDouble && endsDouble)
            if (startsSingle && !endsSingle) inSingleQuote = true
            if (endsSingle && !startsSingle) inSingleQuote = false
            if (startsDouble && !endsDouble) inDoubleQuote = true
            if (endsDouble && !startsDouble) inDoubleQuote = false

            val core = tok.replace(leadingPunctRegex, "").replace(trailingPunctRegex, "")
            if (core.isEmpty()) {
                tags[i] = TokenLang.NEUTRAL
                continue
            }
            if (viDiacriticsRegex.containsMatchIn(core)) {
                tags[i] = TokenLang.VI
                continue
            }
            val lower = core.lowercase(Locale.ROOT)
            if (!asciiWordRegex.matches(core)) {
                tags[i] = TokenLang.NEUTRAL
                continue
            }

            // Strip bare quotes around isolated English words so TTS doesn't read them strangely.
            if ((startsSingle && endsSingle) || (startsDouble && endsDouble)) {
                cleanedTokens[i] = tok.replace(Regex("[\"'“”‘’]"), "")
            }

            tags[i] = when {
                quotedThis -> TokenLang.EN
                lower in viKeepWords && !precededByCue(rawTokens, i) -> TokenLang.VI
                nonViLettersRegex.containsMatchIn(lower) ||
                    englishPatternRegex.containsMatchIn(lower) ||
                    (lower.length >= 4 && englishShortSuffixRegex.containsMatchIn(lower)) -> TokenLang.EN
                viLexicon.isNotEmpty() && lower !in viLexicon -> TokenLang.EN
                else -> TokenLang.AMBIGUOUS_ASCII
            }
        }

        // Promote ASCII tokens right after translation cues like "tiếng Anh là ...".
        for (i in rawTokens.indices) {
            if (tags[i] != TokenLang.AMBIGUOUS_ASCII) continue
            if (precededByCue(rawTokens, i)) {
                tags[i] = TokenLang.EN
            }
        }

        // Propagate EN across adjacent ambiguous ASCII tokens unless separated by sentence punctuation.
        for (i in rawTokens.indices) {
            if (tags[i] == TokenLang.AMBIGUOUS_ASCII && i > 0 && tags[i - 1] == TokenLang.EN && !endsSentence(rawTokens[i - 1])) {
                tags[i] = TokenLang.EN
            }
        }
        for (i in rawTokens.indices.reversed()) {
            if (tags[i] == TokenLang.AMBIGUOUS_ASCII && i + 1 < rawTokens.size && tags[i + 1] == TokenLang.EN && !endsSentence(rawTokens[i])) {
                tags[i] = TokenLang.EN
            }
        }

        val resolved = Array(rawTokens.size) { i ->
            when (tags[i]) {
                TokenLang.EN -> true
                TokenLang.VI, TokenLang.AMBIGUOUS_ASCII -> false
                TokenLang.NEUTRAL -> if (i > 0) tags[i - 1] == TokenLang.EN else false
            }
        }

        val chunks = mutableListOf<BilingualSpeechChunk>()
        val buf = StringBuilder()
        var currentIsEn: Boolean? = null

        for (i in cleanedTokens.indices) {
            val isEn = if (tags[i] == TokenLang.NEUTRAL) currentIsEn ?: false else resolved[i]
            if (currentIsEn == null || isEn == currentIsEn) {
                if (buf.isNotEmpty()) buf.append(' ')
                buf.append(cleanedTokens[i])
                currentIsEn = isEn
            } else {
                val piece = buf.toString().trim()
                if (piece.isNotEmpty()) chunks.add(BilingualSpeechChunk(piece, currentIsEn))
                buf.clear()
                buf.append(cleanedTokens[i])
                currentIsEn = isEn
            }
        }
        val tail = buf.toString().trim()
        if (tail.isNotEmpty() && currentIsEn != null) {
            chunks.add(BilingualSpeechChunk(tail, currentIsEn))
        }

        if (chunks.isEmpty()) return listOf(BilingualSpeechChunk(trimmed, isEnglish = false))
        if (chunks.all { it.isEnglish == chunks.first().isEnglish }) {
            return listOf(BilingualSpeechChunk(trimmed, isEnglish = chunks.first().isEnglish))
        }
        return chunks
    }

    private fun precededByCue(tokens: List<String>, index: Int): Boolean {
        val start = maxOf(0, index - 4)
        if (start >= index) return false
        val window = tokens.subList(start, index).joinToString(" ").lowercase(Locale.ROOT)
        return translationCues.any { cue -> window.endsWith(cue) }
    }

    private fun endsSentence(token: String): Boolean {
        val trimmed = token.trimEnd('"', '\'', '”', '’', ')')
        return trimmed.isNotEmpty() && trimmed.last() in ".!?…"
    }
}
