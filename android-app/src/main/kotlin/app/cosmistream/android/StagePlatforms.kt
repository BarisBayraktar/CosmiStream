package app.cosmistream.android

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The theater, opera and ballet streaming services: a row of them on the Theater page, and, for a filmed stage
 * production, its page on those that publish their catalog as a sitemap. Blocking lookups, never on the main thread.
 */
internal object StagePlatforms {
    val SERVICES = listOf(
        WatchPlatforms.Platform("BroadwayHD", "https://www.broadwayhd.com/"),
        WatchPlatforms.Platform("National Theatre at Home", "https://www.ntathome.com/"),
        WatchPlatforms.Platform("Marquee TV", "https://marquee.tv/"),
        WatchPlatforms.Platform("Globe Player", "https://player.shakespearesglobe.com/"),
        WatchPlatforms.Platform("Digital Theatre", "https://www.digitaltheatre.com/"),
        WatchPlatforms.Platform("Met Opera on Demand", "https://ondemand.metopera.org/"),
        WatchPlatforms.Platform("Royal Ballet and Opera Stream", "https://www.rbo.org.uk/stream"),
        WatchPlatforms.Platform("Glyndebourne Encore", "https://www.glyndebourne.com/encore/"),
        WatchPlatforms.Platform("OperaVision", "https://operavision.eu/"),
        WatchPlatforms.Platform("medici.tv", "https://www.medici.tv/en"),
        WatchPlatforms.Platform("STAGE+", "https://www.stage-plus.com/"),
    )

    internal const val NATIONAL = "National Theatre at Home"
    internal const val GLOBE = "Globe Player"
    internal const val MARQUEE = "Marquee TV"

    /** A release series: how its titles begin, the service that has it, and what the service's page names say of it. */
    private class Label(start: String, val service: String, vararg val marks: String) {
        val title = Regex("^(?:$start)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
    }
    private val LABELS = listOf(
        Label("National Theatre Live|NT Live", NATIONAL),
        Label("Globe on Screen|Shakespeare's Globe(?: Theatre)?", GLOBE),
        Label("Matthew Bourne's", MARQUEE, "matthew-bournes"),
        Label("RSC Live|Royal Shakespeare Company", MARQUEE, "royal-shakespeare-company", "rsc"),
        Label("Royal Opera House|(?:The )?Royal Ballet", MARQUEE, "royal-ballet", "royal-opera"),
        Label("English National Ballet", MARQUEE, "english-national-ballet"),
        Label("Glyndebourne", MARQUEE, "glyndebourne"),
    )
    private val SITEMAPS = mapOf(
        NATIONAL to ("https://www.ntathome.com/sitemap.xml" to "https://www.ntathome.com/"),
        GLOBE to ("https://player.shakespearesglobe.com/sitemap.xml" to "https://player.shakespearesglobe.com/productions/"),
        MARQUEE to ("https://marquee.tv/server-sitemap.xml" to "https://marquee.tv/videos/"),
    )
    /** Pages about a production rather than the production. */
    private val EXTRAS = setOf("interview", "interviews", "rehearsal", "rehearsals", "trailer", "bts", "making", "qa", "behind",
        "scenes", "uncovered", "talk", "talks", "introduction", "insight", "documentary", "excerpt", "clip", "extract", "highlights", "webinars")
    private val catalogs = ConcurrentHashMap<String, List<String>>()

    fun find(title: String, year: Int): WatchPlatforms.Platform? {
        val clean = title.replace('\u2019', '\'').trim()
        for (label in LABELS) {
            val name = label.title.find(clean)?.groupValues?.get(1) ?: continue
            val page = match(label.service, label.marks.toList(), name, year, catalog(label.service) ?: return null) ?: return null
            return WatchPlatforms.Platform(label.service, SITEMAPS.getValue(label.service).second + page)
        }
        return null
    }

    /** The page name of the production [name] among a service's [pages], or null when none is surely it. */
    internal fun match(service: String, marks: List<String>, name: String, year: Int, pages: List<String>): String? {
        val slug = slug(name)
        if (slug.isEmpty()) return null
        return when (service) {
            NATIONAL -> pages.firstOrNull { it == slug } ?: pages.firstOrNull { it.startsWith("$slug-with-") }
            // Each staging has its year; the film came out in that year or soon after.
            GLOBE -> (0..2).firstNotNullOfOrNull { back -> pages.firstOrNull { it == "$slug-${year - back}" } }
            else -> {
                val words = slug.split('-').filter { it != "the" }
                pages.filter { page ->
                    val have = page.split('-')
                    marks.any { "-$page-".contains("-$it-") } && have.containsAll(words) && have.none { it in EXTRAS || EPISODE.matches(it) } &&
                        have.mapNotNull { y -> y.takeIf { YEAR.matches(it) }?.toInt() }.all { year <= 0 || it in year - 2..year + 1 }
                }.minByOrNull { it.length }
            }
        }
    }

    private val EPISODE = Regex("""s\d+e\d+""")
    private val YEAR = Regex("""(?:19|20)\d\d""")

    internal fun slug(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("""[\p{M}'\u2019]"""), "").replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun catalog(service: String): List<String>? {
        catalogs[service]?.let { return it }
        val (sitemap, base) = SITEMAPS.getValue(service)
        return pageNames(HomeTitles.get(sitemap) ?: return null, base).also { if (it.isNotEmpty()) catalogs[service] = it }
    }

    /** The one-part page names below [base] in a sitemap. */
    internal fun pageNames(xml: String, base: String): List<String> {
        val out = ArrayList<String>()
        val open = "<loc>$base"
        var at = xml.indexOf(open)
        while (at >= 0) {
            val end = xml.indexOf('<', at + open.length)
            if (end < 0) break
            val name = xml.substring(at + open.length, end).trim().trimEnd('/')
            if (name.isNotEmpty() && name.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) out += name
            at = xml.indexOf(open, end)
        }
        return out
    }
}
