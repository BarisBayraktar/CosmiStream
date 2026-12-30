package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadCoreTest {

    // region file names

    @Test
    fun sanitizeStripsPathsReservedAndControlCharacters() {
        assertEquals("evil.mkv", DownloadMath.sanitizeFileName("../../etc/evil.mkv"))
        assertEquals("evil.mkv", DownloadMath.sanitizeFileName("C:\\Windows\\evil.mkv"))
        assertEquals("a_b_c_d.mp4", DownloadMath.sanitizeFileName("a:b*c?d.mp4"))
        assertEquals("tab_name.mkv", DownloadMath.sanitizeFileName("tab\tname.mkv"))
        assertEquals("hidden.mkv", DownloadMath.sanitizeFileName("...hidden.mkv"))
        assertEquals("trailing", DownloadMath.sanitizeFileName("trailing. . "))
        assertEquals("Şarkı — Ünicode.mkv", DownloadMath.sanitizeFileName("Şarkı   — Ünicode.mkv"))
        assertNull(DownloadMath.sanitizeFileName(""))
        assertNull(DownloadMath.sanitizeFileName(".."))
        assertNull(DownloadMath.sanitizeFileName("///"))
        assertNull(DownloadMath.sanitizeFileName("???"))
    }

    @Test
    fun sanitizeKeepsTheExtensionWhenShortening() {
        val long = "x".repeat(300) + ".mkv"
        val name = DownloadMath.sanitizeFileName(long)!!
        assertEquals(120, name.length)
        assertTrue(name.endsWith(".mkv"))
    }

    @Test
    fun contentDispositionPrefersRfc5987() {
        assertEquals("Movie (2024).mkv", DownloadMath.contentDispositionFileName(
            "attachment; filename=\"fallback.mkv\"; filename*=UTF-8''Movie%20(2024).mkv"))
        assertEquals("Ça va.mp4", DownloadMath.contentDispositionFileName("attachment; filename*=utf-8''%C3%87a%20va.mp4"))
        assertEquals("plain.mp4", DownloadMath.contentDispositionFileName("attachment; filename=\"plain.mp4\""))
        assertEquals("bare.mkv", DownloadMath.contentDispositionFileName("inline; filename=bare.mkv"))
        assertEquals("passwd", DownloadMath.contentDispositionFileName("attachment; filename=\"../../etc/passwd\""))
        assertNull(DownloadMath.contentDispositionFileName("attachment"))
        assertNull(DownloadMath.contentDispositionFileName(null))
    }

    @Test
    fun fileNameFromUrlDecodesAndNeedsAnExtension() {
        assertEquals("My Movie.mkv", DownloadMath.fileNameFromUrl("https://cdn.example/files/My%20Movie.mkv?token=abc"))
        assertEquals("a+b.mp4", DownloadMath.fileNameFromUrl("https://x.example/a+b.mp4"))
        assertNull(DownloadMath.fileNameFromUrl("https://x.example/stream"))
        assertNull(DownloadMath.fileNameFromUrl("https://x.example/"))
    }

    @Test
    fun chooseFileNameFallsBackAndAddsExtension() {
        assertEquals("Server.mkv", DownloadMath.chooseFileName("attachment; filename=\"Server.mkv\"", "https://x/y.mp4", "Title", null))
        assertEquals("y.mp4", DownloadMath.chooseFileName(null, "https://x/y.mp4", "Title", null))
        assertEquals("The Title.mkv", DownloadMath.chooseFileName(null, "https://x/play?id=1", "The Title", "video/x-matroska"))
        assertEquals("The Title.mp4", DownloadMath.chooseFileName(null, "https://x/play", "The Title", "application/octet-stream"))
        assertEquals("download.webm", DownloadMath.chooseFileName(null, null, "???", "video/webm"))
    }

    @Test
    fun uniqueNameCountsUp() {
        val taken = setOf("a.mkv", "a (2).mkv", "noext")
        assertEquals("b.mkv", DownloadMath.uniqueName("b.mkv") { it in taken })
        assertEquals("a (3).mkv", DownloadMath.uniqueName("a.mkv") { it in taken })
        assertEquals("noext (2)", DownloadMath.uniqueName("noext") { it in taken })
    }

    @Test
    fun playlistsAreNotDownloadable() {
        assertTrue(DownloadMath.isDownloadableUrl("https://x.example/movie.mkv"))
        assertTrue(DownloadMath.isDownloadableUrl("http://x.example/stream?id=3"))
        assertFalse(DownloadMath.isDownloadableUrl("https://x.example/master.m3u8"))
        assertFalse(DownloadMath.isDownloadableUrl("https://x.example/manifest.MPD"))
        assertFalse(DownloadMath.isDownloadableUrl("magnet:?xt=urn:btih:abc"))
        assertFalse(DownloadMath.isDownloadableUrl(null))
    }

    // endregion

    // region range / resume

    @Test
    fun contentRangeParsing() {
        assertEquals(DownloadMath.ContentRange(100, 199, 1000), DownloadMath.parseContentRange("bytes 100-199/1000"))
        assertEquals(DownloadMath.ContentRange(0, 9, -1), DownloadMath.parseContentRange("bytes 0-9/*"))
        assertNull(DownloadMath.parseContentRange("bytes 200-100/1000"))
        assertNull(DownloadMath.parseContentRange("bytes 0-1000/1000"))
        assertNull(DownloadMath.parseContentRange("items 0-1/2"))
        assertNull(DownloadMath.parseContentRange(null))
    }

    @Test
    fun rangeHeaderOnlyWhenResuming() {
        assertNull(DownloadMath.rangeHeader(0))
        assertEquals("bytes=4096-", DownloadMath.rangeHeader(4096))
    }

    @Test
    fun resumeAppendsAtTheRequestedOffset() {
        assertEquals(DownloadMath.Resume.Append(500, 1000), DownloadMath.resumeDecision(500, 206, "bytes 500-999/1000", 500))
        // Unknown total in Content-Range: derived from the body length.
        assertEquals(DownloadMath.Resume.Append(500, 1000), DownloadMath.resumeDecision(500, 206, "bytes 500-999/*", 500))
    }

    @Test
    fun resumeRestartsWhenTheServerIgnoresRange() {
        assertEquals(DownloadMath.Resume.Restart(1000), DownloadMath.resumeDecision(500, 200, null, 1000))
        assertEquals(DownloadMath.Resume.Restart(-1), DownloadMath.resumeDecision(0, 200, null, -1))
    }

    @Test
    fun resumeFailuresAndCompletion() {
        val wrong = DownloadMath.resumeDecision(500, 206, "bytes 0-999/1000", 1000)
        assertTrue(wrong is DownloadMath.Resume.Fail && wrong.retryable)
        assertEquals(DownloadMath.Resume.Complete, DownloadMath.resumeDecision(1000, 416, "bytes */1000", 0))
        val bad416 = DownloadMath.resumeDecision(400, 416, "bytes */1000", 0)
        assertTrue(bad416 is DownloadMath.Resume.Fail && bad416.retryable)
        val notFound = DownloadMath.resumeDecision(0, 404, null, -1)
        assertTrue(notFound is DownloadMath.Resume.Fail && !notFound.retryable)
        val denied = DownloadMath.resumeDecision(0, 403, null, -1)
        assertTrue(denied is DownloadMath.Resume.Fail && !denied.retryable)
        val busy = DownloadMath.resumeDecision(0, 503, null, -1)
        assertTrue(busy is DownloadMath.Resume.Fail && busy.retryable)
    }

    @Test
    fun rangeRequestsForTheLoopbackServer() {
        assertEquals(Triple(0L, 999L, false), DownloadMath.parseRangeRequest(null, 1000))
        assertEquals(Triple(100L, 999L, true), DownloadMath.parseRangeRequest("bytes=100-", 1000))
        assertEquals(Triple(100L, 199L, true), DownloadMath.parseRangeRequest("bytes=100-199", 1000))
        assertEquals(Triple(900L, 999L, true), DownloadMath.parseRangeRequest("bytes=-100", 1000))
        assertEquals(Triple(0L, 999L, true), DownloadMath.parseRangeRequest("bytes=-5000", 1000))
        assertEquals(Triple(10L, 999L, true), DownloadMath.parseRangeRequest("bytes=10-99999", 1000))
        assertNull(DownloadMath.parseRangeRequest("bytes=1000-", 1000))
        assertNull(DownloadMath.parseRangeRequest("bytes=500-100", 1000))
        assertNull(DownloadMath.parseRangeRequest("bytes=99999999999999999999-", 1000))
        assertNull(DownloadMath.parseRangeRequest("bytes=-", 1000))
    }

    // endregion

    // region space, speed, ETA

    @Test
    fun freeSpaceKeepsAReserve() {
        val mb = 1024L * 1024
        assertTrue(DownloadMath.hasSpaceFor(100 * mb, 200 * mb))
        assertFalse(DownloadMath.hasSpaceFor(150 * mb, 200 * mb))
        assertTrue(DownloadMath.hasSpaceFor(0, 0))
    }

    @Test
    fun etaAndFormatting() {
        assertEquals(10L, DownloadMath.etaSeconds(1000, 0, 100))
        assertEquals(1L, DownloadMath.etaSeconds(1000, 999, 100))
        assertEquals(-1L, DownloadMath.etaSeconds(-1, 0, 100))
        assertEquals(-1L, DownloadMath.etaSeconds(1000, 0, 0))
        assertEquals("45s", DownloadMath.formatEta(45))
        assertEquals("12m", DownloadMath.formatEta(12 * 60))
        assertEquals("1h 05m", DownloadMath.formatEta(3600 + 5 * 60))
        assertEquals("", DownloadMath.formatEta(-1))
    }

    @Test
    fun speedMeterUsesTheWindow() {
        val m = SpeedMeter(windowMs = 2_000)
        assertEquals(0L, m.bytesPerSec())
        m.add(0, 0)
        m.add(1_000, 1_000)
        assertEquals(1_000L, m.bytesPerSec())
        m.add(2_000, 5_000)
        m.add(3_000, 9_000)
        // The sample at t=0 has left the window: (9000 - 1000) / 2 s.
        assertEquals(4_000L, m.bytesPerSec())
    }

    // endregion

    // region persistence

    private fun record(id: String, state: DlState) = DownloadRecord(
        id = id, kind = DownloadRecord.KIND_HTTP, title = "Title $id", subtitle = "S1 E2", source = "addon.example",
        url = "https://x.example/$id.mkv", headers = listOf("Authorization: MediaBrowser Token=\"t\""),
        dir = "/data/dl", fileName = "$id.mkv", totalBytes = 1000, doneBytes = 400, state = state,
        validator = "\"etag\"", createdAt = 5, positionMs = 1234, durationMs = 5678
    )

    @Test
    fun recordsRoundTrip() {
        val torrent = DownloadRecord(id = "t", kind = DownloadRecord.KIND_TORRENT, title = "T", infoHash = "a".repeat(40), fileIdx = 3,
            trackers = listOf("udp://tr.example:80"), dir = "/data/dl/t", state = DlState.PAUSED, exportedUri = "content://media/1")
        val list = listOf(record("a", DlState.COMPLETED), record("b", DlState.FAILED).copy(error = "HTTP 404"), torrent)
        assertEquals(list, DownloadRecord.decodeList(DownloadRecord.encodeList(list)))
    }

    @Test
    fun decodeIsLenient() {
        assertEquals(emptyList<DownloadRecord>(), DownloadRecord.decodeList(null))
        assertEquals(emptyList<DownloadRecord>(), DownloadRecord.decodeList("{not json"))
        val raw = """[{"id":"x","kind":"ftp","dir":"/d"},{"id":"","kind":"http","dir":"/d"},{"id":"ok","kind":"http","dir":"/d","state":"BOGUS"}]"""
        val decoded = DownloadRecord.decodeList(raw)
        assertEquals(listOf("ok"), decoded.map { it.id })
        assertEquals(DlState.FAILED, decoded.single().state)
        assertNull(decoded.single().fileIdx)
    }

    @Test
    fun runningDownloadsResumeAfterRestart() {
        assertEquals(DlState.QUEUED, DownloadRecord.afterRestart(record("a", DlState.DOWNLOADING)).state)
        assertEquals(DlState.QUEUED, DownloadRecord.afterRestart(record("a", DlState.WAITING_NETWORK)).state)
        assertEquals(DlState.PAUSED, DownloadRecord.afterRestart(record("a", DlState.PAUSED)).state)
        assertEquals(DlState.COMPLETED, DownloadRecord.afterRestart(record("a", DlState.COMPLETED)).state)
        assertEquals(40, record("a", DlState.PAUSED).percent)
    }

    // endregion

    // region recent files

    @Test
    fun recentFilesUpsertMovesToFrontAndKeepsGrant() {
        val a = RecentFile("content://a", "A", persisted = true)
        val b = RecentFile("content://b", "B")
        var list = RecentFiles.upsert(RecentFiles.upsert(emptyList(), a), b)
        assertEquals(listOf("content://b", "content://a"), list.map { it.uri })
        list = RecentFiles.upsert(list, RecentFile("content://a", "A again", persisted = false))
        assertEquals(listOf("content://a", "content://b"), list.map { it.uri })
        assertTrue(list.first().persisted)
        val capped = (1..30).fold(emptyList<RecentFile>()) { acc, i -> RecentFiles.upsert(acc, RecentFile("u$i", "n$i")) }
        assertEquals(RecentFiles.MAX, capped.size)
        assertEquals("u30", capped.first().uri)
        val before = (30 downTo 1).map { RecentFile("u$it", "n$it") }
        assertEquals((10 downTo 1).map { "u$it" }, RecentFiles.dropped(before, capped).map { it.uri })
    }

    @Test
    fun recentFilesProgressResumeAndCodec() {
        var list = listOf(RecentFile("file:///a.mkv", "a.mkv", updated = 1))
        list = RecentFiles.withProgress(list, "file:///a.mkv", 60_000, 600_000, 2)
        assertEquals(60_000L, list.single().resumeMs)
        assertEquals(10, list.single().percent)
        assertEquals(list, RecentFiles.decode(RecentFiles.encode(list)))
        assertEquals(list, RecentFiles.withProgress(list, "file:///other", 1, 2, 3))
        // Near the start or the end: start from the beginning.
        assertEquals(0L, RecentFile("x", "x", positionMs = 3_000, durationMs = 600_000).resumeMs)
        assertEquals(0L, RecentFile("x", "x", positionMs = 595_000, durationMs = 600_000).resumeMs)
        assertEquals(emptyList<RecentFile>(), RecentFiles.remove(list, "file:///a.mkv"))
        assertEquals(emptyList<RecentFile>(), RecentFiles.decode("garbage"))
    }

    // endregion

    @Test
    fun theServiceLeavesOnlyWhenEverythingWaitsForANetwork() {
        fun waiting(vararg states: DlState, seeding: Boolean = false) =
            DownloadMath.onlyWaitingForNetwork(states.toList(), seeding)
        assertTrue(waiting(DlState.WAITING_NETWORK))
        assertTrue(waiting(DlState.WAITING_NETWORK, DlState.COMPLETED, DlState.PAUSED))
        assertFalse(waiting(DlState.WAITING_NETWORK, DlState.DOWNLOADING))
        assertFalse(waiting(DlState.WAITING_NETWORK, DlState.QUEUED))
        assertFalse(waiting(DlState.WAITING_NETWORK, seeding = true))
        assertFalse(waiting(DlState.COMPLETED))
        assertFalse(waiting())
    }
}
