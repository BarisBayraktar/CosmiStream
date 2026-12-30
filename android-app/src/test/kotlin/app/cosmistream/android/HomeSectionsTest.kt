package app.cosmistream.android

import app.cosmistream.android.HomeSections.Layout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSectionsTest {
    private val base = HomeSections.defaultOrder(emptyList())

    @Test fun defaultOrderWithoutASavedOne() {
        assertEquals(base, HomeSections.visible(base, Layout()))
        assertTrue(base.indexOf("jellyfin") < base.indexOf("top10"))
    }

    @Test fun oldSuperCartoonsSwitchStillHidesTheRow() {
        val layout = HomeSections.parse(null, superCartoons = false)
        assertFalse("siteCartoons" in HomeSections.visible(base, layout))
        // A saved layout decides from then on.
        assertTrue("siteCartoons" in HomeSections.visible(base, HomeSections.parse("{}", superCartoons = false)))
    }

    @Test fun movingSwapsWithTheNeighbourOnScreenAndRoundTrips() {
        val moved = HomeSections.moved(base, Layout(), "theater", -1)
        assertEquals(listOf("theater", "siteCartoons"), HomeSections.listed(base, moved).takeLast(2))
        assertEquals(moved, HomeSections.parse(HomeSections.encode(moved)))
        assertEquals(Layout(), HomeSections.moved(base, Layout(), "continue", -1))
    }

    @Test fun rowsNotAvailableNowKeepTheirPlace() {
        val moved = HomeSections.moved(base, Layout(), "trakt", -1)
        val without = base - "trakt"
        val again = HomeSections.moved(without, moved, "movies", 1)
        assertEquals("trakt", HomeSections.listed(base, again).first())
    }

    @Test fun rowsOfANewAddonGoWhereAddonRowsGoByDefault() {
        val a = HomeSections.addonId("https://a.example/manifest.json", "movie", "top")
        val b = HomeSections.addonId("https://b.example/manifest.json", "series", "top")
        val saved = HomeSections.moved(HomeSections.defaultOrder(listOf(a)), Layout(), "theater", -1)
        val listed = HomeSections.listed(HomeSections.defaultOrder(listOf(a, b)), saved)
        assertEquals(listed.indexOf(a) + 1, listed.indexOf(b))
    }

    @Test fun addonIdsDoNotContainTheAddress() {
        val id = HomeSections.addonId("https://example.com/SECRETKEY/manifest.json", "movie", "top")
        assertFalse(id.contains("SECRETKEY"))
        assertTrue(id.startsWith("addon:") && id.endsWith(":movie:top"))
    }

    @Test fun hiddenRowsAreListedButNotBuilt() {
        val layout = HomeSections.shown(Layout(), "docs", false)
        assertTrue("docs" in HomeSections.listed(base, layout))
        assertFalse("docs" in HomeSections.visible(base, layout))
        assertEquals(Layout(), HomeSections.shown(layout, "docs", true))
    }

    @Test fun lateRowsAreInsertedByRank() {
        val order = listOf("continue", "series", "addon:x", "movies")
        val rows = listOf("hero", "continue", "loading")
        val ranks = rows.map { HomeSections.rank(order, it) }
        assertEquals(3, HomeSections.insertAt(ranks, HomeSections.rank(order, "addon:x")))
        assertEquals(2, HomeSections.insertAt(listOf(-1, 0, 3), HomeSections.rank(order, "addon:x")))
    }
}
