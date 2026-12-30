package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonProtocolTest {
    private fun manifest(resources: List<ManifestResource>, types: List<String> = listOf("movie"), prefixes: List<String> = emptyList()) =
        AddonManifest("https://a.example/manifest.json", "a", "A", "1", "", "", types, resources, emptyList(),
            configurable = false, configurationRequired = false, adult = false, p2p = false)

    @Test fun baseDropsTheManifestAndQuery() {
        assertEquals("https://a.example/x", AddonProtocol.baseOf("https://a.example/x/manifest.json"))
    }

    @Test fun segmentKeepsColons() {
        assertEquals("kitsu:1:2", AddonProtocol.segment("kitsu:1:2"))
        assertEquals("a%2Fb", AddonProtocol.segment("a/b"))
    }

    @Test fun plainResourcesUseTheManifestsTypesAndPrefixes() {
        val m = manifest(listOf(ManifestResource("stream", listOf("movie"), listOf("tt"))))
        assertTrue(m.supports("stream", "movie", "tt1"))
        assertFalse(m.supports("stream", "series", "tt1"))
        assertFalse(m.supports("stream", "movie", "kitsu:1"))
        assertFalse(m.supports("meta", "movie", "tt1"))
    }

    @Test fun emptyTypesAndPrefixesMeanAll() {
        assertTrue(manifest(listOf(ManifestResource("meta", emptyList(), emptyList()))).supports("meta", "tv", "x:1"))
    }

    @Test fun cachedSourcesGoInUsersOrder() {
        val keys = listOf<Long?>(null, sourceRank(0, 1, false), sourceRank(2, 0, false), null)
        assertEquals(2, rankedInsertAt(keys, sourceRank(1, 3, false), 3))
        assertEquals(3, rankedInsertAt(keys, sourceRank(3, 0, false), 3))
    }

    @Test fun sortingByQualityPutsResolutionFirst() {
        assertTrue(sourceRank(3, 0, true) < sourceRank(0, 1, true))
        assertTrue(sourceRank(3, 0, false) > sourceRank(0, 1, false))
    }

    @Test fun movingAnAddonStaysInBounds() {
        assertEquals(listOf("b", "a", "c"), movedAddon(listOf("a", "b", "c"), "b", -1))
        assertEquals(listOf("a", "b", "c"), movedAddon(listOf("a", "b", "c"), "a", -1))
        assertEquals(listOf("a", "c", "b"), movedAddon(listOf("a", "b", "c"), "b", 1))
    }

    @Test fun savedOrderWinsAndNewAddonsFollow() {
        assertEquals(listOf("b", "a", "c"), orderedAddons(setOf("a", "b", "c"), listOf("b", "a", "gone")).toList())
    }

    @Test fun detailsLinksKeepAddonIds() {
        for (link in listOf(DetailsLink("series", "kitsu:12", 1, 2), DetailsLink("tv", "my channel/1"), DetailsLink("movie", "tt1"))) {
            assertEquals(link, DetailsLink.parse(link.toUri()))
        }
        assertNull(DetailsLink.parse("cosmistream://details/series/javascript:alert(1)/x"))
        assertNull(DetailsLink.parse("cosmistream://details/series/plainword"))
    }
}
