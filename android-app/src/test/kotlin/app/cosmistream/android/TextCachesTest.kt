package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The names and sizes that are now cached or computed once come out as before. */
class TextCachesTest {

    @Test
    fun channelNamesAreCleanedOncePerChannel() {
        val c = IptvChannel("News (1080p) [Geo-blocked]", "", "u")
        repeat(2) {
            assertEquals("News", c.cleanName)
            assertEquals("1080p", c.resolution)
        }
        val bare = IptvChannel("[Not 24/7]", "", "u")
        repeat(2) {
            assertEquals("[Not 24/7]", bare.cleanName)
            assertNull(bare.resolution)
        }
        assertEquals("Other", c.copy(name = "Other (720p)").cleanName)
    }

    @Test
    fun searchNormalisation() {
        repeat(2) {
            assertEquals("isik tv 24", YouTubeEpisodes.normalize("IŞIK  TV-24"))
            assertEquals("cafe ete", YouTubeEpisodes.normalize("Café Été!"))
            assertEquals("plain ascii 7", YouTubeEpisodes.normalize(" Plain, ASCII (7) "))
        }
    }

    @Test
    fun stageBrands() {
        assertEquals(0, WebVideos.brandOf("National  Theatre Live: Fleabag"))
        assertEquals(4, WebVideos.brandOf("Opéra de Paris: Faust"))
        assertEquals(-1, WebVideos.brandOf("A documentary about NT Live"))
        assertEquals(-1, WebVideos.brandOf(null))
    }

    @Test
    fun cardImagesShrinkToTheFocusedCard() {
        // A 300 px card (320 wide step) with its focus pop, never smaller than that.
        val (w, h) = shrunkSize(500, 750, 300, 450)!!
        assertEquals(375 to 562, w to h)
        // Landscape art in a portrait card still covers its height.
        assertEquals(562, shrunkSize(1280, 720, 300, 450)!!.second)
        assertNull(shrunkSize(342, 513, 300, 450)) // never up, nor for a few pixels
        assertNull(shrunkSize(3840, 2160, 1280, 720)) // page art stays as decoded
        assertNull(shrunkSize(500, 750, 300, 0))
    }
}
