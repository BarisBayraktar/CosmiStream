package app.cosmistream.android

import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit

/** What the installed add-ons know: their manifests (asked side by side), details and catalog pages. */
internal object AddonCatalogs {
    private val pool by lazy {
        java.util.concurrent.ThreadPoolExecutor(4, 4, 10L, TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue(), BgThreads.factory("cosmistream-manifests")).apply { allowCoreThreadTimeOut(true) }
    }

    private val rowsPool by lazy {
        java.util.concurrent.ThreadPoolExecutor(4, 4, 10L, TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue(), BgThreads.factory("cosmistream-catalogs")).apply { allowCoreThreadTimeOut(true) }
    }

    /** What went wrong the last time an add-on was asked, by the URL it is installed with. */
    val errors = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Each add-on's Home rows, the add-ons asked side by side with a time limit each, in [urls]' order. Blocking. */
    fun homeRows(urls: List<String>, perAddon: Int, hidden: Set<String> = emptySet()): List<List<AddonMarketplace.AddonCatalogRow>> {
        val tasks = urls.map { u ->
            Callable {
                runCatching { AddonMarketplace.fetchAddonCatalogRows(u, perAddon, hidden) }
                    .onSuccess { errors.remove(u) }
                    .onFailure { errors[u] = it.message ?: it.javaClass.simpleName }
                    .getOrDefault(emptyList())
            }
        }
        return rowsPool.invokeAll(tasks, 30, TimeUnit.SECONDS).mapIndexed { i, f ->
            runCatching { f.get() }.getOrElse { errors[urls[i]] = "The request timed out"; emptyList() }
        }
    }

    /**
     * What the add-ons' searchable catalogs find for [query], as (catalog heading, titles); [type] limits it to
     * "movie" or "series". Cinemeta is searched elsewhere. At most 8 catalogs, asked side by side. Blocking.
     */
    fun search(urls: List<String>, query: String, type: String?): List<Pair<String, List<AddonMarketplace.AddonCatalogMeta>>> {
        val catalogs = manifests(urls).filterNot { it.id.equals("com.linvo.cinemeta", ignoreCase = true) }
            .flatMap { m -> m.catalogs.filter { it.searchable && (type == null || it.type == type) }.map { m to it } }
            .take(8)
        val tasks = catalogs.map { (m, c) ->
            Callable { AddonMarketplace.catalogPage(m, c, mapOf("search" to query)).items.take(24) }
        }
        return rowsPool.invokeAll(tasks, 20, TimeUnit.SECONDS).mapIndexedNotNull { i, f ->
            val items = runCatching { f.get() }.getOrNull()
            if (items.isNullOrEmpty()) null else "${catalogs[i].second.name} · ${catalogs[i].first.name}" to items
        }
    }

    /** The manifests of [urls], in their order; one that doesn't answer is left out. Blocking. */
    fun manifests(urls: List<String>): List<AddonManifest> {
        val tasks = urls.mapNotNull { AddonMarketplace.normalizeManifestUrl(it) }
            .map { u -> Callable { AddonManifests.get(u) } }
        return pool.invokeAll(tasks, 25, TimeUnit.SECONDS).mapNotNull { f -> runCatching { f.get() }.getOrNull() }
    }

    /**
     * Details of [id] from the installed add-ons that serve `meta` for it, those naming its prefix first. [types] are
     * tried in order (more than one when the title's type isn't known). Blocking.
     */
    fun meta(urls: List<String>, types: List<String>, id: String): CinemetaMeta? {
        val all = manifests(urls)
        for (type in types) {
            val candidates = all.filter { it.supports("meta", type, id) }.sortedByDescending { it.claims("meta", type, id) }
            for (m in candidates) {
                val answer = runCatching {
                    JSONObject(AddonManifests.httpText(m.resourceUrl("meta", type, id), 4 * 1024 * 1024)).optJSONObject("meta")
                }.getOrNull() ?: continue
                return read(answer, type, id) ?: continue
            }
        }
        return null
    }

    /** An add-on's `meta` object, its artwork tried over https. */
    internal fun read(answer: JSONObject, type: String, id: String): CinemetaMeta? {
        val own = answer.optString("type").ifBlank { type }
        val meta = AddonProtocol.parseMeta(answer, own, id) ?: return null
        // A film whose streams are asked under another id (behaviorHints.defaultVideoId).
        val video = answer.optJSONObject("behaviorHints")?.optString("defaultVideoId").orEmpty()
        return meta.copy(
            poster = meta.poster ?: AddonMarketplace.httpsArt(answer.optString("poster")),
            background = meta.background ?: AddonMarketplace.httpsArt(answer.optString("background")),
            videos = if (meta.videos.isEmpty() && video.isNotEmpty() && video != id)
                listOf(CinemetaVideo(video, 0, 0, meta.name, null, "", null)) else meta.videos
        )
    }
}

/** Walks a catalog page by page with `skip`; titles seen before are dropped, and an empty page ends it. */
internal class CatalogPager(private val pageable: Boolean, private val base: Map<String, String> = emptyMap()) {
    private val seen = HashSet<String>()
    private var skip = 0
    var done = false
        private set

    fun extra(): Map<String, String> = if (skip == 0) base else base + ("skip" to skip.toString())

    fun accept(page: AddonMarketplace.CatalogPage): List<AddonMarketplace.AddonCatalogMeta> {
        skip += page.received
        val fresh = page.items.filter { seen.add(it.id) }
        if (!pageable || page.received == 0 || fresh.isEmpty()) done = true
        return fresh
    }
}

/** The installed add-ons in the order the user keeps them; ones not in [order] follow, as they were. */
internal fun orderedAddons(installed: Collection<String>, order: List<String>): LinkedHashSet<String> {
    val out = LinkedHashSet<String>()
    for (u in order) if (u in installed) out.add(u)
    out.addAll(installed.filter { it !in out }.sorted())
    return out
}

/** [url] moved one place up (-1) or down (+1); unchanged at an end. */
internal fun movedAddon(urls: List<String>, url: String, by: Int): List<String> {
    val from = urls.indexOf(url)
    val to = from + by
    if (from < 0 || to !in urls.indices) return urls
    return urls.toMutableList().also { java.util.Collections.swap(it, from, to) }
}

/**
 * Where a source row with sort key [key] goes among rows already listed: before the first one that sorts after it,
 * else at [end]. [keys] holds each listed child's key, or null for children that aren't ranked.
 */
internal fun rankedInsertAt(keys: List<Long?>, key: Long, end: Int): Int {
    for (i in 0 until minOf(end, keys.size)) if ((keys[i] ?: continue) > key) return i
    return end
}

/** Sort key of a source row: the add-on's place in the user's order, after the resolution when sorting by quality. */
internal fun sourceRank(addonIndex: Int, qualityIndex: Int, byQuality: Boolean): Long =
    (if (byQuality) qualityIndex.toLong() else 0L) * 1000L + addonIndex
