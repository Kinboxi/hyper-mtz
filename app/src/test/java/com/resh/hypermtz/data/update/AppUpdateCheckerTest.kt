package com.resh.hypermtz.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {
    @Test
    fun versionComparisonWorks() {
        assertTrue(AppUpdateChecker.isNewerVersion("1.2.0", "1.1.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v2.0.0", "1.9.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.1", "1.1.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1.0", "1.1.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.0.9", "1.1.0"))
    }

    @Test
    fun parsesSignedApkOverUnsigned() {
        val sample = """
            {
              "tag_name": "v1.3.0",
              "html_url": "https://github.com/Kinboxi/hyper-mtz/releases/tag/v1.3.0",
              "assets": [
                {"name": "app-release-unsigned.apk", "browser_download_url": "https://example.com/unsigned.apk"},
                {"name": "HyperMTZ-v1.3.0.apk", "browser_download_url": "https://example.com/signed.apk"}
              ]
            }
        """.trimIndent()
        val info = AppUpdateChecker.parseReleaseJson(sample, "1.2.0")
        assertTrue(info.hasUpdate)
        assertEquals("1.3.0", info.latestVersion)
        assertEquals("https://example.com/signed.apk", info.downloadUrl)
    }
}
