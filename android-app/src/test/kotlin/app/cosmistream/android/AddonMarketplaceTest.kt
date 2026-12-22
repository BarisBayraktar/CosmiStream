package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonMarketplaceTest {

    @Test
    fun normalizeManifestUrlHandlesStremioSchemeAndSuffixes() {
        assertEquals(
            "https://5a0d1888fa64-turkcealtyaziorg.baby-beamup.club/manifest.json",
            AddonMarketplace.normalizeManifestUrl("stremio://5a0d1888fa64-turkcealtyaziorg.baby-beamup.club/manifest.json")
        )
        assertEquals(
            "https://addon.example.com/cfg/manifest.json",
            AddonMarketplace.normalizeManifestUrl("stremio://addon.example.com/cfg/")
        )
        assertEquals(
            "https://addon.example.com/manifest.json",
            AddonMarketplace.normalizeManifestUrl("https://addon.example.com/configure")
        )
        assertEquals(
            "https://addon.example.com/manifest.json",
            AddonMarketplace.normalizeManifestUrl("https://addon.example.com/manifest.json")
        )
        assertNull(AddonMarketplace.normalizeManifestUrl("http://insecure.example.com/manifest.json"))
        assertNull(AddonMarketplace.normalizeManifestUrl("not a url"))
        assertNull(AddonMarketplace.normalizeManifestUrl(""))
    }

    @Test
    fun parseCatalogSupportsOfficialArrayAndCommunityObject() {
        val official = """
            [
              {
                "transportUrl": "https://v3-cinemeta.strem.io/manifest.json",
                "manifest": {
                  "id": "com.linvo.cinemeta",
                  "name": "Cinemeta",
                  "version": "3.0.13",
                  "description": "Official catalog",
                  "types": ["movie", "series"],
                  "resources": ["catalog", {"name": "meta"}]
                }
              }
            ]
        """.trimIndent()
        val parsedOfficial = AddonMarketplace.parseCatalog(official, official = true)
        assertEquals(1, parsedOfficial.size)
        assertEquals("Cinemeta", parsedOfficial[0].name)
        assertTrue(parsedOfficial[0].official)
        assertEquals(listOf("catalog", "meta"), parsedOfficial[0].resources)
        assertEquals("https://v3-cinemeta.strem.io/configure", parsedOfficial[0].configureUrl())

        val community = """
            {
              "addons": [
                {
                  "transportUrl": "https://example.org/manifest.json",
                  "manifest": {
                    "id": "org.example",
                    "name": "Example Subs",
                    "version": "1.2.0",
                    "description": "Subtitles",
                    "types": ["movie"],
                    "resources": ["subtitles"],
                    "behaviorHints": {"configurable": true, "configurationRequired": true}
                  }
                }
              ]
            }
        """.trimIndent()
        val parsedCommunity = AddonMarketplace.parseCatalog(community, official = false)
        assertEquals(1, parsedCommunity.size)
        assertTrue(parsedCommunity[0].configurable)
        assertTrue(parsedCommunity[0].configurationRequired)
    }
}
