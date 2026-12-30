package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.Collections

class SignInRelayTest {
    private val headers = listOf("Authorization: Bearer S", "Cookie: a=1, b=2", "Referer: https://ref.example/", "X-Other: 1")

    @Test
    fun onlySignedInWebStreamsAreRelayed() {
        assertTrue(SignInRelay.needed("https://media.example/a.mkv", headers))
        assertFalse(SignInRelay.needed("https://media.example/a.mkv", listOf("Referer: https://ref.example/")))
        assertFalse(SignInRelay.needed("http://127.0.0.1:8080/t/a.mkv", headers))
        assertFalse(SignInRelay.needed("fdclose://12", headers))
        assertFalse(SignInRelay.needed("rtsp://cam.example/1", headers))
    }

    @Test
    fun otherHostsGetNoSignIn() {
        val relay = SignInRelay.start("https://media.example/a.m3u8", headers)!!
        try {
            val own = relay.headersFor("https://media.example/seg.ts", mapOf("User-Agent" to "p"))
            assertEquals("Bearer S", own["Authorization"])
            assertEquals("a=1, b=2", own["Cookie"])
            assertEquals("p", own["User-Agent"])
            val other = relay.headersFor("https://cdn.example/seg.ts", mapOf("User-Agent" to "p"))
            assertEquals(setOf("User-Agent", "Referer"), other.keys)
            assertNull(relay.headersFor("http://media.example/seg.ts", emptyMap())["Cookie"])
        } finally {
            relay.stop()
        }
    }

    @Test
    fun escapesWhatARequestLineCannotCarry() {
        val relay = SignInRelay.start("https://media.example/a", headers)!!
        try {
            assertTrue(relay.wrap("https://media.example/A film é.mkv?x=%20").endsWith("/0/A%20film%20%C3%A9.mkv?x=%20"))
        } finally {
            relay.stop()
        }
    }

    @Test
    fun rewritesEveryHlsAddress() {
        val text = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"/k/key\"\n#EXT-X-MAP:URI=\"init.mp4\"\nseg1.ts?t=1\n" +
            "https://cdn.example/seg2.ts\n//cdn2.example/seg3.ts\n"
        val out = SignInRelay.rewriteHls(text, "https://media.example/v/list.m3u8?x=1") { "R[$it]" }.lines()
        assertEquals("#EXT-X-KEY:METHOD=AES-128,URI=\"R[https://media.example/k/key]\"", out[1])
        assertEquals("#EXT-X-MAP:URI=\"R[https://media.example/v/init.mp4]\"", out[2])
        assertEquals("R[https://media.example/v/seg1.ts?t=1]", out[3])
        assertEquals("R[https://cdn.example/seg2.ts]", out[4])
        assertEquals("R[https://cdn2.example/seg3.ts]", out[5])
    }

    @Test
    fun rewritesAbsoluteDashAddressesAndKeepsTemplates() {
        val text = """<MPD><BaseURL>https://cdn.example/v/</BaseURL><SegmentTemplate media="/s/${'$'}Number${'$'}.m4s?a=1&amp;b=2" initialization="init.mp4"/></MPD>"""
        val out = SignInRelay.rewriteDash(text, "https://media.example/v/m.mpd") { "R[$it]" }
        assertTrue(out, "<BaseURL>R[https://cdn.example/v/]</BaseURL>" in out)
        assertTrue(out, """media="R[https://media.example/s/${'$'}Number${'$'}.m4s?a=1&amp;b=2]"""" in out)
        assertTrue(out, """initialization="init.mp4"""" in out)
    }

    /** A server answering each request with [reply]; records the request heads. */
    private class Origin(val reply: (path: String) -> String) : AutoCloseable {
        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}"
        val seen: MutableList<String> = Collections.synchronizedList(ArrayList())
        init {
            Thread {
                while (!socket.isClosed) runCatching {
                    socket.accept().use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val head = StringBuilder()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            head.append(line).append('\n')
                        }
                        seen += head.toString()
                        s.getOutputStream().write(reply(head.toString().split(' ')[1]).toByteArray())
                    }
                }
            }.apply { isDaemon = true }.start()
        }
        override fun close() = socket.close()
    }

    private fun ok(type: String, body: String) =
        "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    @Test
    fun relaysPlaylistSegmentsAndRedirects() {
        Origin { ok("video/mp2t", "OTHER") }.use { cdn ->
            // The same machine by another name: a different host as far as the sign-in goes.
            val elsewhere = cdn.url.replace("127.0.0.1", "localhost")
            Origin { path ->
                when (path) {
                    "/live/list.m3u8" -> ok("application/x-mpegURL", "#EXTM3U\nseg.ts\n$elsewhere/far.ts\n")
                    "/live/moved" -> "HTTP/1.1 302 Found\r\nLocation: $elsewhere/far.ts\r\nContent-Length: 0\r\n\r\n"
                    else -> ok("video/mp2t", "OWN")
                }
            }.use { own ->
                val stream = "${own.url}/live/list.m3u8"
                val relay = SignInRelay.start(stream, headers)!!
                try {
                    val lines = URL(relay.wrap(stream)).readText().trim().lines()
                    assertTrue(lines.all { it.startsWith("#") || it.startsWith("http://127.0.0.1:") })
                    assertEquals("OWN", URL(lines[1]).readText())
                    assertEquals("OTHER", URL(lines[2]).readText())
                    assertTrue(own.seen.all { "Authorization: Bearer S" in it })
                    assertFalse(cdn.seen.any { "Bearer S" in it || "Cookie" in it })

                    val ranged = URL(relay.wrap("${own.url}/live/moved")).openConnection() as HttpURLConnection
                    ranged.setRequestProperty("Range", "bytes=1-")
                    assertEquals("OTHER", ranged.inputStream.bufferedReader().readText())
                    assertTrue("Range: bytes=1-" in cdn.seen.last())
                    assertFalse("Bearer S" in cdn.seen.last())

                    val wrong = URL(relay.wrap(stream).replace(Regex("/[0-9a-f]{32}/"), "/0/")).openConnection() as HttpURLConnection
                    assertEquals(404, wrong.responseCode)
                } finally {
                    relay.stop()
                }
            }
        }
    }
}
