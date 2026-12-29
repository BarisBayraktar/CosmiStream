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
        assertTrue(UpdateSignature.verifyAnywhere(message, signature))
        assertFalse(UpdateSignature.verifyAnywhere(message + 10, signature))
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

    @Test
    fun versionLine() {
        val h = "a".repeat(64)
        val sums = "# CosmiStream 0.7.3\n$h  CosmiStream.apk\n".toByteArray()
        assertEquals("0.7.3", UpdateSignature.signedVersion(sums))
        assertEquals(mapOf("CosmiStream.apk" to h), UpdateSignature.parseSums(sums))
        assertNull(UpdateSignature.signedVersion("$h  # CosmiStream 0.7.3\n".toByteArray()))
    }

    @Test
    fun ownEd25519AgreesWithTheJdk() {
        val gen = java.security.KeyPairGenerator.getInstance("Ed25519")
        val rnd = java.util.Random(7)
        val order = java.math.BigInteger.ONE.shiftLeft(252) + java.math.BigInteger("27742317777372353535851937790883648493")
        repeat(60) { n ->
            val kp = gen.generateKeyPair()
            val key = kp.public.encoded.let { it.copyOfRange(it.size - 32, it.size) }
            val msg = ByteArray(n * 3).also { rnd.nextBytes(it) }
            val sig = java.security.Signature.getInstance("Ed25519").run { initSign(kp.private); update(msg); sign() }
            assertTrue(Ed25519.verify(key, msg, sig))
            assertFalse(Ed25519.verify(key, msg + 1, sig))
            val i = rnd.nextInt(64)
            assertFalse(Ed25519.verify(key, msg, sig.copyOf().also { it[i] = (it[i].toInt() xor (1 shl rnd.nextInt(8))).toByte() }))
            // The same signature with S + L is a forgery-by-malleability and must not pass.
            val s = java.math.BigInteger(1, sig.copyOfRange(32, 64).reversedArray()) + order
            val big = s.toByteArray()
            val high = sig.copyOf().also { for (j in 0 until 32) it[32 + j] = if (j < big.size) big[big.size - 1 - j] else 0 }
            assertFalse(Ed25519.verify(key, msg, high))
        }
        assertFalse(Ed25519.verify(ByteArray(32) { -1 }, ByteArray(0), ByteArray(64)))
    }

    @Test
    fun rfc8032Vector() {
        fun hex(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        assertTrue(Ed25519.verify(hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c"), hex("72"),
            hex("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")))
    }
}
