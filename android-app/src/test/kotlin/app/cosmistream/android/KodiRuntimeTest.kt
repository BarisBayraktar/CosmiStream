package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KodiRuntimeTest {

    @Test
    fun parseAddonsXmlParsesVideoPluginsAndDependencies() {
        val xml = """
            <addons>
              <addon id="plugin.video.seyirturk" name="[COLOR yellow]seyirTURK[/COLOR]" version="3.71.3" provider-name="seyirTURK">
                <requires>
                  <import addon="xbmc.python" version="3.0.0"/>
                  <import addon="script.module.requests" version="2.22.0"/>
                </requires>
                <extension point="xbmc.python.pluginsource" library="default.py">
                  <provides>video</provides>
                </extension>
                <extension point="xbmc.addon.metadata">
                  <summary lang="en">Turkish video plugin</summary>
                  <assets><icon>icon.png</icon></assets>
                </extension>
              </addon>
              <addon id="script.module.requests" name="requests" version="2.31.0" provider-name="psf">
                <extension point="xbmc.python.module" library="lib"/>
              </addon>
            </addons>
        """.trimIndent()
        val parsed = KodiRuntime.parseAddonsXml(xml, "https://example.com/repo/")
        assertEquals(2, parsed.size)
        val plugin = parsed.first()
        assertEquals("plugin.video.seyirturk", plugin.id)
        assertEquals("seyirTURK", plugin.name)
        assertTrue(plugin.isVideo)
        assertTrue(plugin.isUserFacing)
        assertEquals("https://example.com/repo/plugin.video.seyirturk/plugin.video.seyirturk-3.71.3.zip", plugin.zipUrl)
        assertEquals("https://example.com/repo/plugin.video.seyirturk/icon.png", plugin.iconUrl)
        assertTrue("script.module.requests" in plugin.requires)

        val lib = parsed[1]
        assertEquals("script.module.requests", lib.id)
        assertFalse(lib.isVideo)
        assertFalse(lib.isUserFacing)
    }

    @Test
    fun toStreamTargetParsesPipeHeadersAndSubtitles() {
        val item = KodiRuntime.PluginItem(
            label = "1080p Stream",
            url = "//cdn.example.com/video.m3u8|User-Agent=CustomAgent%2F1.0&Referer=https%3A%2F%2Fref.example.com%2F&Cookie=sid%3D42",
            playable = true,
            subtitles = listOf("//cdn.example.com/en.vtt", "https://cdn.example.com/tr.srt"),
            streamHeaders = "Origin=https%3A%2F%2Fref.example.com"
        )
        val target = KodiRuntime.toStreamTarget(item)
        assertEquals("https://cdn.example.com/video.m3u8", target.url)
        assertEquals("1080p Stream", target.label)
        assertEquals("CustomAgent/1.0", target.extras.userAgent)
        assertEquals("https://ref.example.com/", target.extras.referrer)
        assertTrue("Cookie: sid=42" in target.extras.headers)
        assertTrue("Origin: https://ref.example.com" in target.extras.headers)
        assertEquals(2, target.extras.subtitles.size)
        assertEquals("https://cdn.example.com/en.vtt", target.extras.subtitles[0].url)
        assertEquals("https://cdn.example.com/tr.srt", target.extras.subtitles[1].url)
    }

    @Test
    fun normalizePluginUrlAndStripKodiTags() {
        assertEquals("plugin://plugin.video.demo/", KodiRuntime.normalizePluginUrl("", "plugin.video.demo"))
        assertEquals("plugin://plugin.video.demo/?mode=search", KodiRuntime.normalizePluginUrl("?mode=search", "plugin.video.demo"))
        assertEquals("plugin://plugin.video.demo/?a=1", KodiRuntime.normalizePluginUrl("default.py?a=1", "plugin.video.demo"))
        assertEquals("https://example.com/a.m3u8", KodiRuntime.normalizePluginUrl("https://example.com/a.m3u8", "plugin.video.demo"))
        assertEquals("HD 1080p Stream", KodiRuntime.stripKodiTags("[B][COLOR yellow]HD[/COLOR] 1080p [I]Stream[/I][/B]"))
    }

    @Test
    fun summarizePythonErrorDetectsGrapheneOsDclBlock() {
        val log = """CANNOT LINK EXECUTABLE "/data/app/.../lib/arm64/libpython.so": couldn't map "/data/user/0/app.cosmistream.android/no_backup/youtubedl-android/packages/python/usr/lib/libandroid-support.so" segment 2: Permission denied"""
        val msg = KodiRuntime.summarizePythonError(log)
        assertTrue("Expected GrapheneOS guidance in: $msg", "GrapheneOS" in msg && "Dynamic code loading via storage" in msg)
    }
}
