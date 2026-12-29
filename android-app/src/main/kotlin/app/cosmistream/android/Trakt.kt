package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Trakt account: sign-in (authorization code + PKCE, no client secret), token refresh / revoke, scrobbling, watched history, watchlist and ratings,
 * with a small persisted queue for writes made while offline. Network work runs in order on one background thread;
 * callbacks are posted to the main thread. Tokens live in the private "cosmistream_trakt" prefs, which are excluded
 * from backups (res/xml/backup_rules.xml, data_extraction_rules.xml).
 */
internal object Trakt {
    const val API = "https://api.trakt.tv"
    const val APPS_URL = "https://trakt.tv/oauth/applications"
    private const val TAG = "CosmiStreamTrakt"
    private const val PREFS = "cosmistream_trakt"
    private const val KEY_TOKENS = "tokens"
    private const val KEY_USER = "user"
    private const val KEY_CUSTOM_ID = "custom_client_id"
    private const val KEY_REDIRECT = "token_redirect"
    private const val KEY_PENDING = "pending_auth"
    private const val KEY_QUEUE = "queue"
    private const val KEY_WATCHED = "watched"
    private const val KEY_UP_NEXT = "up_next"
    private const val KEY_WATCHLIST_BASE = "watchlist_base"
    private const val KEY_LAST_SYNC = "last_sync"
    private const val KEY_LAST_ERROR = "last_error"
    const val KEY_SCROBBLE = "opt_scrobble"
    const val KEY_WATCHLIST_SYNC = "opt_watchlist"
    const val KEY_UP_NEXT_HOME = "opt_up_next"
    /** Shows whose next episode is looked up for "Up next" on each sync. */
    private const val UP_NEXT_SHOWS = 10
    private const val MAX_RETRY_WAIT_MS = 15_000L

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "cosmistream-trakt").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    @Volatile private var watchedCache: TraktWatched? = null
    @Volatile private var upNextCache: List<TraktUpNext>? = null

    /** Trakt API app: public client ID only (PKCE, no secret). [custom] = the user's own app from Settings. */
    class Credentials(val clientId: String, val custom: Boolean)

    /** A Trakt answer other than 2xx. */
    class HttpError(val code: Int, message: String, val retryAfterMs: Long = 0L) : IOException(message)

    /** The sign-in is gone (refresh refused): the user has to sign in again. */
    class AuthExpired : IOException("Your Trakt sign-in expired. Sign in again in Settings → Sync & ratings.")

    /** The active profile's Trakt account (each profile signs in separately; see ProfileData.accountSuffix). */
    fun prefs(ctx: Context): SharedPreferences =
        SecretPrefs.open(ctx, PREFS + ProfileData.accountSuffix(ctx), setOf(KEY_WATCHED, KEY_UP_NEXT, KEY_WATCHLIST_BASE))

    // region credentials & account

    /** The user's own API app when set, else the build's (BuildConfig, overridable with TRAKT_CLIENT_ID). */
    fun credentials(ctx: Context): Credentials? {
        val id = customClientId(ctx).trim()
        if (id.isNotEmpty()) return Credentials(id, custom = true)
        val bId = BuildConfig.TRAKT_CLIENT_ID.trim()
        return if (bId.isNotEmpty()) Credentials(bId, custom = false) else null
    }

    fun customClientId(ctx: Context): String = prefs(ctx).getString(KEY_CUSTOM_ID, "").orEmpty()

    /** Saves (or with a blank clears) the user's own API app. Tokens belong to the old app, so this signs out locally. */
    fun setCustomClientId(ctx: Context, id: String) {
        val changed = customClientId(ctx).trim() != id.trim()
        prefs(ctx).edit().putString(KEY_CUSTOM_ID, id.trim()).remove(KEY_PENDING).apply()
        if (changed && isSignedIn(ctx)) clearAccount(ctx)
    }

    fun hasBuildCredentials(): Boolean = BuildConfig.TRAKT_CLIENT_ID.isNotBlank()

    private fun tokens(ctx: Context): TraktTokens? = TraktTokens.fromJson(prefs(ctx).getString(KEY_TOKENS, null))

    fun isSignedIn(ctx: Context): Boolean = tokens(ctx) != null && credentials(ctx) != null

    fun username(ctx: Context): String? = prefs(ctx).getString(KEY_USER, null)

    fun option(ctx: Context, key: String): Boolean = prefs(ctx).getBoolean(key, true)

    fun setOption(ctx: Context, key: String, on: Boolean) = prefs(ctx).edit().putBoolean(key, on).apply()

    fun lastSync(ctx: Context): Long = prefs(ctx).getLong(KEY_LAST_SYNC, 0L)

    fun lastError(ctx: Context): String? = prefs(ctx).getString(KEY_LAST_ERROR, null)

    fun pendingChanges(ctx: Context): Int = TraktQueue.decode(prefs(ctx).getString(KEY_QUEUE, null), System.currentTimeMillis()).size

    private val accountGen = java.util.concurrent.atomic.AtomicLong(0)

    /** Forgets tokens and everything synced (no network). */
    private fun clearAccount(ctx: Context) {
        accountGen.incrementAndGet()
        prefs(ctx).edit().remove(KEY_TOKENS).remove(KEY_REDIRECT).remove(KEY_PENDING).remove(KEY_USER).remove(KEY_QUEUE).remove(KEY_WATCHED).remove(KEY_UP_NEXT)
            .remove(KEY_WATCHLIST_BASE).remove(KEY_LAST_SYNC).remove(KEY_LAST_ERROR).apply()
        synchronized(lock) {
            watchedCache = null
            upNextCache = null
        }
    }

    // endregion

    // region HTTP

    private fun userAgent(): String = "CosmiStream/" + BuildConfig.VERSION_NAME

    private data class RawResp(val code: Int, val text: String, val retryAfter: String?, val pageCount: Int)

    /** One request; returns (status, body, Retry-After, X-Pagination-Page-Count). Never throws for HTTP statuses. */
    private fun raw(creds: Credentials?, token: String?, method: String, path: String, body: JSONObject?): RawResp {
        val conn = URL(API + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("trakt-api-version", "2")
            creds?.let { conn.setRequestProperty("trakt-api-key", it.clientId) }
            token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            conn.setRequestProperty("User-Agent", userAgent())
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { s -> s.readBytes().let { b -> String(b.copyOf(minOf(b.size, 8 * 1024 * 1024)), Charsets.UTF_8) } }.orEmpty()
            val pages = conn.getHeaderField("X-Pagination-Page-Count")?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            return RawResp(code, text, conn.getHeaderField("Retry-After"), pages)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Authenticated call (refreshing the token first when it's about to expire). 401 -> refresh once and retry; 429 ->
     * waits Retry-After (when short) and retries once. Throws [HttpError] / [AuthExpired] / IOException.
     */
    private fun callWithMeta(ctx: Context, method: String, path: String, body: JSONObject? = null): RawResp {
        val creds = credentials(ctx) ?: throw IOException("No Trakt API app is configured")
        var tok = tokens(ctx) ?: throw AuthExpired()
        if (tok.needsRefresh(System.currentTimeMillis() / 1000)) tok = refresh(ctx, tok)
        var refreshed = false
        var waited = false
        while (true) {
            val r = raw(creds, tok.access, method, path, body)
            when {
                r.code in 200..299 -> return r
                r.code == 401 && !refreshed -> { refreshed = true; tok = refresh(ctx, tok) }
                r.code == 429 && !waited -> {
                    val wait = TraktParse.retryAfterMs(r.retryAfter)
                    if (wait > MAX_RETRY_WAIT_MS) throw HttpError(429, "Trakt asks to slow down; trying again later", wait)
                    waited = true
                    Thread.sleep(wait)
                }
                r.code == 401 -> { clearTokensOnly(ctx); throw AuthExpired() }
                else -> throw HttpError(r.code, "Trakt error (HTTP ${r.code})", if (r.code == 429) TraktParse.retryAfterMs(r.retryAfter) else 0L)
            }
        }
    }

    private fun call(ctx: Context, method: String, path: String, body: JSONObject? = null): String =
        callWithMeta(ctx, method, path, body).text

    /** Fetches all pages of a paginated Trakt GET endpoint (using X-Pagination-Page-Count). */
    private fun callPaginatedArray(ctx: Context, path: String, limit: Int = 100): JSONArray {
        val out = JSONArray()
        val sep = if ('?' in path) '&' else '?'
        var page = 1
        var pageCount = 1
        while (page <= pageCount && page <= 100) {
            val r = callWithMeta(ctx, "GET", "$path${sep}page=$page&limit=$limit")
            val arr = JSONArray(r.text)
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) out.put(arr.get(i))
            pageCount = r.pageCount
            page++
        }
        return out
    }

    private fun clearTokensOnly(ctx: Context) {
        prefs(ctx).edit().remove(KEY_TOKENS).putString(KEY_LAST_ERROR, AuthExpired().message).apply()
    }

    /** POST /oauth/token (grant_type=refresh_token). A refused refresh clears the sign-in. */
    private fun refresh(ctx: Context, old: TraktTokens): TraktTokens = synchronized(lock) {
        // Another call may have refreshed meanwhile.
        tokens(ctx)?.takeIf { it.access != old.access }?.let { return it }
        val creds = credentials(ctx) ?: throw AuthExpired()
        if (old.refresh.isBlank()) { clearTokensOnly(ctx); throw AuthExpired() }
        // Trakt wants the redirect URI the token was issued for.
        val redirect = prefs(ctx).getString(KEY_REDIRECT, null) ?: TraktPkce.REDIRECT
        val body = TraktPkce.refreshRequest(old.refresh, creds.clientId, redirect)
        val (code, text, _) = raw(creds, null, "POST", "/oauth/token", body)
        if (code in 200..299) {
            val t = runCatching { TraktTokens.fromTokenResponse(JSONObject(text), System.currentTimeMillis() / 1000) }.getOrNull()
                ?: throw IOException("Trakt sent an unexpected token answer")
            prefs(ctx).edit().putString(KEY_TOKENS, t.toJson()).apply()
            return t
        }
        if (code == 400 || code == 401 || code == 403) { clearTokensOnly(ctx); throw AuthExpired() }
        throw HttpError(code, "Couldn't renew the Trakt sign-in (HTTP $code)")
    }

    // endregion

    // region sign-in (authorization code + PKCE)

    /**
     * Starts a sign-in: a fresh verifier / state (bounce page back into the app when [toApp], else it shows a code to
     * type in), kept in prefs (the app may be killed while the browser is open). Returns the authorize URL to open / show.
     */
    fun beginSignIn(ctx: Context, toApp: Boolean): String? {
        val creds = credentials(ctx) ?: return null
        val pending = TraktPendingAuth(TraktPkce.newVerifier(), TraktPkce.newState(toApp), TraktPkce.REDIRECT, System.currentTimeMillis())
        prefs(ctx).edit().putString(KEY_PENDING, pending.toJson()).apply()
        return TraktPkce.authorizeUrl(creds.clientId, TraktPkce.REDIRECT, pending.state, TraktPkce.challenge(pending.verifier))
    }

    /** The sign-in waiting for its code (null when none or too old). */
    fun pendingSignIn(ctx: Context): TraktPendingAuth? =
        TraktPendingAuth.fromJson(prefs(ctx).getString(KEY_PENDING, null))?.takeIf { it.isFresh(System.currentTimeMillis()) }

    fun cancelSignIn(ctx: Context) = prefs(ctx).edit().remove(KEY_PENDING).apply()

    /**
     * POST /oauth/token with the authorization [code] and the pending verifier (blocking). On success stores the tokens
     * (with their redirect URI, needed for refreshes) and the user name; throws IOException with a user-facing message.
     */
    fun exchangeCode(ctx: Context, code: String) {
        val creds = credentials(ctx) ?: throw IOException("No Trakt API app is configured")
        val pending = pendingSignIn(ctx) ?: throw IOException("This sign-in has expired. Start signing in again.")
        val (status, text, _) = raw(creds, null, "POST", "/oauth/token",
            TraktPkce.tokenRequest(code, creds.clientId, pending.redirectUri, pending.verifier))
        if (status !in 200..299) throw IOException(TraktPkce.tokenError(status, text))
        val tokens = runCatching { TraktTokens.fromTokenResponse(JSONObject(text), System.currentTimeMillis() / 1000) }.getOrNull()
            ?: throw IOException("Trakt sent an unexpected answer. Try again.")
        clearAccount(ctx)
        prefs(ctx).edit().putString(KEY_TOKENS, tokens.toJson()).putString(KEY_REDIRECT, pending.redirectUri).apply()
        val user = runCatching { TraktParse.username(JSONObject(call(ctx, "GET", "/users/settings"))) }.getOrNull()
        prefs(ctx).edit().putString(KEY_USER, user).apply()
    }

    /** Revokes the token on Trakt (best effort) and forgets the account on this device. */
    fun signOut(ctx: Context, onDone: () -> Unit) {
        val app = ctx.applicationContext
        val tok = tokens(app)
        val creds = credentials(app)
        clearAccount(app)
        run({
            if (tok != null && creds != null) {
                runCatching {
                    raw(creds, tok.access, "POST", "/oauth/revoke", TraktPkce.revokeRequest(tok.access, creds.clientId))
                }.onFailure { Log.w(TAG, "Revoke failed: ${LogRedact.text(it.message)}") }
            }
        }) { onDone() }
    }

    // endregion

    // region writes (scrobble, history, watchlist, ratings) + offline queue

    private fun run(task: () -> Unit, then: (() -> Unit)? = null) {
        try {
            executor.execute {
                runCatching(task).onFailure { Log.w(TAG, "Trakt task failed: ${LogRedact.text(it.message)}") }
                then?.let { main.post(it) }
            }
        } catch (e: RejectedExecutionException) {
            // Never shut down; nothing to do.
        }
    }

    private fun isTransient(t: Throwable): Boolean = t !is AuthExpired && (t !is HttpError || t.code == 429 || t.code >= 500)

    /** /scrobble/{action} ("start" / "pause" / "stop") with progress 0–100. Offline stops / pauses are queued. */
    fun scrobble(ctx: Context, action: String, ref: MediaRef, progress: Double) {
        val app = ctx.applicationContext
        if (!isSignedIn(app) || !option(app, KEY_SCROBBLE)) return
        val now = System.currentTimeMillis()
        run({
            try {
                call(app, "POST", "/scrobble/$action", TraktPayloads.scrobble(ref, progress))
                if (action == "stop" && progress >= 80.0) markLocal(app, listOf(ref), true)
            } catch (t: Throwable) {
                // 409: already scrobbled a moment ago; 404: Trakt doesn't know the title. Neither is worth retrying.
                if (isTransient(t)) TraktQueue.forScrobble(action, ref, progress, now)?.let { enqueue(app, it) }
                if (action == "stop" && progress >= 80.0) markLocal(app, listOf(ref), true)
                throw t
            }
        })
    }

    /** Adds to / removes from history; the local watched marks change at once. */
    fun setWatched(ctx: Context, refs: List<MediaRef>, watched: Boolean) {
        val app = ctx.applicationContext
        if (!isSignedIn(app) || refs.isEmpty()) return
        markLocal(app, refs, watched)
        val now = System.currentTimeMillis()
        val body = TraktPayloads.history(refs, if (watched) TraktPayloads.isoNow(now) else null)
        send(app, if (watched) "/sync/history" else "/sync/history/remove", body)
    }

    fun setWatchlisted(ctx: Context, imdb: String, type: String, add: Boolean) {
        val app = ctx.applicationContext
        if (!isSignedIn(app) || !option(app, KEY_WATCHLIST_SYNC) || !MediaRef.isImdb(imdb)) return
        // Keep the merge base in step so the next sync doesn't undo this change.
        val base = watchlistBase(app)
        if (base != null) setWatchlistBase(app, if (add) base + imdb else base - imdb)
        send(app, if (add) "/sync/watchlist" else "/sync/watchlist/remove", TraktPayloads.watchlist(listOf(imdb to type)))
    }

    fun rate(ctx: Context, ref: MediaRef, rating: Int?) {
        val app = ctx.applicationContext
        if (!isSignedIn(app)) return
        send(app, if (rating != null) "/sync/ratings" else "/sync/ratings/remove", TraktPayloads.rating(ref, rating))
    }

    /** "Stop watching": hides a show from Trakt's watched progress (Up next) and drops it from the local cache. */
    fun hideFromProgress(ctx: Context, imdb: String) {
        val app = ctx.applicationContext
        if (!isSignedIn(app) || !MediaRef.isImdb(imdb)) return
        synchronized(lock) {
            val up = upNext(app).filterNot { it.ref.imdb == imdb }
            upNextCache = up
            prefs(app).edit().putString(KEY_UP_NEXT, encodeUpNext(up)).apply()
        }
        send(app, "/users/hidden/progress_watched", TraktPayloads.watchlist(listOf(imdb to "series")))
    }

    /** Queues [body] for [path] and flushes the queue, so writes always reach Trakt in order. */
    private fun send(app: Context, path: String, body: JSONObject) {
        enqueue(app, TraktQueuedOp(path, body.toString(), System.currentTimeMillis()))
        run({ flushQueue(app) })
    }

    private fun enqueue(app: Context, op: TraktQueuedOp) = synchronized(lock) {
        val p = prefs(app)
        val ops = TraktQueue.add(TraktQueue.decode(p.getString(KEY_QUEUE, null), System.currentTimeMillis()), op)
        p.edit().putString(KEY_QUEUE, TraktQueue.encode(ops)).apply()
    }

    /** Sends queued writes in order (blocking); stops at the first transient failure, drops ones Trakt refuses. */
    private fun flushQueue(app: Context) {
        while (true) {
            val op = synchronized(lock) {
                TraktQueue.decode(prefs(app).getString(KEY_QUEUE, null), System.currentTimeMillis()).firstOrNull()
            } ?: return
            try {
                call(app, "POST", op.path, JSONObject(op.body))
            } catch (t: Throwable) {
                if (isTransient(t)) throw t
                Log.w(TAG, "Dropping queued ${op.path}: ${LogRedact.text(t.message)}")
            }
            synchronized(lock) {
                val p = prefs(app)
                val rest = TraktQueue.decode(p.getString(KEY_QUEUE, null), System.currentTimeMillis()).toMutableList()
                rest.remove(op)
                p.edit().putString(KEY_QUEUE, TraktQueue.encode(rest)).apply()
            }
        }
    }

    // endregion

    // region synced state (watched, up next, watchlist)

    fun watched(ctx: Context): TraktWatched {
        watchedCache?.let { return it }
        val parsed = parseWatched(prefs(ctx).getString(KEY_WATCHED, null))
        watchedCache = parsed
        return parsed
    }

    fun upNext(ctx: Context): List<TraktUpNext> {
        upNextCache?.let { return it }
        val list = parseUpNext(prefs(ctx).getString(KEY_UP_NEXT, null))
        upNextCache = list
        return list
    }

    fun watchlistBase(ctx: Context): Set<String>? =
        prefs(ctx).getString(KEY_WATCHLIST_BASE, null)?.let { raw ->
            runCatching { JSONArray(raw) }.getOrNull()?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { MediaRef.isImdb(it) }.toSet() }
        }

    fun setWatchlistBase(ctx: Context, ids: Set<String>) {
        prefs(ctx).edit().putString(KEY_WATCHLIST_BASE, JSONArray(ids.sorted()).toString()).apply()
    }

    private fun markLocal(app: Context, refs: List<MediaRef>, watched: Boolean) = synchronized(lock) {
        val cur = watched(app)
        val movies = cur.movies.toMutableSet()
        val eps = cur.episodes.mapValues { it.value.toMutableSet() }.toMutableMap()
        for (r in refs) {
            when {
                r.isEpisode -> {
                    val set = eps.getOrPut(r.imdb) { mutableSetOf() }
                    val k = TraktWatched.epKey(r.season!!, r.episode!!)
                    if (watched) set += k else set -= k
                }
                r.type == "movie" -> if (watched) movies += r.imdb else movies -= r.imdb
                !watched -> eps.remove(r.imdb)
            }
        }
        val next = TraktWatched(movies, eps, cur.showsLastWatched, cur.history)
        watchedCache = next
        prefs(app).edit().putString(KEY_WATCHED, encodeWatched(next)).apply()
        // A finished episode / movie leaves the resume list.
        if (watched) {
            val keys = refs.map { it.stremioId }.toSet()
            val up = upNext(app).filterNot { it.ref.stremioId in keys }
            upNextCache = up
            prefs(app).edit().putString(KEY_UP_NEXT, encodeUpNext(up)).apply()
        }
    }

    /** Result of a pull, for the watchlist merge done by the UI (it owns the Library). */
    class SyncResult(val watchlist: List<TraktListItem>?)

    /**
     * Flushes queued writes, then pulls watched history, resume points / next episodes and (when enabled) the watchlist.
     * [onDone] runs on the main thread with the result or a user-facing error.
     */
    fun sync(ctx: Context, onDone: (SyncResult?, String?) -> Unit) {
        val app = ctx.applicationContext
        if (!isSignedIn(app)) { main.post { onDone(null, "Not signed in to Trakt") }; return }
        val gen = accountGen.get()
        var result: SyncResult? = null
        var error: String? = null
        run({
            try {
                // Best effort: a stuck queued write must not stop the watched history from being imported.
                runCatching { flushQueue(app) }.onFailure { Log.w(TAG, "Queue replay failed: ${it.message}") }
                val moviesArr = callPaginatedArray(app, "/sync/watched/movies")
                val movies = TraktParse.watchedMovies(moviesArr)
                val movieHist = TraktParse.watchedMoviesHistory(moviesArr)
                val shows = TraktParse.watchedShows(callPaginatedArray(app, "/sync/watched/shows?extended=progress"))
                val fullHistory = (movieHist + shows.toHistoryItems()).sortedByDescending { it.lastWatchedAt }
                val watched = TraktWatched(movies, shows.episodes, shows.lastWatched, fullHistory)
                val playback = runCatching {
                    TraktParse.playback(JSONArray(call(app, "GET", "/sync/playback?limit=50")))
                        .filter { it.progress in 1.0..94.0 }
                }.getOrElse { Log.w(TAG, "Playback fetch failed: ${it.message}"); emptyList() }
                val withResume = playback.map { it.ref.imdb }.toSet()
                val next = ArrayList<TraktUpNext>()
                for ((imdb, at) in shows.lastWatched.entries.sortedByDescending { it.value }.take(UP_NEXT_SHOWS)) {
                    if (imdb in withResume) continue
                    val title = shows.titles[imdb].orEmpty()
                    val progress = runCatching { JSONObject(call(app, "GET", "/shows/$imdb/progress/watched?hidden=false&specials=false")) }.getOrNull()
                    TraktParse.nextEpisode(imdb, title, progress, at)?.let { next += it }
                }
                val upNext = (playback + next).sortedByDescending { it.updated }.take(20)
                val watchlist = if (option(app, KEY_WATCHLIST_SYNC)) {
                    runCatching {
                        TraktParse.watchlist(callPaginatedArray(app, "/sync/watchlist/movies")) +
                            TraktParse.watchlist(callPaginatedArray(app, "/sync/watchlist/shows"))
                    }.getOrElse { Log.w(TAG, "Watchlist fetch failed: ${it.message}"); null }
                } else null
                if (accountGen.get() != gen) return@run
                synchronized(lock) {
                    if (accountGen.get() != gen) return@run
                    watchedCache = watched
                    upNextCache = upNext
                    prefs(app).edit()
                        .putString(KEY_WATCHED, encodeWatched(watched))
                        .putString(KEY_UP_NEXT, encodeUpNext(upNext))
                        .putLong(KEY_LAST_SYNC, System.currentTimeMillis())
                        .remove(KEY_LAST_ERROR)
                        .apply()
                }
                if (accountGen.get() == gen && username(app) == null) {
                    runCatching { TraktParse.username(JSONObject(call(app, "GET", "/users/settings"))) }.getOrNull()
                        ?.let { if (accountGen.get() == gen) prefs(app).edit().putString(KEY_USER, it).apply() }
                }
                result = SyncResult(watchlist)
            } catch (t: Throwable) {
                if (accountGen.get() != gen) return@run
                error = when (t) {
                    is AuthExpired -> t.message
                    is HttpError -> t.message
                    is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException -> "Trakt can't be reached (offline?)"
                    else -> "Trakt sync failed: ${t.message ?: t.javaClass.simpleName}"
                }
                prefs(app).edit().putString(KEY_LAST_ERROR, error).apply()
            }
        }) { if (accountGen.get() == gen) onDone(result, error) }
    }

    /** Pushes the watchlist side of a merge (adds, removes) through the queue. */
    fun pushWatchlist(ctx: Context, add: List<Pair<String, String>>, remove: List<Pair<String, String>>) {
        val app = ctx.applicationContext
        if (add.isNotEmpty()) enqueue(app, TraktQueuedOp("/sync/watchlist", TraktPayloads.watchlist(add).toString(), System.currentTimeMillis()))
        if (remove.isNotEmpty()) enqueue(app, TraktQueuedOp("/sync/watchlist/remove", TraktPayloads.watchlist(remove).toString(), System.currentTimeMillis()))
        if (add.isNotEmpty() || remove.isNotEmpty()) run({ flushQueue(app) })
    }

    private fun encodeWatched(w: TraktWatched): String {
        val eps = JSONObject()
        for ((id, set) in w.episodes) eps.put(id, JSONArray(set.sorted()))
        val last = JSONObject()
        for ((id, at) in w.showsLastWatched) last.put(id, at)
        val hist = JSONArray()
        for (h in w.history) {
            hist.put(JSONObject().put("imdb", h.imdb).put("type", h.type).put("title", h.title)
                .put("year", h.year).put("at", h.lastWatchedAt).put("eps", h.watchedEpisodes))
        }
        return JSONObject().put("movies", JSONArray(w.movies.sorted())).put("episodes", eps)
            .put("last", last).put("history", hist).toString()
    }

    private fun parseWatched(raw: String?): TraktWatched {
        val o = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return TraktWatched.EMPTY
        val movies = o.optJSONArray("movies")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
        val eps = HashMap<String, Set<Int>>()
        o.optJSONObject("episodes")?.let { e ->
            for (k in e.keys()) e.optJSONArray(k)?.let { a -> eps[k] = (0 until a.length()).map { a.optInt(it) }.toSet() }
        }
        val last = HashMap<String, Long>()
        o.optJSONObject("last")?.let { l -> for (k in l.keys()) last[k] = l.optLong(k) }
        val hist = ArrayList<TraktHistoryItem>()
        o.optJSONArray("history")?.let { a ->
            for (i in 0 until a.length()) {
                val h = a.optJSONObject(i) ?: continue
                val imdb = h.optString("imdb")
                if (!MediaRef.isImdb(imdb)) continue
                hist += TraktHistoryItem(
                    imdb = imdb,
                    type = h.optString("type", "movie").ifBlank { "movie" },
                    title = h.optString("title", imdb).ifBlank { imdb },
                    year = h.optInt("year", 0),
                    lastWatchedAt = h.optLong("at", 0L),
                    watchedEpisodes = h.optInt("eps", 1)
                )
            }
        }
        return TraktWatched(movies, eps, last, hist)
    }

    private fun encodeUpNext(list: List<TraktUpNext>): String {
        val arr = JSONArray()
        for (u in list) {
            arr.put(JSONObject().put("imdb", u.ref.imdb).put("type", u.ref.type).put("season", u.ref.season ?: -1)
                .put("episode", u.ref.episode ?: -1).put("title", u.title).put("epTitle", u.episodeTitle ?: "")
                .put("progress", u.progress).put("updated", u.updated))
        }
        return arr.toString()
    }

    private fun parseUpNext(raw: String?): List<TraktUpNext> {
        val arr = raw?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        val out = ArrayList<TraktUpNext>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ref = MediaRef.of(o.optString("imdb"), o.optString("type"), o.optInt("season", -1).takeIf { it >= 0 },
                o.optInt("episode", -1).takeIf { it > 0 }, o.optString("title")) ?: continue
            out += TraktUpNext(ref, o.optString("title"), o.optString("epTitle").ifBlank { null },
                o.optDouble("progress", 0.0), o.optLong("updated"))
        }
        return out
    }

    // endregion
}
