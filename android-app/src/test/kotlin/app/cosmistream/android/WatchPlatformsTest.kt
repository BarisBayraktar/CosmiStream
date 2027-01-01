package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPlatformsTest {
    @Test
    fun oneServiceIsListedOnce() {
        assertTrue(WatchPlatforms.same("Netflix", "Netflix Standard with Ads"))
        assertTrue(WatchPlatforms.same("Disney Plus", "Disney+"))
        assertFalse(WatchPlatforms.same("HBO Max", "Hulu"))
        val names = listOf("Netflix", "netflix basic with Ads", "", "tabii").map { WatchPlatforms.Platform(it, "") }
        assertEquals(listOf("Netflix", "tabii"), WatchPlatforms.merge(names).map { it.name })
    }

    @Test
    fun iconsAreFoundByAnySpelling() {
        for (s in StagePlatforms.SERVICES) assertTrue(s.name, s.icon.startsWith("https://"))
        assertEquals(WatchPlatforms.Platform("Disney+", "").icon, WatchPlatforms.Platform("Disney Plus", "").icon)
        assertEquals("https://x/l.png", WatchPlatforms.Platform("Some Service", "", "https://x/l.png").icon)
    }

    @Test
    fun readsTheServiceOfASeries() {
        assertEquals("tabii", HomeTitles.parseShow("""{"name":"Çırak","webChannel":{"name":"tabii"}}""")!!.webChannel)
        assertEquals("", HomeTitles.parseShow("""{"name":"Breaking Bad","webChannel":null}""")!!.webChannel)
    }
}
