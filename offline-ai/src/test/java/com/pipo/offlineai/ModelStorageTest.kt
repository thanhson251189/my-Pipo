package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelStorageTest {

    @Test
    fun sanitizeFileName_stripsTraversalAndUnsafeChars() {
        assertEquals("my_model.litertlm", ModelStorage.sanitizeFileName("../../evil/my model.litertlm"))
        assertEquals("model.litertlm", ModelStorage.sanitizeFileName("   "))
        assertEquals("qwen.litertlm", ModelStorage.sanitizeFileName("qwen"))
        assertEquals("gemma-4_e2b.litertlm", ModelStorage.sanitizeFileName("dir\\gemma-4_e2b.litertlm"))
    }

    @Test
    fun isSupportedModelFile_acceptsOnlyNonEmptyLitertlmNames() {
        assertTrue(ModelStorage.isSupportedModelFile("Qwen2.5-1.5B.litertlm"))
        assertTrue(ModelStorage.isSupportedModelFile("model.LITERTLM"))
        assertFalse(ModelStorage.isSupportedModelFile(".litertlm"))
        assertFalse(ModelStorage.isSupportedModelFile("model.gguf"))
        assertFalse(ModelStorage.isSupportedModelFile("notes.txt"))
    }

    @Test
    fun formatSize_formatsBytesKilobytesMegabytesGigabytes() {
        assertEquals("512 B", ModelStorage.formatSize(512L))
        assertEquals("2 KB", ModelStorage.formatSize(2048L))
        assertEquals("10 MB", ModelStorage.formatSize(10L * 1024L * 1024L))
        assertEquals("1.50 GB", ModelStorage.formatSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun presets_haveUniqueIdsHttpsUrlsAndLitertlmExtensions() {
        val presets = OfflineModelCatalog.presets
        assertTrue(presets.isNotEmpty())
        assertEquals(presets.size, presets.map { it.id }.toSet().size)
        presets.forEach { preset ->
            assertTrue("Expected HTTPS URL for ${preset.id}", preset.downloadUrl.startsWith("https://"))
            assertTrue("Expected .litertlm file for ${preset.id}", ModelStorage.isSupportedModelFile(preset.fileName))
            assertTrue("Expected positive size for ${preset.id}", preset.approxSizeMb > 0)
        }
        assertTrue("Expected at least one lightweight <=500 MB preset", presets.any { it.approxSizeMb <= 500 })
        assertTrue("Expected at least one vision-capable preset", presets.any { it.supportsVision })
    }

    @Test
    fun shouldAllowGpu_blocksLargeModelsOnEightGbDevicesAndAllowsSmallOrHighRam() {
        val ram8Gb = 8L * 1024L * 1024L * 1024L
        val ram12Gb = 12L * 1024L * 1024L * 1024L
        val smallQ4 = 388L * 1024L * 1024L
        val mediumQ4 = 932L * 1024L * 1024L
        val largeQ8 = 1524L * 1024L * 1024L

        assertTrue(LiteRtLmEngine.shouldAllowGpu(smallQ4, ram8Gb))
        assertTrue(LiteRtLmEngine.shouldAllowGpu(mediumQ4, ram8Gb))
        assertFalse(LiteRtLmEngine.shouldAllowGpu(largeQ8, ram8Gb))
        assertTrue(LiteRtLmEngine.shouldAllowGpu(largeQ8, ram12Gb))
        assertTrue(LiteRtLmEngine.shouldAllowGpu(largeQ8, 0L))
    }
}
