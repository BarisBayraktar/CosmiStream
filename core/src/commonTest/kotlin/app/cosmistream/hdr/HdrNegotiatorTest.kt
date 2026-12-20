package app.cosmistream.hdr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HdrNegotiatorTest {
    private val hdr10Caps = HdrCapabilities(setOf(HdrFormat.SDR, HdrFormat.HDR10))
    private val sdrOnlyCaps = HdrCapabilities(setOf(HdrFormat.SDR))

    @Test
    fun sdrAlwaysOutputsSdrWithoutToneMapping() {
        val d = HdrNegotiator.choose(HdrFormat.SDR, hdr10Caps, HdrPolicy.AUTO)
        assertEquals(HdrFormat.SDR, d.output)
        assertFalse(d.toneMapped)
    }

    @Test
    fun toneMapPolicyForcesToneMappingEvenForDvWhenHdr10Supported() {
        val dv = HdrNegotiator.choose(HdrFormat.DOLBY_VISION, hdr10Caps, HdrPolicy.TONE_MAP)
        assertEquals(HdrFormat.SDR, dv.output)
        assertTrue(dv.toneMapped)

        val hdr10Plus = HdrNegotiator.choose(HdrFormat.HDR10_PLUS, hdr10Caps, HdrPolicy.TONE_MAP)
        assertEquals(HdrFormat.SDR, hdr10Plus.output)
        assertTrue(hdr10Plus.toneMapped)
    }

    @Test
    fun passthroughPolicyForcesSourceFormat() {
        val d = HdrNegotiator.choose(HdrFormat.DOLBY_VISION, sdrOnlyCaps, HdrPolicy.PASSTHROUGH)
        assertEquals(HdrFormat.DOLBY_VISION, d.output)
        assertFalse(d.toneMapped)
    }

    @Test
    fun autoFallsBackFromDolbyVisionToHdr10WhenSupported() {
        val d = HdrNegotiator.choose(HdrFormat.DOLBY_VISION, hdr10Caps, HdrPolicy.AUTO)
        assertEquals(HdrFormat.HDR10, d.output)
        assertFalse(d.toneMapped)
    }

    @Test
    fun autoToneMapsToSdrWhenDisplayIsSdrOnly() {
        val d = HdrNegotiator.choose(HdrFormat.HDR10, sdrOnlyCaps, HdrPolicy.AUTO)
        assertEquals(HdrFormat.SDR, d.output)
        assertTrue(d.toneMapped)
    }

    @Test
    fun forceSdrToneMapsHdrContent() {
        val d = HdrNegotiator.choose(HdrFormat.HDR10, hdr10Caps, HdrPolicy.FORCE_SDR)
        assertEquals(HdrFormat.SDR, d.output)
        assertTrue(d.toneMapped)
    }
}
