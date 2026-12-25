package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPictureHdrTest {
    private val uhd = listOf(
        Triple(3840, 2160, 60f), Triple(3840, 2160, 59.94f), Triple(3840, 2160, 50f),
        Triple(3840, 2160, 24f), Triple(3840, 2160, 23.976f), Triple(1920, 1080, 24f)
    )

    @Test fun filmPicksExactCinemaRate() {
        assertEquals(4, TvPicture.pickMode(3840, 2160, uhd, 23.976f))
        assertEquals(3, TvPicture.pickMode(3840, 2160, uhd, 24f))
    }

    @Test fun palAndNtscPickMultiples() {
        assertEquals(2, TvPicture.pickMode(3840, 2160, uhd, 25f))
        assertEquals(1, TvPicture.pickMode(3840, 2160, uhd, 29.97f))
        assertEquals(0, TvPicture.pickMode(3840, 2160, uhd, 30f))
    }

    @Test fun keepsResolutionAndSkipsUnknownRates() {
        assertNull(TvPicture.pickMode(3840, 2160, listOf(Triple(3840, 2160, 60f)), 23.976f))
        assertNull(TvPicture.pickMode(3840, 2160, uhd, 0f))
        assertEquals(5, TvPicture.pickMode(1920, 1080, uhd, 24f))
    }

    @Test fun hdrNamesAndCodecs() {
        assertTrue(Hdr.isHdrName("Dune.2021.2160p.UHD.BluRay.HDR10.HEVC"))
        assertTrue(Hdr.isHdrName("Planet Earth III 2160p HLG"))
        assertFalse(Hdr.isHdrName("Inception.2010.1080p.BluRay.x264"))
        assertTrue(Hdr.isHdrCodec("vp09.02.51.10.01.09.16.09.00"))
        assertTrue(Hdr.isHdrCodec("av01.0.12M.10.0.110.09.16.09.0"))
        assertFalse(Hdr.isHdrCodec("vp09.00.51.08"))
        assertFalse(Hdr.isHdrCodec("av01.0.08M.08"))
        assertFalse(Hdr.isHdrCodec("avc1.640028"))
    }
}
