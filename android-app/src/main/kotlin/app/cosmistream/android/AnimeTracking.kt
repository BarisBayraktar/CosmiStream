package app.cosmistream.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * AniList and MyAnimeList tracking, as in the desktop app's AnimeTracking.java: when an anime episode (or film) has
 * been watched to 80 %, its progress on the user's list goes up (never down); the last episode completes it.
 *
 * Sign-in: AniList's implicit grant (client ID only) and MyAnimeList's OAuth with PKCE (client ID only), coming back
 * as `cosmistream://anilist` / `cosmistream://mal`. The entry: the IMDb id looked up in ARM (arm.haglund.dev, an
 * open IMDb ↔ AniList / MAL mapping; no entry = not anime, nothing is sent), AniList entries in airing order, season
 * N = the Nth series entry, episodes running on into the next entries. Tokens live in the trackers' private prefs.
 */
internal object AnimeTracking {
    const val ANILIST_CLIENT_ID = "61902"
    const val MAL_CLIENT_ID = "fe6a0f0ed4c93bd68a4ef4699d441b7c"
    const val ANILIST_REDIRECT = "cosmistream://anilist"
    const val MAL_REDIRECT = "cosmistream://mal"

    private fun prefs(ctx: Context) = Trackers.prefs(ctx)
    fun get(ctx: Context, k: String): String = prefs(ctx).getString(k, "").orEmpty()

    fun anilistConnected(ctx: Context): Boolean =
        get(ctx, "anilist.token").isNotEmpty() && (get(ctx, "anilist.expires").toLongOrNull() ?: 0L) > System.currentTimeMillis() / 1000

    fun malConnected(ctx: Context): Boolean = get(ctx, "mal.refresh").isNotEmpty()
    fun anyConnected(ctx: Context) = anilistConnected(ctx) || malConnected(ctx)

    fun disconnectAnilist(ctx: Context) = prefs(ctx).edit().remove("anilist.token").remove("anilist.expires").remove("anilist.user").apply()
    fun disconnectMal(ctx: Context) = prefs(ctx).edit().remove("mal.access").remove("mal.refresh").remove("mal.expires")
        .remove("mal.user").remove("mal.verifier").remove("mal.state").apply()

    /** AniList sends a bare token without anything to match it by, so only a sign-in started here counts, once, for ten minutes. */
    fun anilistSignInUrl(ctx: Context): String {
        prefs(ctx).edit().putString("anilist.pending", (System.currentTimeMillis() / 1000 + SIGN_IN_SECONDS).toString()).commit()
        return "https://anilist.co/api/v2/oauth/authorize?client_id=$ANILIST_CLIENT_ID&response_type=token"
    }

    private const val SIGN_IN_SECONDS = 600L

    /** The sign-in dialog was cancelled: a link arriving later connects nothing. */
    fun cancelAnilistSignIn(ctx: Context) = prefs(ctx).edit().remove("anilist.pending").apply()

    /** Whether a sign-in started here (its deadline is [until], in seconds) is still open. */
    internal fun signInOpen(until: String, nowSeconds: Long): Boolean = ((until.toLongOrNull() ?: 0L) - nowSeconds) in 1..SIGN_IN_SECONDS

    /** MAL's sign-in address; remembers the PKCE verifier (MAL only takes "plain") and the state. */
    fun malSignInUrl(ctx: Context): String {
        val verifier = random(64)
        val state = random(16)
        prefs(ctx).edit().putString("mal.verifier", verifier).putString("mal.state", state).commit()
        return "https://myanimelist.net/v1/oauth2/authorize?response_type=code&client_id=$MAL_CLIENT_ID" +
            "&code_challenge=$verifier&code_challenge_method=plain&state=$state&redirect_uri=" + enc(MAL_REDIRECT)
    }

    fun isCallback(uri: String?): Boolean {
        val l = uri?.lowercase() ?: return false
        return l.startsWith(ANILIST_REDIRECT) || l.startsWith(MAL_REDIRECT)
    }

    /** Finishes a sign-in from its cosmistream:// link (or a pasted address). Blocking; returns what to show. */
    fun handleCallback(ctx: Context, uri: String): String {
        val q = params(uri)
        if (q["error"] != null && uri.lowercase().startsWith(ANILIST_REDIRECT)) cancelAnilistSignIn(ctx)
        q["error"]?.let { throw IOException("Sign-in was cancelled: " + (q["error_description"] ?: it)) }
        if (uri.lowercase().startsWith(ANILIST_REDIRECT)) {
            if (!signInOpen(get(ctx, "anilist.pending"), System.currentTimeMillis() / 1000)) {
                throw IOException("Start the AniList sign-in from CosmiStream first")
            }
            val token = q["access_token"]?.takeIf { it.isNotBlank() } ?: throw IOException("AniList sent no token")
            cancelAnilistSignIn(ctx) // one link per sign-in
            val expires = System.currentTimeMillis() / 1000 + maxOf(3600L, q["expires_in"]?.toLongOrNull() ?: 31_536_000L)
            val name = anilist("query { Viewer { name } }", JSONObject(), token)
                .optJSONObject("data")?.optJSONObject("Viewer")?.optString("name").orEmpty()
            prefs(ctx).edit().putString("anilist.token", token).putString("anilist.expires", expires.toString())
                .putString("anilist.user", name).commitOrFail()
            return if (name.isEmpty()) "AniList connected" else "AniList connected as $name"
        }
        val code = q["code"]?.takeIf { it.isNotBlank() } ?: throw IOException("MyAnimeList sent no code")
        val state = get(ctx, "mal.state")
        if (state.isEmpty()) throw IOException("Start the MyAnimeList sign-in from CosmiStream first")
        if (state != q["state"]) throw IOException("This MyAnimeList sign-in link is out of date; start again")
        val verifier = get(ctx, "mal.verifier").ifEmpty { throw IOException("Start the MyAnimeList sign-in from CosmiStream first") }
        malToken(ctx, mapOf("grant_type" to "authorization_code", "code" to code, "code_verifier" to verifier, "redirect_uri" to MAL_REDIRECT))
        val me = JSONObject(send("GET", "https://api.myanimelist.net/v2/users/@me", mapOf("Authorization" to "Bearer " + malAccess(ctx)), null))
        val name = me.optString("name")
        prefs(ctx).edit().remove("mal.verifier").remove("mal.state").putString("mal.user", name).apply()
        return if (name.isEmpty()) "MyAnimeList connected" else "MyAnimeList connected as $name"
    }

    private fun malToken(ctx: Context, form: Map<String, String>) {
        val t = JSONObject(send("POST", "https://myanimelist.net/v1/oauth2/token",
            mapOf("Content-Type" to "application/x-www-form-urlencoded"), formBody(mapOf("client_id" to MAL_CLIENT_ID) + form)))
        val access = t.optString("access_token").ifEmpty { throw IOException("MyAnimeList refused the sign-in") }
        val e = prefs(ctx).edit().putString("mal.access", access)
            .putString("mal.expires", (System.currentTimeMillis() / 1000 + t.optLong("expires_in", 2_600_000L)).toString())
        t.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { e.putString("mal.refresh", it) }
        e.commitOrFail()
    }

    private fun malAccess(ctx: Context): String {
        if ((get(ctx, "mal.expires").toLongOrNull() ?: 0L) - 3600 < System.currentTimeMillis() / 1000) {
            malToken(ctx, mapOf("grant_type" to "refresh_token", "refresh_token" to get(ctx, "mal.refresh")))
        }
        return get(ctx, "mal.access")
    }

    // region tracking

    data class Entry(val anilistId: Int, val malId: Int?, val format: String, val episodes: Int?, val startKey: Int)
    data class Target(val entry: Entry, val episode: Int)

    private val entriesByImdb = ConcurrentHashMap<String, List<Entry>>()

    /** Playback stopped: at 80 % or more of an anime episode / film, its list progress goes up. Blocking. */
    fun onStop(ctx: Context, ref: MediaRef, progress: Double) {
        if (progress < 80 || !anyConnected(ctx)) return
        val episode = ref.isEpisode
        if (episode && (ref.season ?: 0) < 1) return
        val entries = runCatching { entries(ref.imdb) }.getOrElse { android.util.Log.w("CosmiAnime", "lookup: ${it.message}"); return }
        if (entries.isEmpty()) return
        val t = target(entries, episode, if (episode) ref.season!! else 1, if (episode) ref.episode!! else 1) ?: return
        if (anilistConnected(ctx)) runCatching { updateAnilist(ctx, t) }.onFailure { android.util.Log.w("CosmiAnime", "AniList: ${it.message}") }
        if (malConnected(ctx) && t.entry.malId != null) runCatching { updateMal(ctx, t) }.onFailure { android.util.Log.w("CosmiAnime", "MAL: ${it.message}") }
    }

    fun entries(imdb: String): List<Entry> {
        entriesByImdb[imdb]?.let { return it }
        val arm = JSONArray(send("GET", "https://arm.haglund.dev/api/v2/imdb?id=" + enc(imdb) + "&include=anilist,myanimelist", emptyMap(), null))
        val ids = LinkedHashSet<Int>()
        for (i in 0 until arm.length()) arm.optJSONObject(i)?.let { o -> if (o.has("anilist") && !o.isNull("anilist")) ids += o.getInt("anilist") }
        val out = ArrayList<Entry>()
        if (ids.isNotEmpty()) {
            val media = anilist("query (\$ids: [Int]) { Page(perPage: 50) { media(id_in: \$ids, type: ANIME) { id idMal format episodes " +
                "startDate { year month day } } } }", JSONObject().put("ids", JSONArray(ids.toList())), null)
                .optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media")
            if (media != null) for (i in 0 until media.length()) {
                val m = media.optJSONObject(i) ?: continue
                val sd = m.optJSONObject("startDate")
                val y = sd?.optInt("year", 0) ?: 0
                val key = if (y == 0) Int.MAX_VALUE else y * 10_000 + (sd!!.optInt("month", 12).takeIf { it > 0 } ?: 12) * 100 +
                    (sd.optInt("day", 31).takeIf { it > 0 } ?: 31)
                out += Entry(m.getInt("id"), m.optInt("idMal", 0).takeIf { it > 0 }, m.optString("format"),
                    m.optInt("episodes", 0).takeIf { it > 0 }, key)
            }
            out.sortWith(compareBy<Entry> { it.startKey }.thenBy { it.anilistId })
        }
        return out.toList().also { entriesByImdb[imdb] = it }
    }

    /** Season N = the Nth series entry (TV, TV short, ONA) in airing order; episodes past its length run on. */
    fun target(entries: List<Entry>, episode: Boolean, season: Int, ep: Int): Target? {
        if (!episode) {
            entries.firstOrNull { it.format == "MOVIE" }?.let { return Target(it, 1) }
            return if (entries.size == 1) Target(entries[0], 1) else null
        }
        val series = entries.filter { it.format in setOf("TV", "TV_SHORT", "ONA") }
        if (series.isEmpty() || ep < 1) return null
        var i = season - 1
        if (i >= series.size) return null
        var left = ep
        while (series[i].episodes != null && left > series[i].episodes!! && i + 1 < series.size) {
            left -= series[i].episodes!!
            i++
        }
        val e = series[i]
        if (e.episodes != null && left > e.episodes) return null
        return Target(e, left)
    }

    private fun updateAnilist(ctx: Context, t: Target) {
        val token = get(ctx, "anilist.token")
        val media = anilist("query (\$id: Int) { Media(id: \$id) { episodes mediaListEntry { progress status } } }",
            JSONObject().put("id", t.entry.anilistId), token).optJSONObject("data")?.optJSONObject("Media")
        val entry = media?.optJSONObject("mediaListEntry")
        val done = entry?.optInt("progress", 0) ?: 0
        val status = entry?.optString("status").orEmpty()
        if ((entry != null && done >= t.episode) || status == "COMPLETED") return
        val eps = media?.optInt("episodes", 0) ?: 0
        val newStatus = if (eps > 0 && t.episode >= eps) "COMPLETED" else if (status == "REPEATING") "REPEATING" else "CURRENT"
        anilist("mutation (\$id: Int, \$p: Int, \$s: MediaListStatus) { SaveMediaListEntry(mediaId: \$id, progress: \$p, status: \$s) { id } }",
            JSONObject().put("id", t.entry.anilistId).put("p", t.episode).put("s", newStatus), token)
    }

    private fun updateMal(ctx: Context, t: Target) {
        val access = malAccess(ctx)
        val id = t.entry.malId ?: return
        val a = JSONObject(send("GET", "https://api.myanimelist.net/v2/anime/$id?fields=num_episodes,my_list_status",
            mapOf("Authorization" to "Bearer $access"), null))
        val mine = a.optJSONObject("my_list_status")
        val done = mine?.optInt("num_episodes_watched", 0) ?: 0
        if (mine?.optString("status") == "completed" || (mine != null && done >= t.episode)) return
        val eps = a.optInt("num_episodes", 0)
        val newStatus = if (eps > 0 && t.episode >= eps) "completed" else "watching"
        send("PATCH", "https://api.myanimelist.net/v2/anime/$id/my_list_status",
            mapOf("Authorization" to "Bearer $access", "Content-Type" to "application/x-www-form-urlencoded"),
            formBody(mapOf("status" to newStatus, "num_watched_episodes" to t.episode.toString())))
    }

    // endregion

    private fun anilist(query: String, vars: JSONObject, token: String?): JSONObject {
        val h = HashMap<String, String>()
        h["Content-Type"] = "application/json"
        h["Accept"] = "application/json"
        if (token != null) h["Authorization"] = "Bearer $token"
        val r = JSONObject(send("POST", "https://graphql.anilist.co", h, JSONObject().put("query", query).put("variables", vars).toString()))
        r.optJSONArray("errors")?.optJSONObject(0)?.let { throw IOException("AniList: " + it.optString("message")) }
        return r
    }

    private val http by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    private fun send(method: String, url: String, headers: Map<String, String>, body: String?): String {
        val type = headers["Content-Type"] ?: "application/json"
        val b = okhttp3.Request.Builder().url(url).header("User-Agent", "CosmiStream-Android")
        for ((k, v) in headers) if (!k.equals("Content-Type", true)) b.header(k, v)
        val reqBody = body?.let { with(okhttp3.RequestBody.Companion) { it.toRequestBody(with(okhttp3.MediaType.Companion) { type.toMediaType() }) } }
        b.method(method, reqBody)
        http.newCall(b.build()).execute().use { r ->
            if (r.code == 401) throw IOException("Signed out (the sign-in has expired)")
            val text = r.body?.string().orEmpty()
            if (r.code / 100 != 2 && r.code != 400) throw IOException("HTTP ${r.code}")
            return text
        }
    }

    fun params(uri: String): Map<String, String> {
        val out = HashMap<String, String>()
        val q = uri.indexOf('?')
        val h = uri.indexOf('#')
        val parts = ArrayList<String>()
        if (q >= 0) parts += uri.substring(q + 1, if (h > q) h else uri.length)
        if (h >= 0) parts += uri.substring(h + 1)
        for (p in parts) for (kv in p.split('&')) {
            val eq = kv.indexOf('=')
            if (eq > 0) out[kv.substring(0, eq)] = URLDecoder.decode(kv.substring(eq + 1), "UTF-8")
        }
        return out
    }

    private fun formBody(m: Map<String, String>) = m.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun random(n: Int): String {
        val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val r = SecureRandom()
        return String(CharArray(n) { abc[r.nextInt(abc.length)] })
    }
}
