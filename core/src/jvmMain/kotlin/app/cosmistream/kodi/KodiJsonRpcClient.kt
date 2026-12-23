package app.cosmistream.kodi

import app.cosmistream.net.SafeHttp
import app.cosmistream.net.UrlPolicy
import app.cosmistream.player.StreamResolver
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

class KodiJsonRpcClient(
    endpoint: String,
    private val user: String? = null,
    private val pass: String? = null,
    private val http: HttpClient = SafeHttp.newClient()
) : KodiGateway {

    private val endpointUri = SafeHttp.validateHttpUrl(endpoint)
    private val requestId = AtomicInteger(0)

    private suspend fun call(method: String, params: JsonElement = JsonObject(emptyMap())): String {
        val body = buildRpcPayload(method, params, requestId.incrementAndGet())
        val rb = HttpRequest.newBuilder(endpointUri)
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .header("Content-Type", "application/json")
        if (user != null) {
            val creds = "$user:${pass ?: ""}".toByteArray(StandardCharsets.UTF_8)
            rb.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(creds))
        }
        val req = rb.POST(HttpRequest.BodyPublishers.ofString(body)).build()
        // Kodi is a user-configured LAN service; never follow redirects so Basic credentials
        // cannot be forwarded to another host.
        return SafeHttp.sendString(http, req, policy = UrlPolicy.USER_LAN_NO_REDIRECTS).body
    }

    override suspend fun ping(): Boolean =
        call("JSONRPC.Ping").contains("pong", ignoreCase = true)

    override suspend fun moviesJson(): String = call(
        "VideoLibrary.GetMovies",
        buildJsonObject {
            put(
                "properties",
                JsonArray(listOf("title", "year", "playcount", "resume").map(::JsonPrimitive))
            )
        }
    )

    override suspend fun episodesJson(): String = call(
        "VideoLibrary.GetEpisodes",
        buildJsonObject {
            put(
                "properties",
                JsonArray(
                    listOf("title", "showtitle", "season", "episode", "resume").map(::JsonPrimitive)
                )
            )
        }
    )

    override suspend fun open(url: String) {
        val safeUrl = StreamResolver.validateStreamUrl(url)
        call(
            "Player.Open",
            buildJsonObject {
                put(
                    "item",
                    buildJsonObject {
                        put("file", safeUrl)
                    }
                )
            }
        )
    }

    internal companion object {
        fun buildRpcPayload(method: String, params: JsonElement, id: Int): String =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", method)
                put("params", params)
                put("id", id)
            }.toString()
    }
}
