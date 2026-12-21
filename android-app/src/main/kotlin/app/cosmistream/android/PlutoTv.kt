package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pluto TV (free, ad-supported, no account): live channels, categories and now/next, played from Pluto's own HLS
 * stitcher. The catalogue is whatever Pluto offers for the user's IP region — nothing here changes the region; where
 * Pluto isn't available the channel list is simply empty. Blocking network IO; parsing is pure (JVM-tested).
 */
internal data class PlutoSession(
    val token: String,
    val stitcher: String,
    val stitcherParams: String,
    val channelsBase: String,
    val country: String?,
    /** Epoch ms after which the session should be refreshed. */
    val expiresAt: Long
)

internal data class PlutoChannel(
    val id: String,
    val name: String,
    val number: Int,
    val logo: String?,
    val summary: String,
    val categoryIds: List<String>
)

internal data class PlutoCategory(val id: String, val name: String, val channelIds: List<String>)

internal data class PlutoProgram(val channelId: String, val title: String, val episode: String?, val startMs: Long, val endMs: Long)

internal object PlutoTv {
    private const val BOOT = "https://boot.pluto.tv/v4/start"
    private const val APP_VERSION = "9.11.0"

    /** Starts a session for the persisted random [clientId] (a UUID, not tied to the user). */
    fun boot(clientId: String, userAgent: String): PlutoSession {
        val q = listOf(
            "appName" to "web", "appVersion" to APP_VERSION, "deviceVersion" to "120.0.0", "deviceModel" to "web",
            "deviceMake" to "chrome", "deviceType" to "web", "clientID" to clientId, "clientModelNumber" to "1.0.0",
            "serverSideAds" to "false", "drmCapabilities" to ""
        ).joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        return parseBoot(get("$BOOT?$q", userAgent, null), System.currentTimeMillis())
    }

    fun parseBoot(json: String, now: Long): PlutoSession {
        val o = JSONObject(json)
        val token = o.optString("sessionToken").takeIf { it.isNotBlank() } ?: throw IllegalStateException("Pluto TV didn't start a session")
        val servers = o.optJSONObject("servers") ?: JSONObject()
        val refresh = o.optLong("refreshInSec", 3600).coerceIn(300, 4 * 3600)
        return PlutoSession(
            token = token,
            stitcher = servers.optString("stitcher").ifBlank { "https://cfd-v4-service-channel-stitcher-use1-1.prd.pluto.tv" }.trimEnd('/'),
            stitcherParams = o.optString("stitcherParams"),
            channelsBase = servers.optString("channels").ifBlank { "https://service-channels.clusters.pluto.tv" }.trimEnd('/'),
            country = o.optJSONObject("session")?.optString("countryCode")?.takeIf { it.isNotBlank() },
            expiresAt = now + refresh * 1000L
        )
    }

    fun channels(s: PlutoSession, userAgent: String): List<PlutoChannel> =
        parseChannels(get("${s.channelsBase}/v2/guide/channels?channelIds=&offset=0&limit=1000&sort=number%3Aasc", userAgent, s.token))

    fun categories(s: PlutoSession, userAgent: String): List<PlutoCategory> =
        parseCategories(get("${s.channelsBase}/v2/guide/categories", userAgent, s.token))

    /** Now / next for [channelIds] (in batches; the endpoint takes a comma list). */
    fun timelines(s: PlutoSession, channelIds: List<String>, userAgent: String, now: Long = System.currentTimeMillis()): Map<String, List<PlutoProgram>> {
        val out = HashMap<String, List<PlutoProgram>>()
        val start = iso(now - 30 * 60_000L)
        for (batch in channelIds.chunked(100)) {
            val url = "${s.channelsBase}/v2/guide/timelines?start=${URLEncoder.encode(start, "UTF-8")}&channelIds=" +
                URLEncoder.encode(batch.joinToString(","), "UTF-8") + "&duration=240"
            out += parseTimelines(get(url, userAgent, s.token))
        }
        return out
    }

    /** HLS master playlist of a live channel. */
    fun streamUrl(s: PlutoSession, channelId: String): String =
        "${s.stitcher}/v2/stitch/hls/channel/$channelId/master.m3u8?${s.stitcherParams}&jwt=${URLEncoder.encode(s.token, "UTF-8")}&masterJWTPassthrough=true"

    fun parseChannels(json: String): List<PlutoChannel> {
        val arr = dataArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifEmpty { o.optString("_id") }.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (o.optBoolean("plutoOfficeOnly", false)) return@mapNotNull null
            PlutoChannel(
                id = id, name = o.optString("name").ifEmpty { id }, number = o.optInt("number", 0),
                logo = logoOf(o, id), summary = o.optString("summary"),
                categoryIds = strings(o.optJSONArray("categoryIDs") ?: o.optJSONArray("categoryIds"))
            )
        }.sortedBy { it.number }
    }

    private fun logoOf(o: JSONObject, id: String): String? {
        o.optJSONArray("images")?.let { imgs ->
            val byType = (0 until imgs.length()).mapNotNull { imgs.optJSONObject(it) }.associateBy { it.optString("type") }
            for (t in listOf("colorLogoPNG", "colorLogoSVG", "logo", "solidLogoPNG", "featuredImage")) {
                byType[t]?.optString("url")?.takeIf { it.startsWith("http") && !it.endsWith(".svg") }?.let { return it }
            }
        }
        o.optJSONObject("colorLogoPNG")?.optString("path")?.takeIf { it.startsWith("http") }?.let { return it }
        return "https://images.pluto.tv/channels/$id/colorLogoPNG.png"
    }

    fun parseCategories(json: String): List<PlutoCategory> {
        val arr = dataArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifEmpty { o.optString("_id") }.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PlutoCategory(id, o.optString("name").ifEmpty { id }, strings(o.optJSONArray("channelIDs") ?: o.optJSONArray("channelIds")))
        }
    }

    fun parseTimelines(json: String): Map<String, List<PlutoProgram>> {
        val arr = dataArray(json)
        val out = HashMap<String, List<PlutoProgram>>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val id = c.optString("channelId").ifEmpty { c.optString("id") }.takeIf { it.isNotBlank() } ?: continue
            val tl = c.optJSONArray("timelines") ?: continue
            out[id] = (0 until tl.length()).mapNotNull { j ->
                val t = tl.optJSONObject(j) ?: return@mapNotNull null
                val start = parseIso(t.optString("start")) ?: return@mapNotNull null
                val stop = parseIso(t.optString("stop")) ?: return@mapNotNull null
                val ep = t.optJSONObject("episode")
                val series = ep?.optJSONObject("series")?.optString("name")?.takeIf { it.isNotBlank() }
                val title = series ?: t.optString("title").ifBlank { ep?.optString("name").orEmpty() }
                val epName = ep?.optString("name")?.takeIf { it.isNotBlank() && it != title }
                PlutoProgram(id, title, epName, start, stop)
            }.sortedBy { it.startMs }
        }
        return out
    }

    /** (now, next) for a channel's programmes at [now]. */
    fun nowNext(list: List<PlutoProgram>?, now: Long): Pair<PlutoProgram?, PlutoProgram?> {
        if (list.isNullOrEmpty()) return null to null
        val idx = list.indexOfFirst { now >= it.startMs && now < it.endMs }
        if (idx < 0) return null to list.firstOrNull { it.startMs > now }
        return list[idx] to list.getOrNull(idx + 1)
    }

    private fun dataArray(json: String): JSONArray {
        val t = json.trim()
        if (t.startsWith("[")) return JSONArray(t)
        return JSONObject(t).optJSONArray("data") ?: JSONArray()
    }

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }

    private fun isoFormat() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    fun iso(ms: Long): String = isoFormat().format(Date(ms))

    fun parseIso(s: String): Long? {
        if (s.isBlank()) return null
        for (p in listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX")) {
            runCatching { SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)?.time }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun get(url: String, userAgent: String, token: String?): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/json")
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Pluto TV HTTP $code")
            return conn.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }
}
