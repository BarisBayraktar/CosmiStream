package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Which rows Home shows and in what order, per profile (Settings -> Interface -> Home sections). Rows are named by
 * stable ids; add-on catalog rows by a hash of the add-on's address, which can carry a debrid key.
 */
internal object HomeSections {
    /** Pref key base: stored as "home_layout.<profile key>". */
    const val BASE_KEY = "home_layout"

    const val CONTINUE = "continue"
    const val TRAKT = "trakt"
    const val JELLYFIN = "jellyfin"
    const val TOP10 = "top10"
    const val SERIES = "series"
    const val MOVIES = "movies"
    const val DOCS = "docs"
    const val CARTOONS = "cartoons"
    const val SITE_CARTOONS = "siteCartoons"
    const val THEATER = "theater"
    const val ADDON_PREFIX = "addon:"

    /** The rows made of Cinemeta's catalogs; "loading" and "samples" stand where the first of them goes. */
    val CATALOGS = listOf(TOP10, SERIES, MOVIES)

    /** [order] is empty until the user moves a row; [hidden] rows are not built and fetch nothing. */
    data class Layout(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet())

    fun addonId(manifestUrl: String, type: String, catalogId: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(manifestUrl.toByteArray(Charsets.UTF_8))
        val short = hash.take(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        return "$ADDON_PREFIX$short:$type:$catalogId"
    }

    fun defaultOrder(addonIds: List<String>): List<String> =
        listOf(CONTINUE, TRAKT, JELLYFIN) + addonIds.distinct() + CATALOGS + listOf(DOCS, CARTOONS, SITE_CARTOONS, THEATER)

    /**
     * The stored layout. Without one, the older SuperCartoons switch ([superCartoons] false) still hides that row.
     */
    fun parse(stored: String?, superCartoons: Boolean = true): Layout {
        val o = stored?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return Layout(hidden = if (superCartoons) emptySet() else setOf(SITE_CARTOONS))
        fun strings(name: String): List<String> {
            val a = o.optJSONArray(name) ?: return emptyList()
            return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
        }
        return Layout(strings("order").distinct(), strings("hidden").toSet())
    }

    fun encode(layout: Layout): String = JSONObject()
        .put("order", JSONArray(layout.order))
        .put("hidden", JSONArray(layout.hidden.sorted()))
        .toString()

    /**
     * Every id of [saved] and [available] in Home's order. A row the saved order doesn't name (a new add-on's) goes
     * after the row that precedes it by default, else before the one that follows it. Ids that aren't available now
     * (signed out, add-on not answering) keep their place for when they are.
     */
    fun arrange(available: List<String>, saved: List<String>): List<String> {
        val out = saved.distinct().toMutableList()
        if (out.isEmpty()) return available.distinct()
        available.forEachIndexed { i, id ->
            if (id in out) return@forEachIndexed
            val before = (i - 1 downTo 0).firstOrNull { available[it] in out }
            if (before != null) {
                out.add(out.indexOf(available[before]) + 1, id)
            } else {
                val after = (i + 1 until available.size).firstOrNull { available[it] in out }
                if (after != null) out.add(out.indexOf(available[after]), id) else out.add(id)
            }
        }
        return out
    }

    /** [available] as Home orders them, hidden ones included (the settings list). */
    fun listed(available: List<String>, layout: Layout): List<String> {
        val here = available.toHashSet()
        return arrange(available, layout.order).filter { it in here }
    }

    /** The rows Home builds, in order. */
    fun visible(available: List<String>, layout: Layout): List<String> =
        listed(available, layout).filter { it !in layout.hidden }

    /** [id] moved one place up (-1) or down (+1) among the rows now available; unchanged at an end. */
    fun moved(available: List<String>, layout: Layout, id: String, by: Int): Layout {
        val shown = listed(available, layout)
        val from = shown.indexOf(id)
        val to = from + by
        if (from < 0 || to !in shown.indices) return layout
        val all = arrange(available, layout.order).toMutableList()
        java.util.Collections.swap(all, all.indexOf(id), all.indexOf(shown[to]))
        return layout.copy(order = all)
    }

    fun shown(layout: Layout, id: String, show: Boolean): Layout =
        layout.copy(hidden = if (show) layout.hidden - id else layout.hidden + id)

    /** Where a row of [rank] goes among rows with [ranks]: before the first one that comes after it. */
    fun insertAt(ranks: List<Int>, rank: Int): Int {
        val i = ranks.indexOfFirst { it > rank }
        return if (i < 0) ranks.size else i
    }

    /** A TV Home row's place in [order]; fixed rows (billboard, notices) come first. */
    fun rank(order: List<String>, key: String): Int =
        if (key == "loading" || key == "samples") CATALOGS.map { order.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: order.size
        else order.indexOf(key)
}
