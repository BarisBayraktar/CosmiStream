package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.format.DateTimeFormatter

/*
 * Pure (Android-free apart from org.json) Trakt logic: OAuth authorization code + PKCE helpers, token expiry,
 * request payloads (scrobble, history, watchlist, ratings), response parsing (watched, playback, watchlist,
 * show progress), the watchlist <-> Library merge and the small offline queue. Covered by TraktCoreTest.
 */

/** A playable thing Trakt (and subtitle add-ons) know by IMDb id: a movie, or one episode of a show. */
internal data class MediaRef(
    val imdb: String,
    /** "movie" or "series" (Stremio types). */
    val type: String,
    val season: Int? = null,
    val episode: Int? = null,
    val title: String = ""
) {
    val isEpisode: Boolean get() = type == "series" && season != null && episode != null
    /** Stremio video id: "tt…" for movies, "tt…:S:E" for episodes. */
    val stremioId: String get() = if (isEpisode) "$imdb:$season:$episode" else imdb

    companion object {
        private val IMDB = Regex("""tt\d{1,12}""")
        fun isImdb(id: String?): Boolean = id != null && IMDB.matches(id)

        /** A ref for [imdb] (null unless it is an IMDb id); episodes need a positive episode number. */
        fun of(imdb: String?, type: String, season: Int? = null, episode: Int? = null, title: String = ""): MediaRef? {
            if (!isImdb(imdb)) return null
            val series = type == "series"
            val ep = if (series && season != null && season >= 0 && episode != null && episode > 0) season to episode else null
            return MediaRef(imdb!!, if (series) "series" else "movie", ep?.first, ep?.second, title)
        }
    }
}

/** OAuth tokens; [expiresAt] / [createdAt] in epoch seconds. */
internal data class TraktTokens(val access: String, val refresh: String, val createdAt: Long, val expiresAt: Long) {
    /** Refresh a little before the token runs out (10 % of its lifetime, at least 10 minutes, at most a day). */
    fun needsRefresh(nowSec: Long): Boolean {
        val lifetime = (expiresAt - createdAt).coerceAtLeast(0L)
        val margin = (lifetime / 10).coerceIn(600L, 86_400L)
        return nowSec >= expiresAt - margin
    }

    fun toJson(): String = JSONObject().put("access", access).put("refresh", refresh)
        .put("created", createdAt).put("expires", expiresAt).toString()

    companion object {
        fun fromJson(raw: String?): TraktTokens? {
            if (raw.isNullOrBlank()) return null
            val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            val access = o.optString("access")
            if (access.isBlank()) return null
            return TraktTokens(access, o.optString("refresh"), o.optLong("created"), o.optLong("expires"))
        }

        /** `{access_token, refresh_token, expires_in, created_at}` from POST /oauth/token. */
        fun fromTokenResponse(o: JSONObject, nowSec: Long): TraktTokens? {
            val access = o.optString("access_token")
            if (access.isBlank()) return null
            val created = o.optLong("created_at", 0L).takeIf { it > 0L } ?: nowSec
            val expiresIn = o.optLong("expires_in", 0L).takeIf { it > 0L } ?: 86_400L
            return TraktTokens(access, o.optString("refresh_token"), created, created + expiresIn)
        }
    }
}

/** A device sign-in: [userCode] is approved at [verifyUrl] on a phone while the app asks with [deviceCode]. */
internal class TraktDeviceCode(val deviceCode: String, val userCode: String, val verifyUrl: String, val intervalMs: Long, val expiresAtMs: Long) {
    /** The page with the code filled in, for the QR code. */
    val scanUrl: String get() = verifyUrl.trimEnd('/') + "/" + userCode

    enum class Answer { SIGNED_IN, WAITING, SLOW_DOWN, EXPIRED, DENIED, UNSUPPORTED, RETRY }

    companion object {
        /** `{device_code, user_code, verification_url, expires_in, interval}` from POST /oauth/device/code. */
        fun fromResponse(o: JSONObject, nowMs: Long): TraktDeviceCode? {
            val device = o.optString("device_code")
            val user = o.optString("user_code")
            val url = o.optString("verification_url")
            if (device.isBlank() || !Regex("[A-Za-z0-9-]{4,16}").matches(user)) return null
            if (!Regex("""https://([a-z0-9-]+\.)*trakt\.tv/[^\s]*""").matches(url)) return null
            return TraktDeviceCode(device, user, url, o.optLong("interval", 5L).coerceIn(1L, 60L) * 1000L,
                nowMs + o.optLong("expires_in", 600L).coerceIn(30L, 3600L) * 1000L)
        }

        /** What the status of POST /oauth/device/token means. */
        fun answer(httpCode: Int): Answer = when (httpCode) {
            in 200..299 -> Answer.SIGNED_IN
            400 -> Answer.WAITING
            404, 409, 410 -> Answer.EXPIRED
            418 -> Answer.DENIED
            429 -> Answer.SLOW_DOWN
            in 400..499 -> Answer.UNSUPPORTED // such as 401 / 403: this API app needs the typed code
            else -> Answer.RETRY
        }
    }
}

/** A sign-in started in the browser, kept until Trakt sends the code back. [createdAt] in epoch ms. */
internal data class TraktPendingAuth(val verifier: String, val state: String, val redirectUri: String, val createdAt: Long) {
    fun isFresh(nowMs: Long): Boolean = nowMs - createdAt in 0..TraktPkce.PENDING_MAX_AGE_MS

    fun toJson(): String = JSONObject().put("verifier", verifier).put("state", state).put("redirect", redirectUri)
        .put("at", createdAt).toString()

    companion object {
        fun fromJson(raw: String?): TraktPendingAuth? {
            val o = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
            val v = o.optString("verifier")
            val s = o.optString("state")
            val r = o.optString("redirect")
            if (v.length < 43 || s.isBlank() || r.isBlank()) return null
            return TraktPendingAuth(v, s, r, o.optLong("at"))
        }
    }
}

/** What came back to `cosmistream://trakt/callback`. */
internal sealed class TraktCallback {
    data class Code(val code: String) : TraktCallback()
    data class Failed(val message: String) : TraktCallback()
}

/**
 * OAuth 2.0 authorization code + PKCE (S256) for Trakt, without a client secret. Trakt only allows https redirects, so
 * every sign-in uses the static bounce page [REDIRECT] (as redirect_uri for authorize, token and refresh). The page looks
 * at the `state` prefix: `a.…` -> forwards to [APP_CALLBACK] (this device's browser), `t.…` -> shows the code for the
 * user to type in (Android TV / another device).
 */
internal object TraktPkce {
    const val AUTHORIZE_URL = "https://trakt.tv/oauth/authorize"
    const val REDIRECT = "https://barisbayraktar.codefloe.page/cosmistream/trakt/callback/"
    const val APP_CALLBACK = "cosmistream://trakt/callback"
    private const val STATE_APP = "a."
    private const val STATE_TYPED = "t."
    const val PENDING_MAX_AGE_MS = 30L * 60 * 1000

    private fun b64url(bytes: ByteArray): String = Base64Compat.encodeUrlNoPad(bytes)

    /** RFC 7636 code verifier: 64 unreserved characters (48 random bytes, base64url). */
    fun newVerifier(random: SecureRandom = SecureRandom()): String = b64url(ByteArray(48).also { random.nextBytes(it) })

    /** Random state with the bounce page's routing prefix: [toApp] -> back into the app, else the code is shown to type in. */
    fun newState(toApp: Boolean, random: SecureRandom = SecureRandom()): String =
        (if (toApp) STATE_APP else STATE_TYPED) + b64url(ByteArray(18).also { random.nextBytes(it) })

    fun isAppState(state: String): Boolean = state.startsWith(STATE_APP)

    /** S256 challenge: base64url(sha256(ascii(verifier))) without padding. */
    fun challenge(verifier: String): String =
        b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun authorizeUrl(clientId: String, redirectUri: String, state: String, challenge: String): String =
        "$AUTHORIZE_URL?response_type=code&client_id=${enc(clientId)}&redirect_uri=${enc(redirectUri)}" +
            "&state=${enc(state)}&code_challenge=${enc(challenge)}&code_challenge_method=S256"

    fun isCallback(uri: String?): Boolean {
        val u = uri?.let { runCatching { URI(it) }.getOrNull() } ?: return false
        return u.scheme.equals("cosmistream", ignoreCase = true) && u.host.equals("trakt", ignoreCase = true) &&
            u.path.orEmpty().trimEnd('/') == "/callback"
    }

    private fun query(u: URI): Map<String, String> = u.rawQuery.orEmpty().split('&').mapNotNull { kv ->
        val i = kv.indexOf('=')
        if (i <= 0) null else kv.substring(0, i) to runCatching { URLDecoder.decode(kv.substring(i + 1), "UTF-8") }.getOrDefault("")
    }.toMap()

    /** Checks `state` against the pending sign-in ([expectedState]) and returns the code or why it can't be used. */
    fun parseCallback(uri: String?, expectedState: String?): TraktCallback {
        if (!isCallback(uri)) return TraktCallback.Failed("Not a Trakt sign-in link")
        val q = query(URI(uri!!))
        q["error"]?.let { err ->
            return TraktCallback.Failed(if (err == "access_denied") "Sign-in was declined on Trakt." else "Trakt sign-in failed ($err).")
        }
        if (expectedState.isNullOrEmpty()) return TraktCallback.Failed("This sign-in link has expired. Start signing in again.")
        if (q["state"] != expectedState) return TraktCallback.Failed("This sign-in link doesn't match the sign-in started here. Start again.")
        val code = q["code"]?.trim().orEmpty()
        return if (code.isEmpty()) TraktCallback.Failed("Trakt didn't send a sign-in code.") else TraktCallback.Code(code)
    }

    /** A code typed / pasted from Trakt's page: plain code, or a pasted URL with `code=`. */
    fun cleanTypedCode(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        Regex("""[?&]code=([^&\s]+)""").find(t)?.let { return URLDecoder.decode(it.groupValues[1], "UTF-8") }
        return t.filterNot { it.isWhitespace() }.takeIf { it.length in 4..256 && it.all { c -> c.isLetterOrDigit() || c in "-_.~" } }
    }

    fun tokenRequest(code: String, clientId: String, redirectUri: String, verifier: String): JSONObject = JSONObject()
        .put("code", code).put("client_id", clientId).put("redirect_uri", redirectUri)
        .put("code_verifier", verifier).put("grant_type", "authorization_code")

    fun refreshRequest(refreshToken: String, clientId: String, redirectUri: String): JSONObject = JSONObject()
        .put("refresh_token", refreshToken).put("client_id", clientId).put("redirect_uri", redirectUri)
        .put("grant_type", "refresh_token")

    fun revokeRequest(token: String, clientId: String): JSONObject = JSONObject().put("token", token).put("client_id", clientId)

    /** User-facing text for a failed POST /oauth/token. */
    fun tokenError(httpCode: Int, body: String?): String {
        val err = body?.let { runCatching { JSONObject(it) }.getOrNull() }
        val desc = err?.optString("error_description")?.takeIf { it.isNotBlank() } ?: err?.optString("error")?.takeIf { it.isNotBlank() }
        return when {
            httpCode == 401 || err?.optString("error") == "invalid_grant" -> "Trakt didn't accept that code (it may be used or expired). Start again."
            desc != null -> "Trakt sign-in failed: $desc"
            else -> "Trakt sign-in failed (HTTP $httpCode)."
        }
    }
}

/** Builds Trakt request bodies. */
internal object TraktPayloads {
    private fun ids(imdb: String) = JSONObject().put("ids", JSONObject().put("imdb", imdb))

    /** /scrobble/start|pause|stop: `{movie:{ids}}` or `{show:{ids}, episode:{season, number}}` plus progress (0–100). */
    fun scrobble(ref: MediaRef, progress: Double): JSONObject {
        val o = JSONObject()
        if (ref.isEpisode) {
            o.put("show", ids(ref.imdb))
            o.put("episode", JSONObject().put("season", ref.season).put("number", ref.episode))
        } else {
            o.put("movie", ids(ref.imdb))
        }
        o.put("progress", Math.round(progress.coerceIn(0.0, 100.0) * 100.0) / 100.0)
        return o
    }

    /**
     * /sync/history (add, with [watchedAt] ISO instants) or /sync/history/remove ([watchedAt] null). Movies and whole shows
     * go by ids; episodes are grouped under their show and season.
     */
    fun history(refs: List<MediaRef>, watchedAt: String?): JSONObject {
        val movies = JSONArray()
        val wholeShows = LinkedHashMap<String, JSONObject>()
        val episodes = LinkedHashMap<String, LinkedHashMap<Int, JSONArray>>()
        for (r in refs) {
            when {
                r.type == "movie" -> movies.put(ids(r.imdb).apply { watchedAt?.let { put("watched_at", it) } })
                r.isEpisode -> {
                    val ep = JSONObject().put("number", r.episode)
                    watchedAt?.let { ep.put("watched_at", it) }
                    episodes.getOrPut(r.imdb) { LinkedHashMap() }.getOrPut(r.season!!) { JSONArray() }.put(ep)
                }
                else -> wholeShows[r.imdb] = ids(r.imdb).apply { watchedAt?.let { put("watched_at", it) } }
            }
        }
        val shows = JSONArray()
        wholeShows.values.forEach { shows.put(it) }
        for ((imdb, seasons) in episodes) {
            val arr = JSONArray()
            for ((s, eps) in seasons) arr.put(JSONObject().put("number", s).put("episodes", eps))
            shows.put(ids(imdb).put("seasons", arr))
        }
        return JSONObject().put("movies", movies).put("shows", shows)
    }

    /** /sync/watchlist and /sync/watchlist/remove: (imdb, "movie" | "series") pairs. */
    fun watchlist(items: List<Pair<String, String>>): JSONObject {
        val movies = JSONArray()
        val shows = JSONArray()
        for ((imdb, type) in items) if (type == "series") shows.put(ids(imdb)) else movies.put(ids(imdb))
        return JSONObject().put("movies", movies).put("shows", shows)
    }

    /** /sync/ratings ([rating] 1–10) or /sync/ratings/remove ([rating] null) for a movie, show or episode. */
    fun rating(ref: MediaRef, rating: Int?): JSONObject {
        fun withRating(o: JSONObject) = o.apply { rating?.let { put("rating", it.coerceIn(1, 10)) } }
        return when {
            ref.type == "movie" -> JSONObject().put("movies", JSONArray().put(withRating(ids(ref.imdb))))
            ref.isEpisode -> JSONObject().put("shows", JSONArray().put(ids(ref.imdb).put("seasons", JSONArray().put(
                JSONObject().put("number", ref.season).put("episodes", JSONArray().put(withRating(JSONObject().put("number", ref.episode))))))))
            else -> JSONObject().put("shows", JSONArray().put(withRating(ids(ref.imdb))))
        }
    }

    fun isoNow(nowMs: Long): String = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(nowMs - nowMs % 1000))
}

/** One item of the user's Trakt watchlist. */
internal data class TraktListItem(val imdb: String, val type: String, val title: String, val year: Int)

/** A resume point (/sync/playback) or a next episode to watch ("Up next" on Home). */
internal data class TraktUpNext(
    val ref: MediaRef,
    /** Show / movie title. */
    val title: String,
    val episodeTitle: String?,
    /** 0–100; 0 for a next episode that hasn't been started. */
    val progress: Double,
    /** Epoch ms of the last activity, for ordering. */
    val updated: Long
)

/** A movie or show from the user's watched history, with title/year/timestamp for instant Library display. */
internal data class TraktHistoryItem(
    val imdb: String,
    /** "movie" or "series" (Stremio types). */
    val type: String,
    val title: String,
    val year: Int,
    val lastWatchedAt: Long,
    val watchedEpisodes: Int = 1
)

/** Watched state imported from Trakt. Episodes are encoded with [epKey]. */
internal data class TraktWatched(
    val movies: Set<String>,
    val episodes: Map<String, Set<Int>>,
    val showsLastWatched: Map<String, Long>,
    val history: List<TraktHistoryItem> = emptyList()
) {
    fun isWatched(ref: MediaRef): Boolean =
        if (ref.isEpisode) episodes[ref.imdb]?.contains(epKey(ref.season!!, ref.episode!!)) == true else ref.imdb in movies

    /** With history writes Trakt hasn't received yet applied on top, so a fetch doesn't take local marks back. */
    fun withQueued(ops: List<TraktQueuedOp>): TraktWatched {
        val m = LinkedHashSet(movies)
        val eps = LinkedHashMap<String, MutableSet<Int>>()
        for ((id, set) in episodes) eps[id] = LinkedHashSet(set)
        for (op in ops) {
            val add = when (op.path) {
                "/sync/history" -> true
                "/sync/history/remove" -> false
                else -> continue
            }
            val body = runCatching { JSONObject(op.body) }.getOrNull() ?: continue
            for ((id, _) in TraktBodies.items(body, "movies")) if (add) m += id else m -= id
            for ((id, show) in TraktBodies.items(body, "shows")) {
                val seasons = show.optJSONArray("seasons")
                if (seasons == null) {
                    if (!add) eps.remove(id)
                    continue
                }
                for (s in 0 until seasons.length()) {
                    val season = seasons.optJSONObject(s) ?: continue
                    val list = season.optJSONArray("episodes") ?: continue
                    for (e in 0 until list.length()) {
                        val key = epKey(season.optInt("number"), list.optJSONObject(e)?.optInt("number") ?: continue)
                        if (add) eps.getOrPut(id) { LinkedHashSet() } += key else eps[id]?.remove(key)
                    }
                }
            }
        }
        return TraktWatched(m, eps, showsLastWatched, history)
    }

    companion object {
        val EMPTY = TraktWatched(emptySet(), emptyMap(), emptyMap(), emptyList())
        fun epKey(season: Int, episode: Int): Int = season * 10_000 + episode
    }
}

internal object TraktParse {
    private fun imdbOf(o: JSONObject?): String? = o?.optJSONObject("ids")?.optString("imdb")?.takeIf { MediaRef.isImdb(it) }

    fun instantMs(iso: String?): Long = if (iso.isNullOrBlank()) 0L else runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)

    /** GET /sync/watched/movies -> IMDb ids. */
    fun watchedMovies(arr: JSONArray?): Set<String> {
        val out = LinkedHashSet<String>()
        if (arr == null) return out
        for (i in 0 until arr.length()) imdbOf(arr.optJSONObject(i)?.optJSONObject("movie"))?.let { out += it }
        return out
    }

    /** GET /sync/watched/movies -> detailed history entries with title, year, and lastWatchedAt. */
    fun watchedMoviesHistory(arr: JSONArray?): List<TraktHistoryItem> {
        val map = LinkedHashMap<String, TraktHistoryItem>()
        if (arr == null) return emptyList()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val m = o.optJSONObject("movie") ?: continue
            val imdb = imdbOf(m) ?: continue
            val at = instantMs(o.optString("last_watched_at"))
            val title = m.optString("title").ifBlank { imdb }
            val year = m.optInt("year", 0)
            val prev = map[imdb]
            if (prev == null || at >= prev.lastWatchedAt) {
                map[imdb] = TraktHistoryItem(imdb, "movie", title, year, at, 1)
            }
        }
        return map.values.sortedByDescending { it.lastWatchedAt }
    }

    /** GET /sync/watched/shows -> episodes, last watched, title and year per show IMDb id. */
    fun watchedShows(arr: JSONArray?): WatchedShows {
        val eps = LinkedHashMap<String, MutableSet<Int>>()
        val last = LinkedHashMap<String, Long>()
        val titles = LinkedHashMap<String, String>()
        val years = LinkedHashMap<String, Int>()
        if (arr == null) return WatchedShows(eps, last, titles, years)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val show = o.optJSONObject("show") ?: continue
            val imdb = imdbOf(show) ?: continue
            val set = eps.getOrPut(imdb) { LinkedHashSet() }
            titles[imdb] = show.optString("title").ifBlank { titles[imdb].orEmpty() }
            val yr = show.optInt("year", 0)
            if (yr > 0) years[imdb] = yr
            last[imdb] = maxOf(last[imdb] ?: 0L, instantMs(o.optString("last_watched_at")))
            val seasons = o.optJSONArray("seasons") ?: continue
            for (s in 0 until seasons.length()) {
                val so = seasons.optJSONObject(s) ?: continue
                val sn = so.optInt("number", -1)
                val list = so.optJSONArray("episodes") ?: continue
                for (e in 0 until list.length()) {
                    val en = list.optJSONObject(e)?.optInt("number", -1) ?: -1
                    if (sn >= 0 && en > 0) set += TraktWatched.epKey(sn, en)
                }
            }
        }
        return WatchedShows(eps, last, titles, years)
    }

    class WatchedShows(
        val episodes: Map<String, Set<Int>>,
        val lastWatched: Map<String, Long>,
        val titles: Map<String, String>,
        val years: Map<String, Int> = emptyMap()
    ) {
        fun toHistoryItems(): List<TraktHistoryItem> = episodes.keys.map { imdb ->
            TraktHistoryItem(
                imdb = imdb,
                type = "series",
                title = titles[imdb]?.ifBlank { imdb } ?: imdb,
                year = years[imdb] ?: 0,
                lastWatchedAt = lastWatched[imdb] ?: 0L,
                watchedEpisodes = episodes[imdb]?.size ?: 0
            )
        }.sortedByDescending { it.lastWatchedAt }
    }

    /** GET /sync/playback -> resume points (movies and episodes with an IMDb id), newest first. */
    fun playback(arr: JSONArray?): List<TraktUpNext> {
        val out = ArrayList<TraktUpNext>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val progress = o.optDouble("progress", 0.0).takeIf { !it.isNaN() } ?: 0.0
            val updated = instantMs(o.optString("paused_at"))
            when (o.optString("type")) {
                "movie" -> {
                    val m = o.optJSONObject("movie") ?: continue
                    val ref = MediaRef.of(imdbOf(m), "movie", title = m.optString("title")) ?: continue
                    out += TraktUpNext(ref, m.optString("title"), null, progress, updated)
                }
                "episode" -> {
                    val show = o.optJSONObject("show") ?: continue
                    val ep = o.optJSONObject("episode") ?: continue
                    val ref = MediaRef.of(imdbOf(show), "series", ep.optInt("season", -1), ep.optInt("number", -1), show.optString("title")) ?: continue
                    out += TraktUpNext(ref, show.optString("title"), ep.optString("title").takeIf { it.isNotBlank() && it != "null" }, progress, updated)
                }
            }
        }
        return out.sortedByDescending { it.updated }
    }

    /** GET /sync/watchlist/movies + /shows (items carry "type" and a movie / show object). */
    fun watchlist(arr: JSONArray?): List<TraktListItem> {
        val out = ArrayList<TraktListItem>()
        if (arr == null) return out
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val (key, type) = when (o.optString("type")) {
                "movie" -> "movie" to "movie"
                "show" -> "show" to "series"
                else -> continue
            }
            val m = o.optJSONObject(key) ?: continue
            val imdb = imdbOf(m) ?: continue
            if (seen.add(imdb)) out += TraktListItem(imdb, type, m.optString("title").ifBlank { imdb }, m.optInt("year", 0))
        }
        return out
    }

    /** GET /shows/{id}/progress/watched -> the next episode to watch, or null when caught up. */
    fun nextEpisode(showImdb: String, showTitle: String, o: JSONObject?, lastWatched: Long): TraktUpNext? {
        val next = o?.optJSONObject("next_episode") ?: return null
        val ref = MediaRef.of(showImdb, "series", next.optInt("season", -1), next.optInt("number", -1), showTitle) ?: return null
        return TraktUpNext(ref, showTitle, next.optString("title").takeIf { it.isNotBlank() && it != "null" }, 0.0, lastWatched)
    }

    /** GET /users/settings -> username. */
    fun username(o: JSONObject?): String? =
        o?.optJSONObject("user")?.let { u -> u.optString("username").ifBlank { u.optString("name") } }?.takeIf { it.isNotBlank() }

    /** Retry-After header (seconds) -> milliseconds; defaults to [defaultMs]. */
    fun retryAfterMs(header: String?, defaultMs: Long = 10_000L): Long =
        header?.trim()?.toDoubleOrNull()?.let { (it * 1000).toLong().coerceIn(0L, 3_600_000L) } ?: defaultMs
}

/** The two-way watchlist <-> Library merge. */
internal data class WatchlistMerge(
    val addToLibrary: Set<String>,
    val removeFromLibrary: Set<String>,
    val addToTrakt: Set<String>,
    val removeFromTrakt: Set<String>,
    /** What both sides will hold if every push goes through; [TraktWatchlistSync.nextBase] narrows it before storing. */
    val snapshot: Set<String>
)

internal object TraktWatchlistSync {
    /**
     * Three-way merge of the Library ([local], IMDb ids only) and the Trakt watchlist ([remote]) against the last agreed
     * [base]. Without a base (first sync) nothing is removed: both sides get the union.
     */
    fun merge(local: Set<String>, remote: Set<String>, base: Set<String>?): WatchlistMerge {
        if (base == null) {
            val union = local + remote
            return WatchlistMerge(remote - local, emptySet(), local - remote, emptySet(), union)
        }
        val localAdded = local - base
        val localRemoved = base - local
        val remoteAdded = remote - base
        val remoteRemoved = base - remote
        // An id can't be added on one side and removed on the other since the base (it either was in the base or not).
        val addToLibrary = remoteAdded - local
        val removeFromLibrary = remoteRemoved intersect local
        val addToTrakt = localAdded - remote
        val removeFromTrakt = localRemoved intersect remote
        val newLocal = local + addToLibrary - removeFromLibrary
        val newRemote = remote + addToTrakt - removeFromTrakt
        return WatchlistMerge(addToLibrary, removeFromLibrary, addToTrakt, removeFromTrakt, newLocal intersect newRemote)
    }

    /** The watchlist as it will be once the queued changes arrive: that, not the fetched one, is what gets merged. */
    fun applyQueued(remote: List<TraktListItem>, ops: List<TraktQueuedOp>): List<TraktListItem> {
        val out = LinkedHashMap<String, TraktListItem>()
        for (w in remote) out[w.imdb] = w
        for (op in ops) {
            val add = when (op.path) {
                "/sync/watchlist" -> true
                "/sync/watchlist/remove" -> false
                else -> continue
            }
            val body = runCatching { JSONObject(op.body) }.getOrNull() ?: continue
            for ((key, type) in listOf("movies" to "movie", "shows" to "series")) {
                for ((id, _) in TraktBodies.items(body, key)) {
                    if (!add) out.remove(id) else out.getOrPut(id) { TraktListItem(id, type, id, 0) }
                }
            }
        }
        return out.values.toList()
    }

    /**
     * The base to store after a merge. Only ids [seen] in Trakt's own answer qualify: one that was merely pushed (still
     * queued, refused, not_found) would be missing next time and read as "removed on Trakt", deleting it from the Library.
     * The [old] base keeps removals that haven't reached Trakt yet, so they are tried again instead of coming back.
     */
    fun nextBase(seen: Set<String>, agreed: Set<String>, old: Set<String>?): Set<String> =
        seen.filterTo(LinkedHashSet()) { it in agreed || old?.contains(it) == true }

    private const val BASE_VERSION = 2

    fun encodeBase(ids: Set<String>): String =
        JSONObject().put("v", BASE_VERSION).put("ids", JSONArray(ids.sorted())).toString()

    /**
     * null when there is no base to trust: up to 0.7.3 a bare array was stored that could list ids Trakt never had,
     * so it is ignored (one union merge, nothing removed).
     */
    fun decodeBase(raw: String?): Set<String>? {
        val o = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        if (o.optInt("v") != BASE_VERSION) return null
        val a = o.optJSONArray("ids") ?: return null
        return (0 until a.length()).map { a.optString(it) }.filter { MediaRef.isImdb(it) }.toSet()
    }
}

/** Reading back the request bodies [TraktPayloads] builds (they are what the offline queue keeps). */
internal object TraktBodies {
    fun items(body: JSONObject, key: String): List<Pair<String, JSONObject>> {
        val a = body.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optJSONObject("ids")?.optString("imdb").orEmpty()
            if (id.isEmpty()) null else id to o
        }
    }

    fun imdbIds(body: JSONObject): Set<String> = (items(body, "movies") + items(body, "shows")).map { it.first }.toSet()
}

/** At most [max] bytes of a response: beyond that it fails, or with [truncate] is cut off (error texts). */
internal fun InputStream.readCapped(max: Int, truncate: Boolean = false): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        if (n > max - out.size()) {
            if (!truncate) throw IOException("Response exceeds size limit")
            out.write(buf, 0, max - out.size())
            break
        }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** A Trakt write that couldn't be sent (offline / server error), replayed later in order. */
internal data class TraktQueuedOp(val path: String, val body: String, val createdAt: Long)

internal object TraktQueue {
    const val MAX_OPS = 200
    const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

    private val ALLOWED = setOf(
        "/scrobble/pause", "/sync/history", "/sync/history/remove", "/sync/watchlist", "/sync/watchlist/remove",
        "/sync/ratings", "/sync/ratings/remove", "/users/hidden/progress_watched"
    )

    fun isQueueable(path: String): Boolean = path in ALLOWED

    fun decode(raw: String?, nowMs: Long): List<TraktQueuedOp> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<TraktQueuedOp>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val op = TraktQueuedOp(o.optString("path"), o.optString("body"), o.optLong("at"))
            if (isQueueable(op.path) && op.body.startsWith("{") && nowMs - op.createdAt <= MAX_AGE_MS) out += op
        }
        return out.takeLast(MAX_OPS)
    }

    fun encode(ops: List<TraktQueuedOp>): String {
        val arr = JSONArray()
        for (op in ops.takeLast(MAX_OPS)) arr.put(JSONObject().put("path", op.path).put("body", op.body).put("at", op.createdAt))
        return arr.toString()
    }

    /** Appends [op]; a newer pause for the same title replaces the older one (only the last resume point matters). */
    fun add(ops: List<TraktQueuedOp>, op: TraktQueuedOp): List<TraktQueuedOp> {
        if (!isQueueable(op.path)) return ops
        val filtered = if (op.path == "/scrobble/pause") {
            val key = pauseKey(op.body)
            ops.filterNot { it.path == "/scrobble/pause" && pauseKey(it.body) == key }
        } else ops
        return (filtered + op).takeLast(MAX_OPS)
    }

    private fun pauseKey(body: String): String? = runCatching {
        val o = JSONObject(body)
        o.remove("progress")
        o.toString()
    }.getOrNull()

    /**
     * What to queue for a scrobble that couldn't be sent: a finished stop (>= 80 %) becomes a history entry dated now
     * (a late /scrobble/stop would be dated when it's replayed); other stops / pauses keep the resume point; start: nothing.
     */
    fun forScrobble(action: String, ref: MediaRef, progress: Double, nowMs: Long): TraktQueuedOp? = when {
        action == "stop" && progress >= 80.0 ->
            TraktQueuedOp("/sync/history", TraktPayloads.history(listOf(ref), TraktPayloads.isoNow(nowMs)).toString(), nowMs)
        (action == "stop" || action == "pause") && progress >= 1.0 ->
            TraktQueuedOp("/scrobble/pause", TraktPayloads.scrobble(ref, progress).toString(), nowMs)
        else -> null
    }
}
