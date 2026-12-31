package app.cosmistream.android

import java.io.IOException
import java.io.InputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * YouTube's progressive (DASH) stream URLs answer open-ended range requests ("Range: bytes=0-", which FFmpeg sends)
 * with 403; only bounded ranges work — the same reason yt-dlp downloads in chunks. This republishes such URLs on the
 * app's loopback server ([LoopbackHttpServer]) and feeds mpv from consecutive bounded range requests.
 */
internal object YtStreamProxy {
    private const val CHUNK = 8L * 1024 * 1024

    /** [q] with its googlevideo URLs routed through [server] (HLS / unknown-length URLs are left alone). */
    fun playable(q: YtQuality, server: LoopbackHttpServer, page: String): YtQuality {
        val links = Links(page)
        return q.copy(url = proxied(q.url, server, links), audioUrl = q.audioUrl?.let { proxied(it, server, links) })
    }

    /** Fresh links of the video at [page], for when YouTube refuses the ones it gave; picture and sound share them. */
    internal class Links(private val page: String) {
        private var fresh: List<String> = emptyList()
        private var asked = 0

        /** Another link to the format of [refused] (same itag and length), or null. Blocking. */
        @Synchronized fun instead(refused: String): String? {
            fun same(u: String) = u != refused && param(u, "itag") == param(refused, "itag") && param(u, "clen") == param(refused, "clen")
            fresh.firstOrNull(::same)?.let { return it }
            if (asked++ >= 2) return null
            fresh = YouTube.video(page).qualities.flatMap { listOfNotNull(it.url, it.audioUrl) }
            return fresh.firstOrNull(::same)
        }
    }

    internal fun proxied(url: String, server: LoopbackHttpServer, links: Links): String {
        if (!url.contains("googlevideo.com/videoplayback")) return url
        val length = param(url, "clen")?.toLongOrNull()?.takeIf { it > 0 } ?: return url
        val mime = param(url, "mime")?.let { URLDecoder.decode(it, "UTF-8") } ?: "video/mp4"
        val ext = when {
            mime.contains("webm") -> "webm"
            mime.startsWith("audio") -> "m4a"
            else -> "mp4"
        }
        // Without the network permission even the loopback socket can't be opened: the address as it is, and the
        // player says what fails.
        return runCatching { server.publish("youtube.$ext", Source(url, length, mime, links)) }.getOrDefault(url)
    }

    private fun param(url: String, name: String): String? =
        Regex("[?&]" + Regex.escape(name) + "=([^&]*)").find(url)?.groupValues?.get(1)

    /**
     * YouTube ties a link to the address that asked for it ("ip=" in the link) and answers 403 to any other. With both
     * IPv4 and IPv6 the video's server could be reached over the other one, so its addresses are chosen by the link's.
     */
    private fun clientFor(v6: Boolean): OkHttpClient = if (v6) overV6 else overV4

    private val base by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }
    private val overV6 by lazy { base.newBuilder().dns(Family(true)).build() }
    private val overV4 by lazy { base.newBuilder().dns(Family(false)).build() }

    private class Family(private val v6: Boolean) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            return all.filter { (it is Inet6Address) == v6 }.ifEmpty { all }
        }
    }

    /** The link was issued to an IPv6 address. */
    internal fun issuedToV6(url: String): Boolean = param(url, "ip")?.let { URLDecoder.decode(it, "UTF-8") }?.contains(':') == true

    private class Source(@Volatile private var url: String, override val length: Long, override val mime: String,
                         private val links: Links) : LoopbackHttpServer.Source {

        override fun openAt(pos: Long, clientAlive: () -> Boolean): InputStream = Chunked(pos, clientAlive)

        private inner class Chunked(private var pos: Long, private val clientAlive: () -> Boolean) : InputStream() {
            private var conn: Response? = null
            private var input: InputStream? = null
            private var chunkEnd = -1L

            private fun openChunk() {
                val end = minOf(pos + CHUNK - 1, length - 1)
                var attempt = 0
                while (true) {
                    // The link's own address family first; refused, the other one (a link can name neither).
                    val link = url
                    val c = clientFor(issuedToV6(link) == (attempt % 2 == 0))
                    try {
                        val res = c.newCall(Request.Builder().url(link)
                            .header("User-Agent", YouTube.BROWSER_USER_AGENT)
                            .header("Accept-Encoding", "identity")
                            .header("Range", "bytes=$pos-$end").build()).execute()
                        val code = res.code
                        if (code == 206 || (code == 200 && pos == 0L)) {
                            conn = res
                            input = res.body.byteStream()
                            chunkEnd = end
                            return
                        }
                        res.close()
                        throw IOException("YouTube HTTP $code")
                    } catch (e: IOException) {
                        if (++attempt >= 6 || !clientAlive()) throw e
                    }
                    // Refused over both: now and then a link is bad from the start, and a new one works.
                    if (attempt % 2 == 0) runCatching { links.instead(link) }.getOrNull()?.let { url = it }
                    Thread.sleep(250L * attempt)
                }
            }

            private fun closeChunk() {
                runCatching { input?.close() }
                runCatching { conn?.close() }
                input = null
                conn = null
            }

            override fun read(): Int {
                val b = ByteArray(1)
                return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (true) {
                    if (pos >= length) return -1
                    if (input == null) openChunk()
                    val want = minOf(len.toLong(), chunkEnd - pos + 1).toInt()
                    val n = input!!.read(b, off, want)
                    if (n < 0) {
                        closeChunk()
                        if (pos <= chunkEnd) throw IOException("YouTube closed the connection early")
                        continue
                    }
                    pos += n
                    if (pos > chunkEnd) closeChunk()
                    return n
                }
            }

            override fun close() = closeChunk()
        }
    }
}
