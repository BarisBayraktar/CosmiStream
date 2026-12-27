package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeTrackingTest {
    private val entries = listOf(
        AnimeTracking.Entry(1, 11, "TV", 25, 20130407),
        AnimeTracking.Entry(2, 22, "TV", 12, 20170401),
        AnimeTracking.Entry(3, 33, "MOVIE", 1, 20180101),
        AnimeTracking.Entry(4, 44, "TV", 10, 20180722)
    )

    @Test fun seasonIsItsEntry() = assertEquals(AnimeTracking.Target(entries[0], 3), AnimeTracking.target(entries, true, 1, 3))
    @Test fun absoluteNumberingRunsOn() = assertEquals(AnimeTracking.Target(entries[1], 5), AnimeTracking.target(entries, true, 1, 30))
    @Test fun thirdSeasonSkipsTheFilm() = assertEquals(AnimeTracking.Target(entries[3], 2), AnimeTracking.target(entries, true, 3, 2))
    @Test fun unknownSeason() = assertNull(AnimeTracking.target(entries, true, 5, 1))
    @Test fun film() = assertEquals(AnimeTracking.Target(entries[2], 1), AnimeTracking.target(entries, false, 1, 1))

    @Test fun callbackParams() {
        val p = AnimeTracking.params("cosmistream://anilist#access_token=abc.def&token_type=Bearer&expires_in=31536000")
        assertEquals("abc.def", p["access_token"])
        assertEquals("31536000", p["expires_in"])
        assertEquals("XYZ", AnimeTracking.params("cosmistream://mal?code=XYZ&state=s1")["code"])
        assertTrue(AnimeTracking.isCallback("cosmistream://mal?code=1"))
    }
}
