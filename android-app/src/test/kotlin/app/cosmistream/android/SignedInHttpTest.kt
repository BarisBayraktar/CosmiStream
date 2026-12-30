package app.cosmistream.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignedInHttpTest {
    @Test
    fun onlySignInHeadersAreSecret() {
        for (name in listOf("Authorization", "Cookie", "X-Emby-Token", "X-Emby-Authorization", "X-Api-Key")) assertTrue(isSignInHeader(name))
        for (name in listOf("Referer", "User-Agent", "Origin", "Accept", "Range")) assertFalse(isSignInHeader(name))
    }

    @Test
    fun signInStaysWithItsHost() {
        val given = "https://media.example.com/v/master.m3u8"
        assertTrue(mayGetSignIn(given, "https://MEDIA.example.com:443/v/seg1.ts"))
        assertTrue(mayGetSignIn("http://media.example.com/a", "https://media.example.com/a"))
        assertFalse(mayGetSignIn(given, "http://media.example.com/v/seg1.ts"))
        assertFalse(mayGetSignIn(given, "https://cdn.example.com/v/seg1.ts"))
        assertFalse(mayGetSignIn(given, "https://media.example.com:8443/v/seg1.ts"))
        assertFalse(mayGetSignIn(given, "not a url"))
    }
}
