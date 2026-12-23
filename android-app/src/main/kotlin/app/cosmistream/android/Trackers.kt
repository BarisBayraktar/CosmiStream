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

    data class SimklPin(val userCode: String, val verificationUrl: String, val expiresIn: Int, val interval: Int)
    data class SyncOutcome(val data: TrackerSyncData, val synced: List<String>, val warning: String?)

    fun prefs(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
        watchedCache?.let { return it }
        val parsed = prefs(ctx).getStringSet(KEY_WATCHED, null).orEmpty().toSet()
        watchedCache = parsed
        return parsed
    }

    fun history(ctx: Context): List<TraktHistoryItem> {
        historyCache?.let { return it }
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
        historyCache = out
        return out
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
            val text = stream?.use { s -> s.readBytes().let { b -> String(b.copyOf(minOf(b.size, 8 * 1024 * 1024)), Charsets.UTF_8) } }.orEmpty()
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
        executor.execute {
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
                            .putString("simkl.user", user).apply()
                        main.post { onDone(true, null) }
                        return@execute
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
        executor.execute {
            val err = runCatching {
                if (cid.isEmpty() || tok.isEmpty()) throw IOException("Client ID and Access Token are required")
                val r = req("POST", "$SIMKL_API/users/settings",
                    mapOf("simkl-api-key" to cid, "Authorization" to "Bearer $tok"), JSONObject())
                if (r.code == 401) throw IOException("Simkl rejected the token")
                val user = runCatching { JSONObject(r.body).optJSONObject("user")?.optString("name").orEmpty() }.getOrDefault("")
                prefs(app).edit().putString("simkl.clientId", cid).putString("simkl.accessToken", tok).putString("simkl.user", user).apply()
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectSimkl(ctx: Context) = prefs(ctx).edit().remove("simkl.accessToken").remove("simkl.user").apply()

    fun connectMdblist(ctx: Context, apiKey: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        val key = apiKey.trim()
        executor.execute {
            val err = runCatching {
                if (key.isEmpty()) throw IOException("API key is required")
                val r = req("GET", "$MDBLIST_API/user?apikey=${enc(key)}")
                if (r.code !in 200..299) throw IOException("MDBList rejected the API key (HTTP ${r.code})")
                val o = runCatching { JSONObject(r.body) }.getOrNull()
                val user = o?.optString("username")?.ifBlank { o.optString("patron_status") }.orEmpty().ifBlank { "Connected" }
                prefs(app).edit().putString("mdblist.apiKey", key).putString("mdblist.user", user).apply()
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectMdblist(ctx: Context) = prefs(ctx).edit().remove("mdblist.apiKey").remove("mdblist.user").apply()

    fun connectLetterboxd(ctx: Context, rawUser: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        executor.execute {
            val err = runCatching {
                val user = TrackersCore.cleanLetterboxdUsername(rawUser) ?: throw IOException("Enter a valid Letterboxd username")
                val r = req("GET", "https://letterboxd.com/${enc(user)}/rss/", mapOf("Accept" to "application/rss+xml, application/xml, text/xml"))
                if (r.code == 404) throw IOException("Letterboxd user \"$user\" not found (or private)")
                if (r.code !in 200..299) throw IOException("Letterboxd returned HTTP ${r.code}")
                prefs(app).edit().putString("letterboxd.username", user).apply()
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectLetterboxd(ctx: Context) = prefs(ctx).edit().remove("letterboxd.username").apply()

    fun connectMediaTracker(ctx: Context, rawUrl: String, token: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        executor.execute {
            val err = runCatching {
                val base = TrackersCore.normalizeUrl(rawUrl) ?: throw IOException("Enter a valid server URL")
                val tok = token.trim()
                if (tok.isEmpty()) throw IOException("Application Token is required")
                var r = req("GET", "$base/api/user?token=${enc(tok)}")
                if (r.code == 404) r = req("GET", "$base/api/configuration?token=${enc(tok)}")
                if (r.code !in 200..299) throw IOException("MediaTracker returned HTTP ${r.code}")
                val name = runCatching { JSONObject(r.body).optString("name") }.getOrDefault("").ifBlank { "Connected" }
                prefs(app).edit().putString("mediatracker.url", base).putString("mediatracker.token", tok)
                    .putString("mediatracker.user", name).apply()
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectMediaTracker(ctx: Context) =
        prefs(ctx).edit().remove("mediatracker.url").remove("mediatracker.token").remove("mediatracker.user").apply()

    fun connectRyot(ctx: Context, rawWebhook: String, rawServer: String, token: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        executor.execute {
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
                prefs(app).edit().putString("ryot.webhookUrl", wh).putString("ryot.url", srv).putString("ryot.token", tok).apply()
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectRyot(ctx: Context) = prefs(ctx).edit().remove("ryot.webhookUrl").remove("ryot.url").remove("ryot.token").apply()

    fun connectYamtrack(ctx: Context, rawWebhook: String, onDone: (String?) -> Unit) {
        val url = TrackersCore.normalizeUrl(rawWebhook)
        if (url == null) { onDone("Enter a valid Yamtrack Jellyfin webhook URL"); return }
        prefs(ctx).edit().putString("yamtrack.webhookUrl", url).apply()
        onDone(null)
    }

    fun disconnectYamtrack(ctx: Context) = prefs(ctx).edit().remove("yamtrack.webhookUrl").apply()

    fun connectWatcharr(ctx: Context, rawUrl: String, user: String, pass: String, token: String, onDone: (String?) -> Unit) {
        val app = ctx.applicationContext
        executor.execute {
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
                    .putString("watcharr.user", finalUser).apply()
            }.exceptionOrNull()?.message
            main.post { onDone(err) }
        }
    }

    fun disconnectWatcharr(ctx: Context) = prefs(ctx).edit().remove("watcharr.url").remove("watcharr.token").remove("watcharr.user").apply()

    fun connectWebhook(ctx: Context, rawUrl: String, bearer: String, format: String, onDone: (String?) -> Unit) {
        val url = TrackersCore.normalizeUrl(rawUrl)
        if (url == null) { onDone("Enter a valid webhook URL"); return }
        prefs(ctx).edit().putString("webhook.url", url).putString("webhook.token", bearer.trim())
            .putString("webhook.format", if (format.equals("json", true)) "json" else "jellyfin").apply()
        onDone(null)
    }

    fun disconnectWebhook(ctx: Context) = prefs(ctx).edit().remove("webhook.url").remove("webhook.token").apply()

    // endregion

    // region Sync & Push

    fun syncAll(ctx: Context, onDone: (SyncOutcome) -> Unit) {
        val app = ctx.applicationContext
        if (!anyConnected(app)) { main.post { onDone(SyncOutcome(TrackerSyncData.EMPTY, emptyList(), null)) }; return }
        executor.execute {
            val watched = LinkedHashSet<String>()
            val historyMap = LinkedHashMap<String, TraktHistoryItem>()
            val watchlist = LinkedHashSet<String>()
            val synced = ArrayList<String>()
            val issues = ArrayList<String>()

            fun absorb(d: TrackerSyncData) {
                watched += d.watchedKeys
                watchlist += d.watchlistIds
                for (h in d.history) {
                    val prev = historyMap[h.imdb]
                    historyMap[h.imdb] = if (prev == null) h else TraktHistoryItem(
                        h.imdb, if (prev.type == "series" || h.type == "series") "series" else "movie",
                        if (prev.title != prev.imdb) prev.title else h.title,
                        if (prev.year > 0) prev.year else h.year,
                        maxOf(prev.lastWatchedAt, h.lastWatchedAt),
                        maxOf(prev.watchedEpisodes, h.watchedEpisodes)
                    )
                }
            }

            if (simklConnected(app)) {
                runCatching {
                    val r = req("GET", "$SIMKL_API/sync/all-items/movies,shows,anime/?extended=full",
                        mapOf("simkl-api-key" to get(app, "simkl.clientId"), "Authorization" to "Bearer ${get(app, "simkl.accessToken")}"))
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    absorb(TrackersCore.parseSimklAllItems(JSONObject(r.body)))
                    synced += "Simkl"
                }.onFailure { issues += "Simkl (${it.message})" }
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
                    val wl = req("GET", "$MDBLIST_API/watchlist/items?apikey=${enc(key)}")
                    if (wl.code in 200..299) {
                        val root = runCatching { JSONObject(wl.body) }.getOrNull()
                        for (k in listOf("movies", "shows")) {
                            val a = root?.optJSONArray(k) ?: continue
                            for (i in 0 until a.length()) TrackersCore.extractImdb(a.optJSONObject(i))?.let { watchlist += it }
                        }
                    }
                    synced += "MDBList"
                }.onFailure { issues += "MDBList (${it.message})" }
            }
            if (mediaTrackerConnected(app)) {
                runCatching {
                    val base = get(app, "mediatracker.url"); val tok = get(app, "mediatracker.token")
                    for ((mt, isSeries) in listOf("movie" to false, "tv" to true)) {
                        val r = req("GET", "$base/api/items?mediaType=$mt&token=${enc(tok)}")
                        if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                        val (data, ids) = TrackersCore.parseMediaTrackerItems(JSONArray(r.body), isSeries)
                        synchronized(lock) { mediaTrackerIds.putAll(ids) }
                        absorb(data)
                    }
                    synced += "MediaTracker"
                }.onFailure { issues += "MediaTracker (${it.message})" }
            }
            if (ryotConnected(app) && get(app, "ryot.url").isNotEmpty() && get(app, "ryot.token").isNotEmpty()) {
                runCatching {
                    val srv = get(app, "ryot.url"); val tok = get(app, "ryot.token")
                    val q = "query(\$lot: MediaLot!) { userMetadataList(input: { lot: \$lot, filter: { general: COMPLETED } }) { response { items } } }"
                    for (lot in listOf("MOVIE", "SHOW")) {
                        val r = req("POST", "$srv/backend/graphql", mapOf("Authorization" to "Bearer $tok"),
                            JSONObject().put("query", q).put("variables", JSONObject().put("lot", lot)))
                        if (r.code !in 200..299) continue
                        val items = JSONObject(r.body).optJSONObject("data")?.optJSONObject("userMetadataList")
                            ?.optJSONObject("response")?.optJSONArray("items") ?: continue
                        val type = if (lot == "SHOW") "series" else "movie"
                        for (i in 0 until items.length()) {
                            val v = items.opt(i)
                            if (v is String && MediaRef.isImdb(v)) {
                                watched += v
                                absorb(TrackerSyncData(setOf(v), listOf(TraktHistoryItem(v, type, v, 0, 0L, 1)), emptySet()))
                            } else if (v is JSONObject) {
                                val imdb = TrackersCore.extractImdb(v) ?: continue
                                watched += imdb
                                val title = v.optString("title").ifBlank { imdb }
                                val yr = TrackersCore.parseYear(v.opt("publishYear"), v.opt("year"))
                                absorb(TrackerSyncData(setOf(imdb), listOf(TraktHistoryItem(imdb, type, title, yr, 0L, 1)), emptySet()))
                            }
                        }
                    }
                    synced += "Ryot"
                }.onFailure { issues += "Ryot (${it.message})" }
            }
            if (watcharrConnected(app)) {
                runCatching {
                    val r = req("GET", "${get(app, "watcharr.url")}/api/watched",
                        mapOf("Authorization" to "Bearer ${get(app, "watcharr.token")}"))
                    if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                    absorb(TrackersCore.parseWatcharrList(JSONArray(r.body)))
                    synced += "Watcharr"
                }.onFailure { issues += "Watcharr (${it.message})" }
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
                            val hits = runCatching { Cinemeta.search("movie", e.title, "CosmiStream/${BuildConfig.VERSION_NAME}") }.getOrNull().orEmpty()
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
                }.onFailure { issues += "Letterboxd (${it.message})" }
            }

            val histList = historyMap.values.sortedByDescending { it.lastWatchedAt }
            val outcome = SyncOutcome(TrackerSyncData(watched, histList, watchlist), synced,
                if (issues.isEmpty()) null else "Sync issues: ${issues.joinToString(", ")}")
            synchronized(lock) {
                if (synced.isNotEmpty() || !anyConnected(app)) {
                    watchedCache = watched.toSet()
                    historyCache = histList
                    val arr = JSONArray()
                    for (h in histList) {
                        arr.put(JSONObject().put("imdb", h.imdb).put("type", h.type).put("title", h.title)
                            .put("year", h.year).put("at", h.lastWatchedAt).put("eps", h.watchedEpisodes))
                    }
                    prefs(app).edit()
                        .putStringSet(KEY_WATCHED, watched.toSet())
                        .putString(KEY_HISTORY, arr.toString())
                        .putLong(KEY_LAST_SYNC, System.currentTimeMillis())
                        .apply()
                }
            }
            main.post { onDone(outcome) }
        }
    }

    fun scrobbleAll(ctx: Context, action: String, ref: MediaRef, progress: Double) {
        val app = ctx.applicationContext
        if (!anyConnected(app)) return
        executor.execute {
            if (simklConnected(app)) {
                runCatching {
                    req("POST", "$SIMKL_API/scrobble/$action",
                        mapOf("simkl-api-key" to get(app, "simkl.clientId"), "Authorization" to "Bearer ${get(app, "simkl.accessToken")}"),
                        TraktPayloads.scrobble(ref, progress))
                }.onFailure { Log.w(TAG, "Simkl scrobble failed: ${LogRedact.text(it.message)}") }
            }
            if (action == "stop" && progress >= 80.0) {
                if (mdblistConnected(app)) {
                    runCatching {
                        req("POST", "$MDBLIST_API/sync/watched?apikey=${enc(get(app, "mdblist.apiKey"))}",
                            body = TraktPayloads.history(listOf(ref), TraktPayloads.isoNow(System.currentTimeMillis())))
                    }
                }
                if (mediaTrackerConnected(app)) pushMediaTrackerSeen(app, ref)
            }
            if (ryotConnected(app) && get(app, "ryot.webhookUrl").isNotEmpty()) {
                runCatching { req("POST", get(app, "ryot.webhookUrl"), body = TrackersCore.jellyfinWebhookPayload(action, ref, progress)) }
            }
            if (yamtrackConnected(app)) {
                runCatching { req("POST", get(app, "yamtrack.webhookUrl"), body = TrackersCore.jellyfinWebhookPayload(action, ref, progress)) }
            }
            if (webhookConnected(app)) {
                val jsonFmt = get(app, "webhook.format").equals("json", true)
                val body = if (jsonFmt) TrackersCore.genericJsonPayload(action, ref, progress, BuildConfig.VERSION_NAME)
                    else TrackersCore.jellyfinWebhookPayload(action, ref, progress)
                val hdrs = get(app, "webhook.token").takeIf { it.isNotEmpty() }?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
                runCatching { req("POST", get(app, "webhook.url"), hdrs, body) }
            }
        }
    }

    fun setWatchedAll(ctx: Context, refs: List<MediaRef>, watched: Boolean) {
        val app = ctx.applicationContext
        if (refs.isEmpty() || !anyConnected(app)) return
        executor.execute {
            val nowIso = if (watched) TraktPayloads.isoNow(System.currentTimeMillis()) else null
            val body = TraktPayloads.history(refs, nowIso)
            if (simklConnected(app)) {
                runCatching {
                    req("POST", "$SIMKL_API${if (watched) "/sync/history" else "/sync/history/remove"}",
                        mapOf("simkl-api-key" to get(app, "simkl.clientId"), "Authorization" to "Bearer ${get(app, "simkl.accessToken")}"),
                        body)
                }
            }
            if (watched && mdblistConnected(app)) {
                runCatching { req("POST", "$MDBLIST_API/sync/watched?apikey=${enc(get(app, "mdblist.apiKey"))}", body = body) }
            }
            if (watched && mediaTrackerConnected(app)) {
                for (r in refs) pushMediaTrackerSeen(app, r)
            }
            if (watched) {
                for (r in refs) {
                    if (ryotConnected(app) && get(app, "ryot.webhookUrl").isNotEmpty()) {
                        runCatching { req("POST", get(app, "ryot.webhookUrl"), body = TrackersCore.jellyfinWebhookPayload("stop", r, 100.0)) }
                    }
                    if (yamtrackConnected(app)) {
                        runCatching { req("POST", get(app, "yamtrack.webhookUrl"), body = TrackersCore.jellyfinWebhookPayload("stop", r, 100.0)) }
                    }
                    if (webhookConnected(app)) {
                        val jsonFmt = get(app, "webhook.format").equals("json", true)
                        val p = if (jsonFmt) TrackersCore.genericJsonPayload("stop", r, 100.0, BuildConfig.VERSION_NAME)
                            else TrackersCore.jellyfinWebhookPayload("stop", r, 100.0)
                        val hdrs = get(app, "webhook.token").takeIf { it.isNotEmpty() }?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
                        runCatching { req("POST", get(app, "webhook.url"), hdrs, p) }
                    }
                }
            }
        }
    }

    fun setWatchlistedAll(ctx: Context, imdb: String, type: String, add: Boolean) {
        val app = ctx.applicationContext
        if (!MediaRef.isImdb(imdb) || !anyConnected(app)) return
        executor.execute {
            if (simklConnected(app)) {
                val hdrs = mapOf("simkl-api-key" to get(app, "simkl.clientId"), "Authorization" to "Bearer ${get(app, "simkl.accessToken")}")
                runCatching {
                    if (add) {
                        val key = if (type == "series") "shows" else "movies"
                        val entry = JSONObject().put("to", "plantowatch").put("ids", JSONObject().put("imdb", imdb))
                        req("POST", "$SIMKL_API/sync/add-to-list", hdrs, JSONObject().put(key, JSONArray().put(entry)))
                    } else {
                        req("POST", "$SIMKL_API/sync/history/remove", hdrs, TraktPayloads.watchlist(listOf(imdb to type)))
                    }
                }
            }
            if (mdblistConnected(app)) {
                val key = if (type == "series") "shows" else "movies"
                val path = if (add) "/watchlist/items/add" else "/watchlist/items/remove"
                runCatching {
                    req("POST", "$MDBLIST_API$path?apikey=${enc(get(app, "mdblist.apiKey"))}",
                        body = JSONObject().put(key, JSONArray().put(JSONObject().put("imdb", imdb))))
                }
            }
            if (mediaTrackerConnected(app)) {
                val internalId = synchronized(lock) { mediaTrackerIds[imdb] }
                if (internalId != null) {
                    val base = get(app, "mediatracker.url"); val tok = get(app, "mediatracker.token")
                    runCatching {
                        req(if (add) "PUT" else "DELETE", "$base/api/watchlist?mediaItemId=$internalId&token=${enc(tok)}",
                            body = if (add) JSONObject().put("mediaItemId", internalId) else null)
                    }
                }
            }
        }
    }

    private fun pushMediaTrackerSeen(app: Context, ref: MediaRef) {
        runCatching {
            val base = get(app, "mediatracker.url"); val tok = get(app, "mediatracker.token")
            val body = JSONObject().put("mediaType", if (ref.type == "movie") "movie" else "tv")
                .put("id", JSONObject().put("imdbId", ref.imdb))
            if (ref.isEpisode) {
                body.put("seasonNumber", ref.season)
                body.put("episodeNumber", ref.episode)
            }
            req("PUT", "$base/api/seen/by-external-id?token=${enc(tok)}", body = body)
        }
    }

    // endregion
}
