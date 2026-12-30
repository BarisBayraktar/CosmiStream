package app.cosmistream.android

import app.cosmistream.android.cs.KodiProtocol
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** The parts of the isolated add-on process that don't need Android. */
class KodiSandboxTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun framesRoundTripAndRefuseNonsense() {
        val out = ByteArrayOutputStream()
        KodiProtocol.writeFrame(out, JSONObject().put("op", "results"), "abc".toByteArray())
        val frame = KodiProtocol.readFrame(ByteArrayInputStream(out.toByteArray()))
        assertEquals("results", frame.header.getString("op"))
        assertEquals("abc", String(frame.payload))
        fun bad(head: Int, payload: Int) = runCatching {
            val b = java.nio.ByteBuffer.allocate(8).putInt(head).putInt(payload).array()
            KodiProtocol.readFrame(ByteArrayInputStream(b + ByteArray(16)))
        }.exceptionOrNull() is IOException
        assertTrue(bad(-1, 0))
        assertTrue(bad(10, Int.MAX_VALUE))
        assertTrue(bad(1 shl 24, 0))
    }

    @Test
    fun changesStayInsideTheAddonsOwnFolders() {
        val root = tmp.newFolder()
        val outside = tmp.newFolder()
        val mine = "userdata/addon_data/plugin.video.me"
        File(root, mine).mkdirs()
        File(root, "userdata/addon_data/other").mkdirs()
        File(root, "userdata/addon_data/other/secret").writeText("s")
        Files.createSymbolicLink(File(root, "$mine/link").toPath(), outside.toPath())
        for (bad in listOf("", "/etc/passwd", "$mine/../other/secret", "$mine/link/x", "userdata/addon_data/other/secret",
            "$mine\\..\\x", "${mine}2/x", mine, "$mine//x", "$mine/./x")) {
            assertNull(bad, KodiProtocol.confineWritable(root, listOf(mine), bad))
        }
        val header = JSONObject()
            .put("deleted", JSONArray(listOf("userdata/addon_data/other/secret", "$mine/gone")))
            .put("files", JSONArray()
                .put(JSONArray().put("$mine/link/evil").put(1))
                .put(JSONArray().put("$mine/../other/secret").put(1))
                .put(JSONArray().put("$mine/sub/ok").put(2)))
        File(root, "$mine/gone").writeText("x")
        KodiProtocol.applyChanges(root, listOf(mine), header, "abcd".toByteArray())
        assertEquals("cd", File(root, "$mine/sub/ok").readText())
        assertFalse(File(root, "$mine/gone").exists())
        assertEquals("s", File(root, "userdata/addon_data/other/secret").readText())
        assertTrue(outside.list()!!.isEmpty())
        val short = JSONObject().put("files", JSONArray().put(JSONArray().put("$mine/x").put(9)))
        assertTrue(runCatching { KodiProtocol.applyChanges(root, listOf(mine), short, ByteArray(1)) }.isFailure)
    }

    @Test
    fun bundleHoldsOnlyWhatWasAskedForAndNoLinks() {
        val root = tmp.newFolder()
        File(root, "addons/a/__pycache__").mkdirs()
        File(root, "addons/a/main.py").writeText("1")
        File(root, "addons/a/__pycache__/x.pyc").writeText("2")
        File(root, "addons/b").mkdirs()
        File(root, "addons/b/other.py").writeText("3")
        Files.createSymbolicLink(File(root, "addons/a/peek").toPath(), File(root, "addons/b").toPath())
        val out = ByteArrayOutputStream()
        KodiProtocol.writeBundle(out, JSONObject(), root, listOf("addons/a", "addons/../addons/b", "missing"))
        val names = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            generateSequence { z.nextEntry }.map { it.name }.toList()
        }
        assertEquals(listOf("meta.json", "fs/addons/a/main.py"), names)
    }

    @Test
    fun listeningAndLoopbackRules() {
        assertTrue(KodiProtocol.mayListen(0, 0) && KodiProtocol.mayListen(52520, 3))
        assertFalse(KodiProtocol.mayListen(80, 0) || KodiProtocol.mayListen(70000, 0) || KodiProtocol.mayListen(0, 4))
        assertTrue(KodiProtocol.isLoopback("LocalHost") && KodiProtocol.isLoopback("[::1]"))
        assertFalse(KodiProtocol.isLoopback("192.168.1.1") || KodiProtocol.isLoopback("127.0.0.1.example.com"))
    }

    /** The bootstrap and the real shim, run by the host's python3 with a stand-in for the service. */
    @Test
    fun anAddonRunsFromMemoryWithBrokeredNetworking() {
        assumeTrue(runCatching { ProcessBuilder("python3", "--version").start().waitFor() == 0 }.getOrDefault(false))
        val root = tmp.newFolder()
        KodiRuntime.writeShim(File(root, "shim"))
        val addon = File(root, "addons/plugin.video.t").apply { File(this, "resources/lib").mkdirs() }
        File(addon, "addon.xml").writeText("<addon id=\"plugin.video.t\" name=\"T\" version=\"1\"/>")
        File(addon, "resources/lib/helper.py").writeText("NAME = 'helper'\n")
        File(root, "addons/script.module.m/lib/pkg").mkdirs()
        File(root, "addons/script.module.m/lib/pkg/__init__.py").writeText("VALUE = 7\n")
        val data = "userdata/addon_data/plugin.video.t"
        File(root, data).mkdirs()
        File(root, "$data/old.txt").writeText("old")
        File(root, "$data/drop.txt").writeText("x")
        File(addon, "main.py").writeText(ADDON)

        val meta = JSONObject()
            .put("writable", JSONArray(listOf("/kodi/$data")))
            .put("env", JSONObject()
                .put("COSMI_ADDON_ID", "plugin.video.t")
                .put("COSMI_ADDON_DIR", "/kodi/addons/plugin.video.t")
                .put("COSMI_ENTRY_SCRIPT", "/kodi/addons/plugin.video.t/main.py")
                .put("COSMI_RUNTIME_DIR", "/kodi")
                .put("COSMI_PLUGIN_URL", "plugin://plugin.video.t/")
                .put("COSMI_RESULTS_FILE", "/kodi/temp/results.json"))
            .put("path", JSONArray(listOf("/kodi/shim", "/kodi/addons/plugin.video.t", "/kodi/addons/script.module.m/lib")))
            .put("cwd", "/kodi/addons/plugin.video.t")
            .put("runner", "/kodi/shim/_cosmi_runner.py")
        val bundle = tmp.newFile()
        bundle.outputStream().use {
            KodiProtocol.writeBundle(it, meta, root, listOf("shim", "addons/plugin.video.t", "addons/script.module.m", data))
        }
        val out = tmp.newFolder()
        val host = File(javaClass.getResource("/kodi/fake_host.py")!!.toURI())
        val sandbox = listOf("src/main/assets", "android-app/src/main/assets")
            .map { File("$it/kodi/_cosmi_sandbox.py") }.first { it.isFile }
        val log = tmp.newFile()
        val p = ProcessBuilder("python3", "-I", host.path, sandbox.absolutePath, bundle.path, out.path)
            .redirectErrorStream(true).redirectOutput(log).start()
        assertTrue("timed out", p.waitFor(60, TimeUnit.SECONDS))
        val addonLog = File(out, "log.txt").takeIf { it.isFile }?.readText().orEmpty()
        assertEquals(log.readText() + addonLog, 0, p.exitValue())

        val results = JSONObject(File(out, "results.json").readText())
        assertEquals(results.toString() + addonLog, "", results.getString("error"))
        val checks = results.getJSONArray("notices").toString() + results.getJSONArray("items")
        for (want in listOf("helper 7", "old", "rows=2", "web=hello from /page", "blocked=ConnectionRefusedError",
            "spawn=PermissionError", "udp=PermissionError", "lan=OSError", "listing=addon.xml,main.py,resources")) {
            assertTrue("$want missing: $checks $addonLog", want in checks)
        }
        val seen = JSONObject(File(out, "host.json").readText())
        assertTrue(seen.toString(), "public.example:80" in seen.getJSONArray("connects").toString())
        assertTrue(seen.toString(), "served /stream" in seen.getJSONArray("served").toString())

        // What it wrote comes back, confined to its own folders.
        File(out, "change0.json").let { assertTrue(addonLog, it.isFile) }
        var i = 0
        while (File(out, "change$i.json").isFile) {
            KodiProtocol.applyChanges(root, listOf(data), JSONObject(File(out, "change$i.json").readText()),
                File(out, "change$i.bin").readBytes())
            i++
        }
        assertEquals("old+new", File(root, "$data/old.txt").readText())
        assertEquals("moved", File(root, "$data/dir/b.txt").readText())
        assertFalse(File(root, "$data/drop.txt").exists())
        assertTrue(File(root, "$data/cache.db").length() > 0)
        assertEquals("v", JSONObject(File(root, "$data/settings.json").readText()).getString("k"))
    }

    private companion object {
        val ADDON = """
            import os, socket, sqlite3, subprocess, sys, tempfile, threading, pathlib
            from urllib.request import urlopen
            from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
            import xbmcaddon, xbmcgui, xbmcplugin, xbmcvfs
            addon = xbmcaddon.Addon()
            sys.path.append(os.path.join(addon.getAddonInfo('path'), 'resources', 'lib'))
            import helper, pkg

            def note(text):
                xbmcplugin.addDirectoryItem(1, 'plugin://x/', xbmcgui.ListItem(label=text), False)

            def refused(name, call):
                try:
                    call()
                    note(name + '=allowed')
                except Exception as e:
                    note(name + '=' + type(e).__name__)

            note('%s %d' % (helper.NAME, pkg.VALUE))
            profile = xbmcvfs.translatePath(addon.getAddonInfo('profile'))
            with open(os.path.join(profile, 'old.txt')) as f:
                note(f.read())
            with open(os.path.join(profile, 'old.txt'), 'a') as f:
                f.write('+new')
            os.remove(os.path.join(profile, 'drop.txt'))
            os.makedirs(os.path.join(profile, 'dir'), exist_ok=True)
            pathlib.Path(profile, 'dir', 'a.txt').write_text('moved')
            os.rename(os.path.join(profile, 'dir', 'a.txt'), os.path.join(profile, 'dir', 'b.txt'))
            addon.setSetting('k', 'v')
            with tempfile.NamedTemporaryFile('w') as t:
                t.write('t')
            db = sqlite3.connect(os.path.join(profile, 'cache.db'))
            db.execute('create table t(x)')
            db.execute('insert into t values (1)')
            db.commit()
            db.close()
            db = sqlite3.connect(os.path.join(profile, 'cache.db'))
            db.execute('insert into t values (2)')
            db.commit()
            note('rows=%d' % db.execute('select count(*) from t').fetchone()[0])
            note('listing=' + ','.join(sorted(os.listdir(addon.getAddonInfo('path')))))
            note('web=' + urlopen('http://public.example/page', timeout=10).read().decode())
            def urlopen_direct():
                socket.create_connection(('192.168.1.1', 80), 3)
            refused('blocked', urlopen_direct)
            refused('spawn', lambda: subprocess.run(['sh', '-c', 'true']))
            refused('udp', lambda: socket.socket(socket.AF_INET, socket.SOCK_DGRAM))
            refused('lan', lambda: socket.socket().bind(('192.168.1.5', 9000)))

            class Handler(BaseHTTPRequestHandler):
                def do_GET(self):
                    body = ('served ' + self.path).encode()
                    self.send_response(200)
                    self.send_header('Content-Length', str(len(body)))
                    self.end_headers()
                    self.wfile.write(body)
                    done.set()
                def log_message(self, *a):
                    pass

            done = threading.Event()
            server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
            threading.Thread(target=server.serve_forever, daemon=True).start()
            done.wait(10)
            server.shutdown()
            server.server_close()
        """.trimIndent()
    }
}
