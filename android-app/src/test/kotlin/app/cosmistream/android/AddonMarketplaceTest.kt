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

    @Test
    fun parseKodiXmlExtractsMediaAddonsOnly() {
        val xml = """
            <addons>
              <addon id="plugin.video.youtube" name="YouTube" version="7.0.9" provider-name="anxdpanic">
                <extension point="xbmc.python.pluginsource"><provides>video</provides></extension>
                <extension point="xbmc.addon.metadata">
                  <summary lang="en_GB">YouTube plugin for Kodi</summary>
                  <assets><icon>resources/media/icon.png</icon></assets>
                </extension>
              </addon>
              <addon id="script.module.requests" name="requests" version="2.31.0">
                <extension point="xbmc.python.module"/>
              </addon>
            </addons>
        """.trimIndent()
        val parsed = AddonMarketplace.parseKodiXml(xml)
        assertEquals(1, parsed.size)
        assertEquals("YouTube", parsed[0].name)
        assertTrue(parsed[0].kodi)
        assertEquals("https://kodi.tv/addons/omega/plugin.video.youtube/", parsed[0].configureUrl())
        assertTrue(parsed[0].transportUrl.endsWith("plugin.video.youtube-7.0.9.zip"))
    }

    @Test
    fun kodiZipParsesPluginAndRepositoryArchives() {
        fun zipOf(entryName: String, content: String): java.io.ByteArrayInputStream {
            val baos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry(entryName))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            return java.io.ByteArrayInputStream(baos.toByteArray())
        }

        val pluginXml = """
            <addon id="plugin.video.example" name="Example Video" version="1.4.0" provider-name="Dev">
              <extension point="xbmc.python.pluginsource"><provides>video</provides></extension>
              <extension point="xbmc.addon.metadata">
                <description lang="en_GB">Streams open videos</description>
              </extension>
            </addon>
        """.trimIndent()
        val plugin = KodiZipAddons.parseZipStream(zipOf("plugin.video.example/addon.xml", pluginXml))
        assertEquals("plugin.video.example", plugin.id)
        assertEquals("Example Video", plugin.name)
        assertEquals("1.4.0", plugin.version)
        assertEquals(listOf("video"), plugin.provides)
        assertEquals(false, plugin.isRepository)

        val repoXml = """
            <addon id="repository.custom" name="Custom Repo" version="2.0.0" provider-name="FOSS">
              <extension point="xbmc.addon.repository">
                <dir>
                  <info>https://repo.example.org/addons.xml.gz</info>
                  <datadir>https://repo.example.org/zips</datadir>
                </dir>
              </extension>
            </addon>
        """.trimIndent()
        val repo = KodiZipAddons.parseZipStream(zipOf("repository.custom/addon.xml", repoXml))
        assertTrue(repo.isRepository)
        assertEquals(false, repo.isVideoPlugin)
        assertEquals("https://repo.example.org/addons.xml.gz", repo.repoInfoUrl)
        assertEquals("https://repo.example.org/zips/", repo.repoDatadirUrl)

        val hybridPluginXml = """
            <addon id='plugin.video.seyirturk' name='SeyirTÜRK' version='4.6.4' provider-name='SeyirTÜRK'>
              <extension point='xbmc.python.pluginsource'><provides>video</provides></extension>
              <extension point='xbmc.addon.repository'>
                <info>https://seyirturk.example/addons.xml</info>
                <datadir>https://seyirturk.example/zips/</datadir>
              </extension>
            </addon>
        """.trimIndent()
        val hybrid = KodiZipAddons.parseZipStream(zipOf("archive/plugin.video.seyirturk/addon.xml", hybridPluginXml))
        assertEquals("plugin.video.seyirturk", hybrid.id)
        assertEquals("SeyirTÜRK", hybrid.name)
        assertTrue(hybrid.isVideoPlugin)
        assertTrue(hybrid.isRepository)
    }
}
