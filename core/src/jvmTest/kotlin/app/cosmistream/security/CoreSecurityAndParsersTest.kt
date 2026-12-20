package app.cosmistream.security

import app.cosmistream.addon.StremioJson
import app.cosmistream.iptv.M3uIptvProvider
import app.cosmistream.jellyfin.JellyfinHttpClient
import app.cosmistream.kodi.KodiJsonRpcClient
import app.cosmistream.net.SafeHttp
import app.cosmistream.playback.IntroDbSkipProvider
import app.cosmistream.playback.SkipSegmentType
import app.cosmistream.player.MpvIpcPlayer
import app.cosmistream.search.MagnetHtmlParser
import app.cosmistream.trakt.TraktClient
import app.cosmistream.watchtogether.SyncplayProcessClient
import app.cosmistream.watchtogether.SyncplayRoom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CoreSecurityAndParsersTest {

    @Test
    fun mpvFormatCommandEscapesNewlinesAndQuotes() {
        val payload = MpvIpcPlayer.formatCommand("loadfile", "https://a.test/x\n{\"command\":[\"run\",\"id\"]}", "replace")
        val lines = payload.trimEnd('\n').split('\n')
        assertEquals(1, lines.size, "IPC payload must be strictly single-line JSON")
        val parsed = Json.parseToJsonElement(lines.single()).jsonObject
        assertEquals(3, parsed["command"]!!.jsonArray.size)
        assertTrue(parsed["command"]!!.jsonArray[1].jsonPrimitive.content.contains("\n"))
    }

    @Test
    fun mpvRejectsDangerousUrisAndLeadingDashPaths() {
        assertEquals("https://example.com/a.mp4", MpvIpcPlayer.validatePlayableTarget("https://example.com/a.mp4"))
        assertEquals("/tmp/video.mkv", MpvIpcPlayer.validatePlayableTarget("/tmp/video.mkv"))
        assertFailsWith<IllegalArgumentException> { MpvIpcPlayer.validatePlayableTarget("lavfi://testsrc") }
        assertFailsWith<IllegalArgumentException> { MpvIpcPlayer.validatePlayableTarget("edl://foo") }
        assertFailsWith<IllegalArgumentException> { MpvIpcPlayer.validatePlayableTarget("--fs") }
        assertFailsWith<IllegalArgumentException> { MpvIpcPlayer.validatePlayableTarget("https://a.test/x\nfoo") }
    }

    @Test
    fun m3uParserPreservesCommasInChannelNamesAndDropsUnsafeUrls() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch1" tvg-name="News, 24" group-title="News",News, HD
            https://stream.example.com/news.m3u8
            #EXTINF:-1,Evil Local
            file:///etc/passwd
        """.trimIndent()
        val channels = M3uIptvProvider.parseM3u(m3u)
        assertEquals(1, channels.size)
        assertEquals("News, HD", channels[0].name)
        assertEquals("ch1", channels[0].id)
        assertEquals("News", channels[0].group)
    }

    @Test
    fun xmltvParserBlocksXxeAndSupportsGzip() {
        val xxe = """
            <?xml version="1.0"?>
            <!DOCTYPE tv [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <tv><programme channel="c1" start="20260101120000 +0000" stop="20260101130000 +0000"><title>&xxe;</title></programme></tv>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        assertFailsWith<Exception> {
            M3uIptvProvider.parseXmltv(xxe)
        }

        val validXml = """
            <?xml version="1.0"?>
            <tv>
              <programme channel="c1" start="20260101120000 Z" stop="20260101130000 +0000">
                <title>Space Doc</title>
                <desc>Deep dive</desc>
              </programme>
            </tv>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        val gz = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(validXml) }
        }.toByteArray()
        val progs = M3uIptvProvider.parseXmltv(gz)
        assertEquals(1, progs.size)
        assertEquals("Space Doc", progs[0].title)
        assertEquals("Deep dive", progs[0].description)
        assertTrue(progs[0].stopEpochMillis > progs[0].startEpochMillis)
    }

    @Test
    fun stremioJsonParsesEscapedStringsBehaviorHintsCatalogAndMeta() {
        val streamsJson = """
            {
              "streams": [
                {
                  "name": "1080p \"Direct\"",
                  "url": "https://cdn.example.com/a.mp4",
                  "behaviorHints": { "notWebReady": "true", "bingeGroup": "g1" }
                }
              ]
            }
        """.trimIndent()
        val streams = StremioJson.streams(streamsJson)
        assertEquals(1, streams.size)
        assertEquals("""1080p "Direct"""", streams[0].name)
        assertEquals("g1", streams[0].behaviorHints["bingeGroup"])

        val catalogJson = """
            { "metas": [ { "id": "tt0133093", "type": "movie", "name": "The Matrix", "releaseInfo": "1999" } ] }
        """.trimIndent()
        val items = StremioJson.catalog(catalogJson)
        assertEquals(1, items.size)
        assertEquals("tt0133093", items[0].id.imdb)
        assertEquals(1999, items[0].year)
    }

    @Test
    fun jellyfinParsesUserIdWithoutMatchingNestedIds() {
        val body = """
            {
              "AccessToken": "tok-123",
              "User": {
                "Policy": { "Id": "wrong-nested-id" },
                "Id": "real-user-id"
              }
            }
        """.trimIndent()
        val parsed = JellyfinHttpClient.parseAuthResponse(body)
        assertNotNull(parsed)
        assertEquals("tok-123", parsed.first)
        assertEquals("real-user-id", parsed.second)
    }

    @Test
    fun traktAndKodiProduceValidEscapedJson() {
        val traktPayload = TraktClient.buildTokenPayload(
            grant = "authorization_code",
            value = "code\"\\\n",
            verifier = "ver\"1",
            clientId = "cid",
            redirectUri = "cosmistream://callback"
        )
        val traktJson = Json.parseToJsonElement(traktPayload).jsonObject
        assertEquals("code\"\\\n", traktJson["code"]!!.jsonPrimitive.content)

        val kodiPayload = KodiJsonRpcClient.buildRpcPayload(
            "Player.Open",
            buildJsonObject { put("file", "https://example.com/a\"\\b") },
            1
        )
        val kodiJson = Json.parseToJsonElement(kodiPayload).jsonObject
        assertEquals("Player.Open", kodiJson["method"]!!.jsonPrimitive.content)
    }

    @Test
    fun syncplayPreventsArgumentInjection() {
        val cmd = SyncplayProcessClient.buildCommand(
            "syncplay",
            SyncplayRoom("syncplay.pl:8999", "room1", "alice", "secret"),
            "-weird-movie.mkv"
        )
        val sepIdx = cmd.indexOf("--")
        assertTrue(sepIdx > 0)
        assertEquals("-weird-movie.mkv", cmd[sepIdx + 1])

        assertFailsWith<IllegalArgumentException> {
            SyncplayProcessClient.buildCommand(
                "syncplay",
                SyncplayRoom("--evil", "room1", "alice"),
                null
            )
        }
    }

    @Test
    fun magnetParserDecodesEntitiesAndDeduplicatesCaseInsensitively() {
        val h = "0123456789ABCDEF0123456789ABCDEF01234567"
        val html = """
            <a href="magnet:?xt=urn:btih:$h&amp;dn=Ubuntu+ISO">1</a>
            <a href="magnet:?xt=urn:btih:${h.lowercase()}&#38;dn=Ubuntu+ISO">2</a>
        """.trimIndent()
        val results = MagnetHtmlParser.parse(html, "Test")
        assertEquals(1, results.size)
        assertEquals(h.lowercase(), results[0].infoHash)
        assertEquals("Ubuntu ISO", results[0].title)
        assertFalse(results[0].magnet!!.contains("&amp;"))
    }

    @Test
    fun safeHttpReadBoundedEnforcesMaxBytes() {
        val data = ByteArray(1024) { 1 }
        assertEquals(1024, SafeHttp.readBounded(data.inputStream(), 1024).size)
        assertFailsWith<IllegalStateException> {
            SafeHttp.readBounded(data.inputStream(), 512)
        }
    }

    @Test
    fun introDbParserSupportsKeyedArrayAndFlatFormats() {
        val keyed = """
            {
              "recap": { "start_sec": 0.0, "end_sec": 25.5 },
              "intro": { "start_sec": 30.0, "end_sec": 115.0 },
              "outro": { "start_ms": 1200000, "end_ms": 1260000 }
            }
        """.trimIndent()
        val parsed = IntroDbSkipProvider.parseSegments(keyed)
        assertEquals(3, parsed.size)
        assertEquals(SkipSegmentType.RECAP, parsed[0].type)
        assertEquals(25_500L, parsed[0].endMs)
        assertEquals(SkipSegmentType.INTRO, parsed[1].type)
        assertEquals(SkipSegmentType.CREDITS, parsed[2].type)

        val flat = """{ "start_sec": 12.0, "end_sec": 92.0 }"""
        val flatParsed = IntroDbSkipProvider.parseSegments(flat)
        assertEquals(1, flatParsed.size)
        assertEquals(SkipSegmentType.INTRO, flatParsed[0].type)
    }

    @Test
    fun mpvChapterListParsesTimestampsAndDerivesEndBounds() {
        val reply = """
            {
              "error": "success",
              "data": [
                { "title": "Opening", "time": 10.0 },
                { "title": "Episode", "time": 95.0 },
                { "title": "Credits", "time": 1200.0 }
              ]
            }
        """.trimIndent()
        val chapters = MpvIpcPlayer.parseChapterList(reply, durationMs = 1_260_000L)
        assertEquals(3, chapters.size)
        assertEquals("Opening", chapters[0].title)
        assertEquals(10_000L, chapters[0].startMs)
        assertEquals(95_000L, chapters[0].endMs)
        assertEquals(1_260_000L, chapters[2].endMs)
    }
}
