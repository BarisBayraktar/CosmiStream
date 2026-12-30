package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One episode from a Cinemeta series meta (`videos[]`). */
internal data class CinemetaVideo(
    /** Stremio video id, "tt…:season:episode". */
    val id: String,
    val season: Int,
    val episode: Int,
    val title: String,
    /** ISO-8601 release timestamp, if known. */
    val released: String?,
    val overview: String,
    val thumbnail: String?
)

/** One YouTube trailer/clip from Cinemeta (`trailerStreams[]` / `trailers[]`). */
internal data class CinemetaTrailer(
    val ytId: String,
    val title: String,
    val type: String,
    val official: Boolean = true
)

/** A catalog entry or full meta object from Cinemeta. Fields missing in catalog responses are empty. */
internal data class CinemetaMeta(
    val id: String,
    /** Stremio type: "movie" or "series". */
    val type: String,
    val name: String,
    val poster: String?,
    val background: String?,
    val logo: String?,
    val description: String,
    val releaseInfo: String,
    val imdbRating: String,
    val runtime: String,
    val genres: List<String>,
    val cast: List<String>,
    val videos: List<CinemetaVideo>,
    /** ISO-8601 release timestamp (full meta only; for movies the premiere / release date), if known. */
    val released: String? = null,
    val trailers: List<CinemetaTrailer> = emptyList(),
    /** Cinemeta had another title's data under this id; name, year and poster are IMDb's (see Cinemeta.meta). */
    val imdbCorrected: Boolean = false
)

/**
 * Minimal client for the official Stremio Cinemeta add-on (public, no key).
 * All functions do blocking network IO: call them off the main thread only.
 */
internal object Cinemeta {
    const val BASE_URL = "https://v3-cinemeta.strem.io"

    /** GET /catalog/{type}/top.json */
    fun topCatalog(type: String, userAgent: String): List<CinemetaMeta> =
        parseMetas(JSONObject(get("$BASE_URL/catalog/$type/top.json", userAgent)), type)

    /** The top catalog as saved within the last [maxAgeMs], without asking the network; null when there is none. */
    fun recentTopCatalog(type: String, maxAgeMs: Long): List<CinemetaMeta>? = runCatching {
        MetaDiskCache.recent("$BASE_URL/catalog/$type/top.json", maxAgeMs)?.let { parseMetas(JSONObject(it), type) }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Renews the saved top catalog for the next start (an answer that isn't a catalog is not kept). */
    fun refreshTopCatalog(type: String, userAgent: String) {
        val url = "$BASE_URL/catalog/$type/top.json"
        val body = getNetwork(url, userAgent, 8 * 1024 * 1024)
        if (JSONObject(body).optJSONArray("metas")?.length() ?: 0 > 0) MetaDiskCache.put(url, body)
    }

    /** GET /catalog/{type}/top/search={query}.json */
    fun search(type: String, query: String, userAgent: String): List<CinemetaMeta> {
        val q = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        return parseMetas(JSONObject(get("$BASE_URL/catalog/$type/top/search=$q.json", userAgent)), type)
    }

    /** GET /catalog/{type}/top/genre={genre}.json: the most popular titles of one genre (50, no paging). */
    fun genreCatalog(type: String, genre: String, userAgent: String): List<CinemetaMeta> {
        val g = URLEncoder.encode(genre, "UTF-8").replace("+", "%20")
        return parseMetas(JSONObject(get("$BASE_URL/catalog/$type/top/genre=$g.json", userAgent, cachedUpToMs = CATALOG_CACHE_MS)), type)
    }

    private val genreSearchCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, List<CinemetaMeta>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<CinemetaMeta>>?): Boolean = size > 20
    })

    /** True when [m]'s genres fit [genre]; "Animation" leaves out animated documentaries (they're Documentaries). */
    fun fitsGenre(m: CinemetaMeta, genre: String): Boolean {
        val has = m.genres.any { it.equals(genre, true) }
        if (!genre.equals("Documentary", true) && m.genres.any { it.equals("Documentary", true) }) return false
        return has
    }

    /**
     * Series and films of [genre] matching [query]: Cinemeta search answers carry no genres, so the full meta of the
     * top 15 hits per type is read in parallel and filtered (cached per genre and query). Full metas are returned.
     */
    fun genreSearch(genre: String, query: String, userAgent: String): List<CinemetaMeta> {
        val key = genre + "|" + query.trim().lowercase(java.util.Locale.ROOT)
        genreSearchCache[key]?.let { return it }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8, BgThreads.factory("cinemeta-genre-search"))
        val out = ArrayList<CinemetaMeta>()
        try {
            val seen = HashSet<String>()
            val fs = ArrayList<java.util.concurrent.Future<CinemetaMeta?>>()
            for (type in listOf("series", "movie")) {
                val hits = runCatching { search(type, query, userAgent) }.getOrNull() ?: continue
                for (c in hits.filter { IMDB_ID.matches(it.id) && seen.add(it.id) }.take(15)) {
                    fs += pool.submit<CinemetaMeta?> {
                        val full = runCatching { meta(type, c.id, userAgent) }.getOrNull()
                        if (full != null && fitsGenre(full, genre)) full else null
                    }
                }
            }
            for (f in fs) runCatching { f.get(20, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull()?.let { out += it }
        } finally {
            pool.shutdownNow()
        }
        if (out.isNotEmpty()) genreSearchCache[key] = out.toList()
        return out
    }

    /**
     * GET /meta/{type}/{id}.json; null when Cinemeta has no meta of that type for the id (it answers `{}`).
     *
     * The answer is checked against IMDb (see [checkedAgainstImdb]), asked at the same time as Cinemeta. Without
     * [onCorrected] the call waits for that check. With it, the meta comes back at once (already stripped when the id
     * is known to be mislinked) and [onCorrected] is called later, on a background thread, only if the check then
     * says Cinemeta has another title's data.
     *
     * [cachedUpToMs]: an answer saved within that time is used without asking the network; with [revalidate] a new
     * one is then fetched in the background for the next call. 0 (the default) asks the network first, as before.
     */
    fun meta(type: String, id: String, userAgent: String, cachedUpToMs: Long = 0L, revalidate: Boolean = true,
             onCorrected: ((CinemetaMeta) -> Unit)? = null): CinemetaMeta? {
        val safeId = URLEncoder.encode(id, "UTF-8")
        val check = if (IMDB_ID.matches(id)) imdbBasics(id, userAgent) else null
        val json = JSONObject(get("$BASE_URL/meta/$type/$safeId.json", userAgent, cachedUpToMs = cachedUpToMs, revalidate = revalidate))
        val o = json.optJSONObject("meta") ?: return null
        val m = parseMeta(o, type) ?: return null
        if (!IMDB_ID.matches(m.id)) return m
        // Cinemeta may answer for another id than asked.
        val basics = if (m.id == id && check != null) check else imdbBasics(m.id, userAgent)
        if (onCorrected == null || basics.isDone) return checkedAgainstImdb(m, runCatching { basics.get() }.getOrNull())
        val known = isKnownMislinked(m.id)
        basics.whenComplete { imdb, _ ->
            if (imdb != null && isMislinked(m.name, yearOf(m.releaseInfo), imdb.name, imdb.year)) {
                rememberMislinked(m.id)
                onCorrected(stripped(m, imdb))
            }
        }
        return if (known) stripped(m, null) else m
    }

    private val imdbPool by lazy {
        java.util.concurrent.ThreadPoolExecutor(4, 4, 10L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue(), BgThreads.factory("cinemeta-imdb")).apply { allowCoreThreadTimeOut(true) }
    }

    private fun imdbBasics(id: String, userAgent: String): java.util.concurrent.CompletableFuture<ImdbPosters.Basics?> {
        ImdbPosters.cachedBasics(id)?.let { return java.util.concurrent.CompletableFuture.completedFuture(it) }
        return java.util.concurrent.CompletableFuture.supplyAsync({ ImdbPosters.basics(id, userAgent) }, imdbPool)
    }

    /**
     * Cinemeta sometimes files another title's data under an IMDb id (tt0079499, the 1979 McKellen / Dench Macbeth,
     * carries the 2010 short "Salesman Pete and the Amazing Stone from Outer Space!": its plot, genres, rating and
     * runtime, while the poster, cast and streams, looked up by the id, are Macbeth's). Port of Desktop's
     * Cinemeta.isMislinked: when IMDb's own name and year for the id disagree clearly, IMDb's title, year and poster
     * are used and the other title's plot, genres, rating, runtime, backdrop and trailers are dropped.
     */
    private fun checkedAgainstImdb(m: CinemetaMeta, imdb: ImdbPosters.Basics?): CinemetaMeta {
        if (imdb == null) return if (isKnownMislinked(m.id)) stripped(m, null) else m
        if (!isMislinked(m.name, yearOf(m.releaseInfo), imdb.name, imdb.year)) return m
        rememberMislinked(m.id)
        return stripped(m, imdb)
    }

    /**
     * Ids whose Cinemeta data belongs to another title, remembered (with [ImdbPosters]' lookups) once a full meta was
     * caught: Cinemeta's search and catalog entries for them carry the right name and year but the other title's
     * plot, genres, rating and runtime, which no name check can see, so [parseMeta] strips those too.
     */
    private val mislinked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun isKnownMislinked(id: String): Boolean =
        id in mislinked || ImdbPosters.flag(MISLINKED_KEY + id).also { if (it) mislinked += id }

    private fun rememberMislinked(id: String) {
        if (mislinked.add(id)) ImdbPosters.setFlag(MISLINKED_KEY + id)
    }

    private const val MISLINKED_KEY = "mislinked."

    /** [m] without the other title's data; name, year and poster from [imdb] when known. */
    private fun stripped(m: CinemetaMeta, imdb: ImdbPosters.Basics?): CinemetaMeta =
        m.copy(
            name = imdb?.name ?: m.name,
            releaseInfo = imdb?.let { if (it.year > 0) it.year.toString() else "" } ?: m.releaseInfo,
            poster = imdb?.image ?: m.poster,
            background = null,
            logo = null,
            description = "",
            imdbRating = "",
            runtime = "",
            genres = emptyList(),
            released = null,
            trailers = emptyList(),
            imdbCorrected = true,
        )

    private val IMDB_ID = Regex("""tt\d+""")
    private val YEAR = Regex("""\d{4}""")
    private val MARKS = Regex("""\p{M}""")
    private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
    private const val CATALOG_CACHE_MS = 12L * 60 * 60 * 1000

    private fun yearOf(releaseInfo: String): Int = YEAR.find(releaseInfo)?.value?.toIntOrNull() ?: 0

    /** True when the names share nothing (neither contains the other) and the years are more than a year apart. */
    fun isMislinked(name: String, year: Int, imdbName: String, imdbYear: Int): Boolean {
        val a = normTitle(name)
        val b = normTitle(imdbName)
        if (a.isEmpty() || b.isEmpty() || a.contains(b) || b.contains(a)) return false
        return year > 0 && imdbYear > 0 && kotlin.math.abs(year - imdbYear) > 1
    }

    private fun normTitle(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).replace(MARKS, "")
            .lowercase(java.util.Locale.ROOT).replace(NOT_WORD, "")

    private fun parseMetas(json: JSONObject, fallbackType: String): List<CinemetaMeta> {
        val arr = json.optJSONArray("metas") ?: return emptyList()
        val out = ArrayList<CinemetaMeta>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val parsed = parseMeta(o, fallbackType) ?: continue
            val m = if (isKnownMislinked(parsed.id)) stripped(parsed, null) else parsed
            if (seen.add(m.id)) out += m
        }
        return out
    }

    fun parseMeta(o: JSONObject, fallbackType: String): CinemetaMeta? {
        val id = str(o, "id").ifEmpty { str(o, "imdb_id") }
        val name = str(o, "name")
        if (id.isEmpty() || name.isEmpty()) return null
        val type = str(o, "type").ifEmpty { fallbackType }
        val genres = strings(o.optJSONArray("genres")).ifEmpty { strings(o.optJSONArray("genre")) }
        val videos = if (type == "series") parseVideos(id, o.optJSONArray("videos")) else emptyList()
        return CinemetaMeta(
            id = id,
            type = type,
            name = name,
            poster = url(o, "poster"),
            background = url(o, "background"),
            logo = url(o, "logo"),
            description = str(o, "description"),
            releaseInfo = str(o, "releaseInfo").ifEmpty { str(o, "year") },
            imdbRating = str(o, "imdbRating"),
            runtime = str(o, "runtime"),
            genres = genres,
            cast = strings(o.optJSONArray("cast")),
            videos = videos,
            released = str(o, "released").ifEmpty { null },
            trailers = parseTrailers(o)
        )
    }

    private fun parseTrailers(o: JSONObject): List<CinemetaTrailer> {
        val out = ArrayList<CinemetaTrailer>()
        val seen = LinkedHashSet<String>()
        val ts = o.optJSONArray("trailerStreams")
        if (ts != null) {
            for (i in 0 until ts.length()) {
                val t = ts.optJSONObject(i) ?: continue
                val yt = DetailsExtras.extractYouTubeId(str(t, "ytId")) ?: continue
                if (!seen.add(yt)) continue
                val title = str(t, "title")
                val type = inferTrailerType(title, null)
                out += CinemetaTrailer(yt, title.ifEmpty { type }, type, true)
            }
        }
        val tr = o.optJSONArray("trailers")
        if (tr != null) {
            for (i in 0 until tr.length()) {
                val t = tr.optJSONObject(i) ?: continue
                val yt = DetailsExtras.extractYouTubeId(str(t, "source")) ?: continue
                if (!seen.add(yt)) continue
                val type = DetailsExtras.normalizeVideoType(str(t, "type"))
                out += CinemetaTrailer(yt, type, type, true)
            }
        }
        return out
    }

    private fun inferTrailerType(title: String, rawType: String?): String {
        if (!rawType.isNullOrBlank()) return DetailsExtras.normalizeVideoType(rawType)
        val low = title.lowercase()
        return when {
            "teaser" in low -> "Teaser"
            "behind the scenes" in low || "making of" in low -> "Behind the Scenes"
            "featurette" in low -> "Featurette"
            "blooper" in low || "gag reel" in low -> "Bloopers"
            "clip" in low -> "Clip"
            "recap" in low -> "Recap"
            else -> "Trailer"
        }
    }

    /** Episodes sorted by season/episode; season 0 (specials) only when there is nothing else. */
    private fun parseVideos(showId: String, arr: JSONArray?): List<CinemetaVideo> {
        if (arr == null) return emptyList()
        val all = ArrayList<CinemetaVideo>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            val season = v.optInt("season", -1)
            val episode = v.optInt("episode", v.optInt("number", -1))
            if (season < 0 || episode < 0) continue
            val id = str(v, "id").ifEmpty { "$showId:$season:$episode" }
            if (!seen.add(id)) continue
            all += CinemetaVideo(
                id = id,
                season = season,
                episode = episode,
                title = str(v, "title").ifEmpty { str(v, "name") }.ifEmpty { "Episode $episode" },
                released = str(v, "released").ifEmpty { str(v, "firstAired") }.ifEmpty { null },
                overview = str(v, "overview").ifEmpty { str(v, "description") },
                thumbnail = url(v, "thumbnail")
            )
        }
        val regular = all.filter { it.season > 0 }
        val chosen = if (regular.isNotEmpty()) regular else all
        return chosen.sortedWith(compareBy<CinemetaVideo>({ it.season }, { it.episode }))
    }

    /** Non-null, trimmed string value; JSON null and non-strings other than numbers become "". */
    private fun str(o: JSONObject, key: String): String {
        if (!o.has(key) || o.isNull(key)) return ""
        val v = o.opt(key)
        return when (v) {
            is String -> v.trim()
            is Number -> v.toString()
            else -> ""
        }
    }

    private fun url(o: JSONObject, key: String): String? =
        str(o, key).takeIf { it.startsWith("https://") || it.startsWith("http://") }

    private fun strings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty() && s != "null") out += s
        }
        return out
    }

    /**
     * The answer from the network (also kept for offline use), else the kept one ([MetaDiskCache]). With
     * [cachedUpToMs], a kept one that recent comes first (and is renewed in the background with [revalidate]).
     */
    private fun get(url: String, userAgent: String, maxBytes: Int = 8 * 1024 * 1024, cachedUpToMs: Long = 0L, revalidate: Boolean = true): String {
        // Searches aren't kept: nothing needs them offline, and typing would write each query to a box's flash.
        if ("/search=" in url) return getNetwork(url, userAgent, maxBytes)
        if (cachedUpToMs > 0) MetaDiskCache.recent(url, cachedUpToMs)?.let {
            if (revalidate) renew(url, userAgent, maxBytes)
            return it
        }
        return try {
            getNetwork(url, userAgent, maxBytes).also { MetaDiskCache.put(url, it) }
        } catch (e: Exception) {
            MetaDiskCache.get(url) ?: throw e
        }
    }

    /** URLs being renewed, so one is fetched once. */
    private val renewing: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private fun renew(url: String, userAgent: String, maxBytes: Int) {
        if (!renewing.add(url)) return
        imdbPool.execute {
            // An error page or `{}` doesn't replace a saved answer.
            runCatching {
                val body = getNetwork(url, userAgent, maxBytes)
                val json = JSONObject(body)
                if (json.has("meta") || json.has("metas")) MetaDiskCache.put(url, body)
            }
            renewing.remove(url)
        }
    }

    private fun getNetwork(url: String, userAgent: String, maxBytes: Int): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            // Cinemeta answers catalog requests with a 307 to another https host; same-protocol redirects
            // are followed automatically by HttpURLConnection.
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val bytes = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IllegalStateException("response too large")
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }
}
