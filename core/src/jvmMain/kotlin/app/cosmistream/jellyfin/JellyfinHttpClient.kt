package app.cosmistream.jellyfin

import app.cosmistream.model.MediaId
import app.cosmistream.model.MediaItem
import app.cosmistream.model.MediaType
import app.cosmistream.net.SafeHttp
import app.cosmistream.net.UrlPolicy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest

class JellyfinHttpClient(
    clientName: String = "CosmiStream",
    deviceId: String,
    private val http: HttpClient = SafeHttp.newClient()
) : JellyfinGateway {

    private val safeClientName = SafeHttp.sanitizeQuotedHeaderParam(clientName, "Client")
    private val safeDeviceId = SafeHttp.sanitizeQuotedHeaderParam(deviceId, "DeviceId")

    @Volatile
    private var server: String = ""

    @Volatile
    private var token: String? = null

    @Volatile
    private var userId: String? = null

    private fun req(path: String): HttpRequest.Builder {
        require(server.isNotBlank()) { "Jellyfin server is not configured" }
        val tokenPart = token?.let {
            val safeTok = SafeHttp.sanitizeQuotedHeaderParam(it, "Token")
            ", Token=\"$safeTok\""
        } ?: ""
        return HttpRequest.newBuilder(URI.create(server + path))
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .header(
                "Authorization",
                "MediaBrowser Client=\"$safeClientName\", Device=\"CosmiStream\", DeviceId=\"$safeDeviceId\", Version=\"0.1\"$tokenPart"
            )
    }

    override suspend fun authenticate(server: String, user: String, password: String): Boolean {
        val normalizedServer = SafeHttp.validateHttpUrl(server).toString().trimEnd('/')
        this.server = normalizedServer
        val payload = buildJsonObject {
            put("Username", user)
            put("Pw", password)
        }.toString()

        val request = req("/Users/AuthenticateByName")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()

        val response = SafeHttp.sendString(http, request, requireSuccess = false, policy = POLICY)
        if (response.statusCode !in 200..299) {
            return false
        }

        val parsed = parseAuthResponse(response.body) ?: return false
        token = parsed.first
        userId = parsed.second
        return true
    }

    override suspend fun libraries(): List<String> {
        val uid = userId ?: return emptyList()
        if (token == null) return emptyList()
        val encodedUid = SafeHttp.encodePathSegment(uid)
        val response = SafeHttp.sendString(http, req("/Users/$encodedUid/Views").GET().build(), policy = POLICY)
        val root = SafeHttp.json.parseToJsonElement(response.body).jsonObject
        val items = root["Items"] as? JsonArray ?: return emptyList()
        return items.mapNotNull { elem ->
            ((elem as? JsonObject)?.get("Name") as? JsonPrimitive)?.contentOrNull
        }
    }

    override suspend fun recentlyAdded(): List<MediaItem> {
        val uid = userId ?: return emptyList()
        if (token == null) return emptyList()
        val encodedUid = SafeHttp.encodePathSegment(uid)
        val response = SafeHttp.sendString(http, req("/Users/$encodedUid/Items/Latest").GET().build(), policy = POLICY)
        val items = SafeHttp.json.parseToJsonElement(response.body) as? JsonArray ?: return emptyList()
        return items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val title = (obj["Name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val year = (obj["ProductionYear"] as? JsonPrimitive)?.intOrNull
            val type = when ((obj["Type"] as? JsonPrimitive)?.contentOrNull) {
                "Episode" -> MediaType.EPISODE
                "Series" -> MediaType.SHOW
                else -> MediaType.MOVIE
            }
            val providerIds = obj["ProviderIds"] as? JsonObject
            val imdb = (providerIds?.get("Imdb") as? JsonPrimitive)?.contentOrNull
            val tmdb = (providerIds?.get("Tmdb") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
            MediaItem(MediaId(tmdb = tmdb, imdb = imdb), type, title, year)
        }
    }

    /**
     * Returns auth headers suitable for players supporting HTTP headers (preferred over query tokens).
     */
    fun authHeaders(): Map<String, String> =
        token?.let { mapOf("X-Emby-Token" to SafeHttp.sanitizeHeaderValue(it, "X-Emby-Token")) }
            ?: emptyMap()

    override suspend fun playbackUrl(itemId: String): String {
        require(server.isNotBlank()) { "Jellyfin server is not configured" }
        val encodedId = SafeHttp.encodePathSegment(itemId)
        return "$server/Videos/$encodedId/stream?static=true"
    }

    internal companion object {
        /**
         * Jellyfin is a user-configured (often LAN) server. Redirects are never followed so the
         * Authorization header (with the access token) cannot leak to another origin.
         */
        val POLICY: UrlPolicy = UrlPolicy.USER_LAN_NO_REDIRECTS

        fun parseAuthResponse(body: String): Pair<String, String?>? {
            val root = SafeHttp.json.parseToJsonElement(body).jsonObject
            val accessToken = (root["AccessToken"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: return null
            val userObj = root["User"] as? JsonObject
            val uid = (userObj?.get("Id") as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
            return accessToken to uid
        }
    }
}
