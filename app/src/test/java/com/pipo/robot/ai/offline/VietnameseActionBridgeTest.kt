package com.pipo.robot.ai.offline

import org.junit.Assert.assertEquals
import org.junit.Test

class VietnameseActionBridgeTest {

    @Test
    fun normalizeForLocalBrain_mapsAccentedAndUnaccentedCommands() {
        assertEquals("dance", VietnameseActionBridge.normalizeForLocalBrain("Pipo nhảy đi!"))
        assertEquals("dance", VietnameseActionBridge.normalizeForLocalBrain("nhay di"))
        assertEquals("sleep", VietnameseActionBridge.normalizeForLocalBrain("Đi ngủ thôi Pipo"))
        assertEquals("Pipo, look!", VietnameseActionBridge.normalizeForLocalBrain("Pipo xem ảnh này đi"))
        assertEquals("Pipo, look!", VietnameseActionBridge.normalizeForLocalBrain("Cái này là gì?"))
        assertEquals("come home", VietnameseActionBridge.normalizeForLocalBrain("Về nhà đi Pipo"))
        assertEquals("draw something", VietnameseActionBridge.normalizeForLocalBrain("Vẽ tranh đi"))
        assertEquals("what time is it", VietnameseActionBridge.normalizeForLocalBrain("Mấy giờ rồi?"))
        assertEquals("suit up", VietnameseActionBridge.normalizeForLocalBrain("Mặc giáp lên nào"))
        assertEquals("battery", VietnameseActionBridge.normalizeForLocalBrain("Còn bao nhiêu pin?"))
    }

    @Test
    fun normalizeForLocalBrain_preservesGeneralQuestionsAndEnglishText() {
        val whySleep = "Tại sao con người cần đi ngủ?"
        assertEquals(whySleep, VietnameseActionBridge.normalizeForLocalBrain(whySleep))

        val vocabQ = "Từ dance nghĩa là gì?"
        assertEquals(vocabQ, VietnameseActionBridge.normalizeForLocalBrain(vocabQ))

        val english = "Hey Pipo, dance for me!"
        assertEquals(english, VietnameseActionBridge.normalizeForLocalBrain(english))
    }
}
