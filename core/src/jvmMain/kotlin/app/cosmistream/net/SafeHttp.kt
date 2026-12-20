package app.cosmistream.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

internal object SafeHttp {
    const val DEFAULT_MAX_BYTES: Long = 10L * 1024L * 1024L // 10 MiB
    const val EPG_MAX_BYTES: Long = 50L * 1024L * 1024L // 50 MiB
    val DEFAULT_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(15)
    val DEFAULT_REQUEST_TIMEOUT: Duration = Duration.ofSeconds(30)

    val json: Json = Json {
        ignoreUnknownKeys = true
    }

    fun newClient(): HttpClient = HttpClient.newBuilder()
        .connectTimeout(DEFAULT_CONNECT_TIMEOUT)
        .followRedirects(HttpClient.Redirect.NORMAL)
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

    suspend fun sendBytes(
        client: HttpClient,
        request: HttpRequest,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        requireSuccess: Boolean = true,
        allowGzip: Boolean = false
    ): HttpResult = withContext(Dispatchers.IO) {
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val status = response.statusCode()
        val rawBytes = response.body().use { stream ->
            readBounded(stream, maxBytes)
        }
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
        requireSuccess: Boolean = true
    ): HttpStringResult {
        val res = sendBytes(client, request, maxBytes, requireSuccess, allowGzip = false)
        return HttpStringResult(res.statusCode, res.bytes.toString(StandardCharsets.UTF_8))
    }

    internal fun readBounded(input: InputStream, maxBytes: Long): ByteArray {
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
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

internal data class HttpResult(val statusCode: Int, val bytes: ByteArray)
internal data class HttpStringResult(val statusCode: Int, val body: String)
