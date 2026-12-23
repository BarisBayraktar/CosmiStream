package app.cosmistream.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.zip.GZIPInputStream

/**
 * Outbound request policy.
 *
 * - [allowPrivateNetwork] = false (the default, [PUBLIC]) rejects any target that resolves to a
 *   loopback / link-local / private / CGNAT / ULA / multicast / reserved address. Use it for every
 *   endpoint whose URL comes from, or can be redirected by, a third party.
 * - [allowPrivateNetwork] = true is for services the user configured themselves (Kodi, Jellyfin,
 *   an IPTV playlist on the LAN). Even then a redirect may only reach a private address when the
 *   original, user-entered target was itself private: a public server cannot bounce us into the LAN.
 * - [maxRedirects] = 0 never follows redirects (credentials-bearing clients).
 */
internal data class UrlPolicy(
    val allowPrivateNetwork: Boolean = false,
    val maxRedirects: Int = 5
) {
    companion object {
        val PUBLIC = UrlPolicy(allowPrivateNetwork = false, maxRedirects = 5)
        val USER_LAN = UrlPolicy(allowPrivateNetwork = true, maxRedirects = 5)
        val USER_LAN_NO_REDIRECTS = UrlPolicy(allowPrivateNetwork = true, maxRedirects = 0)
    }
}

internal object SafeHttp {
    const val DEFAULT_MAX_BYTES: Long = 10L * 1024L * 1024L // 10 MiB
    const val EPG_MAX_BYTES: Long = 50L * 1024L * 1024L // 50 MiB
    val DEFAULT_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(15)
    val DEFAULT_REQUEST_TIMEOUT: Duration = Duration.ofSeconds(30)

    /** Whole-body read deadline (slow-drip protection); headers are covered by the request timeout. */
    val DEFAULT_BODY_DEADLINE: Duration = Duration.ofSeconds(60)
    val EPG_BODY_DEADLINE: Duration = Duration.ofSeconds(180)

    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private val SENSITIVE_HEADERS = setOf("authorization", "cookie", "proxy-authorization", "x-emby-token")

    val json: Json = Json {
        ignoreUnknownKeys = true
    }

    /** Redirects are never followed by the JDK; [send] follows them manually under a [UrlPolicy]. */
    fun newClient(): HttpClient = HttpClient.newBuilder()
        .connectTimeout(DEFAULT_CONNECT_TIMEOUT)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    fun validateHttpUrl(url: String): URI {
        val trimmed = url.trim()
        require(trimmed.isNotEmpty()) { "URL must not be blank" }
        require(trimmed.none { it == '\r' || it == '\n' || it == '\u0000' }) {
            "URL contains illegal control characters"
        }
        val uri = URI.create(trimmed)
        val scheme = uri.scheme?.lowercase()
        require(scheme == "http" || scheme == "https") {
            "Unsupported URL scheme: ${uri.scheme}"
        }
        require(!uri.host.isNullOrBlank()) { "URL must include a host" }
        return uri
    }

    /**
     * Validates [uri] against [policy] (scheme, host, resolved address). Returns true if the target
     * is a non-public address (only possible when the policy allows private networks).
     */
    fun checkTarget(uri: URI, policy: UrlPolicy): Boolean {
        validateHttpUrl(uri.toString())
        return NetworkAddressPolicy.checkUrl(uri, policy.allowPrivateNetwork)
    }

    fun encodePathSegment(segment: String): String {
        require(segment.isNotBlank()) { "Path segment must not be blank" }
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20")
    }

    fun sanitizeHeaderValue(value: String, name: String): String {
        require(value.none { it == '\r' || it == '\n' || it == '\u0000' }) {
            "Header $name contains illegal control characters"
        }
        return value
    }

    fun sanitizeQuotedHeaderParam(value: String, name: String): String {
        sanitizeHeaderValue(value, name)
        require(value.none { it == '"' || it == '\\' }) {
            "Header parameter $name contains illegal characters"
        }
        return value
    }

    /**
     * Sends [request] with a streaming body, following up to [UrlPolicy.maxRedirects] redirects
     * manually. Every hop is re-validated (scheme, host, resolved address); credentials and cookies
     * are dropped when a redirect changes origin, and a non-GET request is only re-sent with its body
     * (307/308) to the same origin. The caller must close the returned body stream.
     */
    suspend fun send(
        client: HttpClient,
        request: HttpRequest,
        policy: UrlPolicy = UrlPolicy.PUBLIC
    ): HttpResponse<InputStream> = withContext(Dispatchers.IO) {
        val initialPrivate = checkTarget(request.uri(), policy)
        // A redirect may only land on a private address if the user-entered target was private.
        val hopPolicy = policy.copy(allowPrivateNetwork = policy.allowPrivateNetwork && initialPrivate)
        val origin = originOf(request.uri())
        var current = request
        var hops = 0
        while (true) {
            val response = runInterruptible { client.send(current, HttpResponse.BodyHandlers.ofInputStream()) }
            // Defence in depth for injected clients that follow redirects themselves.
            if (client.followRedirects() != HttpClient.Redirect.NEVER && response.uri() != current.uri()) {
                try {
                    checkTarget(response.uri(), hopPolicy)
                } catch (t: Throwable) {
                    runCatching { response.body().close() }
                    throw t
                }
            }
            val status = response.statusCode()
            if (status !in REDIRECT_CODES || policy.maxRedirects <= 0) {
                return@withContext response
            }
            val location = response.headers().firstValue("Location").orElse(null)
            runCatching { response.body().close() }
            if (location.isNullOrBlank()) {
                throw IllegalStateException("HTTP $status redirect without Location")
            }
            hops++
            if (hops > policy.maxRedirects) {
                throw IllegalStateException("Too many redirects")
            }
            require(location.none { it == '\r' || it == '\n' || it == '\u0000' }) {
                "Redirect Location contains illegal control characters"
            }
            val next = try {
                current.uri().resolve(URI(location.trim()))
            } catch (e: Exception) {
                throw IllegalArgumentException("Invalid redirect Location", e)
            }
            checkTarget(next, hopPolicy)
            current = redirectRequest(current, next, status, sameOrigin = originOf(next) == origin)
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private fun originOf(uri: URI): String {
        val scheme = uri.scheme.lowercase()
        val port = if (uri.port >= 0) uri.port else if (scheme == "https") 443 else 80
        return "$scheme://${uri.host.lowercase()}:$port"
    }

    private fun redirectRequest(prev: HttpRequest, next: URI, status: Int, sameOrigin: Boolean): HttpRequest {
        val method = prev.method().uppercase()
        val keepMethod = status == 307 || status == 308
        if (keepMethod && method != "GET" && method != "HEAD" && !sameOrigin) {
            throw IllegalStateException("Refusing to re-send a $method body to another origin")
        }
        val builder = HttpRequest.newBuilder(next)
        prev.timeout().ifPresent { builder.timeout(it) }
        val switchToGet = !keepMethod && method != "GET" && method != "HEAD"
        prev.headers().map().forEach { (name, values) ->
            val lower = name.lowercase()
            if (!sameOrigin && lower in SENSITIVE_HEADERS) return@forEach
            if (switchToGet && (lower == "content-type" || lower == "content-length")) return@forEach
            values.forEach { builder.header(name, it) }
        }
        when {
            switchToGet -> builder.GET()
            keepMethod && method != "GET" && method != "HEAD" -> builder.method(
                method,
                prev.bodyPublisher().orElse(HttpRequest.BodyPublishers.noBody())
            )
            method == "HEAD" -> builder.method("HEAD", HttpRequest.BodyPublishers.noBody())
            else -> builder.GET()
        }
        return builder.build()
    }

    suspend fun sendBytes(
        client: HttpClient,
        request: HttpRequest,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        requireSuccess: Boolean = true,
        allowGzip: Boolean = false,
        policy: UrlPolicy = UrlPolicy.PUBLIC,
        bodyDeadline: Duration = DEFAULT_BODY_DEADLINE
    ): HttpResult = withContext(Dispatchers.IO) {
        val response = send(client, request, policy)
        val status = response.statusCode()
        val rawBytes = readBodyWithDeadline(response.body(), maxBytes, bodyDeadline)
        if (requireSuccess) {
            require(status in 200..299) { "HTTP $status" }
        }
        val isGzipHeader = response.headers()
            .firstValue("Content-Encoding")
            .map { it.equals("gzip", ignoreCase = true) }
            .orElse(false)
        val isGzipMagic = rawBytes.size >= 2 &&
            rawBytes[0] == 0x1f.toByte() &&
            rawBytes[1] == 0x8b.toByte()
        val bodyBytes = if (allowGzip && (isGzipHeader || isGzipMagic)) {
            GZIPInputStream(rawBytes.inputStream()).use { gunzip ->
                readBounded(gunzip, maxBytes)
            }
        } else {
            rawBytes
        }
        HttpResult(status, bodyBytes)
    }

    suspend fun sendString(
        client: HttpClient,
        request: HttpRequest,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        requireSuccess: Boolean = true,
        policy: UrlPolicy = UrlPolicy.PUBLIC,
        bodyDeadline: Duration = DEFAULT_BODY_DEADLINE
    ): HttpStringResult {
        val res = sendBytes(client, request, maxBytes, requireSuccess, allowGzip = false, policy, bodyDeadline)
        return HttpStringResult(res.statusCode, res.bytes.toString(StandardCharsets.UTF_8))
    }

    /**
     * Reads [stream] fully (bounded by [maxBytes]) and closes it. Fails if the whole body is not
     * received within [deadline]: a trickling body is caught between reads, a fully stalled one by
     * cancelling (interrupting) the blocked read and closing the stream.
     */
    suspend fun readBodyWithDeadline(stream: InputStream, maxBytes: Long, deadline: Duration): ByteArray {
        val deadlineNanos = System.nanoTime() + deadline.toNanos()
        return try {
            withTimeout(deadline.toMillis().coerceAtLeast(1L)) {
                runInterruptible(Dispatchers.IO) {
                    readBounded(stream, maxBytes, deadlineNanos)
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw java.io.IOException("Response body not received within ${deadline.seconds}s")
        } finally {
            runCatching { stream.close() }
        }
    }

    internal fun readBounded(input: InputStream, maxBytes: Long, deadlineNanos: Long? = null): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalStateException("Response exceeded limit of $maxBytes bytes")
            }
            if (deadlineNanos != null && System.nanoTime() - deadlineNanos > 0) {
                throw java.io.IOException("Response body read deadline exceeded")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

internal data class HttpResult(val statusCode: Int, val bytes: ByteArray)
internal data class HttpStringResult(val statusCode: Int, val body: String)
