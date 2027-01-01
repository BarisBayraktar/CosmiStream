package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktCoreTest {

    // region refs & tokens

    @Test
    fun mediaRefValidation() {
        assertNull(MediaRef.of("jellyfin:abc", "movie"))
        assertNull(MediaRef.of("blender:spring", "movie"))
        val ep = MediaRef.of("tt0903747", "series", 1, 2)!!
        assertTrue(ep.isEpisode)
        assertEquals("tt0903747:1:2", ep.stremioId)
        // A series without an episode is the show itself.
        val show = MediaRef.of("tt0903747", "series")!!
        assertFalse(show.isEpisode)
        assertEquals("tt0903747", show.stremioId)
        assertFalse(MediaRef.of("tt0903747", "series", 1, 0)!!.isEpisode)
        assertEquals("movie", MediaRef.of("tt0111161", "Movie")!!.type)
    }

    @Test
    fun tokensRoundTripAndRefreshWindow() {
        val t = TraktTokens.fromTokenResponse(JSONObject()
            .put("access_token", "a").put("refresh_token", "r").put("expires_in", 86_400).put("created_at", 1_000), 5)!!
        assertEquals(1_000L, t.createdAt)
        assertEquals(87_400L, t.expiresAt)
        assertEquals(t, TraktTokens.fromJson(t.toJson()))
        // 24 h token: refresh within the last 2.4 h.
        assertFalse(t.needsRefresh(1_000L + 70_000L))
        assertTrue(t.needsRefresh(87_400L - 8_000L))
        assertTrue(t.needsRefresh(90_000L))
        // 3-month token: margin capped at one day.
        val long = TraktTokens("a", "r", 0L, 7_776_000L)
        assertFalse(long.needsRefresh(7_776_000L - 90_000L))
        assertTrue(long.needsRefresh(7_776_000L - 80_000L))
        assertNull(TraktTokens.fromJson("{}"))
        assertNull(TraktTokens.fromTokenResponse(JSONObject().put("error", "x"), 0))
    }

    // endregion

    // region PKCE sign-in

    @Test
    fun pkceChallengeMatchesRfc7636Example() {
        // RFC 7636 appendix B.
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", TraktPkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val v = TraktPkce.newVerifier()
        assertEquals(64, v.length)
        assertTrue(v.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertFalse(v == TraktPkce.newVerifier())
        assertEquals(43, TraktPkce.challenge(v).length)
    }

    @Test
    fun authorizeUrl() {
        val url = TraktPkce.authorizeUrl("cid", TraktPkce.REDIRECT, "a.st8", "chal")
        assertEquals("https://trakt.tv/oauth/authorize?response_type=code&client_id=cid" +
            "&redirect_uri=https%3A%2F%2Fbarisbayraktar.codefloe.page%2Fcosmistream%2Ftrakt%2Fcallback%2F" +
            "&state=a.st8&code_challenge=chal&code_challenge_method=S256", url)
        // The bounce page routes by state prefix: a. -> back into the app, t. -> shows the code to type.
        val app = TraktPkce.newState(toApp = true)
        val typed = TraktPkce.newState(toApp = false)
        assertTrue(app.startsWith("a.") && TraktPkce.isAppState(app))
        assertTrue(typed.startsWith("t.") && !TraktPkce.isAppState(typed))
        assertTrue(app.drop(2).all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun callbackChecksState() {
        val ok = TraktPkce.parseCallback("cosmistream://trakt/callback?code=abc123&state=xyz", "xyz")
        assertEquals(TraktCallback.Code("a1"), TraktPkce.parseCallback("cosmistream://trakt/callback?code=a1&state=a.Q-_9", "a.Q-_9"))
        assertEquals(TraktCallback.Code("abc123"), ok)
        assertTrue(TraktPkce.parseCallback("cosmistream://trakt/callback?code=abc123&state=other", "xyz") is TraktCallback.Failed)
        assertTrue(TraktPkce.parseCallback("cosmistream://trakt/callback?code=abc123&state=xyz", null) is TraktCallback.Failed)
        assertTrue(TraktPkce.parseCallback("cosmistream://trakt/callback?error=access_denied&state=xyz", "xyz") is TraktCallback.Failed)
        assertTrue(TraktPkce.parseCallback("cosmistream://trakt/callback?state=xyz", "xyz") is TraktCallback.Failed)
        assertTrue(TraktPkce.isCallback("cosmistream://trakt/callback/?code=1"))
        assertFalse(TraktPkce.isCallback("cosmistream://details/movie/tt1"))
        assertFalse(TraktPkce.isCallback("https://trakt/callback"))
    }

    @Test
    fun typedCodesAndRequests() {
        assertEquals("ab12cd", TraktPkce.cleanTypedCode("  ab12 cd "))
        assertEquals("XYZ", TraktPkce.cleanTypedCode("https://trakt.tv/oauth/authorize/XYZ?code=XYZ&state=1"))
        assertNull(TraktPkce.cleanTypedCode(""))
        assertNull(TraktPkce.cleanTypedCode("a<b>"))
        val tok = TraktPkce.tokenRequest("c", "id", TraktPkce.REDIRECT, "v")
        assertEquals("authorization_code", tok.getString("grant_type"))
        assertEquals("v", tok.getString("code_verifier"))
        assertFalse(tok.has("client_secret"))
        assertEquals(TraktPkce.REDIRECT, tok.getString("redirect_uri"))
        val ref = TraktPkce.refreshRequest("r", "id", TraktPkce.REDIRECT)
        assertEquals("refresh_token", ref.getString("grant_type"))
        assertEquals(TraktPkce.REDIRECT, ref.getString("redirect_uri"))
        assertFalse(ref.has("client_secret"))
        assertEquals(setOf("token", "client_id"), TraktPkce.revokeRequest("t", "id").keySet())
        assertTrue(TraktPkce.tokenError(401, "{\"error\":\"invalid_grant\"}").contains("didn't accept"))
    }

    @Test
    fun pendingAuthRoundTrip() {
        val p = TraktPendingAuth(TraktPkce.newVerifier(), "a.s", TraktPkce.REDIRECT, 1_000L)
        assertEquals(p, TraktPendingAuth.fromJson(p.toJson()))
        assertTrue(p.isFresh(1_000L + 60_000L))
        assertFalse(p.isFresh(1_000L + TraktPkce.PENDING_MAX_AGE_MS + 1))
        assertNull(TraktPendingAuth.fromJson("{\"verifier\":\"short\"}"))
    }

    // endregion

    // region payloads

    @Test
    fun scrobblePayloads() {
        val movie = TraktPayloads.scrobble(MediaRef.of("tt0111161", "movie")!!, 42.123456)
        assertEquals("tt0111161", movie.getJSONObject("movie").getJSONObject("ids").getString("imdb"))
        assertEquals(42.12, movie.getDouble("progress"), 0.0001)
        val ep = TraktPayloads.scrobble(MediaRef.of("tt0903747", "series", 1, 2)!!, 150.0)
        assertEquals("tt0903747", ep.getJSONObject("show").getJSONObject("ids").getString("imdb"))
        assertEquals(1, ep.getJSONObject("episode").getInt("season"))
        assertEquals(2, ep.getJSONObject("episode").getInt("number"))
        assertEquals(100.0, ep.getDouble("progress"), 0.0)
        assertFalse(ep.has("movie"))
    }

    @Test
    fun historyGroupsEpisodesBySeason() {
        val body = TraktPayloads.history(listOf(
            MediaRef.of("tt1", "movie")!!,
            MediaRef.of("tt2", "series", 1, 1)!!,
            MediaRef.of("tt2", "series", 1, 2)!!,
            MediaRef.of("tt2", "series", 2, 1)!!
        ), "2026-01-01T00:00:00Z")
        assertEquals("2026-01-01T00:00:00Z", body.getJSONArray("movies").getJSONObject(0).getString("watched_at"))
        val show = body.getJSONArray("shows").getJSONObject(0)
        val seasons = show.getJSONArray("seasons")
        assertEquals(2, seasons.length())
        assertEquals(2, seasons.getJSONObject(0).getJSONArray("episodes").length())
        assertEquals(2, seasons.getJSONObject(0).getJSONArray("episodes").getJSONObject(1).getInt("number"))
        val removal = TraktPayloads.history(listOf(MediaRef.of("tt1", "movie")!!), null)
        assertFalse(removal.getJSONArray("movies").getJSONObject(0).has("watched_at"))
    }

    @Test
    fun watchlistAndRatingPayloads() {
        val wl = TraktPayloads.watchlist(listOf("tt1" to "movie", "tt2" to "series"))
        assertEquals(1, wl.getJSONArray("movies").length())
        assertEquals("tt2", wl.getJSONArray("shows").getJSONObject(0).getJSONObject("ids").getString("imdb"))
        assertEquals(8, TraktPayloads.rating(MediaRef.of("tt1", "movie")!!, 8).getJSONArray("movies").getJSONObject(0).getInt("rating"))
        assertEquals(10, TraktPayloads.rating(MediaRef.of("tt2", "series")!!, 12).getJSONArray("shows").getJSONObject(0).getInt("rating"))
        val ep = TraktPayloads.rating(MediaRef.of("tt2", "series", 3, 4)!!, 7)
        val e = ep.getJSONArray("shows").getJSONObject(0).getJSONArray("seasons").getJSONObject(0)
        assertEquals(3, e.getInt("number"))
        assertEquals(7, e.getJSONArray("episodes").getJSONObject(0).getInt("rating"))
        assertFalse(TraktPayloads.rating(MediaRef.of("tt1", "movie")!!, null).getJSONArray("movies").getJSONObject(0).has("rating"))
        assertEquals("2026-12-21T10:00:00Z", TraktPayloads.isoNow(1_797_847_200_500L))
    }

    // endregion

    // region parsing

    private fun ids(imdb: String?) = JSONObject().put("ids", JSONObject().put("trakt", 1).put("imdb", imdb ?: JSONObject.NULL))

    @Test
    fun parsesWatched() {
        val movies = JSONArray().put(JSONObject().put("movie", ids("tt1"))).put(JSONObject().put("movie", ids(null)))
        assertEquals(setOf("tt1"), TraktParse.watchedMovies(movies))
        val shows = JSONArray().put(JSONObject().put("last_watched_at", "2026-01-02T00:00:00.000Z")
            .put("show", ids("tt2").put("title", "Show"))
            .put("seasons", JSONArray().put(JSONObject().put("number", 1)
                .put("episodes", JSONArray().put(JSONObject().put("number", 1)).put(JSONObject().put("number", 2)))))
        )
        val parsed = TraktParse.watchedShows(shows)
        assertEquals(setOf(TraktWatched.epKey(1, 1), TraktWatched.epKey(1, 2)), parsed.episodes["tt2"])
        assertEquals("Show", parsed.titles["tt2"])
        assertTrue(parsed.lastWatched.getValue("tt2") > 0L)
        val w = TraktWatched(setOf("tt1"), parsed.episodes, parsed.lastWatched)
        assertTrue(w.isWatched(MediaRef.of("tt1", "movie")!!))
        assertTrue(w.isWatched(MediaRef.of("tt2", "series", 1, 2)!!))
        assertFalse(w.isWatched(MediaRef.of("tt2", "series", 1, 3)!!))
    }

    @Test
    fun parsesPlaybackWatchlistAndProgress() {
        val playback = JSONArray()
            .put(JSONObject().put("type", "movie").put("progress", 12.5).put("paused_at", "2026-01-01T00:00:00.000Z")
                .put("movie", ids("tt1").put("title", "Film")))
            .put(JSONObject().put("type", "episode").put("progress", 50).put("paused_at", "2026-02-01T00:00:00.000Z")
                .put("episode", JSONObject().put("season", 2).put("number", 3).put("title", "Ep"))
                .put("show", ids("tt2").put("title", "Show")))
        val p = TraktParse.playback(playback)
        assertEquals(listOf("tt2:2:3", "tt1"), p.map { it.ref.stremioId })
        assertEquals("Ep", p[0].episodeTitle)

        val wl = TraktParse.watchlist(JSONArray()
            .put(JSONObject().put("type", "movie").put("movie", ids("tt1").put("title", "Film").put("year", 2001)))
            .put(JSONObject().put("type", "show").put("show", ids("tt2").put("title", "Show")))
            .put(JSONObject().put("type", "season").put("season", ids("tt3"))))
        assertEquals(listOf(TraktListItem("tt1", "movie", "Film", 2001), TraktListItem("tt2", "series", "Show", 0)), wl)

        val next = TraktParse.nextEpisode("tt2", "Show", JSONObject().put("next_episode",
            JSONObject().put("season", 1).put("number", 4).put("title", "Four")), 5L)!!
        assertEquals("tt2:1:4", next.ref.stremioId)
        assertNull(TraktParse.nextEpisode("tt2", "Show", JSONObject().put("next_episode", JSONObject.NULL), 5L))
        assertEquals("me", TraktParse.username(JSONObject().put("user", JSONObject().put("username", "me"))))
        assertEquals(2_000L, TraktParse.retryAfterMs("2"))
        assertEquals(10_000L, TraktParse.retryAfterMs(null))
    }

    // endregion

    // region watchlist merge

    @Test
    fun firstMergeIsAUnion() {
        val m = TraktWatchlistSync.merge(setOf("a", "b"), setOf("b", "c"), null)
        assertEquals(setOf("c"), m.addToLibrary)
        assertEquals(setOf("a"), m.addToTrakt)
        assertTrue(m.removeFromLibrary.isEmpty() && m.removeFromTrakt.isEmpty())
        assertEquals(setOf("a", "b", "c"), m.snapshot)
    }

    @Test
    fun laterMergesCarryRemovalsBothWays() {
        val base = setOf("a", "b", "c")
        // Library removed a, added d; Trakt removed b, added e.
        val m = TraktWatchlistSync.merge(local = setOf("b", "c", "d"), remote = setOf("a", "c", "e"), base = base)
        assertEquals(setOf("e"), m.addToLibrary)
        assertEquals(setOf("b"), m.removeFromLibrary)
        assertEquals(setOf("d"), m.addToTrakt)
        assertEquals(setOf("a"), m.removeFromTrakt)
        assertEquals(setOf("c", "d", "e"), m.snapshot)
        // Nothing changed: nothing to do.
        val same = TraktWatchlistSync.merge(base, base, base)
        assertTrue(same.addToLibrary.isEmpty() && same.addToTrakt.isEmpty() && same.removeFromLibrary.isEmpty() && same.removeFromTrakt.isEmpty())
        // Removed on both sides: no work, gone from the snapshot.
        assertEquals(setOf("b", "c"), TraktWatchlistSync.merge(setOf("b", "c"), setOf("b", "c"), base).snapshot)
    }

    // The caller's part of a sync, as CosmiStreamActivity and Trakt do it: merge, push, store the base.
    private class Side(var library: Set<String>, var trakt: Set<String>, var stored: String? = null) {
        var queue = emptyList<TraktQueuedOp>()

        fun sync(untyped: Set<String> = emptySet()): WatchlistMerge {
            val remote = TraktWatchlistSync.applyQueued(trakt.map { TraktListItem(it, "movie", it, 0) }, queue)
                .map { it.imdb }.toSet()
            val base = TraktWatchlistSync.decodeBase(stored)
            val m = TraktWatchlistSync.merge(library, remote, base)
            library = library + m.addToLibrary - m.removeFromLibrary
            stored = TraktWatchlistSync.encodeBase(
                TraktWatchlistSync.nextBase(trakt, m.snapshot - (m.addToTrakt intersect untyped), base))
            return m
        }

        fun queue(path: String, vararg ids: String) {
            queue = queue + TraktQueuedOp(path, TraktPayloads.watchlist(ids.map { it to "movie" }).toString(), 0)
        }
    }

    @Test
    fun refusedOrNotFoundPushesNeverRemoveFromTheLibrary() {
        // First sync over the account limit (420): nothing reaches Trakt, nothing may be lost, ever.
        val side = Side(library = setOf("tt1", "tt2"), trakt = setOf("tt3"))
        repeat(3) {
            val m = side.sync()
            assertEquals(setOf("tt1", "tt2"), m.addToTrakt)
            assertTrue(m.removeFromLibrary.isEmpty())
        }
        assertEquals(setOf("tt1", "tt2", "tt3"), side.library)
        assertEquals(setOf("tt3"), TraktWatchlistSync.decodeBase(side.stored))
        // 201 with tt2 in not_found: only tt1 shows up on Trakt.
        side.trakt = setOf("tt1", "tt3")
        assertTrue(side.sync().removeFromLibrary.isEmpty())
        assertTrue(side.sync().removeFromLibrary.isEmpty())
        assertEquals(setOf("tt1", "tt2", "tt3"), side.library)
        // What Trakt did list can be removed there and then leaves the Library.
        side.trakt = setOf("tt3")
        assertEquals(setOf("tt1"), side.sync().removeFromLibrary)
    }

    @Test
    fun queuedPushCountsAsDoneButNotAsSeen() {
        val side = Side(library = setOf("tt1"), trakt = emptySet(), stored = TraktWatchlistSync.encodeBase(emptySet()))
        side.queue("/sync/watchlist", "tt1") // POST can't get through, GETs work
        repeat(2) {
            val m = side.sync()
            assertTrue(m.removeFromLibrary.isEmpty())
            assertTrue(m.addToTrakt.isEmpty()) // not queued a second time
        }
        side.queue = emptyList() // dropped: refused
        assertEquals(setOf("tt1"), side.sync().addToTrakt)
        assertEquals(setOf("tt1"), side.library)
    }

    @Test
    fun titleThatCouldNotBePushedIsKept() {
        // Offline type lookup: the title stays unpushed.
        val side = Side(library = setOf("tt1"), trakt = emptySet())
        side.sync(untyped = setOf("tt1"))
        assertTrue(side.sync(untyped = setOf("tt1")).removeFromLibrary.isEmpty())
        assertEquals(setOf("tt1"), side.library)
    }

    @Test
    fun removalWhileOfflineDoesNotComeBack() {
        val both = setOf("tt1", "tt2")
        val side = Side(library = setOf("tt2"), trakt = both, stored = TraktWatchlistSync.encodeBase(both))
        side.queue("/sync/watchlist/remove", "tt1")
        repeat(2) { assertTrue(side.sync().addToLibrary.isEmpty()) }
        // Refused after all: the base still has it, so the removal is tried again rather than undone.
        side.queue = emptyList()
        val m = side.sync()
        assertTrue(m.addToLibrary.isEmpty())
        assertEquals(setOf("tt1"), m.removeFromTrakt)
        assertEquals(setOf("tt2"), side.library)
    }

    @Test
    fun baseWrittenBy073IsOnlyUsedAsAUnion() {
        // 0.7.3 stored a bare array that could list titles Trakt never accepted.
        assertNull(TraktWatchlistSync.decodeBase("[\"tt1\",\"tt2\"]"))
        val side = Side(library = setOf("tt1", "tt2"), trakt = setOf("tt3"), stored = "[\"tt1\",\"tt2\",\"tt3\"]")
        val m = side.sync()
        assertTrue(m.removeFromLibrary.isEmpty() && m.removeFromTrakt.isEmpty())
        assertEquals(setOf("tt1", "tt2", "tt3"), side.library)
        assertEquals(setOf("tt3"), TraktWatchlistSync.decodeBase(side.stored))
    }

    @Test
    fun queuedHistoryStaysOnTopOfAFetch() {
        fun op(path: String, vararg refs: MediaRef) = TraktQueuedOp(path,
            TraktPayloads.history(refs.toList(), if (path.endsWith("remove")) null else "2026-01-01T00:00:00Z").toString(), 0)
        val fetched = TraktWatched(setOf("tt1"), mapOf("tt9" to setOf(TraktWatched.epKey(1, 1))), emptyMap())
        val w = fetched.withQueued(listOf(
            op("/sync/history", MediaRef.of("tt2", "movie")!!, MediaRef.of("tt9", "series", 1, 2)!!),
            op("/sync/history/remove", MediaRef.of("tt1", "movie")!!, MediaRef.of("tt9", "series", 1, 1)!!)
        ))
        assertEquals(setOf("tt2"), w.movies)
        assertEquals(setOf(TraktWatched.epKey(1, 2)), w.episodes["tt9"])
        assertNull(fetched.withQueued(listOf(op("/sync/history/remove", MediaRef.of("tt9", "series")!!))).episodes["tt9"])
    }

    @Test
    fun responsesAreReadWithABound() {
        val bytes = ByteArray(100_000) { 1 }
        assertEquals(100_000, bytes.inputStream().readCapped(100_000).size)
        assertEquals(10, bytes.inputStream().readCapped(10, truncate = true).size)
        assertTrue(runCatching { bytes.inputStream().readCapped(99_999) }.isFailure)
    }

    // endregion

    // region queue

    @Test
    fun queueRoundTripAndFiltering() {
        val now = 10_000_000_000L
        val ops = listOf(
            TraktQueuedOp("/sync/history", "{\"movies\":[]}", now),
            TraktQueuedOp("/scrobble/start", "{}", now),
            TraktQueuedOp("/sync/watchlist", "{\"movies\":[]}", now - TraktQueue.MAX_AGE_MS - 1)
        )
        val decoded = TraktQueue.decode(TraktQueue.encode(ops), now)
        assertEquals(listOf(ops[0]), decoded)
        assertTrue(TraktQueue.decode("garbage", now).isEmpty())
    }

    @Test
    fun queueKeepsOnlyLatestPausePerTitle() {
        val ref = MediaRef.of("tt1", "movie")!!
        val other = MediaRef.of("tt2", "series", 1, 1)!!
        var q = emptyList<TraktQueuedOp>()
        q = TraktQueue.add(q, TraktQueue.forScrobble("pause", ref, 10.0, 1)!!)
        q = TraktQueue.add(q, TraktQueue.forScrobble("pause", other, 20.0, 2)!!)
        q = TraktQueue.add(q, TraktQueue.forScrobble("stop", ref, 30.0, 3)!!)
        assertEquals(2, q.size)
        assertEquals(30.0, JSONObject(q.last().body).getDouble("progress"), 0.0)
        // Finished: history dated when it happened; start: nothing.
        val done = TraktQueue.forScrobble("stop", ref, 95.0, 1_797_847_200_000L)!!
        assertEquals("/sync/history", done.path)
        assertEquals("2026-12-21T10:00:00Z", JSONObject(done.body).getJSONArray("movies").getJSONObject(0).getString("watched_at"))
        assertNull(TraktQueue.forScrobble("start", ref, 5.0, 1))
        assertNull(TraktQueue.forScrobble("pause", ref, 0.2, 1))
        // Only known write endpoints are queued.
        assertEquals(q, TraktQueue.add(q, TraktQueuedOp("/oauth/token", "{}", 1)))
    }

    @Test
    fun queueIsCapped() {
        var q = emptyList<TraktQueuedOp>()
        repeat(TraktQueue.MAX_OPS + 20) { i -> q = TraktQueue.add(q, TraktQueuedOp("/sync/history", "{\"i\":$i}", i.toLong())) }
        assertEquals(TraktQueue.MAX_OPS, q.size)
        assertEquals("{\"i\":${TraktQueue.MAX_OPS + 19}}", q.last().body)
    }

    // endregion

    @Test
    fun deviceSignIn() {
        val o = JSONObject().put("device_code", "d").put("user_code", "ABS95NFU")
            .put("verification_url", "https://auth.trakt.tv/activate").put("expires_in", 600).put("interval", 6)
        val c = TraktDeviceCode.fromResponse(o, 1_000L)!!
        assertEquals("https://auth.trakt.tv/activate/ABS95NFU", c.scanUrl)
        assertEquals(6_000L, c.intervalMs)
        assertEquals(601_000L, c.expiresAtMs)
        assertNull(TraktDeviceCode.fromResponse(JSONObject(o.toString()).put("verification_url", "https://trakt.tv.example/activate"), 0))
        assertEquals(TraktDeviceCode.Answer.WAITING, TraktDeviceCode.answer(400))
        assertEquals(TraktDeviceCode.Answer.DENIED, TraktDeviceCode.answer(418))
        assertEquals(TraktDeviceCode.Answer.UNSUPPORTED, TraktDeviceCode.answer(401))
        assertEquals(TraktDeviceCode.Answer.RETRY, TraktDeviceCode.answer(503))
    }
}
