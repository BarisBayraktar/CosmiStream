package app.cosmistream.android

import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Xtream Codes IPTV logins (server + username + password), as on the desktop app. A login is kept as the panel's
 * own M3U link (`get.php?username=…&password=…`), so it is saved and reloaded like any playlist URL. When loaded,
 * the channels come from the panel's JSON API (`player_api.php`): live channels only, which keeps the list small on
 * panels whose M3U also holds thousands of films and series. The guide is the panel's `xmltv.php`, named in the
 * playlist's url-tvg (so it loads like any M3U's own guide).
 */
internal object Xtream {
    /** A big panel's live list (10 000+ channels) runs to several MB of JSON. */
    const val MAX_JSON_BYTES = 32 * 1024 * 1024

    /** The panel refused the username / password, or the account has expired. */
    class LoginFailed(msg: String) : IOException(msg)

    data class Login(val base: String, val user: String, val pass: String, val hls: Boolean) {
        val playlistUrl get() = "$base/get.php?username=${enc(user)}&password=${enc(pass)}&type=m3u_plus&output=${if (hls) "m3u8" else "ts"}"
        val epgUrl get() = "$base/xmltv.php?username=${enc(user)}&password=${enc(pass)}"
        fun api(action: String?) = "$base/player_api.php?username=${enc(user)}&password=${enc(pass)}" +
            (if (action == null) "" else "&action=$action")
        fun streamUrl(id: String) = "$base/live/${seg(user)}/${seg(pass)}/$id${if (hls) ".m3u8" else ".ts"}"
    }

    /** The panel address as typed ("example.com:8080", a pasted get.php link…) as `http(s)://host[:port][/path]`. */
    fun normalizeServer(server: String?): String? {
        var s = server?.trim().orEmpty()
        if (s.isEmpty()) return null
        if (!s.matches(Regex("(?i)https?://.*"))) s = "http://$s"
        s = s.substringBefore('?')
        s = s.replace(Regex("(?i)/(get|player_api|xmltv|panel_api)\\.php$"), "").trimEnd('/')
        val host = runCatching { java.net.URI(s).host }.getOrNull()
        return if (host.isNullOrBlank()) null else s
    }

    fun login(server: String?, user: String?, pass: String?): Login? {
        val base = normalizeServer(server) ?: return null
        if (user.isNullOrBlank() || pass.isNullOrEmpty()) return null
        return Login(base, user.trim(), pass, false)
    }

    /** An Xtream panel's M3U link (`…/get.php?username=…&password=…`) as a login, else null. */
    fun parse(url: String?): Login? {
        if (url == null) return null
        val q = url.indexOf('?')
        if (q < 0 || !url.substring(0, q).lowercase().endsWith("/get.php")) return null
        val p = HashMap<String, String>()
        for (kv in url.substring(q + 1).split('&')) {
            val eq = kv.indexOf('=')
            if (eq <= 0) continue
            p[kv.substring(0, eq).lowercase()] = runCatching { URLDecoder.decode(kv.substring(eq + 1), "UTF-8") }.getOrDefault("")
        }
        val base = normalizeServer(url.substring(0, q)) ?: return null
        val user = p["username"].orEmpty()
        val pass = p["password"].orEmpty()
        if (user.isEmpty() || pass.isEmpty()) return null
        val out = p["output"].orEmpty().lowercase()
        return Login(base, user, pass, out == "m3u8" || out == "hls")
    }

    /**
     * The panel's live channels as M3U text (tvg-id, logo, category as group, url-tvg = the panel's guide), for the
     * ordinary playlist parser. Throws [LoginFailed] for a refused login; other exceptions when the API isn't there
     * (the caller then reads the M3U link instead).
     */
    fun liveM3u(l: Login, get: (String) -> String): String {
        val info = runCatching { org.json.JSONObject(get(l.api(null))) }.getOrNull()
            ?: throw IOException("Not an Xtream Codes panel")
        val user = info.optJSONObject("user_info") ?: throw IOException("Not an Xtream Codes panel")
        val auth = user.opt("auth")?.toString().orEmpty()
        if (auth != "1" && auth != "1.0" && auth != "true") throw LoginFailed("Wrong username or password")
        val status = user.optString("status", "")
        if (status.isNotEmpty() && !status.equals("Active", ignoreCase = true)) throw LoginFailed("Account ${status.lowercase()}")

        // Catch-up: the server's time zone, for its timeshift addresses.
        val tz = info.optJSONObject("server_info")?.optString("timezone", "").orEmpty()
        val groups = HashMap<String, String>()
        runCatching { org.json.JSONArray(get(l.api("get_live_categories"))) }.getOrNull()?.let { cats ->
            for (i in 0 until cats.length()) {
                val c = cats.optJSONObject(i) ?: continue
                groups[idOf(c.opt("category_id"))] = c.optString("category_name", "")
            }
        }
        val streams = org.json.JSONArray(get(l.api("get_live_streams")))
        val sb = StringBuilder("#EXTM3U url-tvg=\"").append(l.epgUrl).append("\"\n")
        for (i in 0 until streams.length()) {
            val s = streams.optJSONObject(i) ?: continue
            if (s.isNull("stream_id")) continue
            val name = s.optString("name", "").replace('\n', ' ').replace('\r', ' ').trim()
            if (name.isEmpty()) continue
            sb.append("#EXTINF:-1 tvg-id=\"").append(attr(s.optString("epg_channel_id", "").takeUnless { it == "null" }.orEmpty()))
                .append("\" tvg-name=\"").append(attr(name))
                .append("\" tvg-logo=\"").append(attr(s.optString("stream_icon", "").takeUnless { it == "null" }.orEmpty()))
                .append("\" group-title=\"").append(attr(groups[idOf(s.opt("category_id"))].orEmpty())).append("\"")
                .append(archive(s, tz)).append(",")
                .append(name).append('\n')
                .append(l.streamUrl(idOf(s.opt("stream_id")))).append('\n')
        }
        return sb.toString()
    }

    /** Catch-up attributes of an archived channel (tv_archive = 1): Xtream timeshift, its days and time zone. */
    private fun archive(s: org.json.JSONObject, tz: String): String {
        if (idOf(s.opt("tv_archive")) != "1") return ""
        val days = idOf(s.opt("tv_archive_duration")).ifEmpty { "3" }
        return " catchup=\"xc\" catchup-days=\"${attr(days)}\"" + if (tz.isBlank()) "" else " catchup-tz=\"${attr(tz)}\""
    }

    /** Ids come as numbers or strings ("42", 42, 42.0). */
    private fun idOf(v: Any?): String = when (v) {
        is Number -> v.toLong().toString()
        null -> ""
        else -> v.toString().trim().removeSuffix(".0")
    }

    private fun attr(s: String) = s.replace('"', '\'').replace('\n', ' ')
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun seg(s: String) = enc(s).replace("+", "%20")
}
