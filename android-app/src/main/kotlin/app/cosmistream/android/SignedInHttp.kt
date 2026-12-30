package app.cosmistream.android

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpUtil
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Whether a header of this name carries a sign-in, which only the host it was given for may see. */
internal fun isSignInHeader(name: String): Boolean {
    val n = name.trim().lowercase(Locale.ROOT)
    return n == "cookie" || "auth" in n || "token" in n || "key" in n || "session" in n
}

/**
 * Whether [url] may get the sign-in headers given for [given]: the same host and port (http's and https's usual ports
 * count as the same), and never over plain http when they were given for https.
 */
internal fun mayGetSignIn(given: String, url: String): Boolean = try {
    // URL, not URI: stream addresses often carry characters URI refuses.
    val a = URL(given.trim())
    val b = URL(url.trim())
    fun usual(u: URL) = u.port == -1 || u.port == u.defaultPort
    a.host.isNotEmpty() && a.host.equals(b.host, true) &&
        (usual(a) && usual(b) || a.port == b.port) &&
        !(a.protocol.equals("https", true) && !b.protocol.equals("https", true))
} catch (e: Exception) {
    false
}

/**
 * ExoPlayer's HTTP source for streams that need a sign-in. DefaultHttpDataSource repeats its headers on every redirect
 * and segment; here each request (every redirect hop too) gets the sign-in headers only for [streamUrl]'s host.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class SignedInDataSource(
    private val client: okhttp3.OkHttpClient,
    private val headers: Map<String, String>,
    private val userAgent: String?,
) : BaseDataSource(true) {
    private var response: okhttp3.Response? = null
    private var input: InputStream? = null
    private var spec: DataSpec? = null
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        transferInitializing(dataSpec)
        try {
            val request = okhttp3.Request.Builder().url(dataSpec.uri.toString())
            for ((k, v) in headers + dataSpec.httpRequestHeaders) request.header(k, v)
            userAgent?.let { request.header("User-Agent", it) }
            HttpUtil.buildRangeRequestHeader(dataSpec.position, dataSpec.length)?.let { request.header("Range", it) }
            request.header("Accept-Encoding", "identity") // the lengths must be the file's own
            val r = client.newCall(request.build()).execute()
            response = r
            if (!r.isSuccessful) {
                throw HttpDataSource.InvalidResponseCodeException(r.code, r.message, null, r.headers.toMultimap(), dataSpec, ByteArray(0))
            }
            val body = r.body ?: throw IOException("Empty response")
            val stream = body.byteStream()
            input = stream
            // A server without range support sends the whole file from the start.
            var skip = if (r.code == 200) dataSpec.position else 0L
            val length = body.contentLength()
            remaining = when {
                dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
                length >= 0 -> length - skip
                else -> C.LENGTH_UNSET.toLong()
            }
            val scratch = ByteArray(16 * 1024)
            while (skip > 0) {
                val n = stream.read(scratch, 0, minOf(skip, scratch.size.toLong()).toInt())
                if (n < 0) throw IOException("The file ended before the position asked for")
                skip -= n
            }
        } catch (e: HttpDataSource.HttpDataSourceException) {
            close()
            throw e
        } catch (e: Exception) {
            close()
            throw HttpDataSource.HttpDataSourceException(
                e as? IOException ?: IOException(e), dataSpec, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN)
        }
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val want = if (remaining == C.LENGTH_UNSET.toLong()) length else minOf(length.toLong(), remaining).toInt()
        val n = try {
            input?.read(buffer, offset, want) ?: -1
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException(e, spec!!, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                HttpDataSource.HttpDataSourceException.TYPE_READ)
        }
        if (n < 0) return C.RESULT_END_OF_INPUT
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= n
        bytesTransferred(n)
        return n
    }

    /** The address after redirects: playlists name their segments relative to it. */
    override fun getUri(): Uri? = response?.let { Uri.parse(it.request.url.toString()) }

    override fun getResponseHeaders(): Map<String, List<String>> = response?.headers?.toMultimap().orEmpty()

    override fun close() {
        input = null
        response?.let { runCatching { it.close() } }
        response = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    companion object {
        private val base by lazy {
            okhttp3.OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
        }

        /** A client that takes the sign-in headers off every request to another host than [streamUrl]'s. */
        fun client(streamUrl: String): okhttp3.OkHttpClient = base.newBuilder()
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                if (mayGetSignIn(streamUrl, request.url.toString())) {
                    chain.proceed(request)
                } else {
                    val bare = request.newBuilder()
                    for (name in request.headers.names()) if (isSignInHeader(name)) bare.removeHeader(name)
                    chain.proceed(bare.build())
                }
            }
            .build()
    }
}
