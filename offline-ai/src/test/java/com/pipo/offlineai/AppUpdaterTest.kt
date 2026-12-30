package com.pipo.offlineai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun isNewerVersionComparesNumericSegmentsAndPrefixes() {
        assertTrue(isNewerVersion("v1.2", "1.1"))
        assertTrue(isNewerVersion("1.10", "1.2"))
        assertTrue(isNewerVersion("1.1.1", "1.1"))
        assertTrue(isNewerVersion("V2.0.0+42", "1.9.9"))
        assertFalse(isNewerVersion("1.1", "v1.1"))
        assertFalse(isNewerVersion("1.1.0", "1.1"))
        assertFalse(isNewerVersion("1.0", "1.1"))
    }

    @Test
    fun isNewerVersionHandlesPrereleaseAndInvalidInputs() {
        assertTrue(isNewerVersion("1.2", "1.2-beta"))
        assertFalse(isNewerVersion("1.2-beta", "1.2"))
        assertFalse(isNewerVersion("", "1.1"))
        assertFalse(isNewerVersion("not-a-version", "1.1"))
        assertFalse(isNewerVersion("1.2", "unknown"))
    }

    @Test
    fun parseLatestReleaseJsonReadsSingleApkAndSha256() {
        val sha = "a".repeat(64)
        val json = """
            {
              "tag_name": "v1.2",
              "name": "My Pipo 1.2",
              "body": "Sửa lỗi nhỏ.\nSHA256: $sha",
              "html_url": "https://github.com/thanhson251189/my-Pipo/releases/tag/v1.2",
              "assets": [
                {
                  "name": "MyPipo-v1.2.apk",
                  "browser_download_url": "https://github.com/thanhson251189/my-Pipo/releases/download/v1.2/MyPipo-v1.2.apk",
                  "size": 12345678
                }
              ]
            }
        """.trimIndent()

        val release = parseLatestReleaseJson(json).getOrThrow()
        assertEquals("v1.2", release.tagName)
        assertEquals("My Pipo 1.2", release.title)
        assertEquals("MyPipo-v1.2.apk", release.apkName)
        assertEquals(12345678L, release.apkSizeBytes)
        assertEquals(sha, release.expectedSha256)
    }

    @Test
    fun parseLatestReleaseJsonPrefersMatchingAbiReleaseApk() {
        val json = """
            {
              "tag_name": "v1.3",
              "name": "My Pipo 1.3",
              "body": "New update",
              "html_url": "https://github.com/thanhson251189/my-Pipo/releases/tag/v1.3",
              "assets": [
                {
                  "name": "my-pipo-debug.apk",
                  "browser_download_url": "https://github.com/thanhson251189/my-Pipo/releases/download/v1.3/my-pipo-debug.apk",
                  "size": 100
                },
                {
                  "name": "my-pipo-arm64-v8a-release.apk",
                  "browser_download_url": "https://github.com/thanhson251189/my-Pipo/releases/download/v1.3/my-pipo-arm64-v8a-release.apk",
                  "size": 200
                }
              ]
            }
        """.trimIndent()

        val release = parseLatestReleaseJson(json, preferredAbi = "arm64-v8a").getOrThrow()
        assertEquals("my-pipo-arm64-v8a-release.apk", release.apkName)
        assertNull(release.expectedSha256)
    }

    @Test
    fun parseLatestReleaseJsonFailsWithoutHttpsApkOrOnMalformedJson() {
        val noApk = """{"tag_name":"v1.2","assets":[{"name":"notes.txt","browser_download_url":"https://example.com/notes.txt","size":10}]}"""
        assertTrue(parseLatestReleaseJson(noApk).isFailure)

        val httpApk = """{"tag_name":"v1.2","assets":[{"name":"app.apk","browser_download_url":"http://example.com/app.apk","size":10}]}"""
        assertTrue(parseLatestReleaseJson(httpApk).isFailure)

        assertTrue(parseLatestReleaseJson("{broken").isFailure)
    }

    @Test
    fun sanitizeApkNameRemovesPathTraversalAndEnforcesExtension() {
        assertEquals("My_Pipo_1.2.apk", sanitizeApkName("../../My Pipo 1.2.apk"))
        assertEquals("update.apk", sanitizeApkName("update"))
        assertEquals("my-pipo-update.apk", sanitizeApkName("///"))
    }
}
