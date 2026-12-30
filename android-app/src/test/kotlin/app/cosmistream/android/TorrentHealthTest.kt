package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentHealthTest {
    private fun level(peers: Int, rate: Int, needed: Double = 1_000_000.0, ahead: Double = 0.0, progress: Float = 0.1f) =
        TorrentHealth.level(TorrentStreamer.Status("Streaming", peers, rate, 100, progress = progress), needed, ahead)

    @Test
    fun levelsAreTheDesktopOnes() {
        assertEquals(0, level(0, 0))
        assertEquals(4, level(0, 0, progress = 1f))
        assertEquals(4, level(25, 0, needed = 0.0))
        assertEquals(1, level(3, 0, needed = 0.0))
        assertEquals(4, level(30, 2_000_000))
        assertEquals(2, level(30, 0))
        assertEquals(3, level(30, 0, ahead = 60.0))
        assertEquals(1, level(1, 0))
        assertEquals(3, level(4, 1_200_000)) // 2.5 rounds up, as Math.round does
    }

    @Test
    fun pictureLine() {
        val p = TorrentHealth.Picture("pq", "bt.2020", 1000.0)
        assertNull(TorrentHealth.hdr(TorrentHealth.Picture(), false))
        assertEquals("SDR · BT.709 · bt.1886", TorrentHealth.hdr(TorrentHealth.Picture("bt.1886", "bt.709"), false))
        assertEquals("HDR10 (PQ) · BT.2020 · 1000 nits · output unknown", TorrentHealth.hdr(p, false))
        assertEquals("Dolby Vision · BT.2020 · 1000 nits · tone mapped to SDR (203 nits)",
            TorrentHealth.hdr(p.copy(outGamma = "bt.1886", outNits = 203.0), true))
        assertEquals("Downloading metadata", TorrentHealth.state("DOWNLOADING_METADATA"))
    }
}
