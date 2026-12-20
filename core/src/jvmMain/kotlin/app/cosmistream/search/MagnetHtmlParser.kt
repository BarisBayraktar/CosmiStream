package app.cosmistream.search

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal object MagnetHtmlParser {
    private val magnet = Regex("""magnet:\?[^"'<> \t\r\n]+""", RegexOption.IGNORE_CASE)
    private val hash = Regex("""xt=urn:btih:([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})""", RegexOption.IGNORE_CASE)
    private val dn = Regex("""(?:[?&]dn=)([^&]+)""", RegexOption.IGNORE_CASE)

    fun parse(html: String, source: String): List<TorrentSearchResult> =
        magnet.findAll(html).map { m ->
            val uri = decodeHtmlAmpersands(m.value)
            val infoHash = hash.find(uri)?.groupValues?.get(1)?.lowercase()
            val rawName = dn.find(uri)?.groupValues?.get(1)
            val title = rawName?.let {
                runCatching { URLDecoder.decode(it, StandardCharsets.UTF_8) }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: infoHash ?: "Torrent"
            TorrentSearchResult(
                title = title,
                infoHash = infoHash,
                magnet = uri,
                sizeBytes = null,
                seeders = null,
                leechers = null,
                source = source
            )
        }.distinctBy { it.infoHash ?: it.magnet }.toList()

    private fun decodeHtmlAmpersands(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&#38;", "&")
            .replace("&#x26;", "&", ignoreCase = true)
}
