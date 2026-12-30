package com.pipo.robot.ai.offline

import java.text.Normalizer
import java.util.Locale

/** Maps natural Vietnamese action phrases (accented or unaccented) to upstream LocalBrain/PhoneCommands triggers. */
object VietnameseActionBridge {
    private val combiningMarks = Regex("\\p{M}+")
    private val punctuation = Regex("[!?.,:;\"'()\\[\\]]+")
    private val whitespace = Regex("\\s+")

    private val generalQuestionGuards = listOf(
        "tai sao",
        "vi sao",
        "nghia la gi",
        "giai thich",
        "ke cho",
        "ke chuyen",
        "the nao",
        "la gi vay",
        "nhu the nao",
        "co nen",
    )

    private val directLookPhrases = setOf(
        "cai nay la gi",
        "day la gi",
        "con gi day",
        "xem anh",
        "nhin nay",
        "nhin xem",
        "nhin cai nay",
        "xem cai nay",
        "chup anh",
    )

    private val rules: List<Pair<List<String>, String>> = listOf(
        listOf("xem anh", "nhin nay", "nhin xem", "nhin cai nay", "xem cai nay", "chup anh", "coi cai nay") to "Pipo, look!",
        listOf("ve nha", "ve di", "ve thoi", "quay ve") to "come home",
        listOf("khoa man hinh", "khoa may", "tat man hinh") to "lock my phone",
        listOf("may gio roi", "may gio") to "what time is it",
        listOf("hom nay ngay may", "hom nay thu may", "ngay may roi") to "what is the date",
        listOf("bao nhieu pin", "pin bao nhieu", "phan tram pin", "con may phan tram pin") to "battery",
        listOf("nhay di", "nhay mua", "mua di", "khieu vu", "nhay len") to "dance",
        listOf("di ngu", "ngu di", "ngu thoi", "nam ngu") to "sleep",
        listOf("ve di", "ve tranh", "tap ve") to "draw something",
        listOf("xoay di", "xoay vong", "lon nhao", "quay tron") to "spin",
        listOf("tron di", "choi tron tim", "tron tim", "di tron") to "hide",
        listOf("nau an", "nau di", "vao bep") to "cook",
        listOf("an di", "an nhe", "an vat", "an gi di") to "eat something",
        listOf("da bong", "tang bong", "choi bong da") to "football",
        listOf("choi game", "choi tro choi") to "play a game",
        listOf("mac giap", "mac do sieu nhan", "bien hinh") to "suit up",
        listOf("coi giap", "thao giap") to "suit off",
        listOf("yeu cau", "yeu pipo", "de thuong qua", "gioi qua", "ngoan qua") to "you're cute",
    )

    fun normalizeForLocalBrain(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return input
        val folded = foldVietnamese(trimmed)

        // Exact short Vietnamese "what is this?" phrases open Look camera directly.
        val strippedPipo = folded
            .removePrefix("hey ")
            .removePrefix("pipo ")
            .removePrefix("oi ")
            .removeSuffix(" pipo")
            .removeSuffix(" oi")
            .trim()
        if (strippedPipo in directLookPhrases) return "Pipo, look!"

        // Never hijack real knowledge/story questions like "tại sao con người cần đi ngủ?".
        if (generalQuestionGuards.any { folded.contains(it) }) return input

        // Disambiguate "ve di" (could mean draw or go home) only after explicit "ve nha" already checked.
        for ((phrases, englishTrigger) in rules) {
            if (phrases.any { phrase -> containsWholePhrase(folded, phrase) }) {
                if (englishTrigger == "draw something" && containsWholePhrase(folded, "ve nha")) {
                    return "come home"
                }
                return englishTrigger
            }
        }
        return input
    }

    internal fun foldVietnamese(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
            .replace('đ', 'd')
        val normalized = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return combiningMarks.replace(normalized, "")
            .replace(punctuation, " ")
            .replace(whitespace, " ")
            .trim()
    }

    private fun containsWholePhrase(haystack: String, phrase: String): Boolean {
        val padded = " $haystack "
        return padded.contains(" $phrase ")
    }
}
