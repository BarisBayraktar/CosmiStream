package app.cosmistream.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceMatchTest {
    private fun pick(previous: SourceTraits, list: List<SourceTraits>, next: Boolean) =
        SourceMatch.pick(previous, list, next) { it }

    @Test fun signaturesAndTokensNeverStay() {
        val id = SourceMatch.stableIdentity("plugin://x.y/?mode=play&id=42&token=abc&sig=1&expires=1999999999&e=1999999999" +
            "&url=https%3A%2F%2Fu%3Ap%40h.example%2Fv%3Fv%3D7%26hdnts%3Dzzz|Referer=https://r/")
        assertEquals("plugin://x.y/?id=42&mode=play&url=https%3A%2F%2Fh.example%2Fv%3Fv%3D7", id)
        assertEquals(id, SourceMatch.stableIdentity("plugin://x.y/?url=https%3A%2F%2Fh.example%2Fv%3Fv%3D7&id=42&mode=play&token=other"))
        // Episode numbers are not timestamps.
        assertEquals("plugin://x.y/?e=3&s=1", SourceMatch.stableIdentity("plugin://x.y/?s=1&e=3"))
        for (secret in listOf("abc", "1999999999")) assertFalse(secret in id)
        assertEquals("", SourceMatch.stableIdentity("not an address"))
    }

    @Test fun theSameEpisodeIsFoundAgainByItsAddressOrName() {
        val a = SourceTraits(identity = "plugin://p/?id=1", label = "Server 1", quality = "1080p")
        val b = SourceTraits(identity = "plugin://p/?id=2", label = "Server 2", quality = "1080p")
        assertEquals(b, pick(b, listOf(a, b), false))
        assertEquals(b, pick(b.copy(identity = ""), listOf(a, b), false))
        assertNull(pick(SourceTraits(label = "Server 3", quality = "1080p"), listOf(a, b), false))
        assertNull(pick(b.copy(identity = "", quality = "720p"), listOf(a, b), false))
    }

    @Test fun theNextEpisodeTakesTheSameServerAndQuality() {
        val previous = SourceTraits(identity = "plugin://p/?id=1", label = "[COLOR red]Vidmoly[/COLOR] S01E02 1080p (1.2 GB)",
            quality = "1080p", languages = listOf("Turkish"))
        val other = SourceTraits(identity = "plugin://p/?id=1", label = "Other S01E03 1080p", quality = "1080p")
        val same = SourceTraits(identity = "plugin://p/?id=9", label = "Vidmoly S01E03 1080p (900 MB)", quality = "1080p",
            languages = listOf("Turkish"))
        assertEquals(same, pick(previous, listOf(other, same), true))
        assertNull(pick(previous, listOf(other, same.copy(languages = listOf("English"))), true))
        // By the plugin's source when the name carries the episode's title.
        val bySource = SourceTraits(label = "The Road", quality = "720p", source = "Filemoon", type = "M3U8")
        val next = SourceTraits(label = "The River", quality = "720p", source = "Filemoon", type = "M3U8")
        assertEquals(next, pick(bySource, listOf(next, next.copy(source = "Voe")), true))
    }

    @Test fun theTorrentJustWatchedIsNotTheNextEpisode() {
        val pack = SourceTraits(label = "Show S01 1080p", quality = "1080p", infoHash = "aa", only = true)
        assertNull(pick(pack, listOf(pack), true))
        assertEquals(pack, pick(pack, listOf(pack), false))
    }

    @Test fun anOnlyLinkStandsForTheOnlyLinkBefore() {
        val previous = SourceTraits(label = "Pilot", only = true)
        val next = SourceTraits(label = "Second")
        assertEquals(next, pick(previous, listOf(next), true))
        assertNull(pick(previous, listOf(next, next.copy(label = "Third")), true))
        assertNull(pick(previous.copy(only = false), listOf(next), true))
    }

    private fun addon(name: String, title: String, hash: String? = null, idx: Int? = null, group: String? = null,
                      size: Long? = null) =
        LastSource.ofAddon("A", name, title, hash, idx, StreamHints(bingeGroup = group, videoSize = size,
            externalUrl = "https://x.example/?token=1", requestHeaders = listOf("Referer: https://r.example/"),
            subtitles = listOf(StreamHints.Sub("https://s.example/1.srt", "eng"))))

    @Test fun anAddonStreamIsFoundAgainWithoutItsLink() {
        fun find(previous: LastSource, list: List<LastSource>, next: Boolean) = SourceMatch.pickAddon(previous, list, next) { it }
        val a = addon("[RD+] A 1080p", "Show.S01E01.1080p.GRP\n12 seeds", size = 100)
        val b = addon("[RD+] A 1080p", "Show.S01E01.1080p.OTHER", size = 200)
        assertEquals(b, find(b, listOf(a, b), false))
        assertNull(find(addon("[RD+] A 720p", "x"), listOf(a, b), false))
        val watched = addon("T", "Pack", hash = "AA", idx = 1, group = "g")
        val next = addon("T", "Pack", hash = "aa", idx = 2, group = "g")
        assertEquals(watched, find(watched, listOf(next, watched), false))
        assertEquals(next, find(watched, listOf(next), true))
        val elsewhere = next.copy(addon = "B", provider = "B")
        assertEquals(elsewhere, find(watched, listOf(elsewhere), true))
    }

    private fun texts(value: Any?): List<Pair<String, String>> = when (value) {
        is JSONObject -> value.keys().asSequence().toList().flatMap { k ->
            texts(value.get(k)).map { (path, v) -> (if (path.isEmpty()) k else "$k.$path") to v }
        }
        is org.json.JSONArray -> (0 until value.length()).flatMap { texts(value.get(it)) }
        else -> listOf("" to value.toString())
    }

    @Test fun noRecordKeepsAnAddress() {
        val url = "https://debrid.example/dl/abc?token=s3cret&sig=1&expires=1999999999"
        val path = SourceMatch.stableIdentity("plugin://plugin.video.p/?id=1&token=s3cret&sig=2&expires=1999999999&url=" +
            java.net.URLEncoder.encode(url, "UTF-8"))
        val traits = SourceTraits(identity = path, label = "Server $url", quality = "1080p", source = url, type = "M3U8",
            languages = listOf("Turkish"), matchedTitle = url, only = true)
        val records = listOf(
            addon("Name $url", "Title $url\n$url", group = url),
            LastSource("P", kind = LastSource.CS, providerId = "p", traits = traits.copy(identity = url)),
            LastSource("K", kind = LastSource.KODI, providerId = "k", traits = traits, picks = listOf(SourceMatch.normalised(url))),
            LastSource("T", kind = LastSource.TORRENT, providerId = "T", infoHash = "aa", traits = traits.copy(identity = url)),
            LastSource("S", kind = LastSource.SITE, providerId = "docs", ref = SourceMatch.pageRef("docs", "$url&v=2"),
                traits = traits.copy(identity = url)))
        for (record in records) {
            for ((field, value) in texts(record.toJson())) {
                if (record.kind == LastSource.KODI && field == "m.i") {
                    for (name in listOf("token", "sig", "expires", "s3cret")) assertFalse("$name in $value", name in value)
                    continue
                }
                assertFalse("$field: $value", "://" in value)
                assertFalse("$field: $value", "s3cret" in value)
            }
        }
    }

    @Test fun aSitePageIsKnownByItsPathNotItsHost() {
        assertEquals("/video/big-film-12", SourceMatch.pageRef("docs", "https://www.a.example/video/big-film-12/?token=x"))
        assertEquals("https://www.youtube.com/watch?v=abc",
            SourceMatch.sitePage("YouTube", SourceMatch.pageRef("YouTube", "https://www.youtube.com/watch?v=abc")))
        assertEquals("https://tube.example/w/u1",
            SourceMatch.sitePage("PeerTube", SourceMatch.pageRef("PeerTube", "https://tube.example/w/u1?token=x")))
        assertNull(SourceMatch.sitePage("docs", SourceMatch.pageRef("docs", "https://a.example")))
        val old = JSONObject("""{"kd":"web","id":"Dailymotion","p":"Dailymotion","n":"x",
            "m":{"i":"https://www.dailymotion.com/video/x9"}}""")
        assertEquals("/video/x9", LastSource.fromJson(old).ref)
    }

    @Test fun everyWebHostKeepsItsVideoIdAndNothingVolatile() {
        val pages = listOf(
            "YouTube" to "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "Dailymotion" to "https://www.dailymotion.com/video/x9abc",
            "Odysee" to "https://odysee.com/%40chan%3A1:5",
            "Bilibili" to "https://www.bilibili.com/video/BV1xx411c7mD",
            "Mail.ru" to "https://my.mail.ru/mail/user/video/_myvideo/12.html",
            "OK.ru" to "https://ok.ru/video/1234567890",
            "Internet Archive" to "https://archive.org/details/some_item",
            "BitChute" to "https://www.bitchute.com/video/abc123",
            "PeerTube" to "https://tube.example/w/9c9de5e8",
            "docs" to "https://ihavenotv.com/some-documentary",
            "cartoons" to "https://www.supercartoons.net/cartoon/12/name")
        for ((site, page) in pages) {
            val sep = if ('?' in page) "&" else "?"
            val ref = SourceMatch.pageRef(site, "$page${sep}token=s3cret&sig=1&expires=1999999999")
            assertEquals(site, page, SourceMatch.sitePage(site, ref))
            val kind = when (site) { "docs", "cartoons" -> LastSource.SITE; else -> LastSource.WEB }
            val record = LastSource(site, kind = kind, providerId = site, ref = ref)
            assertEquals(record, LastSource.fromJson(JSONObject(record.toJson().toString())))
            for ((field, value) in texts(record.toJson())) assertFalse("$site $field: $value", "://" in value || "s3cret" in value)
        }
        assertEquals("/watch?v=dQw4w9WgXcQ", SourceMatch.pageRef("YouTube", "https://youtu.be/dQw4w9WgXcQ?si=x"))
    }

    @Test fun channelsAndBrowsedVideosAreKeptByName() {
        val channel = LastSource.ofChannel("News HD http://u:p@tv.example/1.ts")
        assertEquals("News HD", channel.traits.label)
        assertEquals(channel, LastSource.fromJson(JSONObject(channel.toJson().toString())))
        assertTrue(SourceMatch.isChannel("12  News HD", "News HD"))
        assertFalse(SourceMatch.isChannel("News HD 2", "News HD"))
        assertFalse(SourceMatch.isChannel("News HD", ""))
        val browsed = LastSource.ofKodiBrowsed("plugin.video.p", "P", "plugin://plugin.video.p/?dir=3&token=s3cret", "Film")
        assertEquals("plugin://plugin.video.p/?dir=3", browsed.traits.identity)
        assertEquals(browsed, LastSource.fromJson(JSONObject(browsed.toJson().toString())))
        val official = LastSource("YouTube", kind = LastSource.OFFICIAL, providerId = "YouTube", ytId = "dQw4w9WgXcQ")
        assertEquals(official, LastSource.fromJson(JSONObject(official.toJson().toString())))
    }

    @Test fun onlyTheSameAddonRowIsMarked() {
        val last = addon("A 1080p", "Show.GRP", size = 1)
        assertTrue(SourceMatch.sameAddonChoice(last, addon("A 1080p", "Show.GRP\n5 seeds")))
        assertFalse(SourceMatch.sameAddonChoice(last, addon("A 1080p", "Show.OTHER")))
    }

    @Test fun oldRecordsLoseTheirAddressesAndKeepTheirIdentity() {
        val all = JSONObject("""{"t|1|1":{"k":"https://d.example/x?token=s","p":"A","a":"A","n":"A 1080p","t":"Rel",
            "u":"https://d.example/x?token=s","tr":["udp://t"],"x":{"bg":"g","x":"https://e.example"},"at":5}}""")
        assertTrue(LastSources.strip(all))
        val entry = all.getJSONObject("t|1|1")
        for ((field, value) in texts(entry)) assertFalse("$field: $value", "://" in value)
        assertEquals(5L, entry.getLong("at"))
        val source = LastSource.fromJson(entry)
        assertEquals("A", source.addon)
        assertEquals(SourceMatch.groupKey("g"), source.group)
        assertEquals("1080p", source.traits.quality)
        assertFalse(LastSources.strip(all))
    }

    @Test fun aSeriesIsContinuedFromTheSourceUsedLast() {
        val all = JSONObject("""{"tt1|1|2":{"p":"new","at":9},"tt1|1|1":{"p":"old","at":5},"tt12|1|3":{"p":"other","at":99}}""")
        assertEquals("new", LastSources.latest(all, "tt1")?.getString("p"))
        assertNull(LastSources.latest(all, "tt2"))
    }

    @Test fun aRememberedRowSurvivesStorage() {
        val source = LastSource("P", kind = LastSource.KODI, providerId = "plugin.video.p",
            traits = SourceTraits(identity = "plugin://plugin.video.p/?id=1", label = "a", quality = "720p", source = "s",
                type = "t", languages = listOf("Turkish"), matchedTitle = "m", only = true), picks = listOf("server 2"),
            ref = "/a/b")
        assertEquals(source, LastSource.fromJson(JSONObject(source.toJson().toString())))
    }
}
