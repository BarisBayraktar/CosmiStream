package app.cosmistream.metadata

import app.cosmistream.sources.WebSource
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MetadataPickerTest {

    @Test
    fun providerChainHonorsPerTitleOverrideAndDeduplicatesFallbacks() {
        val config = MetadataPickerConfig(
            primaryMovieProvider = MetadataProvider.TMDB,
            primarySeriesProvider = MetadataProvider.CINEMETA,
            fallbackOrder = listOf(MetadataProvider.TMDB, MetadataProvider.CINEMETA, MetadataProvider.TVDB)
        ).withTitleOverride("tt1727587", MetadataProvider.TVDB)

        assertEquals(
            listOf(MetadataProvider.TVDB, MetadataProvider.CINEMETA, MetadataProvider.TMDB),
            config.providerChainFor("tt1727587", "series")
        )
        assertEquals(
            listOf(MetadataProvider.TMDB, MetadataProvider.CINEMETA, MetadataProvider.TVDB),
            config.providerChainFor("tt2285752", "movie")
        )
        assertEquals(
            listOf(MetadataProvider.ANILIST, MetadataProvider.TMDB, MetadataProvider.CINEMETA, MetadataProvider.TVDB),
            config.providerChainFor("mal:1", "series", isAnime = true)
        )
    }

    @Test
    fun resolverFallsBackWhenPrimaryAdapterFails() = runTest {
        val failingTmdb = object : MetadataSourceAdapter {
            override val provider = MetadataProvider.TMDB
            override suspend fun fetch(mediaId: String, mediaType: String, languageTag: String): ResolvedMetadata? {
                throw IllegalStateException("TMDB timeout")
            }
        }
        val workingCinemeta = object : MetadataSourceAdapter {
            override val provider = MetadataProvider.CINEMETA
            override suspend fun fetch(mediaId: String, mediaType: String, languageTag: String): ResolvedMetadata {
                return ResolvedMetadata(
                    mediaId = mediaId,
                    provider = provider,
                    languageTag = languageTag,
                    title = "Sintel",
                    synopsis = "Fallback synopsis",
                    ratings = ExternalRatings(imdb = 8.9)
                )
            }
        }

        val resolver = MetadataResolver(listOf(failingTmdb, workingCinemeta))
        val resolved = resolver.resolve("tt1727587", "series", MetadataPickerConfig(languageTag = "tr-TR"))
        assertNotNull(resolved)
        assertEquals(MetadataProvider.CINEMETA, resolved.provider)
        assertEquals("tr-TR", resolved.languageTag)
    }

    @Test
    fun webSourceValidatesHttpsAndIncludesOpenBuiltIns() {
        assertTrue(WebSource.BUILT_IN_OPEN_SOURCES.any { it.url == "https://ihavenotv.com/" })
        assertTrue(WebSource.BUILT_IN_OPEN_SOURCES.any { it.url == "https://famelack.com/" })
        assertFailsWith<IllegalArgumentException> {
            WebSource("bad", "Bad", "http://example.com/", "Other", "Insecure")
        }
        assertFailsWith<IllegalArgumentException> {
            WebSource("bad2", "Bad2", "javascript:alert(1)", "Other", "XSS")
        }
    }
}
