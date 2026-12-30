package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class OfflineSttStorageTest {

    @Test
    fun catalogUsesHttpsAndCoversBilingualAndVietnamesePresets() {
        assertTrue(OfflineSttCatalog.SILERO_VAD_URL.startsWith("https://"))
        assertTrue(OfflineSttCatalog.presets.isNotEmpty())
        assertTrue(OfflineSttCatalog.presets.all { it.downloadUrl.startsWith("https://") })
        assertTrue(OfflineSttCatalog.presets.any { it.supportsEnglish && it.supportsVietnamese })
        assertTrue(OfflineSttCatalog.presets.any { !it.supportsEnglish && it.supportsVietnamese })
    }

    @Test
    fun archiveSafetyAndEntryFiltering() {
        assertFalse(OfflineSttStorage.isSafeArchiveEntry("../evil.onnx"))
        assertFalse(OfflineSttStorage.isSafeArchiveEntry("/etc/passwd"))
        assertFalse(OfflineSttStorage.isSafeArchiveEntry("folder/../../escape.onnx"))
        assertTrue(OfflineSttStorage.isSafeArchiveEntry("sherpa-onnx-whisper-tiny/tiny-encoder.int8.onnx"))

        assertFalse(OfflineSttStorage.shouldExtractSttEntry("model/test_wavs/0.wav"))
        assertFalse(OfflineSttStorage.shouldExtractSttEntry("model/README.md"))
        assertFalse(OfflineSttStorage.shouldExtractSttEntry("model/notes.txt"))
        assertTrue(OfflineSttStorage.shouldExtractSttEntry("model/tiny-tokens.txt"))
        assertTrue(OfflineSttStorage.shouldExtractSttEntry("model/tiny-encoder.int8.onnx"))
        assertTrue(OfflineSttStorage.shouldExtractSttEntry("model/bpe.model"))
    }

    @Test
    fun pruneFp32DuplicatesRemovesWhisperFp32ButKeepsZipformerDecoder() {
        val dir = Files.createTempDirectory("stt-prune-test").toFile()
        try {
            val encFp32 = dir.resolve("tiny-encoder.onnx").apply { writeBytes(ByteArray(32)) }
            val encInt8 = dir.resolve("tiny-encoder.int8.onnx").apply { writeBytes(ByteArray(16)) }
            val decFp32 = dir.resolve("decoder.onnx").apply { writeBytes(ByteArray(32)) }
            val joinInt8 = dir.resolve("joiner.int8.onnx").apply { writeBytes(ByteArray(16)) }

            OfflineSttStorage.pruneFp32Duplicates(dir)

            assertFalse(encFp32.exists())
            assertTrue(encInt8.exists())
            assertTrue("Zipformer decoder.onnx has no int8 sibling so it must stay", decFp32.exists())
            assertTrue(joinInt8.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resolveModelFilesInDirMatchesWhisperAndZipformerLayouts() {
        val whisperDir = Files.createTempDirectory("stt-whisper-test").toFile()
        val zipDir = Files.createTempDirectory("stt-zip-test").toFile()
        try {
            whisperDir.resolve("tiny-encoder.int8.onnx").writeBytes(ByteArray(10))
            whisperDir.resolve("tiny-decoder.int8.onnx").writeBytes(ByteArray(10))
            whisperDir.resolve("tiny-tokens.txt").writeText("a 0\n")

            val whisper = OfflineSttStorage.resolveModelFilesInDir(whisperDir, OfflineSttEngineType.WHISPER)
            assertNotNull(whisper)
            assertNull(whisper!!.joinerPath)
            assertTrue(whisper.encoderPath.endsWith("tiny-encoder.int8.onnx"))

            zipDir.resolve("encoder.int8.onnx").writeBytes(ByteArray(10))
            zipDir.resolve("decoder.onnx").writeBytes(ByteArray(10))
            zipDir.resolve("tokens.txt").writeText("b 0\n")
            assertNull("Transducer without joiner must be rejected", OfflineSttStorage.resolveModelFilesInDir(zipDir, OfflineSttEngineType.TRANSDUCER))

            zipDir.resolve("joiner.int8.onnx").writeBytes(ByteArray(10))
            val zip = OfflineSttStorage.resolveModelFilesInDir(zipDir, OfflineSttEngineType.TRANSDUCER)
            assertNotNull(zip)
            assertNotNull(zip!!.joinerPath)
            assertEquals("joiner.int8.onnx", zipDir.resolve(zip.joinerPath!!).name)
        } finally {
            whisperDir.deleteRecursively()
            zipDir.deleteRecursively()
        }
    }
}
