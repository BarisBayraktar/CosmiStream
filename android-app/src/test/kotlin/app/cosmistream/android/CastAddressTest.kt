package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CastAddressTest {
    @Test
    fun typedAddressesAreSplit() {
        assertEquals("192.168.1.20" to null, CastAddress.parse("192.168.1.20"))
        assertEquals("192.168.1.20" to 8009, CastAddress.parse("http://192.168.1.20:8009/"))
        assertEquals("fd00::1" to null, CastAddress.parse("fd00::1"))
        assertEquals("fd00::1" to 46899, CastAddress.parse("[fd00::1]:46899"))
    }

    @Test
    fun onlyLocalNetworkAddressesAreAccepted() {
        for (ok in listOf("10.0.0.5", "172.16.4.1", "172.31.255.254", "192.168.1.20", "169.254.3.4", "127.0.0.1",
                "fd12:3456::1", "fc00::2", "fe80::1", "::1")) {
            assertNotNull(ok, CastAddress.resolveLocal(ok))
        }
        for (no in listOf("8.8.8.8", "172.32.0.1", "100.64.0.1", "0.0.0.0", "224.0.0.251", "2001:4860:4860::8888",
                "fec0::1", "::ffff:8.8.8.8")) {
            assertNull(no, CastAddress.resolveLocal(no))
        }
    }
}
