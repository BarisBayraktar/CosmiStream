package app.cosmistream.android

import app.cosmistream.net.NetworkAddressPolicy
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

/**
 * Makes one stream reachable by a cast receiver on the LAN, only while a cast session lasts.
 *
 * Receivers can't open 127.0.0.1 (the torrent server, local files served over loopback) and don't send our request
 * headers (User-Agent / Referer / auth). The relay listens on the device's Wi-Fi IPv4 under a random token path and
 * forwards GET/HEAD (with Range) to [target], adding [headers]; a plain file path is served directly. Relative
 * paths after the token (HLS segments / variant playlists) resolve against [target] and stay on its server. A
 * redirect from a server on the internet can't lead into the home network. CORS is allowed because the
 * Chromecast receiver fetches adaptive streams with XHR.
 */
internal class CastRelay private constructor(
    private val server: ServerSocket,
    private val token: String,
    private val target: String,
    private val headers: List<String>,
    fileName: String,
    private val isPrivateHost: (String) -> Boolean
) {
    private val active = AtomicInteger(0)
    private val safeName = URLEncoder.encode(fileName.ifBlank { "media" }, "UTF-8").replace("+", "%20")

    val url: String = "http://${server.inetAddress.hostAddress}:${server.localPort}/$token/$safeName"

    init {
        Thread({ acceptLoop() }, "cosmistream-cast-relay").apply { isDaemon = true; start() }
    }

    fun stop() {
        runCatching { server.close() }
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
                    // A receiver dropping the connection (seek / stop) must never crash the app.
                } finally {
                    active.decrementAndGet()
                }
            }, "cosmistream-cast-client").apply { isDaemon = true; start() }
        }
    }

    private fun handle(socket: Socket) {
        // The head is read before the token is checked, from whoever is on the network: bounded in size and time,
        // so a few connections can't hold memory or all of [MAX_CLIENTS].
        socket.soTimeout = HEAD_TIMEOUT_MS
        val deadline = System.nanoTime() + HEAD_TIMEOUT_MS * 1_000_000L
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = readHeadLine(reader, deadline) ?: return
        var range: String? = null
        var count = 0
        while (true) {
            val line = readHeadLine(reader, deadline) ?: return
            if (line.isEmpty()) break
            if (++count > MAX_HEADERS) return
            if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
        }
        val out = socket.getOutputStream()
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty().removePrefix("/")
        val reqToken = path.substringBefore('/')
        // With its query: HLS segment links often carry their access token there.
        val rest = path.substringAfter('/', "")
        if (reqToken != token) {
            writeHead(out, "404 Not Found", listOf("Content-Length: 0", "Connection: close"))
            return
        }
        if (method == "OPTIONS") {
            writeHead(out, "204 No Content", CORS + listOf("Content-Length: 0", "Connection: close"))
            return
        }
        if (method != "GET" && method != "HEAD") {
            writeHead(out, "405 Method Not Allowed", listOf("Content-Length: 0", "Connection: close"))
            return
        }
        if (target.startsWith("/")) {
            serveFile(out, File(target), range, method == "HEAD")
            return
        }
        val to = resolve(rest)
        if (to == null) writeHead(out, "404 Not Found", listOf("Content-Length: 0", "Connection: close"))
        else proxy(out, to, range, method)
    }

    /**
     * The published name maps to [target]; anything else is relative to it (HLS segments, sub-playlists) and must be
     * on the same server: otherwise whoever knows the relay's address could fetch any address through this device,
     * with [headers] attached. Null when refused. (Receivers fetch absolute playlist entries themselves.)
     */
    private fun resolve(rest: String): String? {
        val name = rest.substringBefore('?')
        if (name.isEmpty() || name == safeName) return target
        return runCatching {
            val base = URL(target)
            URL(base, rest).takeIf { sameOrigin(base, it) }?.toString()
        }.getOrNull()
    }

    /** One request head line without its CR LF, or null when it's too long, too slow or cut off. */
    private fun readHeadLine(reader: BufferedReader, deadline: Long): String? {
        val line = StringBuilder()
        while (true) {
            val c = reader.read()
            if (c < 0 || System.nanoTime() > deadline) return null
            if (c == '\n'.code) return line.toString().removeSuffix("\r")
            if (line.length >= MAX_LINE) return null
            line.append(c.toChar())
        }
    }

    private fun sameOrigin(a: URL, b: URL): Boolean {
        fun port(u: URL) = if (u.port >= 0) u.port else u.defaultPort
        return a.protocol.equals(b.protocol, true) && a.host.equals(b.host, true) && port(a) == port(b)
    }

    private fun connect(url: URL, range: String?, method: String, credentials: Boolean): HttpURLConnection =
        (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = false // followed by [proxy], which checks each address
            for (h in headers) {
                val name = h.substringBefore(':').trim()
                val value = h.substringAfter(':', "").trim()
                if (name.isNotEmpty() && (credentials || name.lowercase() !in CREDENTIALS)) setRequestProperty(name, value)
            }
            if (range != null) setRequestProperty("Range", range)
        }

    private fun proxy(out: OutputStream, to: String, range: String?, method: String) {
        var url = URL(to)
        var credentials = true
        var conn = connect(url, range, method, credentials)
        try {
            var hops = 0
            while (conn.responseCode in REDIRECTS) {
                val location = conn.getHeaderField("Location") ?: break
                val next = URL(url, location.trim())
                // The user's own server may redirect within the home network; an internet one may not send us there.
                val allowed = ++hops <= MAX_REDIRECTS && (next.protocol == "http" || next.protocol == "https") &&
                    (!isPrivateHost(next.host) || isPrivateHost(URL(target).host))
                if (!allowed) {
                    conn.disconnect()
                    writeHead(out, "502 Bad Gateway", listOf("Content-Length: 0", "Connection: close"))
                    return
                }
                if (!sameOrigin(url, next)) credentials = false
                conn.disconnect()
                url = next
                conn = connect(url, range, method, credentials)
            }
        } catch (e: IOException) {
            conn.disconnect()
            throw e
        }
        try {
            val code = conn.responseCode
            val head = ArrayList<String>()
            for (name in listOf("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges")) {
                conn.getHeaderField(name)?.let { head += "$name: $it" }
            }
            head += CORS
            head += "Connection: close"
            writeHead(out, "$code ${conn.responseMessage ?: ""}".trim(), head)
            if (method == "HEAD") return
            val input = if (code >= 400) conn.errorStream else conn.inputStream
            input?.use { src ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            out.flush()
        } catch (e: SocketException) {
            // Receiver closed the connection.
        } finally {
            conn.disconnect()
        }
    }

    private fun serveFile(out: OutputStream, file: File, range: String?, headOnly: Boolean) {
        if (!file.isFile) {
            writeHead(out, "404 Not Found", listOf("Content-Length: 0", "Connection: close"))
            return
        }
        val size = file.length()
        val r = DownloadMath.parseRangeRequest(range, size)
        if (r == null) {
            writeHead(out, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$size", "Content-Length: 0", "Connection: close"))
            return
        }
        val (start, end, partial) = r
        val length = (end - start + 1).coerceAtLeast(0L)
        val head = mutableListOf("Content-Type: ${TorrentStreamer.mimeFor(file.name)}", "Accept-Ranges: bytes", "Content-Length: $length")
        if (partial) head += "Content-Range: bytes $start-$end/$size"
        head += CORS
        head += "Connection: close"
        writeHead(out, if (partial) "206 Partial Content" else "200 OK", head)
        if (headOnly || length == 0L) return
        try {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(64 * 1024)
                var left = length
                while (left > 0) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    left -= n
                }
            }
            out.flush()
        } catch (e: SocketException) {
            // Receiver closed the connection.
        }
    }

    private fun writeHead(out: OutputStream, status: String, lines: List<String>) {
        val sb = StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
        lines.forEach { sb.append(it).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    companion object {
        private const val MAX_CLIENTS = 8
        private const val MAX_REDIRECTS = 8
        private const val MAX_LINE = 8192
        private const val MAX_HEADERS = 100
        private const val HEAD_TIMEOUT_MS = 15_000
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val CREDENTIALS = setOf("authorization", "cookie", "proxy-authorization", "x-emby-token", "x-mediabrowser-token")
        private val CORS = listOf(
            "Access-Control-Allow-Origin: *",
            "Access-Control-Allow-Headers: Range, Content-Type",
            "Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges"
        )

        /**
         * Starts a relay for [target] (an http(s) URL or an absolute file path) on the Wi-Fi / Ethernet address, or
         * returns null when the device has no LAN IPv4 address.
         */
        fun start(target: String, headers: List<String>, fileName: String): CastRelay? {
            val addr = lanAddress() ?: return null
            return start(target, headers, fileName, addr, ::isPrivateHost)
        }

        /** [start] on a given local address (tests use loopback). */
        internal fun start(
            target: String, headers: List<String>, fileName: String, addr: InetAddress, isPrivateHost: (String) -> Boolean
        ): CastRelay? {
            val srv = runCatching { ServerSocket(0, 16, addr) }.getOrNull() ?: return null
            val b = ByteArray(16)
            SecureRandom().nextBytes(b)
            val token = b.joinToString("") { "%02x".format(it) }
            return CastRelay(srv, token, target, headers, fileName, isPrivateHost)
        }

        /** Not an address on the public internet (also when it can't be looked up). */
        private fun isPrivateHost(host: String): Boolean = runCatching {
            InetAddress.getAllByName(NetworkAddressPolicy.bareHost(host)).any { NetworkAddressPolicy.isNonPublic(it) }
        }.getOrDefault(true)

        /** The first site-local IPv4 address of an up, non-loopback interface (Wi-Fi / Ethernet preferred). */
        fun lanAddress(): InetAddress? {
            val candidates = ArrayList<Pair<String, InetAddress>>()
            val ifaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull().orEmpty()
            for (ni in ifaces) {
                if (runCatching { !ni.isUp || ni.isLoopback }.getOrDefault(true)) continue
                for (a in ni.inetAddresses.toList()) {
                    if (a is Inet4Address && a.isSiteLocalAddress) candidates += ni.name.orEmpty() to a
                }
            }
            val preferred = candidates.firstOrNull { (n, _) -> n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("ap") }
            return (preferred ?: candidates.firstOrNull())?.second
        }
    }
}
