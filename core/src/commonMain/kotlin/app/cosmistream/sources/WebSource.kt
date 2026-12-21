package app.cosmistream.sources

import kotlinx.serialization.Serializable

/**
 * Profile-scoped HTTPS web & open-media source entries (documentaries, live webcams,
 * free public TV directories, or user-added personal media sites).
 *
 * CosmiStream does not bundle scrapers for unauthorized streaming sites; users may manage
 * their own HTTPS web sources locally.
 */
@Serializable
data class WebSource(
    val id: String,
    val name: String,
    val url: String,
    val category: String,
    val description: String,
    val builtIn: Boolean = false
) {
    init {
        require(id.isNotBlank()) { "WebSource id must not be blank" }
        require(name.isNotBlank()) { "WebSource name must not be blank" }
        require(isValidHttpsUrl(url)) { "WebSource url must be a valid https:// URL: $url" }
    }

    companion object {
        private val HTTPS_REGEX = Regex("""^https://[A-Za-z0-9.-]+\.[A-Za-z]{2,}(/.*)?$""")

        fun isValidHttpsUrl(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.length > 2048 || trimmed.any { it.isISOControl() || it.isWhitespace() }) return false
            return HTTPS_REGEX.matches(trimmed)
        }

        val BUILT_IN_OPEN_SOURCES: List<WebSource> = listOf(
            WebSource(
                id = "open.ihavenotv",
                name = "IHavenoTV",
                url = "https://ihavenotv.com/",
                category = "Documentaries",
                description = "Curated free online documentaries covering science, history, nature, and culture.",
                builtIn = true
            ),
            WebSource(
                id = "open.famelack",
                name = "Famelack",
                url = "https://famelack.com/",
                category = "Live TV & Webcams",
                description = "Free global live television streams, news broadcasts, radio, and public webcams.",
                builtIn = true
            ),
            WebSource(
                id = "open.uflix",
                name = "uflix.cc",
                url = "https://uflix.cc/",
                category = "Movies & Series",
                description = "Free ad-supported movies and TV series with multi-language support.",
                builtIn = true
            ),
            WebSource(
                id = "open.dizilla",
                name = "dizilla.so",
                url = "https://dizilla.so/",
                category = "Movies & Series",
                description = "Free ad-supported movies and TV series with multi-language support.",
                builtIn = true
            ),
            WebSource(
                id = "open.supercartoons",
                name = "supercartoons.net",
                url = "https://supercartoons.net/",
                category = "Cartoons & Kids",
                description = "Free ad-supported cartoons and kids' content with multi-language support.",
                builtIn = true
            )
        )
    }
}
