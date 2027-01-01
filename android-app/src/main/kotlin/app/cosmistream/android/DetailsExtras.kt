package app.cosmistream.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches rich Details metadata on Android:
 * - Full cast with portrait headshots & character names (TMDB if key set, else Trakt public API)
 * - All YouTube trailers, teasers, clips, featurettes, etc. (TMDB / Trakt merged with Cinemeta)
 * - Clickable Cast Info (biography, birthday, birthplace, portrait, filmography)
 * - Rotten Tomatoes scores (Tomatometer critics & Popcornmeter audience via MDBList or public RT)
 *
 * All network methods block; call them off the main thread.
 */
internal object DetailsExtras {
    private const val FALLBACK_TRAKT_CLIENT_ID = "29ptKY0HRLr8MqeK7j8JAIa1YKGjzVIvrUcIx-SnCmQ"
    private const val TMDB_BASE = "https://api.themoviedb.org/3"
    private const val TMDB_PROFILE = "https://image.tmdb.org/t/p/w185"
    private const val TMDB_PROFILE_LARGE = "https://image.tmdb.org/t/p/w300"
    private const val TMDB_POSTER = "https://image.tmdb.org/t/p/w342"
    private const val MDBLIST_API = "https://api.mdblist.com"

    data class CastMember(
        val name: String,
        val character: String = "",
        val photoUrl: String? = null,
        val traktSlug: String? = null,
        val imdbId: String? = null,
        val tmdbId: Long = 0L
    )

    data class TrailerItem(
        val ytId: String,
        val title: String,
        val type: String,
        val official: Boolean = true
    )

    data class PersonCredit(
        val imdbId: String?,
        val tmdbId: Long,
        val title: String,
        val series: Boolean,
        val year: Int,
        val role: String,
        val posterUrl: String?
    )

    data class PersonInfo(
        val name: String,
        val biography: String,
        val birthday: String,
        val deathday: String,
        val birthplace: String,
        val knownFor: String,
        val photoUrl: String?,
        val imdbId: String?,
        val tmdbId: Long,
        val traktSlug: String?,
        val homepage: String,
        val credits: List<PersonCredit>,
        /** True when [biography] is in the requested language (not English as a fallback). */
        val bioLocalized: Boolean = false
    )

    data class RtScore(
        val critics: Int,
        val certified: Boolean,
        val audience: Int,
        val url: String?
    ) {
        val hasAny: Boolean get() = critics >= 0 || audience >= 0
    }

    private val emptyRt = RtScore(-1, false, -1, null)
    private val castCache = ConcurrentHashMap<String, List<CastMember>>()
    private val videosCache = ConcurrentHashMap<String, List<TrailerItem>>()
    private val personCache = ConcurrentHashMap<String, PersonInfo>()
    private val rtCache = ConcurrentHashMap<String, RtScore>()
    private val imdbToTmdb = ConcurrentHashMap<String, Long>()
    private val tmdbToImdb = ConcurrentHashMap<String, String>()

    private val ytIdRegex = Regex("""^[A-Za-z0-9_-]{6,20}$""")
    private val ytUrlRegex = Regex("""(?:[?&]v=|youtu\.be/|/embed/|/shorts/)([A-Za-z0-9_-]{6,20})""")
    private val imdbRegex = Regex("""^tt\d+$""")
    private val scorecardRe = Regex("""<script[^>]*id=["']media-scorecard-json["'][^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val searchRowRe = Regex("""<search-page-media-row\b([^>]*)>(.*?)</search-page-media-row>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val attrYearRe = Regex("""releaseyear=["'](\d{4})["']""", RegexOption.IGNORE_CASE)
    private val attrTomatoRe = Regex("""tomatometerscore=["'](\d{1,3})["']""", RegexOption.IGNORE_CASE)
    private val attrHrefRe = Regex("""href=["'](https://www\.rottentomatoes\.com/(?:m|tv)/[^"'\s>]+)["']""", RegexOption.IGNORE_CASE)
    private val slotTitleRe = Regex("""slot=["']title["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val titleTagRe = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val releaseYearJsonRe = Regex(""""releaseYear"\s*:\s*"?(\d{4})"?""")

    fun cachedCast(imdbId: String): List<CastMember>? = castCache[imdbId]
    fun cachedVideos(imdbId: String): List<TrailerItem>? = videosCache[imdbId]
    fun cachedRt(imdbId: String): RtScore? = rtCache[imdbId]?.takeIf { it.hasAny }

    fun extractYouTubeId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        if (ytIdRegex.matches(s)) return s
        return ytUrlRegex.find(s)?.groupValues?.getOrNull(1)
    }

    fun normalizeVideoType(raw: String?): String {
        if (raw.isNullOrBlank()) return "Trailer"
        val low = raw.trim().lowercase(Locale.ROOT).replace('_', ' ').replace('-', ' ')
        return when (low) {
            "trailer", "trailers" -> "Trailer"
            "teaser", "teasers" -> "Teaser"
            "clip", "clips" -> "Clip"
            "featurette", "featurettes" -> "Featurette"
            "behind the scenes", "bts" -> "Behind the Scenes"
            "opening credits" -> "Opening Credits"
            "bloopers", "blooper", "gag reel" -> "Bloopers"
            "recap", "recaps" -> "Recap"
            else -> low.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    private fun videoTypeRank(type: String): Int = when (type) {
        "Trailer" -> 30
        "Teaser" -> 25
        "Clip" -> 20
        "Featurette" -> 15
        "Behind the Scenes" -> 12
        "Opening Credits" -> 10
        "Bloopers" -> 8
        "Recap" -> 6
        else -> 2
    }

    private fun traktClientId(ctx: Context): String =
        Trakt.credentials(ctx)?.clientId?.takeIf { it.isNotBlank() } ?: FALLBACK_TRAKT_CLIENT_ID

    // ---- Cast ----

    fun fetchCast(ctx: Context, imdbId: String, isSeries: Boolean, tmdbKey: String, lang: String): List<CastMember> {
        if (!imdbRegex.matches(imdbId)) return emptyList()
        castCache[imdbId]?.let { return it }

        var list = if (tmdbKey.isNotBlank()) tmdbCast(tmdbKey, lang, imdbId, isSeries) else emptyList()
        if (list.isEmpty()) list = traktCast(ctx, imdbId, isSeries)
        if (list.isNotEmpty()) castCache[imdbId] = list
        return list
    }

    private fun traktCast(ctx: Context, imdbId: String, isSeries: Boolean): List<CastMember> {
        val path = (if (isSeries) "/shows/" else "/movies/") + imdbId + "/people?extended=images"
        val body = traktGet(ctx, path) ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("cast") }.getOrNull() ?: return emptyList()
        val out = ArrayList<CastMember>()
        val seen = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= 30) break
            val c = arr.optJSONObject(i) ?: continue
            val p = c.optJSONObject("person") ?: continue
            val name = p.optString("name", "").trim()
            if (name.isEmpty()) continue
            val ids = p.optJSONObject("ids")
            val slug = ids?.optString("slug", "")?.trim().orEmpty().ifEmpty { null }
            val nm = ids?.optString("imdb", "")?.trim().orEmpty().ifEmpty { null }
            val tmdb = ids?.optLong("tmdb", 0L) ?: 0L
            val dedup = slug ?: name.lowercase(Locale.ROOT)
            if (!seen.add(dedup)) continue
            val role = joinArrayOrFallback(c.optJSONArray("characters"), c.optString("character", ""))
            val photo = traktHeadshot(p)
            out += CastMember(name, role, photo, slug, nm, tmdb)
        }
        return out
    }

    private fun tmdbCast(apiKey: String, lang: String, imdbId: String, isSeries: Boolean): List<CastMember> {
        val tmdbId = resolveTmdbId(apiKey, imdbId, isSeries)
        if (tmdbId <= 0L) return emptyList()
        val path = if (isSeries) "/tv/$tmdbId/credits" else "/movie/$tmdbId/credits"
        val root = tmdbGet(apiKey, path, "language=${enc(normLang(lang))}") ?: return emptyList()
        val arr = root.optJSONArray("cast") ?: return emptyList()
        val out = ArrayList<CastMember>()
        val seen = LinkedHashSet<Long>()
        for (i in 0 until arr.length()) {
            if (out.size >= 30) break
            val c = arr.optJSONObject(i) ?: continue
            val name = c.optString("name", "").trim()
            if (name.isEmpty()) continue
            val pid = c.optLong("id", 0L)
            if (pid > 0L && !seen.add(pid)) continue
            val character = c.optString("character", "").trim()
            val prof = c.optString("profile_path", "").trim()
            val photo = if (prof.startsWith("/")) TMDB_PROFILE + prof else null
            out += CastMember(name, character, photo, null, null, pid)
        }
        return out
    }

    // ---- Trailers / Videos ----

    fun fetchVideos(
        ctx: Context,
        imdbId: String,
        isSeries: Boolean,
        baseTrailers: List<CinemetaTrailer>,
        tmdbKey: String,
        lang: String
    ): List<TrailerItem> {
        val base = baseTrailers.map { TrailerItem(it.ytId, it.title, it.type, it.official) }
        if (!imdbRegex.matches(imdbId)) return base
        videosCache[imdbId]?.let { return mergeVideos(it, base) }

        var remote = if (tmdbKey.isNotBlank()) tmdbVideos(tmdbKey, lang, imdbId, isSeries) else emptyList()
        if (remote.isEmpty()) remote = traktVideos(ctx, imdbId, isSeries)
        if (remote.isNotEmpty()) videosCache[imdbId] = remote
        return mergeVideos(remote, base)
    }

    fun mergeVideos(primary: List<TrailerItem>, secondary: List<TrailerItem>): List<TrailerItem> {
        val out = ArrayList<TrailerItem>()
        val seen = LinkedHashSet<String>()
        for (v in primary) if (seen.add(v.ytId)) out += v
        for (v in secondary) if (seen.add(v.ytId)) out += v
        return out
    }

    private fun traktVideos(ctx: Context, imdbId: String, isSeries: Boolean): List<TrailerItem> {
        val path = (if (isSeries) "/shows/" else "/movies/") + imdbId + "/videos"
        val body = traktGet(ctx, path) ?: return emptyList()
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val scored = ArrayList<Pair<TrailerItem, Int>>()
        val seen = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            val site = v.optString("site", "").trim()
            if (site.isNotEmpty() && !site.equals("youtube", ignoreCase = true)) continue
            val yt = extractYouTubeId(v.optString("url", "")) ?: continue
            if (!seen.add(yt)) continue
            val type = normalizeVideoType(v.optString("type", ""))
            val title = v.optString("title", "").trim().ifEmpty { type }
            val official = v.optBoolean("official", false)
            val lang = v.optString("language", "")
            val sc = (if (official) 100 else 0) + (if (lang.equals("en", true)) 50 else 0) + videoTypeRank(type)
            scored += TrailerItem(yt, title, type, official) to sc
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    private fun tmdbVideos(apiKey: String, lang: String, imdbId: String, isSeries: Boolean): List<TrailerItem> {
        val tmdbId = resolveTmdbId(apiKey, imdbId, isSeries)
        if (tmdbId <= 0L) return emptyList()
        val path = if (isSeries) "/tv/$tmdbId/videos" else "/movie/$tmdbId/videos"
        val langs = buildList {
            val n = normLang(lang)
            if (n.isNotEmpty()) add(n)
            if (!n.equals("en-US", true)) add("en-US")
        }
        val scored = ArrayList<Pair<TrailerItem, Int>>()
        val seen = LinkedHashSet<String>()
        langs.forEachIndexed { idx, l ->
            val root = tmdbGet(apiKey, path, "language=${enc(l)}") ?: return@forEachIndexed
            val arr = root.optJSONArray("results") ?: return@forEachIndexed
            for (i in 0 until arr.length()) {
                val v = arr.optJSONObject(i) ?: continue
                if (!v.optString("site", "").equals("YouTube", true)) continue
                val yt = extractYouTubeId(v.optString("key", "")) ?: continue
                if (!seen.add(yt)) continue
                val type = normalizeVideoType(v.optString("type", ""))
                val name = v.optString("name", "").trim().ifEmpty { type }
                val official = v.optBoolean("official", false)
                val sc = (if (official) 100 else 0) + (if (idx == 0) 40 else 20) + videoTypeRank(type)
                scored += TrailerItem(yt, name, type, official) to sc
            }
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    // ---- Person Info ----

    fun fetchPersonInfo(ctx: Context, member: CastMember, tmdbKey: String, lang: String, translate: Boolean = false): PersonInfo? {
        val key = when {
            !member.traktSlug.isNullOrBlank() -> "slug:${member.traktSlug}"
            member.tmdbId > 0L -> "tmdb:${member.tmdbId}"
            !member.imdbId.isNullOrBlank() -> "imdb:${member.imdbId}"
            else -> "name:${member.name.trim().lowercase(Locale.ROOT)}"
        }
        personCache[key]?.let { return it }

        var info: PersonInfo? = null
        if (tmdbKey.isNotBlank()) info = tmdbPersonInfo(tmdbKey, lang, member)
        if (info == null) info = traktPersonInfo(ctx, member)
        // Not in the app language (Trakt is English; TMDB often has no translation): the Wikipedia article's
        // opening in that language, when there is one.
        val i0 = info
        if (i0 != null && !i0.bioLocalized && !MultiLangTitles.normalizeLang(lang).let { it.isEmpty() || it == "en" }) {
            var local = WikiSummaries.summary(i0.imdbId?.takeIf { it.isNotBlank() } ?: member.imdbId, lang)
            // With translation on, a much fuller English biography is translated instead of a one-line article.
            val english = i0.biography.trim()
            if (translate && WikiSummaries.looksEnglish(english) && (local == null || english.length > local.length * 2)) {
                Translator.translate(english, lang)?.let { local = it }
            }
            local?.let { info = i0.copy(biography = it, bioLocalized = true) }
        }
        if (info != null) {
            personCache[key] = info
            if (!info.traktSlug.isNullOrBlank()) personCache["slug:${info.traktSlug}"] = info
            if (info.tmdbId > 0L) personCache["tmdb:${info.tmdbId}"] = info
        }
        return info
    }

    private val knownForCache = ConcurrentHashMap<String, List<PersonCredit>>()
    private val SELF_ROLE = Regex("""(?i)\b(self|himself|herself|themselves|host|narrator|archive footage)\b""")
    private val NOT_KNOWN_FOR_GENRES = setOf("talk-show", "news", "game-show", "reality", "awards-show", "special-interest")

    /** Appearances as themselves and archive footage sort after the real roles in a filmography. */
    fun isSelfRole(role: String?): Boolean = role != null && SELF_ROLE.containsMatchIn(role)

    /**
     * The person's best-known titles, most votes first (TMDB with a key, else Trakt), without talk / award shows,
     * appearances as themselves and one- or two-episode guest spots. Cached; empty without an answer.
     */
    fun knownFor(ctx: Context, info: PersonInfo, tmdbKey: String, max: Int = 10): List<PersonCredit> {
        val cacheKey = info.traktSlug?.takeIf { it.isNotBlank() } ?: info.imdbId ?: "tmdb:${info.tmdbId}"
        knownForCache[cacheKey]?.let { return it }
        val voted = ArrayList<Pair<PersonCredit, Double>>()
        if (tmdbKey.isNotBlank() && info.tmdbId > 0L) {
            val root = tmdbGet(tmdbKey, "/person/${info.tmdbId}/combined_credits", "")
            val cast = root?.optJSONArray("cast")
            val seen = HashSet<String>()
            if (cast != null) for (i in 0 until cast.length()) {
                val c = cast.optJSONObject(i) ?: continue
                val series = c.optString("media_type") == "tv"
                val id = c.optLong("id", 0L).takeIf { it > 0L } ?: continue
                if (!seen.add((if (series) "tv:" else "movie:") + id)) continue
                val role = optStr(c, "character")
                if (isSelfRole(role)) continue
                val genres = c.optJSONArray("genre_ids")
                if (genres != null && (0 until genres.length()).any { genres.optInt(it) in setOf(10767, 10763, 10764) }) continue
                val title = optStr(c, if (series) "name" else "title")
                if (title.isBlank()) continue
                val year = optStr(c, if (series) "first_air_date" else "release_date").take(4).toIntOrNull() ?: 0
                val poster = optStr(c, "poster_path").takeIf { it.startsWith("/") }?.let { TMDB_POSTER + it }
                voted += PersonCredit(null, id, title, series, year, role, poster) to c.optDouble("vote_count", 0.0)
            }
        }
        if (voted.isEmpty()) {
            val pid = info.traktSlug?.takeIf { it.isNotBlank() } ?: info.imdbId?.takeIf { it.isNotBlank() }
            val seen = HashSet<String>()
            if (pid != null) for (show in listOf(false, true)) {
                val body = traktGet(ctx, "/people/${enc(pid)}/${if (show) "shows" else "movies"}?extended=full") ?: continue
                val cast = runCatching { JSONObject(body).optJSONArray("cast") }.getOrNull() ?: continue
                for (i in 0 until cast.length()) {
                    val entry = cast.optJSONObject(i) ?: continue
                    val m = entry.optJSONObject(if (show) "show" else "movie") ?: continue
                    val ids = m.optJSONObject("ids")
                    val imdb = ids?.let { optStr(it, "imdb") }.orEmpty()
                    val title = optStr(m, "title")
                    if (!imdb.startsWith("tt") || title.isBlank() || !seen.add(imdb)) continue
                    val chars = entry.optJSONArray("characters")
                    val role = if (chars != null && chars.length() > 0) (0 until chars.length()).joinToString(" / ") { chars.optString(it) }
                        else optStr(entry, "character")
                    if (isSelfRole(role)) continue
                    // A guest spot in a long-running series (one episode of The Next Generation) isn't what they're known for.
                    if (show && entry.has("episode_count") && entry.optInt("episode_count", 99) < 3) continue
                    val genres = m.optJSONArray("genres")
                    if (genres != null && (0 until genres.length()).any { genres.optString(it) in NOT_KNOWN_FOR_GENRES }) continue
                    voted += PersonCredit(imdb, ids?.optLong("tmdb", 0L) ?: 0L, title, show, m.optInt("year", 0), role,
                        "https://images.metahub.space/poster/medium/$imdb/img") to m.optDouble("votes", 0.0)
                }
            }
        }
        val out = voted.filter { it.second > 0.0 }.sortedByDescending { it.second }.take(max).map { it.first }
        if (out.isNotEmpty()) knownForCache[cacheKey] = out
        return out
    }

    private fun traktPersonInfo(ctx: Context, member: CastMember): PersonInfo? {
        val id = member.traktSlug?.takeIf { it.isNotBlank() }
            ?: member.imdbId?.takeIf { it.isNotBlank() }
            ?: traktSearchPersonSlug(ctx, member.name)
            ?: return null
        val body = traktGet(ctx, "/people/${enc(id)}?extended=full,images") ?: return null
        val p = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val name = p.optString("name", "").trim().ifEmpty { member.name }
        val bio = optStr(p, "biography")
        val birthday = optStr(p, "birthday")
        val death = optStr(p, "death")
        val birthplace = optStr(p, "birthplace")
        val knownFor = optStr(p, "known_for_department")
        val homepage = optStr(p, "homepage")
        val ids = p.optJSONObject("ids")
        val slug = ids?.let { optStr(it, "slug") }.orEmpty().ifEmpty { member.traktSlug }
        val nm = ids?.let { optStr(it, "imdb") }.orEmpty().ifEmpty { member.imdbId }
        val tmdb = ids?.optLong("tmdb", 0L)?.takeIf { it > 0L } ?: member.tmdbId
        val photo = traktHeadshot(p) ?: member.photoUrl

        val credits = traktPersonCredits(ctx, slug ?: id, knownFor)
        return PersonInfo(name, bio, birthday, death, birthplace, knownFor, photo, nm, tmdb, slug, homepage, credits)
    }

    private fun traktSearchPersonSlug(ctx: Context, name: String): String? {
        val body = traktGet(ctx, "/search/person?query=${enc(name.trim())}&limit=5") ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        var first: String? = null
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i)?.optJSONObject("person") ?: continue
            val slug = p.optJSONObject("ids")?.optString("slug", "")?.trim().orEmpty()
            if (slug.isEmpty()) continue
            if (first == null) first = slug
            if (p.optString("name", "").trim().equals(name.trim(), ignoreCase = true)) return slug
        }
        return first
    }

    private fun traktPersonCredits(ctx: Context, personId: String, knownFor: String): List<PersonCredit> {
        val byImdb = LinkedHashMap<String, PersonCredit>()
        collectTraktCredits(ctx, "/people/${enc(personId)}/movies", false, byImdb, knownFor)
        collectTraktCredits(ctx, "/people/${enc(personId)}/shows", true, byImdb, knownFor)
        return byImdb.values
            .sortedWith(compareByDescending<PersonCredit> { it.year > 0 }.thenByDescending { it.year })
            .take(36)
    }

    private fun collectTraktCredits(
        ctx: Context,
        path: String,
        isSeries: Boolean,
        out: MutableMap<String, PersonCredit>,
        knownFor: String
    ) {
        val body = traktGet(ctx, path) ?: return
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return
        val mediaKey = if (isSeries) "show" else "movie"
        fun addArr(arr: JSONArray?, isCrew: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONObject(i) ?: continue
                val m = entry.optJSONObject(mediaKey) ?: continue
                val ids = m.optJSONObject("ids")
                val imdb = ids?.optString("imdb", "")?.trim().orEmpty()
                val title = m.optString("title", "").trim()
                if (!imdbRegex.matches(imdb) || title.isEmpty() || out.containsKey(imdb)) continue
                val year = m.optInt("year", 0)
                val tmdb = ids?.optLong("tmdb", 0L) ?: 0L
                val role = if (isCrew) {
                    joinArrayOrFallback(entry.optJSONArray("jobs"), entry.optString("job", ""))
                } else {
                    joinArrayOrFallback(entry.optJSONArray("characters"), entry.optString("character", ""))
                }
                val poster = "https://images.metahub.space/poster/medium/$imdb/img"
                out[imdb] = PersonCredit(imdb, tmdb, title, isSeries, year, role, poster)
            }
        }
        addArr(root.optJSONArray("cast"), false)
        if (out.size < 6 || (knownFor.isNotBlank() && !knownFor.equals("acting", true))) {
            val crew = root.optJSONObject("crew")
            if (crew != null) {
                val keys = crew.keys()
                while (keys.hasNext()) {
                    addArr(crew.optJSONArray(keys.next()), true)
                }
            }
        }
    }

    private fun tmdbPersonInfo(apiKey: String, lang: String, member: CastMember): PersonInfo? {
        var pid = member.tmdbId
        if (pid <= 0L && member.imdbId?.startsWith("nm") == true) {
            val found = tmdbGet(apiKey, "/find/${enc(member.imdbId)}", "external_source=imdb_id")
            pid = found?.optJSONArray("person_results")?.optJSONObject(0)?.optLong("id", 0L) ?: 0L
        }
        if (pid <= 0L) {
            val found = tmdbGet(apiKey, "/search/person", "query=${enc(member.name.trim())}")
            val arr = found?.optJSONArray("results")
            if (arr != null) {
                var first = 0L
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optLong("id", 0L)
                    if (id <= 0L) continue
                    if (first == 0L) first = id
                    if (o.optString("name", "").trim().equals(member.name.trim(), true)) {
                        pid = id
                        break
                    }
                }
                if (pid <= 0L) pid = first
            }
        }
        if (pid <= 0L) return null
        val nLang = normLang(lang)
        val p = tmdbGet(apiKey, "/person/$pid", "append_to_response=combined_credits,external_ids&language=${enc(nLang)}")
            ?: return null
        var bio = optStr(p, "biography")
        val bioLocalized = bio.isNotEmpty() && !nLang.startsWith("en", true) && !WikiSummaries.looksEnglish(bio)
        if (bio.isEmpty() && !nLang.equals("en-US", true)) {
            val en = tmdbGet(apiKey, "/person/$pid", "language=en-US")
            if (en != null) bio = optStr(en, "biography")
        }
        val name = optStr(p, "name").ifEmpty { member.name }
        val birthday = optStr(p, "birthday")
        val deathday = optStr(p, "deathday")
        val birthplace = optStr(p, "place_of_birth")
        val knownFor = optStr(p, "known_for_department")
        val homepage = optStr(p, "homepage")
        val prof = optStr(p, "profile_path")
        val photo = if (prof.startsWith("/")) TMDB_PROFILE_LARGE + prof else member.photoUrl
        val imdbId = optStr(p, "imdb_id").ifEmpty {
            p.optJSONObject("external_ids")?.let { optStr(it, "imdb_id") }.orEmpty()
        }.ifEmpty { member.imdbId }

        val cc = p.optJSONObject("combined_credits")
        val credits = parseTmdbCredits(cc, knownFor)
        return PersonInfo(name, bio, birthday, deathday, birthplace, knownFor, photo, imdbId, pid, member.traktSlug, homepage, credits,
            bioLocalized)
    }

    private fun parseTmdbCredits(cc: JSONObject?, knownFor: String): List<PersonCredit> {
        if (cc == null) return emptyList()
        val byKey = LinkedHashMap<String, Pair<PersonCredit, Double>>()
        fun add(arr: JSONArray?, crew: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val mt = optStr(c, "media_type")
                val series = mt.equals("tv", true)
                if (!series && !mt.equals("movie", true)) continue
                val id = c.optLong("id", 0L)
                if (id <= 0L) continue
                val key = (if (series) "tv:" else "movie:") + id
                if (byKey.containsKey(key)) continue
                val title = optStr(c, if (series) "name" else "title")
                if (title.isEmpty()) continue
                val date = optStr(c, if (series) "first_air_date" else "release_date")
                val year = date.take(4).toIntOrNull() ?: 0
                val role = optStr(c, if (crew) "job" else "character")
                val pp = optStr(c, "poster_path")
                val poster = if (pp.startsWith("/")) TMDB_POSTER + pp else null
                val pop = c.optDouble("popularity", 0.0)
                val votes = c.optDouble("vote_count", 0.0).coerceAtMost(5000.0)
                val score = pop + votes * 0.04 + if (poster != null) 15.0 else 0.0
                byKey[key] = PersonCredit(null, id, title, series, year, role, poster) to score
            }
        }
        val preferCrew = knownFor.isNotBlank() && !knownFor.equals("acting", true)
        if (!preferCrew) add(cc.optJSONArray("cast"), false)
        if (preferCrew || byKey.size < 6) add(cc.optJSONArray("crew"), true)
        if (preferCrew) add(cc.optJSONArray("cast"), false)
        return byKey.values.sortedByDescending { it.second }.take(36).map { it.first }
    }

    fun resolveImdbId(apiKey: String, tmdbId: Long, isSeries: Boolean): String? {
        if (apiKey.isBlank() || tmdbId <= 0L) return null
        val ck = (if (isSeries) "tv:" else "movie:") + tmdbId
        tmdbToImdb[ck]?.let { return it.ifEmpty { null } }
        val root = tmdbGet(apiKey, (if (isSeries) "/tv/" else "/movie/") + "$tmdbId/external_ids", "")
        val id = root?.let { optStr(it, "imdb_id") }.orEmpty().takeIf { imdbRegex.matches(it) } ?: ""
        tmdbToImdb[ck] = id
        return id.ifEmpty { null }
    }

    // ---- Rotten Tomatoes ----

    fun fetchRtScore(imdbId: String, title: String, year: Int, isSeries: Boolean, mdblistKey: String): RtScore? {
        if (imdbId.isBlank()) return null
        rtCache[imdbId]?.let { return it.takeIf { s -> s.hasAny } }

        var found: RtScore? = null
        if (mdblistKey.isNotBlank() && imdbRegex.matches(imdbId)) {
            found = rtFromMdblist(imdbId, isSeries, mdblistKey.trim())
        }
        if (found == null || !found.hasAny) {
            found = rtFromPublic(title, year, isSeries)
        }
        val stored = if (found != null && found.hasAny) found else emptyRt
        rtCache[imdbId] = stored
        return stored.takeIf { it.hasAny }
    }

    private fun rtFromMdblist(imdbId: String, isSeries: Boolean, apiKey: String): RtScore? {
        val type = if (isSeries) "show" else "movie"
        val body = httpGet("$MDBLIST_API/imdb/$type/${enc(imdbId)}?apikey=${enc(apiKey)}", "application/json")
            ?: return null
        val ratings = runCatching { JSONObject(body).optJSONArray("ratings") }.getOrNull() ?: return null
        var critics = -1
        var audience = -1
        var url: String? = null
        for (i in 0 until ratings.length()) {
            val r = ratings.optJSONObject(i) ?: continue
            val src = optStr(r, "source").lowercase(Locale.ROOT)
            val v = parseScore(r.opt("value")).takeIf { it >= 0 } ?: parseScore(r.opt("score"))
            when (src) {
                "tomatoes" -> {
                    if (v >= 0) critics = v
                    optStr(r, "url").takeIf { it.isNotEmpty() }?.let { url = normalizeRtUrl(it) }
                }
                "tomatoesaudience", "popcorn" -> {
                    if (v >= 0) audience = v
                    if (url == null) optStr(r, "url").takeIf { it.isNotEmpty() }?.let { url = normalizeRtUrl(it) }
                }
            }
        }
        return if (critics >= 0 || audience >= 0) RtScore(critics, critics >= 75, audience, url) else null
    }

    private fun rtFromPublic(title: String, year: Int, isSeries: Boolean): RtScore? {
        if (title.isBlank()) return null
        val slug = slugify(title)
        val prefix = if (isSeries) "https://www.rottentomatoes.com/tv/" else "https://www.rottentomatoes.com/m/"
        if (slug.isNotEmpty()) {
            fetchAndVerifyRtPage(prefix + slug, title, year, isSeries)?.let { if (it.hasAny) return it }
            if (year > 1900) {
                fetchAndVerifyRtPage("${prefix}${slug}_$year", title, year, isSeries)?.let { if (it.hasAny) return it }
            }
        }
        val html = httpGet("https://www.rottentomatoes.com/search?search=${enc(title.trim())}", "text/html")
            ?: return null
        var bestUrl: String? = null
        var bestTomato = -1
        var bestRank = -1
        val wantKind = if (isSeries) "/tv/" else "/m/"
        val normWant = normCompare(title)
        for (m in searchRowRe.scan(html)) {
            val attrs = m.groupValues[1]
            val inner = m.groupValues[2]
            val href = attrHrefRe.find(inner)?.groupValues?.getOrNull(1) ?: continue
            if (!href.contains(wantKind)) continue
            val rowTitle = slotTitleRe.find(inner)?.groupValues?.getOrNull(1)?.let(::stripTags).orEmpty()
            val rowYear = attrYearRe.find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val rowTomato = attrTomatoRe.find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
            val rank = matchRank(normWant, normCompare(rowTitle), year, rowYear)
            if (rank > bestRank) {
                bestRank = rank
                bestUrl = href
                bestTomato = rowTomato
            }
        }
        if (bestUrl != null && bestRank >= 50) {
            val pageHtml = httpGet(bestUrl, "text/html")
            if (pageHtml != null) {
                parseScorecardHtml(pageHtml, bestUrl)?.let { if (it.hasAny) return it }
            }
            if (bestTomato >= 0) return RtScore(bestTomato, false, -1, bestUrl)
        }
        return null
    }

    private fun fetchAndVerifyRtPage(url: String, title: String, year: Int, isSeries: Boolean): RtScore? {
        val html = httpGet(url, "text/html") ?: return null
        titleTagRe.find(html)?.groupValues?.getOrNull(1)?.let { raw ->
            val pageTitle = stripTags(raw).replace(Regex("""(?i)\s*\|\s*Rotten Tomatoes.*$"""), "").trim()
            val normPage = normCompare(pageTitle)
            val normWant = normCompare(title)
            if (normPage.isNotEmpty() && normWant.isNotEmpty() && normWant !in normPage && normPage !in normWant) {
                return null
            }
        }
        val sc = parseScorecardHtml(html, url) ?: return null
        if (!sc.hasAny) return null
        if (year > 1900 && !isSeries) {
            val foundYr = releaseYearJsonRe.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (foundYr != null && kotlin.math.abs(foundYr - year) > 1) return null
        }
        return sc
    }

    private fun parseScorecardHtml(html: String, url: String): RtScore? {
        val raw = scorecardRe.find(html)?.groupValues?.getOrNull(1)?.trim() ?: return null
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val crit = root.optJSONObject("criticsScore")
        val aud = root.optJSONObject("audienceScore")
        val cScore = crit?.let { parseScore(it.opt("scorePercent")).takeIf { v -> v >= 0 } ?: parseScore(it.opt("score")) } ?: -1
        val cert = crit?.optBoolean("certified", false) ?: false
        val aScore = aud?.let { parseScore(it.opt("scorePercent")).takeIf { v -> v >= 0 } ?: parseScore(it.opt("score")) } ?: -1
        return if (cScore >= 0 || aScore >= 0) RtScore(cScore, cert, aScore, url) else null
    }

    private fun matchRank(normWanted: String, normFound: String, wantYear: Int, foundYear: Int): Int {
        if (normFound.isEmpty()) return -1
        var score = when {
            normFound == normWanted -> 60
            normWanted in normFound || normFound in normWanted -> 35
            else -> return -1
        }
        if (wantYear > 1900 && foundYear > 1900) {
            val diff = kotlin.math.abs(wantYear - foundYear)
            score += when (diff) {
                0 -> 40
                1 -> 25
                else -> return -1
            }
        } else {
            score += 15
        }
        return score
    }

    // ---- HTTP helpers ----

    private fun resolveTmdbId(apiKey: String, imdbId: String, isSeries: Boolean): Long {
        val ck = (if (isSeries) "tv:" else "movie:") + imdbId
        imdbToTmdb[ck]?.let { return it }
        val root = tmdbGet(apiKey, "/find/${enc(imdbId)}", "external_source=imdb_id") ?: return 0L
        val primary = root.optJSONArray(if (isSeries) "tv_results" else "movie_results")
        val secondary = root.optJSONArray(if (isSeries) "movie_results" else "tv_results")
        val id = primary?.optJSONObject(0)?.optLong("id", 0L)?.takeIf { it > 0L }
            ?: secondary?.optJSONObject(0)?.optLong("id", 0L)?.takeIf { it > 0L }
            ?: 0L
        if (id > 0L) imdbToTmdb[ck] = id
        return id
    }

    private fun traktGet(ctx: Context, path: String): String? {
        val conn = (URL(Trakt.API + path).openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("User-Agent", "CosmiStream/" + BuildConfig.VERSION_NAME)
            conn.setRequestProperty("trakt-api-version", "2")
            conn.setRequestProperty("trakt-api-key", traktClientId(ctx))
            if (conn.responseCode !in 200..299) null else readCapped(conn, 4 * 1024 * 1024)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /**
     * A title's TMDB plot in [lang] ("tr-TR"), by IMDb id; null without a key, a match or a translation. TMDB too
     * files some titles under another film's IMDb id (movie 47864, a 2010 short, under tt0079499, the 1979 Macbeth):
     * a result whose title and year clearly differ from [expectTitle] / [expectYear] is not used.
     */
    fun localizedOverview(apiKey: String, imdbId: String, series: Boolean, lang: String,
                          expectTitle: String = "", expectYear: Int = 0): String? =
        localizedHit(apiKey, imdbId, series, lang, expectTitle, expectYear)
            ?.let { optStr(it, "overview") }?.takeIf { it.isNotBlank() && !WikiSummaries.looksEnglish(it) }

    /**
     * A title's TMDB name in [lang], or null. Without a translation TMDB gives the original name ("進撃の巨人" to a
     * Turkish reader), so that one only counts when the title was made in [lang].
     */
    fun localizedTitle(apiKey: String, imdbId: String, series: Boolean, lang: String,
                       expectTitle: String, expectYear: Int): String? {
        val hit = localizedHit(apiKey, imdbId, series, lang, expectTitle, expectYear) ?: return null
        val name = optStr(hit, if (series) "name" else "title")
        val original = optStr(hit, if (series) "original_name" else "original_title")
        val own = optStr(hit, "original_language").equals(MultiLangTitles.normalizeLang(lang), true)
        return name.takeIf { it.isNotBlank() && (own || it != original) }
    }

    private fun localizedHit(apiKey: String, imdbId: String, series: Boolean, lang: String,
                             expectTitle: String, expectYear: Int): JSONObject? {
        if (apiKey.isBlank() || !imdbId.matches(Regex("""tt\d+"""))) return null
        val nLang = normLang(lang)
        if (nLang.startsWith("en", true)) return null
        val found = tmdbGet(apiKey, "/find/${enc(imdbId)}", "external_source=imdb_id&language=${enc(nLang)}") ?: return null
        val arr = found.optJSONArray(if (series) "tv_results" else "movie_results")
            ?: found.optJSONArray(if (series) "movie_results" else "tv_results")
        val hit = arr?.optJSONObject(0) ?: return null
        if (expectTitle.isNotBlank() && expectYear > 0) {
            val year = optStr(hit, if (series) "first_air_date" else "release_date").take(4).toIntOrNull() ?: 0
            val names = listOf(optStr(hit, if (series) "name" else "title"), optStr(hit, if (series) "original_name" else "original_title"))
            if (names.all { Cinemeta.isMislinked(expectTitle, expectYear, it, year) }) return null
        }
        return hit
    }

    /** TMDB's episode plots of a season in [lang], by episode number. */
    fun episodePlots(apiKey: String, imdbId: String, season: Int, lang: String): Map<Int, String> {
        if (apiKey.isBlank()) return emptyMap()
        val id = tmdbGet(apiKey, "/find/${enc(imdbId)}", "external_source=imdb_id")?.optJSONArray("tv_results")
            ?.optJSONObject(0)?.optLong("id") ?: return emptyMap()
        val list = tmdbGet(apiKey, "/tv/$id/season/$season", "language=${enc(normLang(lang))}")?.optJSONArray("episodes") ?: return emptyMap()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .associate { it.optInt("episode_number") to optStr(it, "overview") }.filterValues { it.isNotBlank() }
    }

    /** The services that stream a title in [region] (not those that only rent or sell it); null without an answer. */
    fun watchProviders(apiKey: String, imdbId: String, series: Boolean, region: String): List<WatchPlatforms.Platform>? {
        if (apiKey.isBlank()) return null
        val type = if (series) "tv" else "movie"
        val hits = tmdbGet(apiKey, "/find/${enc(imdbId)}", "external_source=imdb_id")?.optJSONArray("${type}_results") ?: return null
        val id = hits.optJSONObject(0)?.optLong("id") ?: return emptyList()
        val all = tmdbGet(apiKey, "/$type/$id/watch/providers", "")?.optJSONObject("results") ?: return null
        val here = all.optJSONObject(region) ?: return emptyList()
        val link = optStr(here, "link").takeIf { it.startsWith("https://") }.orEmpty()
        return listOf("flatrate", "free", "ads").flatMap { kind ->
            val list = here.optJSONArray(kind) ?: return@flatMap emptyList()
            (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                .map { WatchPlatforms.Platform(optStr(it, "provider_name"), link,
                    optStr(it, "logo_path").let { p -> if (p.startsWith("/")) "https://image.tmdb.org/t/p/w92$p" else "" }) }
        }
    }

    private fun tmdbGet(apiKey: String, path: String, query: String): JSONObject? {
        val key = apiKey.trim()
        val bearer = key.length > 40 || key.startsWith("eyJ")
        val sb = StringBuilder(TMDB_BASE).append(path)
        var hasQ = false
        if (!bearer) {
            sb.append("?api_key=").append(enc(key))
            hasQ = true
        }
        if (query.isNotBlank()) {
            sb.append(if (hasQ) '&' else '?').append(query)
        }
        val conn = (URL(sb.toString()).openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "CosmiStream/" + BuildConfig.VERSION_NAME)
            if (bearer) conn.setRequestProperty("Authorization", "Bearer $key")
            if (conn.responseCode !in 200..299) null
            else readCapped(conn, 4 * 1024 * 1024)?.let { runCatching { JSONObject(it) }.getOrNull() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGet(url: String, accept: String): String? {
        val conn = (URL(url).openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            if (conn.responseCode !in 200..299) null else readCapped(conn, 2 * 1024 * 1024)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun readCapped(conn: HttpURLConnection, maxBytes: Int): String? {
        return conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > maxBytes) return null
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }
    }

    private fun traktHeadshot(person: JSONObject): String? {
        val hs = person.optJSONObject("images")?.optJSONArray("headshot") ?: return null
        for (i in 0 until hs.length()) {
            val u = hs.optString(i, "").trim()
            if (u.isEmpty() || u == "null") continue
            return when {
                u.startsWith("https://") -> u
                u.startsWith("http://") -> "https://" + u.substring(7)
                u.startsWith("//") -> "https:$u"
                else -> "https://$u"
            }
        }
        return null
    }

    private fun joinArrayOrFallback(arr: JSONArray?, fallback: String): String {
        if (arr != null && arr.length() > 0) {
            val parts = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty() && s != "null") parts += s
            }
            if (parts.isNotEmpty()) return parts.joinToString(" / ")
        }
        return fallback.trim().takeIf { it != "null" }.orEmpty()
    }

    private fun optStr(o: JSONObject, key: String): String {
        if (!o.has(key) || o.isNull(key)) return ""
        val s = o.optString(key, "").trim()
        return if (s == "null") "" else s
    }

    private fun parseScore(raw: Any?): Int {
        if (raw == null || raw == JSONObject.NULL) return -1
        if (raw is Number) {
            val v = kotlin.math.round(raw.toDouble()).toInt()
            return if (v in 0..100) v else -1
        }
        val s = raw.toString().trim().removeSuffix("%")
        val d = s.toDoubleOrNull() ?: return -1
        val v = kotlin.math.round(d).toInt()
        return if (v in 0..100) v else -1
    }

    private fun normalizeRtUrl(u: String): String? {
        val s = u.trim()
        return when {
            s.startsWith("https://") -> s
            s.startsWith("/") -> "https://www.rottentomatoes.com$s"
            else -> null
        }
    }

    private fun slugify(title: String): String {
        val norm = Normalizer.normalize(title, Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
        return norm.lowercase(Locale.ROOT)
            .replace("&", "and")
            .replace(Regex("""['’]"""), "")
            .replace(Regex("""[^a-z0-9]+"""), "_")
            .trim('_')
    }

    private fun normCompare(s: String): String {
        val norm = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
        return norm.lowercase(Locale.ROOT).replace("&", "and").replace(Regex("""[^a-z0-9]+"""), " ").trim()
    }

    private fun stripTags(s: String): String = s
        .replace(Regex("""<[^>]+>"""), " ")
        .replace("&amp;", "&")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&quot;", "\"")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun normLang(lang: String): String = lang.trim().ifEmpty { "en-US" }
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
