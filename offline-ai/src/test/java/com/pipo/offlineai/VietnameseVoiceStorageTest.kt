package com.pipo.offlineai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VietnameseVoiceStorageTest {
    @Test
    fun catalogUrlsAreHttps() {
        assertTrue(VietnameseVoiceCatalog.LEXICON_VI_URL.startsWith("https://"))
        assertTrue(VietnameseVoiceCatalog.VIETNAMESE_TN_URL.startsWith("https://"))
        assertTrue(VietnameseVoiceCatalog.presets.isNotEmpty())
        VietnameseVoiceCatalog.presets.forEach { preset ->
            assertTrue("Preset ${preset.id} must use HTTPS", preset.downloadUrl.startsWith("https://"))
            assertTrue("Preset ${preset.id} must be tar.bz2", preset.downloadUrl.endsWith(".tar.bz2"))
        }
    }

    @Test
    fun catalogIncludesCake5MultiSpeakerAndMaiLinh() {
        val cake = VietnameseVoiceCatalog.presetById("cake5-v4-int8")
        assertNotNull(cake)
        assertTrue(cake!!.recommended)
        assertTrue(cake.speakers.size == 5)
        assertTrue(VietnameseVoiceCatalog.isSpeakerMale("cake5-v4-int8", 2))
        assertFalse(VietnameseVoiceCatalog.isSpeakerMale("cake5-v4-int8", 4))

        val maiLinh = VietnameseVoiceCatalog.presetById("mailinh-int8")
        assertNotNull(maiLinh)
        assertTrue(maiLinh!!.speakers.isEmpty())
        assertFalse(VietnameseVoiceCatalog.isSpeakerMale("mailinh-int8", 0))
    }

    @Test
    fun archiveFilterSkipsEspeakDataAndKeepsModelFiles() {
        assertTrue(VietnameseVoiceStorage.shouldExtractArchiveEntry("vits-piper-vi_VN-vais1000-medium-int8/vi_VN-vais1000-medium.onnx"))
        assertTrue(VietnameseVoiceStorage.shouldExtractArchiveEntry("vits-piper-vi_VN-vais1000-medium-int8/tokens.txt"))
        assertTrue(VietnameseVoiceStorage.shouldExtractArchiveEntry("vits-piper-vi_VN-vais1000-medium-int8/vi_VN-vais1000-medium.onnx.json"))
        assertFalse(VietnameseVoiceStorage.shouldExtractArchiveEntry("vits-piper-vi_VN-vais1000-medium-int8/espeak-ng-data/vi_dict"))
        assertFalse(VietnameseVoiceStorage.shouldExtractArchiveEntry("espeak-ng-data/phontab"))
        assertFalse(VietnameseVoiceStorage.shouldExtractArchiveEntry("../evil.onnx"))
        assertFalse(VietnameseVoiceStorage.shouldExtractArchiveEntry("vits-piper-vi/MODEL_CARD"))
    }

    @Test
    fun sharedFilterExtractsOnlyFstFiles() {
        assertTrue(VietnameseVoiceStorage.shouldExtractSharedEntry("vietnamese-tn/vietnamese_tn.fst"))
        assertFalse(VietnameseVoiceStorage.shouldExtractSharedEntry("vietnamese-tn/README.md"))
        assertFalse(VietnameseVoiceStorage.shouldExtractSharedEntry("../escape.fst"))
    }

    @Test
    fun resolveSafeArchiveTargetBlocksTraversal() {
        val tempDir = Files.createTempDirectory("pipo-voice-test").toFile()
        try {
            assertNotNull(VietnameseVoiceStorage.resolveSafeArchiveTarget(tempDir, "tokens.txt"))
            assertNotNull(VietnameseVoiceStorage.resolveSafeArchiveTarget(tempDir, "model.onnx"))
            assertNull(VietnameseVoiceStorage.resolveSafeArchiveTarget(tempDir, "../evil.onnx"))
            assertNull(VietnameseVoiceStorage.resolveSafeArchiveTarget(tempDir, "/etc/passwd"))
            assertNull(VietnameseVoiceStorage.resolveSafeArchiveTarget(tempDir, ""))
            val target = VietnameseVoiceStorage.resolveSafeArchiveTarget(tempDir, "model.onnx")!!
            assertTrue(target.canonicalPath.startsWith(tempDir.canonicalPath + File.separator))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
