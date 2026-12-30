package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/*
 * The parts of the Stremio add-on protocol the app reads from a manifest: which resources an add-on serves for which
 * types and id prefixes, its catalogs with their `extra` properties (skip, search, genre) and its behaviour hints.
 */

internal data class ExtraProp(val name: String, val required: Boolean, val options: List<String>)

internal data class ManifestCatalog(val type: String, val id: String, val name: String, val extra: List<ExtraProp>) {
    fun prop(name: String): ExtraProp? = extra.firstOrNull { it.name == name }
    private val required: List<ExtraProp> get() = extra.filter { it.required }

    /** Can be listed as it is (a Home row): nothing has to be picked or typed first. */
    val browsable: Boolean get() = required.isEmpty()
    val searchable: Boolean get() = prop("search") != null && required.all { it.name == "search" }
    val pageable: Boolean get() = prop("skip") != null
    val genres: List<String> get() = prop("genre")?.options.orEmpty()

    /** Listable in Discover: at most a genre has to be picked, from a list the manifest gives. */
    val discoverable: Boolean
        get() = required.all { it.name == "genre" && it.options.isNotEmpty() }
}

internal data class ManifestResource(val name: String, val types: List<String>, val idPrefixes: List<String>)

internal data class AddonManifest(
    /** The manifest.json URL. */
    val url: String,
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val logo: String?,
    val types: List<String>,
    val resources: List<ManifestResource>,
    val catalogs: List<ManifestCatalog>,
    val configurable: Boolean,
    val configurationRequired: Boolean,
    val adult: Boolean,
    val p2p: Boolean
) {
    val base: String get() = AddonProtocol.baseOf(url)

    /**
     * Whether this add-on answers [resource] for [type] / [id]. No types means every type, no idPrefixes every id.
     */
    fun supports(resource: String, type: String, id: String): Boolean = resources.any { r ->
        r.name == resource && (r.types.isEmpty() || type in r.types) &&
            (r.idPrefixes.isEmpty() || r.idPrefixes.any { id.startsWith(it) })
    }

    /** [supports], and the add-on names [id]'s prefix itself (asked first for details). */
    fun claims(resource: String, type: String, id: String): Boolean =
        supports(resource, type, id) && resources.any { r -> r.name == resource && r.idPrefixes.any { id.startsWith(it) } }

    fun resourceUrl(resource: String, type: String, id: String): String =
        "$base/$resource/${AddonProtocol.segment(type)}/${AddonProtocol.segment(id)}.json"

    /** `…/catalog/{type}/{id}.json`, with `/{key=value&…}` before the suffix when there are [extra] values. */
    fun catalogUrl(catalog: ManifestCatalog, extra: Map<String, String> = emptyMap()): String {
        val path = "$base/catalog/${AddonProtocol.segment(catalog.type)}/${AddonProtocol.segment(catalog.id)}"
        val args = extra.entries.filter { it.value.isNotEmpty() }
            .joinToString("&") { "${AddonProtocol.encode(it.key)}=${AddonProtocol.encode(it.value)}" }
        return if (args.isEmpty()) "$path.json" else "$path/$args.json"
    }
}

internal object AddonProtocol {
    fun baseOf(manifestUrl: String): String {
        val u = manifestUrl.substringBefore('?').substringBefore('#').trimEnd('/')
        return if (u.endsWith("/manifest.json", ignoreCase = true)) u.dropLast("/manifest.json".length) else u
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** A path segment: ':' stays as it is ("tt1:2:3", "kitsu:1"). */
    fun segment(s: String): String = encode(s).replace("%3A", ":")

    private fun strings(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i -> (a.opt(i) as? String)?.trim()?.takeIf { it.isNotEmpty() } }
    }

    private fun str(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key).trim()

    /** Reads a manifest; throws when [json] isn't one (a web page, another JSON file). */
    fun parseManifest(url: String, json: JSONObject): AddonManifest {
        val id = str(json, "id")
        val name = str(json, "name")
        if (id.isEmpty() || name.isEmpty() || (json.optJSONArray("resources") == null && json.optJSONArray("catalogs") == null)) {
            throw IOException("This address is not a Stremio add-on manifest")
        }
        val types = strings(json.optJSONArray("types"))
        val prefixes = strings(json.optJSONArray("idPrefixes"))
        val resources = ArrayList<ManifestResource>()
        json.optJSONArray("resources")?.let { arr ->
            for (i in 0 until arr.length()) {
                when (val r = arr.opt(i)) {
                    is String -> resources += ManifestResource(r, types, prefixes)
                    is JSONObject -> str(r, "name").takeIf { it.isNotEmpty() }?.let { n ->
                        resources += ManifestResource(n, strings(r.optJSONArray("types")).ifEmpty { types }, strings(r.optJSONArray("idPrefixes")))
                    }
                }
            }
        }
        val catalogs = ArrayList<ManifestCatalog>()
        json.optJSONArray("catalogs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val type = str(c, "type")
                val cid = str(c, "id")
                if (type.isEmpty() || cid.isEmpty()) continue
                val extra = LinkedHashMap<String, ExtraProp>()
                c.optJSONArray("extra")?.let { ex ->
                    for (j in 0 until ex.length()) {
                        val e = ex.optJSONObject(j) ?: continue
                        val n = str(e, "name")
                        if (n.isNotEmpty()) extra[n] = ExtraProp(n, e.optBoolean("isRequired", false), strings(e.optJSONArray("options")))
                    }
                }
                // The older short form: extraSupported / extraRequired (with genres next to them).
                for (n in strings(c.optJSONArray("extraSupported"))) {
                    if (n !in extra) extra[n] = ExtraProp(n, false, if (n == "genre") strings(c.optJSONArray("genres")) else emptyList())
                }
                for (n in strings(c.optJSONArray("extraRequired"))) {
                    extra[n] = extra[n]?.copy(required = true)
                        ?: ExtraProp(n, true, if (n == "genre") strings(c.optJSONArray("genres")) else emptyList())
                }
                catalogs += ManifestCatalog(type, cid, str(c, "name").ifEmpty { cid }, extra.values.toList())
            }
        }
        val hints = json.optJSONObject("behaviorHints")
        fun hint(n: String) = hints?.optBoolean(n, false) == true
        return AddonManifest(
            url = url, id = id, name = name, version = str(json, "version"), description = str(json, "description").take(600),
            logo = str(json, "logo").takeIf { it.startsWith("https://", ignoreCase = true) },
            types = types, resources = resources, catalogs = catalogs,
            configurable = hint("configurable") || hint("configurationRequired"),
            configurationRequired = hint("configurationRequired"),
            adult = hint("adult"), p2p = hint("p2p")
        )
    }

    /**
     * Episodes of an add-on's meta. Season / episode may be missing (anime and channel videos): such videos count
     * as season 1 in list order. The video's own id is what streams are asked with.
     */
    fun parseVideos(showId: String, arr: JSONArray?): List<CinemetaVideo> {
        if (arr == null) return emptyList()
        val out = ArrayList<CinemetaVideo>()
        val ids = HashSet<String>()
        val places = HashSet<Pair<Int, Int>>()
        for (i in 0 until minOf(arr.length(), 4000)) {
            val v = arr.optJSONObject(i) ?: continue
            val season = v.optInt("season", 1).coerceIn(0, 9999)
            var episode = v.optInt("episode", v.optInt("number", -1))
            if (episode < 0) episode = i + 1
            val id = str(v, "id").ifEmpty { "$showId:$season:$episode" }
            if (!ids.add(id)) continue
            while (!places.add(season to episode)) episode++
            out += CinemetaVideo(
                id = id,
                season = season,
                episode = episode,
                title = str(v, "title").ifEmpty { str(v, "name") }.ifEmpty { "Episode $episode" },
                released = str(v, "released").ifEmpty { str(v, "firstAired") }.ifEmpty { null },
                overview = str(v, "overview").ifEmpty { str(v, "description") },
                thumbnail = str(v, "thumbnail").takeIf { it.startsWith("https://") || it.startsWith("http://") }
            )
        }
        return out.sortedWith(compareBy<CinemetaVideo>({ it.season }, { it.episode }))
    }

    /** An add-on's `meta` object as the app's meta (its own id and type are kept). */
    fun parseMeta(o: JSONObject, type: String, id: String): CinemetaMeta? {
        // Its episodes are read here (Cinemeta's reader drops videos without a season, and keeps only "series").
        val videos = o.optJSONArray("videos")
        val copy = JSONObject(o.toString()).apply { remove("videos"); put("id", id) }
        val base = Cinemeta.parseMeta(copy, type) ?: return null
        return base.copy(id = id, type = type, videos = if (type == "movie" || type == "tv") emptyList() else parseVideos(id, videos))
    }
}

/** Manifests by URL: in memory, and on disk so a cold start (or an add-on that is down) still knows them. */
internal object AddonManifests {
    @Volatile var dir: File? = null
    /** The key: an add-on's address can carry its sign-in token. While there is none, nothing is kept on disk. */
    @Volatile var box: () -> SecretBox? = { null }
    private const val MAX_BYTES = 512 * 1024
    private const val FRESH_MS = 6L * 3_600_000L
    private val memory = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, AddonManifest>>()

    private fun fileFor(url: String): File? = dir?.let { d ->
        File(d, MetaDiskCache.hex(MessageDigest.getInstance("SHA-1").digest(url.toByteArray())) + SealedFiles.SUFFIX)
    }

    /** What is in memory, without touching disk or network. */
    fun cached(url: String): AddonManifest? = memory[url]?.second

    /**
     * The manifest of [url]: from memory or disk while young, else fetched; a stale copy when the add-on doesn't
     * answer. Null when there is none. Blocking.
     */
    fun get(url: String): AddonManifest? {
        val now = System.currentTimeMillis()
        memory[url]?.takeIf { now - it.first < FRESH_MS }?.let { return it.second }
        val file = fileFor(url)
        val saved = file?.takeIf { it.isFile }?.let { f ->
            val modified = f.lastModified()
            SealedFiles.readText(f, box())?.let { text ->
                runCatching { modified to AddonProtocol.parseManifest(url, JSONObject(text)) }.getOrNull()
            }
        }
        if (saved != null && now - saved.first < FRESH_MS) {
            memory[url] = saved
            return saved.second
        }
        return runCatching { fetch(url) }.getOrNull() ?: memory[url]?.second ?: saved?.second
    }

    /** Fetches and checks the manifest now; throws with the reason. Blocking. */
    fun fetch(url: String): AddonManifest {
        val text = httpText(url, MAX_BYTES)
        val json = runCatching { JSONObject(text) }.getOrNull() ?: throw IOException("This address is not a Stremio add-on manifest")
        val manifest = AddonProtocol.parseManifest(url, json)
        memory[url] = System.currentTimeMillis() to manifest
        save(url, text)
        return manifest
    }

    /** Keeps the manifest's text on disk. */
    fun save(url: String, text: String) {
        fileFor(url)?.let { SealedFiles.writeText(it, box(), text, MAX_BYTES) }
    }

    fun clear() {
        memory.clear()
        dir?.listFiles()?.forEach { it.delete() }
    }

    fun httpText(url: String, maxBytes: Int, timeoutMs: Int = 10_000): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, */*")
            setRequestProperty("User-Agent", "CosmiStream/Android")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("Response exceeded size limit")
                }
                out.toByteArray().toString(Charsets.UTF_8)
            }
        } finally {
            conn.disconnect()
        }
    }
}
