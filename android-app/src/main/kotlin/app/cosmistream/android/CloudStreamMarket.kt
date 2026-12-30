package app.cosmistream.android

import app.cosmistream.android.cs.CsRepos
import java.net.URL
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * CloudStream plugins as the Marketplace lists them: the user's enabled repositories plus CloudStream's own official
 * list, merged by internal name. The official list is only searched; it isn't added to the user's repositories.
 */
internal object CloudStreamMarket {
    const val OFFICIAL_URL = "https://raw.githubusercontent.com/recloudstream/extensions/builds/plugins.json"
    const val OFFICIAL_NAME = "CloudStream"

    data class Source(val name: String, val lists: List<String>, val official: Boolean = false)

    class Item(val plugin: CsRepos.Plugin, val official: Boolean) {
        val key: String = plugin.internalName.lowercase(Locale.ROOT)

        /** Everything the search box looks in, lower-cased once; a query can't span two fields. */
        val haystack: String = (listOf(plugin.name, plugin.internalName, plugin.description, plugin.repoName, plugin.language) +
            plugin.tvTypes).joinToString("\n").lowercase(Locale.ROOT)
    }

    /** [failed] names the sources with a list that couldn't be read. */
    class Result(val items: List<Item>, val failed: List<String>)

    /** The user's enabled repositories first (they win duplicates), then the official list. */
    fun sources(repos: List<CsRepos.Repo>): List<Source> =
        repos.filter { it.enabled }.map { Source(it.name, it.pluginLists) } +
            Source(OFFICIAL_NAME, listOf(OFFICIAL_URL), official = true)

    /** Fetches every list of every source; one that fails doesn't hide the others. Blocking. */
    fun load(
        sources: List<Source>,
        installed: List<CsRepos.Plugin>,
        fetch: (url: String, repoName: String) -> List<CsRepos.Plugin> = CsRepos::fetchPluginList,
    ): Result {
        // Official is a matter of which list a plugin is in; its download link can be dressed up to look like one.
        val jobs = sources.flatMap { source ->
            source.lists.map { url -> source.copy(official = source.official || url == OFFICIAL_URL) to url }
        }
        if (jobs.isEmpty()) return Result(emptyList(), emptyList())
        val pool = Executors.newFixedThreadPool(minOf(4, jobs.size), BgThreads.factory("cloudstream-market"))
        val done = try {
            pool.invokeAll(jobs.map { (source, url) ->
                Callable { source to runCatching { fetch(url, source.name) }.getOrNull() }
            }).map { it.get() }
        } finally {
            pool.shutdown()
        }
        return Result(
            merge(done.mapNotNull { (source, plugins) -> plugins?.let { source to it } }, installed),
            done.filter { it.second == null }.map { it.first.name }.distinct()
        )
    }

    /**
     * One entry per internal name, from the first source that lists it. An installed plugin keeps the entry of the
     * source it came from, so its update isn't hidden behind another repository's plugin of the same name.
     */
    fun merge(lists: List<Pair<Source, List<CsRepos.Plugin>>>, installed: List<CsRepos.Plugin>): List<Item> {
        val mine = installed.associateBy { it.internalName.lowercase(Locale.ROOT) }
        val out = LinkedHashMap<String, Item>()
        for ((source, plugins) in lists) {
            for (p in plugins) {
                val item = Item(p, source.official && !hasDotSegments(p.url))
                val current = out[item.key]
                val own = mine[item.key]
                if (current == null || (own != null && sameSource(p, own) && !sameSource(current.plugin, own))) {
                    out[item.key] = item
                }
            }
        }
        return out.values.toList()
    }

    /**
     * Same author: the download links are in the same folder of the same server. Never the repository's name, which
     * its own repo.json picks (and direct plugin lists are all named after their host).
     */
    fun sameSource(a: CsRepos.Plugin, b: CsRepos.Plugin): Boolean {
        val folder = folderOf(a.url) ?: return false
        return folder == folderOf(b.url)
    }

    /** "https://host:443/dir", or null when there's no folder or the link can't be trusted to mean what it says. */
    private fun folderOf(link: String): String? {
        if (hasDotSegments(link)) return null
        val url = runCatching { URL(link) }.getOrNull() ?: return null
        val folder = url.path.substringBeforeLast('/', "")
        if (url.host.isEmpty() || folder.isEmpty()) return null
        val port = if (url.port == -1) url.defaultPort else url.port
        return url.protocol.lowercase(Locale.ROOT) + "://" + url.host.lowercase(Locale.ROOT) + ":" + port + folder
    }

    /** "." or ".." in the path, also percent-encoded: the server would answer from another folder. */
    private fun hasDotSegments(link: String): Boolean {
        val path = link.substringBefore('?').substringBefore('#')
            .replace("%2e", ".", ignoreCase = true).replace("%2f", "/", ignoreCase = true).replace('\\', '/')
        return path.split('/').any { it == "." || it == ".." }
    }

    /**
     * A newer version from where [installed] came from. Version numbers of different repositories are unrelated, and
     * "updating" across them would swap in another author's code.
     */
    fun updateAvailable(catalog: CsRepos.Plugin, installed: CsRepos.Plugin?): Boolean =
        installed != null && catalog.version > installed.version && sameSource(catalog, installed)

    /** [query] is matched as typed (any case); [filter] is one of the Marketplace's type chips. */
    fun matches(item: Item, query: String, filter: String): Boolean {
        val types = item.plugin.tvTypes.map { it.lowercase(Locale.ROOT) }
        val typeOk = when (filter.lowercase(Locale.ROOT)) {
            "all", "cloudstream", "stream" -> true
            "movie" -> types.any { "movie" in it }
            "series" -> types.any { "series" in it || "drama" in it }
            "tv" -> "live" in types
            "anime" -> types.any { "anime" in it || it == "ova" }
            else -> false
        }
        if (!typeOk) return false
        val q = query.trim().lowercase(Locale.ROOT)
        return q.isEmpty() || item.haystack.contains(q)
    }

    /** Alternates the two lists, so neither catalog is buried under thousands of the other's entries. */
    fun <T> interleave(a: List<T>, b: List<T>): List<T> {
        val out = ArrayList<T>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) {
            if (i < a.size) out.add(a[i])
            if (i < b.size) out.add(b[i])
        }
        return out
    }
}
