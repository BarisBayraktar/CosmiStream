package app.cosmistream.android

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The streaming services that have a title, for the details page. With a TMDB key: those of the user's country (TMDB has
 * them from JustWatch, which has to be named). Without one: the service a series is made for (TVmaze) and the services
 * whose page for the title Wikidata knows, which may not show it in every country. Blocking, never on the main thread.
 */
internal object WatchPlatforms {
    /** [logo] is TMDB's, when it named the service. */
    class Platform(val name: String, val url: String, val logo: String = "") {
        /** The service's own icon from its site, else [logo]; "" when neither is known. */
        val icon: String get() = ICONS[plain(name)] ?: logo
    }
    /** [regional]: for the user's country, from JustWatch. */
    class Found(val platforms: List<Platform>, val regional: Boolean, val note: Boolean = true)

    /** Wikidata property -> service and page. Not Apple TV, Amazon and MUBI: theirs also list what is only sold or described. */
    private val SERVICES = listOf(
        Triple("P1874", "Netflix", "https://www.netflix.com/title/"),
        Triple("P7595", "Disney+", "https://www.disneyplus.com/movies/wd/"),
        Triple("P7596", "Disney+", "https://www.disneyplus.com/series/wp/"),
        Triple("P13902", "Disney+", "https://www.disneyplus.com/browse/"),
        Triple("P8298", "HBO Max", "https://play.hbomax.com/"),
        Triple("P6466", "Hulu", "https://www.hulu.com/movie/"),
        Triple("P6467", "Hulu", "https://www.hulu.com/series/"),
        Triple("P11330", "Crunchyroll", "https://www.crunchyroll.com/series/"),
        Triple("P13147", "Paramount+", "https://www.paramountplus.com/shows/video/"),
        Triple("P11815", "Peacock", "https://www.peacocktv.com/stream-"),
    )
    /** By [plain] name. Loaded from the services when shown, so none are shipped with the app; one that moved just isn't shown. */
    private val ICONS = mapOf(
        "netflix" to "https://assets.nflxext.com/us/ffe/siteui/common/icons/nficon2016.png",
        "disney+" to "https://static-assets.bamgrid.com/product/disneyplus/favicons/disPlus-favicon-180x180.7d56f648dc95f591721935193bc827cb.png",
        "hbomax" to "https://www.hbomax.com/dotcom/img/hbomax/apple-touch-icon.png",
        "max" to "https://www.hbomax.com/dotcom/img/hbomax/apple-touch-icon.png",
        "hulu" to "https://assetshuluimcom-a.akamaihd.net/h3o/icons/favicon.ico.png",
        "crunchyroll" to "https://www.crunchyroll.com/build/assets/img/favicons/apple-touch-icon-v2-114x114.png",
        "paramount+" to "https://www.paramountplus.com/favicon.ico",
        "peacock" to "https://www.peacocktv.com/static/toolkit/0.53.0/peacock/favicons/apple-touch-icon_180x180.png",
        "tabii" to "https://www.tabii.com/favicon.ico",
        "primevideo" to "https://m.media-amazon.com/images/G/01/digital/video/DVUI/favicons/favicon-196x196.png",
        "amazonprimevideo" to "https://m.media-amazon.com/images/G/01/digital/video/DVUI/favicons/favicon-196x196.png",
        "appletv" to "https://tv.apple.com/assets/favicon/favicon-180.png",
        "appletv+" to "https://tv.apple.com/assets/favicon/favicon-180.png",
        "gain" to "https://www.gain.tv/apple-touch-icon.png",
        "exxen" to "https://www.exxen.com/favicon.png",
        "tod" to "https://www.todtv.com.tr/favicon.ico",
        "puhutv" to "https://img-puhutv.mncdn.com/assets/android-icon-192x192.png",
        "mubi" to "https://mubi.com/apple-touch-icon.png",
        "youtube" to "https://www.youtube.com/img/desktop/yt_1200.png",
        "dailymotion" to "https://static.neon-ssr.dailymotion.com/neon-user-ssr/static/favicons/android-icon-192x192.12ce02f3a914dc2f3d6d.png",
        "odysee" to "https://odysee.com/public/favicon_128.png",
        "broadwayhd" to "https://static.diceplatform.com/prod/original/dce.bhd/settings/Web_48x48.XdWQS.png",
        "nationaltheatreathome" to "https://dr56wvhu2c8zo.cloudfront.net/na316/assets/5244fe5d-552e-4791-beb6-a7da3121b8a9.png",
        "marqueetv" to "https://marquee.tv/images/favicon.ico",
        "globeplayer" to "https://player.shakespearesglobe.com/static/favicon/apple-touch-icon.59f504dfebda.png",
        "digitaltheatre" to "https://www.digitaltheatre.com/static/favicon/dtheatre/apple-touch-icon.png",
        "metoperaondemand" to "https://ondemand.metopera.org/favicon.ico",
        "royalballetandoperastream" to "https://static.roh.org.uk/images/favicons_rbo/apple-touch-icon.png",
        "glyndebourneencore" to "https://www.glyndebourne.com/wp-content/themes/glyndebourne/images/favicon/apple-touch-icon.png",
        "operavision" to "https://operavision.eu/sites/default/files/favicons/apple-touch-icon.png",
        "medicitv" to "https://www.medici.tv/favicon.ico",
        "stage+" to "https://www.stage-plus.com/apple-touch-icon.png",
    )
    private val VALUE = Regex("[A-Za-z0-9:._/-]{1,160}")
    private const val MAX = 8
    private val cache = ConcurrentHashMap<String, Found>()

    /** [region] is the country, ISO 3166-1 ("TR"); [lang] that of the page to open. */
    fun find(imdbId: String, series: Boolean, tmdbKey: String, region: String, lang: String, title: String = "", year: Int = 0): Found {
        val key = "$imdbId|$region|$lang|${tmdbKey.isNotBlank()}"
        cache[key]?.let { return it }
        val known = fromWikidata(imdbId)
        val home = if (series) HomeTitles.platform(imdbId, lang) else null
        val stage = if (series) null else StagePlatforms.find(title, year)
        val pages = listOfNotNull(home, stage) + known.orEmpty()
        val local = if (region.isEmpty()) null else DetailsExtras.watchProviders(tmdbKey, imdbId, series, region)
        val found = if (!local.isNullOrEmpty()) Found(merge(local.map { p -> pages.firstOrNull { same(it.name, p.name) } ?: p } + listOfNotNull(stage)), true)
            else Found(merge(pages), false)
        if (known != null && (tmdbKey.isBlank() || local != null)) cache[key] = found // else something was unreachable
        return found
    }

    /** "Netflix Standard with Ads" and "Netflix" are one service. */
    internal fun same(a: String, b: String): Boolean = plain(a) == plain(b)

    internal fun plain(name: String): String = name.lowercase(Locale.ROOT)
        .replace(Regex("""\b(standard|basic|premium|essential)?\s*with ads\b"""), "").replace("plus", "+")
        .filter { it.isLetterOrDigit() || it == '+' }

    internal fun merge(all: List<Platform>): List<Platform> {
        val out = ArrayList<Platform>()
        for (p in all) if (p.name.isNotBlank() && out.none { same(it.name, p.name) }) out += p
        return out.take(MAX)
    }

    private fun fromWikidata(imdbId: String): List<Platform>? {
        if (!Regex("""tt\d+""").matches(imdbId)) return emptyList()
        val rows = MultiLangTitles.query("SELECT ?p ?v WHERE { ?item wdt:P345 \"$imdbId\" . VALUES (?p ?d) { " +
            SERVICES.joinToString(" ") { "(\"${it.first}\" wdt:${it.first})" } + " } ?item ?d ?v . }") ?: return null
        return SERVICES.mapNotNull { (property, name, page) ->
            rows.firstOrNull { it["p"] == property }?.get("v")?.takeIf { VALUE.matches(it) }?.let { Platform(name, page + it) }
        }
    }
}
