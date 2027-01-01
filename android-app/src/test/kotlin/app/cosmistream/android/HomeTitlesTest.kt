package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeTitlesTest {
    @Test
    fun readsTvMaze() {
        val s = HomeTitles.parseShow("""{"name":"Çırak","language":"Turkish","officialSite":null}""")!!
        assertEquals("Çırak", s.title)
        assertEquals("Turkish", s.language)
        assertNull(HomeTitles.tabiiId(s.officialSite))
    }

    @Test
    fun findsTabiisId() {
        assertEquals("433523", HomeTitles.tabiiId("https://www.tabii.com/tr/browse/154830_134666?dt=433523"))
        assertEquals("433523", HomeTitles.tabiiId("https://www.tabii.com/tr/detail/433523/cirak"))
        assertNull(HomeTitles.tabiiId("https://example.com/?u=https://www.tabii.com/tr/detail/1"))
    }

    @Test
    fun readsTabiisPlot() {
        assertEquals("Bir \"çırak\".", HomeTitles.parsePlot("<script id=\"__NEXT_DATA__\" type=\"application/json\">" +
            """{"props":{"pageProps":{"data":{"description":"Bir \"çırak\"."}}}}</script>"""))
        assertNull(HomeTitles.parsePlot("<html></html>"))
    }

    @Test
    fun episodesAreCountedWithinTheirSeason() {
        val page = "<script id=\"__NEXT_DATA__\" type=\"application/json\">" + """{"props":{"pageProps":{"data":{"seasons":[
            {"seasonNumber":1,"episodes":[{"episodeNumber":1,"description":"Bir"}]},
            {"seasonNumber":2,"episodes":[{"episodeNumber":11,"description":"On bir"},{"episodeNumber":12}]}]}}}}</script>"""
        assertEquals(mapOf(1 to "On bir"), HomeTitles.parseEpisodePlots(page, 2))
        assertEquals(emptyMap<Int, String>(), HomeTitles.parseEpisodePlots(page, 3))
    }

    @Test
    fun theBestPlotIsShown() {
        val season = EpisodePlots.Season(mapOf(1 to "Yerel"), mapOf(2 to "English"))
        assertEquals("Yerel", season.of(1, "Cinemeta"))
        assertEquals("Cinemeta", season.of(2, "Cinemeta"))
        assertEquals("English", season.of(2, ""))
        assertEquals("", season.of(3, ""))
    }
}
