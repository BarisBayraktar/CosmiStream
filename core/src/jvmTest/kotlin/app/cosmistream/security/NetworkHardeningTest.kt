package app.cosmistream.security

import app.cosmistream.addon.StremioJson
import app.cosmistream.addon.UBlockOriginFilters
import app.cosmistream.addon.http.Request
import app.cosmistream.iptv.M3uIptvProvider
import app.cosmistream.net.NetworkAddressPolicy
import app.cosmistream.net.SafeHttp
import app.cosmistream.net.UrlPolicy
import app.cosmistream.player.MpvIpcPlayer
import app.cosmistream.search.MagnetHtmlParser
import app.cosmistream.trakt.TraktClient
import app.cosmistream.watchtogether.SyncplayProcessClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpRequest
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetworkHardeningTest {

    private fun ip(s: String): InetAddress = InetAddress.getByName(s)

    private val realResolver = NetworkAddressPolicy.resolver

    @BeforeTest
    fun fakeDns() {
        // Never hit real DNS in tests: literal IPs resolve to themselves, names via this table.
        NetworkAddressPolicy.resolver = { host ->
            when (host.lowercase()) {
                "public.test" -> arrayOf(ip("93.184.216.34"))
                "rebind.test" -> arrayOf(ip("93.184.216.34"), ip("10.0.0.5"))
                "localhost" -> arrayOf(InetAddress.getLoopbackAddress())
                else -> {
                    // Only IP literals; anything else would be a real DNS lookup.
                    require(host.contains(':') || host.all { c -> c.isDigit() || c == '.' }) {
                        "unexpected DNS lookup $host"
                    }
                    InetAddress.getAllByName(host)
                }
            }
        }
    }

    @AfterTest
    fun restoreDns() {
        NetworkAddressPolicy.resolver = realResolver
    }

    @Test
    fun privateAndSpecialAddressesAreClassifiedNonPublic() {
        val blocked = listOf(
            "127.0.0.1", "127.8.9.10", "0.0.0.0", "10.1.2.3", "172.16.0.1", "172.31.255.255",
            "192.168.1.1", "169.254.169.254", "100.64.0.1", "100.127.255.254", "224.0.0.1",
            "255.255.255.255", "198.18.0.1", "::", "::1", "fe80::1", "febf::1", "fc00::1", "fdff::1",
            "ff02::1", "::127.0.0.1", "::10.0.0.1", "2002:7f00:0001::1", "2002:c0a8:0101::",
            "2001:0:4136:e378:8000:63bf:80ff:fffe", // Teredo, client = ~80ff:fffe = 127.0.0.1
            "64:ff9b::a9fe:a9fe", "2001:db8::1"
        )
        for (a in blocked) {
            assertTrue(NetworkAddressPolicy.isNonPublic(ip(a)), "$a must be non-public")
        }
        val public = listOf("93.184.216.34", "1.1.1.1", "172.32.0.1", "100.128.0.1", "2606:4700:4700::1111",
            "2002:5db8:d822::1")
        for (a in public) {
            assertFalse(NetworkAddressPolicy.isNonPublic(ip(a)), "$a must be public")
        }
    }

    @Test
    fun ipv4MappedIpv6IsCheckedAsIpv4() {
        // Raw IPv4-mapped bytes (::ffff:127.0.0.1 / ::ffff:169.254.169.254) as an AAAA answer could carry.
        val mappedLoop = ByteArray(16).also { it[10] = -1; it[11] = -1; it[12] = 127; it[15] = 1 }
        assertTrue(NetworkAddressPolicy.isNonPublicV6(mappedLoop))
        val mappedMeta = ByteArray(16).also {
            it[10] = -1; it[11] = -1; it[12] = 169.toByte(); it[13] = 254.toByte(); it[14] = 169.toByte(); it[15] = 254.toByte()
        }
        assertTrue(NetworkAddressPolicy.isNonPublicV6(mappedMeta))
        val mappedPublic = ByteArray(16).also { it[10] = -1; it[11] = -1; it[12] = 1; it[13] = 1; it[14] = 1; it[15] = 1 }
        assertFalse(NetworkAddressPolicy.isNonPublicV6(mappedPublic))
        assertFailsWith<IllegalArgumentException> {
            SafeHttp.checkTarget(URI("http://[::ffff:127.0.0.1]/"), UrlPolicy.PUBLIC)
        }
        assertFailsWith<IllegalArgumentException> {
            SafeHttp.checkTarget(URI("http://[::ffff:a9fe:a9fe]/latest/meta-data"), UrlPolicy.PUBLIC)
        }
    }

    @Test
    fun publicPolicyRejectsPrivateTargetsAndLanPolicyAllowsThem() {
        for (u in listOf("http://127.0.0.1:8080/", "http://localhost/", "http://foo.localhost/",
            "http://[::1]/", "http://169.254.169.254/", "http://rebind.test/", "http://2130706433/")) {
            assertFailsWith<IllegalArgumentException>(u) { SafeHttp.checkTarget(URI(u), UrlPolicy.PUBLIC) }
        }
        assertFalse(SafeHttp.checkTarget(URI("https://public.test/manifest.json"), UrlPolicy.PUBLIC))
        assertTrue(SafeHttp.checkTarget(URI("http://192.168.1.20:8080/jsonrpc"), UrlPolicy.USER_LAN))
        assertFailsWith<IllegalArgumentException> {
            SafeHttp.checkTarget(URI("file:///etc/passwd"), UrlPolicy.USER_LAN)
        }
    }

    private fun server(handler: (com.sun.net.httpserver.HttpExchange) -> Unit): HttpServer =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { ex -> runCatching { handler(ex) }; ex.close() }
            start()
        }

    private fun get(url: String): HttpRequest =
        HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(5)).GET().build()

    @Test
    fun publicPolicyRefusesLoopbackServerEvenBeforeConnecting() = runBlocking<Unit> {
        val srv = server { ex -> ex.sendResponseHeaders(200, 2); ex.responseBody.write("ok".toByteArray()) }
        try {
            val url = "http://127.0.0.1:${srv.address.port}/"
            assertFailsWith<IllegalArgumentException> {
                SafeHttp.sendString(SafeHttp.newClient(), get(url))
            }
            // Opt-in for a user-configured LAN service works.
            assertEquals("ok", SafeHttp.sendString(SafeHttp.newClient(), get(url), policy = UrlPolicy.USER_LAN).body)
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun redirectsAreFollowedManuallyAndRevalidated() = runBlocking<Unit> {
        var authSeenOnTarget: String? = "unset"
        val srv = server { ex ->
            when (ex.requestURI.path) {
                "/hop" -> {
                    ex.responseHeaders.add("Location", "/final")
                    ex.sendResponseHeaders(302, -1)
                }
                "/final" -> {
                    ex.sendResponseHeaders(200, 4); ex.responseBody.write("done".toByteArray())
                }
                "/loop" -> {
                    ex.responseHeaders.add("Location", "/loop")
                    ex.sendResponseHeaders(302, -1)
                }
                "/evil" -> {
                    ex.responseHeaders.add("Location", "file:///etc/passwd")
                    ex.sendResponseHeaders(302, -1)
                }
                "/to-other-origin" -> {
                    ex.responseHeaders.add("Location", "http://localhost:${ex.localAddress.port}/creds")
                    ex.sendResponseHeaders(307, -1)
                }
                "/creds" -> {
                    authSeenOnTarget = ex.requestHeaders.getFirst("Authorization")
                    ex.sendResponseHeaders(200, 2); ex.responseBody.write("ok".toByteArray())
                }
                else -> ex.sendResponseHeaders(404, -1)
            }
        }
        try {
            val base = "http://127.0.0.1:${srv.address.port}"
            val client = SafeHttp.newClient()
            assertEquals("done", SafeHttp.sendString(client, get("$base/hop"), policy = UrlPolicy.USER_LAN).body)
            assertFailsWith<IllegalStateException> {
                SafeHttp.sendString(client, get("$base/loop"), policy = UrlPolicy.USER_LAN)
            }
            assertFailsWith<IllegalArgumentException> {
                SafeHttp.sendString(client, get("$base/evil"), policy = UrlPolicy.USER_LAN)
            }
            // No-redirect policy (Kodi/Jellyfin): the 302 is returned, never followed.
            val noFollow = SafeHttp.sendString(
                client, get("$base/hop"), requireSuccess = false, policy = UrlPolicy.USER_LAN_NO_REDIRECTS
            )
            assertEquals(302, noFollow.statusCode)
            // Cross-origin (different host name => different origin): Authorization is stripped.
            val withAuth = HttpRequest.newBuilder(URI("$base/to-other-origin"))
                .header("Authorization", "Basic c2VjcmV0").GET().build()
            assertEquals("ok", SafeHttp.sendString(client, withAuth, policy = UrlPolicy.USER_LAN).body)
            assertNull(authSeenOnTarget)
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun redirectFromPublicTargetIntoPrivateNetworkIsBlocked() {
        // The initial target is public, so even a LAN-allowing policy must not let a redirect hop
        // land on a private address. Simulated through checkTarget with the derived hop policy.
        val initialPrivate = SafeHttp.checkTarget(URI("https://public.test/list.m3u"), UrlPolicy.USER_LAN)
        assertFalse(initialPrivate)
        val hopPolicy = UrlPolicy.USER_LAN.copy(allowPrivateNetwork = initialPrivate)
        assertFailsWith<IllegalArgumentException> {
            SafeHttp.checkTarget(URI("http://192.168.0.1/admin"), hopPolicy)
        }
    }

    @Test
    fun slowDripBodyHitsWholeBodyDeadline() = runBlocking<Unit> {
        val drip = object : InputStream() {
            override fun read(): Int { Thread.sleep(40); return 'a'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int { Thread.sleep(40); b[off] = 'a'.code.toByte(); return 1 }
        }
        val start = System.nanoTime()
        assertFailsWith<IOException> {
            SafeHttp.readBodyWithDeadline(drip, 10_000_000, Duration.ofMillis(300))
        }
        assertTrue(Duration.ofNanos(System.nanoTime() - start) < Duration.ofSeconds(5))

        val stalled = object : InputStream() {
            override fun read(): Int { Thread.sleep(60_000); return -1 }
            override fun read(b: ByteArray, off: Int, len: Int): Int { Thread.sleep(60_000); return -1 }
        }
        val start2 = System.nanoTime()
        assertFailsWith<IOException> {
            SafeHttp.readBodyWithDeadline(stalled, 1024, Duration.ofMillis(300))
        }
        assertTrue(Duration.ofNanos(System.nanoTime() - start2) < Duration.ofSeconds(5))
    }

    @Test
    fun slowDripHttpServerTimesOut() = runBlocking<Unit> {
        val srv = server { ex ->
            ex.sendResponseHeaders(200, 0)
            repeat(100) { ex.responseBody.write('x'.code); ex.responseBody.flush(); Thread.sleep(50) }
        }
        try {
            val url = "http://127.0.0.1:${srv.address.port}/"
            assertFailsWith<IOException> {
                SafeHttp.sendString(
                    SafeHttp.newClient(), get(url), policy = UrlPolicy.USER_LAN, bodyDeadline = Duration.ofMillis(400)
                )
            }
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun stremioSubtitleUrlsAndHintsAreValidated() {
        val json = """
            { "subtitles": [
              { "id": "a", "url": "https://subs.example.com/a.srt", "lang": "en" },
              { "id": "b", "url": "file:///etc/passwd" },
              { "id": "c", "url": "https://x.example/a.srt\r\nX-Evil: 1" },
              { "id": "d", "url": "javascript:alert(1)" }
            ] }
        """.trimIndent()
        val subs = StremioJson.subtitles(json)
        assertEquals(listOf("a"), subs.map { it.id })

        val streams = StremioJson.streams(
            """
            { "streams": [ { "url": "https://cdn.example/a.mp4", "behaviorHints": {
                "bingeGroup": "g1",
                "evil": "x\r\nInjected: 1",
                "proxyHeaders": { "request": { "User-Agent": "UA/1", "Referer": "https://r\r\nX: y", "Bad Name": "v" } }
            } } ] }
            """.trimIndent()
        )
        val hints = streams.single().behaviorHints
        assertEquals("g1", hints["bingeGroup"])
        assertFalse(hints.containsKey("evil"))
        assertEquals("UA/1", hints["proxyHeaders.request.User-Agent"])
        assertFalse(hints.keys.any { it.contains("Referer") || it.contains("Bad Name") })
    }

    @Test
    fun uBlockFilterBlocksByHostSuffixOnly() = runBlocking<Unit> {
        assertTrue(UBlockOriginFilters.isBlockedHost("doubleclick.net"))
        assertTrue(UBlockOriginFilters.isBlockedHost("ads.g.DoubleClick.net"))
        assertFalse(UBlockOriginFilters.isBlockedHost("notdoubleclick.net"))
        assertFalse(UBlockOriginFilters.isBlockedHost("example.com"))
        var delegated = false
        val delegate = object : app.cosmistream.addon.http.HttpClient() {
            override suspend fun <T> request(request: Request<T>): app.cosmistream.addon.http.Response<T> {
                delegated = true
                return app.cosmistream.addon.http.Response(200, app.cosmistream.addon.http.TextBody("page"))
            }
        }
        val filtered = UBlockOriginFilters.createFilteredClient(delegate)
        val blocked = filtered.request(Request<String>(URI("https://stats.wp.com/pixel?x=1")))
        assertEquals(UBlockOriginFilters.BLOCKED_STATUS, blocked.status)
        assertEquals("", blocked.body().text())
        assertFalse(delegated)
        val ok = filtered.request(Request<String>(URI("https://example.com/?ref=doubleclick.net")))
        assertEquals(200, ok.status)
        assertTrue(delegated)
    }

    @Test
    fun legacyHttpClientRejectsNonHttpAndPrivateTargets() {
        assertFailsWith<IllegalArgumentException> {
            app.cosmistream.addon.http.HttpClient.checkUrl(URI("file:///etc/passwd"))
        }
        assertFailsWith<IllegalArgumentException> {
            app.cosmistream.addon.http.HttpClient.checkUrl(URI("http://169.254.169.254/latest"))
        }
        val big = ByteArray(2048)
        assertFailsWith<IOException> {
            app.cosmistream.addon.http.HttpClient.readBounded(big.inputStream(), 1024, Duration.ofSeconds(5))
        }
    }

    @Test
    fun magnetParserStripsUntrustedParameters() {
        val h = "0123456789abcdef0123456789abcdef01234567"
        val html = "<a href=\"magnet:?xt=urn:btih:$h&amp;dn=Ubuntu&amp;tr=udp%3A%2F%2Ftracker.example%3A1337" +
            "&amp;tr=file%3A%2F%2F%2Fetc%2Fpasswd&amp;ws=http%3A%2F%2F127.0.0.1%2Fx&amp;x.pe=10.0.0.1%3A6881" +
            "&amp;xs=http%3A%2F%2Fevil%2Fa.torrent&amp;as=http%3A%2F%2Fevil%2Fb&amp;tr=https%3A%2F%2Ft.example%2Fannounce\">x</a>"
        val m = MagnetHtmlParser.parse(html, "T").single().magnet!!
        assertTrue(m.startsWith("magnet:?xt=urn:btih:$h"))
        assertTrue(m.contains("tr=udp%3A%2F%2Ftracker.example%3A1337"))
        assertTrue(m.contains("tr=https%3A%2F%2Ft.example%2Fannounce"))
        for (bad in listOf("ws=", "x.pe=", "xs=", "as=", "file%3A")) assertFalse(m.contains(bad), bad)
    }

    @Test
    fun traktExpiresInIsClamped() {
        val now = 1_000_000L
        val huge = TraktClient.parseTokenResponse(
            """{"access_token":"a","refresh_token":"r","expires_in":9223372036854775807}""", now
        )
        assertEquals(now + TraktClient.MAX_EXPIRES_SECONDS * 1000L, huge.expiresAtEpochMs)
        val negative = TraktClient.parseTokenResponse(
            """{"access_token":"a","refresh_token":"r","expires_in":-5}""", now
        )
        assertEquals(now + TraktClient.MIN_EXPIRES_SECONDS * 1000L, negative.expiresAtEpochMs)
    }

    @Test
    fun iptvCatchupSourceIsValidated() {
        assertEquals(
            "https://tv.example/ch1/{utc}-{lutc}.m3u8",
            M3uIptvProvider.validateCatchupSource("https://tv.example/ch1/{utc}-{lutc}.m3u8")
        )
        assertEquals("?utc={utc}&lutc={lutc}", M3uIptvProvider.validateCatchupSource("?utc={utc}&lutc={lutc}"))
        assertNull(M3uIptvProvider.validateCatchupSource("file:///etc/passwd"))
        assertNull(M3uIptvProvider.validateCatchupSource("javascript:alert(1)"))
        assertNull(M3uIptvProvider.validateCatchupSource("https://{host}/x"))
        assertNull(M3uIptvProvider.validateCatchupSource("https://a.example/x\r\n"))
        assertNull(M3uIptvProvider.validateCatchupSource("lavfi://x"))
    }

    @Test
    fun syncplayStripsUrlSecrets() {
        val cmd = SyncplayProcessClient.buildCommand(
            "syncplay",
            app.cosmistream.watchtogether.SyncplayRoom("syncplay.pl:8999", "r", "u"),
            "https://user:pw@debrid.example/dl/Movie.mkv?token=SECRET#t=1"
        )
        assertEquals("https://debrid.example/dl/Movie.mkv", cmd.last())
        assertEquals("/home/me/Movie.mkv", SyncplayProcessClient.stripUrlSecrets("/home/me/Movie.mkv"))
        assertEquals("Movie Night.mkv",
            SyncplayProcessClient.syncplayFilename("https://x.example/a/Movie%20Night.mkv?api_key=1"))
        assertEquals("Movie.mkv", SyncplayProcessClient.syncplayFilename("/home/me/videos/Movie.mkv"))
    }

    @Test
    fun mpvDisablesYtdlByDefaultAndTightensSocketDir() {
        val sock = Files.createTempDirectory("mpvtest").resolve("s.sock")
        assertTrue(MpvIpcPlayer.buildArgs(sock, allowYtdl = false).contains("--ytdl=no"))
        assertTrue(MpvIpcPlayer.buildArgs(sock, allowYtdl = true).contains("--ytdl=yes"))

        val loose = Files.createTempDirectory("mpvloose")
        Files.setPosixFilePermissions(loose, PosixFilePermissions.fromString("rwxrwxrwx"))
        MpvIpcPlayer.createPrivateDirectory(loose)
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(loose)))

        val fresh = Files.createTempDirectory("mpvparent").resolve("nested")
        MpvIpcPlayer.createPrivateDirectory(fresh)
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(fresh)))

        val target = Files.createTempDirectory("mpvtarget")
        val link = Files.createTempDirectory("mpvlinkparent").resolve("link")
        Files.createSymbolicLink(link, target)
        assertFailsWith<IllegalArgumentException> { MpvIpcPlayer.createPrivateDirectory(link) }
    }
}
