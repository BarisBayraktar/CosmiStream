package app.cosmistream.trakt

import app.cosmistream.net.SafeHttp
import app.cosmistream.sync.TokenSet
import app.cosmistream.sync.TraktAuth
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.nio.charset.StandardCharsets

class TraktClient(
    private val clientId: String,
    private val redirectUri: String,
    private val http: HttpClient = SafeHttp.newClient()
) : TraktAuth {

    override fun authorizationUrlPkce(codeChallenge: String, state: String): String =
        "https://trakt.tv/oauth/authorize" +
            "?response_type=code" +
            "&client_id=${enc(clientId)}" +
            "&redirect_uri=${enc(redirectUri)}" +
            "&state=${enc(state)}" +
            "&code_challenge=${enc(codeChallenge)}" +
            "&code_challenge_method=S256"

    override suspend fun exchangeCode(code: String, codeVerifier: String): TokenSet =
        token("authorization_code", code, codeVerifier)

    override suspend fun refresh(refreshToken: String): TokenSet =
        token("refresh_token", refreshToken, null)

    private suspend fun token(grant: String, value: String, verifier: String?): TokenSet {
        val body = buildTokenPayload(grant, value, verifier, clientId, redirectUri)
        val request = HttpRequest.newBuilder(URI.create("https://api.trakt.tv/oauth/token"))
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = SafeHttp.sendString(http, request, requireSuccess = false)
        require(response.statusCode in 200..299) { "Trakt OAuth HTTP ${response.statusCode}" }
        return parseTokenResponse(response.body)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)

    internal companion object {
        private const val DEFAULT_EXPIRES_SECONDS = 7776000L

        /** expires_in from the server is clamped to [60 s, 1 year] (overflow / instant-expiry guard). */
        internal const val MIN_EXPIRES_SECONDS = 60L
        internal const val MAX_EXPIRES_SECONDS = 365L * 24L * 3600L

        fun buildTokenPayload(
            grant: String,
            value: String,
            verifier: String?,
            clientId: String,
            redirectUri: String
        ): String = buildJsonObject {
            if (grant == "authorization_code") {
                put("code", value)
                put("code_verifier", verifier ?: "")
            } else {
                put("refresh_token", value)
            }
            put("client_id", clientId)
            put("redirect_uri", redirectUri)
            put("grant_type", grant)
        }.toString()

        fun parseTokenResponse(body: String, nowMs: Long = System.currentTimeMillis()): TokenSet {
            val root = SafeHttp.json.parseToJsonElement(body).jsonObject
            val accessToken = (root["access_token"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: error("Missing access_token")
            val refreshToken = (root["refresh_token"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: error("Missing refresh_token")
            val expiresSeconds = ((root["expires_in"] as? JsonPrimitive)?.longOrNull
                ?: DEFAULT_EXPIRES_SECONDS).coerceIn(MIN_EXPIRES_SECONDS, MAX_EXPIRES_SECONDS)
            return TokenSet(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtEpochMs = nowMs + expiresSeconds * 1000L
            )
        }
    }
}
