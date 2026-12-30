package app.cosmistream.android.cs

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

/** The address filter, and OkHttp talking through [CsRemoteSocket] and [CsRelay] as it does across the processes. */
class CsRelayTest {

    private fun ip(s: String) = InetAddress.getByName(s)

    @Test
    fun onlyPublicAddressesCount() {
        for (a in listOf(
            "127.0.0.1", "127.1.2.3", "0.0.0.0", "10.1.2.3", "172.16.0.1", "192.168.0.10", "169.254.169.254",
            "100.64.0.1", "224.0.0.1", "255.255.255.255", "::1", "::", "fe80::1", "fc00::1", "fd12::1",
            "::ffff:192.168.1.1", "64:ff9b::7f00:1", "2002:7f00:1::1",
        )) assertFalse(a, CsRelay.isPublic(ip(a)))
        assertTrue(CsRelay.isPublic(ip("93.184.216.34")))
        assertTrue(CsRelay.isPublic(ip("2606:4700::1111")))
    }

    @Test
    fun refusesLocalTargetsByLiteralAndByName() {
        ServerSocket(0, 1, ip("127.0.0.1")).use { server ->
            val names = mapOf("rebound.example" to arrayOf(ip("127.0.0.1"), ip("192.168.1.5")))
            val relay = CsRelay({ names[it] ?: InetAddress.getAllByName(it) }, CsRelay::isPublic) {
                SocketFactory.getDefault()
            }
            for (host in listOf("127.0.0.1", "localhost", "[::1]", "::1", "2130706433", "rebound.example", "10.0.0.1")) {
                val e = assertThrows(host, IOException::class.java) { relay.connect(host, server.localPort, 2000) }
                assertTrue("$host: ${e.message}", e.message!!.startsWith("Blocked"))
            }
            assertThrows(IOException::class.java) { relay.connect("example.com", 0, 100) }
            assertThrows(IOException::class.java) { relay.connect("", 80, 100) }
        }
    }

    @Test
    fun parallelConnectsAreLimited() {
        val inside = java.util.concurrent.CountDownLatch(CsRelay.MAX_CONNECTING)
        val release = java.util.concurrent.CountDownLatch(1)
        val relay = CsRelay({ inside.countDown(); release.await(); arrayOf() }, { true }) { SocketFactory.getDefault() }
        val held = List(CsRelay.MAX_CONNECTING) { thread { runCatching { relay.connect("slow.example", 80, 100) } } }
        try {
            assertTrue(inside.await(5, TimeUnit.SECONDS))
            val e = assertThrows(IOException::class.java) { relay.connect("one.more", 80, 100) }
            assertEquals("Too many plugin connections", e.message)
        } finally {
            release.countDown()
            held.forEach { it.join() }
        }
    }

    @Test
    fun prefixesAreComparedByBits() {
        val own = ip("2a01:4f8:1:2::10").address
        assertTrue(CsRelay.samePrefix(ip("2a01:4f8:1:2::1").address, own, 64))
        assertFalse(CsRelay.samePrefix(ip("2a01:4f8:1:3::1").address, own, 64))
        assertTrue(CsRelay.samePrefix(ip("2a01:4f8:1:3::1").address, own, 63))
        assertFalse(CsRelay.samePrefix(ip("2606:4700::1111").address, own, 0))
    }

    @Test
    fun connectsOnlyToTheAddressThatPassed() {
        val asked = ArrayList<InetAddress>()
        val relay = CsRelay(
            { arrayOf(ip("127.0.0.1"), ip("127.0.0.2")) },
            { a -> asked += a; a == ip("127.0.0.2") },
        ) { SocketFactory.getDefault() }
        ServerSocket(0, 1, ip("127.0.0.2")).use { server ->
            relay.connect("two.example", server.localPort, 2000).use {
                assertEquals(ip("127.0.0.2"), it.inetAddress)
            }
        }
        assertEquals(2, asked.size)
    }

    // ---------- The whole path ----------

    /** One direction of the socket pair, with the read timeout a real descriptor has. */
    private class Pipe {
        private val chunks = LinkedBlockingQueue<ByteArray>()
        private var head = ByteArray(0)
        private var at = 0

        fun write(b: ByteArray, off: Int, len: Int) = chunks.put(b.copyOfRange(off, off + len))
        fun end() = chunks.put(ByteArray(0))

        fun read(b: ByteArray, off: Int, len: Int, timeoutMs: Int): Int {
            if (at == head.size) {
                val next = if (timeoutMs > 0) chunks.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS) else chunks.take()
                head = next ?: throw SocketTimeoutException("timeout")
                at = 0
                if (head.isEmpty()) {
                    end()
                    return -1
                }
            }
            val n = minOf(len, head.size - at)
            head.copyInto(b, off, at, at + n)
            at += n
            return n
        }
    }

    /** Stands in for the Binder call: connect through the relay and hand back one end of a pair of pipes. */
    private fun connector(relay: CsRelay, requested: MutableList<String>) = CsRemoteSocket.Connector { host, port, t ->
        requested += host
        val remote = relay.connect(host, port, t)
        val up = Pipe()
        val down = Pipe()
        val close = Closeable { up.end(); down.end() }
        relay.pump(remote, object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int) = up.read(b, off, len, 0)
        }, object : OutputStream() {
            override fun write(b: Int) = throw UnsupportedOperationException()
            override fun write(b: ByteArray, off: Int, len: Int) = down.write(b, off, len)
        }, close)
        object : CsRemoteSocket.Channel {
            override fun read(b: ByteArray, off: Int, len: Int, timeoutMs: Int) = down.read(b, off, len, timeoutMs)
            override fun write(b: ByteArray, off: Int, len: Int) = up.write(b, off, len)
            override fun shutdownInput() = down.end()
            override fun shutdownOutput() = up.end()
            override fun close() = close.close()
        }
    }

    private fun client(requested: MutableList<String>): OkHttpClient {
        val relay = CsRelay({ arrayOf(ip("127.0.0.1")) }, { true }) { SocketFactory.getDefault() }
        return OkHttpClient.Builder()
            .socketFactory(CsRemoteSocket.factory(connector(relay, requested)))
            .proxy(Proxy.NO_PROXY)
            .dns(object : Dns {
                override fun lookup(hostname: String) = listOf(CsRemoteSocket.placeholder(hostname))
            })
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /** Answers every request on [server] with its request line and body, keeping the connection open. */
    private fun echo(server: ServerSocket) = thread(isDaemon = true) {
        while (!server.isClosed) {
            val s: Socket = try { server.accept() } catch (e: IOException) { break }
            thread(isDaemon = true) {
                runCatching {
                    s.use {
                        val input = it.getInputStream()
                        fun line(): String? {
                            val sb = StringBuilder()
                            while (true) {
                                val c = input.read()
                                if (c < 0) return null
                                if (c == '\n'.code) return sb.toString().trimEnd('\r')
                                sb.append(c.toChar())
                            }
                        }
                        while (true) {
                            val first = line() ?: break
                            var length = 0
                            while (true) {
                                val h = line() ?: break
                                if (h.isEmpty()) break
                                if (h.startsWith("Content-Length:", true)) length = h.substringAfter(':').trim().toInt()
                            }
                            val body = ByteArray(length)
                            var read = 0
                            while (read < length) read += input.read(body, read, length - read)
                            val answer = (first + "|" + String(body)).toByteArray()
                            it.getOutputStream().write(
                                "HTTP/1.1 200 OK\r\nContent-Length: ${answer.size}\r\n\r\n".toByteArray() + answer
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun httpThroughTheRelayIsResolvedByTheAppAndReusesConnections() {
        ServerSocket(0, 4, ip("127.0.0.1")).use { server ->
            echo(server)
            val requested = ArrayList<String>()
            val c = client(requested)
            fun get(url: String, body: String? = null) = c.newCall(
                Request.Builder().url(url).apply { if (body != null) post(body.toRequestBody()) }.build()
            ).execute().use { it.body!!.string() }
            val base = "http://unresolvable.invalid:${server.localPort}"
            assertEquals("GET /a HTTP/1.1|", get("$base/a"))
            val big = "x".repeat(200_000)
            assertEquals("POST /b HTTP/1.1|$big", get("$base/b", big))
            assertEquals(listOf("unresolvable.invalid"), requested)
        }
    }

    @Test
    fun tlsRunsOverTheRelayedSocket() {
        val dir = java.nio.file.Files.createTempDirectory("cs-tls").toFile()
        try {
            val store = java.io.File(dir, "k.p12")
            val keytool = java.io.File(System.getProperty("java.home"), "bin/keytool").path
            val made = ProcessBuilder(
                keytool, "-genkeypair", "-keystore", store.path, "-storetype", "PKCS12", "-storepass", "secret1",
                "-alias", "t", "-keyalg", "EC", "-dname", "CN=secure.invalid", "-ext", "SAN=dns:secure.invalid",
            ).inheritIO().start().waitFor()
            assertEquals(0, made)
            val keys = KeyStore.getInstance(store, "secret1".toCharArray())
            val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                .apply { init(keys, "secret1".toCharArray()) }
            val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keys) }
            val ssl = SSLContext.getInstance("TLS").apply { init(km.keyManagers, tm.trustManagers, SecureRandom()) }
            ssl.serverSocketFactory.createServerSocket(0, 4, ip("127.0.0.1")).use { server ->
                echo(server)
                val c = client(ArrayList()).newBuilder()
                    .sslSocketFactory(ssl.socketFactory, tm.trustManagers[0] as javax.net.ssl.X509TrustManager)
                    .build()
                val url = "https://secure.invalid:${server.localPort}/s"
                repeat(2) {
                    c.newCall(Request.Builder().url(url).build()).execute().use {
                        assertEquals("GET /s HTTP/1.1|", it.body!!.string())
                    }
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun remoteSocketHonoursTheReadTimeout() {
        ServerSocket(0, 1, ip("127.0.0.1")).use { server ->
            val relay = CsRelay({ arrayOf(ip("127.0.0.1")) }, { true }) { SocketFactory.getDefault() }
            val s = CsRemoteSocket.factory(connector(relay, ArrayList())).createSocket("quiet.invalid", server.localPort)
            s.soTimeout = 50
            assertThrows(SocketTimeoutException::class.java) { s.getInputStream().read() }
            s.close()
            assertThrows(IOException::class.java) { s.getInputStream() }
            relay.close()
            assertThrows(IOException::class.java) { relay.connect("quiet.invalid", server.localPort, 100) }
        }
    }

    @Test
    fun placeholdersDifferPerHost() {
        val a = CsRemoteSocket.placeholder("a.example")
        assertFalse(a.address.contentEquals(CsRemoteSocket.placeholder("b.example").address))
        assertEquals("a.example", a.hostName)
        assertThrows(UnknownHostException::class.java) { InetAddress.getByName("unresolvable.invalid") }
    }
}
