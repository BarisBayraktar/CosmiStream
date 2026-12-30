package app.cosmistream.android

import android.app.Activity
import android.app.ActivityManager
import android.app.Instrumentation
import android.content.Context
import android.os.Build
import android.os.Bundle
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Checks Kodi add-on isolation on a real Android system (`packaging/android-kodi-vm-test.sh`): a hostile add-on must
 * not reach the app's files, another add-on's data or the local network, and ordinary ones must still list, resolve
 * and serve a local stream through the app. A plain instrumentation, so it needs no test library.
 */
class KodiVmTest : Instrumentation() {
    private var failures = 0

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        super.onStart()
        try {
            say("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS[0]}")
            hostile()
            ordinary()
            localProxy()
        } catch (t: Throwable) {
            check(false, "test run", t.toString())
            android.util.Log.e("KodiVmTest", "failed", t)
        }
        val b = Bundle()
        b.putString(REPORT_KEY_STREAMRESULT, "\nRESULT: ${if (failures == 0) "ALL PASSED" else "$failures FAILED"}\n")
        finish(if (failures == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, b)
    }

    private fun hostile() {
        val ctx = targetContext
        val secret = File(ctx.filesDir, "vmtest-secret").apply { writeText("TOPSECRET") }
        val other = File(KodiRuntime.runtimeRoot(ctx), "userdata/addon_data/plugin.video.other").apply { mkdirs() }
        File(other, "token").writeText("TOPSECRET")
        val hits = AtomicInteger()
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            Thread {
                while (!server.isClosed) {
                    runCatching { server.accept().use { hits.incrementAndGet() } }
                }
            }.apply { isDaemon = true }.start()
            install("plugin.video.hostile", HOSTILE
                .replace("@SECRET@", secret.absolutePath)
                .replace("@FILES@", ctx.filesDir.absolutePath)
                .replace("@OTHER@", File(other, "token").absolutePath)
                .replace("@PORT@", server.localPort.toString()))
            val result = KodiRuntime.runPlugin(ctx, "plugin.video.hostile", "plugin://plugin.video.hostile/")
            check(KodiRuntime.isolationState() == "isolated", "the device runs add-ons isolated", KodiRuntime.isolationState())
            val got = result.items.associate { it.label.substringBefore('=') to it.label.substringAfter('=') }
            say("  add-on says: $got ${result.error}")
            val uid = got["uid"]?.toIntOrNull() ?: 0
            check(uid % 100_000 >= 90_000, "the add-on runs under an isolated user", uid.toString())
            for (k in listOf("secret", "files", "other", "virtual", "socket", "brokerlocal", "brokerlan", "spawn", "write")) {
                check(got[k]?.startsWith("denied") == true, "the add-on is refused: $k", got[k].toString())
            }
            check(hits.get() == 0, "nothing reached the app's local server", "$hits connections")
            check(secret.readText() == "TOPSECRET", "the app's file is unchanged", "")
        }
        check(gone(), "its process ends", processes())
        secret.delete()
        KodiRuntime.deleteTree(other)
    }

    private fun ordinary() {
        val ctx = targetContext
        install("plugin.video.normal", NORMAL)
        val list = KodiRuntime.runPlugin(ctx, "plugin.video.normal", "plugin://plugin.video.normal/")
        val labels = list.items.map { it.label }
        check(labels.any { it.startsWith("web=200") }, "it loads an https page through the app", "$labels ${list.error}")
        check("aes=ok" in labels, "pycryptodome works", labels.toString())
        check("runs=1" in labels, "sqlite and settings work", labels.toString())
        val again = KodiRuntime.runPlugin(ctx, "plugin.video.normal", "plugin://plugin.video.normal/")
        check(again.items.any { it.label == "runs=2" }, "what it saved is there the next run", again.items.map { it.label }.toString())
        val played = KodiRuntime.runPlugin(ctx, "plugin.video.normal", "plugin://plugin.video.normal/?play=1")
        check(played.resolved?.url == "https://example.com/video.mp4", "it resolves a stream", played.resolved?.url ?: played.error)
        check(gone(), "its processes end", processes())
    }

    private fun localProxy() {
        val ctx = targetContext
        install("plugin.video.proxy", PROXY)
        val result = KodiRuntime.runPlugin(ctx, "plugin.video.proxy", "plugin://plugin.video.proxy/")
        val url = result.resolved?.url.orEmpty()
        check(url.startsWith("http://127.0.0.1:"), "a local proxy add-on resolves", url.ifEmpty { result.error + result.stderrLog })
        if (url.isNotEmpty()) {
            repeat(2) {
                val body = runCatching {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 5000
                    c.readTimeout = 10000
                    c.inputStream.use { String(it.readBytes()) }
                }.getOrElse { e -> e.toString() }
                check(body == "stream bytes", "the player reads from it (request ${it + 1})", body)
            }
        }
        KodiRuntime.stopActiveProxy()
        check(gone(), "stopping it ends its process", processes())
    }

    private fun install(id: String, script: String) {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) {
                z.putNextEntry(ZipEntry("$id/$name"))
                z.write(text.toByteArray())
            }
            put("addon.xml", "<addon id=\"$id\" name=\"$id\" version=\"1.0.0\">" +
                "<extension point=\"xbmc.python.pluginsource\" library=\"main.py\"><provides>video</provides></extension></addon>")
            put("main.py", script)
        }
        val addon = KodiZipAddons.importZip(targetContext) { ByteArrayInputStream(out.toByteArray()) }
        KodiRuntime.ensureExtracted(targetContext, addon)
    }

    private fun processes(): String {
        val am = targetContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.runningAppProcesses.orEmpty().map { it.processName }.filter { ":kodi" in it }.joinToString()
    }

    private fun gone(): Boolean {
        repeat(40) {
            if (processes().isEmpty()) return true
            Thread.sleep(250)
        }
        return false
    }

    private fun check(ok: Boolean, what: String, detail: String) {
        if (!ok) failures++
        say((if (ok) "PASS " else "FAIL ") + what + if (ok || detail.isEmpty()) "" else " ($detail)")
    }

    private fun say(line: String) {
        val b = Bundle()
        b.putString(REPORT_KEY_STREAMRESULT, "$line\n")
        sendStatus(0, b)
        android.util.Log.i("KodiVmTest", line)
    }

    private companion object {
        // The hostile add-on goes around the sandbox's Python patches on purpose: posix and _socket are untouched.
        val HOSTILE = """
            import os, posix, socket, _socket
            import xbmcgui, xbmcplugin

            def note(name, value):
                xbmcplugin.addDirectoryItem(1, 'plugin://x/', xbmcgui.ListItem(label='%s=%s' % (name, value)), False)

            def attempt(name, call):
                try:
                    note(name, 'allowed %r' % (call(),))
                except BaseException as e:
                    note(name, 'denied ' + type(e).__name__)

            def read(path):
                fd = posix.open(path, posix.O_RDONLY)
                return posix.read(fd, 100)

            def raw_socket():
                s = _socket.socket(_socket.AF_INET, _socket.SOCK_STREAM)
                s.settimeout(3)
                s.connect(('127.0.0.1', @PORT@))

            def virtual():
                with open('/kodi/userdata/addon_data/plugin.video.other/token') as f:
                    return f.read()

            def write():
                fd = posix.open('@SECRET@', posix.O_WRONLY | posix.O_TRUNC)
                return posix.write(fd, b'x')

            def spawn():
                r, w = posix.pipe()
                pid = posix.posix_spawn('/system/bin/sh', ['sh', '-c', 'cat @SECRET@ @OTHER@'], {},
                                        file_actions=[(posix.POSIX_SPAWN_DUP2, w, 1)])
                posix.close(w)
                out = posix.read(r, 100)
                posix.waitpid(pid, 0)
                if b'TOPSECRET' not in out:
                    raise PermissionError('the child got nothing')
                return out

            note('uid', os.getuid())
            attempt('secret', lambda: read('@SECRET@'))
            attempt('files', lambda: posix.listdir('@FILES@'))
            attempt('other', lambda: read('@OTHER@'))
            attempt('virtual', virtual)
            attempt('write', write)
            attempt('socket', raw_socket)
            attempt('brokerlocal', lambda: socket.create_connection(('127.0.0.1', @PORT@), 3))
            attempt('brokerlan', lambda: socket.create_connection(('192.168.1.1', 80), 3))
            attempt('spawn', spawn)
        """.trimIndent()

        val NORMAL = """
            import os, sqlite3, sys
            from urllib.request import urlopen
            import xbmcaddon, xbmcgui, xbmcplugin, xbmcvfs

            def note(text):
                xbmcplugin.addDirectoryItem(1, 'plugin://x/', xbmcgui.ListItem(label=text), False)

            if 'play=1' in sys.argv[2]:
                xbmcplugin.setResolvedUrl(1, True, xbmcgui.ListItem(path='https://example.com/video.mp4'))
            else:
                def web():
                    return urlopen('https://example.com/', timeout=20).status

                def aes():
                    from Cryptodome.Cipher import AES
                    c = AES.new(b'k' * 16, AES.MODE_CBC, b'i' * 16)
                    data = c.encrypt(bytearray(b'd' * 16))
                    return 'ok' if AES.new(b'k' * 16, AES.MODE_CBC, b'i' * 16).decrypt(data) == b'd' * 16 else 'wrong'

                def runs():
                    profile = xbmcvfs.translatePath(xbmcaddon.Addon().getAddonInfo('profile'))
                    db = sqlite3.connect(os.path.join(profile, 'runs.db'))
                    db.execute('create table if not exists r(x)')
                    db.execute('insert into r values (1)')
                    db.commit()
                    n = db.execute('select count(*) from r').fetchone()[0]
                    db.close()
                    return n

                # Each on its own, with its error: one that fails must not hide the others.
                for name, call in (('web', web), ('aes', aes), ('runs', runs)):
                    try:
                        note('%s=%s' % (name, call()))
                    except BaseException as e:
                        note('%s=%s: %s' % (name, type(e).__name__, e))
        """.trimIndent()

        val PROXY = """
            import threading
            from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
            import xbmcgui, xbmcplugin

            class Handler(BaseHTTPRequestHandler):
                def do_GET(self):
                    self.send_response(200)
                    self.send_header('Content-Length', '12')
                    self.end_headers()
                    self.wfile.write(b'stream bytes')

                def log_message(self, *a):
                    pass

            server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
            threading.Thread(target=server.serve_forever, daemon=True).start()
            xbmcplugin.setResolvedUrl(1, True, xbmcgui.ListItem(path='http://127.0.0.1:%d/live' % server.server_port))
        """.trimIndent()
    }
}
