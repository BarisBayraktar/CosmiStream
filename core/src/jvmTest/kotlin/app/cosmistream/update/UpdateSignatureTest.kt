package app.cosmistream.update

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateSignatureTest {
    private val message = "abc  x\n".toByteArray(Charsets.US_ASCII)
    private val signature =
        "yP+Aizf+XfSZ6KW8z7sUUo6YA22THrgbS3ts+ZW73FlvCu0B9fRRwcWeCIr9dSwWrzXq/PMpjIVsV6LUyegzBg==".toByteArray()

    @Test
    fun embeddedKeyVerifiesTestVector() {
        assertTrue(UpdateSignature.verify(message, signature))
        assertTrue(UpdateSignature.verify(message, "  ${String(signature)}\n".toByteArray()))
    }

    @Test
    fun flippedMessageOrSignatureByteFails() {
        for (i in message.indices) {
            val m = message.copyOf().also { it[i] = (it[i].toInt() xor 0x01).toByte() }
            assertFalse(UpdateSignature.verify(m, signature), "flipped message byte $i must fail")
        }
        val raw = java.util.Base64.getDecoder().decode(signature)
        raw[10] = (raw[10].toInt() xor 0x80).toByte()
        assertFalse(UpdateSignature.verify(message, java.util.Base64.getEncoder().encode(raw)))
        assertFalse(UpdateSignature.verify(message, ByteArray(0)))
        assertFalse(UpdateSignature.verify(message, "not base64 !!".toByteArray()))
        assertFalse(UpdateSignature.verify(message, java.util.Base64.getEncoder().encode(ByteArray(63))))
    }

    @Test
    fun sumsParsingAndLookup() {
        val h = "a".repeat(64)
        val sums = "$h  CosmiStream-x86_64.AppImage\n${"b".repeat(64)} *dist/app.apk\r\ngarbage line\n".toByteArray()
        val parsed = UpdateSignature.parseSums(sums)
        assertNotNull(parsed)
        assertEquals(h, parsed["CosmiStream-x86_64.AppImage"])
        assertEquals("b".repeat(64), parsed["app.apk"])
        assertNull(UpdateSignature.parseSums("$h  a\n${"c".repeat(64)}  a\n".toByteArray()))
        // Signature check gates the lookup.
        assertFailsWith<IllegalStateException> { UpdateSignature.expectedSha256(sums, signature, "app.apk") }
        // The signed test vector is not a real sums file (hash "abc" is not 64 hex chars).
        assertFailsWith<IllegalStateException> { UpdateSignature.expectedSha256(message, signature, "x") }
        assertTrue(UpdateSignature.hexEquals("ABCDEF", "abcdef"))
    }

    @Test
    fun assetDownloadsArePinnedToTheRepositoryReleases() {
        assertEquals(
            "https://codefloe.com/BarisBayraktar/CosmiStream/releases/download/",
            ReleaseUpdateChecker.releaseDownloadPrefix(URI(ReleaseUpdateChecker.DEFAULT_CODEFLOE_API_URL))
        )
        assertEquals(
            "https://github.com/BarisBayraktar/CosmiStream/releases/download/",
            ReleaseUpdateChecker.releaseDownloadPrefix(
                URI("https://api.github.com/repos/BarisBayraktar/CosmiStream/releases?per_page=10")
            )
        )
        val checker = ReleaseUpdateChecker()
        val ok = "https://codefloe.com/BarisBayraktar/CosmiStream/releases/download/v0.4.0/CosmiStream-x86_64.AppImage"
        assertTrue(checker.isPinnedAssetUrl(ok, "v0.4.0"))
        assertFalse(checker.isPinnedAssetUrl(ok, "v0.3.9"))
        assertFalse(checker.isPinnedAssetUrl("https://evil.example/BarisBayraktar/CosmiStream/releases/download/v0.4.0/a.AppImage", "v0.4.0"))
        assertFalse(checker.isPinnedAssetUrl("https://codefloe.com/Other/CosmiStream/releases/download/v0.4.0/a.AppImage", "v0.4.0"))
        assertFalse(checker.isPinnedAssetUrl("https://codefloe.com/BarisBayraktar/CosmiStream/releases/download/v0.4.0/../x/a", "v0.4.0"))
    }

    @Test
    fun preReleasesAreOptIn() {
        val json = """
            [
              { "tag_name": "v0.5.0-alpha.1", "prerelease": true, "assets": [] },
              { "tag_name": "v0.4.1-rc.1", "prerelease": false, "assets": [] },
              { "tag_name": "v0.4.2", "draft": true, "assets": [] },
              { "tag_name": "v0.4.0", "prerelease": false, "assets": [] }
            ]
        """.trimIndent()
        assertEquals("v0.4.0", ReleaseUpdateChecker.parseRelease(json)?.tagName)
        val pre = ReleaseUpdateChecker.parseRelease(json, includePrereleases = true)
        assertEquals("v0.5.0-alpha.1", pre?.tagName)
        assertTrue(pre!!.prerelease)
    }
}
