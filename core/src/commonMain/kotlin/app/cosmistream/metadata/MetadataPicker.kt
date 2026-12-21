package app.cosmistream.metadata

import kotlinx.serialization.Serializable

/**
 * Nuvio-inspired Metadata Provider Picker & Enrichment configuration.
 *
 * Allows users to pick primary and fallback metadata providers (Cinemeta, TMDB, TVDB,
 * AniList, or external Stremio/AIO metadata add-ons), configure localization & artwork
 * fallback, and optionally enrich titles with MDBList multi-source ratings or RPDB posters.
 */
@Serializable
enum class MetadataProvider(val displayName: String, val requiresApiKey: Boolean = false) {
    TMDB("TMDB (The Movie Database)", requiresApiKey = false),
    CINEMETA("Cinemeta (Stremio Default)", requiresApiKey = false),
    TVDB("TheTVDB", requiresApiKey = true),
    ANILIST("AniList (Anime)", requiresApiKey = false),
    ADDON_NATIVE("AIO / Add-on Native Metadata", requiresApiKey = false)
}

@Serializable
enum class ArtworkProvider(val displayName: String, val requiresApiKey: Boolean = false) {
    PRIMARY_PROVIDER("Match Primary Metadata", false),
    TMDB("TMDB Artwork", false),
    RPDB("RatingPosterDB (RPDB)", true),
    FANART_TV("Fanart.tv", true)
}

@Serializable
data class MetadataPickerConfig(
    val primaryMovieProvider: MetadataProvider = MetadataProvider.TMDB,
    val primarySeriesProvider: MetadataProvider = MetadataProvider.TMDB,
    val primaryAnimeProvider: MetadataProvider = MetadataProvider.ANILIST,
    val fallbackOrder: List<MetadataProvider> = listOf(
        MetadataProvider.TMDB,
        MetadataProvider.CINEMETA,
        MetadataProvider.TVDB,
        MetadataProvider.ADDON_NATIVE
    ),
    val languageTag: String = "en-US",
    val fallbackToOriginalLanguageArtwork: Boolean = true,
    val tmdbEnrichmentEnabled: Boolean = true,
    val tmdbApiKey: String = "",
    val tvdbApiKey: String = "",
    val mdblistRatingsEnabled: Boolean = true,
    val mdblistApiKey: String = "",
    val artworkProvider: ArtworkProvider = ArtworkProvider.PRIMARY_PROVIDER,
    val rpdbApiKey: String = "",
    val preferEpisodeRatings: Boolean = true,
    val perTitleOverrides: Map<String, MetadataProvider> = emptyMap()
) {
    init {
        require(languageTag.isNotBlank()) { "languageTag must not be blank" }
    }

    /**
     * Resolves the ordered provider chain for a given media item, honoring any per-title
     * override first, then the media-type primary provider, followed by unique fallbacks.
     */
    fun providerChainFor(mediaId: String, mediaType: String, isAnime: Boolean = false): List<MetadataProvider> {
        val ordered = LinkedHashSet<MetadataProvider>()
        perTitleOverrides[mediaId]?.let { ordered.add(it) }
        val primary = when {
            isAnime -> primaryAnimeProvider
            mediaType.equals("series", ignoreCase = true) || mediaType.equals("tv", ignoreCase = true) -> primarySeriesProvider
            else -> primaryMovieProvider
        }
        ordered.add(primary)
        ordered.addAll(fallbackOrder)
        return ordered.toList()
    }

    fun withTitleOverride(mediaId: String, provider: MetadataProvider?): MetadataPickerConfig {
        val next = perTitleOverrides.toMutableMap()
        if (provider == null) next.remove(mediaId) else next[mediaId] = provider
        return copy(perTitleOverrides = next)
    }
}

@Serializable
data class ExternalRatings(
    val imdb: Double? = null,
    val tmdb: Double? = null,
    val rottenTomatoes: Int? = null,
    val metacritic: Int? = null,
    val trakt: Double? = null
)

@Serializable
data class ResolvedMetadata(
    val mediaId: String,
    val provider: MetadataProvider,
    val languageTag: String,
    val title: String,
    val synopsis: String,
    val genres: List<String> = emptyList(),
    val ratings: ExternalRatings = ExternalRatings(),
    val posterUrl: String? = null,
    val backdropUrl: String? = null
)

interface MetadataSourceAdapter {
    val provider: MetadataProvider
    suspend fun fetch(mediaId: String, mediaType: String, languageTag: String): ResolvedMetadata?
}

/**
 * Executes metadata resolution across the user's chosen priority chain, isolating provider
 * failures and optionally merging MDBList ratings.
 */
class MetadataResolver(
    private val adapters: List<MetadataSourceAdapter>
) {
    private val byProvider = adapters.associateBy { it.provider }

    suspend fun resolve(
        mediaId: String,
        mediaType: String,
        config: MetadataPickerConfig,
        isAnime: Boolean = false
    ): ResolvedMetadata? {
        val chain = config.providerChainFor(mediaId, mediaType, isAnime)
        for (provider in chain) {
            val adapter = byProvider[provider] ?: continue
            val result = runCatching {
                adapter.fetch(mediaId, mediaType, config.languageTag)
            }.getOrNull()
            if (result != null) {
                return result
            }
        }
        return null
    }
}
