package app.cosmistream.android

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Stalker / Ministra portals (MAG set-top box middleware) as a Live TV playlist, as in the desktop app's
 * Stalker.java: a MAC cookie, MAG headers and a handshake token; channels are `http://stalker.invalid/…`
 * placeholders whose short-lived address [resolve] makes (create_link) when a channel starts. Saved as the
 * playlist link `stalker://<portal>?mac=<MAC>`.
 */
internal object Stalker {
    class Refused(msg: String) : IOException(msg)

    data class Portal(val url: String, val mac: String) {
        val pref: String get() = "stalker://" + URLEncoder.encode(url, "UTF-8") + "?mac=" + URLEncoder.encode(mac, "UTF-8")
    }

    private val macRe = Regex("""^([0-9A-F]{2}:){5}[0-9A-F]{2}$""")
    private const val UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
    private const val PLACEHOLDER = "http://stalker.invalid/"

    fun portal(address: String?, mac: String?): Portal? {
        var u = address?.trim().orEmpty()
        if (u.isEmpty()) return null
        if (!u.matches(Regex("(?i)https?://.*"))) u = "http://$u"
        u = u.trimEnd('/')
        val m = mac?.trim()?.uppercase(Locale.ROOT)?.replace('-', ':').orEmpty()
        if (!macRe.matches(m)) return null
        if (runCatching { java.net.URI(u).host }.getOrNull().isNullOrBlank()) return null
        return Portal(u, m)
    }

    fun parse(pref: String?): Portal? {
        if (pref == null || !pref.startsWith("stalker://")) return null
        val rest = pref.removePrefix("stalker://")
        val q = rest.indexOf("?mac=")
        if (q < 0) return null
        return portal(URLDecoder.decode(rest.substring(0, q), "UTF-8"), URLDecoder.decode(rest.substring(q + 5), "UTF-8"))
    }

    fun isPlaceholder(url: String?) = url != null && url.startsWith(PLACEHOLDER)

    private data class Session(val api: String, val token: String)
    private val sessions = ConcurrentHashMap<Portal, Session>()

    private fun apis(url: String): List<String> {
        val root = url.replace(Regex("(?i)/c$"), "")
        if (root.lowercase(Locale.ROOT).endsWith("/stalker_portal")) return listOf("$root/server/load.php")
        return listOf("$root/portal.php", "$root/server/load.php", "$root/stalker_portal/server/load.php")
    }

    private fun call(p: Portal, api: String, token: String?, query: String): org.json.JSONObject {
        val conn = (URL("$api?$query&JsHttpRequest=1-xml").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("X-User-Agent", "Model: MAG250; Link: WiFi")
            setRequestProperty("Referer", p.url + "/")
            setRequestProperty("Cookie", "mac=" + URLEncoder.encode(p.mac, "UTF-8") + "; stb_lang=en; timezone=UTC")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val code = conn.responseCode
            if (code == 401 || code == 403) throw Refused("The portal refused this MAC address")
            if (code / 100 != 2) throw IOException("Portal answered HTTP $code")
            val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return runCatching { org.json.JSONObject(body) }.getOrNull() ?: throw IOException("Not a Stalker portal")
        } finally {
            conn.disconnect()
        }
    }

    private fun session(p: Portal, fresh: Boolean): Session {
        if (!fresh) sessions[p]?.let { return it }
        var last: IOException = IOException("Not a Stalker portal")
        for (api in apis(p.url)) {
            try {
                val token = call(p, api, null, "type=stb&action=handshake&token=").optJSONObject("js")?.optString("token").orEmpty()
                if (token.isBlank()) continue
                val prof = call(p, api, token, "type=stb&action=get_profile&hd=1&stb_type=MAG250&num_banks=2&ver=").optJSONObject("js")
                if (prof?.opt("blocked")?.toString() == "1") throw Refused("The portal has blocked this MAC address")
                return Session(api, token).also { sessions[p] = it }
            } catch (r: Refused) {
                throw r
            } catch (e: IOException) {
                last = e
            }
        }
        throw last
    }

    /** The portal's live channels as M3U text (genres as groups, guide ids, logos) for the playlist parser. */
    fun liveM3u(p: Portal): String {
        val s = session(p, true)
        val genres = HashMap<String, String>()
        call(p, s.api, s.token, "type=itv&action=get_genres").optJSONArray("js")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { g -> genres[g.opt("id").toString()] = g.optString("title") }
        }
        val data = call(p, s.api, s.token, "type=itv&action=get_all_channels").optJSONObject("js")?.optJSONArray("data")
        if (data == null || data.length() == 0) throw IOException("The portal sent no channels for this MAC address")
        fun attr(v: String) = v.replace('"', '\'').replace('\n', ' ')
        val sb = StringBuilder("#EXTM3U\n")
        for (i in 0 until data.length()) {
            val c = data.optJSONObject(i) ?: continue
            val name = c.optString("name").trim()
            val cmd = c.optString("cmd").trim()
            if (name.isEmpty() || cmd.isEmpty()) continue
            val logo = c.optString("logo").takeIf { it.startsWith("http") }.orEmpty()
            sb.append("#EXTINF:-1 tvg-id=\"").append(attr(c.optString("xmltv_id")))
                .append("\" tvg-name=\"").append(attr(name))
                .append("\" tvg-logo=\"").append(attr(logo))
                .append("\" group-title=\"").append(attr(genres[c.opt("tv_genre_id")?.toString()].orEmpty())).append("\",")
                .append(name.replace('\n', ' ')).append('\n')
                .append(PLACEHOLDER).append(URLEncoder.encode(p.pref, "UTF-8")).append('/')
                .append(URLEncoder.encode(cmd, "UTF-8")).append('\n')
        }
        return sb.toString()
    }

    /** A placeholder's playable address (create_link; a new session when the token has expired). */
    fun resolve(placeholder: String): String {
        val rest = placeholder.removePrefix(PLACEHOLDER)
        val slash = rest.indexOf('/')
        if (slash < 0) throw IOException("Bad Stalker channel")
        val p = parse(URLDecoder.decode(rest.substring(0, slash), "UTF-8")) ?: throw IOException("Bad Stalker channel")
        val cmd = URLDecoder.decode(rest.substring(slash + 1), "UTF-8")
        val prefix = Regex("^(?i)(ffmpeg|ffrt\\d*|auto)\\s+")
        for (attempt in 0..1) {
            val s = session(p, attempt > 0)
            try {
                val link = call(p, s.api, s.token, "type=itv&action=create_link&cmd=" + URLEncoder.encode(cmd, "UTF-8"))
                    .optJSONObject("js")?.optString("cmd").orEmpty().trim().replace(prefix, "")
                if (link.matches(Regex("(?i)https?://.+"))) return link
            } catch (r: Refused) {
                if (attempt > 0) throw r
            }
        }
        val direct = cmd.replace(prefix, "")
        if (direct.matches(Regex("(?i)https?://.+")) && "localhost" !in direct) return direct
        throw IOException("The portal gave no address for this channel")
    }
}
