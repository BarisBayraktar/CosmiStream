package app.cosmistream.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Offline tests of the official-source parsers and matching rules (YouTube episodes, iptv-org, Pluto TV, SponsorBlock…). */
class OfficialSourcesTest {

    private fun video(title: String, uploader: String = "Kuruluş Osman", verified: Boolean = true, sec: Long = 8000, views: Long = 1_000_000) =
        YtItem(YtItem.Kind.VIDEO, "https://www.youtube.com/watch?v=" + (uploader.filter { it in 'a'..'z' || it in 'A'..'Z' } + "abcdefghijk").take(11), title, uploader,
            verified = verified, durationSec = sec, views = views)

    private val osman = YouTubeEpisodes.Query(listOf("Kuruluş Osman", "Establishment: Osman"), isMovie = false, season = 1, episode = 5, absolute = 5, turkish = true)

    @Test
    fun normalizesTurkishText() {
        assertEquals("kurulus osman 5 bolum", YouTubeEpisodes.normalize("KURULUŞ OSMAN 5. BÖLÜM"))
        assertEquals("yali capkini", YouTubeEpisodes.normalize("Yalı Çapkını"))
        assertEquals("istanbul", YouTubeEpisodes.normalize("İSTANBUL"))
    }

    @Test
    fun readsEpisodeNumbers() {
        assertEquals(setOf(152), YouTubeEpisodes.episodeNumbers("Kuruluş Osman 152. Bölüm | 5 Şubat 2024"))
        assertEquals(setOf(12), YouTubeEpisodes.episodeNumbers("Show Name - Episode 12"))
        assertEquals(setOf(5), YouTubeEpisodes.episodeNumbers("Show S02E05 full"))
        assertEquals(setOf(7), YouTubeEpisodes.episodeNumbers("Dizi Bölüm 7"))
        assertTrue(YouTubeEpisodes.episodeNumbers("Dizi fragmanı").isEmpty())
    }

    @Test
    fun acceptsOnlyFullOfficialEpisodes() {
        assertTrue(YouTubeEpisodes.accepts(video("KURULUŞ OSMAN 5. BÖLÜM | 18 ARALIK 2019"), osman))
        assertFalse("wrong episode", YouTubeEpisodes.accepts(video("KURULUŞ OSMAN 9. BÖLÜM | 5 ŞUBAT 2020"), osman))
        assertFalse("not verified", YouTubeEpisodes.accepts(video("Kuruluş Osman 5. Bölüm", verified = false), osman))
        assertFalse("too short", YouTubeEpisodes.accepts(video("Kuruluş Osman 5. Bölüm", sec = 300), osman))
        assertFalse("trailer", YouTubeEpisodes.accepts(video("Kuruluş Osman 5. Bölüm Fragmanı"), osman))
        assertFalse("other show", YouTubeEpisodes.accepts(video("Alparslan 5. Bölüm"), osman))
        val movie = YouTubeEpisodes.Query(listOf("Hababam Sınıfı"), isMovie = true, turkish = true)
        assertTrue(YouTubeEpisodes.accepts(video("Hababam Sınıfı | Tek Parça Film", uploader = "Arzu Film", sec = 5400), movie))
        assertFalse(YouTubeEpisodes.accepts(video("Hababam Sınıfı | Tek Parça Film", uploader = "Arzu Film", sec = 1800), movie))
    }

    @Test
    fun acceptsFanProductionsOwnChannelsAndShortFilms() {
        // Star Trek Continues' own (unverified) channel numbers its episodes "E02".
        val stc = YouTubeEpisodes.Query(listOf("Star Trek Continues"), isMovie = false, season = 1, episode = 2, absolute = 2, turkish = false)
        assertTrue(YouTubeEpisodes.accepts(video("Star Trek Continues E02 \"Lolani\"", uploader = "Star Trek Continues", verified = false, sec = 3055), stc))
        assertFalse("other channel", YouTubeEpisodes.accepts(video("Star Trek Continues E02 \"Lolani\"", uploader = "Random Uploads", verified = false, sec = 3055), stc))
        // A short film from its maker's channel: its title and its running time (within 5%).
        val dark = YouTubeEpisodes.Query(listOf("The Dark Resurgence: A Star Wars Story"), isMovie = true, year = 2018, turkish = false, runtimeSec = 780)
        assertTrue(YouTubeEpisodes.accepts(video("The Dark Resurgence: A Star Wars Story (Award-Winning Fan Film)", uploader = "Mike The Marine", verified = false, sec = 787), dark))
        assertFalse("trailer length", YouTubeEpisodes.accepts(video("The Dark Resurgence: A Star Wars Story - Official Trailer", uploader = "Mike The Marine", verified = false, sec = 37), dark))
        assertFalse("reaction", YouTubeEpisodes.accepts(video("The Dark Resurgence: A Star Wars Story (REACTION!!!)", uploader = "JerBear Reacts", verified = false, sec = 790), dark))
    }

    @Test
    fun ranksChannelNamedAfterTheShowFirst() {
        val ranked = YouTubeEpisodes.rank(listOf(
            video("Kuruluş Osman 5. Bölüm", uploader = "atv"),
            video("KURULUŞ OSMAN 5. BÖLÜM", uploader = "Kuruluş Osman")
        ), osman)
        assertEquals("Kuruluş Osman", ranked.first().item.uploader)
    }

    @Test
    fun buildsQueriesAndAbsoluteNumbers() {
        val q = YouTubeEpisodes.queries(osman)
        assertEquals("Kuruluş Osman 5. Bölüm", q.first())
        val eps = listOf(0 to 1, 1 to 1, 1 to 2, 1 to 3, 2 to 1, 2 to 2)
        assertEquals(4, YouTubeEpisodes.absoluteNumber(eps, 2, 1))
        assertNull(YouTubeEpisodes.absoluteNumber(eps, 0, 1))
    }

    @Test
    fun parsesWikidataEntity() {
        val e = JSONObject("""{"labels":{"tr":{"value":"Kuruluş: Osman"}},"claims":{
            "P1476":[{"mainsnak":{"datavalue":{"value":{"text":"Kuruluş Osman","language":"tr"}}}}],
            "P364":[{"mainsnak":{"datavalue":{"value":{"id":"Q256"}}}}],
            "P495":[{"mainsnak":{"datavalue":{"value":{"id":"Q43"}}}}],
            "P449":[{"mainsnak":{"datavalue":{"value":{"id":"Q423651"}}}}]}}""")
        val t = OfficialTitles.parseEntity("tt11093718", e)
        assertEquals("Kuruluş Osman", t.title)
        assertTrue(t.isTurkish)
        assertEquals(listOf("Q423651"), t.broadcasters)
    }

    @Test
    fun parsesIptvOrgPlaylists() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="24TV.tr@SD" tvg-logo="https://i.imgur.com/8FO41es.png" group-title="News",24 TV (1080p)
            https://example.com/24tv.m3u8
            #EXTINF:-1 tvg-id="ABC.us@WFTV" tvg-logo="https://i.imgur.com/pvXZ8DX.png" group-title="General;News",ABC WFTV (1080p) [Geo-blocked]
            #EXTVLCOPT:http-referrer=https://example.org/
            #EXTVLCOPT:http-user-agent=Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/81.0
            https://example.com/abc.m3u8
            #EXTINF:-1 tvg-id="" group-title="Religious",Some, Channel (720p) [Not 24/7]
            https://example.com/r.m3u8
        """.trimIndent()
        val ch = IptvOrg.parseM3u(m3u)
        assertEquals(3, ch.size)
        assertEquals("24 TV", ch[0].cleanName)
        assertEquals("1080p", ch[0].resolution)
        assertEquals("https://i.imgur.com/8FO41es.png", ch[0].logo)
        assertEquals("News", ch[0].group)
        assertNull(ch[0].userAgent)
        assertTrue(ch[1].geoBlocked)
        assertEquals("General", ch[1].group)
        assertEquals("https://example.org/", ch[1].referrer)
        assertTrue(ch[1].userAgent!!.contains("KHTML, like Gecko"))
        assertTrue(ch[2].notAlwaysOn)
        assertEquals("Some, Channel", ch[2].cleanName)
        val extras = StreamExtras.forIptv(ch[1])!!
        assertEquals("https://example.org/", extras.referrer)
        assertNull(StreamExtras.forIptv(ch[0]))
    }

    @Test
    fun parsesIptvOrgIndex() {
        val c = IptvOrg.parseCountries("""[{"name":"Turkiye","code":"TR","languages":["tur"],"flag":"🇹🇷"},{"name":"Albania","code":"AL","flag":"🇦🇱"}]""")
        assertEquals(listOf("AL", "TR"), c.map { it.code })
        assertEquals("https://iptv-org.github.io/iptv/countries/tr.m3u", IptvOrg.countryPlaylist("TR"))
        val k = IptvOrg.parseCategories("""[{"id":"news","name":"News"},{"id":"auto","name":"Auto"}]""")
        assertEquals(listOf("auto", "news"), k.map { it.id })
    }

    @Test
    fun parsesPlutoResponses() {
        val s = PlutoTv.parseBoot("""{"sessionToken":"tok","stitcherParams":"appName=web&sid=1","refreshInSec":3600,
            "servers":{"stitcher":"https://stitch.example/","channels":"https://channels.example"},"session":{"countryCode":"US"}}""", 0L)
        assertEquals("https://stitch.example", s.stitcher)
        assertEquals("US", s.country)
        assertEquals("https://stitch.example/v2/stitch/hls/channel/c1/master.m3u8?appName=web&sid=1&jwt=tok&masterJWTPassthrough=true",
            PlutoTv.streamUrl(s, "c1"))
        val ch = PlutoTv.parseChannels("""{"data":[{"id":"c2","name":"Two","number":2,"categoryIDs":["k"],"images":[{"type":"colorLogoPNG","url":"https://img/2.png"}]},
            {"id":"c1","name":"One","number":1,"summary":"s"},{"id":"x","name":"Office","plutoOfficeOnly":true}],"meta":{"totalCount":3}}""")
        assertEquals(listOf("c1", "c2"), ch.map { it.id })
        assertEquals("https://img/2.png", ch[1].logo)
        assertEquals("https://images.pluto.tv/channels/c1/colorLogoPNG.png", ch[0].logo)
        val cats = PlutoTv.parseCategories("""{"data":[{"id":"k","name":"Movies","channelIDs":["c2"]}]}""")
        assertEquals(listOf("c2"), cats.single().channelIds)
        val tl = PlutoTv.parseTimelines("""{"data":[{"channelId":"c1","timelines":[
            {"start":"2026-12-21T10:00:00.000Z","stop":"2026-12-21T11:00:00.000Z","title":"A","episode":{"name":"Pilot","series":{"name":"Show A"}}},
            {"start":"2026-12-21T11:00:00.000Z","stop":"2026-12-21T12:00:00.000Z","title":"B"}]}]}""")
        val at = PlutoTv.parseIso("2026-12-21T10:30:00.000Z")!!
        val (now, next) = PlutoTv.nowNext(tl["c1"], at)
        assertEquals("Show A", now!!.title)
        assertEquals("Pilot", now.episode)
        assertEquals("B", next!!.title)
        assertTrue(PlutoTv.parseChannels("""{"data":[],"meta":{"totalCount":0}}""").isEmpty())
    }

    @Test
    fun sponsorBlockHashPrefixAndParsing() {
        assertEquals(4, SponsorBlock.hashPrefix("dQw4w9WgXcQ").length)
        val body = """[{"videoID":"other","segments":[{"segment":[1,2],"category":"sponsor","UUID":"x","actionType":"skip"}]},
            {"videoID":"vid","segments":[{"segment":[30.5,60],"category":"sponsor","UUID":"a","actionType":"skip"},
            {"segment":[5,10],"category":"intro","UUID":"b","actionType":"skip"},{"segment":[70,80],"category":"poi_highlight","UUID":"c","actionType":"poi"}]}]"""
        val segs = SponsorBlock.parse(body, "vid")
        assertEquals(listOf("b", "a"), segs.map { it.uuid })
        assertEquals(30_500L, segs[1].startMs)
        assertEquals("a", SponsorBlock.segmentAt(segs, 45_000)?.uuid)
        assertNull(SponsorBlock.segmentAt(segs, 62_000))
    }

    @Test
    fun importsSubscriptions() {
        val newPipe = """{"app_version":"0.27","app_version_int":1000,"subscriptions":[
            {"service_id":0,"url":"https://www.youtube.com/channel/UCvFudBDDILdDljN4VIZ4Msw","name":"TRT 1"},
            {"service_id":1,"url":"https://soundcloud.com/x","name":"SC"}]}"""
        assertEquals(listOf("TRT 1"), YtLibraryCodec.parseImport(newPipe).map { it.name })
        val libre = """{"format":"Piped","version":1,"localSubscriptions":[{"channelId":"UCYWwhdgFmZR0uWwaS-GURyg"}]}"""
        assertEquals("https://www.youtube.com/channel/UCYWwhdgFmZR0uWwaS-GURyg", YtLibraryCodec.parseImport(libre).single().url)
        val csv = "﻿Channel Id,Channel Url,Channel Title\nUCvFudBDDILdDljN4VIZ4Msw,http://www.youtube.com/channel/UCvFudBDDILdDljN4VIZ4Msw,\"TRT 1, Dizi\"\n\n"
        val t = YtLibraryCodec.parseImport(csv).single()
        assertEquals("TRT 1, Dizi", t.name)
        val round = YtLibraryCodec.parseImport(YtLibraryCodec.exportNewPipe(listOf(t)))
        assertEquals(t.url, round.single().url)
    }

    @Test
    fun libraryJsonRoundTrip() {
        val item = video("A title")
        val h = YtLibraryCodec.decodeHistory(YtLibraryCodec.encodeHistory(listOf(YtHistoryEntry(item, 5L, 1000L, 2000L)))).single()
        assertEquals(item.copy(uploadedText = null), h.item)
        assertEquals(1000L, h.positionMs)
        assertEquals("abcdefghijk", YouTube.videoIdOf("https://youtu.be/abcdefghijk?t=3"))
        assertEquals("dQw4w9WgXcQ", YouTube.videoIdOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=x"))
    }

    @Test
    fun picksQualityAndBuildsExtras() {
        val qs = listOf(YtQuality("1080p", 1080, "v1080", "a", "avc1"), YtQuality("720p", 720, "v720", "a", "avc1"), YtQuality("Audio only", 0, "a", null, "opus"))
        assertEquals("v720", YouTube.pickQuality(qs, 720)!!.url)
        assertEquals("v720", YouTube.pickQuality(qs, 480)!!.url)
        val subs = listOf(YtSubtitle("u-en", "en", "English", false), YtSubtitle("u-tr-auto", "tr", "Turkish", true), YtSubtitle("u-de-auto", "de", "German", true))
        val e = StreamExtras.forYouTube(qs[0], subs, listOf("tr", "en"))
        assertEquals(listOf("a"), e.audioUrls)
        assertEquals(listOf("u-en", "u-tr-auto"), e.subtitles.map { it.url })
    }

    @Test
    fun ytDlpDownloadRecordRoundTrip() {
        val r = DownloadRecord(id = "1", kind = DownloadRecord.KIND_YTDLP, title = "T", url = "https://www.youtube.com/watch?v=abcdefghijk",
            dir = "/d", options = listOf("-f", "bv*+ba/b"))
        val back = DownloadRecord.fromJson(r.toJson())!!
        assertEquals(r, back)
    }

    @Test
    fun ytDlpOptions() {
        val v = YtDlp.optionsFor(YtDlp.Choice.P720, YtDlp.Container.MP4, true, true, true, "tr,en")
        assertTrue(v.containsAll(listOf("-f", "bv*[height<=720]+ba/b[height<=720]", "--merge-output-format", "mp4", "--embed-subs", "--embed-chapters", "--embed-thumbnail")))
        val a = YtDlp.optionsFor(YtDlp.Choice.AUDIO_OPUS, YtDlp.Container.MKV, true, false, true, "en")
        assertTrue(a.containsAll(listOf("-x", "--audio-format", "opus")))
        assertFalse(a.contains("--embed-thumbnail"))
        assertFalse(a.contains("--embed-subs"))
    }
}
