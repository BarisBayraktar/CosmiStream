package app.cosmistream.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

class NotifyCoreTest {

    private fun ep(s: Int, e: Int, released: String?, title: String = "Ep $e") =
        CinemetaVideo("tt1:$s:$e", s, e, title, released, "", null)

    // region follow set

    @Test
    fun effectiveFollowsMergeLibraryAndExplicit() {
        val library = listOf(Follow("tt1", "series", "A", fromLibrary = true), Follow("tt2", "series", "B", fromLibrary = true))
        val explicit = listOf(Follow("tt2", "series", "B again"), Follow("tt3", "movie", "C"))
        val eff = FollowSet.effective(explicit, library, muted = setOf("tt1"))
        assertEquals(listOf("tt2", "tt3"), eff.map { it.id })
        assertTrue(eff.first { it.id == "tt2" }.fromLibrary)
        // Muting a library series that's also explicitly followed keeps the explicit follow.
        assertEquals(listOf("tt1", "tt3"), FollowSet.effective(listOf(Follow("tt1", "series", "A"), Follow("tt3", "movie", "C")),
            library.take(1), setOf("tt1")).map { it.id })
    }

    @Test
    fun librarySeriesComeFromItemCache() {
        val cache = JSONObject()
            .put("tt1", JSONObject().put("type", "series").put("name", "Show").put("poster", "https://p/1.jpg"))
            .put("tt2", JSONObject().put("type", "movie").put("name", "Film"))
            .put("blender:spring", JSONObject().put("type", "series").put("name", "Sample"))
            .toString()
        val lib = FollowSet.librarySeries(setOf("tt1", "tt2", "tt9", "blender:spring"), cache)
        assertEquals(listOf(Follow("tt1", "series", "Show", "https://p/1.jpg", fromLibrary = true)), lib)
        assertTrue(FollowSet.librarySeries(setOf("tt1"), null).isEmpty())
        assertTrue(FollowSet.librarySeries(setOf("tt1"), "not json").isEmpty())
    }

    @Test
    fun explicitFollowsRoundTripAndDropInvalid() {
        val list = listOf(Follow("tt1", "series", "A", "https://x/a.jpg"), Follow("tt2", "movie", "B"))
        assertEquals(list, FollowSet.parseExplicit(FollowSet.encodeExplicit(list)))
        val raw = """[{"id":"tt1","type":"series","title":"A"},{"id":"x","type":"movie"},{"id":"tt3","type":"tv"},{"id":"tt1","type":"movie"}]"""
        assertEquals(listOf("tt1"), FollowSet.parseExplicit(raw).map { it.id })
        assertTrue(FollowSet.parseExplicit("{").isEmpty())
    }

    @Test
    fun devicePayloadMatchesServerApi() {
        val body = FollowSet.devicePayload("https://ntfy.sh/upX", "pk", "au", listOf(Follow("tt1", "series", "A", "https://p", true)), "en")
        assertEquals("https://ntfy.sh/upX", body.getString("endpoint"))
        assertEquals("pk", body.getString("p256dh"))
        assertEquals("au", body.getString("auth"))
        assertEquals("en", body.getString("lang"))
        val f = body.getJSONArray("follows").getJSONObject(0)
        assertEquals(setOf("id", "type", "title"), f.keySet())
        assertEquals("series", f.getString("type"))
    }

    // endregion

    // region config

    @Test
    fun serverAddressNormalisation() {
        assertEquals("https://notify.example.com", NotifierConfig.normalizeServer(" notify.example.com/ "))
        assertEquals("http://192.168.1.5:8080/sub", NotifierConfig.normalizeServer("http://192.168.1.5:8080/sub/"))
        assertNull(NotifierConfig.normalizeServer(""))
        assertNull(NotifierConfig.normalizeServer("ftp://x"))
        assertNull(NotifierConfig.normalizeServer("https://u:p@host"))
        assertNull(NotifierConfig.normalizeServer("https://host/?a=1"))
    }

    @Test
    fun deviceIdsAre32Alphanumerics() {
        val a = NotifierConfig.newDeviceId()
        assertTrue(NotifierConfig.isValidDeviceId(a))
        assertTrue(Regex("[A-Za-z0-9]{32}").matches(a))
        assertFalse(a == NotifierConfig.newDeviceId())
        assertFalse(NotifierConfig.isValidDeviceId("short"))
        assertFalse(NotifierConfig.isValidDeviceId("a".repeat(31) + "-"))
    }

    // endregion

    // region push payloads & texts

    @Test
    fun parsesEpisodePayload() {
        val p = PushPayload.parse("""{"v":1,"kind":"episode","id":"tt0903747","type":"series","title":"Breaking Bad","season":2,"episode":3,
            "episodeTitle":"Bit by a Dead Bee","released":"2009-03-22T00:00:00.000Z","poster":"https://img/p.jpg",
            "deepLink":"cosmistream://details/series/tt0903747?season=2&episode=3"}""".toByteArray())
        assertNotNull(p)
        p!!
        assertEquals(PushPayload.EPISODE, p.kind)
        assertEquals(2, p.season)
        assertEquals(3, p.episode)
        assertNull(p.count)
        val t = ReleaseTexts.of(p, Instant.parse("2009-03-22T10:00:00Z"), ZoneOffset.UTC, Locale.US)
        assertEquals("New episode: Breaking Bad", t.title)
        assertEquals("S2E3 · Bit by a Dead Bee", t.text)
        assertEquals(ReleaseTexts.CHANNEL_EPISODES, t.channel)
        assertEquals("show:tt0903747", t.group)
    }

    @Test
    fun episodeCountAndNullFields() {
        val p = PushPayload.parse("""{"v":1,"kind":"episode","id":"tt1","title":"Show","season":1,"episode":5,"count":3,"episodeTitle":null,"poster":null}""")!!
        assertEquals("series", p.type)
        assertNull(p.episodeTitle)
        assertNull(p.poster)
        val t = ReleaseTexts.of(p, Instant.EPOCH, ZoneOffset.UTC, Locale.US)
        assertEquals("3 new episodes: Show", t.title)
        assertEquals("Latest: S1E5", t.text)
    }

    @Test
    fun rejectsBadPayloads() {
        assertNull(PushPayload.parse("nope"))
        assertNull(PushPayload.parse("""{"v":2,"kind":"episode","id":"tt1","title":"A"}"""))
        assertNull(PushPayload.parse("""{"v":1,"kind":"spam","id":"tt1","title":"A"}"""))
        assertNull(PushPayload.parse("""{"v":1,"kind":"movie","id":"../etc","title":"A"}"""))
        assertNull(PushPayload.parse("""{"v":1,"kind":"movie","id":"tt1","type":"tv","title":"A"}"""))
        assertNull(PushPayload.parse("""{"v":1,"kind":"movie","id":"tt1","title":""}"""))
        // Non-https artwork is dropped, the rest kept.
        assertNull(PushPayload.parse("""{"v":1,"kind":"movie","id":"tt1","title":"A","poster":"http://x/p.jpg"}""")!!.poster)
        assertEquals(PushPayload.TEST, PushPayload.parse("""{"v":1,"kind":"test"}""")!!.kind)
    }

    @Test
    fun movieAndUpcomingTexts() {
        val now = Instant.parse("2026-03-04T12:00:00Z")
        val tomorrow = PushPayload(PushPayload.UPCOMING, "tt2", "movie", "Dune: Part Three", released = "2026-03-05T00:00:00.000Z")
        assertEquals("Tomorrow: Dune: Part Three", ReleaseTexts.of(tomorrow, now, ZoneOffset.UTC, Locale.US).title)
        val today = tomorrow.copy(released = "2026-03-04T20:00:00Z")
        assertEquals("Out today: Dune: Part Three", ReleaseTexts.of(today, now, ZoneOffset.UTC, Locale.US).title)
        val later = tomorrow.copy(released = "2026-03-10")
        assertEquals("Coming Tue, 10 Mar: Dune: Part Three", ReleaseTexts.of(later, now, ZoneOffset.UTC, Locale.US).title)
        val out = PushPayload(PushPayload.MOVIE, "tt2", "movie", "Dune: Part Three", released = "2026-03-04T00:00:00Z")
        val t = ReleaseTexts.of(out, now, ZoneOffset.UTC, Locale.US)
        assertEquals("Out now: Dune: Part Three", t.title)
        assertEquals(ReleaseTexts.CHANNEL_MOVIES, t.channel)
        assertEquals(ReleaseTexts.CHANNEL_TEST, ReleaseTexts.of(PushPayload(PushPayload.TEST, "", "", ""), now, ZoneOffset.UTC).channel)
    }

    // endregion

    // region deep links

    @Test
    fun detailsLinks() {
        val l = DetailsLink.parse("cosmistream://details/series/tt0903747?season=2&episode=3")
        assertEquals(DetailsLink("series", "tt0903747", 2, 3), l)
        assertEquals("cosmistream://details/series/tt0903747?season=2&episode=3", l!!.toUri())
        assertEquals(DetailsLink("movie", "tt1"), DetailsLink.parse("cosmistream://details/movie/tt1"))
        // Episode numbers only for series; garbage ignored.
        assertEquals(DetailsLink("movie", "tt1"), DetailsLink.parse("cosmistream://details/movie/tt1?season=1&episode=2"))
        assertEquals(DetailsLink("series", "tt1"), DetailsLink.parse("cosmistream://details/series/tt1?season=x"))
        assertNull(DetailsLink.parse("cosmistream://media/tt1"))
        assertNull(DetailsLink.parse("cosmistream://details/series/tt1/extra"))
        assertNull(DetailsLink.parse("cosmistream://details/tv/tt1"))
        assertNull(DetailsLink.parse("https://details/series/tt1"))
        assertNull(DetailsLink.parse("cosmistream://details/series/javascript:alert(1)"))
    }

    // endregion

    // region local check

    @Test
    fun seriesBaselineThenNewEpisodes() {
        val f = Follow("tt1", "series", "Show", "https://p")
        val t0 = Instant.parse("2026-01-10T12:00:00Z")
        val eps = listOf(ep(1, 1, "2026-01-01T00:00:00.000Z"), ep(1, 2, "2026-01-08T00:00:00.000Z"), ep(1, 3, "2026-01-15T00:00:00.000Z", "Third"))
        // First pass: baseline only, even though episodes are recent.
        val (e0, s0) = LocalReleaseCheck.check(f, ReleaseInfo(null, eps), LocalReleaseCheck.State(), t0)
        assertTrue(e0.isEmpty())
        assertTrue("tt1" in s0.baselined)
        // Nothing new yet.
        assertTrue(LocalReleaseCheck.check(f, ReleaseInfo(null, eps), s0, t0.plus(Duration.ofDays(1))).first.isEmpty())
        // E3 airs.
        val t1 = Instant.parse("2026-01-15T06:00:00Z")
        val (e1, s1) = LocalReleaseCheck.check(f, ReleaseInfo(null, eps), s0, t1)
        assertEquals(1, e1.size)
        assertEquals(PushPayload.EPISODE, e1[0].kind)
        assertEquals(1, e1[0].season)
        assertEquals(3, e1[0].episode)
        assertEquals("Third", e1[0].episodeTitle)
        assertNull(e1[0].count)
        assertEquals("https://p", e1[0].poster)
        // Not repeated.
        assertTrue(LocalReleaseCheck.check(f, ReleaseInfo(null, eps), s1, t1.plus(Duration.ofHours(6))).first.isEmpty())
    }

    @Test
    fun seriesBatchesSeveralAndSkipsOldBackfill() {
        val f = Follow("tt1", "series", "Show")
        val now = Instant.parse("2026-02-01T00:00:00Z")
        val base = LocalReleaseCheck.State(baselined = setOf("tt1"), marks = mapOf("tt1" to Instant.parse("2025-06-01T00:00:00Z").toEpochMilli()))
        val eps = listOf(
            ep(1, 1, "2025-05-01T00:00:00Z"),
            ep(1, 2, "2025-07-01T00:00:00Z"), // after the mark but too old: skipped silently
            ep(2, 1, "2026-01-30T00:00:00Z"),
            ep(2, 2, "2026-01-31T00:00:00Z"),
            ep(2, 3, "2026-02-07T00:00:00Z"), // future
            ep(0, 1, "2026-01-31T00:00:00Z"), // special
            ep(2, 4, null)
        )
        val (events, state) = LocalReleaseCheck.check(f, ReleaseInfo(null, eps), base, now)
        assertEquals(1, events.size)
        assertEquals(2, events[0].count)
        assertEquals(2, events[0].season)
        assertEquals(2, events[0].episode)
        assertEquals(Instant.parse("2026-01-31T00:00:00Z").toEpochMilli(), state.marks["tt1"])
    }

    @Test
    fun movieAlreadyOutNeverNotifies() {
        val f = Follow("tt2", "movie", "Film")
        val now = Instant.parse("2026-03-04T00:00:00Z")
        val (e, s) = LocalReleaseCheck.check(f, ReleaseInfo("2026-03-01T00:00:00Z", emptyList()), LocalReleaseCheck.State(), now)
        assertTrue(e.isEmpty())
        assertTrue(LocalReleaseCheck.check(f, ReleaseInfo("2026-03-01T00:00:00Z", emptyList()), s, now.plus(Duration.ofDays(1))).first.isEmpty())
    }

    @Test
    fun upcomingMovieThenOutNow() {
        val f = Follow("tt2", "movie", "Film")
        val release = "2026-03-10T00:00:00.000Z"
        val info = ReleaseInfo(release, emptyList())
        // Far away: baseline, nothing.
        val (e0, s0) = LocalReleaseCheck.check(f, info, LocalReleaseCheck.State(), Instant.parse("2026-03-01T00:00:00Z"))
        assertTrue(e0.isEmpty())
        // Within 36 h: "upcoming", once.
        val (e1, s1) = LocalReleaseCheck.check(f, info, s0, Instant.parse("2026-03-09T00:00:00Z"))
        assertEquals(listOf(PushPayload.UPCOMING), e1.map { it.kind })
        assertTrue(LocalReleaseCheck.check(f, info, s1, Instant.parse("2026-03-09T06:00:00Z")).first.isEmpty())
        // Out: "movie", once.
        val (e2, s2) = LocalReleaseCheck.check(f, info, s1, Instant.parse("2026-03-10T03:00:00Z"))
        assertEquals(listOf(PushPayload.MOVIE), e2.map { it.kind })
        assertTrue(LocalReleaseCheck.check(f, info, s2, Instant.parse("2026-03-11T03:00:00Z")).first.isEmpty())
        // Unknown date: nothing.
        assertTrue(LocalReleaseCheck.check(Follow("tt3", "movie", "X"), ReleaseInfo(null, emptyList()), s2, Instant.now()).first.isEmpty())
    }

    @Test
    fun stateRoundTripAndRetain() {
        val s = LocalReleaseCheck.State(setOf("tt1", "tt2"), mapOf("tt1" to 5L), setOf("tt2:upcoming", "tt3:out"))
        assertEquals(s, LocalReleaseCheck.State.parse(s.toJson()))
        val r = s.retain(setOf("tt1", "tt3"))
        assertEquals(setOf("tt1"), r.baselined)
        assertEquals(mapOf("tt1" to 5L), r.marks)
        assertEquals(setOf("tt3:out"), r.sent)
        assertEquals(LocalReleaseCheck.State(), LocalReleaseCheck.State.parse("garbage"))
    }

    @Test fun aStremioLinkKeepsItsTypeAndEpisode() {
        fun parse(s: String) = DetailsLink.parseStremio(s)?.let { listOf(it.id, it.type, it.season, it.episode) }
        assertEquals(listOf("tt0903747", "series", null, null), parse("stremio:///detail/series/tt0903747"))
        assertEquals(listOf("tt0903747", "series", 2, 13), parse("stremio:///detail/series/tt0903747/tt0903747:2:13"))
        assertEquals(listOf("tt0903747", "series", 2, 13), parse("stremio:///detail/series/tt0903747/tt0903747%3A2%3A13"))
        assertEquals(listOf("tt0063350", "movie", null, null), parse("stremio:///detail/movie/tt0063350/tt0063350"))
        assertEquals(listOf("tt0063350", null, null, null), parse("stremio://tt0063350"))
        assertNull(DetailsLink.parseStremio("stremio:///board"))
    }

    @Test fun imdbKindsThatAreSeries() {
        assertEquals(listOf("tvSeries", "tvMiniSeries"),
            listOf("movie", "tvMovie", "short", "video", "tvSeries", "tvMiniSeries", "tvEpisode", "").filter(ImdbPosters::isSeriesKind))
    }

    // endregion
}
