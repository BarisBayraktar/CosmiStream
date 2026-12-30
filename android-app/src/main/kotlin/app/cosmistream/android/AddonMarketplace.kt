package app.cosmistream.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Community add-on marketplace & Stremio manifest URL normalization for Android.
 * Mirrors Desktop's AddonMarketplace: merges Stremio's official add-on collection,
 * stremio-addons.net, and Kodi's official Omega repository (video, audio, subtitles & metadata),
 * de-duplicated and cached for 12 hours.
 */
object AddonMarketplace {
    const val OFFICIAL_URL = "https://api.strem.io/addonscollection.json"
    const val COMMUNITY_URL = "https://stremio-addons.net/api/addon_catalog/all/stremio-addons.net.json"
    const val KODI_REPO_URL = "https://mirrors.kodi.tv/addons/omega/addons.xml.gz"
    const val KODI_MIRROR_BASE = "https://mirrors.kodi.tv/addons/omega/"
    const val KODI_WEB_BASE = "https://kodi.tv/addons/omega/"
    const val SUBMIT_URL = "https://stremio-addons.net/"
    private const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
    private const val MAX_BYTES = 10 * 1024 * 1024

    private val KODI_ADDON_RE = Regex("""<addon\s+([^>]+)>(.*?)</addon>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val XML_ATTR_RE = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")
    private val KODI_SUMMARY_EN_RE = Regex("""<summary[^>]*lang="en[^"]*"[^>]*>(.*?)</summary>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val KODI_SUMMARY_ANY_RE = Regex("""<summary[^>]*>(.*?)</summary>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val KODI_DESC_EN_RE = Regex("""<description[^>]*lang="en[^"]*"[^>]*>(.*?)</description>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val KODI_DESC_ANY_RE = Regex("""<description[^>]*>(.*?)</description>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val KODI_ICON_RE = Regex("""<icon>(.*?)</icon>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val KODI_PROVIDES_RE = Regex("""<provides>(.*?)</provides>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    data class Entry(
        val transportUrl: String,
        val id: String,
        val name: String,
        val version: String,
        val description: String,
        val logo: String?,
        val types: List<String>,
        val resources: List<String>,
        val configurable: Boolean,
        val configurationRequired: Boolean,
        val official: Boolean,
        val kodi: Boolean = false
    ) {
        /** Add-on configuration webpage (Stremio: ".../configure", Kodi: official kodi.tv addon page). */
        fun configureUrl(): String {
            if (kodi) return "$KODI_WEB_BASE$id/"
            val base = transportUrl.removeSuffix("/manifest.json").removeSuffix("/")
            return "$base/configure"
        }
    }

    data class AddonCatalogMeta(
        val id: String,
        val name: String,
        val type: String,
        val year: Int,
        val rating: String,
        val genre: String,
        val description: String,
        val poster: String?,
        val background: String?
    )

    private fun httpsArt(url: String): String? = when {
        url.startsWith("https://", true) -> url
        url.startsWith("http://", true) -> "https://" + url.substring(7)
        else -> null
    }

    data class AddonCatalogRow(
        val title: String,
        val addonName: String,
        val type: String,
        val items: List<AddonCatalogMeta>
    )

    data class ManifestSummary(
        val manifestUrl: String,
        val id: String,
        val name: String,
        val version: String,
        val description: String,
        val types: List<String>,
        val resources: List<String>
    )

    /**
     * Normalizes user input or browser deep links into an https://.../manifest.json URL.
     * Accepts stremio:// links (e.g. stremio://host/config/manifest.json), https:// links,
     * and base URLs without the trailing /manifest.json. Returns null if invalid.
     */
    fun normalizeManifestUrl(raw: String?): String? {
        var u = raw?.trim().orEmpty()
        if (u.isEmpty() || u.any { it.isISOControl() || it.isWhitespace() }) return null
        if (u.startsWith("stremio://", ignoreCase = true)) {
            u = "https://" + u.substring("stremio://".length)
        }
        if (!u.startsWith("https://", ignoreCase = true)) return null
        val parsed = runCatching { URI(u) }.getOrNull() ?: return null
        val host = parsed.host?.trim().orEmpty()
        if (host.isEmpty() || !host.contains('.')) return null
        // Strip query/fragment only when checking suffix; keep path intact.
        val noQuery = u.substringBefore('?').substringBefore('#')
        if (!noQuery.endsWith("/manifest.json", ignoreCase = true)) {
            val trimmed = u.trimEnd('/')
            u = if (trimmed.endsWith("/configure", ignoreCase = true)) {
                trimmed.substring(0, trimmed.length - "/configure".length) + "/manifest.json"
            } else {
                "$trimmed/manifest.json"
            }
        }
        return u
    }

    /** Fetches and parses a single Stremio add-on manifest for confirmation UI. Blocking. */
    fun fetchManifestSummary(rawUrl: String): ManifestSummary {
        val url = normalizeManifestUrl(rawUrl)
            ?: throw IOException("Enter a valid https:// or stremio:// add-on URL")
        val host = runCatching { URI(url).host }.getOrNull().orEmpty()
        if (isPrivateOrLoopbackHost(host)) {
            throw IOException("Refusing to fetch manifest from private/local address: $host")
        }
        val text = fetchText(url, 512 * 1024)
        val obj = JSONObject(text)
        val name = clean(obj.optString("name")).ifEmpty {
            runCatching { URI(url).host }.getOrNull() ?: "Add-on"
        }
        val id = clean(obj.optString("id")).ifEmpty { url }
        val version = clean(obj.optString("version"))
        val desc = clean(obj.optString("description"))
        return ManifestSummary(
            manifestUrl = url,
            id = id,
            name = name,
            version = version,
            description = desc,
            types = parseNames(obj.optJSONArray("types")),
            resources = parseNames(obj.optJSONArray("resources"))
        )
    }

    /** Loads official + community Stremio catalogs plus Kodi official add-ons (cache first unless [refresh]). Blocking. */
    fun load(context: Context, refresh: Boolean = false): List<Entry> {
        val dir = File(context.cacheDir, "marketplace")
        var firstError: IOException? = null
        val merged = LinkedHashMap<String, Entry>()
        for (official in listOf(true, false)) {
            try {
                val url = if (official) OFFICIAL_URL else COMMUNITY_URL
                val file = if (official) "official.json" else "community.json"
                val text = cachedFetch(dir, url, file, refresh)
                for (entry in parseCatalog(text, official)) {
                    val key = canonicalKey(entry.transportUrl)
                    if (!merged.containsKey(key)) merged[key] = entry
                }
            } catch (ex: IOException) {
                if (firstError == null) firstError = ex
            } catch (ex: org.json.JSONException) {
                if (firstError == null) firstError = IOException(ex.message, ex)
            }
        }
        try {
            val xml = cachedFetchKodi(dir, refresh)
            for (entry in parseKodiXml(xml, KODI_MIRROR_BASE, officialRepo = true)) {
                val key = "kodi:${entry.id.lowercase(Locale.ROOT)}"
                if (!merged.containsKey(key)) merged[key] = entry
            }
        } catch (ex: IOException) {
            if (firstError == null) firstError = ex
        }
        // Also merge add-ons from any user-uploaded Kodi repository ZIPs!
        for (kz in KodiZipAddons.loadInstalled(context)) {
            if (!kz.enabled || !kz.isRepository) continue
            runCatching {
                // Third-party Kodi repo metadata decides which ZIPs get installed: https only (redirects too).
                val raw = fetchBytes(kz.repoInfoUrl, MAX_BYTES, "application/gzip, application/xml, */*", requireHttps = true)
                val xml = if (raw.size >= 2 && (raw[0].toInt() and 0xFF) == 0x1F && (raw[1].toInt() and 0xFF) == 0x8B) {
                    gunzipCapped(raw, MAX_BYTES)
                } else raw.toString(Charsets.UTF_8)
                val base = kz.repoDatadirUrl.ifBlank { KODI_MIRROR_BASE }
                for (entry in parseKodiXml(xml, base, officialRepo = false)) {
                    val key = "kodi:${entry.id.lowercase(Locale.ROOT)}"
                    if (!merged.containsKey(key)) merged[key] = entry
                }
            }
        }
        if (merged.isEmpty() && firstError != null) throw firstError
        return merged.values.toList()
    }

    private fun isPrivateOrLoopbackHost(host: String): Boolean {
        if (host.isBlank()) return true
        val l = host.lowercase(Locale.ROOT)
        if (l == "localhost" || l.endsWith(".local") || l.endsWith(".localhost")) return true
        return runCatching {
            val addrs = java.net.InetAddress.getAllByName(host)
            addrs.any { it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress }
        }.getOrDefault(false)
    }

    private fun gunzipCapped(raw: ByteArray, maxBytes: Int): String =
        GZIPInputStream(ByteArrayInputStream(raw)).use { gz ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = gz.read(buf)
                if (n < 0) break
                if (out.size() + n > maxBytes) throw IOException("Compressed repository XML exceeds size limit")
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        }

    private fun cachedFetchKodi(dir: File, refresh: Boolean): String {
        val cache = File(dir, "kodi.xml")
        val fresh = cache.isFile && (System.currentTimeMillis() - cache.lastModified()) < CACHE_TTL_MS
        if (fresh && !refresh) return cache.readText(Charsets.UTF_8)
        return try {
            val raw = fetchBytes(KODI_REPO_URL, MAX_BYTES, "application/gzip, application/xml, */*")
            val xml = if (raw.size >= 2 && (raw[0].toInt() and 0xFF) == 0x1F && (raw[1].toInt() and 0xFF) == 0x8B) {
                gunzipCapped(raw, MAX_BYTES)
            } else {
                raw.toString(Charsets.UTF_8)
            }
            if (!xml.contains("<addon")) throw IOException("Unexpected Kodi addons.xml")
            dir.mkdirs()
            val tmp = File(dir, "kodi.xml.tmp")
            tmp.writeText(xml, Charsets.UTF_8)
            if (!tmp.renameTo(cache)) { cache.writeText(xml, Charsets.UTF_8); tmp.delete() }
            xml
        } catch (ex: IOException) {
            if (cache.isFile) cache.readText(Charsets.UTF_8) else throw ex
        }
    }

    internal fun parseKodiXml(xml: String, mirrorBase: String = KODI_MIRROR_BASE, officialRepo: Boolean = true): List<Entry> {
        if (xml.isBlank()) return emptyList()
        val base = if (mirrorBase.endsWith("/")) mirrorBase else "$mirrorBase/"
        val out = ArrayList<Entry>()
        for (m in KODI_ADDON_RE.scan(xml)) {
            val attrs = LinkedHashMap<String, String>()
            for (am in XML_ATTR_RE.findAll(m.groupValues[1])) {
                attrs[am.groupValues[1]] = unescapeXml(am.groupValues[2])
            }
            val id = clean(attrs["id"])
            val name = clean(attrs["name"])
            val ver = clean(attrs["version"])
            if (id.isEmpty() || name.isEmpty()) continue
            val isVideo = id.startsWith("plugin.video.")
            val isSubs = id.startsWith("service.subtitles.")
            val isAudio = id.startsWith("plugin.audio.")
            val isMeta = id.startsWith("metadata.")
            if (!isVideo && !isSubs && !isAudio && !isMeta) continue
            val body = m.groupValues[2]
            val desc = listOf(KODI_DESC_EN_RE, KODI_SUMMARY_EN_RE, KODI_DESC_ANY_RE, KODI_SUMMARY_ANY_RE)
                .firstNotNullOfOrNull { p -> p.find(body)?.groupValues?.get(1)?.let { unescapeXml(it).trim() }?.takeIf { it.isNotEmpty() } }
                .orEmpty()
            val iconRel = KODI_ICON_RE.find(body)?.groupValues?.get(1)?.trim().orEmpty()
            val logo = iconRel.takeIf { it.isNotEmpty() }?.let { "$base$id/${it.trimStart('/')}" }
            val provides = KODI_PROVIDES_RE.find(body)?.groupValues?.get(1).orEmpty().lowercase(Locale.ROOT)
            val types = buildList {
                add("kodi")
                if (isVideo || "video" in provides) { add("movie"); add("series"); add("tv") }
                if (isAudio || "audio" in provides) add("music")
            }
            val resources = buildList {
                add("kodi")
                if (isVideo) add("stream")
                if (isSubs) add("subtitles")
                if (isMeta) add("meta")
            }
            val zipUrl = if (ver.isEmpty()) "$KODI_WEB_BASE$id/" else "$base$id/$id-$ver.zip"
            out += Entry(zipUrl, id, name, ver, clean(desc), logo, types, resources,
                configurable = true, configurationRequired = false, official = officialRepo, kodi = true)
        }
        return out
    }

    /** A title an add-on's list entry points at (an IMDb id), for a poster grid. */
    data class AddonListEntry(val id: String, val type: String, val title: String, val year: Int, val poster: String?)

    /** An add-on's own details for one of its entries that is a list of titles (e.g. Based On's "Books"). */
    data class AddonList(val name: String, val description: String, val entries: List<AddonListEntry>)

    private val manifestCache = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
    private val listTarget = Regex("""stremio:///detail/(movie|series)/(tt\d+)""")
    private val idTarget = Regex("""(movie|series)[:/](tt\d+)""")
    private val anyImdb = Regex("""tt\d{5,}""")

    /**
     * Asks the installed add-ons whose manifest serves `meta` for [id]'s prefix for their details. Returns them when
     * they are a list of titles: `videos` whose entries open another title (an inline stream with an external
     * `stremio:///detail/{type}/{tt…}` link, or an IMDb id inside the entry's id). Null otherwise. Blocking.
     */
    fun fetchAddonList(manifestUrls: Collection<String>, type: String, id: String): AddonList? {
        // Manifests Home already loaded first (no waiting on the others), then any not seen yet.
        val urls = manifestUrls.mapNotNull { normalizeManifestUrl(it) }.sortedBy { if (manifestCache.containsKey(it)) 0 else 1 }
        for (url in urls) {
            val manifest = manifestCache[url] ?: runCatching { JSONObject(fetchText(url, 512 * 1024)) }.getOrNull()
                ?.also { manifestCache[url] = it } ?: continue
            if (!servesMeta(manifest, type, id)) continue
            val base = url.removeSuffix("/manifest.json").removeSuffix("/")
            val metaUrl = "$base/meta/${URLEncoder.encode(type, "UTF-8")}/${URLEncoder.encode(id, "UTF-8").replace("+", "%20")}.json"
            val meta = runCatching { JSONObject(fetchText(metaUrl, 4 * 1024 * 1024)).optJSONObject("meta") }.getOrNull() ?: continue
            val list = parseAddonList(meta)
            if (list != null) return list
        }
        return null
    }

    private fun servesMeta(manifest: JSONObject, type: String, id: String): Boolean {
        val res = manifest.optJSONArray("resources") ?: return false
        for (i in 0 until res.length()) {
            val r = res.opt(i)
            if (r is String) {
                if (r == "meta") return prefixesMatch(manifest.optJSONArray("idPrefixes"), id)
            } else if (r is JSONObject && r.optString("name") == "meta") {
                val types = r.optJSONArray("types")
                val typeOk = types == null || (0 until types.length()).any { types.optString(it) == type }
                if (typeOk && prefixesMatch(r.optJSONArray("idPrefixes") ?: manifest.optJSONArray("idPrefixes"), id)) return true
            }
        }
        return false
    }

    /** Only an add-on that names the id's prefix owns it (one without prefixes would be asked about every id). */
    private fun prefixesMatch(prefixes: JSONArray?, id: String): Boolean =
        prefixes != null && (0 until prefixes.length()).any { p -> prefixes.optString(p).let { it.isNotEmpty() && id.startsWith(it) } }

    internal fun parseAddonList(meta: JSONObject): AddonList? {
        val videos = meta.optJSONArray("videos") ?: return null
        val yearRe = Regex("""\s*\((\d{4})\)\s*$""")
        val out = ArrayList<AddonListEntry>()
        val seen = HashSet<String>()
        for (i in 0 until videos.length()) {
            val v = videos.optJSONObject(i) ?: continue
            var target: Pair<String, String>? = null
            v.optJSONArray("streams")?.let { ss ->
                for (j in 0 until ss.length()) {
                    val ext = ss.optJSONObject(j)?.optString("externalUrl").orEmpty()
                    listTarget.find(ext)?.let { target = it.groupValues[1] to it.groupValues[2] }
                    if (target != null) break
                }
            }
            val vid = v.optString("id")
            if (target == null) idTarget.find(vid)?.let { target = it.groupValues[1] to it.groupValues[2] }
            if (target == null) anyImdb.find(vid)?.let { target = "movie" to it.value }
            val (t, imdb) = target ?: continue
            if (!seen.add(imdb)) continue
            val rawTitle = clean(v.optString("title").ifBlank { v.optString("name") })
            val year = yearRe.find(rawTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            out += AddonListEntry(imdb, t, rawTitle.replace(yearRe, "").ifEmpty { imdb }, year,
                httpsArt(v.optString("thumbnail")).takeIf { !it.isNullOrBlank() })
        }
        if (out.isEmpty()) return null
        return AddonList(clean(meta.optString("name")), clean(meta.optString("description")), out)
    }

    /** Fetches browsable catalog rows from an installed Stremio add-on manifest URL for the Home screen. */
    fun fetchAddonCatalogRows(rawManifestUrl: String, maxCatalogs: Int = 4): List<AddonCatalogRow> {
        val url = normalizeManifestUrl(rawManifestUrl) ?: return emptyList()
        val manifest = JSONObject(fetchText(url, 512 * 1024))
        manifestCache[url] = manifest
        val addonId = manifest.optString("id")
        if (addonId.equals("com.linvo.cinemeta", ignoreCase = true)) return emptyList()
        val addonName = clean(manifest.optString("name")).ifEmpty { runCatching { URI(url).host }.getOrNull() ?: "Add-on" }
        val base = url.removeSuffix("/manifest.json").removeSuffix("/")
        val catalogs = manifest.optJSONArray("catalogs") ?: return emptyList()
        val yearRe = Regex("""(\d{4})""")
        val rows = ArrayList<AddonCatalogRow>()
        for (i in 0 until catalogs.length()) {
            if (rows.size >= maxCatalogs) break
            val c = catalogs.optJSONObject(i) ?: continue
            val type = c.optString("type").trim()
            val cid = c.optString("id").trim()
            if (type.isEmpty() || cid.isEmpty()) continue
            var hasRequired = (c.optJSONArray("extraRequired")?.length() ?: 0) > 0
            c.optJSONArray("extra")?.let { ex ->
                for (e in 0 until ex.length()) {
                    if (ex.optJSONObject(e)?.optBoolean("isRequired", false) == true) hasRequired = true
                }
            }
            if (hasRequired) continue
            val cname = clean(c.optString("name")).ifEmpty { cid }
            val catUrl = "$base/catalog/${URLEncoder.encode(type, "UTF-8").replace("+", "%20")}/${URLEncoder.encode(cid, "UTF-8").replace("+", "%20")}.json"
            val metas = runCatching { JSONObject(fetchText(catUrl, 2 * 1024 * 1024)).optJSONArray("metas") }.getOrNull() ?: continue
            val items = ArrayList<AddonCatalogMeta>()
            for (j in 0 until metas.length()) {
                if (items.size >= 24) break
                val mo = metas.optJSONObject(j) ?: continue
                val imdb = mo.optString("imdb_id").takeIf { it.startsWith("tt") } ?: mo.optString("id")
                val name = clean(mo.optString("name"))
                if (imdb.isBlank() || name.isEmpty()) continue
                val mType = mo.optString("type").ifBlank { type }
                val year = yearRe.find(mo.optString("releaseInfo").ifBlank { mo.optString("year") })?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val rating = mo.optString("imdbRating").takeUnless { it.isBlank() || it == "0" || it == "0.0" || it == "null" }.orEmpty()
                val genre = mo.optJSONArray("genres")?.optString(0)?.takeIf { it.isNotBlank() }
                    ?: mo.optJSONArray("genre")?.optString(0).orEmpty()
                // http:// artwork (Mubi's catalog) is tried over https: cleartext loads are off, so it showed no poster.
                val poster = httpsArt(mo.optString("poster"))
                val bg = httpsArt(mo.optString("background"))
                items += AddonCatalogMeta(imdb, name, if (mType.equals("series", true)) "Series" else "Movie",
                    year, rating, genre, clean(mo.optString("description")), poster, bg)
            }
            if (items.isNotEmpty()) {
                val label = if (cname.equals("top", true) || cname.equals("popular", true)) {
                    "${if (type.equals("series", true)) "Series" else "Movies"} · $cname"
                } else cname
                rows += AddonCatalogRow(label, addonName, type, items)
            }
        }
        return rows
    }

    private fun unescapeXml(s: String): String =
        s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")

    internal fun parseCatalog(text: String, official: Boolean): List<Entry> {
        val trimmed = text.trim()
        val items: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> JSONObject(trimmed).optJSONArray("addons")
                ?: throw IOException("Unexpected catalog format")
            else -> throw IOException("Unexpected catalog format")
        }
        val out = ArrayList<Entry>(items.length())
        for (i in 0 until items.length()) {
            val d = items.optJSONObject(i) ?: continue
            val url = d.optString("transportUrl").trim()
            val m = d.optJSONObject("manifest") ?: continue
            if (!url.startsWith("https://", ignoreCase = true)) continue
            val name = clean(m.optString("name"))
            if (name.isEmpty()) continue
            val hints = m.optJSONObject("behaviorHints")
            val configurable = hints?.optBoolean("configurable", false) == true
            val required = hints?.optBoolean("configurationRequired", false) == true
            val logo = m.optString("logo").trim().takeIf { it.startsWith("https://", ignoreCase = true) }
            out += Entry(
                transportUrl = url,
                id = clean(m.optString("id")),
                name = name,
                version = clean(m.optString("version")),
                description = clean(m.optString("description")),
                logo = logo,
                types = parseNames(m.optJSONArray("types")),
                resources = parseNames(m.optJSONArray("resources")),
                configurable = configurable || required,
                configurationRequired = required,
                official = official
            )
        }
        return out
    }

    private fun canonicalKey(url: String): String =
        url.lowercase(Locale.ROOT).trimEnd('/')

    private fun cachedFetch(dir: File, url: String, fileName: String, refresh: Boolean): String {
        val cache = File(dir, fileName)
        val fresh = cache.isFile && (System.currentTimeMillis() - cache.lastModified()) < CACHE_TTL_MS
        if (fresh && !refresh) return cache.readText(Charsets.UTF_8)
        return try {
            val text = fetchText(url, MAX_BYTES)
            parseCatalog(text, false) // validate before caching
            dir.mkdirs()
            val tmp = File(dir, "$fileName.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(cache)) {
                cache.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
            text
        } catch (ex: IOException) {
            if (cache.isFile) cache.readText(Charsets.UTF_8) else throw ex
        }
    }

    private fun fetchText(url: String, maxBytes: Int): String =
        fetchBytes(url, maxBytes, "application/json").toString(Charsets.UTF_8)

    /**
     * GET with manually followed redirects (max 6). With [requireHttps] every hop must pass
     * [KodiRuntime.isAllowedDownloadUrl]; otherwise an https:// request may never be redirected to plain http.
     */
    private fun fetchBytes(url: String, maxBytes: Int, accept: String, requireHttps: Boolean = false): ByteArray {
        val startsHttps = url.startsWith("https://", ignoreCase = true)
        var current = url
        var hops = 0
        while (true) {
            if ((requireHttps || startsHttps) && !KodiRuntime.isAllowedDownloadUrl(current)) {
                throw IOException("Refusing non-HTTPS URL: ${LogRedact.url(current)}")
            }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "CosmiStream/Android")
            }
            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                conn.disconnect()
                throw e
            }
            if (code in 301..308 && code != 304) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Redirect without Location")
                if (++hops > 6) throw IOException("Too many redirects")
                current = URL(URL(current), loc).toString()
                continue
            }
            return readBody(conn, code, maxBytes)
        }
        throw IOException("Too many redirects")
    }

    private fun readBody(conn: HttpURLConnection, code: Int, maxBytes: Int): ByteArray {
        try {
            if (code !in 200..299) throw IOException("HTTP $code")
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("Response exceeded size limit")
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseNames(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val s = clean(
                when (item) {
                    is String -> item
                    is JSONObject -> item.optString("name")
                    else -> ""
                }
            )
            if (s.isNotEmpty() && s !in out) out += s
        }
        return out
    }

    private fun clean(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val t = s.replace(Regex("[\\p{Cntrl}&&[^\\n]]"), " ")
            .replace('\n', ' ')
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        return if (t.length > 600) t.substring(0, 600) + "…" else t
    }
}
