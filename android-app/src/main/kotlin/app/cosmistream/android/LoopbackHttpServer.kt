package app.cosmistream.android

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * A tiny HTTP/1.1 server on 127.0.0.1 that serves registered byte sources with Range support, for things mpv can't
 * open itself: content:// URIs whose file descriptor it can't use, and torrent downloads played while they download.
 * Each source is reachable only under its own random token. One thread per connection (players open few).
 */
class LoopbackHttpServer(private val name: String) {

    /** A seekable resource of known [length]. */
    interface Source {
        val length: Long
        val mime: String
        /**
         * A stream positioned at [pos]. May block in read() until data exists (torrents); [clientAlive] says whether
         * the player is still connected so a blocked read can give up.
         */
        fun openAt(pos: Long, clientAlive: () -> Boolean): InputStream
    }

    private val sources = ConcurrentHashMap<String, Source>()
    private val activeClients = AtomicInteger(0)
    @Volatile private var server: ServerSocket? = null
    private val lock = Any()

    /** Registers [source]; returns its URL. [fileName] only makes the URL readable (and gives mpv an extension). */
    fun publish(fileName: String, source: Source): String {
        val srv = ensureStarted()
        val token = randomToken()
        sources[token] = source
        val safe = URLEncoder.encode(fileName.ifBlank { "media" }, "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:${srv.localPort}/$token/$safe"
    }

    /** Forgets every source (open connections finish or fail on their own). */
    fun unpublishAll() {
        sources.clear()
    }

    /** What is published now, for [unpublish]. */
    fun published(): Set<String> = sources.keys.toSet()

    /** Forgets these sources only. */
    fun unpublish(tokens: Set<String>) {
        tokens.forEach { sources.remove(it) }
    }

    fun close() {
        sources.clear()
        synchronized(lock) {
            runCatching { server?.close() }
            server = null
        }
    }

    private fun ensureStarted(): ServerSocket = synchronized(lock) {
        server?.takeIf { !it.isClosed }?.let { return it }
        val srv = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = srv
        Thread({ acceptLoop(srv) }, "$name-http").apply { isDaemon = true; start() }
        srv
    }

    private fun acceptLoop(srv: ServerSocket) {
        while (!srv.isClosed) {
            val socket = try {
                srv.accept()
            } catch (e: IOException) {
                if (srv.isClosed) return
                try { Thread.sleep(250) } catch (ie: InterruptedException) { return }
                continue
            }
            if (activeClients.incrementAndGet() > MAX_CLIENTS) {
                activeClients.decrementAndGet()
                runCatching { socket.use { writeHead(it.getOutputStream(), "503 Service Unavailable", listOf("Content-Length: 0", "Connection: close")) } }
                continue
            }
            try {
                Thread({
                    try {
                        socket.use { handle(it) }
                    } catch (t: Throwable) {
                        // Never crash the app from a client thread; the player only sees the stream end early.
                        android.util.Log.w("CosmiStream", "$name server: ${LogRedact.err(t)}")
                    } finally {
                        activeClients.decrementAndGet()
                    }
                }, "$name-client").apply { isDaemon = true; start() }
            } catch (t: Throwable) {
                activeClients.decrementAndGet()
                runCatching { socket.close() }
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 30_000
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = reader.readLine() ?: return
        var range: String? = null
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
        }
        val out = socket.getOutputStream()
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0)
        val token = parts.getOrNull(1)?.removePrefix("/")?.substringBefore('/')
        val source = token?.let { sources[it] }
        if ((method != "GET" && method != "HEAD") || source == null) {
            writeHead(out, "404 Not Found", listOf("Content-Length: 0", "Connection: close"))
            return
        }
        val size = source.length
        val r = DownloadMath.parseRangeRequest(range, size)
        if (r == null) {
            writeHead(out, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$size", "Content-Length: 0", "Connection: close"))
            return
        }
        val (start, end, partial) = r
        val length = (end - start + 1).coerceAtLeast(0L)
        val headers = mutableListOf("Content-Type: ${source.mime}", "Accept-Ranges: bytes", "Content-Length: $length", "Connection: close")
        if (partial) headers += "Content-Range: bytes $start-$end/$size"
        writeHead(out, if (partial) "206 Partial Content" else "200 OK", headers)
        if (method == "HEAD" || length == 0L) return
        try {
            source.openAt(start) { !clientGone(socket) }.use { input ->
                val buf = ByteArray(64 * 1024)
                var left = length
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    left -= n
                }
            }
            out.flush()
        } catch (e: SocketException) {
            // Player closed the connection (seek / stop).
        }
    }

    private fun writeHead(out: OutputStream, status: String, headers: List<String>) {
        val sb = StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
        headers.forEach { sb.append(it).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun randomToken(): String {
        val b = ByteArray(16)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_CLIENTS = 8

        /** True once the peer closed its side (players send nothing after the request). */
        fun clientGone(socket: Socket): Boolean = try {
            val old = socket.soTimeout
            socket.soTimeout = 1
            try { socket.getInputStream().read() < 0 } finally { socket.soTimeout = old }
        } catch (e: SocketTimeoutException) {
            false
        } catch (e: IOException) {
            true
        }
    }
}
