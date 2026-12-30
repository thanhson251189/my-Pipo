package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabNotebookTest {

    @Test
    fun encodeAndDecode_preservesVietnameseAndSpecialCharacters() {
        val original = listOf(
            VocabNote(
                id = 1L,
                prompt = "Yesterday I go to school",
                reply = "Good try!\tSay: I went to school yesterday.\nNghĩa: hôm qua tôi đã đi học.\\",
                savedAtMs = 1_700_000_000_000L,
            ),
            VocabNote(
                id = 2L,
                prompt = "Từ \"curious\" nghĩa là gì?",
                reply = "Curious nghĩa là tò mò, ham học hỏi.",
                savedAtMs = 1_700_000_005_000L,
            ),
        )
        val encoded = VocabNotebook.encodeNotes(original)
        val decoded = VocabNotebook.decodeNotes(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun decode_ignoresBlankAndMalformedLines() {
        assertTrue(VocabNotebook.decodeNotes("").isEmpty())
        val mixed = "bad\tline\n3\t12345\tHello\tWorld!\nnotanid\t1\ta\tb"
        val decoded = VocabNotebook.decodeNotes(mixed)
        assertEquals(1, decoded.size)
        assertEquals(3L, decoded.first().id)
        assertEquals("Hello", decoded.first().prompt)
        assertEquals("World!", decoded.first().reply)
    }
}
