package app.cosmistream.android

import app.cosmistream.android.tv.ProgramRow
import app.cosmistream.android.tv.diffPrograms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PerfFixesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun hidingTheAppKeepsHalfTheImages() {
        assertEquals(CacheTrim.NONE, cacheTrimFor(5))
        assertEquals(CacheTrim.HALF, cacheTrimFor(10))
        assertEquals(CacheTrim.ALL, cacheTrimFor(15))
        assertEquals(CacheTrim.HALF, cacheTrimFor(20))
        assertEquals(CacheTrim.ALL, cacheTrimFor(40))
        assertEquals(CacheTrim.ALL, cacheTrimFor(80))
    }

    @Test
    fun waitingImagesCanBeDroppedAndPulledForward() {
        var time = 0L
        val queue = NewestBatchFirst { time }
        val ran = ArrayList<String>()
        val a = queue.add { ran += "a" }
        queue.add { ran += "b" }
        time += 1000
        val c = queue.add { ran += "c" }
        queue.add { ran += "d" }
        queue.remove(c)
        queue.boost(listOf(a))
        repeat(4) { queue.runNext() }
        assertEquals(listOf("a", "d", "b"), ran)
    }

    @Test
    fun aRequestKeepsItsPlaceForTheNextStage() {
        var time = 0L
        val disk = NewestBatchFirst { time }
        val net = NewestBatchFirst { time }
        val ran = ArrayList<String>()
        val old = disk.add { }
        time += 1000
        val new = disk.add { }
        net.add(new) { ran += "new" }
        net.add(old) { ran += "old" }
        repeat(2) { net.runNext() }
        assertEquals(listOf("new", "old"), ran)
    }

    @Test
    fun onlyChangedProgrammesAreWritten() {
        val rows = listOf(ProgramRow(1, "same", 10), ProgramRow(2, "changed", 20), ProgramRow(3, "gone", 30),
            ProgramRow(4, "same", 10), ProgramRow(5, null, 0))
        val diff = diffPrograms(rows, listOf("same" to 10, "changed" to 21, "new" to 40))
        assertEquals(listOf(2), diff.inserts)
        assertEquals(listOf(2L to 1), diff.updates)
        assertEquals(listOf(3L, 4L, 5L), diff.deletes.sorted())
    }

    @Test
    fun historyIsFoundByVideoId() {
        fun entry(id: String, at: Long) = YtHistoryEntry(YtItem(YtItem.Kind.VIDEO, "https://www.youtube.com/watch?v=$id", id), at, at, 100)
        val map = YtLibraryCodec.historyById(listOf(entry("aaaaaaaaaaa", 2), entry("bbbbbbbbbbb", 1), entry("aaaaaaaaaaa", 0)))
        assertEquals(2, map.size)
        assertEquals(2L, map["aaaaaaaaaaa"]?.watchedAt)
        assertNull(map["ccccccccccc"])
    }

    @Test
    fun imdbLookupsMoveToTheirOwnFile() {
        val file = File(tmp.root, "imdb.tsv")
        val old = mapOf("tt1" to "https://m.media-amazon.com/a._V1_.jpg", "tt2" to "-", "mislinked.tt3" to true)
        var moved = false
        val first = KvFile(file, seed = { ImdbPosters.migrated(old) }, seeded = { moved = true })
        assertEquals("-", first.get("tt2"))
        assertEquals("1", first.get("mislinked.tt3"))
        assertEquals(true, moved)
        first.put("basics.tt1", "1999\t\tA name")
        first.flush()
        val second = KvFile(file, seed = { error("the file is there") })
        assertEquals(old["tt1"], second.get("tt1"))
        assertEquals(ImdbPosters.Basics("A name", 1999, null), ImdbPosters.decodeBasics(second.get("basics.tt1")!!))
    }

    @Test
    fun playlistsParseAsBefore() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="One.tr" tvg-logo="https://x/l.png" group-title="News;General",One, the channel (1080p)
            https://example.com/1.m3u8
            #EXTINF:-1 http-user-agent="x" user-agent="UA/1" group-title="a,b" http-referrer="https://r/",Two [Geo-blocked]
            https://example.com/2.m3u8
            #EXTINF:-1,
            #EXTVLCOPT:http-user-agent=VLC
            http://example.com/three.ts
            #EXTINF:-1 tvg-logo="nologo",Four [Not 24/7]
            rtmp://skipped
            https://example.com/4.m3u8
        """.trimIndent()
        val list = IptvOrg.parseM3u(text)
        assertEquals(listOf("One, the channel (1080p)", "Two [Geo-blocked]", "three.ts", "4.m3u8"), list.map { it.name })
        assertEquals("News", list[0].group)
        assertEquals("https://x/l.png", list[0].logo)
        assertEquals("One.tr", list[0].tvgId)
        assertEquals("a,b", list[1].group)
        assertEquals("UA/1", list[1].userAgent)
        assertEquals("https://r/", list[1].referrer)
        assertEquals("VLC", list[2].userAgent)
        assertEquals(list, IptvOrg.parseM3u(text.lineSequence()))
    }

    @Test
    fun onlyMergingAndConvertingNeedFfmpeg() {
        fun options(ffmpeg: Boolean, choice: YtDlp.Choice) =
            YtDlp.optionsFor(choice, YtDlp.Container.MKV, embedSubs = true, embedChapters = true, embedThumbnail = true, subLangs = "en", ffmpeg = ffmpeg)
        for (choice in YtDlp.Choice.entries) {
            assertEquals(true, YtDlp.needsFfmpeg(options(true, choice)))
            assertEquals(false, YtDlp.needsFfmpeg(options(false, choice)))
        }
    }

    @Test
    fun cacheNamesAreUnchanged() {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest("https://example.com".toByteArray())
        assertEquals(digest.joinToString("") { "%02x".format(it) }.take(40), MetaDiskCache.hex(digest, 20))
        assertEquals(digest.joinToString("") { "%02x".format(it) }, MetaDiskCache.hex(digest))
    }

    @Test
    fun franchiseListsSurviveTheDisk() {
        val list = listOf(Franchises.Entry("tt0076759", "Star Wars", 1977, "film", false))
        assertEquals(list, Franchises.decodeEntries(Franchises.encodeEntries(list)))
        assertNull(Franchises.decodeEntries("nonsense"))
    }
}
