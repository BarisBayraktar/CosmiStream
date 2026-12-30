package app.cosmistream.android

import androidx.media3.common.PlaybackException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSessionTest {
    @Test fun aChannelChangeReusesOnlyTheEngineThePlayerOpenedWith() {
        assertTrue(PlayerSession.canReuseForZap(false, "mpv", "mpv"))
        assertFalse(PlayerSession.canReuseForZap(true, "mpv", "mpv"))
        assertFalse(PlayerSession.canReuseForZap(false, "mpv", "vlc"))
        assertFalse(PlayerSession.canReuseForZap(false, "exoplayer", "exoplayer"))
        assertEquals(4, PlayerSession.wrapIndex(-1, 5))
        assertEquals(0, PlayerSession.wrapIndex(5, 5))
        assertEquals(0L, PlayerSession.zapDelayMs(2_000L))
        assertTrue(PlayerSession.zapDelayMs(100L) > 0L)
    }

    @Test fun theScreenStaysOnOnlyForAWhileAfterPlaybackStops() {
        val policy = ScreenOnPolicy(1_000L)
        assertFalse(policy.keepOn(false, 0L))
        assertTrue(policy.keepOn(true, 100L))
        assertTrue(policy.keepOn(false, 1_000L))
        assertFalse(policy.keepOn(false, 1_100L))
        assertTrue(policy.keepOn(true, 5_000L))
    }

    @Test fun networkErrorsRetryAndOnlyUnplayableFilesChangeEngine() {
        fun of(code: Int, status: Int = 0, loaded: Boolean = true, attempt: Int = 0) =
            ExoErrors.classify(code, status, loaded, attempt)
        assertEquals(ExoErrors.Action.RETRY, of(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(ExoErrors.Action.FAIL, of(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, attempt = 3))
        assertEquals(ExoErrors.Action.RETRY, of(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 503))
        assertEquals(ExoErrors.Action.FAIL, of(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403))
        assertEquals(ExoErrors.Action.LIVE_EDGE, of(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW))
        assertEquals(ExoErrors.Action.FALLBACK, of(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertEquals(ExoErrors.Action.FALLBACK, of(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, loaded = false, attempt = 3))
        assertEquals(ExoErrors.Action.FAIL, of(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, attempt = 3))
    }

    @Test fun streamHintsAreReadAndSurviveStorage() {
        val hints = StreamHints.parse(JSONObject("""{"behaviorHints":{"bingeGroup":"g","filename":"a.mkv","videoSize":7,
            "proxyHeaders":{"request":{"User-Agent":"UA","Referer":"https://r/","X-Key":"1","Host":"evil","Bad":"a\r\nb"},
            "response":{"content-type":"video/mp4"}}},"externalUrl":"intent://x","subtitles":[{"url":"file:///x"},
            {"url":"https://s/1.srt","lang":"eng"}]}"""))
        assertEquals("UA", hints.header("user-agent"))
        assertEquals(listOf("X-Key: 1"), hints.otherHeaders())
        assertEquals("video/mp4", hints.contentType)
        assertNull(hints.externalUrl)
        assertEquals(listOf(StreamHints.Sub("https://s/1.srt", "eng")), hints.subtitles)
        assertEquals(mapOf("videoSize" to "7", "filename" to "a.mkv"), hints.subtitleQuery())
        assertEquals(hints, StreamHints.fromJson(JSONObject(hints.toJson().toString())))
        val source = LastSource("k", "p", "a", "n", "t", "https://v/1", fileIdx = 2, trackers = listOf("udp://t"), hints = hints)
        assertEquals(source, LastSource.fromJson(JSONObject(source.toJson().toString())))
    }

    @Test fun theNextEpisodeKeepsItsSource() {
        data class S(val addon: String, val group: String?, val label: String)
        fun pick(list: List<S>, group: String?) =
            NextStreamPicker.pick(list, "a", group, "1080p", { it.addon }, { it.group }, { it.label })
        val list = listOf(S("b", "g", "720p"), S("a", "g", "720p"), S("a", null, "1080p"))
        assertEquals(list[1], pick(list, "g"))
        assertEquals(list[2], pick(list, "other"))
        assertNull(pick(list.dropLast(1), null))
    }

    @Test fun onlyTheNewestMemoriesAreKept() {
        val all = JSONObject()
        for (i in 1..5) all.put("k$i", JSONObject().put("at", i))
        LastSources.trim(all, 2)
        assertEquals(setOf("k4", "k5"), all.keys().asSequence().toSet())
    }

    @Test fun aRememberedTrackIsFoundByLanguageNotByNumber() {
        fun track(id: Int, lang: String, title: String? = null, forced: Boolean = false) =
            MpvPlayer.Track("sub", id, lang, title, null, selected = false, isDefault = false, forced = forced, external = false,
                width = null, height = null, channels = null, sampleRate = null, fps = null)
        val tracks = listOf(track(1, "eng"), track(2, "tr", forced = true), track(3, "tur"))
        assertEquals(3, TrackMemory.match(tracks, "sub", TrackPick(lang = MpvPlayer.languageKey("tur", null)))?.id)
        assertNull(TrackMemory.match(tracks, "sub", TrackPick(lang = MpvPlayer.languageKey("ger", null))))
        assertNull(TrackMemory.match(tracks, "audio", TrackPick(lang = MpvPlayer.languageKey("eng", null))))
    }

    @Test fun headersAnEngineCannotSendNeedTheRelay() {
        assertFalse(SignInRelay.needed("https://h/v.mkv", listOf("Accept-Language: tr")))
        assertTrue(SignInRelay.needed("https://h/v.mkv", listOf("Accept-Language: tr"), anyHeader = true))
        assertFalse(SignInRelay.needed("http://127.0.0.1:1/v", listOf("Accept-Language: tr"), anyHeader = true))
    }
}
