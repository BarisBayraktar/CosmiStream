package app.cosmistream.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Video-site search (port of the desktop's WebVideos.java): YouTube (NewPipe, like the YouTube page), Dailymotion
 * (its public API), Odysee (its Lighthouse search API), Bilibili (its web search API) and Mail.ru Video (its search
 * page). Each site is isolated: one failing only drops its own hits. Non-YouTube hits are resolved to direct
 * streams ([resolve]: Odysee's API, else the bundled yt-dlp) so they play in the built-in player. Blocking; never
 * call on the main thread.
 *
 * OK.ru is not searched: its anonymous search ignores the query (it answers with its top videos).
 */
internal object WebVideos {
    val SITES = listOf("YouTube", "Dailymotion", "Odysee", "Bilibili", "Mail.ru", "OK.ru", "Internet Archive", "PeerTube", "BitChute")
    /** Sites searched for a details screen's sources (YouTube has its own "official uploads" rows there). */
    val SOURCE_SITES = listOf("Dailymotion", "Odysee", "Bilibili", "Mail.ru", "OK.ru", "Internet Archive", "PeerTube", "BitChute")
    private const val PER_SITE = 18
    private const val PER_SITE_SOURCES = 6
    private val UA = FreeSites.UA

    data class Hit(val site: String, val url: String, val title: String, val channel: String?, val thumb: String?, val duration: String?)

    /** What a hit plays: [url] for the built-in player, with its headers and (Bilibili / DASH) separate audio. */
    data class Resolved(val url: String, val extras: StreamExtras, val title: String?)

    /** Every site's hits, in [SITES] order; a site that fails or times out contributes nothing. */
    fun searchAll(query: String, sites: List<String> = SITES): Map<String, List<Hit>> {
        val pool = Executors.newFixedThreadPool(sites.size.coerceAtLeast(1), BgThreads.factory("webvideos-search"))
        try {
            val fs = LinkedHashMap<String, Future<List<Hit>>>()
            for (site in sites) fs[site] = pool.submit<List<Hit>> { search(site, query) }
            val out = LinkedHashMap<String, List<Hit>>()
            for ((site, f) in fs) out[site] = runCatching { f.get(45, TimeUnit.SECONDS) }.getOrDefault(emptyList())
            return out
        } finally {
            pool.shutdownNow()
        }
    }

    fun search(site: String, query: String): List<Hit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return when (site) {
            "YouTube" -> youtube(q)
            "Dailymotion" -> dailymotion(q)
            "Odysee" -> odysee(q)
            "Bilibili" -> bilibili(q)
            "Mail.ru" -> mailru(q)
            "OK.ru" -> okru(q)
            "Internet Archive" -> internetArchive(q)
            "PeerTube" -> peertube(q)
            "BitChute" -> bitchute(q)
            else -> emptyList()
        }
    }

    private fun youtube(q: String): List<Hit> {
        YouTube.init()
        return YouTube.search(q, YouTube.FILTER_VIDEOS).items
            .filter { it.kind == YtItem.Kind.VIDEO && !it.isShort && !it.isLive }
            .take(PER_SITE)
            .map { v -> Hit("YouTube", v.url, v.title, v.uploader.ifBlank { null }, v.thumbnail, if (v.durationSec > 0) duration(v.durationSec) else null) }
    }

    /** No trailers, teasers or behind-the-scenes clips from the Internet Archive (its lengths are mostly unknown). */
    private val IA_NOT_FULL = Regex("""(?i)\b(trailer|teaser|promo|behind the scenes|making of|blooper|clip)\b""")

    /**
     * The Internet Archive's movie collections (its public advanced search, no key): fan productions (Axanar keeps
     * its films there), public-domain films and old TV. Most results carry no running time.
     */
    private val iaVideoCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
    private val IA_NONE = "" to ""

    /**
     * The upload's video file from its file list (archive.org/metadata): an original or derived MP4 / Matroska / WebM /
     * Ogg video, the largest, as (download URL, length in seconds or ""); null for uploads without one.
     */
    fun iaVideo(id: String): Pair<String, String>? {
        iaVideoCache[id]?.let { return if (it === IA_NONE) null else it }
        val root = runCatching { JSONObject(text("https://archive.org/metadata/" + enc(id), null)) }.getOrNull() ?: return null
        val files = root.optJSONArray("files")
        var best: String? = null
        var len = ""
        var bestSize = -1L
        if (files != null) for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = str(f, "name") ?: continue
            val fmt = (str(f, "format") ?: "").lowercase(Locale.ROOT)
            if (!Regex(""".*\.(mp4|m4v|mkv|webm|ogv|mov|avi|mpeg|mpg)$""").matches(name.lowercase(Locale.ROOT))) continue
            if ("thumb" in fmt || "gif" in fmt) continue
            val size = str(f, "size")?.toLongOrNull() ?: 0L
            if (size > bestSize) {
                bestSize = size
                best = name
                len = str(f, "length")?.substringBefore('.').orEmpty()
            }
        }
        val v = best?.let { "https://archive.org/download/$id/" + URLEncoder.encode(it, "UTF-8").replace("+", "%20").replace("%2F", "/") to len } ?: IA_NONE
        iaVideoCache[id] = v
        return if (v === IA_NONE) null else v
    }

    private fun internetArchive(q: String): List<Hit> {
        val query = "title:(" + q.replace(Regex("[()\":]"), " ").trim() + ") AND mediatype:(movies)"
        val root = JSONObject(text("https://archive.org/advancedsearch.php?q=" + enc(query) +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=runtime&sort%5B%5D=downloads+desc&rows=$PER_SITE&output=json", null))
        val docs = root.optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        // Only uploads with a video file (the "movies" collections also hold audio and image sets), with its length:
        // the first few uploads' file lists, all at once (one after another they outlast the details screen's wait).
        val picked = ArrayList<JSONObject>()
        for (i in 0 until docs.length()) {
            val d = docs.optJSONObject(i) ?: continue
            val id = str(d, "identifier") ?: continue
            val title = str(d, "title") ?: continue
            if (!Regex("[A-Za-z0-9._-]+").matches(id) || IA_NOT_FULL.containsMatchIn(title)) continue
            picked += d
            if (picked.size >= 10) break
        }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(maxOf(1, picked.size), BgThreads.factory("webvideos-archive"))
        val futures = picked.map { d -> pool.submit<Pair<String, String>?> { iaVideo(str(d, "identifier")!!) } }
        val out = ArrayList<Hit>()
        picked.forEachIndexed { i, d ->
            val id = str(d, "identifier")!!
            val video = runCatching { futures[i].get(12, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull() ?: return@forEachIndexed
            val by = d.optJSONArray("creator")?.optString(0) ?: str(d, "creator")
            val rt = video.second.toLongOrNull()?.let { duration(it) } ?: str(d, "runtime")?.takeIf { Regex("""[\d:]+""").matches(it) }
            out += Hit("Internet Archive", "https://archive.org/details/$id", str(d, "title")!!, by, "https://archive.org/services/img/$id", rt)
        }
        pool.shutdownNow()
        return out
    }

    /** A PeerTube video page on any instance ("/videos/watch/<uuid>" or the short "/w/<id>"). */
    private val PEERTUBE_URL = Regex("""^https://[a-z0-9.-]+/(?:videos/watch|w)/[A-Za-z0-9-]{6,}$""")

    /** PeerTube, the federated video network, through SepiaSearch (Framasoft's index of the instances; no key). */
    private fun peertube(q: String): List<Hit> {
        val data = JSONObject(text("https://sepiasearch.org/api/v1/search/videos?search=" + enc(q) + "&count=$PER_SITE&nsfw=false", null))
            .optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until data.length()) {
            val v = data.optJSONObject(i) ?: continue
            val url = str(v, "url") ?: continue
            if (!PEERTUBE_URL.matches(url)) continue
            val d = v.optLong("duration", -1L)
            out += Hit("PeerTube", url, str(v, "name") ?: continue, v.optJSONObject("account")?.let { str(it, "displayName") },
                str(v, "thumbnailUrl"), if (d > 0) duration(d) else null)
        }
        return out
    }

    /** BitChute's own search API (the one its web app uses; no key). */
    private fun bitchute(q: String): List<Hit> {
        val body = JSONObject().put("offset", 0).put("limit", PER_SITE).put("query", q)
            .put("sensitivity_id", "normal").put("sort", "views").toString() // "new", "old" or "views" ("relevance" is refused)
        val vids = JSONObject(post("https://api.bitchute.com/api/beta/search/videos", body)).optJSONArray("videos") ?: return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until vids.length()) {
            val v = vids.optJSONObject(i) ?: continue
            val id = str(v, "video_id") ?: continue
            if (!Regex("[A-Za-z0-9_-]+").matches(id)) continue
            val dur = str(v, "duration")?.takeIf { Regex("""[\d:]+""").matches(it) }
            out += Hit("BitChute", "https://www.bitchute.com/video/$id/", str(v, "video_name") ?: continue,
                v.optJSONObject("channel")?.let { str(it, "channel_name") }, str(v, "thumbnail_url"), dur)
        }
        return out
    }

    private fun dailymotion(q: String): List<Hit> {
        val root = JSONObject(text("https://api.dailymotion.com/videos?search=" + enc(q) +
            "&fields=id,title,thumbnail_360_url,duration,owner.screenname&limit=$PER_SITE&family_filter=true", null))
        val list = root.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until list.length()) {
            val v = list.optJSONObject(i) ?: continue
            val id = str(v, "id") ?: continue
            if (!Regex("[A-Za-z0-9]+").matches(id)) continue
            val d = v.optLong("duration", -1L)
            out += Hit("Dailymotion", "https://www.dailymotion.com/video/$id", str(v, "title") ?: continue,
                str(v, "owner.screenname"), str(v, "thumbnail_360_url"), if (d > 0) duration(d) else null)
        }
        return out
    }

    private fun odysee(q: String): List<Hit> {
        val list = JSONArray(text("https://lighthouse.odysee.tv/search?s=" + enc(q) + "&size=$PER_SITE" +
            "&from=0&mediaType=video&nsfw=false&resolve=true", null))
        val out = ArrayList<Hit>()
        for (i in 0 until list.length()) {
            val v = list.optJSONObject(i) ?: continue
            val name = str(v, "name") ?: continue
            val claim = str(v, "claimId") ?: continue
            if (!Regex("[0-9a-f]+").matches(claim)) continue
            if (v.optDouble("fee", 0.0) > 0.0) continue // paid content
            val d = v.optLong("duration", -1L)
            out += Hit("Odysee", "https://odysee.com/" + URLEncoder.encode(name, "UTF-8") + ":" + claim, str(v, "title") ?: name,
                str(v, "channel")?.removePrefix("@"), str(v, "thumbnail_url"), if (d > 0) duration(d) else null)
        }
        return out
    }

    /** Bilibili's API wants the cookie its home page sets; kept here, not in the app-wide cookie handler. */
    private val cookies = CookieManager()
    @Volatile private var biliCookie = false
    private val BVID = Regex("BV[0-9A-Za-z]+")

    private fun bilibili(q: String): List<Hit> {
        if (!biliCookie) {
            text("https://www.bilibili.com/", null)
            biliCookie = true
        }
        val root = JSONObject(text("https://api.bilibili.com/x/web-interface/search/type?search_type=video&page=1&keyword=" + enc(q),
            "https://search.bilibili.com/"))
        val list = root.optJSONObject("data")?.optJSONArray("result") ?: return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until list.length()) {
            val v = list.optJSONObject(i) ?: continue
            val bvid = str(v, "bvid") ?: continue
            if (!BVID.matches(bvid)) continue
            var pic = str(v, "pic")
            if (pic != null && pic.startsWith("//")) pic = "https:$pic"
            val title = FreeSites.unescape(FreeSites.stripTags(str(v, "title").orEmpty()))
            out += Hit("Bilibili", "https://www.bilibili.com/video/$bvid", title, str(v, "author"), pic, str(v, "duration"))
            if (out.size >= PER_SITE) break
        }
        return out
    }

    private val MAILRU_ITEM = Regex(
        """(?s)<a\s+class="sp-video__video-list__preview[^"]*"[^>]*href="(/[a-z]+/[A-Za-z0-9_.-]+/video/[A-Za-z0-9_/]+\.html)"[^>]*""" +
            """style="background-image: url\('([^']+)'\);">(.*?)</a>(.*?)class="sp-video__video-list__name__text"[^>]*>([^<]*)<""")
    private val MAILRU_DUR = Regex("""class="sp-video__video-list__duration">([^<]+)<""")
    private val MAILRU_USER = Regex("""class="sp-video__video-list__user[^"]*"[^>]*>([^<]+)<""")

    private fun mailru(q: String): List<Hit> {
        val html = text("https://my.mail.ru/video/search?q=" + enc(q), null)
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        for (m in MAILRU_ITEM.scan(html)) {
            if (out.size >= PER_SITE) break
            val path = m.groupValues[1]
            if (!seen.add(path)) continue
            var thumb = FreeSites.unescape(m.groupValues[2])
            if (thumb.startsWith("//")) thumb = "https:$thumb"
            val d = MAILRU_DUR.find(m.groupValues[3])?.groupValues?.get(1)?.trim()
            val end = minOf(html.length, m.range.last + 1 + 600)
            val user = MAILRU_USER.find(html.substring(m.range.last + 1, end))?.groupValues?.get(1)?.let { FreeSites.unescape(it).trim() }
            out += Hit("Mail.ru", "https://my.mail.ru$path", FreeSites.unescape(m.groupValues[5]).trim(), user, thumb, d)
        }
        return out
    }

    private val OKRU_PROPS = Regex("""<video-search-result data-props="([^"]+)"""")
    private val OKRU_ID = Regex("""\d+""")
    private val LINE_BREAKS = Regex("""\s*[\r\n]+\s*""")

    /**
     * OK.ru: its anonymous global search (the page's own "/dk?st.cmd=anonymGlobalSearch") embeds the results as JSON
     * in a `video-search-result` element's (HTML-escaped) data-props: name, movie id, thumbnail and duration (ms).
     */
    private fun okru(q: String): List<Hit> {
        // OK.ru's video search page (/video/search/<q>) carries the JSON for a desktop browser; the old
        // anonymGlobalSearch link now redirects to the general /search page, which has no video results (Dec 2026).
        // Fetched by hand with the same desktop identity and cookies across redirects.
        val html = desktopGet("https://ok.ru/video/search/" + enc(q).replace("+", "%20"))
        val m = OKRU_PROPS.find(html) ?: return emptyList()
        val props = JSONObject(FreeSites.unescape(m.groupValues[1]))
        val list = props.optJSONObject("videos")?.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        for (i in 0 until list.length()) {
            val v = list.optJSONObject(i) ?: continue
            val movie = v.optJSONObject("movie") ?: continue
            val id = str(movie, "id") ?: continue
            if (!OKRU_ID.matches(id) || movie.optBoolean("blocked", false) || !seen.add(id)) continue
            val rawTitle = str(movie, "title") ?: str(v, "name")
            val title = rawTitle?.let { FreeSites.unescape(it).replace(LINE_BREAKS, " · ").trim() } ?: "OK.ru"
            val thumb = movie.optJSONObject("thumbnail")
            val img = if (thumb == null) str(v, "imageUrl") else (str(thumb, "big") ?: str(thumb, "small"))
            val ms = movie.optLong("duration", 0L)
            out += Hit("OK.ru", "https://ok.ru/video/$id", title, null, img, if (ms > 0) duration(ms / 1000) else null)
            if (out.size >= PER_SITE) break
        }
        return out
    }

    private val OKRU_OPTS = Regex("""data-options="([^"]+)"""", RegexOption.IGNORE_CASE)

    private fun okruQualityRank(q: String?): Int = when (q?.lowercase(Locale.ROOT)) {
        "ultra", "4k", "2160p" -> 6
        "full", "1080p" -> 5
        "hd", "720p" -> 4
        "sd", "480p" -> 3
        "low", "360p" -> 2
        "lowest", "mobile", "240p" -> 1
        else -> 0
    }

    /**
     * OK.ru's own player data (`/videoembed/<id>`'s data-options): `flashvars.metadata` is a JSON string (older
     * player) or a JSON object (current one); its hlsManifestUrl, else the best `videos[]` URL. Null when missing.
     */
    fun okruStream(pageUrl: String): String? {
        val embed = pageUrl.replace("/video/", "/videoembed/")
        val html = text(embed, "https://ok.ru/")
        val m = OKRU_OPTS.find(html) ?: return null
        val outer = JSONObject(FreeSites.unescape(m.groupValues[1]))
        val fv = outer.optJSONObject("flashvars") ?: return null
        val meta: JSONObject = when (val raw = fv.opt("metadata")) {
            is JSONObject -> raw
            is String -> if (raw.isBlank()) return null else JSONObject(raw)
            else -> return null
        }
        val hls = str(meta, "hlsManifestUrl") ?: str(meta, "hlsMasterPlaylistUrl")
        if (hls != null) return hls
        val vids = meta.optJSONArray("videos") ?: return null
        var best: String? = null
        var bestRank = -1
        for (i in 0 until vids.length()) {
            val v = vids.optJSONObject(i) ?: continue
            val u = str(v, "url") ?: continue
            val r = okruQualityRank(str(v, "name"))
            if (r >= bestRank) { bestRank = r; best = u }
        }
        return best
    }

    // =============================================================================================================
    // playback
    // =============================================================================================================

    private val ODYSEE_PAGE = Regex("""^https://odysee\.com/([^/:#?]+):([0-9a-f]+)""")

    /**
     * A video page -> direct stream(s): Odysee through its own API, everything else through the bundled yt-dlp
     * (`-J`): a single format with audio when there is one (<= 1080p), otherwise the best video <= 1080p plus the
     * best audio as a separate track. The format's own request headers go with it. Bilibili's CDN answers only
     * bounded ranges, so both of its tracks are served through [FreeSites.Proxy].
     */
    /** Odysee's CDN kept turning the stream away: reported as is (yt-dlp would get the same answer). */
    class OdyseeRefused(message: String) : IOException(message)

    /**
     * Odysee's CDN turns requests away for a while now and then (429 "Try again later", 401 "this content cannot
     * be accessed at the moment"), which the player only reports as a failure. Asks for the first bytes, waiting
     * and asking again up to three times; still refused, it says so in words.
     */
    private fun awaitOdyseeStream(stream: String) {
        var status = 0
        for (attempt in 0 until 4) {
            if (attempt > 0) Thread.sleep(1500L * attempt * attempt) // 1.5 s, 6 s, 13.5 s
            status = try {
                val c = URL(stream).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 10_000
                    c.readTimeout = 15_000
                    c.setRequestProperty("User-Agent", UA)
                    c.setRequestProperty("Referer", "https://odysee.com/")
                    c.setRequestProperty("Range", "bytes=0-1023")
                    c.responseCode
                } finally {
                    c.disconnect()
                }
            } catch (_: IOException) {
                -1
            }
            if (status != 429 && status != 401 && status != 503 && status != -1) return
        }
        throw OdyseeRefused("Odysee's servers are refusing this video right now (HTTP " +
            (if (status < 0) "timeout" else status.toString()) + "). Try again in a minute.")
    }

    fun resolve(ctx: Context, pageUrl: String): Resolved {
        if (pageUrl.startsWith("https://archive.org/details/")) {
            // The Internet Archive: its own file list names the video (yt-dlp finds nothing on some pages).
            val id = pageUrl.removePrefix("https://archive.org/details/").substringBefore('/').substringBefore('?')
            val v = iaVideo(id) ?: throw IOException("This Internet Archive upload has no video file.")
            return Resolved(v.first, StreamExtras(userAgent = UA), null)
        }
        if (pageUrl.startsWith("https://ok.ru/video/")) {
            // OK.ru: the app's own extractor (yt-dlp's breaks whenever OK.ru changes its player).
            runCatching { okruStream(pageUrl) }.getOrNull()?.let { u ->
                return Resolved(u, StreamExtras(userAgent = UA, referrer = "https://ok.ru/"), null)
            }
        }
        ODYSEE_PAGE.find(pageUrl)?.let { m ->
            // Odysee's API names the file directly (yt-dlp misses some uploads).
            runCatching {
                val name = URLDecoder.decode(m.groupValues[1], "UTF-8")
                val body = JSONObject().put("jsonrpc", "2.0").put("method", "get")
                    .put("params", JSONObject().put("uri", "lbry://$name#${m.groupValues[2]}").put("save_file", false)).toString()
                val res = JSONObject(post("https://api.na-backend.odysee.com/api/v1/proxy?m=get", body)).optJSONObject("result")
                val stream = res?.let { str(it, "streaming_url") }
                if (stream != null && stream.startsWith("https://")) {
                    awaitOdyseeStream(stream)
                    return Resolved(stream, StreamExtras(userAgent = UA, referrer = "https://odysee.com/"), str(res, "title"))
                }
            }.exceptionOrNull()?.let { if (it is OdyseeRefused) throw it }
            // else fall back to yt-dlp
        }
        val info = JSONObject(YtDlp.dumpJson(ctx, pageUrl))
        val formats = info.optJSONArray("formats")
        var best: JSONObject? = null
        var bestVideo: JSONObject? = null
        var bestAudio: JSONObject? = null
        var bestH = -1
        var bestVH = -1
        var bestAbr = -1.0
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                if (str(f, "url") == null) continue
                val proto = f.optString("protocol")
                if (!(proto.startsWith("http") || proto.startsWith("m3u8"))) continue
                val vc = str(f, "vcodec")
                val ac = str(f, "acodec")
                val v = vc != null && vc != "none"
                val a = ac != null && ac != "none"
                val h = f.optInt("height", 0)
                if (v && a && h <= 1080 && h >= bestH) { best = f; bestH = h }
                if (v && !a && h <= 1080 && h >= bestVH) { bestVideo = f; bestVH = h }
                if (a && !v) {
                    val r = f.optDouble("abr", 0.0).let { if (it.isNaN()) 0.0 else it }
                    if (r >= bestAbr) { bestAudio = f; bestAbr = r }
                }
            }
        }
        val bv = bestVideo
        val ba = bestAudio
        val b = best
        val url: String
        var audio: String? = null
        val headersFrom: JSONObject
        when {
            b != null && (bv == null || bestH >= bestVH || ba == null) -> { url = str(b, "url")!!; headersFrom = b }
            bv != null && ba != null -> { url = str(bv, "url")!!; audio = str(ba, "url"); headersFrom = bv }
            str(info, "url") != null -> { url = str(info, "url")!!; headersFrom = info }
            else -> throw IOException("yt-dlp found no playable stream on ${FreeSites.host(pageUrl)}.")
        }
        var userAgent: String? = null
        var referrer: String? = null
        val extra = ArrayList<String>()
        headersFrom.optJSONObject("http_headers")?.let { hdr ->
            val keys = hdr.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = hdr.optString(k)
                if (v.contains('\r') || v.contains('\n')) continue
                when {
                    k.equals("user-agent", true) -> userAgent = v
                    k.equals("referer", true) -> referrer = v
                    !k.lowercase(Locale.ROOT).startsWith("sec-") && !k.equals("accept-language", true) -> extra += "$k: $v"
                }
            }
        }
        val ua = userAgent ?: UA
        val title = str(info, "title")
        if (pageUrl.contains("bilibili.com/")) {
            // Players ask for "bytes=0-" and Bilibili's CDN answers 403: fetch both tracks piece by piece instead.
            val h = linkedMapOf("User-Agent" to ua, "Referer" to (referrer ?: "https://www.bilibili.com/"))
            val files = ArrayList<Pair<String, FreeSites.Chunked>>()
            files += (title ?: "bilibili") to FreeSites.RemoteFile.open(url, h)
            audio?.let { files += "audio" to FreeSites.RemoteFile.open(it, h) }
            val local = FreeSites.Proxy.serve(files)
            return Resolved(local[0], StreamExtras(audioUrls = local.drop(1)), title)
        }
        return Resolved(url, StreamExtras(userAgent = ua, referrer = referrer, audioUrls = listOfNotNull(audio), headers = extra), title)
    }

    // =============================================================================================================
    // Details-screen sources
    // =============================================================================================================

    /** True for a video page of one of the [SOURCE_SITES] (played through [resolve]). */
    fun isSiteUrl(url: String?): Boolean = url != null && (url.startsWith("https://www.dailymotion.com/video/") ||
        url.startsWith("https://odysee.com/") || url.startsWith("https://www.bilibili.com/video/") || url.startsWith("https://my.mail.ru/") ||
        url.startsWith("https://ok.ru/video/") || url.startsWith("https://archive.org/details/") ||
        url.startsWith("https://www.bitchute.com/video/") || PEERTUBE_URL.matches(url))

    fun siteOf(url: String): String = when {
        url.contains("dailymotion.com") -> "Dailymotion"
        url.contains("odysee.com") -> "Odysee"
        url.contains("archive.org") -> "Internet Archive"
        url.contains("bitchute.com") -> "BitChute"
        PEERTUBE_URL.matches(url) -> "PeerTube"
        url.contains("bilibili.com") -> "Bilibili"
        url.contains("mail.ru") -> "Mail.ru"
        url.contains("ok.ru") -> "OK.ru"
        url.contains("youtube.com") || url.contains("youtu.be") -> "YouTube"
        else -> "Web"
    }

    private val GENERIC_EPISODE = Regex("""(episode|part|chapter|bölüm)\s*\d+""")

    /**
     * Search text for a film ("Title") or an episode ("Series Episode title"; null for generic "Episode 3" names,
     * which match too loosely on these sites).
     */
    fun queryFor(title: String?, episodeTitle: String?, isEpisode: Boolean): String? {
        val t = title.orEmpty().trim()
        if (t.isEmpty()) return null
        if (!isEpisode) return t
        val et = episodeTitle.orEmpty().trim()
        if (et.isEmpty() || GENERIC_EPISODE.matches(et.lowercase(Locale.ROOT))) return null
        return "$t $et"
    }

    /**
     * Shortest upload worth listing as a source: about 60% of the runtime (trailers and clips share the name), or
     * 40 minutes for a film / 5 for an episode when the runtime is unknown.
     */
    fun minSecondsFor(runtime: String?, isEpisode: Boolean): Long {
        val rt = seconds(runtime)
        if (rt > 0) return (rt * 0.6).toLong()
        // A film of unknown length: short films and fan productions run 10 to 25 minutes (Axanar's films), so not the
        // 40 minutes a feature would need; the title match and ABOUT_THE_FILM keep clips and reviews out.
        return if (isEpisode) 5 * 60L else 15 * 60L
    }

    private val CLOCK = Regex("""^(?:(\d+):)?(\d+):(\d{1,2})$""")
    private val HOURS = Regex("""(\d+)\s*h""")
    private val MINUTES = Regex("""(\d+)\s*m""")

    /** "1h 30min", "148 min", "7:33", "1:02:03" -> seconds (0 when unknown). */
    fun seconds(d: String?): Long {
        if (d == null) return 0
        val t = d.trim().lowercase(Locale.ROOT)
        CLOCK.matchEntire(t)?.let { c ->
            val h = c.groupValues[1].toLongOrNull() ?: 0L
            return h * 3600 + (c.groupValues[2].toLongOrNull() ?: 0L) * 60 + (c.groupValues[3].toLongOrNull() ?: 0L)
        }
        var total = 0L
        HOURS.find(t)?.let { total += (it.groupValues[1].toLongOrNull() ?: 0L) * 3600 }
        MINUTES.find(t)?.let { total += (it.groupValues[1].toLongOrNull() ?: 0L) * 60 }
        return total
    }

    /** "1:02:03" / "7:33" for a length in seconds. */
    fun duration(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /**
     * A details screen's video-site sources: [title] (film) or "title episodeTitle" (episode); an episode matches
     * anywhere in the upload's title, a film must lead it (and a named year must be the film's +-1); uploads shorter
     * than [minSecondsFor] are dropped.
     */
    fun sourcesFor(title: String?, year: Int, runtime: String?, episodeTitle: String?, isEpisode: Boolean): List<Hit> {
        val q = queryFor(title, episodeTitle, isEpisode) ?: return emptyList()
        return sourcesFor(q, minSecondsFor(runtime, isEpisode), !isEpisode, if (isEpisode) 0 else year)
    }

    private val YEAR = Regex("""\b(19\d{2}|20\d{2})\b""")

    /** A film's upload: its title starts with the film's name (after leading numbering such as "1."), and a year named in it is the film's (+-1). */
    fun filmTitleMatches(film: String, year: Int, title: String): Boolean {
        val want = words(film)
        if (want.isEmpty()) return false
        val whole = words(title)
        // The film's name leads the whole title or a part of it ("Axanar — Prelude to Axanar": after the producer's /
        // series' name), with or without leading numbering ("1. Title"); a name that is itself a number stays whole
        // ("765874 - Unification (4K)" for "765874: Unification").
        val candidates = listOf(title) + title.split(Regex("""\s+[—–-]\s+|:\s+"""))
        var hay: String? = null
        loop@ for (part in candidates) {
            val p = words(part)
            for (c in listOf(p, p.replace(Regex("""^(\d+ )+"""), ""))) {
                if (c == want || c.startsWith("$want ")) {
                    val at = whole.indexOf(want)
                    hay = if (at >= 0) whole.substring(at) else c
                    break@loop
                }
            }
        }
        if (hay == null) return false
        if (year > 0) {
            val y = YEAR.find(hay.substring(want.length))?.groupValues?.get(1)?.toIntOrNull()
            if (y != null && kotlin.math.abs(y - year) > 1) return false
        }
        return true
    }

    /** Words of a video about a film (commentary, reviews, trailers) rather than of the film itself. */
    private val ABOUT_THE_FILM = Regex("""\b(scam|review|reviews|reaction|reacts|react|explained|analysis|breakdown|trailer|teaser|recap|summary|commentary|podcast|interview|behind the scenes|making of|lawsuit|watch party|watchalong|watch along|livestream|live stream""" +
        // Not a screen version at all: the book read aloud, a radio play, a game, a lecture, the music.
        """|audiobook|audiobooks|audio book|audiolibro|audiolivro|horbuch|livre audio|audio drama|radio drama|radio play|horspiel|gameplay|lets play|let s play|walkthrough|playthrough|lecture|explicado|explicada|explicacion|resumen|resumo|riassunto|karaoke|soundtrack|full album)\b""")

    /** Hits on [SOURCE_SITES] for [query], a few per site, dropping uploads shorter than [minSeconds]. */
    private val SHARED = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val ANY_YEAR = Regex("""\b(19\d{2}|20\d{2})\b""")

    /**
     * Whether other films or series carry the film's exact name (Macbeth: 1948, 1971, 2010, 2015…), by Cinemeta's
     * search; cached. Then an upload has to name the year to count as this one.
     */
    fun titleShared(film: String, year: Int): Boolean {
        val want = words(film)
        if (want.isEmpty() || year <= 0) return false
        return SHARED.getOrPut("$want|$year") {
            var found = false
            for (type in listOf("movie", "series")) {
                if (found) break
                val metas = runCatching { JSONObject(text("https://v3-cinemeta.strem.io/catalog/$type/top/search=" + enc(film) + ".json", null)).optJSONArray("metas") }.getOrNull() ?: continue
                for (i in 0 until metas.length()) {
                    val m = metas.optJSONObject(i) ?: continue
                    val y = m.optString("releaseInfo").take(4).toIntOrNull() ?: continue
                    if (words(m.optString("name")) == want && kotlin.math.abs(y - year) > 1) { found = true; break }
                }
            }
            found
        }
    }

    fun sourcesFor(query: String, minSeconds: Long, film: Boolean, year: Int): List<Hit> {
        if (query.isBlank()) return emptyList()
        val out = ArrayList<Hit>()
        // A name other films share: only uploads that name the year are this film.
        val shared = film && year > 0 && titleShared(query, year)
        for ((_, hits) in searchAll(query, SOURCE_SITES)) {
            var n = 0
            val seen = HashSet<String>()
            for (h in hits) {
                if (!relevant(query, h.title)) continue
                if (film && !filmTitleMatches(query, year, h.title)) continue
                if (shared && !ANY_YEAR.containsMatchIn(h.title)) continue // filmTitleMatches checked that it's the right one
                // "Star Trek AXANAR is a SCAM", a "watch party" stream: a video about it, not the film / episode itself.
                if (ABOUT_THE_FILM.containsMatchIn(words(h.title)) && !ABOUT_THE_FILM.containsMatchIn(words(query))) continue
                // The Internet Archive mostly has no running time: its uploads count without one.
                if (minSeconds > 0 && seconds(h.duration) < minSeconds && !(h.duration == null && h.site == "Internet Archive")) continue
                if (!seen.add(words(h.title) + "|" + h.duration)) continue
                out += h
                if (++n >= PER_SITE_SOURCES) break
            }
        }
        return out
    }

    // ---- local-language titles ("Küçük Ev - (2. Bölüm)" is Little House on the Prairie S1E2 in Turkish) --------

    /** How an episode is written per language: (code, the word in searches, a regex of its folded forms). */
    private val EPISODE_WORDS = listOf(
        Triple("tr", "Bölüm", "bolum"), Triple("de", "Folge", "folge"), Triple("es", "Capítulo", "capitulo|episodio"),
        Triple("fr", "Épisode", "episode"), Triple("it", "Episodio", "episodio|puntata"), Triple("pt", "Episódio", "episodio"),
        Triple("ru", "серия", "серия|серии"), Triple("pl", "Odcinek", "odcinek"), Triple("nl", "Aflevering", "aflevering")
    )

    /** What a language calls itself, so the details screen's language filter files these uploads under it. */
    val NATIVE_NAME = mapOf("tr" to "Türkçe", "de" to "Deutsch", "es" to "Español", "fr" to "Français", "it" to "Italiano",
        "pt" to "Português", "ru" to "Русский", "pl" to "Polski", "nl" to "Nederlands")

    private val MARKS = Regex("""\p{M}""")

    /** Lower-cased, accents and Turkish dotless / dotted i folded: "KÜÇÜK EV (5 Bölüm)" -> "kucuk ev (5 bolum)". */
    fun fold(s: String?): String {
        if (s == null) return ""
        val t = s.replace('İ', 'i').replace('I', 'i').replace('ı', 'i').lowercase(Locale.ROOT)
        return Normalizer.normalize(t, Normalizer.Form.NFD).replace(MARKS, "")
    }

    /** "Küçük Ev 2. Bölüm" -> "Kucuk Ev 2. Bolum" (case kept). */
    fun asciiFold(s: String): String =
        Normalizer.normalize(s.replace('ı', 'i').replace('İ', 'I'), Normalizer.Form.NFD).replace(MARKS, "")

    private val SEASON_RE = Regex("""(?<!\d)(\d{1,2})\s*\.?\s*(?:sezon|season|staffel|temporada|saison|stagione|сезон)""" +
        """|(?:sezon|season|staffel|temporada|saison|stagione|сезон)\s*(\d{1,2})(?!\d)""")
    private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val NON_WORD_DOT = Regex("""[^\p{L}\p{N}.]+""")

    /**
     * Uploads of a title under its name in another language: a film by that name (and year), or an episode written
     * the local way ("2. Bölüm", "Folge 2", "серия 2": the episode, or its number counted across seasons). OK.ru's
     * search is accent-sensitive, so the name is searched as written and without accents. Blocking.
     */
    fun localizedSourcesFor(localTitle: String?, lang: String, year: Int, film: Boolean, season: Int, episode: Int,
                            absoluteEpisode: Int, minSeconds: Long): List<Hit> {
        if (localTitle.isNullOrBlank()) return emptyList()
        val ew = EPISODE_WORDS.firstOrNull { it.first == lang }
        if (!film && ew == null) return emptyList()
        val queries = LinkedHashSet<String>()
        val absDiffers = absoluteEpisode > 0 && absoluteEpisode != episode
        if (film || ew == null) {
            queries += localTitle
        } else {
            queries += "$localTitle $episode. ${ew.second}"
            if (absDiffers) queries += "$localTitle $absoluteEpisode. ${ew.second}"
        }
        for (q in queries.toList()) queries += asciiFold(q)
        val wantTitle = fold(localTitle).replace(NON_WORD, " ").trim()
        val nums = if (absDiffers) "$episode|$absoluteEpisode" else "$episode"
        val epRe = if (film || ew == null) null else Regex("""(?<![\d.])0*($nums)\s*\.?\s*-?\s*(?:${ew.third})\b""" +
            """|\b(?:${ew.third})\s*[:#.-]?\s*0*($nums)(?!\d)""")
        val pool = Executors.newFixedThreadPool(6, BgThreads.factory("webvideos-local"))
        val out = ArrayList<Hit>()
        try {
            val fs = ArrayList<Future<List<Hit>>>()
            for (q in queries) for (site in SOURCE_SITES) fs += pool.submit<List<Hit>> { search(site, q) }
            val seen = HashSet<String>()
            for (f in fs) {
                val hits = runCatching { f.get(30, TimeUnit.SECONDS) }.getOrNull() ?: continue
                for (h in hits) {
                    if (!seen.add(h.url)) continue
                    val ft = fold(h.title).replace(NON_WORD_DOT, " ")
                    if (!namesTitle(ft, wantTitle)) continue
                    if (minSeconds > 0 && seconds(h.duration) < minSeconds) continue
                    if (epRe == null) {
                        if (!filmTitleMatches(wantTitle, year, ft)) continue
                    } else {
                        val em = epRe.find(ft) ?: continue
                        val sm = SEASON_RE.find(ft)
                        if (sm != null) {
                            val sn = (sm.groups[1]?.value ?: sm.groups[2]?.value)?.toIntOrNull()
                            if (sn != null && sn != season) continue
                        } else if (season > 1 && (em.groups[1]?.value ?: em.groups[2]?.value)?.toIntOrNull() != absoluteEpisode) {
                            continue // "1. Bölüm" alone is the first season's (or another show's), not S5 E1
                        }
                    }
                    out += h
                }
            }
        } finally {
            pool.shutdownNow()
        }
        return out
    }

    /**
     * [folded] names [want] in whole words; a longer name may also run on into an ending ("Kurtlar Vadisinin").
     * Short ones may not: "GOT" (Game of Thrones) took "GOT7's Real Thai".
     */
    fun namesTitle(folded: String, want: String): Boolean =
        " $folded ".contains(" $want ") || (want.length >= 6 && folded.startsWith(want))

    /** Every word of the query appears as a whole word of the title (case, accents and apostrophes ignored). */
    fun relevant(query: String, title: String): Boolean {
        val hay = " " + words(title) + " "
        return words(query).split(" ").filter { it.isNotEmpty() && it != "the" && it != "a" && it != "of" }
            .all { hay.contains(" $it ") }
    }

    private fun words(s: String): String {
        val n = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "")
            .replace("'", "").replace("’", "").replace("&", " and ")
        return n.replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
    }

    // =============================================================================================================
    // Theater (full stage plays, musicals, opera & ballet)
    // =============================================================================================================

    /** Theater chips: label -> search text. */
    val THEATER_TOPICS = listOf(
        "Stage plays" to "full stage play performance",
        "Shakespeare" to "shakespeare full play performance",
        "Musicals" to "full musical stage recording",
        "Opera" to "full opera performance",
        "Ballet" to "full ballet performance",
        "Comedy" to "full comedy play stage",
        "Türk tiyatrosu" to "tiyatro oyunu tamamı",
        "Devlet Tiyatroları" to "devlet tiyatrosu oyunu",
        "Şehir Tiyatroları" to "ibb şehir tiyatroları oyun",
        "Kids' theater" to "children's theatre full play"
    )
    val THEATER_SITES = listOf("YouTube", "Dailymotion", "Odysee", "OK.ru")
    private const val THEATER_MIN_SECONDS = 30 * 60L
    private val performanceCache = java.util.concurrent.ConcurrentHashMap<String, List<Hit>>()

    /** A word that says an upload is a stage performance (and not a vlog, kids' channel or audiobook). */
    private val STAGE_WORD = Regex("(?iu)\\b(play|plays|theatre|theater|stage|staged|opera|operas|ballet|musical|shakespeare|performance|" +
        "tiyatro|tiyatrosu|tiyatroları|oyun|oyunu|sahne|sahnesi|perde|orta ?oyunu|ortaoyuncular|operet|bale|müzikal|" +
        "teatro|théâtre|spektakl|спектакль|театр)\\b")
    private val NOT_STAGE = Regex("(?iu)\\b(audiobook|audio book|sesli kitap|radio play|radyo tiyatrosu|trailer|fragman|reaction|tepki|kids|for kids|" +
        "çocuk şarkı|asmr|gameplay|walkthrough|review|inceleme)\\b")

    fun looksLikeStageUpload(title: String?): Boolean = title != null && STAGE_WORD.containsMatchIn(title) && !NOT_STAGE.containsMatchIn(title)

    /**
     * Long uploads (>= 30 min) on the theater sites for [query], interleaved site by site (cached). Audiobooks, radio
     * plays, trailers, reactions, kids' and review uploads are always dropped; for the user's own words ([userQuery])
     * the title must also have every query word and a stage word (a topic chip's search is already about plays).
     */
    fun performances(query: String, userQuery: Boolean = false): List<Hit> {
        val key = (if (userQuery) "q:" else "t:") + query
        performanceCache[key]?.let { return it }
        val by = searchAll(query, THEATER_SITES).values.map { list ->
            list.filter { h ->
                seconds(h.duration) >= THEATER_MIN_SECONDS && !NOT_STAGE.containsMatchIn(h.title) &&
                    (!userQuery || (relevant(query, h.title) && looksLikeStageUpload(h.title)))
            }
        }
        val out = ArrayList<Hit>()
        var i = 0
        while (true) {
            var any = false
            for (l in by) if (i < l.size) { out += l[i]; any = true }
            if (!any) break
            i++
        }
        if (out.isNotEmpty()) performanceCache[key] = out
        return out
    }

    // -------------------------------------------------------------------------------------------------------------
    // Filmed stage productions on IMDb / Cinemeta (NT Live, MET Opera, Royal Ballet…)
    // -------------------------------------------------------------------------------------------------------------

    /** A brand of filmed stage productions: label, the Cinemeta searches that list them, title markers ("^" = starts with). */
    class Brand(val label: String, val queries: List<String>, val markers: List<String>)

    val BRANDS = listOf(
        Brand("National Theatre Live", listOf("National Theatre Live", "NT Live"), listOf("^National Theatre Live", "^NT Live")),
        Brand("Met Opera", listOf("MET Opera", "Metropolitan Opera"), listOf("^MET Opera", "^The Metropolitan Opera", "^Metropolitan Opera")),
        Brand("Royal Opera & Ballet", listOf("Royal Opera House", "Royal Ballet", "Royal Ballet and Opera"), listOf("^Royal Opera House", "^Royal Ballet")),
        Brand("Bolshoi Ballet", listOf("Bolshoi Ballet"), listOf("^Bolshoi Ballet")),
        Brand("Paris Opera", listOf("Opera de Paris", "Paris Opera Ballet"), listOf("^Opera de Paris", "^Opéra de Paris", "^Paris Opera")),
        Brand("Glyndebourne", listOf("Glyndebourne"), listOf("^Glyndebourne:")),
        Brand("English National Ballet & Opera", listOf("English National Ballet", "English National Opera"),
            listOf("^English National Opera", "from English National Ballet")),
        Brand("Shakespeare on stage", listOf("Stratford Festival", "Shakespeare's Globe", "Globe on Screen", "RSC Live", "Royal Shakespeare Company"),
            listOf("^Stratford Festival:", "^Shakespeare's Globe", "^Globe on Screen", "^RSC Live", "^Royal Shakespeare Company")),
        Brand("Matthew Bourne", listOf("Matthew Bourne"), listOf("^Matthew Bourne's")),
        Brand("Great Performances & Lincoln Center", listOf("Great Performances", "Live from Lincoln Center"),
            listOf("^Great Performances", "Live from Lincoln Center"))
    )
    /** [stageCatalog] value for every brand together. */
    const val ALL_BRANDS = -1

    private val MARK = Regex("""\p{M}""")
    private val SPACES = Regex("""\s+""")

    private fun stageNorm(s: String?): String {
        var t = s.orEmpty().lowercase(Locale.ROOT)
        // NFD leaves ASCII as it is, and most titles are: skip the costly ICU calls for them.
        if (t.any { it.code > 127 }) t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(MARK, "").replace("’", "'")
        return t.replace(SPACES, " ").trim()
    }

    /** Each brand's markers, normalised once: [brandOf] runs for every catalog row. First = must start the title. */
    private val BRAND_KEYS: List<List<Pair<Boolean, String>>> by lazy {
        BRANDS.map { brand -> brand.markers.map { m -> m.startsWith("^") to stageNorm(m.removePrefix("^")) } }
    }

    /** The brand a catalog title belongs to, or -1. */
    fun brandOf(title: String?): Int {
        val t = stageNorm(title)
        for ((b, keys) in BRAND_KEYS.withIndex()) {
            for ((start, k) in keys) {
                if (if (start) t.startsWith(k) else t.contains(k)) return b
            }
        }
        return -1
    }

    /** True for a filmed stage production (it's Theater, not a Documentary / Movie / Series). */
    fun isStageProduction(title: String?): Boolean = brandOf(title) >= 0

    /**
     * Well-known plays, for recognising films of them ("The Tragedy of Macbeth"); titles that are also everyday
     * words (Ghosts, Fences, Our Town) are left out, they would catch unrelated films.
     */
    val PLAYS = listOf(
        // Shakespeare
        "Hamlet", "Macbeth", "Othello", "King Lear", "Romeo and Juliet", "Julius Caesar", "The Tempest", "Richard III",
        "Richard II", "Henry V", "Henry IV", "Henry VIII", "Much Ado About Nothing", "A Midsummer Night's Dream",
        "Twelfth Night", "As You Like It", "The Merchant of Venice", "The Taming of the Shrew", "Coriolanus",
        "Antony and Cleopatra", "Titus Andronicus", "Titus", "Measure for Measure", "The Merry Wives of Windsor",
        "The Winter's Tale", "Cymbeline", "Love's Labour's Lost", "The Two Gentlemen of Verona", "Timon of Athens",
        "Troilus and Cressida", "All's Well That Ends Well", "The Comedy of Errors", "Pericles", "Chimes at Midnight",
        // Chekhov, Ibsen, Strindberg
        "Uncle Vanya", "Vanya on 42nd Street", "The Seagull", "Three Sisters", "The Cherry Orchard", "A Doll's House",
        "Hedda Gabler", "An Enemy of the People", "Peer Gynt", "The Wild Duck", "Miss Julie",
        // English / Irish
        "The Importance of Being Earnest", "An Ideal Husband", "Lady Windermere's Fan", "Pygmalion", "Major Barbara",
        "Saint Joan", "Doctor Faustus", "The Duchess of Malfi", "Waiting for Godot", "Look Back in Anger",
        "The Birthday Party", "Betrayal", "Equus", "Amadeus", "Art", "The History Boys", "The Lehman Trilogy",
        // American
        "Death of a Salesman", "The Crucible", "All My Sons", "A View from the Bridge", "A Streetcar Named Desire",
        "Cat on a Hot Tin Roof", "The Glass Menagerie", "Suddenly, Last Summer", "Long Day's Journey into Night",
        "Who's Afraid of Virginia Woolf?", "A Raisin in the Sun", "Ma Rainey's Black Bottom", "The Piano Lesson",
        "Glengarry Glen Ross", "Angels in America", "Doubt", "August: Osage County", "The Normal Heart", "Proof",
        // classical & European
        "Oedipus Rex", "Antigone", "Medea", "Electra", "The Oresteia", "Lysistrata", "Cyrano de Bergerac", "Tartuffe",
        "The Misanthrope", "The Miser", "Faust", "Woyzeck", "The Threepenny Opera", "Mother Courage",
        "Six Characters in Search of an Author", "The Visit", "Rhinoceros", "No Exit"
    )
    private val PLAY_PREFIX = Regex("""^(william shakespeare's|shakespeare's|the tragedy of|the tragedie of|the life and death of|""" +
        """the life of|the history of|the famous history of|the comedy of)\s+(?!errors)""")
    private val TRAILING_YEAR = Regex("""\s*\((19|20)\d{2}\)\s*$""")
    private val NON_ALNUM = Regex("""[^\p{L}\p{N}]+""")
    private val PLAY_KEYS: Set<String> by lazy { PLAYS.map { playKey(it) }.toSet() }

    /** "William Shakespeare's Romeo + Juliet" / "The Tragedy of Macbeth" -> "romeo and juliet" / "macbeth". */
    fun playKey(title: String): String {
        var t = stageNorm(title).replace("+", " and ").replace("&", " and ")
        t = t.replace(PLAY_PREFIX, "")
        t = t.replace(TRAILING_YEAR, "")
        return t.replace(NON_ALNUM, " ").trim()
    }

    /** A film / TV version of a well-known play (by its title), e.g. The Tragedy of Macbeth (2021). */
    fun isPlayAdaptation(title: String?): Boolean = title != null && playKey(title) in PLAY_KEYS

    /** Stage production or film of a play: what Theater lists from the Library and from "Plays on film". */
    fun isTheater(title: String?): Boolean = isStageProduction(title) || isPlayAdaptation(title)

    /** [stageCatalog]-style value of the "Plays on film" chip. */
    const val PLAY_FILMS = -3
    @Volatile private var playFilmsCache: List<CinemetaMeta>? = null

    /** Films of the plays above (Cinemeta, exact play titles only, up to 5 each), in the list's order. Blocking, cached. */
    fun playFilms(): List<CinemetaMeta> {
        playFilmsCache?.let { return it }
        val pool = Executors.newFixedThreadPool(8, BgThreads.factory("theater-plays"))
        val out = ArrayList<CinemetaMeta>()
        try {
            val fs = PLAYS.map { play ->
                pool.submit<List<CinemetaMeta>> {
                    val want = playKey(play)
                    val l = ArrayList<CinemetaMeta>()
                    for (c in Cinemeta.search("movie", play, UA)) {
                        if (IMDB_ID.matches(c.id) && isPlayAdaptation(c.name) && playKey(c.name) == want) l += c
                        if (l.size >= 5) break // Cinemeta lists the best-known versions first
                    }
                    l
                }
            }
            val seen = HashSet<String>()
            for (f in fs) runCatching { f.get(40, TimeUnit.SECONDS) }.getOrNull()?.forEach { if (seen.add(it.id)) out += it }
        } finally {
            pool.shutdownNow()
        }
        if (out.isNotEmpty()) playFilmsCache = out.toList()
        return out
    }

    /** Upload URL -> its IMDb title, or [NO_MATCH]. */
    private val uploadMatch = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private val NO_MATCH = Any()

    /** [imdbFor]'s answer without network: (known, title); title null when known not to match. */
    fun cachedImdbFor(url: String): Pair<Boolean, CinemetaMeta?> {
        val o = uploadMatch[url] ?: return false to null
        return true to (o as? CinemetaMeta)
    }

    /**
     * The IMDb title an upload is ("2017 Stratford Festival: Shakespeare's Macbeth FULL PLAY" -> Stratford
     * Festival: Macbeth (2017)): each part of its title between separators, cleaned, matched exactly on Cinemeta.
     * A year is required unless it's a hit of the brand the upload names; non-brand matches need the exact year,
     * brand hits allow +-1 (release vs. recording year). Null when nothing matches safely. Blocking, cached per URL.
     */
    fun imdbFor(h: Hit): CinemetaMeta? {
        uploadMatch[h.url]?.let { return it as? CinemetaMeta }
        val m = findImdb(h.title)
        uploadMatch[h.url] = m ?: NO_MATCH
        return m
    }

    private val PART_SPLIT = Regex("""\s+[|｜–—-]\s+|:\s+""")
    private val PAREN_YEAR = Regex("""\s*\((19|20)\d{2}\)""")
    private val LEADING_YEAR = Regex("""^(19|20)\d{2}\s+""")
    private val EDGE_QUOTES = Regex("""^["‘“']+|["’”']+$""")
    private val QUOTES = Regex("""["‘’“”]""")
    private val EDGE_APOS = Regex("""(^'|'$)""")
    private val BEFORE_COLON = Regex("""^[^:]*:\s*""")

    private fun findImdb(title: String): CinemetaMeta? {
        val year = YEAR.find(title)?.groupValues?.get(1)?.toIntOrNull()
        // The parts of the title between separators, cleaned, plus their play names ("Shakespeare's Macbeth" -> macbeth).
        val parts = LinkedHashSet<String>()
        for (r in listOf(title) + title.split(PART_SPLIT)) {
            val c = cleanTitle(r).replace(PAREN_YEAR, "").replace(LEADING_YEAR, "").trim()
            // The play name before quote marks go, then the part without quotes.
            val k = playKey(c.replace(EDGE_QUOTES, ""))
            val p = c.replace(QUOTES, "").replace(EDGE_APOS, "").trim()
            if (p.length >= 3) parts += p
            if (k.length >= 3) parts += k
        }
        // An upload naming a brand ("2017 Stratford Festival: … Macbeth") is looked for in that brand's titles.
        val nt = stageNorm(title)
        val uploadBrand = BRANDS.indexOfFirst { b -> b.queries.any { nt.contains(stageNorm(it)) } }
        val queries = ArrayList<String>()
        for (p in parts) {
            if (uploadBrand >= 0) for (q in BRANDS[uploadBrand].queries) queries += "$q $p"
            queries += p
            if (year != null) queries += "$p $year" // Cinemeta answers 20 titles: "Macbeth 2010" finds that one
        }
        var best: CinemetaMeta? = null
        var bestScore = Int.MAX_VALUE
        for (q in queries) {
            for (type in listOf("movie", "series")) {
                val hits = runCatching { Cinemeta.search(type, q, UA) }.getOrNull() ?: continue
                for (c in hits) {
                    if (!IMDB_ID.matches(c.id)) continue
                    val a = stageNorm(c.name).replace(NON_ALNUM, " ").trim()
                    val brandHit = uploadBrand >= 0 && brandOf(c.name) == uploadBrand
                    val same = parts.any { p ->
                        val bp = stageNorm(p).replace(NON_ALNUM, " ").trim()
                        a == bp || (brandHit && (a.endsWith(" $bp") || playKey(c.name.replaceFirst(BEFORE_COLON, "")) == playKey(p)))
                    }
                    if (!same) continue
                    // A year is required (or the upload's brand): a bare play name would pick some film of the play.
                    if (year == null && !brandHit) continue
                    val cy = yearOf(c)
                    var score = if (year == null || cy <= 0) 5 else kotlin.math.abs(cy - year)
                    // Same name, different year is usually a different production: exact year, except within a brand.
                    if (year != null && score > (if (brandHit) 1 else 0)) continue
                    if (brandHit) score -= 10
                    if (score < bestScore) {
                        bestScore = score
                        best = c
                    }
                }
            }
            if (best != null && bestScore <= -10) break // brand + exact year
        }
        return best
    }

    private val stageCache = java.util.concurrent.ConcurrentHashMap<Int, List<CinemetaMeta>>()
    private val IMDB_ID = Regex("""tt\d+""")

    private fun yearOf(m: CinemetaMeta): Int = Regex("""\d{4}""").find(m.releaseInfo)?.value?.toIntOrNull() ?: 0

    /** A brand's productions on Cinemeta, or all of them ([ALL_BRANDS]), newest first (cached). Blocking. */
    fun stageCatalog(brand: Int): List<CinemetaMeta> {
        stageCache[brand]?.let { return it }
        val out = ArrayList<CinemetaMeta>()
        val seen = HashSet<String>()
        if (brand == ALL_BRANDS) {
            val pool = Executors.newFixedThreadPool(5, BgThreads.factory("theater-catalog"))
            try {
                val fs = BRANDS.indices.map { b -> pool.submit<List<CinemetaMeta>> { stageCatalog(b) } }
                for (f in fs) runCatching { f.get(40, TimeUnit.SECONDS) }.getOrNull()?.forEach { if (seen.add(it.id)) out += it }
            } finally {
                pool.shutdownNow()
            }
        } else {
            for (q in BRANDS[brand].queries) {
                for (type in listOf("movie", "series")) {
                    val hits = runCatching { Cinemeta.search(type, q, UA) }.getOrNull() ?: continue
                    for (c in hits) if (IMDB_ID.matches(c.id) && brandOf(c.name) == brand && seen.add(c.id)) out += c
                }
            }
        }
        val sorted = out.sortedByDescending { yearOf(it) }
        if (sorted.isNotEmpty()) stageCache[brand] = sorted
        return sorted
    }

    /** Stage productions matching a search: the plain search plus each brand searched with the query. Blocking. */
    fun stageSearch(q: String): List<CinemetaMeta> {
        val queries = listOf(q) + BRANDS.map { it.queries[0] + " " + q }
        val pool = Executors.newFixedThreadPool(6, BgThreads.factory("theater-search"))
        val out = ArrayList<CinemetaMeta>()
        try {
            val fs = ArrayList<Future<List<CinemetaMeta>>>()
            for (one in queries) for (type in listOf("movie", "series")) {
                fs += pool.submit<List<CinemetaMeta>> {
                    Cinemeta.search(type, one, UA).filter { c -> IMDB_ID.matches(c.id) && isTheater(c.name) && relevant(q, c.name) }
                }
            }
            val seen = HashSet<String>()
            for (f in fs) runCatching { f.get(30, TimeUnit.SECONDS) }.getOrNull()?.forEach { if (seen.add(it.id)) out += it }
        } finally {
            pool.shutdownNow()
        }
        return out
    }

    private val CT_BRACKETS = Regex("""(?i)\[(?:[^\]]*)\]""")
    private val CT_PARENS = Regex("""(?i)\((?:full|official|hd|4k|1080p|720p|subtitles?|eng[^)]*|altyaz[^)]*)[^)]*\)""")
    private val CT_PIPE = Regex("""\s+[|｜]\s+""")
    private val CT_FULL = Regex("""(?i)\b(full|complete|entire)\s+(play|performance|show|musical|opera|ballet|movie|version)\b""")
    private val CT_NOISE = Regex("""(?i)\b(full play|full performance|tek parça|tamamı|tam kayıt|hd|4k|1080p|720p)\b""")

    /**
     * A performance's title without upload noise ("FULL PLAY", HD, 1080p, [..], (Official…)). Only " | " separators
     * are cut: they almost always add the channel / series, while a dash can lead with the play.
     */
    fun cleanTitle(title: String?): String {
        if (title == null) return ""
        var t = title.replace(CT_BRACKETS, " ").replace(CT_PARENS, " ")
        val first = t.split(CT_PIPE)[0]
        if (first.trim().length >= 3) t = first
        t = t.replace(CT_FULL, " ").replace(CT_NOISE, " ")
            .replace(Regex("""\s+"""), " ").replace(Regex("""[\s:,-]+$"""), "").trim()
        return t.ifEmpty { title.trim() }
    }

    /** A hit as a Library / card item: subtitle "Site · channel". */
    fun toItem(h: Hit): FreeSites.Item = FreeSites.Item(h.url, h.title,
        h.site + (h.channel?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), h.thumb, h.duration, null, null, null, false)

    fun toHit(it: FreeSites.Item): Hit {
        val sub = it.subtitle.orEmpty()
        val dot = sub.indexOf(" · ")
        val site = if (dot > 0) sub.substring(0, dot) else sub.ifBlank { siteOf(it.url) }
        val channel = if (dot > 0) sub.substring(dot + 3) else null
        return Hit(site, it.url, it.title, channel, it.thumb, it.duration)
    }

    // =============================================================================================================
    // helpers
    // =============================================================================================================

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun str(o: JSONObject, k: String): String? = if (o.has(k) && !o.isNull(k)) o.opt(k)?.toString()?.takeIf { it.isNotBlank() } else null

    private fun text(url: String, referer: String?): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept-Language", "en-US,en;q=0.8")
            if (referer != null) setRequestProperty("Referer", referer)
            addCookies(this, url)
        }
        try {
            val code = conn.responseCode
            storeCookies(conn, url)
            if (code >= 400) throw IOException("${FreeSites.host(url)} answered HTTP $code")
            return String(conn.inputStream.use { readCapped(it, 6_000_000) }, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** GET with a desktop Chrome identity, following redirects by hand (same User-Agent and cookies on every hop). */
    private fun desktopGet(start: String): String {
        var url = start
        repeat(6) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", DESKTOP_UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.8")
                addCookies(this, url)
            }
            try {
                val code = conn.responseCode
                storeCookies(conn, url)
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw IOException("${FreeSites.host(url)} answered HTTP $code")
                    url = URL(URL(url), loc).toString()
                    return@repeat
                }
                if (code >= 400) throw IOException("${FreeSites.host(url)} answered HTTP $code")
                return String(conn.inputStream.use { readCapped(it, 6_000_000) }, Charsets.UTF_8)
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("${FreeSites.host(start)}: too many redirects")
    }

    private fun post(url: String, json: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 25_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code >= 400) throw IOException("${FreeSites.host(url)} answered HTTP $code")
            return String(conn.inputStream.use { readCapped(it, 2_000_000) }, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    private fun addCookies(conn: HttpURLConnection, url: String) {
        runCatching {
            for ((k, v) in cookies.get(URI(url), emptyMap<String, List<String>>())) {
                if (v.isNotEmpty()) conn.setRequestProperty(k, v.joinToString("; "))
            }
        }
    }

    private fun storeCookies(conn: HttpURLConnection, url: String) {
        runCatching { cookies.put(URI(url), conn.headerFields.filterKeys { it != null }) }
    }

    private fun readCapped(input: java.io.InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            val keep = minOf(n, max - out.size())
            if (keep > 0) out.write(buf, 0, keep)
            if (out.size() >= max) break
        }
        return out.toByteArray()
    }
}
