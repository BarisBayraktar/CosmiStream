package app.cosmistream.android

import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Native Syncplay 1.x JSON-lines-over-TCP Watch Together client for Android & Android TV
 * (compatible with syncplay.pl:8999 and self-hosted Syncplay servers). Synchronizes play, pause,
 * seek and room presence with Desktop and other Android/TV devices.
 *
 * Uses Syncplay's opportunistic TLS (as the official client does): before Hello the client sends
 * `{"TLS":{"startTLS":"send"}}`; a server that answers `{"TLS":{"startTLS":"true"}}` gets a TLS handshake on the
 * same socket (certificate and hostname verified), `"false"` means the server has no certificate. Servers too old
 * to know the command reply with an Error (and drop us); then we reconnect in plaintext. With [requireTls] any
 * non-TLS outcome aborts instead.
 */
class WatchTogetherClient(
    server: String,
    val room: String,
    private val username: String,
    private val password: String,
    private val snapshot: PlaybackSnapshot,
    private val listener: Listener,
    private val requireTls: Boolean = false
) : Closeable {

    interface Listener {
        fun onConnected(room: String, username: String, members: List<String>)
        fun onMembersChanged(members: List<String>)
        fun onRemoteState(positionMs: Long, paused: Boolean, doSeek: Boolean, setBy: String?)
        fun onNotice(message: String)
        fun onDisconnected(reason: String)
    }

    interface PlaybackSnapshot {
        fun positionMs(): Long
        fun durationMs(): Long
        fun isPaused(): Boolean
        fun fileName(): String
    }

    private val serverHost: String
    private val serverPort: Int
    private val members = Collections.synchronizedSet(LinkedHashSet<String>())
    private val clientIgnoreSeq = AtomicInteger(0)

    @Volatile private var socket: Socket? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var closed = false
    @Volatile var connected = false; private set
    @Volatile private var assignedUsername: String = username
    @Volatile private var suppressLocalUntilMs = 0L
    @Volatile private var lastSentRtt = 0.0
    @Volatile var encrypted = false; private set

    val serverDisplay: String get() = "$serverHost:$serverPort"

    init {
        val s = server.trim().ifEmpty { "syncplay.pl:8999" }
        val colon = s.lastIndexOf(':')
        if (colon > 0 && colon < s.length - 1) {
            serverHost = s.substring(0, colon).trim()
            serverPort = s.substring(colon + 1).trim().toIntOrNull() ?: 8999
        } else {
            serverHost = s
            serverPort = 8999
        }
    }

    fun currentMembers(): List<String> = synchronized(members) { members.toList() }

    fun connectAsync() {
        Thread({ runLoop() }, "cosmistream-watch-together").apply {
            isDaemon = true
            start()
        }
    }

    private fun openPlainSocket(): Socket {
        val s = Socket()
        s.connect(InetSocketAddress(serverHost, serverPort), 10_000)
        s.tcpNoDelay = true
        return s
    }

    private enum class TlsAnswer { YES, NO, UNKNOWN }

    /**
     * Asks for startTLS on the fresh plaintext socket [s] and reads the single reply line byte by byte (so no
     * TLS bytes can end up in a plaintext read buffer).
     */
    private fun negotiateTls(s: Socket): TlsAnswer {
        val out = s.getOutputStream()
        out.write((JSONObject().put("TLS", JSONObject().put("startTLS", "send")).toString() + "\r\n").toByteArray(Charsets.UTF_8))
        out.flush()
        val oldTimeout = s.soTimeout
        s.soTimeout = 10_000
        try {
            val line = readRawLine(s.getInputStream()) ?: return TlsAnswer.UNKNOWN
            val msg = runCatching { JSONObject(line) }.getOrNull() ?: return TlsAnswer.UNKNOWN
            val tls = msg.optJSONObject("TLS") ?: return TlsAnswer.UNKNOWN
            val answer = tls.optString("startTLS").lowercase(Locale.ROOT)
            return when {
                "true" in answer -> TlsAnswer.YES
                "false" in answer -> TlsAnswer.NO
                else -> TlsAnswer.UNKNOWN
            }
        } catch (_: java.net.SocketTimeoutException) {
            return TlsAnswer.UNKNOWN
        } finally {
            runCatching { s.soTimeout = oldTimeout }
        }
    }

    private fun readRawLine(input: InputStream): String? {
        val buf = java.io.ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() > 0) buf.toString("UTF-8") else null
            if (b == '\n'.code) break
            if (buf.size() > 64 * 1024) throw IOException("Watch Together server reply too long")
            buf.write(b)
        }
        return buf.toString("UTF-8").trimEnd('\r')
    }

    /** Wraps [plain] in TLS (SNI + certificate chain + hostname checked). */
    private fun upgradeToTls(plain: Socket): Socket {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = factory.createSocket(plain, serverHost, serverPort, true) as SSLSocket
        ssl.useClientMode = true
        ssl.startHandshake()
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(serverHost, ssl.session)) {
            runCatching { ssl.close() }
            throw SSLPeerUnverifiedException("Watch Together server certificate does not match $serverHost")
        }
        return ssl
    }

    /** Connects, negotiating TLS first; reconnects in plaintext for servers that predate Syncplay TLS. */
    private fun establish(): Socket {
        val plain = openPlainSocket()
        socket = plain
        val answer = try {
            negotiateTls(plain)
        } catch (_: IOException) {
            TlsAnswer.UNKNOWN
        }
        val notEncrypted = "This server doesn't offer encryption (TLS), which you required in Watch Together settings"
        return when (answer) {
            TlsAnswer.YES -> {
                val ssl = upgradeToTls(plain)
                encrypted = true
                ssl
            }
            TlsAnswer.NO -> {
                if (requireTls) {
                    runCatching { plain.close() }
                    throw IOException(notEncrypted)
                }
                listener.onNotice("Watch Together: this server doesn't support encryption; room traffic is not encrypted")
                plain
            }
            TlsAnswer.UNKNOWN -> {
                runCatching { plain.close() }
                if (closed) throw IOException("Closed")
                if (requireTls) throw IOException(notEncrypted)
                // Old servers drop the connection on the unknown TLS command: reconnect without asking.
                listener.onNotice("Watch Together: this server doesn't support encryption; room traffic is not encrypted")
                val again = openPlainSocket()
                socket = again
                again
            }
        }
    }

    private fun runLoop() {
        var reason: String? = null
        try {
            val s = establish()
            socket = s
            writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
            sendHello()
            BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8)).use { reader ->
                while (!closed) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    handleLine(line)
                }
            }
            if (!closed) reason = "Connection closed by server"
        } catch (ex: IOException) {
            if (!closed) reason = ex.message ?: "Connection failed"
        } finally {
            connected = false
            closeQuietly()
            if (!closed) listener.onDisconnected(reason ?: "Disconnected")
        }
    }

    private fun sendHello() {
        val features = JSONObject()
            .put("sharedPlaylists", false)
            .put("chat", true)
            .put("featureList", true)
            .put("readiness", true)
            .put("managedRooms", false)
        val hello = JSONObject()
            .put("username", username.ifBlank { "CosmiStream" })
            .put("room", JSONObject().put("name", room.ifBlank { "cosmistream" }))
            .put("version", "1.7.3")
            .put("features", features)
        if (password.isNotEmpty()) hello.put("password", md5Hex(password))
        sendPacket(JSONObject().put("Hello", hello))
    }

    private fun handleLine(line: String) {
        val msg = runCatching { JSONObject(line) }.getOrNull() ?: return

        msg.optJSONObject("Hello")?.let { hello ->
            val u = hello.optString("username")
            if (u.isNotBlank()) assignedUsername = u
            connected = true
            members.add(assignedUsername)
            sendReady(true)
            sendFileInfo()
            sendPacket(JSONObject().put("List", JSONObject()))
            listener.onConnected(room, assignedUsername, currentMembers())
        }

        msg.optJSONObject("State")?.let { handleState(it) }
        msg.optJSONObject("Set")?.let { handleSet(it) }
        msg.optJSONObject("List")?.let { handleList(it) }
        msg.optJSONObject("Chat")?.let { chat ->
            val from = chat.optString("username")
            val text = chat.optString("message")
            if (text.isNotBlank()) {
                listener.onNotice(if (from.isNotBlank()) "$from: $text" else text)
            }
        }
        msg.optJSONObject("Error")?.let { err ->
            val m = err.optString("message")
            if (m.isNotBlank()) listener.onNotice("Watch Together: $m")
        }
    }

    private fun handleState(state: JSONObject) {
        val ping = state.optJSONObject("ping")
        val playstate = state.optJSONObject("playstate")
        val ignore = state.optJSONObject("ignoringOnTheFly")
        val hasServerIgnore = ignore != null && ignore.has("server")
        val serverIgnore = if (hasServerIgnore) ignore!!.optLong("server") else -1L

        if (ping != null || hasServerIgnore) {
            val nowSec = System.currentTimeMillis() / 1000.0
            val replyPing = JSONObject()
            if (ping != null && ping.has("latencyCalculation")) {
                replyPing.put("latencyCalculation", ping.optDouble("latencyCalculation"))
            }
            replyPing.put("clientLatencyCalculation", nowSec)
            replyPing.put("clientRtt", lastSentRtt)
            if (ping != null && ping.has("clientRtt")) {
                lastSentRtt = ping.optDouble("clientRtt", 0.0).coerceAtLeast(0.0)
            }
            val replyPs = JSONObject()
                .put("position", snapshot.positionMs().coerceAtLeast(0L) / 1000.0)
                .put("paused", snapshot.isPaused())
            val replyState = JSONObject()
                .put("ping", replyPing)
                .put("playstate", replyPs)
            if (hasServerIgnore) {
                replyState.put("ignoringOnTheFly", JSONObject().put("server", serverIgnore))
            }
            sendPacket(JSONObject().put("State", replyState))
        }

        if (playstate != null) {
            val setBy = playstate.optString("setBy").takeIf { it.isNotBlank() && it != "null" }
            val remotePosMs = (playstate.optDouble("position", 0.0) * 1000.0).toLong().coerceAtLeast(0L)
            val remotePaused = playstate.optBoolean("paused", false)
            val doSeek = playstate.optBoolean("doSeek", false)
            val fromOther = setBy != null && setBy != assignedUsername
            if (fromOther || hasServerIgnore) {
                val localPos = snapshot.positionMs()
                val localPaused = snapshot.isPaused()
                val drift = kotlin.math.abs(localPos - remotePosMs) > 2_500L
                if (doSeek || drift || remotePaused != localPaused) {
                    suppressLocalUntilMs = System.currentTimeMillis() + 900L
                    listener.onRemoteState(remotePosMs, remotePaused, doSeek || drift, setBy)
                }
            }
        }
    }

    private fun handleSet(set: JSONObject) {
        val userMap = set.optJSONObject("user") ?: return
        var changed = false
        val keys = userMap.keys()
        while (keys.hasNext()) {
            val user = keys.next()
            val ev = userMap.optJSONObject(user)?.optJSONObject("event") ?: continue
            if (ev.optBoolean("joined", false)) {
                if (members.add(user)) changed = true
                if (user != assignedUsername) listener.onNotice("$user joined $room")
            } else if (ev.optBoolean("left", false)) {
                if (members.remove(user)) changed = true
                if (user != assignedUsername) listener.onNotice("$user left $room")
            }
        }
        if (changed) listener.onMembersChanged(currentMembers())
    }

    private fun handleList(list: JSONObject) {
        val roomUsers = list.optJSONObject(room) ?: return
        synchronized(members) {
            members.clear()
            val keys = roomUsers.keys()
            while (keys.hasNext()) members.add(keys.next())
            members.add(assignedUsername)
        }
        listener.onMembersChanged(currentMembers())
    }

    fun notifyLocalAction(positionMs: Long, paused: Boolean, doSeek: Boolean) {
        if (!connected || closed) return
        if (System.currentTimeMillis() < suppressLocalUntilMs) return
        val ps = JSONObject()
            .put("position", positionMs.coerceAtLeast(0L) / 1000.0)
            .put("paused", paused)
            .put("doSeek", doSeek)
        val state = JSONObject()
            .put("playstate", ps)
            .put("ignoringOnTheFly", JSONObject().put("client", clientIgnoreSeq.incrementAndGet()))
        sendPacket(JSONObject().put("State", state))
    }

    fun sendReady(ready: Boolean) {
        if (!connected || closed) return
        sendPacket(
            JSONObject().put(
                "Set",
                JSONObject().put("ready", JSONObject().put("isReady", ready).put("manuallyInitiated", false))
            )
        )
    }

    fun sendFileInfo() {
        if (!connected || closed) return
        val file = JSONObject()
            .put("name", snapshot.fileName().ifBlank { "CosmiStream" })
            .put("duration", snapshot.durationMs().coerceAtLeast(0L) / 1000.0)
            .put("size", 0)
        sendPacket(JSONObject().put("Set", JSONObject().put("file", file)))
    }

    fun sendChat(text: String) {
        val t = text.trim()
        if (!connected || closed || t.isEmpty()) return
        sendPacket(JSONObject().put("Chat", t))
    }

    @Synchronized
    private fun sendPacket(packet: JSONObject) {
        val w = writer ?: return
        if (closed) return
        runCatching {
            w.write(packet.toString())
            w.write("\r\n")
            w.flush()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        connected = false
        closeQuietly()
    }

    private fun closeQuietly() {
        runCatching { socket?.close() }
        socket = null
        writer = null
    }

    private fun md5Hex(text: String): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest(text.toByteArray(Charsets.UTF_8)).joinToString("") {
            String.format(Locale.ROOT, "%02x", it.toInt() and 0xff)
        }
    }
}
