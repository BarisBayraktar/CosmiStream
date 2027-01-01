package app.cosmistream.android

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom

/**
 * Serves one calendar file on the home network, for the phone that scans its link from the TV. The address has a random
 * part, only GET for exactly that address is answered, and it ends with [close] or after [MAX_MS].
 */
internal class CalendarShare private constructor(private val server: ServerSocket, private val body: ByteArray) : Closeable {
    private val path: String
    val url: String

    init {
        val b = ByteArray(8)
        SecureRandom().nextBytes(b)
        path = "/" + b.joinToString("") { "%02x".format(it) } + "/CosmiStream.ics"
        url = "http://${server.inetAddress.hostAddress}:${server.localPort}$path"
        Thread(::serve, "cosmistream-calendar-share").apply { isDaemon = true; start() }
    }

    private fun serve() {
        val end = System.nanoTime() + MAX_MS * 1_000_000
        server.use {
            server.soTimeout = 5_000
            while (!server.isClosed && System.nanoTime() < end) {
                val client = try { server.accept() } catch (e: SocketTimeoutException) { continue } catch (e: java.io.IOException) { return }
                // Browsers open spare connections that say nothing: one of those must not hold up the real one.
                Thread({ runCatching { client.use(::answer) } }, "cosmistream-calendar-client").apply { isDaemon = true; start() }
            }
        }
    }

    private fun answer(client: Socket) {
        client.soTimeout = 5_000
        val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val request = reader.readLine()?.split(' ') ?: return
        while (!reader.readLine().isNullOrEmpty()) Unit
        val found = request.size >= 2 && request[1] == path && (request[0] == "GET" || request[0] == "HEAD")
        val head = if (found) "HTTP/1.1 200 OK\r\nContent-Type: text/calendar; charset=utf-8\r\nContent-Length: ${body.size}\r\n"
            else "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n"
        client.getOutputStream().apply {
            write((head + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
            if (found && request[0] == "GET") write(body)
            flush()
        }
    }

    override fun close() { runCatching { server.close() } }

    companion object {
        private const val MAX_MS = 15 * 60_000L

        /** Null without a home network. Tests pass the loopback address. */
        fun start(ics: String, address: InetAddress? = CastRelay.lanAddress()): CalendarShare? {
            if (address == null) return null
            return runCatching { CalendarShare(ServerSocket(0, 16, address), ics.toByteArray()) }.getOrNull()
        }
    }
}
