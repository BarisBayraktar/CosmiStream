package app.cosmistream.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtStreamProxyTest {
    @Test fun addressFamilyOfTheLink() {
        val base = "https://rr1.googlevideo.com/videoplayback?expire=1&"
        assertTrue(YtStreamProxy.issuedToV6(base + "ip=2001%3Adb8%3A%3A1&id=x"))
        assertFalse(YtStreamProxy.issuedToV6(base + "ip=192.0.2.7&id=x"))
        assertFalse(YtStreamProxy.issuedToV6(base + "id=x"))
    }
}
