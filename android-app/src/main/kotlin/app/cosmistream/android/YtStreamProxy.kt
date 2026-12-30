package app.cosmistream.android

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * YouTube's progressive (DASH) stream URLs answer open-ended range requests ("Range: bytes=0-", which FFmpeg sends)
 * with 403; only bounded ranges work — the same reason yt-dlp downloads in chunks. This republishes such URLs on the
 * app's loopback server ([LoopbackHttpServer]) and feeds mpv from consecutive bounded range requests.
 */
internal object YtStreamProxy {
    private const val CHUNK = 8L * 1024 * 1024

    /** [q] with its googlevideo URLs routed through [server] (HLS / unknown-length URLs are left alone). */
    fun playable(q: YtQuality, server: LoopbackHttpServer): YtQuality =
        q.copy(url = proxied(q.url, server), audioUrl = q.audioUrl?.let { proxied(it, server) })

    fun proxied(url: String, server: LoopbackHttpServer): String {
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
        return runCatching { server.publish("youtube.$ext", Source(url, length, mime)) }.getOrDefault(url)
    }

    private fun param(url: String, name: String): String? =
        Regex("[?&]" + Regex.escape(name) + "=([^&]*)").find(url)?.groupValues?.get(1)

    private class Source(private val url: String, override val length: Long, override val mime: String) : LoopbackHttpServer.Source {
        override fun openAt(pos: Long, clientAlive: () -> Boolean): InputStream = Chunked(pos, clientAlive)

        private inner class Chunked(private var pos: Long, private val clientAlive: () -> Boolean) : InputStream() {
            private var conn: HttpURLConnection? = null
            private var input: InputStream? = null
            private var chunkEnd = -1L

            private fun openChunk() {
                val end = minOf(pos + CHUNK - 1, length - 1)
                var attempt = 0
                while (true) {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 15_000
                    c.readTimeout = 30_000
                    c.setRequestProperty("User-Agent", YouTube.BROWSER_USER_AGENT)
                    c.setRequestProperty("Range", "bytes=$pos-$end")
                    try {
                        val code = c.responseCode
                        if (code == 206 || (code == 200 && pos == 0L)) {
                            conn = c
                            input = c.inputStream
                            chunkEnd = end
                            return
                        }
                        c.disconnect()
                        if (code in 400..499 || ++attempt >= 3) throw IOException("YouTube HTTP $code")
                    } catch (e: IOException) {
                        c.disconnect()
                        if (++attempt >= 3 || !clientAlive()) throw e
                    }
                    Thread.sleep(500L * attempt)
                }
            }

            private fun closeChunk() {
                runCatching { input?.close() }
                runCatching { conn?.disconnect() }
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
