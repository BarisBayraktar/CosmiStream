package app.cosmistream.android

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * mpv (and libVLC) can't limit headers to one host: what they are given goes with every request, redirect and segment.
 * A stream that needs a sign-in is therefore played through this relay on 127.0.0.1, which adds the sign-in headers
 * only to requests for the stream's own host; other hosts get User-Agent, Referer and Origin.
 *
 * A relay address is `/token/n/path?query`, n standing for one upstream host, so relative references inside playlists
 * resolve by themselves; absolute ones are rewritten. Redirects are handed back to the player as relay addresses, so
 * every hop is judged again.
 */
internal class SignInRelay private constructor(
    private val server: ServerSocket,
    private val token: String,
    /** The stream the headers were given for. */
    private val given: String,
    private val headers: List<Pair<String, String>>,
) {
    private val origins = ArrayList<String>()
    private val active = AtomicInteger(0)
    private val base = "http://127.0.0.1:${server.localPort}/$token/"

    init {
        Thread({ acceptLoop() }, "cosmistream-signin-relay").apply { isDaemon = true; start() }
    }

    fun stop() {
        runCatching { server.close() }
    }

    /** The relay's address for [url]; anything but an http(s) address is returned as it is. Text is kept as written. */
    fun wrap(url: String): String {
        val m = HTTP_URL.matchEntire(url.trim()) ?: return url
        val origin = m.groupValues[1]
        // ffmpeg puts the path in its request line as it is: spaces and non-ASCII must be escaped here.
        val rest = escape(m.groupValues[2])
        val n = synchronized(origins) {
            var i = origins.indexOf(origin)
            if (i < 0) {
                if (origins.size >= MAX_ORIGINS) return url
                origins.add(origin)
                i = origins.size - 1
            }
            i
        }
        return base + n + if (rest.startsWith("/")) rest else "/$rest"
    }

    private fun escape(s: String): String {
        if (s.all { it in '!'..'~' }) return s
        return s.toByteArray(Charsets.UTF_8).joinToString("") {
            val c = it.toInt() and 0xff
            if (c in 0x21..0x7e) c.toChar().toString() else "%%%02X".format(c)
        }
    }

    /** The headers for a request to [url]; [player] are the ones the player sent (User-Agent, Referer). */
    fun headersFor(url: String, player: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out.putAll(player)
        val own = mayGetSignIn(given, url)
        for ((name, value) in headers) {
            if (!own && name.lowercase(Locale.ROOT) !in ANY_HOST) continue
            out.keys.removeAll { it.equals(name, ignoreCase = true) }
            out[name] = value
        }
        return out
    }

    private fun upstream(path: String): String? {
        val parts = path.removePrefix("/").split('/', limit = 3)
        if (parts.size < 2 || parts[0] != token) return null
        val n = parts[1].substringBefore('?').toIntOrNull() ?: return null
        val origin = synchronized(origins) { origins.getOrNull(n) } ?: return null
        return origin + "/" + parts.getOrElse(2) { "" }
    }

    private fun acceptLoop() {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (e: IOException) {
                if (server.isClosed) return
                continue
            }
            if (active.incrementAndGet() > MAX_CLIENTS) {
                active.decrementAndGet()
                runCatching { socket.close() }
                continue
            }
            Thread({
                try {
                    socket.use { handle(it) }
                } catch (t: Throwable) {
                    // The player closes connections on every seek; an upstream failure ends this one request.
                } finally {
                    active.decrementAndGet()
                }
            }, "cosmistream-signin-client").apply { isDaemon = true; start() }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 15_000
        val input = BufferedInputStream(socket.getInputStream())
        val request = readLine(input)?.split(' ') ?: return
        var range: String? = null
        val player = LinkedHashMap<String, String>()
        var lines = 0
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            if (++lines > 100) return
            val name = line.substringBefore(':').trim()
            val value = line.substringAfter(':', "").trim()
            if (name.equals("Range", true)) range = value
            else if (name.lowercase(Locale.ROOT) in ANY_HOST) player[name] = value
        }
        val out = socket.getOutputStream()
        val method = request.getOrNull(0)
        val url = request.getOrNull(1)?.let { upstream(it) }
        if ((method != "GET" && method != "HEAD") || url == null) {
            head(out, "404 Not Found", listOf("Content-Length: 0"))
            return
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 30_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Accept-Encoding", "identity")
            for ((name, value) in headersFor(url, player)) conn.setRequestProperty(name, value)
            range?.let { conn.setRequestProperty("Range", it) }
            answer(out, conn, url, method == "HEAD")
        } finally {
            conn.disconnect()
        }
    }

    private fun answer(out: OutputStream, conn: HttpURLConnection, url: String, headOnly: Boolean) {
        val code = conn.responseCode
        val status = "$code ${conn.responseMessage.orEmpty()}".trim()
        if (code in 300..399) {
            val to = conn.getHeaderField("Location")?.let { runCatching { URL(URL(url), it.trim()).toString() }.getOrNull() }
            head(out, status, listOfNotNull(to?.let { "Location: ${wrap(it)}" }, "Content-Length: 0"))
            return
        }
        val type = conn.getHeaderField("Content-Type").orEmpty()
        val body = if (headOnly) null else BufferedInputStream((if (code >= 400) conn.errorStream else conn.inputStream)
            ?: ByteArray(0).inputStream())
        val wholeFile = code == 200 || code == 206 && conn.getHeaderField("Content-Range")?.let { wholeRange(it) } == true
        val kind = if (body != null && wholeFile) manifestKind(url, type, body) else null
        if (kind != null) {
            val text = String(readCapped(body!!), Charsets.UTF_8)
            val rewritten = if (kind == Manifest.HLS) rewriteHls(text, url, ::wrap) else rewriteDash(text, url, ::wrap)
            val bytes = rewritten.toByteArray(Charsets.UTF_8)
            head(out, "200 OK", listOf("Content-Type: $type", "Content-Length: ${bytes.size}"))
            out.write(bytes)
            out.flush()
            return
        }
        val lines = ArrayList<String>()
        for (name in listOf("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges")) {
            conn.getHeaderField(name)?.let { lines += "$name: $it" }
        }
        head(out, status, lines)
        body?.use { it.copyTo(out, 64 * 1024) }
        out.flush()
    }

    private fun head(out: OutputStream, status: String, lines: List<String>) {
        val text = "HTTP/1.1 $status\r\n" + (lines + "Connection: close").joinToString("") { "$it\r\n" } + "\r\n"
        out.write(text.toByteArray(Charsets.ISO_8859_1))
    }

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) return line.toString().removeSuffix("\r")
            if (line.length >= 16_384) return null
            line.append(c.toChar())
        }
    }

    enum class Manifest { HLS, DASH }

    companion object {
        private const val MAX_CLIENTS = 32
        private const val MAX_ORIGINS = 256
        private const val MAX_MANIFEST = 8 * 1024 * 1024
        private val ANY_HOST = setOf("user-agent", "referer", "origin")
        private val HTTP_URL = Regex("""(?i)(https?://[^/?#]+)(.*)""")
        private val HLS_URI = Regex("""URI="([^"]*)"""")
        private val DASH_ELEMENT = Regex("""(<(?:\w+:)?(?:BaseURL|Location|PatchLocation)\b[^>]*>)([^<]*)(</)""")
        private val DASH_ATTRIBUTE = Regex("""\b(media|initialization|sourceURL|index|xlink:href)(\s*=\s*)(["'])(.*?)\3""")

        /**
         * Whether playing [url] with [headers] ("Name: value") must go through a relay: they carry a sign-in, or
         * ([anyHeader]) the engine can't send them itself.
         */
        fun needed(url: String, headers: List<String>, anyHeader: Boolean = false): Boolean {
            val m = HTTP_URL.matchEntire(url.trim()) ?: return false
            val host = runCatching { URL(m.groupValues[1]).host }.getOrNull() ?: return false
            // The app's own loopback servers (torrents, local files) take no sign-in.
            return host != "127.0.0.1" && host != "localhost" && (anyHeader || headers.any { isSignInHeader(it.substringBefore(':')) })
        }

        fun start(url: String, headers: List<String>): SignInRelay? {
            val server = runCatching { ServerSocket(0, 32, InetAddress.getByName("127.0.0.1")) }.getOrNull() ?: return null
            val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val pairs = headers.mapNotNull { line ->
                val name = line.substringBefore(':').trim()
                val value = line.substringAfter(':', "").trim()
                if (name.isEmpty() || '\r' in line || '\n' in line) null else name to value
            }
            return SignInRelay(server, bytes.joinToString("") { "%02x".format(it) }, url.trim(), pairs)
        }

        private fun wholeRange(contentRange: String): Boolean {
            val m = Regex("""bytes 0-(\d+)/(\d+)""").find(contentRange) ?: return false
            return m.groupValues[1].toLongOrNull()?.plus(1) == m.groupValues[2].toLongOrNull()
        }

        /** HLS or DASH by what the server or the address says, or by how the file starts; null for media. */
        private fun manifestKind(url: String, type: String, body: BufferedInputStream): Manifest? {
            val t = type.lowercase(Locale.ROOT)
            val path = url.substringBefore('?').lowercase(Locale.ROOT)
            if ("dash+xml" in t || path.endsWith(".mpd")) return Manifest.DASH
            body.mark(16)
            val start = ByteArray(10)
            var n = 0
            while (n < start.size) {
                val r = body.read(start, n, start.size - n)
                if (r < 0) break
                n += r
            }
            body.reset()
            // Also past a byte order mark.
            return if ("#EXTM3U" in String(start, 0, n, Charsets.ISO_8859_1)) Manifest.HLS else null
        }

        private fun readCapped(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) return out.toByteArray()
                out.write(buf, 0, n)
                if (out.size() > MAX_MANIFEST) throw IOException("Playlist too large")
            }
        }

        /** Every segment, key, map and sub-playlist address of an HLS playlist read from [base], through [wrap]. */
        fun rewriteHls(text: String, base: String, wrap: (String) -> String): String {
            fun through(ref: String): String {
                val full = runCatching { URL(URL(base), ref).toString() }.getOrNull() ?: return ref
                return wrap(full)
            }
            return text.lineSequence().joinToString("\n") { raw ->
                val line = raw.trim()
                when {
                    line.isEmpty() -> ""
                    line.startsWith("#") -> HLS_URI.replace(line) { "URI=\"${through(it.groupValues[1])}\"" }
                    else -> through(line)
                }
            }
        }

        /** The absolute addresses of a DASH manifest through [wrap]; relative ones already resolve on the relay. */
        fun rewriteDash(text: String, base: String, wrap: (String) -> String): String {
            fun through(ref: String): String {
                var url = ref.trim().replace("&amp;", "&")
                // "/path" and "//host/path" would leave the relay's token behind.
                if (url.startsWith("/")) url = runCatching { URL(URL(base), url).toString() }.getOrDefault(url)
                if (HTTP_URL.matchEntire(url) == null) return ref
                return wrap(url).replace("&", "&amp;")
            }
            val elements = DASH_ELEMENT.replace(text) { it.groupValues[1] + through(it.groupValues[2]) + it.groupValues[3] }
            return DASH_ATTRIBUTE.replace(elements) {
                val (name, equals, quote, value) = it.destructured
                name + equals + quote + through(value) + quote
            }
        }
    }
}
