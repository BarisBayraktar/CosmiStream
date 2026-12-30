package app.cosmistream.android

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** A running cast to one receiver. Methods may block briefly on the network: call them off the main thread. */
internal interface CastSession {
    val device: CastDevice
    /** Receiver position in seconds (extrapolated while playing), or -1 when unknown. */
    val positionSec: Double
    val durationSec: Double
    val paused: Boolean
    /** Set when the receiver ended or failed playback (null message = finished normally). */
    var onEnded: ((String?) -> Unit)?
    fun play()
    fun pause()
    fun seek(sec: Double)
    /** Stops playback on the receiver and closes the connection. */
    fun stop()
    fun close()
}

/**
 * Minimal Google Cast (CASTV2) sender for the Default Media Receiver, without Play Services: TLS to port 8009,
 * 4-byte big-endian length + a hand-encoded protobuf CastMessage carrying JSON payloads.
 */
internal class ChromecastSession private constructor(override val device: CastDevice) : CastSession {
    private lateinit var socket: SSLSocket
    private lateinit var out: DataOutputStream
    private val writeLock = Any()
    private val requestId = AtomicInteger(1)
    private val launched = CountDownLatch(1)
    private val loaded = CountDownLatch(1)
    @Volatile private var stopped = false
    @Volatile private var transportId: String? = null
    @Volatile private var appSessionId: String? = null
    @Volatile private var mediaSessionId: Int = -1
    @Volatile private var loadError: String? = null
    @Volatile private var lastTime = -1.0
    @Volatile private var lastTimeAt = 0L
    @Volatile private var state = "IDLE"
    @Volatile private var duration = -1.0
    override val durationSec: Double get() = duration
    override var onEnded: ((String?) -> Unit)? = null

    override val paused: Boolean get() = state != "PLAYING" && state != "BUFFERING"

    override val positionSec: Double
        get() {
            if (lastTime < 0) return -1.0
            return if (state == "PLAYING") lastTime + (System.currentTimeMillis() - lastTimeAt) / 1000.0 else lastTime
        }

    private fun connect() {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            // Cast devices use self-signed certificates; this trust manager is scoped to this one socket.
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, trustAll, SecureRandom())
        val plain = Socket()
        plain.connect(InetSocketAddress(device.host, device.port), 6_000)
        val s = ctx.socketFactory.createSocket(plain, device.host, device.port, true) as SSLSocket
        s.startHandshake()
        socket = s
        out = DataOutputStream(s.getOutputStream())
    }

    private fun send(destination: String, namespace: String, payload: JSONObject) {
        val body = encode(SENDER, destination, namespace, payload.toString())
        synchronized(writeLock) {
            out.writeInt(body.size)
            out.write(body)
            out.flush()
        }
    }

    private fun mediaCommand(type: String, extra: (JSONObject) -> Unit = {}) {
        val t = transportId ?: return
        if (mediaSessionId < 0) return
        val j = JSONObject().put("type", type).put("requestId", requestId.getAndIncrement()).put("mediaSessionId", mediaSessionId)
        extra(j)
        runCatching { send(t, NS_MEDIA, j) }
    }

    override fun play() = mediaCommand("PLAY")
    override fun pause() = mediaCommand("PAUSE")
    override fun seek(sec: Double) = mediaCommand("SEEK") { it.put("currentTime", sec.coerceAtLeast(0.0)) }

    override fun stop() {
        mediaCommand("STOP")
        appSessionId?.let { sid ->
            runCatching { send(RECEIVER, NS_RECEIVER, JSONObject().put("type", "STOP").put("sessionId", sid).put("requestId", requestId.getAndIncrement())) }
        }
        close()
    }

    override fun close() {
        if (stopped) return
        stopped = true
        runCatching { socket.close() }
    }

    private fun readLoop() {
        try {
            val input = DataInputStream(socket.getInputStream())
            while (!stopped) {
                val len = input.readInt()
                if (len <= 0 || len > 1_000_000) throw IOException("Bad Cast frame")
                val buf = ByteArray(len)
                input.readFully(buf)
                val msg = decode(buf) ?: continue
                handle(msg)
            }
        } catch (e: Exception) {
            if (!stopped) {
                stopped = true
                loadError = loadError ?: "Connection to ${device.name} lost"
                launched.countDown()
                loaded.countDown()
                onEnded?.invoke(loadError)
            }
        }
    }

    private fun handle(msg: Msg) {
        val json = runCatching { JSONObject(msg.payload) }.getOrNull() ?: return
        val type = json.optString("type")
        when (msg.namespace) {
            NS_HEARTBEAT -> if (type == "PING") runCatching { send(msg.source, NS_HEARTBEAT, JSONObject().put("type", "PONG")) }
            NS_RECEIVER -> if (type == "RECEIVER_STATUS") {
                val apps = json.optJSONObject("status")?.optJSONArray("applications") ?: return
                for (i in 0 until apps.length()) {
                    val a = apps.optJSONObject(i) ?: continue
                    if (a.optString("appId") == APP_ID && a.optString("transportId").isNotEmpty()) {
                        transportId = a.optString("transportId")
                        appSessionId = a.optString("sessionId").takeIf { it.isNotEmpty() }
                        launched.countDown()
                    }
                }
            } else if (type == "LAUNCH_ERROR") {
                loadError = "The Chromecast couldn't start its media player"
                launched.countDown()
            }
            NS_MEDIA -> when (type) {
                "MEDIA_STATUS" -> {
                    val arr = json.optJSONArray("status") ?: return
                    val st = arr.optJSONObject(0) ?: return
                    if (st.has("mediaSessionId")) mediaSessionId = st.optInt("mediaSessionId", mediaSessionId)
                    if (st.has("currentTime")) {
                        lastTime = st.optDouble("currentTime", lastTime)
                        lastTimeAt = System.currentTimeMillis()
                    }
                    st.optJSONObject("media")?.optDouble("duration", -1.0)?.takeIf { it > 0 }?.let { duration = it }
                    val ps = st.optString("playerState", state)
                    state = ps
                    if (mediaSessionId >= 0 && ps != "IDLE") loaded.countDown()
                    if (ps == "IDLE") {
                        when (st.optString("idleReason")) {
                            // CANCELLED: stopped from the TV or another phone.
                            "FINISHED", "CANCELLED" -> onEnded?.invoke(null)
                            "ERROR" -> {
                                loadError = "The Chromecast couldn't play this stream"
                                loaded.countDown()
                                onEnded?.invoke(loadError)
                            }
                        }
                    }
                }
                "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST" -> {
                    loadError = "The Chromecast couldn't play this stream (format or codec not supported)"
                    loaded.countDown()
                }
            }
        }
    }

    private fun heartbeatLoop() {
        var tick = 0
        while (!stopped) {
            try {
                Thread.sleep(5_000)
            } catch (e: InterruptedException) {
                return
            }
            if (stopped) return
            runCatching { send(RECEIVER, NS_HEARTBEAT, JSONObject().put("type", "PING")) }
            tick++
            val t = transportId
            if (t != null && mediaSessionId >= 0) {
                runCatching {
                    send(t, NS_MEDIA, JSONObject().put("type", "GET_STATUS").put("requestId", requestId.getAndIncrement()).put("mediaSessionId", mediaSessionId))
                }
            }
        }
    }

    private fun launchAndLoad(url: String, mime: String, title: String, startSec: Double) {
        send(RECEIVER, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
        Thread({ readLoop() }, "cosmistream-cast-read").apply { isDaemon = true; start() }
        Thread({ heartbeatLoop() }, "cosmistream-cast-ping").apply { isDaemon = true; start() }
        send(RECEIVER, NS_RECEIVER, JSONObject().put("type", "LAUNCH").put("appId", APP_ID).put("requestId", requestId.getAndIncrement()))
        if (!launched.await(25, TimeUnit.SECONDS)) throw IOException("The Chromecast didn't answer")
        loadError?.let { throw IOException(it) }
        val t = transportId ?: throw IOException("The Chromecast didn't start its media player")
        send(t, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
        val media = JSONObject()
            .put("contentId", url)
            .put("contentType", mime)
            .put("streamType", "BUFFERED")
            .put("metadata", JSONObject().put("metadataType", 0).put("title", title))
        send(t, NS_MEDIA, JSONObject()
            .put("type", "LOAD")
            .put("requestId", requestId.getAndIncrement())
            .put("media", media)
            .put("autoplay", true)
            .put("currentTime", startSec.coerceAtLeast(0.0)))
        if (!loaded.await(45, TimeUnit.SECONDS)) throw IOException("The Chromecast didn't start playback")
        loadError?.let { throw IOException(it) }
    }

    private class Msg(val source: String, val namespace: String, val payload: String)

    companion object {
        private const val SENDER = "sender-0"
        private const val RECEIVER = "receiver-0"
        private const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        private const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        private const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
        private const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
        /** Google's Default Media Receiver. */
        private const val APP_ID = "CC1AD845"

        /** Connects, launches the Default Media Receiver and starts [url]. Blocking; throws IOException on failure. */
        fun start(device: CastDevice, url: String, mime: String, title: String, startSec: Double): ChromecastSession {
            val s = ChromecastSession(device)
            try {
                s.connect()
                s.launchAndLoad(url, mime, title, startSec)
            } catch (e: Exception) {
                s.close()
                throw if (e is IOException) e else IOException(e.message ?: e.javaClass.simpleName, e)
            }
            return s
        }

        // region protobuf (CastMessage: 1 protocol_version, 2 source_id, 3 destination_id, 4 namespace,
        // 5 payload_type, 6 payload_utf8)
        private fun encode(source: String, destination: String, namespace: String, payload: String): ByteArray {
            val b = ByteArrayOutputStream()
            b.write(0x08); varint(b, 0)                 // protocol_version = CASTV2_1_0
            string(b, 2, source)
            string(b, 3, destination)
            string(b, 4, namespace)
            b.write(0x28); varint(b, 0)                 // payload_type = STRING
            string(b, 6, payload)
            return b.toByteArray()
        }

        private fun string(b: ByteArrayOutputStream, field: Int, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            varint(b, ((field shl 3) or 2).toLong())
            varint(b, bytes.size.toLong())
            b.write(bytes)
        }

        private fun varint(b: ByteArrayOutputStream, value: Long) {
            var v = value
            while (true) {
                if ((v and 0x7FL.inv()) == 0L) {
                    b.write(v.toInt())
                    return
                }
                b.write(((v and 0x7FL) or 0x80L).toInt())
                v = v ushr 7
            }
        }

        private fun decode(buf: ByteArray): Msg? {
            var i = 0
            fun readVarint(): Long {
                var shift = 0
                var result = 0L
                while (i < buf.size) {
                    val byte = buf[i++].toInt() and 0xFF
                    result = result or ((byte and 0x7F).toLong() shl shift)
                    if ((byte and 0x80) == 0) return result
                    shift += 7
                    if (shift > 63) break
                }
                throw IOException("Bad varint")
            }
            var source = ""
            var namespace = ""
            var payload: String? = null
            return try {
                while (i < buf.size) {
                    val tag = readVarint().toInt()
                    val field = tag ushr 3
                    when (tag and 7) {
                        0 -> readVarint()
                        1 -> i += 8
                        2 -> {
                            val len = readVarint().toInt()
                            if (len < 0 || i + len > buf.size) return null
                            val s = String(buf, i, len, Charsets.UTF_8)
                            i += len
                            when (field) {
                                2 -> source = s
                                4 -> namespace = s
                                6 -> payload = s
                            }
                        }
                        5 -> i += 4
                        else -> return null
                    }
                }
                payload?.let { Msg(source, namespace, it) }
            } catch (e: IOException) {
                null
            }
        }
        // endregion
    }
}
