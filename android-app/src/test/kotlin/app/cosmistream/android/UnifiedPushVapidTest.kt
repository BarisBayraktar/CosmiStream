package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class UnifiedPushVapidTest {

    // Matches UnifiedPush 3.x connector's VAPID_REGEX for P-256 uncompressed public keys
    private val unifiedPushVapidRegex = Regex("^B[A-Za-z0-9_-]{86}$")

    @Test
    fun generatedP256VapidKeyMatchesUnifiedPushFormat() {
        repeat(10) {
            val key = ReleaseNotifications.generateP256VapidPublicKey()
            assertEquals(87, key.length)
            assertTrue("Expected key to match UnifiedPush VAPID_REGEX: $key", unifiedPushVapidRegex.matches(key))
            assertEquals(key, ReleaseNotifications.normalizeVapid(key))
            val decoded = Base64.getUrlDecoder().decode(key)
            assertEquals(65, decoded.size)
            assertEquals(0x04.toByte(), decoded[0])
        }
    }

    @Test
    fun normalizeVapidConvertsStandardBase64AndRejectsInvalid() {
        val raw = ByteArray(65) { i -> if (i == 0) 0x04 else ((i * 37) and 0xFF).toByte() }
        val stdB64 = Base64.getEncoder().encodeToString(raw) // contains + / =
        val normalized = ReleaseNotifications.normalizeVapid("  $stdB64  ")
        assertNotNull(normalized)
        assertTrue(unifiedPushVapidRegex.matches(normalized!!))
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(raw), normalized)

        assertNull(ReleaseNotifications.normalizeVapid(null))
        assertNull(ReleaseNotifications.normalizeVapid(""))
        assertNull(ReleaseNotifications.normalizeVapid("too-short"))
        assertNull(ReleaseNotifications.normalizeVapid("A" + "a".repeat(86))) // doesn't start with B (0x04)
    }

    @Test
    fun mpvShadersCatalogMatchesDesktopGroupsAndPresets() {
        assertEquals(6, MpvShaders.GROUPS.size)
        assertEquals(18, MpvShaders.PRESETS.size)
        assertEquals(MpvShaders.PRESETS.size, MpvShaders.PRESETS.map { it.id }.toSet().size)
        assertTrue(MpvShaders.byId("off").isBypass)
        assertTrue(MpvShaders.byId("unknown_id").isBypass)
        assertTrue(MpvShaders.PRESETS.all { it.group in MpvShaders.GROUPS })
    }
}
