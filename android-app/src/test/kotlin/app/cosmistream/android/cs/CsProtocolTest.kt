package app.cosmistream.android.cs

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** The app's decoding of what the isolated plugin process sends, which is untrusted. */
class CsProtocolTest {

    private fun link(url: String) = JSONObject().put("name", "n").put("source", "s").put("url", url)

    private fun decode(vararg links: JSONObject) =
        CsProtocol.decodeResult(JSONObject().put("links", JSONArray(links.toList())).toString())

    @Test
    fun requestRoundTrips() {
        val q = CsProtocol.Request.decode(
            CsProtocol.Request("ab", "Plugin", listOf("A: B", "Ç"), "2020", true, 2, null).encode()
        )
        assertEquals("ab", q.sha256)
        assertEquals(listOf("A: B", "Ç"), q.titles)
        assertTrue(q.isSeries)
        assertEquals(2, q.season)
        assertNull(q.episode)
    }

    @Test
    fun resultRoundTrips() {
        val sent = CsEngine.Link(
            "Name", "Source", "https://cdn.example.com/a.m3u8", "https://example.com/", mapOf("User-Agent" to "x"),
            1080, "M3U8", listOf(CsEngine.Sub("tr", "https://example.com/s.vtt")), "Title"
        )
        val got = CsProtocol.decodeResult(String(CsProtocol.encodeResult(listOf(sent), null))).single()
        assertEquals(sent.url, got.url)
        assertEquals(sent.referer, got.referer)
        assertEquals(sent.headers, got.headers)
        assertEquals(1080, got.quality)
        assertEquals("M3U8", got.type)
        assertEquals("https://example.com/s.vtt", got.subtitles.single().url)
        assertEquals("Title", got.matchedTitle)
    }

    @Test
    fun errorWithoutLinksThrows() {
        val e = assertThrows(IOException::class.java) {
            CsProtocol.decodeResult(String(CsProtocol.encodeResult(null, "no matching title\r\non x")))
        }
        assertEquals("no matching titleon x", e.message)
        for (bad in listOf("", "[]", "{", "null", "[".repeat(100_000))) {
            assertThrows(IOException::class.java) { CsProtocol.decodeResult(bad) }
        }
    }

    @Test
    fun linksToThisDeviceOrTheLocalNetworkAreDropped() {
        val bad = listOf(
            "file:///data/data/app.cosmistream.android/shared_prefs/x.xml",
            "content://app.cosmistream.android.files/x",
            "javascript:alert(1)",
            "/sdcard/x.mp4",
            "http://127.0.0.1:8080/x",
            "http://localhost/x",
            "http://LocalHost./x",
            "http://a.localhost/x",
            "http://printer.local/x",
            "http://10.0.0.1/x",
            "http://192.168.1.1/x",
            "http://169.254.169.254/x",
            "http://2130706433/x",
            "http://0x7f000001/x",
            "http://127.1/x",
            "http://0177.0.0.1/x",
            "http://[::1]/x",
            "http://[::ffff:127.0.0.1]/x",
            "http://[fe80::1]/x",
            "http://user@127.0.0.1/x",
            "http://evil.example\\@127.0.0.1/x",
            "http://%6c%6f%63%61%6c%68%6f%73%74/x",
            "http://１２７.0.0.1/x",
            "http://example.com/a\r\nX: y",
            "https://",
        )
        for (u in bad) assertFalse(u, CsProtocol.safeUrl(u, true))
        val good = listOf(
            "https://cdn.example.com/a.m3u8?t={1}|2", "http://93.184.216.34:8080/v.mp4",
            "https://[2606:4700::1111]/x", "https://example.com/a b.mp4", "https://123.example.com/x",
        )
        for (u in good) assertTrue(u, CsProtocol.safeUrl(u, false))
        assertTrue(CsProtocol.safeUrl("magnet:?xt=urn:btih:abc", true))
        assertFalse(CsProtocol.safeUrl("magnet:?xt=urn:btih:abc", false))
        assertEquals(0, decode(link("http://127.0.0.1/x")).size)
    }

    @Test
    fun fieldsAreBounded() {
        val headers = JSONObject().put("Good", "1").put("Bad Name", "1").put("X", "a\r\nInjected: 1").put("N", 5)
        for (i in 0 until 100) headers.put("H$i", "v")
        val subs = JSONArray((0 until 100).map { JSONObject().put("url", "https://example.com/$it") })
        val got = decode(
            link("https://example.com/a").put("headers", headers).put("subtitles", subs).put("quality", 1e12)
                .put("type", "evil").put("referer", "file:///x").put("name", "a\u202Eb\n".repeat(500))
        ).single()
        assertTrue(got.headers.size <= CsProtocol.MAX_HEADERS)
        assertFalse(got.headers.containsKey("Bad Name"))
        assertFalse(got.headers.containsKey("X"))
        assertFalse(got.headers.containsKey("N"))
        assertEquals(CsProtocol.MAX_SUBS, got.subtitles.size)
        assertTrue(got.quality <= 10_000)
        assertEquals("VIDEO", got.type)
        assertEquals("", got.referer)
        assertEquals(200, got.name.length)
        assertFalse(got.name.any { it == '\u202E' || it == '\n' })
        val many = Array(CsProtocol.MAX_LINKS + 50) { link("https://example.com/$it") }
        assertEquals(CsProtocol.MAX_LINKS, decode(*many).size)
        assertThrows(IOException::class.java) { CsProtocol.readCapped(ByteArray(11).inputStream(), 10) }
    }

    @Test
    fun absurdAnswersAreRefusedBeforeParsing() {
        val n = CsProtocol.MAX_RESULT_ITEMS
        for (bad in listOf(
            "{\"links\":[" + "{},".repeat(n) + "{}]}",
            // A comment holding a quote must not hide what follows from the count.
            "{/*\"*/\"links\":[" + "{},".repeat(n) + "{}]}",
        )) assertThrows(IOException::class.java) { CsProtocol.decodeResult(bad) }
    }

    @Test
    fun theFullestHonestAnswerStillPasses() {
        val subs = (0 until CsProtocol.MAX_SUBS).map { CsEngine.Sub("en", "https://example.com/s$it.vtt") }
        val headers = (0 until CsProtocol.MAX_HEADERS).associate { "H$it" to "a, b" }
        val links = (0 until CsProtocol.MAX_LINKS).map {
            CsEngine.Link("n", "s", "https://example.com/$it", "", headers, 720, "VIDEO", subs, "t")
        }
        val sent = CsProtocol.encodeResult(links, null)
        assertTrue(sent.size <= CsProtocol.MAX_RESULT_BYTES)
        assertEquals(CsProtocol.MAX_LINKS, CsProtocol.decodeResult(String(sent)).size)
    }

    @Test
    fun onlyTheFirstAnswerIsTakenAndNothingEscapesItsReader() {
        val a = CsAnswer()
        assertTrue(a.claim())
        assertFalse(a.claim())
        a.read(object : InputStream() {
            override fun read(): Int = throw OutOfMemoryError()
            override fun read(b: ByteArray): Int = throw OutOfMemoryError()
        })
        assertTrue(a.future.isCompletedExceptionally)
        val b = CsAnswer()
        b.read("{}".byteInputStream())
        assertEquals("{}", b.future.get())
    }

    @Test
    fun connectFailuresKeepTheirType() {
        fun of(e: IOException) = CsProtocol.remoteFailure("${e.javaClass.simpleName}: ${e.message}")
        for (e in listOf(SocketTimeoutException("t"), UnknownHostException("closed.example"), ConnectException("refused"))) {
            val got = of(e)
            assertEquals(e.javaClass, got.javaClass)
            assertEquals(e.message, got.message)
            assertFalse(CsSniBypass.isRetryable(got))
        }
        assertFalse(CsSniBypass.isRetryable(of(IOException("Blocked connection to a local or reserved address: x"))))
        assertTrue(CsSniBypass.isRetryable(of(SocketException("Connection reset"))))
        assertTrue(CsSniBypass.isRetryable(CsProtocol.remoteFailure(null)))
    }

    @Test
    fun trackersOnTheLocalNetworkAreDropped() {
        for (bad in listOf(
            "http://192.168.1.1/announce", "udp://127.0.0.1:80", "udp://router.local:6969", "https://[fe80::1]/a",
            "file:///etc/passwd", "192.168.1.1", "udp://a@10.0.0.1:1",
        )) assertFalse(bad, CsProtocol.safeTracker(bad))
        for (good in listOf("udp://tracker.example.org:1337/announce", "https://93.184.216.34/a", "wss://t.example"))
            assertTrue(good, CsProtocol.safeTracker(good))
        val magnet = CsEngine.Link(
            "n", "s", "magnet:?xt=urn:btih:${"a".repeat(40)}&tr=http%3A%2F%2F192.168.1.1%2F&tr=udp%3A%2F%2Ft.example%3A1",
            "", emptyMap(), 0, "MAGNET", emptyList(), "t",
        )
        assertEquals(listOf("a".repeat(40), "udp://t.example:1"), CsEngine.torrentInfo(magnet))
        val torrent = "d8:announce18:udp://10.0.0.1:80013:announce-listll17:udp://t.example:1ee4:infodee"
        assertEquals(listOf("udp://t.example:1"), CsEngine.parseTorrent(torrent.toByteArray())!!.drop(1))
    }

    @Test
    fun torrentDownloadsPerSearchAreBounded() {
        val many = CsEngine.TorrentBudget()
        repeat(CsEngine.TorrentBudget.MAX_FILES) { assertTrue(many.next(0) > 0) }
        assertEquals(0L, many.next(0))
        val slow = CsEngine.TorrentBudget()
        assertTrue(slow.next(1_000) > 0)
        assertEquals(10L, slow.next(1_000 + CsEngine.TorrentBudget.MAX_MS - 10))
        assertEquals(0L, slow.next(1_000 + CsEngine.TorrentBudget.MAX_MS))
    }

    @Test
    fun aJobIgnoringCancelIsNoticed() {
        val release = CountDownLatch(1)
        val running = CountDownLatch(1)
        val stubborn = CsJob {
            running.countDown()
            while (release.count > 0) runCatching { release.await() }
            null
        }
        assertTrue(stubborn.stopsWithin(0)) // never started
        val pool = Executors.newSingleThreadExecutor()
        try {
            val f = pool.submit(stubborn)
            running.await()
            f.cancel(true)
            assertFalse(stubborn.stopsWithin(50))
            release.countDown()
            assertTrue(stubborn.stopsWithin(5_000))
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun clearanceRoundTrips() {
        val c = CsProtocol.decodeClearance(CsProtocol.encodeClearance("ua", mapOf("cf_clearance" to "v"), 5))
        assertEquals("cf_clearance=v", c.cookieHeader())
        assertEquals("ua", c.userAgent)
        assertNull(CsProtocol.decodeClearance(null))
        assertNull(CsProtocol.decodeClearance("{}"))
    }

    @Test
    fun recognisesIsolatedUidsOnly() {
        assertTrue(CsProcess.isIsolatedUid(99_000))
        assertTrue(CsProcess.isIsolatedUid(99_999))
        assertTrue(CsProcess.isIsolatedUid(1_090_005)) // second user, app zygote range
        assertFalse(CsProcess.isIsolatedUid(10_123))
        assertFalse(CsProcess.isIsolatedUid(1_010_123))
        assertFalse(CsProcess.isIsolatedUid(1000))
    }

    @Test
    fun heapMustStayFullBeforeTheProcessEnds() {
        val g = CsHeapGuard()
        repeat(4) { assertFalse(g.full(95, 100)) }
        assertFalse(g.full(50, 100))
        repeat(4) { assertFalse(g.full(95, 100)) }
        assertTrue(g.full(95, 100))
    }
}
