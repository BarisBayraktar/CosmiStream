package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SubtitlesCoreTest {
    @Test
    fun aFileWithOnlyAMessageIsNotSubtitles() {
        fun srt(n: Int) = (1..n).joinToString("\n") { "$it\n00:00:0$it,000 --> 00:00:0$it,900\nLine $it\n" }
        assertTrue(SubtitlesCore.isMessageOnly("1\n00:00:00,000 --> 02:00:00,000\nNo subtitles found\n".toByteArray()))
        assertTrue(SubtitlesCore.isMessageOnly("<html>Not found</html>".toByteArray()))
        assertFalse(SubtitlesCore.isMessageOnly(srt(9).toByteArray()))
        assertFalse(SubtitlesCore.isMessageOnly(srt(9).toByteArray(Charsets.UTF_16)))
        assertFalse(SubtitlesCore.isMessageOnly((1..9).joinToString("\n") { "Dialogue: 0,0:00:0$it.00,0:00:0$it.90,Default,,0,0,0,,Hi" }.toByteArray()))
        assertFalse(SubtitlesCore.isMessageOnly((1..9).joinToString("\n") { "{${it}0}{${it}9}Hi" }.toByteArray()))
    }


    private fun sub(lang: String, n: Int, source: String = "OS") = OnlineSubtitle("$lang$n", "https://s/$lang/$n", lang, source)

    @Test
    fun normalisesLanguageCodes() {
        assertEquals("eng", SubtitlesCore.normalizeLang("en"))
        assertEquals("eng", SubtitlesCore.normalizeLang("EN-us"))
        assertEquals("eng", SubtitlesCore.normalizeLang("eng"))
        assertEquals("tur", SubtitlesCore.normalizeLang("tr"))
        assertEquals("tur", SubtitlesCore.normalizeLang("tur"))
        assertEquals("deu", SubtitlesCore.normalizeLang("ger"))
        assertEquals("fra", SubtitlesCore.normalizeLang("fre"))
        assertEquals("nld", SubtitlesCore.normalizeLang("dut"))
        assertEquals("pob", SubtitlesCore.normalizeLang("pt-BR"))
        assertEquals("pob", SubtitlesCore.normalizeLang("pob"))
        assertEquals("und", SubtitlesCore.normalizeLang(""))
        assertEquals("und", SubtitlesCore.normalizeLang(null))
    }

    @Test
    fun languageNames() {
        assertEquals("Turkish", SubtitlesCore.languageName("tur", Locale.ENGLISH))
        assertEquals("German", SubtitlesCore.languageName("ger", Locale.ENGLISH))
        assertEquals("Portuguese (Brazil)", SubtitlesCore.languageName("pob", Locale.ENGLISH))
        assertEquals("Türkçe", SubtitlesCore.languageName("tur", Locale.forLanguageTag("tr")))
    }

    @Test
    fun preferredDefaultsAndEncoding() {
        assertEquals(listOf("tur", "eng"), SubtitlesCore.defaultPreferred(Locale.forLanguageTag("tr-TR")))
        assertEquals(listOf("eng"), SubtitlesCore.defaultPreferred(Locale.US))
        assertEquals(listOf("tur", "eng"), SubtitlesCore.decodePreferred(null, Locale.forLanguageTag("tr-TR")))
        assertEquals(listOf("deu", "eng"), SubtitlesCore.decodePreferred("ger,en,eng", Locale.US))
        assertEquals(emptyList<String>(), SubtitlesCore.decodePreferred("", Locale.US))
        assertEquals("tur,eng", SubtitlesCore.encodePreferred(listOf("tur", "eng")))
    }

    @Test
    fun requestUrls() {
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/movie/tt0111161.json",
            SubtitlesCore.requestUrl(SubtitlesCore.OPENSUBTITLES_V3, "movie", "tt0111161"))
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/series/tt0903747:1:2.json",
            SubtitlesCore.requestUrl(SubtitlesCore.OPENSUBTITLES_V3, "series", "tt0903747:1:2"))
        assertEquals("https://a.example/x/subtitles/movie/tt1/videoHash=abc&videoSize=123&filename=My%20Film.mkv.json",
            SubtitlesCore.requestUrl("https://a.example/x/manifest.json", "movie", "tt1",
                linkedMapOf("videoHash" to "abc", "videoSize" to "123", "filename" to "My Film.mkv")))
    }

    @Test
    fun manifestResources() {
        assertTrue(SubtitlesCore.manifestHasSubtitles(JSONObject().put("resources", JSONArray().put("subtitles"))))
        assertTrue(SubtitlesCore.manifestHasSubtitles(JSONObject().put("resources",
            JSONArray().put("stream").put(JSONObject().put("name", "subtitles").put("types", JSONArray().put("movie"))))))
        assertFalse(SubtitlesCore.manifestHasSubtitles(JSONObject().put("resources", JSONArray().put("stream").put("catalog"))))
        assertFalse(SubtitlesCore.manifestHasSubtitles(null))
    }

    @Test
    fun parsesAddonResponse() {
        // Shape of the real OpenSubtitles v3 answer.
        val body = JSONObject().put("subtitles", JSONArray()
            .put(JSONObject().put("id", "1").put("url", "https://subs5.strem.io/en/download/a").put("lang", "tur")
                .put("movieReleaseName", "Film.2020.1080p"))
            .put(JSONObject().put("id", "2").put("url", "https://subs5.strem.io/en/download/a").put("lang", "tur"))
            .put(JSONObject().put("id", "3").put("url", "ftp://x").put("lang", "eng"))
            .put(JSONObject().put("id", "4").put("url", "https://subs5.strem.io/en/download/b").put("lang", "ger")))
        val subs = SubtitlesCore.parseResponse(body, "OpenSubtitles v3")
        assertEquals(listOf("tur", "deu"), subs.map { it.lang })
        assertEquals("Film.2020.1080p", subs[0].release)
        assertNull(subs[1].release)
        assertTrue(SubtitlesCore.parseResponse(JSONObject(), "x").isEmpty())
    }

    @Test
    fun groupsPreferredFirst() {
        val subs = listOf(sub("eng", 1), sub("fra", 1), sub("tur", 1), sub("eng", 2), sub("tur", 2), sub("tur", 3), sub("ara", 1))
        val g = SubtitlesCore.group(subs, listOf("tur", "eng"), maxPerLanguage = 2, display = Locale.ENGLISH)
        assertEquals(listOf("tur", "eng", "ara", "fra"), g.map { it.first })
        assertEquals(listOf("tur1", "tur2"), g[0].second.map { it.id })
        assertEquals(3, SubtitlesCore.group(subs, listOf("tur"), 0, Locale.ENGLISH)[0].second.size)
    }

    @Test
    fun autoPick() {
        val subs = listOf(sub("eng", 1), sub("tur", 1), sub("tur", 2))
        assertEquals("tur1", SubtitlesCore.pickAuto(subs, listOf("tur", "eng"), listOf("fre"))?.id)
        // Embedded track in any preferred language (any code style): nothing added.
        assertNull(SubtitlesCore.pickAuto(subs, listOf("tur", "eng"), listOf("en")))
        // First preferred language without results falls through to the next.
        assertEquals("eng1", SubtitlesCore.pickAuto(subs, listOf("deu", "eng"), emptyList())?.id)
        assertNull(SubtitlesCore.pickAuto(subs, listOf("deu"), emptyList()))
        assertNull(SubtitlesCore.pickAuto(subs, emptyList(), emptyList()))
    }

    @Test
    fun subtitleExtensions() {
        assertEquals("vtt", SubtitlesCore.extensionFor("WEBVTT\n\n00:00", "https://x/a"))
        assertEquals("ass", SubtitlesCore.extensionFor("﻿[Script Info]\n", "https://x/a"))
        assertEquals("srt", SubtitlesCore.extensionFor("1\n00:00:01,000 --> ", "https://x/a"))
    }

    @Test
    fun ranksTheSubtitleMadeForThePlayingRelease() {
        val playing = "The.Matrix.1999.1080p.BluRay.x264-SPARKS.mkv"
        val web = OnlineSubtitle("1", "https://s/1", "eng", "OS", "The.Matrix.1999.720p.WEB-DL.x265-RARBG")
        val bluray = OnlineSubtitle("2", "https://s/2", "eng", "OS", "The.Matrix.1999.1080p.BluRay.x264-SPARKS")
        val tur = OnlineSubtitle("3", "https://s/3", "tur", "OS", "The Matrix")
        assertEquals("2", SubtitlesCore.pickAuto(listOf(web, bluray, tur), listOf("eng"), emptyList(), playing)?.id)
        assertEquals("3", SubtitlesCore.pickAuto(listOf(web, bluray, tur), listOf("tur", "eng"), emptyList(), playing)?.id)
        assertEquals("1", SubtitlesCore.pickAuto(listOf(web, bluray, tur), listOf("eng"), emptyList(), null)?.id)
        val hash = web.copy(id = "4", url = "https://s/4", hashMatch = true)
        assertEquals("4", SubtitlesCore.pickAuto(listOf(bluray, hash), listOf("eng"), emptyList(), playing)?.id)
        assertEquals(listOf("2", "1"), SubtitlesCore.group(listOf(web, bluray), listOf("eng"), 0, playing = playing).first().second.map { it.id })
    }

    @Test
    fun fileNameOfAStreamUrl() {
        assertEquals("Movie.2019.1080p.WEB-DL.mkv", SubtitlesCore.fileNameOfUrl("https://x.example/dl/abc/Movie.2019.1080p.WEB-DL.mkv?token=1"))
        assertEquals("The Matrix (1999).mkv", SubtitlesCore.fileNameOfUrl("http://127.0.0.1:4100/tok/The%20Matrix%20%281999%29.mkv"))
        assertNull(SubtitlesCore.fileNameOfUrl("https://x.example/hls/master.m3u8"))
        assertNull(SubtitlesCore.fileNameOfUrl(null))
    }

    @Test
    fun readsTheHashMatchFlag() {
        val body = JSONObject().put("subtitles", JSONArray()
            .put(JSONObject().put("id", "a").put("url", "https://s/a").put("lang", "eng").put("m", "h"))
            .put(JSONObject().put("id", "b").put("url", "https://s/b").put("lang", "eng")))
        val subs = SubtitlesCore.parseResponse(body, "OS")
        assertTrue(subs[0].hashMatch)
        assertFalse(subs[1].hashMatch)
    }
}
