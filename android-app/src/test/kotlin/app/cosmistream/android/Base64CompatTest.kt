package app.cosmistream.android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64

class Base64CompatTest {

    @Test
    fun matchesJavaUtilBase64UrlNoPadForAllLengths() {
        val rng = SecureRandom()
        val enc = Base64.getUrlEncoder().withoutPadding()
        for (len in listOf(0, 1, 2, 3, 4, 5, 18, 32, 48, 65, 100)) {
            val raw = ByteArray(len).also { rng.nextBytes(it) }
            val expected = enc.encodeToString(raw)
            val actual = Base64Compat.encodeUrlNoPad(raw)
            assertEquals("length=$len", expected, actual)
            assertArrayEquals("decode length=$len", raw, Base64Compat.decodeUrl(actual))
        }
    }

    @Test
    fun decodesPaddedAndStandardBase64Too() {
        val raw = "https://example.com/repo.json".toByteArray(Charsets.UTF_8)
        val padded = Base64.getUrlEncoder().encodeToString(raw)
        assertArrayEquals(raw, Base64Compat.decodeUrl(padded))
        val std = Base64.getEncoder().encodeToString(raw)
        assertArrayEquals(raw, Base64Compat.decodeUrl(std))
    }
}
