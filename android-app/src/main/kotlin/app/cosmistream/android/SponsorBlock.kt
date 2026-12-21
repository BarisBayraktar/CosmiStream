package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * SponsorBlock (https://sponsor.ajay.app, crowd-sourced, CC BY-NC-SA data) segments for YouTube videos.
 *
 * Privacy: only the first 4 hex chars of sha256(videoId) are sent (k-anonymity endpoint); the matching video is
 * picked locally. Also: Return YouTube Dislike vote estimates. Blocking network IO.
 */
internal object SponsorBlock {
    data class Segment(val category: String, val startMs: Long, val endMs: Long, val uuid: String)

    enum class Mode { SKIP, BUTTON, OFF }

    /** Category id -> label (in SponsorBlock's display order). */
    val CATEGORIES: List<Pair<String, String>> = listOf(
        "sponsor" to "Sponsor",
        "selfpromo" to "Unpaid / self promotion",
        "interaction" to "Interaction reminder (subscribe)",
        "intro" to "Intermission / intro",
        "outro" to "Endcards / credits",
        "preview" to "Preview / recap",
        "music_offtopic" to "Music: non-music section",
        "filler" to "Filler tangent"
    )

    /** Default per category: skip sponsors and self promotion automatically, offer a button for the rest. */
    fun defaultMode(category: String): Mode = when (category) {
        "sponsor", "selfpromo", "interaction" -> Mode.SKIP
        "filler" -> Mode.OFF
        else -> Mode.BUTTON
    }

    /** Seek-bar colours (SponsorBlock's defaults). */
    fun color(category: String): Int = when (category) {
        "sponsor" -> 0xFF00D400.toInt()
        "selfpromo" -> 0xFFFFFF00.toInt()
        "interaction" -> 0xFFCC00FF.toInt()
        "intro" -> 0xFF00FFFF.toInt()
        "outro" -> 0xFF0202ED.toInt()
        "preview" -> 0xFF008FD6.toInt()
        "music_offtopic" -> 0xFFFF9900.toInt()
        "filler" -> 0xFF7300FF.toInt()
        else -> 0xFFFFFFFF.toInt()
    }

    fun label(category: String): String = CATEGORIES.firstOrNull { it.first == category }?.second ?: category

    fun hashPrefix(videoId: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }.take(4)
    }

    /** Segments of [videoId] in [categories] (empty when there are none; throws on network errors). */
    fun segments(videoId: String, categories: Collection<String>, userAgent: String): List<Segment> {
        if (categories.isEmpty()) return emptyList()
        val cats = JSONArray(categories.toList()).toString()
        val url = "https://sponsor.ajay.app/api/skipSegments/${hashPrefix(videoId)}?categories=" +
            java.net.URLEncoder.encode(cats, "UTF-8") + "&actionTypes=" + java.net.URLEncoder.encode("[\"skip\"]", "UTF-8")
        val (code, body) = get(url, userAgent)
        if (code == 404) return emptyList() // nothing for this prefix
        if (code !in 200..299) throw IllegalStateException("SponsorBlock HTTP $code")
        return parse(body, videoId)
    }

    /** Parses the hash-prefix response, keeping only [videoId]'s segments (exposed for tests). */
    fun parse(body: String, videoId: String): List<Segment> {
        val arr = JSONArray(body)
        val out = ArrayList<Segment>()
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            if (v.optString("videoID") != videoId) continue
            val segs = v.optJSONArray("segments") ?: continue
            for (j in 0 until segs.length()) {
                val s = segs.optJSONObject(j) ?: continue
                val range = s.optJSONArray("segment") ?: continue
                if (s.optString("actionType", "skip") != "skip") continue
                val start = (range.optDouble(0, -1.0) * 1000).toLong()
                val end = (range.optDouble(1, -1.0) * 1000).toLong()
                if (start < 0 || end <= start) continue
                out += Segment(s.optString("category"), start, end, s.optString("UUID"))
            }
        }
        return out.sortedBy { it.startMs }
    }

    /** The segment covering [positionMs] (a little slack at the end so we don't re-trigger after skipping). */
    fun segmentAt(segments: List<Segment>, positionMs: Long): Segment? =
        segments.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs - 300 }

    /** Return YouTube Dislike estimate: (likes, dislikes), or null. */
    fun votes(videoId: String, userAgent: String): Pair<Long, Long>? {
        val (code, body) = get("https://returnyoutubedislikeapi.com/votes?videoId=$videoId", userAgent)
        if (code !in 200..299) return null
        val o = JSONObject(body)
        return o.optLong("likes", -1) to o.optLong("dislikes", -1)
    }

    private fun get(url: String, userAgent: String): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = conn.responseCode
            val body = (if (code >= 400) conn.errorStream else conn.inputStream)?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
            return code to body
        } finally {
            conn.disconnect()
        }
    }
}
