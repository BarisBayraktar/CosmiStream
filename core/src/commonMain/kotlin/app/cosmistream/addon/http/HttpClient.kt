package app.cosmistream.addon.http

import app.cosmistream.net.NetworkAddressPolicy
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * Minimal HTTP client with the API the web-source scrapers use (`get(url).body()`, `TextBody`,
 * overridable `request`). It stands in for the `org.jetbrains.kotlinx:kotlinx-http-client` dependency,
 * which does not exist on Maven Central; requests are executed with the JDK HTTP client.
 *
 * Hardening: only http(s) URLs, bodies capped at [maxBodyBytes] and a whole-body read deadline,
 * redirects followed manually (max [MAX_REDIRECTS]) with every hop re-checked against the SSRF
 * address policy (no loopback / private / link-local targets).
 */
open class HttpClient(
    private val maxBodyBytes: Long = DEFAULT_MAX_BODY_BYTES
) {
    private val jdk: java.net.http.HttpClient by lazy {
        java.net.http.HttpClient.newBuilder()
            .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15))
            .build()
    }

    /** Executes [request] and returns the response body as text. Open so wrappers can filter requests. */
    open suspend fun <T> request(request: Request<T>): Response<T> {
        var uri = checkUrl(request.url())
        var hops = 0
        while (true) {
            val httpRequest = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "CosmiStream")
                .GET()
                .build()
            val response = jdk.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream())
            val status = response.statusCode()
            if (status in REDIRECT_CODES) {
                runCatching { response.body().close() }
                val location = response.headers().firstValue("Location").orElse(null)
                    ?: throw IOException("HTTP $status redirect without Location")
                if (++hops > MAX_REDIRECTS) throw IOException("Too many redirects")
                uri = checkUrl(uri.resolve(URI(location.trim())))
                continue
            }
            val bytes = response.body().use { readBounded(it, maxBodyBytes, BODY_DEADLINE) }
            return Response(status, TextBody(String(bytes, StandardCharsets.UTF_8)))
        }
    }

    /** GET [url]. */
    suspend fun get(url: String): Response<String> = request(Request(URI.create(url)))

    companion object {
        const val DEFAULT_MAX_BODY_BYTES: Long = 10L * 1024L * 1024L
        const val MAX_REDIRECTS: Int = 5
        private val BODY_DEADLINE: Duration = Duration.ofSeconds(60)
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal fun checkUrl(uri: URI): URI {
            val text = uri.toString()
            require(text.none { it == '\r' || it == '\n' || it == '\u0000' }) {
                "URL contains illegal control characters"
            }
            NetworkAddressPolicy.checkUrl(uri, allowPrivate = false)
            return uri
        }

        internal fun readBounded(input: InputStream, maxBytes: Long, deadline: Duration): ByteArray {
            val end = System.nanoTime() + deadline.toNanos()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw IOException("Response exceeded limit of $maxBytes bytes")
                if (System.nanoTime() - end > 0) throw IOException("Response body read deadline exceeded")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }
}

/** A request to fetch [url]; [body] is the request body, if any. */
class Request<T>(private val url: URI, private val body: Body? = null) {
    fun url(): URI = url
    fun body(): Body? = body
}

/** A response with its HTTP [status] and [body]. */
class Response<T>(val status: Int, private val body: Body) {
    fun body(): Body = body
}

/** A message body. */
interface Body {
    fun text(): String?
}

/** A text message body. */
class TextBody(private val text: String) : Body {
    override fun text(): String = text
}
