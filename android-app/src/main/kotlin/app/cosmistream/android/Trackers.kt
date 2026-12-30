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
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Alternative watch-history & scrobble trackers for Android (alongside Trakt):
 * FOSS self-hosted (MediaTracker, Ryot, Yamtrack, Watcharr, Custom Webhook) and cloud (Simkl, MDBList, Letterboxd).
 * Stored in private "cosmistream_trackers" SharedPreferences (excluded from backups).
 */
internal object Trackers {
    private const val TAG = "CosmiStreamTrackers"
    private const val PREFS = "cosmistream_trackers"
    private const val KEY_WATCHED = "watched_keys"
    private const val KEY_HISTORY = "history"
    private const val KEY_LAST_SYNC = "last_sync"
    private const val KEY_LB_CACHE = "lb_cache"
    /** Failed tracker writes awaiting a retry (no credentials / webhook URLs: those are re-read at send time). */
    private const val KEY_PUSH_QUEUE = "push_queue"
    /** Tracker ids whose credentials a write saw rejected (401/403): "reconnect" is shown until fixed. */
    private const val KEY_AUTH_FAILED = "auth_failed"
    private const val KEY_TMDB_CACHE = "tmdb_cache"
    private const val KEY_RYOT_CACHE = "ryot_cache"
    private const val CINEMETA = "https://v3-cinemeta.strem.io"
    private const val PUSH_QUEUE_MAX = 200
    private const val PUSH_QUEUE_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    private const val PUSH_MAX_ATTEMPTS = 10
    private const val PUSH_RETRY_DELAY_MS = 5L * 60 * 1000
    private const val RYOT_LOOKUPS_PER_SYNC = 60
    private const val TMDB_CACHE_MAX = 3000
    /** Simkl sends a whole account in one answer. */
    private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024

    const val SIMKL_API = "https://api.simkl.com"
    const val SIMKL_APPS_URL = "https://simkl.com/settings/developer/new/"
    const val MDBLIST_API = "https://api.mdblist.com"
    const val MDBLIST_PREFS_URL = "https://mdblist.com/preferences/"
    const val LETTERBOXD_URL = "https://letterboxd.com/"
    const val MEDIATRACKER_URL = "https://github.com/bonukai/MediaTracker"
    const val RYOT_URL = "https://github.com/IgnisDa/ryot"
    const val YAMTRACK_URL = "https://github.com/FuzzyGrim/Yamtrack"
    const val WATCHARR_URL = "https://github.com/sbondCo/Watcharr"

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "cosmistream-trackers").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    @Volatile private var watchedCache: Set<String>? = null
    @Volatile private var historyCache: List<TraktHistoryItem>? = null
    private val mediaTrackerIds = LinkedHashMap<String, Long>()
    /** Watcharr IMDb id -> watched entry (Watcharr keys content by TMDB id; refreshed from GET /api/watched). */
    private data class WatcharrEntry(val id: Long, val status: String)
    private val watcharrEntries = LinkedHashMap<String, WatcharrEntry>()
    private var tmdbMem: LinkedHashMap<String, Long>? = null
    /** The account a task works for, taken when it is queued: a profile switch must not redirect it. */
    private class Pin(val suffix: String, val gen: Long)
    private val pinned = ThreadLocal<Pin>()
    private val accountGen = AtomicLong(0)
    /** Account suffixes with a retry waiting. */
    private val retryScheduled = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val flushing = AtomicBoolean(false)
    private val opSeq = AtomicLong(System.currentTimeMillis())

    data class SimklPin(val userCode: String, val verificationUrl: String, val expiresIn: Int, val interval: Int)
    data class SyncOutcome(val data: TrackerSyncData, val synced: List<String>, val warning: String?)

    /** The active profile's tracker connections (per profile; see ProfileData.accountSuffix). */
    fun prefs(ctx: Context): SharedPreferences =
        SecretPrefs.open(ctx, PREFS + suffix(ctx),
            setOf(KEY_WATCHED, KEY_HISTORY, KEY_LB_CACHE, KEY_TMDB_CACHE, KEY_RYOT_CACHE))

    private fun suffix(ctx: Context): String = pinned.get()?.suffix ?: ProfileData.accountSuffix(ctx)

    private fun pin(ctx: Context): Pin {
        pinned.get()?.let { return it }
        val gen = accountGen.get() // before the suffix: a switch in between leaves the pin stale, not wrong
        return Pin(ProfileData.accountSuffix(ctx), gen)
    }

    /** [block] tied to the account that is active now, for work run later on another thread. */
    fun <T> bound(ctx: Context, block: () -> T): () -> T {
        val pin = pin(ctx)
        return {
            val before = pinned.get()
            pinned.set(pin)
            try {
                block()
            } finally {
                pinned.set(before)
            }
        }
    }

    /** Queues [task] on the worker for the account that is active now. */
    private fun post(ctx: Context, task: () -> Unit) {
        val pin = pin(ctx)
        executor.execute {
            pinned.set(pin)
            try {
                task()
            } finally {
                pinned.remove()
            }
        }
    }

    private fun onActiveAccount(): Boolean = pinned.get()?.let { it.gen == accountGen.get() } != false

    /** Another profile's account is now active (ProfileData). */
    fun accountsChanged() {
        accountGen.incrementAndGet()
        synchronized(lock) {
            watchedCache = null
            historyCache = null
        }
    }

    /** Key of the per-server id maps: another profile may use another server. */
    private fun idKey(imdb: String): String = "${pinned.get()?.suffix.orEmpty()}|$imdb"
    fun get(ctx: Context, key: String): String = prefs(ctx).getString(key, "").orEmpty().trim()

    fun simklConnected(ctx: Context): Boolean = get(ctx, "simkl.accessToken").isNotEmpty() && get(ctx, "simkl.clientId").isNotEmpty()
    fun mdblistConnected(ctx: Context): Boolean = get(ctx, "mdblist.apiKey").isNotEmpty()
    fun letterboxdConnected(ctx: Context): Boolean = get(ctx, "letterboxd.username").isNotEmpty()
    fun mediaTrackerConnected(ctx: Context): Boolean = get(ctx, "mediatracker.url").isNotEmpty() && get(ctx, "mediatracker.token").isNotEmpty()
    fun ryotConnected(ctx: Context): Boolean = get(ctx, "ryot.webhookUrl").isNotEmpty() || (get(ctx, "ryot.url").isNotEmpty() && get(ctx, "ryot.token").isNotEmpty())
    fun yamtrackConnected(ctx: Context): Boolean = get(ctx, "yamtrack.webhookUrl").isNotEmpty()
    fun watcharrConnected(ctx: Context): Boolean = get(ctx, "watcharr.url").isNotEmpty() && get(ctx, "watcharr.token").isNotEmpty()
    fun webhookConnected(ctx: Context): Boolean = get(ctx, "webhook.url").isNotEmpty()

    fun anyConnected(ctx: Context): Boolean =
        simklConnected(ctx) || mdblistConnected(ctx) || letterboxdConnected(ctx) ||
            mediaTrackerConnected(ctx) || ryotConnected(ctx) || yamtrackConnected(ctx) ||
            watcharrConnected(ctx) || webhookConnected(ctx)

    fun connectedNames(ctx: Context): List<String> = buildList {
        if (mediaTrackerConnected(ctx)) add("MediaTracker")
        if (ryotConnected(ctx)) add("Ryot")
        if (yamtrackConnected(ctx)) add("Yamtrack")
        if (watcharrConnected(ctx)) add("Watcharr")
        if (webhookConnected(ctx)) add("Webhook")
        if (letterboxdConnected(ctx)) add("Letterboxd")
        if (simklConnected(ctx)) add("Simkl")
        if (mdblistConnected(ctx)) add("MDBList")
    }

    fun lastSync(ctx: Context): Long = prefs(ctx).getLong(KEY_LAST_SYNC, 0L)

    fun watchedKeys(ctx: Context): Set<String> {
        // Without the lock for the usual read: every poster card asks.
        if (pinned.get() == null) watchedCache?.let { return it }
        return synchronized(lock) {
            val active = onActiveAccount()
            watchedCache?.takeIf { active }
                ?: prefs(ctx).getStringSet(KEY_WATCHED, null).orEmpty().toSet().also { if (active) watchedCache = it }
        }
    }

    fun history(ctx: Context): List<TraktHistoryItem> = synchronized(lock) {
        val active = onActiveAccount()
        historyCache?.takeIf { active } ?: readHistory(ctx).also { if (active) historyCache = it }
    }

    private fun readHistory(ctx: Context): List<TraktHistoryItem> {
        val raw = prefs(ctx).getString(KEY_HISTORY, null)
        val out = ArrayList<TraktHistoryItem>()
        raw?.let { runCatching { JSONArray(it) }.getOrNull() }?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val imdb = o.optString("imdb")
                if (!MediaRef.isImdb(imdb)) continue
                out += TraktHistoryItem(
                    imdb = imdb,
                    type = o.optString("type", "movie").ifBlank { "movie" },
                    title = o.optString("title", imdb).ifBlank { imdb },
                    year = o.optInt("year", 0),
                    lastWatchedAt = o.optLong("at", 0L),
                    watchedEpisodes = o.optInt("eps", 1)
                )
            }
        }
        return out
    }

    /** Stores the pulled marks (and shows them, when this is still the active account). */
    private fun saveSynced(app: Context, watched: Set<String>, history: List<TraktHistoryItem>, synced: Boolean) = synchronized(lock) {
        if (onActiveAccount()) {
            watchedCache = watched
            historyCache = history
        }
        val arr = JSONArray()
        for (h in history) {
            arr.put(JSONObject().put("imdb", h.imdb).put("type", h.type).put("title", h.title)
                .put("year", h.year).put("at", h.lastWatchedAt).put("eps", h.watchedEpisodes))
        }
        val ed = prefs(app).edit().putStringSet(KEY_WATCHED, watched).putString(KEY_HISTORY, arr.toString())
        if (synced) ed.putLong(KEY_LAST_SYNC, System.currentTimeMillis())
        ed.apply()
    }

    fun isWatched(ctx: Context, ref: MediaRef): Boolean {
        val keys = watchedKeys(ctx)
        return ref.stremioId in keys || (!ref.isEpisode && ref.imdb in keys)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private data class RawResp(val code: Int, val body: String)

    private fun req(method: String, url: String, headers: Map<String, String> = emptyMap(), body: JSONObject? = null): RawResp {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", headers["Accept"] ?: "application/json")
            conn.setRequestProperty("User-Agent", "CosmiStream/" + BuildConfig.VERSION_NAME)
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (body != null) {
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { String(it.readCapped(MAX_RESPONSE_BYTES, truncate = code !in 200..299), Charsets.UTF_8) }.orEmpty()
            return RawResp(code, text)
        } finally {
            conn.disconnect()
        }
    }

    // region Connect / Disconnect

    fun startSimklPin(clientId: String, onDone: (SimklPin?, String?) -> Unit) {
        val cid = clientId.trim()
        if (cid.isEmpty()) { main.post { onDone(null, "Enter a Simkl Client ID first") }; return }
        executor.execute {
            try {
                val r = req("GET", "$SIMKL_API/oauth/pin?client_id=${enc(cid)}", mapOf("simkl-api-key" to cid))
                if (r.code !in 200..299) throw IOException("Simkl returned HTTP ${r.code}")
                val o = JSONObject(r.body)
                val code = o.optString("user_code")
                if (code.isBlank()) throw IOException("Simkl returned no PIN")
                val pin = SimklPin(code, o.optString("verification_url", "https://simkl.com/pin").ifBlank { "https://simkl.com/pin" },
                    o.optInt("expires_in", 900), o.optInt("interval", 5).coerceAtLeast(2))
                main.post { onDone(pin, null) }
            } catch (t: Throwable) {
                main.post { onDone(null, t.message ?: "Simkl error") }
            }
        }
    }

    fun checkSimklPin(ctx: Context, clientId: String, userCode: String, onDone: (Boolean, String?) -> Unit) {
        val app = ctx.applicationContext
        val cid = clientId.trim()
        post(app) {
            try {
                val r = req("GET", "$SIMKL_API/oauth/pin/${enc(userCode)}?client_id=${enc(cid)}", mapOf("simkl-api-key" to cid))
                if (r.code !in 200..299) throw IOException("Simkl returned HTTP ${r.code}")
                val o = JSONObject(r.body)
                if (o.optString("result").equals("OK", true)) {
                    val tok = o.optString("access_token")
                    if (tok.isNotBlank()) {
                        val user = runCatching {
                            val ur = req("POST", "$SIMKL_API/users/settings",
                                mapOf("simkl-api-key" to cid, "Authorization" to "Bearer $tok"), JSONObject())
                            JSONObject(ur.body).optJSONObject("user")?.optString("name").orEmpty()
                        }.getOrDefault("")
                        prefs(app).edit().putString("simkl.clientId", cid).putString("simkl.accessToken", tok)
                            .putString("simkl.user", user).commitOrFail()
                        credentialsChanged(app, "simkl")
                        main.post { onDone(true, null) }
                        return@post
                    }
                }
                main.post { onDone(false, null) }
            } catch (t: Throwable) {
                main.post { onDone(false, t.message ?: "Simkl error") }
            }
        }
    }

    fun saveSimklToken(ctx: Context, clientId: String, token: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        val cid = clientId.trim(); val tok = token.trim()
        post(app) {
            val err = runCatching {
                if (cid.isEmpty() || tok.isEmpty()) throw IOException("Client ID and Access Token are required")
                val r = req("POST", "$SIMKL_API/users/settings",
                    mapOf("simkl-api-key" to cid, "Authorization" to "Bearer $tok"), JSONObject())
                if (r.code == 401) throw IOException("Simkl rejected the token")
                val user = runCatching { JSONObject(r.body).optJSONObject("user")?.optString("name").orEmpty() }.getOrDefault("")
                prefs(app).edit().putString("simkl.clientId", cid).putString("simkl.accessToken", tok).putString("simkl.user", user).commitOrFail()
                credentialsChanged(app, "simkl")
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectSimkl(ctx: Context) {
        prefs(ctx).edit().remove("simkl.accessToken").remove("simkl.user").apply()
        credentialsChanged(ctx.applicationContext, "simkl")
    }

    fun connectMdblist(ctx: Context, apiKey: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        val key = apiKey.trim()
        post(app) {
            val err = runCatching {
                if (key.isEmpty()) throw IOException("API key is required")
                val r = req("GET", "$MDBLIST_API/user?apikey=${enc(key)}")
                if (r.code !in 200..299) throw IOException("MDBList rejected the API key (HTTP ${r.code})")
                val o = runCatching { JSONObject(r.body) }.getOrNull()
                val user = o?.optString("username")?.ifBlank { o.optString("patron_status") }.orEmpty().ifBlank { "Connected" }
                prefs(app).edit().putString("mdblist.apiKey", key).putString("mdblist.user", user).commitOrFail()
                credentialsChanged(app, "mdblist")
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectMdblist(ctx: Context) {
        prefs(ctx).edit().remove("mdblist.apiKey").remove("mdblist.user").apply()
        credentialsChanged(ctx.applicationContext, "mdblist")
    }

    fun connectLetterboxd(ctx: Context, rawUser: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        post(app) {
            val err = runCatching {
                val user = TrackersCore.cleanLetterboxdUsername(rawUser) ?: throw IOException("Enter a valid Letterboxd username")
                val r = req("GET", "https://letterboxd.com/${enc(user)}/rss/", mapOf("Accept" to "application/rss+xml, application/xml, text/xml"))
                if (r.code == 404) throw IOException("Letterboxd user \"$user\" not found (or private)")
                if (r.code !in 200..299) throw IOException("Letterboxd returned HTTP ${r.code}")
                prefs(app).edit().putString("letterboxd.username", user).commitOrFail()
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectLetterboxd(ctx: Context) = prefs(ctx).edit().remove("letterboxd.username").apply()

    fun connectMediaTracker(ctx: Context, rawUrl: String, token: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        post(app) {
            val err = runCatching {
                val base = TrackersCore.normalizeUrl(rawUrl) ?: throw IOException("Enter a valid server URL")
                val tok = token.trim()
                if (tok.isEmpty()) throw IOException("Application Token is required")
                var r = req("GET", "$base/api/user?token=${enc(tok)}")
                if (r.code == 404) r = req("GET", "$base/api/configuration?token=${enc(tok)}")
                if (r.code !in 200..299) throw IOException("MediaTracker returned HTTP ${r.code}")
                val name = runCatching { JSONObject(r.body).optString("name") }.getOrDefault("").ifBlank { "Connected" }
                prefs(app).edit().putString("mediatracker.url", base).putString("mediatracker.token", tok)
                    .putString("mediatracker.user", name).commitOrFail()
                credentialsChanged(app, "mediatracker")
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectMediaTracker(ctx: Context) {
        prefs(ctx).edit().remove("mediatracker.url").remove("mediatracker.token").remove("mediatracker.user").apply()
        credentialsChanged(ctx.applicationContext, "mediatracker")
    }

    fun connectRyot(ctx: Context, rawWebhook: String, rawServer: String, token: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        post(app) {
            val err = runCatching {
                val wh = if (rawWebhook.isBlank()) "" else (TrackersCore.normalizeUrl(rawWebhook) ?: throw IOException("Invalid Sink Webhook URL"))
                val srv = if (rawServer.isBlank()) "" else (TrackersCore.normalizeUrl(rawServer) ?: throw IOException("Invalid Server URL"))
                val tok = token.trim()
                if (wh.isEmpty() && (srv.isEmpty() || tok.isEmpty())) throw IOException("Provide a Ryot Sink Webhook URL, or Server URL + API Token")
                if (srv.isNotEmpty() && tok.isNotEmpty()) {
                    val r = req("POST", "$srv/backend/graphql", mapOf("Authorization" to "Bearer $tok"),
                        JSONObject().put("query", "{ __typename }"))
                    if (r.code == 401 || r.code == 403) throw IOException("Ryot rejected the API token")
                    if (r.code !in 200..299) throw IOException("Ryot returned HTTP ${r.code}")
                }
                prefs(app).edit().putString("ryot.webhookUrl", wh).putString("ryot.url", srv).putString("ryot.token", tok).commitOrFail()
                credentialsChanged(app, "ryot")
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectRyot(ctx: Context) {
        prefs(ctx).edit().remove("ryot.webhookUrl").remove("ryot.url").remove("ryot.token").apply()
        credentialsChanged(ctx.applicationContext, "ryot")
    }

    fun connectYamtrack(ctx: Context, rawWebhook: String, onDone: (String?) -> Unit) {
        val url = TrackersCore.normalizeUrl(rawWebhook)
        if (url == null) { onDone("Enter a valid Yamtrack Jellyfin webhook URL"); return }
        runCatching { prefs(ctx).edit().putString("yamtrack.webhookUrl", url).commitOrFail() }
            .onFailure { onDone(it.message); return }
        credentialsChanged(ctx.applicationContext, "yamtrack")
        onDone(null)
    }

    fun disconnectYamtrack(ctx: Context) {
        prefs(ctx).edit().remove("yamtrack.webhookUrl").apply()
        credentialsChanged(ctx.applicationContext, "yamtrack")
    }

    fun connectWatcharr(ctx: Context, rawUrl: String, user: String, pass: String, token: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        post(app) {
            val err = runCatching {
                val base = TrackersCore.normalizeUrl(rawUrl) ?: throw IOException("Enter a valid Watcharr URL")
                val finalTok: String
                val finalUser: String
                if (pass.isNotEmpty()) {
                    val u = user.trim()
                    if (u.isEmpty()) throw IOException("Username is required")
                    val body = JSONObject().put("username", u).put("password", pass)
                    var r = req("POST", "$base/api/auth/", body = body)
                    if (r.code == 404 || r.code == 405) r = req("POST", "$base/api/auth/login", body = body)
                    if (r.code !in 200..299) throw IOException("Watcharr sign-in failed (HTTP ${r.code})")
                    finalTok = JSONObject(r.body).optString("token").takeIf { it.isNotBlank() } ?: throw IOException("Watcharr returned no token")
                    finalUser = u
                } else {
                    val tok = token.trim()
                    if (tok.isEmpty()) throw IOException("Enter username + password, or a JWT token")
                    val r = req("GET", "$base/api/watched", mapOf("Authorization" to "Bearer $tok"))
                    if (r.code !in 200..299) throw IOException("Watcharr rejected the token (HTTP ${r.code})")
                    finalTok = tok
                    finalUser = user.trim().ifBlank { "Token" }
                }
                prefs(app).edit().putString("watcharr.url", base).putString("watcharr.token", finalTok)
                    .putString("watcharr.user", finalUser).commitOrFail()
                credentialsChanged(app, "watcharr")
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectWatcharr(ctx: Context) {
        prefs(ctx).edit().remove("watcharr.url").remove("watcharr.token").remove("watcharr.user").apply()
        credentialsChanged(ctx.applicationContext, "watcharr")
    }

    fun connectWebhook(ctx: Context, rawUrl: String, bearer: String, format: String, onDone: (String?) -> Unit) {
        val url = TrackersCore.normalizeUrl(rawUrl)
        if (url == null) { onDone("Enter a valid webhook URL"); return }
        runCatching {
            prefs(ctx).edit().putString("webhook.url", url).putString("webhook.token", bearer.trim())
                .putString("webhook.format", if (format.equals("json", true)) "json" else "jellyfin").commitOrFail()
        }.onFailure { onDone(it.message); return }
        credentialsChanged(ctx.applicationContext, "webhook")
        onDone(null)
    }

    fun disconnectWebhook(ctx: Context) {
        prefs(ctx).edit().remove("webhook.url").remove("webhook.token").apply()
        credentialsChanged(ctx.applicationContext, "webhook")
    }

    // endregion

    // region Sync & Push

    fun syncAll(ctx: Context, onDone: (SyncOutcome) -> Unit) {
        val app = ctx.applicationContext
        val nothing = SyncOutcome(TrackerSyncData.EMPTY, emptyList(), null)
        if (!anyConnected(app)) { main.post { onDone(nothing) }; return }
        val gen = pin(app).gen
        post(app) {
            // Replay queued writes first so the pull doesn't bring back something the user already changed here.
            flushPushQueue(app)
            val watched = LinkedHashSet<String>()
            val historyMap = LinkedHashMap<String, TraktHistoryItem>()
            val watchlist = LinkedHashSet<String>()
            val synced = ArrayList<String>()
            val issues = ArrayList<String>()
            var partial = false // some of a tracker's marks couldn't be fetched this time

            fun absorb(d: TrackerSyncData) {
                watched += d.watchedKeys
                watchlist += d.watchlistIds
                for (h in d.history) historyMap[h.imdb] = TrackersCore.mergeHistory(historyMap[h.imdb], h)
            }

            if (simklConnected(app)) {
                runCatching {
                    val r = req("GET", "$SIMKL_API/sync/all-items/movies,shows,anime/?extended=full",
                        mapOf("simkl-api-key" to get(app, "simkl.clientId"), "Authorization" to "Bearer ${get(app, "simkl.accessToken")}"))
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    absorb(TrackersCore.parseSimklAllItems(JSONObject(r.body)))
                    synced += "Simkl"
                }.onFailure { issues += "Simkl (${it.message})"; partial = true }
            }
            if (mdblistConnected(app)) {
                runCatching {
                    val key = get(app, "mdblist.apiKey")
                    val r = req("GET", "$MDBLIST_API/sync/watched?apikey=${enc(key)}")
                    if (r.code in 200..299) {
                        val trimmed = r.body.trim()
                        val obj = if (trimmed.startsWith("{")) runCatching { JSONObject(trimmed) }.getOrNull() else null
                        val arr = if (trimmed.startsWith("[")) runCatching { JSONArray(trimmed) }.getOrNull() else null
                        absorb(TrackersCore.parseMdblistWatched(obj, arr))
                    } else if (r.code == 401 || r.code == 403) throw IOException("HTTP ${r.code}")
                    else partial = true
                    val wl = req("GET", "$MDBLIST_API/watchlist/items?apikey=${enc(key)}")
                    if (wl.code in 200..299) {
                        val root = runCatching { JSONObject(wl.body) }.getOrNull()
                        for (k in listOf("movies", "shows")) {
                            val a = root?.optJSONArray(k) ?: continue
                            for (i in 0 until a.length()) TrackersCore.extractImdb(a.optJSONObject(i))?.let { watchlist += it }
                        }
                    }
                    synced += "MDBList"
                }.onFailure { issues += "MDBList (${it.message})"; partial = true }
            }
            if (mediaTrackerConnected(app)) {
                runCatching {
                    val base = get(app, "mediatracker.url"); val tok = get(app, "mediatracker.token")
                    for ((mt, isSeries) in listOf("movie" to false, "tv" to true)) {
                        val r = req("GET", "$base/api/items?mediaType=$mt&token=${enc(tok)}")
                        if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                        val (data, ids) = TrackersCore.parseMediaTrackerItems(JSONArray(r.body), isSeries)
                        synchronized(lock) { for ((k, v) in ids) mediaTrackerIds[idKey(k)] = v }
                        absorb(data)
                    }
                    synced += "MediaTracker"
                }.onFailure { issues += "MediaTracker (${it.message})"; partial = true }
            }
            if (ryotConnected(app) && get(app, "ryot.url").isNotEmpty() && get(app, "ryot.token").isNotEmpty()) {
                runCatching {
                    absorb(syncRyot(app))
                    synced += "Ryot"
                }.onFailure { issues += "Ryot (${it.message})"; partial = true }
            }
            if (watcharrConnected(app)) {
                runCatching {
                    val r = req("GET", "${get(app, "watcharr.url")}/api/watched",
                        mapOf("Authorization" to "Bearer ${get(app, "watcharr.token")}"))
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    val list = JSONArray(r.body)
                    rememberWatcharr(list)
                    absorb(TrackersCore.parseWatcharrList(list))
                    synced += "Watcharr"
                }.onFailure { issues += "Watcharr (${it.message})"; partial = true }
            }
            if (letterboxdConnected(app)) {
                runCatching {
                    val user = get(app, "letterboxd.username")
                    val r = req("GET", "https://letterboxd.com/${enc(user)}/rss/", mapOf("Accept" to "application/rss+xml, application/xml, text/xml"))
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    val entries = TrackersCore.parseLetterboxdRss(r.body)
                    val lbCache = runCatching { JSONObject(prefs(app).getString(KEY_LB_CACHE, "{}") ?: "{}") }.getOrElse { JSONObject() }
                    var lookups = 0
                    for (e in entries) {
                        val ck = "${e.title.lowercase()}|${e.year}"
                        var imdb = lbCache.optString(ck).takeIf { it.isNotEmpty() }
                        if (imdb == null && lookups < 35) {
                            lookups++
                            val found = runCatching { Cinemeta.search("movie", e.title, "CosmiStream/${BuildConfig.VERSION_NAME}") }.getOrNull()
                            if (found == null) { partial = true; continue } // don't remember "unknown" while offline
                            val hits = found
                            val best = hits.firstOrNull {
                                val hy = TrackersCore.parseYear(it.releaseInfo)
                                it.name.equals(e.title, true) && (e.year == 0 || hy == 0 || kotlin.math.abs(hy - e.year) <= 1)
                            } ?: hits.firstOrNull {
                                val hy = TrackersCore.parseYear(it.releaseInfo)
                                e.year == 0 || hy == 0 || kotlin.math.abs(hy - e.year) <= 1
                            }
                            imdb = best?.id?.takeIf { MediaRef.isImdb(it) } ?: ""
                            lbCache.put(ck, imdb)
                        }
                        if (!imdb.isNullOrEmpty()) {
                            watched += imdb
                            absorb(TrackerSyncData(setOf(imdb), listOf(TraktHistoryItem(imdb, "movie", e.title, e.year, e.watchedAt, 1)), emptySet()))
                        }
                    }
                    prefs(app).edit().putString(KEY_LB_CACHE, lbCache.toString()).apply()
                    synced += "Letterboxd"
                }.onFailure { issues += "Letterboxd (${it.message})"; partial = true }
            }

            // A pull that worked proves those credentials; other rejected writes still need a reconnect.
            for (name in synced) setAuthFailed(app, name.lowercase(), false)
            for (name in needsReconnect(app)) issues += "reconnect $name (credentials rejected)"
            val pending = pendingPushes(app)
            if (pending > 0) issues += "$pending tracker change${if (pending == 1) "" else "s"} waiting to retry"
            var keys: Set<String> = watched
            var histList = historyMap.values.toList()
            // A tracker that didn't answer keeps what it told us before.
            if (partial && synced.isNotEmpty()) {
                keys = watched + watchedKeys(app)
                histList = TrackersCore.mergeHistories(histList, history(app))
            }
            histList = histList.sortedByDescending { it.lastWatchedAt }
            val outcome = SyncOutcome(TrackerSyncData(keys, histList, watchlist), synced,
                if (issues.isEmpty()) null else "Sync issues: ${issues.joinToString(", ")}")
            synchronized(lock) {
                if (accountGen.get() == gen && (synced.isNotEmpty() || !anyConnected(app))) saveSynced(app, keys, histList, true)
            }
            // Always called (the caller waits for it); empty when the account changed meanwhile.
            main.post { onDone(if (accountGen.get() == gen) outcome else nothing) }
        }
    }

    fun scrobbleAll(ctx: Context, action: String, ref: MediaRef, progress: Double) {
        val app = ctx.applicationContext
        if (!anyConnected(app)) return
        post(app) {
            val finished = action == "stop" && progress >= 80.0 && (ref.isEpisode || ref.type == "movie")
            if (simklConnected(app)) simklScrobble(app, action, ref, progress, finished)
            if (finished) {
                val body = TraktPayloads.history(listOf(ref), TraktPayloads.isoNow(System.currentTimeMillis()))
                if (mdblistConnected(app)) deliver(app, rawOp("mdblist", "POST", "/sync/watched", body), true)
                if (mediaTrackerConnected(app)) pushMediaTrackerSeen(app, ref)
                if (watcharrConnected(app)) pushWatcharrWatched(app, ref)
            }
            sendHooks(app, action, ref, progress)
        }
    }

    fun setWatchedAll(ctx: Context, refs: List<MediaRef>, watched: Boolean) {
        val app = ctx.applicationContext
        if (refs.isEmpty() || !anyConnected(app)) return
        post(app) {
            // Also out of the pulled marks, which a failing tracker would otherwise keep alive.
            if (!watched) {
                val gone = refs.map { it.stremioId }.toSet()
                saveSynced(app, watchedKeys(app) - gone, history(app).filterNot { it.imdb in gone }, false)
            }
            val nowIso = if (watched) TraktPayloads.isoNow(System.currentTimeMillis()) else null
            val body = TraktPayloads.history(refs, nowIso)
            if (simklConnected(app)) {
                deliver(app, rawOp("simkl", "POST", if (watched) "/sync/history" else "/sync/history/remove", body), true)
            }
            if (watched && mdblistConnected(app)) deliver(app, rawOp("mdblist", "POST", "/sync/watched", body), true)
            if (watched && mediaTrackerConnected(app)) for (r in refs) pushMediaTrackerSeen(app, r)
            if (watched && watcharrConnected(app)) for (r in refs) pushWatcharrWatched(app, r)
            if (watched) {
                // A Jellyfin-style play is a movie or an episode; a whole-show ref has no webhook equivalent.
                for (r in refs) if (r.isEpisode || r.type == "movie") sendHooks(app, "stop", r, 100.0)
            }
        }
    }

    /**
     * Library add / remove -> tracker watchlists. [hasLocalHistory]: the app has watched / in-progress records for
     * this title (removing it from Simkl's lists would then also wipe that history, see below).
     */
    fun setWatchlistedAll(ctx: Context, imdb: String, type: String, add: Boolean, hasLocalHistory: Boolean = false) {
        val app = ctx.applicationContext
        if (!MediaRef.isImdb(imdb) || !anyConnected(app)) return
        post(app) {
            // Simkl has no separate "remove from watchlist": /sync/history/remove drops the title from every list AND
            // deletes all its watch history. Only send it for titles nobody has watched (locally or per the synced
            // tracker history); otherwise leave the Simkl entry alone so the user's history survives.
            val watchedSomewhere = hasLocalHistory || watchedKeys(app).any { it == imdb || it.startsWith("$imdb:") } ||
                history(app).any { it.imdb == imdb }
            if (simklConnected(app) && (add || !watchedSomewhere)) {
                if (add) {
                    val key = if (type == "series") "shows" else "movies"
                    val entry = JSONObject().put("to", "plantowatch").put("ids", JSONObject().put("imdb", imdb))
                    deliver(app, rawOp("simkl", "POST", "/sync/add-to-list", JSONObject().put(key, JSONArray().put(entry))), true)
                } else {
                    deliver(app, rawOp("simkl", "POST", "/sync/history/remove", TraktPayloads.watchlist(listOf(imdb to type))), true)
                }
            }
            if (mdblistConnected(app)) {
                val key = if (type == "series") "shows" else "movies"
                val path = if (add) "/watchlist/items/add" else "/watchlist/items/remove"
                deliver(app, rawOp("mdblist", "POST", path, JSONObject().put(key, JSONArray().put(JSONObject().put("imdb", imdb)))), true)
            }
            if (mediaTrackerConnected(app)) {
                deliver(app, actionOp("mediatracker", "mt.watchlist", imdb, type == "series").put("add", add), true)
            }
            if (watcharrConnected(app)) {
                val op = actionOp("watcharr", if (add) "wa.status" else "wa.unplan", imdb, type == "series")
                if (add) op.put("status", "PLANNED")
                deliver(app, op, true)
            }
        }
    }

    private fun pushMediaTrackerSeen(app: Context, ref: MediaRef) {
        if (ref.type == "series" && !ref.isEpisode) return // the by-external-id seen call needs an episode for a show
        val body = JSONObject().put("mediaType", if (ref.type == "movie") "movie" else "tv")
            .put("id", JSONObject().put("imdbId", ref.imdb))
        if (ref.isEpisode) {
            body.put("seasonNumber", ref.season)
            body.put("episodeNumber", ref.episode)
        }
        deliver(app, rawOp("mediatracker", "PUT", "/api/seen/by-external-id", body), true)
    }

    private fun pushWatcharrWatched(app: Context, ref: MediaRef) {
        val op = actionOp("watcharr", if (ref.isEpisode) "wa.episode" else "wa.status", ref.imdb, ref.type == "series")
        if (ref.isEpisode) op.put("s", ref.season).put("e", ref.episode) else op.put("status", "FINISHED")
        deliver(app, op, true)
    }

    /** Simkl scrobble; a finished play that can't get through is queued as a /sync/history entry (like Trakt). */
    private fun simklScrobble(app: Context, action: String, ref: MediaRef, progress: Double, finished: Boolean) {
        try {
            runOp(app, rawOp("simkl", "POST", "/scrobble/$action", TraktPayloads.scrobble(ref, progress)))
        } catch (e: PushException) {
            if (finished && (e.retryable || e.auth)) enqueuePush(app, simklHistoryOp(ref))
            else Log.w(TAG, "Simkl scrobble failed: ${LogRedact.text(e.message)}")
        } catch (e: IOException) {
            Log.w(TAG, "Simkl scrobble failed: ${LogRedact.text(e.message)}")
            if (finished) enqueuePush(app, simklHistoryOp(ref))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Simkl scrobble failed: ${LogRedact.text(e.message)}")
        }
    }

    private fun simklHistoryOp(ref: MediaRef): JSONObject =
        rawOp("simkl", "POST", "/sync/history", TraktPayloads.history(listOf(ref), TraktPayloads.isoNow(System.currentTimeMillis())))

    /** Ryot sink / Yamtrack / custom webhook. URLs are re-read at send time; only a failed "stop" is queued. */
    private fun sendHooks(app: Context, action: String, ref: MediaRef, progress: Double) {
        val targets = buildList {
            if (ryotConnected(app) && get(app, "ryot.webhookUrl").isNotEmpty()) add("ryot")
            if (yamtrackConnected(app)) add("yamtrack")
            if (webhookConnected(app)) add("webhook")
        }
        for (t in targets) {
            val op = actionOp(t, "hook", ref.imdb, ref.type == "series")
                .put("type", ref.type).put("title", ref.title).put("action", action).put("progress", progress)
            ref.season?.let { op.put("s", it) }
            ref.episode?.let { op.put("e", it) }
            deliver(app, op, action == "stop")
        }
    }

    private fun runHook(app: Context, t: String, op: JSONObject) {
        val ref = MediaRef.of(op.optString("imdb"), op.optString("type", "movie"),
            if (op.has("s")) op.optInt("s") else null, if (op.has("e")) op.optInt("e") else null,
            op.optString("title")) ?: return
        val action = op.optString("action").ifBlank { "stop" }
        val progress = op.optDouble("progress", 100.0)
        val json = t == "webhook" && get(app, "webhook.format").equals("json", true)
        val payload = if (json) TrackersCore.genericJsonPayload(action, ref, progress, BuildConfig.VERSION_NAME)
            else TrackersCore.jellyfinWebhookPayload(action, ref, progress)
        if (t == "ryot") {
            // Ryot's Jellyfin sink needs a TMDb id (IMDb-only payloads fail). For an episode it reads the show's id
            // from SeriesProvider_tmdb; Provider_* would be the episode's own ids.
            val tmdb = tmdbFor(app, ref.imdb, ref.type == "series")
            if (tmdb > 0) {
                if (ref.isEpisode) payload.put("SeriesProvider_tmdb", tmdb.toString()).put("SeriesProvider_imdb", ref.imdb)
                else payload.put("Provider_tmdb", tmdb.toString())
            }
        }
        push(app, t, "POST", "", payload)
    }

    // endregion

    // region Ryot pull (GraphQL)

    /**
     * Pulls Ryot's "Completed" collection. userMetadataList only returns Ryot metadata ids, so each new id is looked
     * up with metadataDetails (identifier + source, e.g. a TMDB id) and mapped to IMDb through Cinemeta; the mapping is
     * cached. GraphQL errors fail the sync instead of being skipped.
     */
    private fun syncRyot(app: Context): TrackerSyncData {
        val srv = get(app, "ryot.url"); val tok = get(app, "ryot.token")
        val cols = ryotQuery(srv, tok, "query { userCollectionsList { response { id name } } }", JSONObject())
        val colArr = cols.optJSONObject("userCollectionsList")?.optJSONArray("response")
        var completedId: String? = null
        if (colArr != null) for (i in 0 until colArr.length()) {
            val c = colArr.optJSONObject(i) ?: continue
            if (c.optString("name").equals("Completed", true)) completedId = c.optString("id")
        }
        if (completedId.isNullOrEmpty()) throw IOException("Ryot has no \"Completed\" collection")
        val listQ = "query(\$input: UserMetadataListInput!) { userMetadataList(input: \$input) { response { details { nextPage } items } } }"
        val detailsQ = "query(\$id: String!) { metadataDetails(metadataId: \$id) { response { identifier source title publishYear } } }"
        val cache = runCatching { JSONObject(prefs(app).getString(KEY_RYOT_CACHE, "{}") ?: "{}") }.getOrElse { JSONObject() }
        val watched = LinkedHashSet<String>()
        val history = ArrayList<TraktHistoryItem>()
        var lookups = 0
        try {
            for (lot in listOf("MOVIE", "SHOW")) {
                val series = lot == "SHOW"
                var page: Int? = 1
                var pages = 0
                while (page != null && pages++ < 50) {
                    val coll = JSONObject().put("collectionId", completedId).put("presence", "PRESENT_IN").put("strategy", "AND")
                    val input = JSONObject().put("lot", lot)
                        .put("filter", JSONObject().put("collections", JSONArray().put(coll)))
                        .put("search", JSONObject().put("page", page))
                    val resp = ryotQuery(srv, tok, listQ, JSONObject().put("input", input))
                        .optJSONObject("userMetadataList")?.optJSONObject("response")
                        ?: throw IOException("Ryot returned no userMetadataList")
                    val next = resp.optJSONObject("details")?.optInt("nextPage", 0) ?: 0
                    page = if (next > page) next else null
                    val items = resp.optJSONArray("items") ?: continue
                    for (i in 0 until items.length()) {
                        val metaId = items.optString(i)
                        if (metaId.isEmpty()) continue
                        var hit = cache.optJSONObject(metaId)
                        if (hit == null) {
                            if (lookups >= RYOT_LOOKUPS_PER_SYNC) continue // more next sync
                            lookups++
                            hit = ryotResolve(app, srv, tok, detailsQ, metaId, series) ?: continue
                            cache.put(metaId, hit)
                        }
                        val imdb = hit.optString("imdb")
                        if (!MediaRef.isImdb(imdb)) continue
                        watched += imdb
                        history += TraktHistoryItem(imdb, if (series) "series" else "movie",
                            hit.optString("title").ifBlank { imdb }, hit.optInt("year", 0), 0L, 1)
                    }
                }
            }
        } finally {
            prefs(app).edit().putString(KEY_RYOT_CACHE, cache.toString()).apply()
        }
        return TrackerSyncData(watched, history, emptySet())
    }

    /** One Ryot GraphQL call: non-2xx and GraphQL "errors" are failures. Returns "data". */
    private fun ryotQuery(srv: String, tok: String, query: String, variables: JSONObject): JSONObject {
        val r = req("POST", "$srv/backend/graphql", mapOf("Authorization" to "Bearer $tok"),
            JSONObject().put("query", query).put("variables", variables))
        if (r.code == 401 || r.code == 403) throw IOException("Ryot rejected the API token (HTTP ${r.code})")
        if (r.code !in 200..299) throw IOException("Ryot HTTP ${r.code}")
        val root = runCatching { JSONObject(r.body) }.getOrNull() ?: throw IOException("Ryot returned invalid JSON")
        val errors = root.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            val msg = errors.optJSONObject(0)?.optString("message").orEmpty().ifBlank { "GraphQL error" }
            throw IOException("Ryot: " + if (msg.length > 120) msg.take(120) + "…" else msg)
        }
        return root.optJSONObject("data") ?: throw IOException("Ryot returned no data")
    }

    /** metadataDetails -> {imdb, title, year}; imdb "" when it can't be mapped, null when Cinemeta is unreachable. */
    private fun ryotResolve(app: Context, srv: String, tok: String, detailsQ: String, metaId: String, series: Boolean): JSONObject? {
        val data = try {
            ryotQuery(srv, tok, detailsQ, JSONObject().put("id", metaId))
        } catch (e: IOException) {
            if (e.message.orEmpty().startsWith("Ryot: ")) return JSONObject().put("imdb", "") // GraphQL error for this item
            throw e
        }
        val d = data.optJSONObject("metadataDetails")?.optJSONObject("response") ?: return JSONObject().put("imdb", "")
        val identifier = d.optString("identifier").trim()
        val source = d.optString("source").uppercase()
        val title = d.optString("title")
        val year = d.optInt("publishYear", 0)
        var imdb = ""
        if (MediaRef.isImdb(identifier)) {
            imdb = identifier
        } else if ((source == "TMDB" || source == "TVDB") && identifier.toLongOrNull() != null && title.isNotBlank()) {
            imdb = try {
                imdbFromCinemeta(app, title, year, series, source == "TMDB", identifier.toLong())
            } catch (e: IOException) {
                return null
            }
        }
        return JSONObject().put("imdb", imdb).put("title", title).put("year", year)
    }

    // endregion

    // region MediaTracker / Watcharr writes that need an id lookup

    /**
     * PUT / DELETE /api/watchlist?mediaItemId=… MediaTracker has no watchlist call by external id, so a title that
     * wasn't in the last pull is looked up with /api/search (by its Cinemeta title) and matched on imdbId / tmdbId.
     */
    private fun mediaTrackerWatchlistNow(app: Context, imdb: String, series: Boolean, add: Boolean) {
        val id = mediaTrackerResolveId(app, imdb, series)
        if (id == null) {
            if (!add) return // not in MediaTracker at all: nothing to remove
            throw PushException("MediaTracker has no item for $imdb", 404, false)
        }
        push(app, "mediatracker", if (add) "PUT" else "DELETE", "/api/watchlist?mediaItemId=$id", null)
    }

    private fun mediaTrackerResolveId(app: Context, imdb: String, series: Boolean): Long? {
        synchronized(lock) { mediaTrackerIds[idKey(imdb)] }?.let { return it }
        val meta = cinemetaIds(app, imdb, series) ?: return null
        if (meta.name.isBlank()) return null
        val r = push(app, "mediatracker", "GET", "/api/search?q=${enc(meta.name)}&mediaType=${if (series) "tv" else "movie"}", null)
        val arr = runCatching { JSONArray(r.body) }.getOrNull() ?: return null
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optLong("id", -1L)
            if (id < 0) continue
            val tmdb = item.optLong("tmdbId", -1L)
            if (item.optString("imdbId") == imdb || (meta.tmdb > 0 && tmdb == meta.tmdb)) {
                synchronized(lock) { mediaTrackerIds[idKey(imdb)] = id }
                return id
            }
        }
        return null
    }

    /** Rebuilds the IMDb -> Watcharr watched-entry map from a GET /api/watched list. */
    private fun rememberWatcharr(arr: JSONArray) {
        val fresh = LinkedHashMap<String, WatcharrEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", -1L)
            if (id < 0) continue
            val imdb = TrackersCore.extractImdb(o.optJSONObject("content")) ?: TrackersCore.extractImdb(o) ?: continue
            fresh[idKey(imdb)] = WatcharrEntry(id, o.optString("status").uppercase())
        }
        synchronized(lock) {
            watcharrEntries.keys.removeAll { it.startsWith(idKey("")) }
            watcharrEntries.putAll(fresh)
        }
    }

    private fun watcharrEntry(app: Context, imdb: String): WatcharrEntry? {
        synchronized(lock) { watcharrEntries[idKey(imdb)] }?.let { return it }
        val r = push(app, "watcharr", "GET", "/api/watched", null)
        runCatching { JSONArray(r.body) }.getOrNull()?.let { rememberWatcharr(it) }
        return synchronized(lock) { watcharrEntries[idKey(imdb)] }
    }

    /** POST /api/watched {contentType, tmdbId, status}: Watcharr keys content by TMDB id, resolved via Cinemeta. */
    private fun watcharrCreate(app: Context, imdb: String, series: Boolean, status: String): WatcharrEntry? {
        var offline: IOException? = null
        var tmdb = synchronized(lock) { tmdbCache(app)[(if (series) "tv:" else "movie:") + imdb] } ?: try {
            cinemetaIds(app, imdb, series)?.tmdb ?: 0L
        } catch (e: IOException) {
            offline = e
            0L
        }
        if (tmdb <= 0) tmdb = watcharrSearchTmdb(app, imdb, series)
        if (tmdb <= 0) offline?.let { throw it } // keep the write queued
        if (tmdb <= 0) throw PushException("Watcharr: no TMDB id for $imdb", 404, false)
        val body = JSONObject().put("contentType", if (series) "tv" else "movie").put("tmdbId", tmdb)
            .put("contentId", tmdb) // pre-"tmdbId" Watcharr releases
            .put("status", status).put("rating", 0)
        val r = push(app, "watcharr", "POST", "/api/watched", body)
        val id = runCatching { JSONObject(r.body).optLong("id", -1L) }.getOrDefault(-1L)
        if (id < 0) return null
        val e = WatcharrEntry(id, status)
        synchronized(lock) { watcharrEntries[idKey(imdb)] = e }
        return e
    }

    /** Fallback TMDB lookup through Watcharr's own search ("imdb:tt…" goes to TMDB's find-by-external-id). */
    private fun watcharrSearchTmdb(app: Context, imdb: String, series: Boolean): Long {
        try {
            val r = push(app, "watcharr", "GET", "/api/search?query=${enc("imdb:$imdb")}", null)
            val results = runCatching { JSONObject(r.body).optJSONArray("results") }.getOrNull() ?: return 0
            for (i in 0 until results.length()) {
                val m = results.optJSONObject(i) ?: continue
                val type = m.optString("type").lowercase()
                if (series != (type == "tv" || type == "show")) continue
                val tmdb = m.optJSONObject("ids")?.optLong("tmdb", 0L) ?: 0L
                if (tmdb > 0) return tmdb
            }
        } catch (e: PushException) {
            if (e.auth || e.retryable) throw e // otherwise: an older Watcharr without this search
        }
        return 0
    }

    /** Watched / planned status for a title. Never downgrades a watched or in-progress entry to PLANNED. */
    private fun watcharrSetStatus(app: Context, imdb: String, series: Boolean, status: String) {
        val e = watcharrEntry(app, imdb)
        if (e == null) {
            watcharrCreate(app, imdb, series, status)
            return
        }
        if (status == e.status || status == "PLANNED") return
        push(app, "watcharr", "PUT", "/api/watched/${e.id}", JSONObject().put("status", status))
        synchronized(lock) { watcharrEntries[idKey(imdb)] = WatcharrEntry(e.id, status) }
    }

    /** POST /api/watched/episode; creates the show as WATCHING first when it isn't on the list. */
    private fun watcharrEpisode(app: Context, imdb: String, season: Int, episode: Int) {
        val e = watcharrEntry(app, imdb) ?: watcharrCreate(app, imdb, true, "WATCHING")
            ?: throw PushException("Watcharr didn't return the new entry", 502, false)
        push(app, "watcharr", "POST", "/api/watched/episode", JSONObject().put("watchedId", e.id)
            .put("seasonNumber", season).put("episodeNumber", episode).put("status", "FINISHED"))
    }

    /** Library removal: deletes the Watcharr entry only while it is still PLANNED (keeps watched history/ratings). */
    private fun watcharrUnplan(app: Context, imdb: String) {
        val e = watcharrEntry(app, imdb) ?: return
        if (e.status != "PLANNED") return
        push(app, "watcharr", "DELETE", "/api/watched/${e.id}", null)
        synchronized(lock) { watcharrEntries.remove(idKey(imdb)) }
    }

    // endregion

    // region Tracker writes: send, classify, retry queue

    /** A tracker write that didn't get a 2xx. [retryable]: 429 / 5xx; [auth]: credentials rejected. */
    private class PushException(msg: String, val status: Int, val auth: Boolean) : IOException(msg) {
        val retryable: Boolean get() = !auth && (status == 429 || status >= 500)
    }

    fun trackerName(id: String?): String = when (id) {
        "simkl" -> "Simkl"
        "mdblist" -> "MDBList"
        "mediatracker" -> "MediaTracker"
        "watcharr" -> "Watcharr"
        "ryot" -> "Ryot"
        "yamtrack" -> "Yamtrack"
        "webhook" -> "Webhook"
        else -> id.orEmpty()
    }

    private fun pushConnected(app: Context, t: String?): Boolean = when (t) {
        "simkl" -> simklConnected(app)
        "mdblist" -> mdblistConnected(app)
        "mediatracker" -> mediaTrackerConnected(app)
        "watcharr" -> watcharrConnected(app)
        "ryot" -> get(app, "ryot.webhookUrl").isNotEmpty()
        "yamtrack" -> yamtrackConnected(app)
        "webhook" -> webhookConnected(app)
        else -> false
    }

    private fun authFailedSet(app: Context): MutableSet<String> =
        prefs(app).getStringSet(KEY_AUTH_FAILED, null).orEmpty().toMutableSet()

    private fun setAuthFailed(app: Context, t: String, failed: Boolean) {
        synchronized(lock) {
            val cur = authFailedSet(app)
            val changed = if (failed) cur.add(t) else cur.remove(t)
            if (changed) prefs(app).edit().putStringSet(KEY_AUTH_FAILED, cur).apply()
        }
    }

    /** Tracker names whose credentials were rejected by a write and need reconnecting. */
    fun needsReconnect(ctx: Context): List<String> {
        val app = ctx.applicationContext
        return authFailedSet(app).filter { pushConnected(app, it) }.map { trackerName(it) }
    }

    fun pendingPushes(ctx: Context): Int = synchronized(lock) { loadQueue(ctx.applicationContext).size }

    /** A (re)connect or disconnect: clears the tracker's "reconnect" flag and its server-specific id caches. */
    private fun credentialsChanged(app: Context, t: String) {
        setAuthFailed(app, t, false)
        synchronized(lock) {
            when (t) {
                "mediatracker" -> mediaTrackerIds.clear()
                "watcharr" -> watcharrEntries.clear()
                "ryot" -> prefs(app).edit().remove(KEY_RYOT_CACHE).apply()
                else -> {}
            }
        }
    }

    /**
     * Sends one request to a tracker, adding its base URL and credentials from the current prefs. Returns on 2xx,
     * otherwise throws [PushException] (401/403 also flag the tracker for a reconnect — Watcharr uses 403 for rejected
     * content, so only its 401 counts).
     */
    private fun push(app: Context, t: String, method: String, path: String, body: JSONObject?): RawResp {
        if (!pushConnected(app, t)) throw PushException("${trackerName(t)} is not connected", 400, false)
        val sep = if ('?' in path) "&" else "?"
        val headers = LinkedHashMap<String, String>()
        val url = when (t) {
            "simkl" -> {
                headers["simkl-api-key"] = get(app, "simkl.clientId")
                headers["Authorization"] = "Bearer ${get(app, "simkl.accessToken")}"
                SIMKL_API + path
            }
            "mdblist" -> "$MDBLIST_API$path${sep}apikey=${enc(get(app, "mdblist.apiKey"))}"
            "mediatracker" -> "${get(app, "mediatracker.url")}$path${sep}token=${enc(get(app, "mediatracker.token"))}"
            "watcharr" -> {
                headers["Authorization"] = "Bearer ${get(app, "watcharr.token")}"
                get(app, "watcharr.url") + path
            }
            "ryot" -> get(app, "ryot.webhookUrl")
            "yamtrack" -> get(app, "yamtrack.webhookUrl")
            else -> {
                val bearer = get(app, "webhook.token")
                if (bearer.isNotEmpty()) headers["Authorization"] = "Bearer $bearer"
                get(app, "webhook.url")
            }
        }
        val r = req(method, url, headers, body)
        if (r.code in 200..299) {
            setAuthFailed(app, t, false)
            return r
        }
        val auth = r.code == 401 || (r.code == 403 && t != "watcharr")
        if (auth) setAuthFailed(app, t, true)
        throw PushException("${trackerName(t)} HTTP ${r.code}", r.code, auth)
    }

    private fun rawOp(t: String, method: String, path: String, body: JSONObject?): JSONObject =
        JSONObject().put("t", t).put("m", method).put("p", path).apply { if (body != null) put("b", body) }

    private fun actionOp(t: String, action: String, imdb: String, series: Boolean): JSONObject =
        JSONObject().put("t", t).put("a", action).put("imdb", imdb).put("series", series)

    private fun runOp(app: Context, op: JSONObject) {
        val t = op.optString("t")
        val a = op.optString("a")
        if (a.isEmpty()) {
            push(app, t, op.optString("m").ifBlank { "POST" }, op.optString("p"), op.optJSONObject("b"))
            return
        }
        val imdb = op.optString("imdb")
        if (!MediaRef.isImdb(imdb)) return
        val series = op.optBoolean("series")
        when (a) {
            "hook" -> runHook(app, t, op)
            "mt.watchlist" -> mediaTrackerWatchlistNow(app, imdb, series, op.optBoolean("add"))
            "wa.status" -> watcharrSetStatus(app, imdb, series, op.optString("status").ifBlank { "FINISHED" })
            "wa.unplan" -> watcharrUnplan(app, imdb)
            "wa.episode" -> if (op.has("s") && op.has("e")) watcharrEpisode(app, imdb, op.optInt("s"), op.optInt("e"))
            else -> Log.w(TAG, "Dropping unknown queued tracker action $a")
        }
    }

    /**
     * Sends a write now (on [executor]). Network errors, 429 / 5xx and rejected credentials queue it (when [queue])
     * for a later retry; other 4xx are logged and dropped. Writes for a tracker with queued ones wait behind them.
     */
    private fun deliver(app: Context, op: JSONObject, queue: Boolean) {
        val t = op.optString("t")
        if (queue && hasQueued(app, t)) {
            enqueuePush(app, op)
            flushPushQueue(app)
            return
        }
        try {
            runOp(app, op)
        } catch (e: PushException) {
            if (queue && (e.retryable || e.auth)) enqueuePush(app, op)
            else Log.w(TAG, "${trackerName(t)} write failed: ${LogRedact.text(e.message)}")
        } catch (e: IOException) {
            Log.w(TAG, "${trackerName(t)} write failed: ${LogRedact.text(e.message)}")
            if (queue) enqueuePush(app, op)
        } catch (e: RuntimeException) {
            Log.w(TAG, "${trackerName(t)} write failed: ${LogRedact.text(e.message)}")
        }
    }

    private fun loadQueue(app: Context): MutableList<JSONObject> {
        val arr = runCatching { JSONArray(prefs(app).getString(KEY_PUSH_QUEUE, null) ?: "[]") }.getOrElse { JSONArray() }
        val out = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.takeIf { it.optString("t").isNotEmpty() }?.let { out += it }
        return out
    }

    private fun saveQueue(app: Context, ops: List<JSONObject>) {
        val arr = JSONArray()
        for (op in ops.takeLast(PUSH_QUEUE_MAX)) arr.put(op)
        prefs(app).edit().putString(KEY_PUSH_QUEUE, arr.toString()).apply()
    }

    private fun hasQueued(app: Context, t: String): Boolean = synchronized(lock) { loadQueue(app).any { it.optString("t") == t } }

    private fun enqueuePush(app: Context, op: JSONObject) {
        synchronized(lock) {
            if (!op.has("at")) op.put("at", System.currentTimeMillis())
            if (!op.has("id")) op.put("id", opSeq.incrementAndGet())
            saveQueue(app, loadQueue(app).apply { add(op) })
        }
        scheduleRetry(app)
    }

    private fun scheduleRetry(app: Context) {
        val pin = pin(app)
        if (!retryScheduled.add(pin.suffix)) return
        main.postDelayed({
            retryScheduled.remove(pin.suffix)
            executor.execute {
                pinned.set(Pin(pin.suffix, -1L)) // may be another profile's by now; the flush touches no caches
                try {
                    flushPushQueue(app)
                } finally {
                    pinned.remove()
                }
            }
        }, PUSH_RETRY_DELAY_MS)
    }

    /**
     * Replays queued writes in order per tracker (blocking, on [executor]): a tracker whose write still fails
     * transiently waits for the next retry (429 / 5xx: dropped after [PUSH_MAX_ATTEMPTS] retries; no connection: kept),
     * one with rejected credentials waits for a reconnect, and writes for disconnected trackers, older than 30 days or
     * refused with another 4xx are dropped.
     */
    private fun flushPushQueue(app: Context) {
        if (!flushing.compareAndSet(false, true)) return
        var retryLater = false
        try {
            val snapshot = synchronized(lock) { loadQueue(app) }
            if (snapshot.isEmpty()) return
            val blocked = HashSet<String>()
            val drop = HashSet<Long>()
            val refused = HashMap<Long, JSONObject>()
            val now = System.currentTimeMillis()
            val authFailed = authFailedSet(app)
            for (op in snapshot) {
                val t = op.optString("t")
                val id = op.optLong("id", -1L)
                if (!pushConnected(app, t) || now - op.optLong("at", 0L) > PUSH_QUEUE_MAX_AGE_MS) { drop += id; continue }
                if (t in blocked || t in authFailed) continue
                try {
                    runOp(app, op)
                    drop += id
                } catch (e: PushException) {
                    if (e.auth) { blocked += t; continue }
                    if (!e.retryable) {
                        Log.w(TAG, "Dropping queued ${trackerName(t)} write: ${LogRedact.text(e.message)}")
                        drop += id
                        continue
                    }
                    if (TrackersCore.countRefusal(op, System.currentTimeMillis(), PUSH_RETRY_DELAY_MS, PUSH_MAX_ATTEMPTS)) drop += id
                    else { refused[id] = op; blocked += t; retryLater = true }
                } catch (e: IOException) {
                    // Offline or unreachable: not the tracker's refusal; the 30-day expiry bounds it.
                    blocked += t; retryLater = true
                } catch (e: RuntimeException) {
                    drop += id
                }
            }
            synchronized(lock) {
                val rest = loadQueue(app).filter { it.optLong("id", -1L) !in drop }
                for (op in rest) refused[op.optLong("id", -1L)]?.let { op.put("n", it.optInt("n")).put("tn", it.optLong("tn")) }
                saveQueue(app, rest)
            }
        } finally {
            flushing.set(false)
        }
        if (retryLater) scheduleRetry(app)
    }

    // endregion

    // region Cinemeta id lookups (IMDb <-> TMDB / TVDB), free and keyless

    private data class MetaIds(val name: String, val year: Int, val tmdb: Long, val tvdb: Long)

    private fun longOf(v: Any?): Long = when (v) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull() ?: 0L
        else -> 0L
    }

    private fun tmdbCache(app: Context): LinkedHashMap<String, Long> {
        tmdbMem?.let { return it }
        val m = LinkedHashMap<String, Long>()
        runCatching { JSONObject(prefs(app).getString(KEY_TMDB_CACHE, "{}") ?: "{}") }.getOrNull()?.let { o ->
            for (k in o.keys()) m[k] = o.optLong(k, 0L)
        }
        tmdbMem = m
        return m
    }

    private fun putTmdb(app: Context, key: String, tmdb: Long) {
        synchronized(lock) {
            val m = tmdbCache(app)
            m[key] = tmdb
            while (m.size > TMDB_CACHE_MAX) m.remove(m.keys.first())
            val o = JSONObject()
            for ((k, v) in m) o.put(k, v)
            prefs(app).edit().putString(KEY_TMDB_CACHE, o.toString()).apply()
        }
    }

    /** GET Cinemeta /meta/{movie|series}/{imdb}.json; null when Cinemeta has no such title. */
    private fun cinemetaIds(app: Context, imdb: String, series: Boolean): MetaIds? {
        val r = req("GET", "$CINEMETA/meta/${if (series) "series" else "movie"}/${imdb}.json")
        if (r.code == 404) return null
        if (r.code !in 200..299) throw IOException("Cinemeta HTTP ${r.code}")
        val meta = runCatching { JSONObject(r.body).optJSONObject("meta") }.getOrNull() ?: return null
        val ids = MetaIds(meta.optString("name"), TrackersCore.parseYear(meta.opt("releaseInfo"), meta.opt("year")),
            longOf(meta.opt("moviedb_id")), longOf(meta.opt("tvdb_id")))
        putTmdb(app, (if (series) "tv:" else "movie:") + imdb, ids.tmdb)
        return ids
    }

    /** TMDB id for an IMDb title (cached); 0 when unknown or Cinemeta is unreachable. */
    private fun tmdbFor(app: Context, imdb: String, series: Boolean): Long {
        synchronized(lock) { tmdbCache(app)[(if (series) "tv:" else "movie:") + imdb] }?.let { return it }
        return try {
            cinemetaIds(app, imdb, series)?.tmdb ?: 0L
        } catch (e: IOException) {
            0L
        }
    }

    /** Finds the IMDb id of a TMDB / TVDB title: Cinemeta title search, then the candidates' ids are compared. */
    private fun imdbFromCinemeta(app: Context, title: String, year: Int, series: Boolean, tmdb: Boolean, id: Long): String {
        val type = if (series) "series" else "movie"
        val r = req("GET", "$CINEMETA/catalog/$type/top/search=${enc(title).replace("+", "%20")}.json")
        if (r.code !in 200..299) throw IOException("Cinemeta HTTP ${r.code}")
        val metas = runCatching { JSONObject(r.body).optJSONArray("metas") }.getOrNull() ?: return ""
        var checked = 0
        for (i in 0 until metas.length()) {
            if (checked >= 4) break
            val m = metas.optJSONObject(i) ?: continue
            val imdb = m.optString("imdb_id").ifBlank { m.optString("id") }
            if (!MediaRef.isImdb(imdb)) continue
            val y = TrackersCore.parseYear(m.opt("releaseInfo"))
            if (year > 0 && y > 0 && kotlin.math.abs(y - year) > 1) continue
            checked++
            val ids = cinemetaIds(app, imdb, series) ?: continue
            if ((if (tmdb) ids.tmdb else ids.tvdb) == id) return imdb
        }
        return ""
    }

    // endregion
}
