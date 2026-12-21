package app.cosmistream.addon.http

import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Minimal HTTP client with the API the web-source scrapers use (`get(url).body()`, `TextBody`,
 * overridable `request`). It stands in for the `org.jetbrains.kotlinx:kotlinx-http-client` dependency,
 * which does not exist on Maven Central; requests are executed with the JDK HTTP client.
 */
open class HttpClient {
    private val jdk: java.net.http.HttpClient by lazy {
        java.net.http.HttpClient.newBuilder()
            .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build()
    }

    /** Executes [request] and returns the response body as text. Open so wrappers can filter requests. */
    open suspend fun <T> request(request: Request<T>): Response<T> {
        val httpRequest = HttpRequest.newBuilder(request.url())
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", "CosmiStream")
            .GET()
            .build()
        val response = jdk.send(httpRequest, HttpResponse.BodyHandlers.ofString())
        return Response(response.statusCode(), TextBody(response.body() ?: ""))
    }

    /** GET [url]. */
    suspend fun get(url: String): Response<String> = request(Request(URI.create(url)))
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
