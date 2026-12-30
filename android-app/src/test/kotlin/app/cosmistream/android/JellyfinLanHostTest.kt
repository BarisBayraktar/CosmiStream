package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinLanHostTest {
    @Test
    fun onlyHomeNetworkHostsCountAsLan() {
        for (h in listOf("192.168.1.10", "10.0.0.2", "172.16.0.1", "127.0.0.1", "[fe80::1]", "fd00::5", "::1",
            "localhost", "nas", "jellyfin.local", "media.home.arpa", "box.lan")) {
            assertTrue(h, JellyfinClient.isLikelyLanHost(h))
        }
        for (h in listOf("10.example.com", "192.168.example.org", "134744072", "0x8080808", "8.8.8.8", "[2001:4860:4860::8888]",
            "2606:4700::1111", "example.com")) {
            assertFalse(h, JellyfinClient.isLikelyLanHost(h))
        }
    }

    @Test
    fun schemeFollowsTheHost() {
        assertEquals("http://192.168.1.10:8096", JellyfinClient.normalizeServer("192.168.1.10:8096"))
        assertEquals("https://10.example.com", JellyfinClient.normalizeServer("10.example.com"))
        assertEquals("https://[2606:4700::1111]:8096", JellyfinClient.normalizeServer("[2606:4700::1111]:8096"))
    }
}
