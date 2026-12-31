package app.cosmistream.android

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class LoopbackHttpServerTest {
    private val server = LoopbackHttpServer("test")

    @After
    fun close() = server.close()

    private class Bytes(private val data: ByteArray) : LoopbackHttpServer.Source {
        override val length = data.size.toLong()
        override val mime = "video/mp4"
        override fun openAt(pos: Long, clientAlive: () -> Boolean): InputStream =
            ByteArrayInputStream(data, pos.toInt(), data.size - pos.toInt())
    }

    private fun open(url: String) = URL(url).openConnection() as HttpURLConnection

    @Test
    fun servesRangesOnLoopbackUnderARandomToken() {
        val first = server.publish("a b.mp4", Bytes("0123456789".toByteArray()))
        val second = server.publish("a b.mp4", Bytes(ByteArray(1)))
        assertTrue(Regex("""http://127\.0\.0\.1:\d+/[0-9a-f]{32}/a%20b\.mp4""").matches(first))
        assertNotEquals(first, second)
        val c = open(first).apply { setRequestProperty("Range", "bytes=2-4") }
        assertEquals(206, c.responseCode)
        assertEquals("234", c.inputStream.reader().readText())
    }

    @Test
    fun unknownTokenAndForgottenSourcesAreNotFound() {
        val url = server.publish("a.mp4", Bytes(ByteArray(4)))
        assertEquals(404, open(url.replace(Regex("[0-9a-f]{32}"), "0".repeat(32))).responseCode)
        server.unpublishAll()
        assertEquals(404, open(url).responseCode)
    }

    @Test
    fun youTubeProxyOnlyTakesGoogleVideoOfKnownLength() {
        for (url in listOf("https://example.com/videoplayback?clen=5", "https://r1.googlevideo.com/videoplayback?itag=1",
            "https://r1.googlevideo.com/videoplayback?clen=0")) {
            assertEquals(url, YtStreamProxy.proxied(url, server, YtStreamProxy.Links("p")))
        }
        val local = YtStreamProxy.proxied("https://r1.googlevideo.com/videoplayback?clen=5&mime=audio%2Fmp4", server, YtStreamProxy.Links("p"))
        assertTrue(local.startsWith("http://127.0.0.1:") && local.endsWith("/youtube.m4a"))
    }
}
