package app.cosmistream.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoUpdaterTest {
    @Test
    fun semVerComparesPreReleasesAndVersionsProperly() {
        assertTrue(ReleaseAssetMatcher.isNewer("0.1.0-alpha", "0.1.0"))
        assertTrue(ReleaseAssetMatcher.isNewer("0.1.0-alpha", "v0.2.0"))
        assertTrue(ReleaseAssetMatcher.isNewer("0.1.0", "0.1.1"))
        assertTrue(ReleaseAssetMatcher.isNewer("0.9.9", "1.0.0"))
        assertFalse(ReleaseAssetMatcher.isNewer("0.2.0", "0.1.0-alpha"))
        assertFalse(ReleaseAssetMatcher.isNewer("0.1.0-alpha", "0.1.0-alpha"))
        // SemVer pre-release identifiers: prefix < longer, numeric parts compared as numbers.
        assertTrue(ReleaseAssetMatcher.isNewer("0.1.0-alpha", "v0.1.0-alpha.1"))
        assertTrue(ReleaseAssetMatcher.isNewer("0.1.0-alpha.9", "0.1.0-alpha.10"))
        assertTrue(ReleaseAssetMatcher.isNewer("0.1.0-alpha.2", "0.1.0-beta"))
        assertFalse(ReleaseAssetMatcher.isNewer("0.1.0-alpha.1", "0.1.0-alpha"))
        assertFalse(ReleaseAssetMatcher.isNewer("0.1.0", "0.1.0-alpha.1"))
    }

    @Test
    fun assetMatcherSelectsHttpsAssetsPerPlatform() {
        val assets = listOf(
            ReleaseAsset("CosmiStream-x86_64.AppImage", "https://codefloe.com/dl/CosmiStream-x86_64.AppImage"),
            ReleaseAsset("CosmiStream-x86_64.flatpak", "https://codefloe.com/dl/CosmiStream-x86_64.flatpak"),
            ReleaseAsset("CosmiStream-debug.apk", "https://codefloe.com/dl/CosmiStream-debug.apk"),
            ReleaseAsset("insecure.apk", "http://evil.example/insecure.apk")
        )
        assertEquals("CosmiStream-x86_64.AppImage", ReleaseAssetMatcher.selectAsset(assets, UpdatePlatform.LINUX_APPIMAGE)?.name)
        assertEquals("CosmiStream-x86_64.flatpak", ReleaseAssetMatcher.selectAsset(assets, UpdatePlatform.LINUX_FLATPAK)?.name)
        assertEquals("CosmiStream-debug.apk", ReleaseAssetMatcher.selectAsset(assets, UpdatePlatform.ANDROID_APK)?.name)

        val insecureOnly = listOf(ReleaseAsset("bad.apk", "http://example.com/bad.apk"))
        assertNull(ReleaseAssetMatcher.selectAsset(insecureOnly, UpdatePlatform.ANDROID_APK))
    }

    @Test
    fun releaseParserReadsForgejoAndGitHubReleaseJson() {
        val sample = """
            {
              "tag_name": "v0.2.0",
              "name": "CosmiStream 0.2.0",
              "body": "New Nuvio-style UI & Auto-Update",
              "html_url": "https://codefloe.com/BarisBayraktar/CosmiStream/releases/tag/v0.2.0",
              "assets": [
                {
                  "name": "CosmiStream-x86_64.AppImage",
                  "browser_download_url": "https://codefloe.com/BarisBayraktar/CosmiStream/releases/download/v0.2.0/CosmiStream-x86_64.AppImage",
                  "size": 45000000
                }
              ]
            }
        """.trimIndent()
        val release = ReleaseUpdateChecker.parseRelease(sample)
        assertNotNull(release)
        assertEquals("0.2.0", release.version)
        assertEquals("v0.2.0", release.tagName)
        assertEquals(1, release.assets.size)
        assertEquals(45_000_000L, release.assets[0].sizeBytes)
        // The release list endpoint (newest first) is parsed from its first entry.
        assertEquals("v0.2.0", ReleaseUpdateChecker.parseRelease("[$sample]")?.tagName)
        assertNull(ReleaseUpdateChecker.parseRelease("[]"))
    }
}
