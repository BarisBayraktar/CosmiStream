package app.cosmistream.android

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Built-in scrapers for the two free "Open Web" sources that get their own browse screens (port of the desktop's
 * FreeSites.java):
 *  - IHavenoTV (ihavenotv.com): documentaries. Each title page embeds one player: Abyss / Hydrax (most of the
 *    catalog, decoded here and played through a loopback range proxy), YouTube (played by YouTubeActivity) or
 *    Streamtape (link decoded from the embed page); Google Drive isn't playable on Android yet.
 *  - SuperCartoons (supercartoons.net): classic cartoons, each a plain MP4 named in og:video.
 * Everything here is blocking network I/O: never call it on the main thread.
 */
internal object FreeSites {
    const val DOCS_BASE = "https://ihavenotv.com"
    const val CARTOONS_BASE = "https://www.supercartoons.net"
    const val UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val MAX_PAGE_BYTES = 4 * 1024 * 1024

    /** One card: a playable title ([folder] false) or a series / collection to open. */
    data class Item(
        val url: String,
        val title: String,
        val subtitle: String?,
        val thumb: String?,
        val duration: String?,
        val synopsis: String?,
        val seriesUrl: String?,
        val seriesName: String?,
        val folder: Boolean
    )

    /** One screen of results; [nextUrl] is the following page or null. */
    data class Page(val items: List<Item>, val nextUrl: String?)

    /** A browse chip (category, series, character). */
    data class Section(val label: String, val url: String, val thumb: String?, val note: String?)

    /** What a title resolves to: a YouTube video ([youTubeId]) or a URL for the built-in player ([url] + [extras]). */
    data class Playable(val title: String, val youTubeId: String?, val url: String?, val extras: StreamExtras?, val via: String)

    // =============================================================================================================
    // IHavenoTV (documentaries)
    // =============================================================================================================

    private val DOC_CARD = Regex("""(?s)<article class="card"([^>]*)>(.*?)</article>""")
    private val ATTR = Regex("""([a-z-]+)="([^"]*)"""")
    private val DOC_SYNOPSIS = Regex("""(?s)<p class="synopsis">(.*?)</p>""")
    private val DOC_SERIES = Regex("""<a href="(/series/[^"]+)">([^<]*)</a>""")
    private val DOC_EPCODE = Regex("""<strong>(S\d+E\d+)</strong>""")
    private val DOC_CATEGORY = Regex("""<a class="category" href="[^"]*">([^<]*)</a>""")
    private val DOC_YEAR = Regex("""</a>\s*<span>(\d{4})</span>""")
    private val NEXT_LINK = Regex("""<a[^>]*rel="next"[^>]*>|<link[^>]*rel="next"[^>]*>""")
    private val HREF = Regex("""href="([^"]+)"""")
    private val IFRAME = Regex("""(?is)<iframe[^>]*\ssrc="([^"]+)"""")
    private val OG = Regex("""<meta[^>]*property="og:([a-z:]+)"[^>]*content="([^"]*)"""")
    private val DOC_TOPIC = Regex("""href="/category/([a-z0-9-]+)"""")
    private val PAGE_PARAM = Regex("""[?&;]page=(\d+)""")
    private val DOC_THUMB = Regex("""/img/thumbs/\d+/([^/]+?\.jpg)(?:\.webp)?$""")
    private val SERIES_PAGE = Regex("""^(https://ihavenotv\.com/series/[a-z0-9-]+)""")
    private val YT_EMBED = Regex("""youtube(?:-nocookie)?\.com/embed/([A-Za-z0-9_-]{11})""")

    /** Fixed tabs, then the topics the site lists (fallback: the ones it had when this was written). */
    fun documentaryTopics(): List<Section> {
        val out = ArrayList<Section>()
        out += Section("Latest", "$DOCS_BASE/latest", null, null)
        out += Section("Recommended", "$DOCS_BASE/recommended", null, null)
        val slugs = ArrayList<String>()
        try {
            for (m in DOC_TOPIC.scan(get("$DOCS_BASE/topics", "$DOCS_BASE/"))) {
                val s = m.groupValues[1]
                if (s !in slugs) slugs += s
            }
        } catch (_: IOException) {
        }
        if (slugs.isEmpty()) {
            slugs += listOf("astronomy", "brain", "creativity", "design", "economics", "environment", "health", "history",
                "lifehack", "math", "music", "nature", "people", "physics", "science", "technology", "travel")
        }
        slugs.sort()
        for (s in slugs) out += Section(titleCase(s), "$DOCS_BASE/category/$s", null, null)
        return out
    }

    fun documentaries(url: String): Page {
        val html = get(url, "$DOCS_BASE/")
        val items = ArrayList<Item>()
        // On a series page the cards don't name their series: take it from the page.
        val pageSeriesUrl = SERIES_PAGE.find(url)?.groupValues?.get(1)
        val pageSeriesName = if (pageSeriesUrl != null) og(html)["title"]?.let { unescape(it) } else null
        for (m in DOC_CARD.scan(html)) {
            val a = attrs(m.groupValues[1])
            val slug = a["data-slug"]
            if (slug.isNullOrBlank()) continue
            val inner = m.groupValues[2]
            val title = unescape(a["data-title"] ?: slug)
            val thumb = docThumb(a["data-thumb"])
            val synopsis = group(DOC_SYNOPSIS, inner)
            var seriesUrl: String? = pageSeriesUrl
            var seriesName: String? = pageSeriesName
            DOC_SERIES.find(inner)?.let { sm ->
                seriesUrl = DOCS_BASE + sm.groupValues[1]
                seriesName = unescape(sm.groupValues[2])
            }
            val sub = ArrayList<String>()
            val ep = group(DOC_EPCODE, inner)
            seriesName?.let { sub += if (ep == null) it else "$it $ep" }
            val cat = group(DOC_CATEGORY, inner)
            if (cat != null && seriesName == null) sub += unescape(cat)
            group(DOC_YEAR, inner)?.let { sub += it }
            items += Item("$DOCS_BASE/$slug", title, sub.joinToString("  ·  "), thumb, a["data-duration"],
                synopsis?.let { unescape(stripTags(it)).trim() }, seriesUrl, seriesName, false)
        }
        return Page(items, docNextUrl(url, nextUrl(html, DOCS_BASE)))
    }

    /**
     * IHavenoTV's "next" links repeat (and re-escape) every filter of the page, so they grow on each page; only the
     * page number is taken from them and put on the URL this page was loaded from.
     */
    fun docNextUrl(current: String, next: String?): String? {
        if (next == null) return null
        val pm = PAGE_PARAM.find(next) ?: return null
        val base = current.replace(Regex("""([?&])page=\d+&?"""), "$1").replace(Regex("""[?&]$"""), "")
        return base + (if (base.contains("?")) "&" else "?") + "page=" + pm.groupValues[1]
    }

    /** Search results, led by the series they turn up (as folder cards) whose name has every query word. */
    fun searchDocumentaries(query: String): Page {
        val p = documentaries("$DOCS_BASE/search?q=" + URLEncoder.encode(query.trim(), "UTF-8"))
        val words = normalize(query).split(" ").filter { it.isNotEmpty() }
        val series = LinkedHashMap<String, String>()
        for (entry in p.items) {
            val su = entry.seriesUrl ?: continue
            val sn = entry.seriesName ?: continue
            if (su in series) continue
            val name = " " + normalize(sn) + " "
            if (words.all { w -> name.contains(" $w") }) series[su] = sn
            if (series.size >= 8) break
        }
        if (series.isEmpty()) return p
        return Page(seriesFolders(series) + p.items, p.nextUrl)
    }

    /** Folder cards for (series URL -> name), fetched in parallel (each page once; cached). */
    fun seriesFolders(series: Map<String, String>): List<Item> {
        if (series.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(minOf(6, series.size), BgThreads.factory("ihavenotv-series"))
        try {
            val fs = series.map { (url, name) -> pool.submit<Item> { seriesFolder(url, name) } }
            return fs.mapNotNull { f -> runCatching { f.get(30, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull() }
        } finally {
            pool.shutdownNow()
        }
    }

    private val seriesFolderCache = java.util.concurrent.ConcurrentHashMap<String, Item>()

    /** A series as a folder card: its artwork, episode count ("N episodes", "+" when it has more pages) and description. */
    fun seriesFolder(url: String, name: String): Item {
        seriesFolderCache[url]?.let { return it }
        var thumb: String? = null
        var synopsis: String? = null
        var note: String? = null
        try {
            val html = get(url, "$DOCS_BASE/")
            val og = og(html)
            thumb = og["image"]
            synopsis = og["description"]
            val eps = DOC_CARD.scan(html).count()
            if (eps > 0) note = "$eps " + (if (eps == 1) "episode" else "episodes") + (if (nextUrl(html, DOCS_BASE) != null) "+" else "")
        } catch (_: IOException) {
        }
        val item = Item(url, name, note, thumb, null, synopsis, url, name, true)
        if (thumb != null) seriesFolderCache[url] = item
        return item
    }

    /** IHavenoTV serves WebP thumbnails; the full-size JPEG behind them (/img/<id>.jpg) is used instead. */
    fun docThumb(dataThumb: String?): String? {
        if (dataThumb.isNullOrBlank()) return null
        DOC_THUMB.find(dataThumb)?.let { return "$DOCS_BASE/img/" + it.groupValues[1] }
        return absolute(dataThumb, DOCS_BASE)
    }

    /** Resolves a documentary page to something CosmiStream can play. */
    fun resolveDocumentary(pageUrl: String): Playable {
        val html = get(pageUrl, "$DOCS_BASE/")
        val og = og(html)
        val title = unescape(og["title"] ?: "Documentary")
        val m = IFRAME.find(html) ?: throw IOException("IHavenoTV has no player for this title.")
        var embed = unescape(m.groupValues[1]).trim()
        if (embed.startsWith("//")) embed = "https:$embed"
        val low = embed.lowercase(Locale.ROOT)
        YT_EMBED.find(embed)?.let { return Playable(title, it.groupValues[1], null, null, "YouTube") }
        if (low.contains("abyssplayer.") || low.contains("abyss.to") || low.contains("short.icu") || low.contains("hydrax.")) {
            val v = Abyss.decode(get(embed, pageUrl))
            return Playable(title, null, Abyss.publish(v, title), null, "Abyss " + v.label)
        }
        if (low.contains("streamtape.") || low.contains("strtape.") || low.contains("stape.") ||
            low.contains("strcloud.") || low.contains("shavetape.")) {
            val video = streamtape(embed, pageUrl)
            return Playable(title, null, video, StreamExtras(userAgent = UA, referrer = embed), "Streamtape")
        }
        if (low.contains("drive.google.com")) {
            throw IOException("This title is on Google Drive, which CosmiStream for Android can't play yet.")
        }
        throw IOException("This title plays from ${host(embed)}, which CosmiStream can't play yet.")
    }

    private val STREAMTAPE_ASSIGN = Regex(
        """getElementById\('(\w+)'\)\.innerHTML\s*=\s*(["'])([^"']*)\2\s*\+\s*(?:''\s*\+\s*)?\(\s*(["'])([^"']*)\4\s*\)((?:\.substring\(\d+\))+)""")
    private val STREAMTAPE_SUBSTRING = Regex("""\.substring\((\d+)\)""")

    /**
     * Streamtape's embed page builds the video link in several `innerHTML = '<left>' + ('<right>').substring(a)...`
     * statements; `robotlink` is the real one (ideoolink / botlink are decoys). Play it with Referer = the embed URL.
     */
    fun streamtape(embedUrl: String, referer: String): String {
        val html = get(embedUrl, referer)
        var robot: String? = null
        var other: String? = null
        for (m in STREAMTAPE_ASSIGN.scan(html)) {
            var right = m.groupValues[5]
            var ok = true
            for (s in STREAMTAPE_SUBSTRING.findAll(m.groupValues[6])) {
                val n = s.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
                if (n > right.length) {
                    ok = false
                    break
                }
                right = right.substring(n)
            }
            if (!ok) continue
            var full = m.groupValues[3] + right
            full = when {
                full.startsWith("//") -> "https:$full"
                !full.startsWith("http") -> "https://" + full.trimStart('/')
                else -> full
            }
            if (!full.contains("stream=1")) full += (if (full.contains("?")) "&" else "?") + "stream=1"
            if (m.groupValues[1] == "robotlink") robot = full
            else if (other == null && full.contains("get_video?id=")) other = full
        }
        return robot ?: other ?: throw IOException("Couldn't read the video from Streamtape (removed, or the page changed).")
    }

    // =============================================================================================================
    // SuperCartoons
    // =============================================================================================================

    private val SC_CARD = Regex("""(?s)<a class="c" href="([^"]+)">(.*?)</a>""")
    private val SC_IMG = Regex("""<img[^>]*\ssrc="([^"]+)"""")
    private val SC_LEN = Regex("""<span class="d">([^<]*)</span>""")
    private val SC_TITLE = Regex("""(?s)<b>(.*?)(?:<small>(.*?)</small>)?</b>""")
    private val SC_SERIES = Regex("""(?s)<a class="scard" href="([^"]+)">(.*?)</a>""")
    private val SC_CHAR = Regex("""(?s)<a[^>]*href="(/character/[a-z0-9-]+/)"[^>]*>(.*?)</a>""")
    private val SC_SITEMAP = Regex("""<loc>(https://www\.supercartoons\.net/cartoon/([a-z0-9-]+)/)</loc>""")

    /** (page URL, slug) of every cartoon in the site's video sitemap. */
    @Volatile private var sitemap: List<Pair<String, String>>? = null
    @Volatile private var seriesCache: List<Section>? = null
    @Volatile private var charactersCache: List<Section>? = null

    fun cartoonSeries(): List<Section> {
        seriesCache?.let { return it }
        val html = get("$CARTOONS_BASE/serie/series/", "$CARTOONS_BASE/")
        val out = ArrayList<Section>()
        for (m in SC_SERIES.scan(html)) {
            val inner = m.groupValues[2]
            val img = group(SC_IMG, inner)
            val texts = texts(inner)
            val name = texts.firstOrNull() ?: titleCase(m.groupValues[1])
            val note = texts.getOrNull(1)
            out += Section(name, absolute(m.groupValues[1], CARTOONS_BASE) ?: continue, absolute(img, CARTOONS_BASE), note)
        }
        if (out.isNotEmpty()) seriesCache = out.toList()
        return out
    }

    fun cartoonCharacters(): List<Section> {
        charactersCache?.let { return it }
        val html = get("$CARTOONS_BASE/character/", "$CARTOONS_BASE/")
        val out = ArrayList<Section>()
        val seen = HashSet<String>()
        for (m in SC_CHAR.scan(html)) {
            if (!seen.add(m.groupValues[1])) continue
            val texts = texts(m.groupValues[2])
            val name = texts.firstOrNull() ?: titleCase(m.groupValues[1])
            out += Section(name, absolute(m.groupValues[1], CARTOONS_BASE) ?: continue,
                absolute(group(SC_IMG, m.groupValues[2]), CARTOONS_BASE), texts.getOrNull(1)?.let { "$it cartoons" })
        }
        if (out.isNotEmpty()) charactersCache = out.toList()
        return out
    }

    fun cartoons(url: String): Page {
        val html = get(url, "$CARTOONS_BASE/")
        val items = ArrayList<Item>()
        for (m in SC_CARD.scan(html)) {
            val inner = m.groupValues[2]
            var title: String? = null
            var series: String? = null
            SC_TITLE.find(inner)?.let { t ->
                title = unescape(stripTags(t.groupValues[1])).trim()
                series = t.groups[2]?.value?.let { unescape(stripTags(it)).trim() }
            }
            val href = absolute(m.groupValues[1], CARTOONS_BASE) ?: continue
            val name = title?.takeIf { it.isNotEmpty() } ?: titleCase(href)
            items += Item(href, name, series, absolute(group(SC_IMG, inner), CARTOONS_BASE), group(SC_LEN, inner),
                null, null, series, false)
        }
        return Page(items, nextUrl(html, CARTOONS_BASE))
    }

    /**
     * The site's own search runs in the browser (Pagefind), so this matches titles from its video sitemap instead,
     * then reads the first matches' pages for artwork. Series and characters whose name matches come first, as folders.
     */
    fun searchCartoons(query: String): Page {
        var all = sitemap
        if (all == null) {
            val xml = get("$CARTOONS_BASE/video-sitemap.xml", "$CARTOONS_BASE/")
            val list = SC_SITEMAP.scan(xml).map { it.groupValues[1] to it.groupValues[2] }.toList()
            if (list.isEmpty()) throw IOException("SuperCartoons' title list is empty.")
            sitemap = list
            all = list
        }
        val words = normalize(query).split(" ").filter { it.isNotEmpty() }
        val joined = words.joinToString("-")
        var hits = all.filter { (_, slug) ->
            val hay = " " + slug.replace('-', ' ') + " "
            words.all { hay.contains(" $it") }
        }.sortedWith(Comparator { x, y ->
            val sx = x.second.startsWith(joined)
            val sy = y.second.startsWith(joined)
            if (sx == sy) x.second.compareTo(y.second) else if (sx) -1 else 1
        })
        if (hits.size > 60) hits = hits.subList(0, 60)
        val pool: ExecutorService = Executors.newFixedThreadPool(8, BgThreads.factory("supercartoons-search"))
        try {
            val futures: List<Future<Item>> = hits.map { (pageUrl, slug) ->
                pool.submit<Item> {
                    val fallback = titleCase(slug)
                    try {
                        val og = og(get(pageUrl, "$CARTOONS_BASE/"))
                        Item(pageUrl, unescape(og["title"] ?: fallback), null, og["image"], null,
                            og["description"]?.let { unescape(it) }, null, null, false)
                    } catch (e: IOException) {
                        Item(pageUrl, fallback, null, null, null, null, null, null, false)
                    }
                }
            }
            val items = ArrayList<Item>()
            val q = " " + normalize(query) + " "
            val folders = ArrayList<Section>()
            try {
                folders += cartoonSeries()
                folders += cartoonCharacters()
            } catch (_: IOException) {
            }
            for (s in folders) {
                val name = " " + normalize(s.label) + " "
                if (words.all { name.contains(" $it") } || name.contains(q)) {
                    items += Item(s.url, s.label, s.note, s.thumb, null, null, null, null, true)
                }
            }
            // Characters have no artwork of their own: borrow their page's first cartoon still.
            val arts = items.map { f ->
                if (f.thumb != null) null else pool.submit<String?> { cartoons(f.url).items.firstOrNull()?.thumb }
            }
            // The best-matching folder's first page of cartoons comes right after the folders.
            val firstFolder = items.firstOrNull()?.let { f -> pool.submit<Page> { cartoons(f.url) } }
            for (i in items.indices) {
                val af = arts[i] ?: continue
                val th = runCatching { af.get(20, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull() ?: continue
                items[i] = items[i].copy(thumb = th)
            }
            val seen = HashSet<String>()
            if (firstFolder != null) {
                runCatching { firstFolder.get(20, java.util.concurrent.TimeUnit.SECONDS) }.getOrNull()?.items?.forEach { if (seen.add(it.url)) items += it }
            }
            for (f in futures) runCatching { f.get() }.getOrNull()?.let { if (seen.add(it.url)) items += it }
            return Page(items, null)
        } finally {
            pool.shutdownNow()
        }
    }

    fun resolveCartoon(pageUrl: String): Playable {
        val og = og(get(pageUrl, "$CARTOONS_BASE/"))
        val video = og["video"]?.takeIf { it.isNotBlank() } ?: og["video:url"]?.takeIf { it.isNotBlank() }
            ?: throw IOException("SuperCartoons has no video for this cartoon.")
        val url = absolute(unescape(video), CARTOONS_BASE) ?: throw IOException("SuperCartoons has no video for this cartoon.")
        return Playable(unescape(og["title"] ?: "Cartoon"), null, url,
            StreamExtras(userAgent = UA, referrer = "$CARTOONS_BASE/"), "SuperCartoons")
    }

    // =============================================================================================================
    // Abyss / Hydrax player
    // =============================================================================================================

    /**
     * Abyss (abyssplayer.com, formerly Hydrax) hides its sources: the embed page carries base64 JSON whose `media`
     * field is AES-CTR encrypted (key: MD5 hex of `user_id:slug:md5_id`, IV: first 16 key bytes). The video itself is
     * a plain MP4 served in 2 MiB fragments, each requested with an encrypted path token. The player can't speak
     * that, so [publish] registers the video on a loopback HTTP server that answers byte-range requests by fetching
     * the fragments that cover them.
     */
    object Abyss {
        const val FRAGMENT = 2097152L
        private val DATAS = Regex("""const\s+datas\s*=\s*"([^"]+)"""")

        data class Video(val base: String, val md5Id: Long, val resId: Long, val size: Long, val label: String)

        /** Serves [v] on 127.0.0.1 and returns its URL (earlier proxied videos are forgotten). */
        fun publish(v: Video, title: String): String = Proxy.serve(listOf(title to object : Chunked {
            override val size: Long get() = v.size
            override val chunkSize: Long get() = FRAGMENT
            override fun key(index: Long): String = v.base + "|" + v.md5Id + "|" + v.resId + "|" + index
            override fun fetch(index: Long): ByteArray = fragment(v, index)
        })).first()

        /** Decodes the embed page and picks the best H.264 rendition (<= 1080p). */
        fun decode(html: String): Video {
            val m = DATAS.find(html) ?: throw IOException("The Abyss player page has no video data (removed or region-locked).")
            try {
                val json = String(Base64.decode(m.groupValues[1], Base64.DEFAULT), Charsets.ISO_8859_1)
                val d = JSONObject(json)
                val media = d.optString("media")
                val md5Id = num(d.opt("md5_id"))
                val key = md5Hex((num(d.opt("user_id")).toString() + ":" + d.opt("slug") + ":" + md5Id).toByteArray(Charsets.UTF_8))
                val enc = ByteArray(media.length) { i -> media[i].code.toByte() }
                val plain = String(ctr(Cipher.DECRYPT_MODE, key, enc), Charsets.UTF_8)
                val mp4 = JSONObject(plain).optJSONObject("mp4") ?: throw IOException("The Abyss player returned no MP4 sources.")
                val domains: JSONArray? = mp4.optJSONArray("domains")
                val sources: JSONArray? = mp4.optJSONArray("sources")
                if (domains == null || domains.length() == 0 || sources == null || sources.length() == 0) {
                    throw IOException("The Abyss player returned no MP4 sources.")
                }
                var best: JSONObject? = null
                var bestRank = -1
                for (i in 0 until sources.length()) {
                    val s = sources.optJSONObject(i) ?: continue
                    if (s.opt("status") == false) continue
                    val codec = s.opt("codec").toString().lowercase(Locale.ROOT)
                    val h = s.opt("label").toString().replace(Regex("""\D"""), "").toIntOrNull() ?: 0
                    val rank = (if (codec.contains("264")) 10000 else 0) + (if (h <= 1080) h else 0)
                    if (rank > bestRank) {
                        bestRank = rank
                        best = s
                    }
                }
                val b = best ?: throw IOException("The Abyss player returned no playable source.")
                val dom = domains.opt(0).toString()
                val base = "https://" + b.opt("sub") + "." + dom.substring(dom.indexOf('.') + 1)
                return Video(base, md5Id, num(b.opt("res_id")), num(b.opt("size")), b.opt("label").toString())
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("Couldn't decode the Abyss player (${e.javaClass.simpleName}).", e)
            }
        }

        fun fragmentUrl(v: Video, index: Long): String {
            try {
                val sz = v.size.toString()
                val digits = ByteArray(sz.length) { i -> (sz[i] - '0').toByte() }
                val path = "/mp4/${v.md5Id}/${v.resId}/${v.size}/$FRAGMENT/$index"
                val enc = ctr(Cipher.ENCRYPT_MODE, md5Hex(digits), path.toByteArray(Charsets.UTF_8))
                val first = Base64.encodeToString(enc, Base64.NO_WRAP).replace("=", "")
                val token = Base64.encodeToString(first.toByteArray(Charsets.ISO_8859_1), Base64.NO_WRAP).replace("=", "")
                return v.base + "/sora/" + v.size + "/" + token
            } catch (e: Exception) {
                throw IOException("Abyss token: ${e.message}", e)
            }
        }

        /** Fragment [index] of [v] (3 attempts; [Proxy] caches it). */
        fun fragment(v: Video, index: Long): ByteArray {
            var last: IOException? = null
            val expected = minOf(FRAGMENT, v.size - index * FRAGMENT)
            repeat(3) {
                try {
                    val conn = (URL(fragmentUrl(v, index)).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", UA)
                        setRequestProperty("Referer", "https://abysscdn.com/")
                    }
                    try {
                        val code = conn.responseCode
                        if (code == 200) {
                            val body = conn.inputStream.use { readAll(it, (FRAGMENT + 1024).toInt()) }
                            if (body.size.toLong() == expected) return body
                            last = IOException("Abyss fragment $index: ${body.size} bytes")
                        } else {
                            last = IOException("Abyss fragment $index: HTTP $code")
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (e: IOException) {
                    last = e
                }
            }
            throw last ?: IOException("Abyss fragment $index failed")
        }

        private fun ctr(mode: Int, hexKey: String, data: ByteArray): ByteArray {
            val key = hexKey.toByteArray(Charsets.UTF_8)
            val c = Cipher.getInstance("AES/CTR/NoPadding")
            c.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(key.copyOf(16)))
            return c.doFinal(data)
        }

        private fun md5Hex(b: ByteArray): String =
            MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

        private fun num(o: Any?): Long = when (o) {
            is Number -> o.toLong()
            null -> 0L
            else -> o.toString().trim().toLongOrNull() ?: 0L
        }
    }

    // =============================================================================================================
    // The sites as sources of a catalog title (details screen "Play on IHavenoTV / SuperCartoons" rows)
    // =============================================================================================================

    private val GENERIC_SQUASHED = Regex("""(episode|part|chapter)\d+""")

    /**
     * IHavenoTV's copy of a documentary. An episode ([season]/[episode] > 0) is searched by its title, then by the
     * series name; an item matches when its series is the catalog series (under [nameVariants]: "NOVA PBS" = "Nova")
     * and its title matches or its SxEy code is the episode's (a generic "Episode 1" also needs the code, unless the
     * item has none). A film must have the same title and no series. Titles are compared with spaces removed
     * ("Beetle Mania" = "Beetlemania"). Empty when the site doesn't have it. Blocking.
     */
    fun documentaryOnSite(seriesTitle: String?, title: String?, season: Int, episode: Int): List<Item> {
        if (title.isNullOrBlank()) return emptyList()
        val want = squash(title)
        val out = LinkedHashMap<String, Item>()
        val queries = listOfNotNull(title, seriesTitle)
        for (q in queries) {
            val items = runCatching { searchDocumentaries(q).items }.getOrNull().orEmpty()
            for (x in items) {
                if (x.folder) continue
                val sameTitle = squash(x.title) == want
                if (seriesTitle == null) {
                    if (sameTitle && x.seriesName == null) out.putIfAbsent(x.url, x)
                    continue
                }
                val sn = x.seriesName ?: continue
                if (!sameSeries(seriesTitle, sn)) continue
                val code = episodeCode(x.subtitle)
                val sameCode = season > 0 && code != null && code.first == season && code.second == episode
                val generic = GENERIC_SQUASHED.matches(want)
                if ((sameTitle && (!generic || sameCode || code == null)) || sameCode) out.putIfAbsent(x.url, x)
            }
            if (out.isNotEmpty()) break
        }
        return out.values.toList()
    }

    private fun sameSeries(a: String, b: String): Boolean =
        nameVariants(a).any { x -> nameVariants(b).any { y -> squash(x) == squash(y) } }

    /** Normalized with spaces removed: "Beetle Mania" = "Beetlemania". */
    private fun squash(s: String): String = normalize(s).replace(" ", "")

    /** SuperCartoons' copy of a cartoon (short, film or episode): the same title. Blocking. */
    fun cartoonOnSite(title: String?): List<Item> {
        if (title.isNullOrBlank()) return emptyList()
        val want = squash(title)
        return runCatching { searchCartoons(title).items }.getOrNull().orEmpty().filter { !it.folder && squash(it.title) == want }
    }

    // =============================================================================================================
    // Loopback range proxy (Abyss fragments, bounded-range files such as Bilibili's CDN)
    // =============================================================================================================

    /** A remote file the proxy serves in fixed-size pieces. */
    interface Chunked {
        val size: Long
        val chunkSize: Long
        /** A cache key for piece [index]. */
        fun key(index: Long): String
        fun fetch(index: Long): ByteArray
    }

    /**
     * A plain HTTP(S) file whose server only answers bounded ranges (Bilibili's CDN refuses the open-ended
     * `bytes=0-` players send, with 403): fetched in 2 MiB `Range: bytes=a-b` pieces with its [headers].
     */
    class RemoteFile private constructor(private val url: String, private val headers: Map<String, String>, override val size: Long) : Chunked {
        override val chunkSize: Long get() = PIECE
        override fun key(index: Long): String = "$url|$index"

        override fun fetch(index: Long): ByteArray {
            val a = index * PIECE
            val b = minOf(size, a + PIECE) - 1
            var last: IOException? = null
            repeat(3) {
                try {
                    val (code, body, _) = send(url, headers, a, b)
                    if (code == 206 && body.size.toLong() == b - a + 1) return body
                    last = IOException("${host(url)} piece $index: HTTP $code")
                } catch (e: IOException) {
                    last = e
                }
            }
            throw last ?: IOException("${host(url)} piece $index failed")
        }

        companion object {
            const val PIECE = 2097152L
            private val TOTAL = Regex("""/(\d+)\s*$""")

            /** Learns the size with a one-byte range request. */
            fun open(url: String, headers: Map<String, String>): RemoteFile {
                val (code, _, contentRange) = send(url, headers, 0, 0)
                val total = TOTAL.find(contentRange.orEmpty())?.groupValues?.get(1)?.toLongOrNull()
                if (code != 206 || total == null) throw IOException("${host(url)} didn't answer a range request (HTTP $code).")
                return RemoteFile(url, headers, total)
            }

            /** (status, body, Content-Range) of a `Range: bytes=a-b` GET. */
            private fun send(url: String, headers: Map<String, String>, a: Long, b: Long): Triple<Int, ByteArray, String?> {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    for ((k, v) in headers) {
                        if (k.equals("Range", true) || k.equals("Host", true) || k.equals("Connection", true) ||
                            k.equals("Content-Length", true)) continue
                        setRequestProperty(k, v)
                    }
                    setRequestProperty("Range", "bytes=$a-$b")
                }
                try {
                    val code = conn.responseCode
                    val body = if (code in 200..299) conn.inputStream.use { readAll(it, (PIECE + 1024).toInt()) } else ByteArray(0)
                    return Triple(code, body, conn.getHeaderField("Content-Range"))
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    /** Serves [Chunked] files on 127.0.0.1 with Range support, fetching (and prefetching) the pieces they cover. */
    object Proxy {
        private val server by lazy { LoopbackHttpServer("cosmistream-freesites") }

        /** Small LRU of fetched pieces (players re-read around seeks and the moov atom). */
        private val cache: MutableMap<String, ByteArray> = Collections.synchronizedMap(object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 8
        })

        private val workers: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "freesites-proxy").apply { isDaemon = true } }

        /** Forgets earlier files, then serves each (name, file) and returns their URLs in order. */
        fun serve(files: List<Pair<String, Chunked>>): List<String> {
            server.unpublishAll()
            return files.map { (title, c) ->
                val name = title.replace(Regex("""[^A-Za-z0-9 ._-]"""), "").trim().take(60).ifBlank { "video" } + ".mp4"
                server.publish(name, ChunkedSource(c))
            }
        }

        private fun piece(c: Chunked, index: Long): ByteArray {
            val key = c.key(index)
            cache[key]?.let { return it }
            val b = c.fetch(index)
            cache[key] = b
            return b
        }

        private class ChunkedSource(val c: Chunked) : LoopbackHttpServer.Source {
            override val length: Long get() = c.size
            override val mime: String get() = "video/mp4"
            override fun openAt(pos: Long, clientAlive: () -> Boolean): InputStream = ChunkStream(c, pos, clientAlive)
        }

        /** Reads [c] from [start] piece by piece, fetching the next piece while the current one is sent. */
        private class ChunkStream(private val c: Chunked, start: Long, private val clientAlive: () -> Boolean) : InputStream() {
            private val step = c.chunkSize
            private var pos = start
            private var buf: ByteArray? = null
            private var bufIndex = -1L
            private var ahead: Future<ByteArray>? = null
            private var aheadIndex = -1L

            private fun ensure(): Boolean {
                if (pos >= c.size) return false
                val idx = pos / step
                if (buf != null && bufIndex == idx) return true
                if (bufIndex >= 0 && !clientAlive()) throw IOException("client gone")
                val pending = ahead
                buf = if (pending != null && aheadIndex == idx) {
                    try {
                        pending.get()
                    } catch (e: java.util.concurrent.ExecutionException) {
                        val cause = e.cause
                        throw if (cause is IOException) cause else IOException(cause?.message ?: "piece failed")
                    } catch (e: InterruptedException) {
                        throw IOException("interrupted")
                    }
                } else {
                    pending?.cancel(false)
                    piece(c, idx)
                }
                bufIndex = idx
                val next = idx + 1
                if (next * step < c.size) {
                    aheadIndex = next
                    ahead = workers.submit<ByteArray> { piece(c, next) }
                } else {
                    ahead = null
                    aheadIndex = -1
                }
                return true
            }

            override fun read(): Int {
                if (!ensure()) return -1
                val b = buf!![(pos - bufIndex * step).toInt()].toInt() and 0xFF
                pos++
                return b
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (!ensure()) return -1
                val frag = buf!!
                val o = (pos - bufIndex * step).toInt()
                val n = minOf(len, frag.size - o)
                if (n <= 0) return -1
                System.arraycopy(frag, o, b, off, n)
                pos += n
                return n
            }

            override fun close() {
                // A prefetch still running finishes into the cache (the player usually reads on after a seek).
                ahead = null
                buf = null
            }
        }
    }

    // =============================================================================================================
    // IMDb match (so the details screen's Stremio add-ons such as Torrentio can be asked for the same title)
    // =============================================================================================================

    /**
     * A title's IMDb identity: [videoId] is what Stremio stream add-ons take ("tt…" for a film, "tt…:season:episode"
     * for an episode); [card] is the Cinemeta catalog entry of the film / series; [label] describes the match.
     */
    data class ImdbMatch(
        val type: String,
        val videoId: String,
        val imdbId: String,
        val label: String,
        val seriesTitle: String?,
        val season: Int,
        val episode: Int,
        val episodeTitle: String?,
        val card: CinemetaMeta
    ) {
        val isEpisode: Boolean get() = type == "series" && season > 0
    }

    /** Page URL -> match (null: looked up, nothing safe). */
    private val imdbCache = Collections.synchronizedMap(HashMap<String, ImdbMatch?>())

    /** Broadcaster / brand words sites add to a series name ("NOVA PBS" is IMDb's "Nova"). */
    private val BRAND_WORDS = setOf(
        "pbs", "bbc", "bbc2", "bbc4", "itv", "nat", "geo", "national", "geographic", "natgeo", "discovery",
        "smithsonian", "cbc", "nhk", "dw", "arte", "netflix", "documentary", "documentaries", "series", "tv",
        "ted", "ed", "teded", "the")
    private val GENERIC_EP_TITLE = Regex("""(episode|part|chapter) ?\d+""")
    private val YEAR = Regex("""\b(19\d{2}|20\d{2})\b""")

    /**
     * Looks the title up on Cinemeta (blocking; cached per page URL). A series episode is matched by its series name
     * (exact, after dropping broadcaster words such as "PBS"), then by episode title in that series' episode list
     * (the site's S/E numbers often differ from IMDb's, e.g. NOVA), falling back to the site's S/E code. Anything else
     * must match a film's name exactly (and its year +-1 when the site gives one). Null when nothing matches safely.
     */
    fun matchImdb(item: Item): ImdbMatch? {
        synchronized(imdbCache) { if (imdbCache.containsKey(item.url)) return imdbCache[item.url] }
        val m = findImdb(item)
        imdbCache[item.url] = m
        return m
    }

    private fun findImdb(item: Item): ImdbMatch? {
        val code = episodeCode(item.subtitle)
        val year = item.subtitle?.let { YEAR.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val seriesName = item.seriesName
        if (!seriesName.isNullOrBlank()) {
            var series: CinemetaMeta? = null
            for (variant in nameVariants(seriesName)) {
                series = exactCard("series", variant, null)
                if (series != null) break
            }
            val sr = series
            if (sr != null) {
                val want = imdbNormalize(stripSeriesFromTitle(item.title, seriesName))
                val generic = want.isEmpty() || GENERIC_EP_TITLE.matches(want)
                val episodes = runCatching { Cinemeta.meta("series", sr.id, UA)?.videos }.getOrNull().orEmpty()
                var hit: CinemetaVideo? = null
                if (!generic) {
                    hit = episodes.firstOrNull { imdbNormalize(it.title) == want }
                    if (hit == null) {
                        // "Part 1" suffixes, subtitles: accept a unique containment either way.
                        val loose = episodes.filter {
                            val n = imdbNormalize(it.title)
                            n.length >= 6 && want.length >= 6 && (n.contains(want) || want.contains(n))
                        }
                        if (loose.size == 1) hit = loose[0]
                    }
                }
                if (hit == null && code != null) hit = episodes.firstOrNull { it.season == code.first && it.episode == code.second }
                if (hit != null) {
                    return ImdbMatch("series", "${sr.id}:${hit.season}:${hit.episode}", sr.id,
                        sr.name + String.format(Locale.ROOT, " S%02dE%02d", hit.season, hit.episode) + " · " + hit.title,
                        sr.name, hit.season, hit.episode, hit.title, sr)
                }
                if (code != null) {
                    return ImdbMatch("series", "${sr.id}:${code.first}:${code.second}", sr.id,
                        sr.name + String.format(Locale.ROOT, " S%02dE%02d", code.first, code.second),
                        sr.name, code.first, code.second, item.title, sr)
                }
                return null // the series is known but not which episode this is
            }
        }
        for (variant in nameVariants(item.title)) {
            val film = exactCard("movie", variant, year) ?: continue
            val fy = cardYear(film)
            return ImdbMatch("movie", film.id, film.id, film.name + (if (fy > 0) " ($fy)" else ""), null, 0, 0, null, film)
        }
        return null
    }

    private fun cardYear(c: CinemetaMeta): Int = Regex("""\d{4}""").find(c.releaseInfo)?.value?.toIntOrNull() ?: 0

    private fun exactCard(type: String, name: String, year: Int?): CinemetaMeta? {
        val want = imdbNormalize(name)
        if (want.isEmpty()) return null
        val cards = runCatching { Cinemeta.search(type, name, UA) }.getOrNull() ?: return null
        for (c in cards) {
            if (!Regex("""tt\d+""").matches(c.id)) continue
            if (imdbNormalize(c.name) != want) continue
            val cy = cardYear(c)
            if (year != null && cy > 0 && kotlin.math.abs(cy - year) > 1) continue
            return c
        }
        return null
    }

    /** The name, then without leading / trailing broadcaster words ("NOVA PBS" -> "NOVA", "PBS Nature" -> "Nature"). */
    fun nameVariants(name: String): List<String> {
        val out = ArrayList<String>()
        val base = name.replace(Regex("""\s*\([^)]*\)\s*$"""), "").trim()
        out += base
        if (base.contains(":")) out += base.substring(0, base.indexOf(':')).trim()
        val words = base.replace(Regex("[|–—-]"), " ").trim().split(Regex("""\s+""")).toMutableList()
        while (words.size > 1 && imdbNormalize(words.last()) in BRAND_WORDS) words.removeAt(words.size - 1)
        while (words.size > 1 && imdbNormalize(words.first()) in BRAND_WORDS && imdbNormalize(words.first()) != "the") words.removeAt(0)
        val stripped = words.joinToString(" ")
        if (stripped !in out) out += stripped
        return out.filter { it.isNotBlank() }
    }

    /** "Nova: Memory Hackers" -> "Memory Hackers" when the series is NOVA. */
    private fun stripSeriesFromTitle(title: String, series: String): String {
        for (v in nameVariants(series)) {
            val t = title.replaceFirst(Regex("(?i)^" + Regex.escape(v) + """\s*[:\-–]\s*"""), "")
            if (t != title) return t
        }
        return title
    }

    /** The site's "S01E04" code as (season, episode). */
    fun episodeCode(subtitle: String?): Pair<Int, Int>? {
        val m = EP_CODE.find(subtitle ?: return null) ?: return null
        val s = m.groupValues[1].toIntOrNull() ?: return null
        val e = m.groupValues[2].toIntOrNull() ?: return null
        return s to e
    }

    /** Year in the site's subtitle ("NOVA S43E02 · 2016"), or 0. */
    fun yearOf(subtitle: String?): Int = subtitle?.let { YEAR.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0

    private fun imdbNormalize(s: String): String {
        val n = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "")
        return n.replace("'", "").replace("’", "").replace("&", " and ").replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private val EP_CODE = Regex("""S(\d+)E(\d+)""")

    // =============================================================================================================
    // helpers
    // =============================================================================================================

    fun get(url: String, referer: String?): String {
        var current = url
        // Follows redirects manually so an http <-> https hop (which HttpURLConnection refuses) still works.
        repeat(5) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 25_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.8")
                if (referer != null) setRequestProperty("Referer", referer)
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw IOException("${host(url)} answered HTTP $code.")
                    current = URL(URL(current), loc).toString()
                    return@repeat
                }
                if (code == 404) throw IOException("Not found (${host(url)}).")
                if (code >= 400) throw IOException("${host(url)} answered HTTP $code.")
                val body = conn.inputStream.use { readAll(it, MAX_PAGE_BYTES) }
                return String(body, Charsets.UTF_8)
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("${host(url)}: too many redirects.")
    }

    /** Reads [input] to the end, keeping at most [max] bytes. */
    private fun readAll(input: InputStream, max: Int): ByteArray {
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

    private fun attrs(s: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (m in ATTR.findAll(s)) out[m.groupValues[1]] = m.groupValues[2]
        return out
    }

    fun og(html: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (m in OG.scan(html)) if (m.groupValues[1] !in out) out[m.groupValues[1]] = unescape(m.groupValues[2])
        return out
    }

    private fun nextUrl(html: String, base: String): String? {
        for (m in NEXT_LINK.scan(html)) {
            val href = group(HREF, m.value)
            if (href != null) return absolute(unescape(href), base)
        }
        return null
    }

    private fun group(p: Regex, s: String): String? = p.find(s)?.groupValues?.get(1)

    /** Visible text runs of an HTML fragment, in order. */
    private fun texts(html: String): List<String> =
        html.split(Regex("<[^>]+>")).map { unescape(it).trim() }.filter { it.isNotEmpty() }

    fun absolute(href: String?, base: String): String? {
        if (href.isNullOrBlank()) return null
        if (href.startsWith("//")) return "https:$href"
        if (href.startsWith("http://") || href.startsWith("https://")) return href
        return base + (if (href.startsWith("/")) "" else "/") + href
    }

    fun stripTags(s: String): String = s.replace(Regex("<[^>]+>"), "")


    /**
     * HTML entities (&amp; &lt; &gt; &quot; &apos; &#39; &nbsp; &#123; &#x1F;) decoded in one pass, without a regex:
     * Kotlin's Regex.replace(input) { … } moves on with matcher.find(from), which on Android copies the whole input
     * to native memory for every match, and OK.ru's search page carries a large escaped JSON with thousands of them.
     * Anything else stays as written.
     */
    fun unescape(s: String): String {
        var amp = s.indexOf('&')
        if (amp < 0) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (amp >= 0) {
            out.append(s, i, amp)
            val semi = s.indexOf(';', amp + 1)
            val e = if (semi > amp && semi - amp <= 12) s.substring(amp + 1, semi) else null
            val decoded = when (e) {
                null -> null
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos", "#39" -> "'"
                "nbsp" -> " "
                else -> if (e.length > 1 && e[0] == '#') {
                    val hex = e.length > 2 && e[1] == 'x'
                    val digits = if (hex) e.substring(2) else e.substring(1)
                    val ok = digits.isNotEmpty() && digits.all { if (hex) it.isDigit() || it in 'a'..'f' || it in 'A'..'F' else it.isDigit() }
                    if (!ok) null else try {
                        String(Character.toChars(digits.toInt(if (hex) 16 else 10)))
                    } catch (_: RuntimeException) {
                        null
                    }
                } else null
            }
            if (decoded != null) {
                out.append(decoded)
                i = semi + 1
            } else {
                out.append('&')
                i = amp + 1
            }
            amp = s.indexOf('&', i)
        }
        out.append(s, i, s.length)
        return out.toString()
    }

    private fun normalize(s: String): String {
        val n = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "")
        return n.replace("'", "").replace("\u2019", "").replace("&", " and ").replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    /** "/serie/looney-tunes/" -> "Looney Tunes". */
    fun titleCase(slugOrUrl: String): String {
        var s = slugOrUrl.replace(Regex("/+$"), "")
        s = s.substring(s.lastIndexOf('/') + 1).replace('-', ' ').trim()
        return s.split(" ").filter { it.isNotEmpty() }.joinToString(" ") { w -> w.substring(0, 1).uppercase(Locale.ROOT) + w.substring(1) }
    }

    fun host(url: String): String = try {
        URI(url).host?.removePrefix("www.") ?: url
    } catch (_: Exception) {
        url
    }
}
