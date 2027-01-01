package app.cosmistream.android

import java.util.concurrent.ConcurrentHashMap

/**
 * Episode plots by episode number, where Cinemeta has none or only English: in the metadata language from the series'
 * tabii page or TMDB (with a key), else TVmaze's English ones. Blocking, never on the main thread.
 */
internal object EpisodePlots {
    /** [local] replace Cinemeta's; [english] are for the episodes it has nothing for. */
    class Season(val local: Map<Int, String>, val english: Map<Int, String>) {
        fun of(episode: Int, cinemeta: String): String = local[episode] ?: cinemeta.ifBlank { english[episode].orEmpty() }
    }

    private val seasons = ConcurrentHashMap<String, Season>()

    fun key(imdbId: String, season: Int, lang: String): String = "$imdbId|$season|$lang"
    fun cached(key: String): Season? = seasons[key]

    fun load(imdbId: String, season: Int, lang: String, tmdbKey: String): Season {
        val key = key(imdbId, season, lang)
        seasons[key]?.let { return it }
        val l = MultiLangTitles.normalizeLang(lang)
        val local = if (l.isEmpty() || l == "en") emptyMap() else HomeTitles.episodePlots(imdbId, season, l)
            .ifEmpty { DetailsExtras.episodePlots(tmdbKey, imdbId, season, lang).filterValues { !WikiSummaries.looksEnglish(it) } }
        val english = if (local.isEmpty()) HomeTitles.englishEpisodePlots(imdbId, season) else emptyMap()
        val found = Season(local, english)
        if (local.isNotEmpty() || english.isNotEmpty()) seasons[key] = found
        return found
    }
}
