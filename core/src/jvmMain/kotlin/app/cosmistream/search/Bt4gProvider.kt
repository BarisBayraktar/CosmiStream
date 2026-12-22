package app.cosmistream.search

import app.cosmistream.net.SafeHttp
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.nio.charset.StandardCharsets

/** Optional BT4G-compatible provider. Failures are contained to this provider. */
class Bt4gProvider(
    baseUrl: String = "https://bt4gprx.com",
    private val http: HttpClient = SafeHttp.newClient()
) : TorrentSearchProvider {

    override val id: String = "bt4g"
    private val normalizedBaseUrl: String =
        SafeHttp.validateHttpUrl(baseUrl).toString().trimEnd('/')

    override suspend fun search(query: String, limit: Int): List<TorrentSearchResult> {
        require(limit > 0) { "limit must be positive" }
        val q = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)
        val req = HttpRequest.newBuilder(URI.create("$normalizedBaseUrl/search?q=$q"))
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .header("User-Agent", "CosmiStream/0.1.0-alpha.11")
            .GET()
            .build()
        val body = SafeHttp.sendString(http, req).body
        return MagnetHtmlParser.parse(body, "BT4G").take(limit)
    }
}
