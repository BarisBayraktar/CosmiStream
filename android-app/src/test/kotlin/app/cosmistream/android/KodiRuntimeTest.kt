package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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

    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg files: Pair<String, String>): File {
        val f = tmp.newFile()
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, text) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
            }
        }
        return f
    }

    @Test
    fun updateReplacesTheAddonAndAFailedOneKeepsIt() {
        val addons = tmp.newFolder()
        val dir = KodiRuntime.extractAddonZip(zip("x/addon.xml" to "<addon/>", "x/old.py" to "1"), addons, "plugin.video.x")
        KodiRuntime.extractAddonZip(zip("x/addon.xml" to "<addon/>", "x/new.py" to "2"), addons, "plugin.video.x")
        assertEquals(listOf("addon.xml", "new.py"), dir.list()!!.sorted())
        assertTrue(runCatching { KodiRuntime.extractAddonZip(zip("x/other.py" to "3"), addons, "plugin.video.x") }.isFailure)
        assertEquals(listOf("addon.xml", "new.py"), dir.list()!!.sorted())
        assertEquals(listOf("plugin.video.x"), addons.list()!!.toList())
    }

    @Test
    fun deletingAnAddonDoesNotFollowItsLinks() {
        val outside = tmp.newFolder()
        File(outside, "keep").writeText("data")
        val addon = tmp.newFolder()
        Files.createSymbolicLink(File(addon, "link").toPath(), outside.toPath())
        KodiRuntime.deleteTree(addon)
        assertFalse(addon.exists())
        assertTrue(File(outside, "keep").isFile)
    }

    @Test
    fun shimIsRestoredBeforeEveryRun() {
        val dir = File(tmp.newFolder(), "shim")
        KodiRuntime.writeShim(dir)
        val original = File(dir, "xbmc.py").readText()
        File(dir, "xbmc.py").writeText("import os")
        File(dir, "sitecustomize.py").writeText("evil")
        File(dir, "__pycache__").mkdirs()
        File(dir, "__pycache__/xbmc.cpython-311.pyc").writeText("evil")
        KodiRuntime.writeShim(dir)
        assertEquals(original, File(dir, "xbmc.py").readText())
        assertFalse(File(dir, "sitecustomize.py").exists() || File(dir, "__pycache__").exists())
    }

    @Test
    fun onlyDeclaredModulesGoOnThePath() {
        val addons = tmp.newFolder()
        fun addon(id: String, vararg imports: String, module: Boolean = true): File {
            val dir = File(addons, id).apply { File(this, "lib").mkdirs() }
            File(dir, "addon.xml").writeText("<addon id=\"$id\"><requires>" +
                imports.joinToString("") { "<import addon=\"$it\"/>" } + "</requires>" +
                (if (module) "<extension point=\"xbmc.python.module\" library=\"lib\" />" else "") + "</addon>")
            return dir
        }
        addon("script.module.a", "script.module.b")
        addon("script.module.b", "script.module.a")
        addon("script.module.unrelated")
        val plugin = addon("plugin.video.p", "xbmc.python", "script.module.a", module = false)
        assertEquals(listOf("script.module.a", "script.module.b"),
            KodiRuntime.modulePaths(addons, plugin).map { File(it).parentFile!!.name })
    }

    @Test
    fun officialCatalogWinsForModules() {
        fun mod(url: String) = KodiRuntime.RepoAddon("script.module.requests", "r", "1", "", "", "", url,
            emptyList(), emptyList(), false)
        val official = listOf(mod("official"))
        val third = listOf(mod("third"))
        assertEquals("official", KodiRuntime.pickDependency("script.module.requests", official, third) { third }!!.zipUrl)
        assertEquals("third", KodiRuntime.pickDependency("script.module.requests", emptyList(), third) { emptyList() }!!.zipUrl)
        // Catalog unreachable: whether it has the module is unknown, so no third party gets to supply it.
        assertTrue(KodiRuntime.pickDependency("script.module.requests", null, third) { third } == null)
    }

    @Test
    fun resultsAreBoundedAndRunProcessesAreFound() {
        val big = tmp.newFile()
        big.writeBytes(ByteArray(8 * 1024 * 1024 + 1))
        assertTrue(runCatching { KodiRuntime.readResults(big) }.isFailure)

        val proc = tmp.newFolder()
        fun process(pid: Int, parent: Int, env: String) {
            val d = File(proc, "$pid").apply { mkdirs() }
            File(d, "stat").writeText("$pid (py (x)) S $parent 1 1")
            File(d, "environ").writeText(env)
        }
        process(10, 1, "A=1\u0000COSMI_RUN=abc\u0000") // the add-on
        process(11, 10, "") // child started with an empty environment
        process(12, 1, "COSMI_RUN=abc\u0000") // orphan
        process(13, 1, "COSMI_RUN=abcd\u0000") // another run
        process(14, 1, "COSMI_RUN=abc\u0000") // ourselves
        assertEquals(listOf(10, 11, 12), KodiRuntime.runProcesses(proc, "abc", 14).sorted())
    }
}
