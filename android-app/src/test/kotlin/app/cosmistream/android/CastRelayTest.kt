package app.cosmistream.android

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class CastRelayTest {
    private val closing = ArrayList<Closeable>()
    private val loopback = InetAddress.getByName("127.0.0.1")

    @After
    fun close() = closing.forEach { it.close() }

    /** Answers every request with what [answer] says for its path, and remembers the request's text. */
    private inner class Upstream(answer: (String) -> Pair<String, String>) {
        private val socket = ServerSocket(0, 16, loopback).also { closing += it }
        val port = socket.localPort
        val requests = CopyOnWriteArrayList<String>()

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val c = runCatching { socket.accept() }.getOrNull() ?: break
                    c.use {
                        val reader = it.getInputStream().bufferedReader()
                        val head = generateSequence { reader.readLine() }.takeWhile { line -> line.isNotEmpty() }.toList()
                        requests += head.joinToString("\n")
                        val (status, extra) = answer(head.first().split(' ')[1])
                        it.getOutputStream().write("HTTP/1.1 $status\r\n$extra\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                    }
                }
            }
        }
    }

    private fun ok() = "200 OK" to "Content-Type: video/mp4"

    /** "localhost" stands for a server on the internet, 127.0.0.1 for one in the home network. */
    private fun relay(target: String): CastRelay =
        CastRelay.start(target, listOf("Authorization: Bearer s3cret", "Referer: http://r/"), "movie.mp4", loopback) { it != "localhost" }!!
            .also { r -> closing += Closeable { r.stop() } }

    /** The status of a GET for [path] appended to the relay's token. */
    private fun status(relay: CastRelay, path: String): Int {
        val u = URL(relay.url)
        Socket(loopback, u.port).use {
            val token = u.path.split('/')[1]
            it.getOutputStream().write("GET /$token/$path HTTP/1.1\r\n\r\n".toByteArray())
            return it.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
        }
    }

    @Test
    fun servesTheStreamAndItsNeighbours() {
        val up = Upstream { ok() }
        val relay = relay("http://127.0.0.1:${up.port}/dir/movie.mp4")
        assertEquals(200, status(relay, "movie.mp4"))
        assertEquals(200, status(relay, "seg1.ts"))
        assertTrue(up.requests[0].startsWith("GET /dir/movie.mp4 "))
        assertTrue(up.requests[1].startsWith("GET /dir/seg1.ts "))
        assertTrue("Authorization: Bearer s3cret" in up.requests[1])
    }

    @Test
    fun cannotBeAimedAtAnotherServer() {
        val up = Upstream { ok() }
        val other = Upstream { ok() }
        val relay = relay("http://127.0.0.1:${up.port}/movie.mp4")
        assertEquals(404, status(relay, "http://127.0.0.1:${other.port}/x"))
        assertEquals(404, status(relay, "//127.0.0.1:${other.port}/x"))
        assertEquals(404, status(relay, "https://127.0.0.1:${up.port}/x"))
        assertTrue(other.requests.isEmpty() && up.requests.isEmpty())
    }

    @Test
    fun segmentLinksKeepTheirQuery() {
        val up = Upstream { ok() }
        val relay = relay("http://127.0.0.1:${up.port}/dir/index.m3u8?token=list")
        assertEquals(200, status(relay, "seg.ts?token=abc&x=1/2"))
        // The published name is the target itself, whatever a receiver appends to it.
        assertEquals(200, status(relay, "movie.mp4?cache=1"))
        assertTrue(up.requests[0].startsWith("GET /dir/seg.ts?token=abc&x=1/2 "))
        assertTrue(up.requests[1].startsWith("GET /dir/index.m3u8?token=list "))
    }

    @Test
    fun oversizedRequestHeadsAreDropped() {
        val up = Upstream { ok() }
        val relay = relay("http://127.0.0.1:${up.port}/movie.mp4")
        val u = URL(relay.url)
        val token = u.path.split('/')[1]
        fun answer(request: String): String? = Socket(loopback, u.port).use {
            it.soTimeout = 10_000
            // The relay may hang up while we are still sending: a reset is as good as no answer.
            runCatching {
                it.getOutputStream().write(request.toByteArray())
                it.getInputStream().bufferedReader().readLine()
            }.getOrNull()
        }
        assertEquals(null, answer("GET /$token/movie.mp4?" + "a".repeat(9000) + " HTTP/1.1\r\n\r\n"))
        assertEquals(null, answer("GET /$token/movie.mp4 HTTP/1.1\r\n" + "X: 1\r\n".repeat(101) + "\r\n"))
        assertTrue(up.requests.isEmpty())
        assertTrue(answer("GET /$token/movie.mp4 HTTP/1.1\r\n" + "X: 1\r\n".repeat(100) + "\r\n")!!.contains(" 200 "))
    }

    @Test
    fun wrongTokenGetsNothing() {
        val up = Upstream { ok() }
        val relay = relay("http://127.0.0.1:${up.port}/movie.mp4")
        Socket(loopback, URL(relay.url).port).use {
            it.getOutputStream().write("GET /0000/movie.mp4 HTTP/1.1\r\n\r\n".toByteArray())
            assertTrue(" 404 " in it.getInputStream().bufferedReader().readLine())
        }
        assertTrue(up.requests.isEmpty())
    }

    @Test
    fun internetServerCannotRedirectIntoTheHomeNetwork() {
        val inside = Upstream { ok() }
        val outside = Upstream { "302 Found" to "Location: http://127.0.0.1:${inside.port}/admin" }
        assertEquals(502, status(relay("http://localhost:${outside.port}/movie.mp4"), "movie.mp4"))
        assertTrue(inside.requests.isEmpty())
    }

    @Test
    fun ownServerMayRedirectButSignInStaysBehind() {
        val cdn = Upstream { ok() }
        val home = Upstream { "302 Found" to "Location: http://127.0.0.1:${cdn.port}/file" }
        assertEquals(200, status(relay("http://127.0.0.1:${home.port}/movie.mp4"), "movie.mp4"))
        val seen = cdn.requests.single()
        assertTrue("Referer: http://r/" in seen)
        assertTrue("Authorization" !in seen)
    }
}
