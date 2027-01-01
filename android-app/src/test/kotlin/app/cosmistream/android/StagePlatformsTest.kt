package app.cosmistream.android

import app.cosmistream.android.StagePlatforms.GLOBE
import app.cosmistream.android.StagePlatforms.MARQUEE
import app.cosmistream.android.StagePlatforms.NATIONAL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StagePlatformsTest {
    @Test
    fun readsPageNames() {
        val xml = "<url><loc>https://x.org/fleabag</loc></url><url><loc>https://x.org/videos/fleabag-clip</loc></url><loc>https://x.org/a-b/</loc>"
        assertEquals(listOf("fleabag", "a-b"), StagePlatforms.pageNames(xml, "https://x.org/"))
    }

    @Test
    fun findsTheProduction() {
        val nt = listOf("audio-description-fleabag", "fleabag", "frankenstein-with-jonny-lee-miller")
        assertEquals("fleabag", StagePlatforms.match(NATIONAL, emptyList(), "Fleabag", 2019, nt))
        assertEquals("frankenstein-with-jonny-lee-miller", StagePlatforms.match(NATIONAL, emptyList(), "Frankenstein", 2011, nt))
        assertNull(StagePlatforms.match(NATIONAL, emptyList(), "Vanya", 2024, nt))
        val globe = listOf("globe-to-globe-julius-caesar-2012", "julius-caesar-2014")
        assertEquals("julius-caesar-2014", StagePlatforms.match(GLOBE, emptyList(), "Julius Caesar", 2015, globe))
        assertNull(StagePlatforms.match(GLOBE, emptyList(), "Julius Caesar", 2024, globe))
        val mq = listOf("new-adventures-matthew-bournes-nutcracker-interview-with-x", "new-adventures-matthew-bournes-nutcracker",
            "royal-ballet-the-nutcracker-2016")
        assertEquals("new-adventures-matthew-bournes-nutcracker", StagePlatforms.match(MARQUEE, listOf("matthew-bournes"), "Nutcracker!", 2022, mq))
        assertNull(StagePlatforms.match(MARQUEE, listOf("royal-ballet"), "The Nutcracker", 2024, mq))
    }
}
