package app.cosmistream.search

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal object MagnetHtmlParser {
    private val magnet = Regex("""magnet:\?[^"'<> \t\r\n]+""", RegexOption.IGNORE_CASE)
    private val hash = Regex("""xt=urn:btih:([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})""", RegexOption.IGNORE_CASE)
    private val dn = Regex("""(?:[?&]dn=)([^&]+)""", RegexOption.IGNORE_CASE)

    fun parse(html: String, source: String): List<TorrentSearchResult> =
        magnet.findAll(html).map { m ->
            val uri = sanitizeMagnet(decodeHtmlAmpersands(m.value))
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

    /**
     * Keeps only well-understood magnet parameters. Untrusted page content must not be able to make
     * the torrent engine fetch arbitrary URLs: `ws=` (web seeds), `x.pe=` (peer addresses), `xs=` /
     * `as=` (exact/acceptable sources) and anything unknown are dropped; `tr=` trackers are kept only
     * with an http(s)/udp scheme.
     */
    internal fun sanitizeMagnet(magnetUri: String): String {
        val query = magnetUri.substringAfter('?', "")
        val kept = query.split('&').filter { it.isNotEmpty() }.filter { param ->
            val key = param.substringBefore('=').lowercase()
            val value = param.substringAfter('=', "")
            when (key) {
                "xt", "dn", "xl", "kt", "so" -> true
                "tr" -> {
                    val decoded = runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8) }
                        .getOrNull()?.trim()?.lowercase() ?: return@filter false
                    decoded.none { it == '\r' || it == '\n' || it == '\u0000' } &&
                        (decoded.startsWith("http://") || decoded.startsWith("https://") ||
                            decoded.startsWith("udp://"))
                }
                else -> false
            }
        }
        return "magnet:?" + kept.joinToString("&")
    }

    private fun decodeHtmlAmpersands(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&#38;", "&")
            .replace("&#x26;", "&", ignoreCase = true)
}
