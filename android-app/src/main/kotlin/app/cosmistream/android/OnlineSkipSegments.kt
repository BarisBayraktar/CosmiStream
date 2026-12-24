package app.cosmistream.android

import android.util.Log
import app.cosmistream.playback.SkipSegment
import app.cosmistream.playback.SkipSegmentType
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Community intro / recap / credits timestamps for movies and episodes by IMDb id, so streams without chapters can
 * still offer "Skip Intro" (same sources and merge order as the desktop's IntroDb.java). Sources, by priority:
 * IntroDB (https://introdb.app), AniSkip (anime, via the ani.zip episode mapping) and TheIntroDB
 * (https://theintrodb.org). Each segment type comes from the first source that has it. Blocking network IO.
 * An end of [UNTIL_END_MS] means "until the end of the video" (clip it to the duration once known).
 */
internal object OnlineSkipSegments {
    private const val TAG = "OnlineSkip"
    private const val INTRO_DB_SEGMENTS = "https://api.introdb.app/segments"
    private const val ANI_ZIP = "https://api.ani.zip/mappings"
    private const val ANI_SKIP = "https://api.aniskip.com/v2/skip-times/"
    private const val THE_INTRO_DB = "https://api.theintrodb.org/v2/media"
    private const val MAX_BYTES = 256 * 1024

    /** Sentinel end for segments that run to the end of the video. */
    const val UNTIL_END_MS = Long.MAX_VALUE / 4

    private val IMDB_RE = Regex("""tt\d{5,10}""")

    /** Answers per "imdb:season:episode" for this process (segments rarely change). */
    private val cache = ConcurrentHashMap<String, List<SkipSegment>>()

    /** Segments for [imdbId] (season / episode 0 for a movie); empty when unknown or on errors. */
    fun segments(imdbId: String, season: Int, episode: Int, userAgent: String): List<SkipSegment> {
        if (!IMDB_RE.matches(imdbId)) return emptyList()
        val key = "$imdbId:$season:$episode"
        cache[key]?.let { return it }
        val chosen = LinkedHashMap<SkipSegmentType, SkipSegment>()
        val sources: List<Pair<String, () -> List<SkipSegment>>> = listOf(
            "IntroDB" to { introDb(imdbId, season, episode, userAgent) },
            "AniSkip" to { if (season > 0 && episode > 0) aniSkip(imdbId, season, episode, userAgent) else emptyList<SkipSegment>() },
            "TheIntroDB" to { theIntroDb(imdbId, season, episode, userAgent) }
        )
        var anyFailed = false
        for ((name, fetch) in sources) {
            if (chosen.keys.containsAll(listOf(SkipSegmentType.INTRO, SkipSegmentType.RECAP, SkipSegmentType.CREDITS))) break
            runCatching { fetch() }
                .onSuccess { found -> for (s in found) chosen.putIfAbsent(s.type, s) }
                .onFailure { anyFailed = true; Log.w(TAG, "$name: ${it.message}") }
        }
        val out = chosen.values.sortedBy { it.startMs }
        // Don't remember an empty answer caused by network errors, so a later play can try again.
        if (out.isNotEmpty() || !anyFailed) cache[key] = out
        return out
    }

    private fun query(imdbId: String, season: Int, episode: Int): String {
        var q = "?imdb_id=" + URLEncoder.encode(imdbId, "UTF-8")
        if (season > 0 && episode > 0) q += "&season=$season&episode=$episode"
        return q
    }

    private fun seg(type: SkipSegmentType, startSec: Double, endSec: Double, source: String): SkipSegment? {
        val start = (startSec.coerceAtLeast(0.0) * 1000).toLong()
        val end = if (endSec.isInfinite()) UNTIL_END_MS else (endSec * 1000).toLong()
        return if (end > start + 1000) SkipSegment(type, start, end, source) else null
    }

    /** {"start_sec":314.5,"end_sec":331} (or start_ms / end_ms) -> (start, end) seconds, or null. */
    private fun secondsOf(v: Any?): Pair<Double, Double>? {
        val o = v as? JSONObject ?: return null
        fun num(key: String): Double? = if (o.isNull(key) || !o.has(key)) null else o.optDouble(key, Double.NaN).takeIf { !it.isNaN() }
        val start = num("start_sec") ?: num("start_ms")?.div(1000.0) ?: return null
        val end = num("end_sec") ?: num("end_ms")?.div(1000.0) ?: return null
        if (start < 0 || end <= start + 1) return null
        return start to end
    }

    /**
     * IntroDB /segments: {"intro":{...},"recap":null,"outro":{...},"post_credits":{...}}. A movie's credits stop where
     * a post-credits scene starts, so skipping them never skips the scene too.
     */
    private fun introDb(imdbId: String, season: Int, episode: Int, ua: String): List<SkipSegment> {
        val movie = season <= 0 || episode <= 0
        val body = get(INTRO_DB_SEGMENTS + query(imdbId, season, episode) + (if (movie) "&is_movie=true" else ""), ua)
            ?: return emptyList()
        val o = JSONObject(body)
        val intro = secondsOf(o.opt("intro"))
        val recap = secondsOf(o.opt("recap"))
        var credits = secondsOf(o.opt("outro"))
        val scene = secondsOf(o.opt("post_credits"))
        val c = credits
        if (c != null && scene != null && scene.first < c.second && scene.second > c.first) {
            credits = if (scene.first > c.first + 1) c.first to scene.first else null
        }
        return listOfNotNull(
            intro?.let { seg(SkipSegmentType.INTRO, it.first, it.second, "introdb") },
            recap?.let { seg(SkipSegmentType.RECAP, it.first, it.second, "introdb") },
            credits?.let { seg(SkipSegmentType.CREDITS, it.first, it.second, "introdb") }
        )
    }

    /**
     * AniSkip opening / ending / recap for anime. ani.zip maps the IMDb id to one MyAnimeList entry and lists that
     * entry's episodes with their TVDB season / episode; AniSkip is only asked when the requested episode is listed.
     */
    private fun aniSkip(imdbId: String, season: Int, episode: Int, ua: String): List<SkipSegment> {
        val map = get(ANI_ZIP + "?imdb_id=" + URLEncoder.encode(imdbId, "UTF-8"), ua) ?: return emptyList()
        val o = JSONObject(map)
        val mal = o.optJSONObject("mappings")?.let { m -> if (m.isNull("mal_id")) null else m.optLong("mal_id", -1L) }
            ?.takeIf { it > 0 } ?: return emptyList()
        var animeEp: String? = null
        val eps = o.optJSONObject("episodes")
        if (eps != null) {
            for (k in eps.keys()) {
                if (k.isEmpty() || !k.all { it.isDigit() }) continue
                val ep = eps.optJSONObject(k) ?: continue
                if (ep.optInt("seasonNumber", -1) == season && ep.optInt("episodeNumber", -1) == episode) {
                    animeEp = k
                    break
                }
            }
        }
        val epKey = animeEp ?: return emptyList()
        val body = get(ANI_SKIP + mal + "/" + epKey +
            "?types[]=op&types[]=ed&types[]=recap&types[]=mixed-op&types[]=mixed-ed&episodeLength=0", ua) ?: return emptyList()
        val r = JSONObject(body)
        if (!r.optBoolean("found", false)) return emptyList()
        val results = r.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<SkipSegment>()
        for (i in 0 until results.length()) {
            val m = results.optJSONObject(i) ?: continue
            val iv = m.optJSONObject("interval") ?: continue
            val type = when (m.optString("skipType")) {
                "op", "mixed-op" -> SkipSegmentType.INTRO
                "ed", "mixed-ed" -> SkipSegmentType.CREDITS
                "recap" -> SkipSegmentType.RECAP
                else -> null
            } ?: continue
            val st = iv.optDouble("startTime", Double.NaN)
            val et = iv.optDouble("endTime", Double.NaN)
            if (st.isNaN() || et.isNaN() || et <= st + 1) continue
            seg(type, st, et, "aniskip")?.let { out += it }
        }
        return out
    }

    /** TheIntroDB v2: {"intro":[{"start_ms":null,"end_ms":114179}],"credits":[{"start_ms":3082920,"end_ms":null}]}. */
    private fun theIntroDb(imdbId: String, season: Int, episode: Int, ua: String): List<SkipSegment> {
        val body = get(THE_INTRO_DB + query(imdbId, season, episode), ua) ?: return emptyList()
        val o = JSONObject(body)
        val out = ArrayList<SkipSegment>()
        for ((key, type) in listOf("intro" to SkipSegmentType.INTRO, "recap" to SkipSegmentType.RECAP,
            "credits" to SkipSegmentType.CREDITS, "preview" to SkipSegmentType.PREVIEW)) {
            val list: JSONArray = o.optJSONArray(key) ?: continue
            for (i in 0 until list.length()) {
                val m = list.optJSONObject(i) ?: continue
                // Null start = from the beginning; null end = until the end of the video.
                val start = if (m.isNull("start_ms")) 0.0 else m.optDouble("start_ms", 0.0) / 1000.0
                val end = if (m.isNull("end_ms")) Double.POSITIVE_INFINITY else m.optDouble("end_ms", Double.NaN) / 1000.0
                if (end.isNaN() || end <= start + 1) continue
                seg(type, start, end, "theintrodb")?.let { out += it }
            }
        }
        return out
    }

    /** The answer body, or null when the title isn't in the database (HTTP 404). Throws on other errors. */
    private fun get(url: String, userAgent: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = conn.responseCode
            if (code == 404) return null
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > MAX_BYTES) throw java.io.IOException("Response too large")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }
}
