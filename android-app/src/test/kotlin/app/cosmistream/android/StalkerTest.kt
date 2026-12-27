package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StalkerTest {
    @Test fun portalNormalisesAddressAndMac() {
        val p = Stalker.portal("portal.example:8080/c/", "00-1a-79-12-34-56")!!
        assertEquals("http://portal.example:8080/c", p.url)
        assertEquals("00:1A:79:12:34:56", p.mac)
        assertEquals(p, Stalker.parse(p.pref))
    }

    @Test fun rejectsBadInput() {
        assertNull(Stalker.portal("portal.example", "12345"))
        assertNull(Stalker.portal("", "00:1A:79:12:34:56"))
        assertNull(Stalker.parse("http://portal.example/get.php"))
    }

    @Test fun placeholder() {
        assertTrue(Stalker.isPlaceholder("http://stalker.invalid/x/y"))
    }
}
