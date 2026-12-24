package app.cosmistream.android

import org.json.JSONObject
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * FCast (open casting protocol by FUTO) sender: TCP to port 46899, each packet a 4-byte little-endian length (of
 * opcode + body), one opcode byte and a UTF-8 JSON body.
 */
internal class FCastSession private constructor(override val device: CastDevice, private val socket: Socket) : CastSession {
    private val out: OutputStream = socket.getOutputStream()
    private val writeLock = Any()
    @Volatile private var stopped = false
    @Volatile private var lastTime = -1.0
    @Volatile private var lastTimeAt = 0L
    @Volatile private var duration = -1.0
    /** 0 idle, 1 playing, 2 paused. */
    @Volatile private var state = 1
    override var onEnded: ((String?) -> Unit)? = null

    override val durationSec: Double get() = duration
    override val paused: Boolean get() = state != 1
    override val positionSec: Double
        get() {
            if (lastTime < 0) return -1.0
            return if (state == 1) lastTime + (System.currentTimeMillis() - lastTimeAt) / 1000.0 else lastTime
        }

    private fun send(opcode: Int, body: JSONObject? = null) {
        val bytes = body?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        val size = bytes.size + 1
        val head = byteArrayOf(
            (size and 0xFF).toByte(), ((size shr 8) and 0xFF).toByte(),
            ((size shr 16) and 0xFF).toByte(), ((size shr 24) and 0xFF).toByte(),
            opcode.toByte()
        )
        synchronized(writeLock) {
            out.write(head)
            if (bytes.isNotEmpty()) out.write(bytes)
            out.flush()
        }
    }

    override fun play() { runCatching { send(OP_RESUME) }; state = 1; lastTimeAt = System.currentTimeMillis() }
    override fun pause() { lastTime = positionSec; runCatching { send(OP_PAUSE) }; state = 2 }
    override fun seek(sec: Double) {
        val t = sec.coerceAtLeast(0.0)
        runCatching { send(OP_SEEK, JSONObject().put("time", t)) }
        lastTime = t
        lastTimeAt = System.currentTimeMillis()
    }

    override fun stop() {
        runCatching { send(OP_STOP) }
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
            val head = ByteArray(4)
            while (!stopped) {
                input.readFully(head)
                val size = (head[0].toInt() and 0xFF) or ((head[1].toInt() and 0xFF) shl 8) or
                    ((head[2].toInt() and 0xFF) shl 16) or ((head[3].toInt() and 0xFF) shl 24)
                if (size <= 0 || size > MAX_PACKET) throw IOException("Bad FCast packet")
                val buf = ByteArray(size)
                input.readFully(buf)
                val opcode = buf[0].toInt() and 0xFF
                val body = if (size > 1) String(buf, 1, size - 1, Charsets.UTF_8) else ""
                handle(opcode, body)
            }
        } catch (e: Exception) {
            if (!stopped) {
                stopped = true
                onEnded?.invoke("Connection to ${device.name} lost")
            }
        }
    }

    private fun handle(opcode: Int, body: String) {
        when (opcode) {
            OP_PING -> runCatching { send(OP_PONG) }
            OP_PLAYBACK_UPDATE -> {
                val j = runCatching { JSONObject(body) }.getOrNull() ?: return
                if (j.has("time")) {
                    lastTime = j.optDouble("time", lastTime)
                    lastTimeAt = System.currentTimeMillis()
                }
                j.optDouble("duration", -1.0).takeIf { it > 0 }?.let { duration = it }
                if (j.has("state")) {
                    val prev = state
                    state = j.optInt("state", state)
                    if (state == 0 && prev != 0 && lastTime > 0) onEnded?.invoke(null)
                }
            }
            OP_PLAYBACK_ERROR -> {
                val msg = runCatching { JSONObject(body).optString("message") }.getOrNull()
                onEnded?.invoke(msg?.takeIf { it.isNotBlank() } ?: "The receiver couldn't play this stream")
            }
        }
    }

    companion object {
        private const val OP_PLAY = 1
        private const val OP_PAUSE = 2
        private const val OP_RESUME = 3
        private const val OP_STOP = 4
        private const val OP_SEEK = 5
        private const val OP_PLAYBACK_UPDATE = 6
        private const val OP_PLAYBACK_ERROR = 9
        // 11 is Version (receiver -> sender), ignored here.
        private const val OP_PING = 12
        private const val OP_PONG = 13
        private const val MAX_PACKET = 32_000

        /** Connects and starts [url] (optionally with request [headers] the receiver should send). Blocking. */
        fun start(device: CastDevice, url: String, mime: String, startSec: Double, headers: Map<String, String>): FCastSession {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(device.host, device.port), 6_000)
                val s = FCastSession(device, socket)
                val play = JSONObject().put("container", mime).put("url", url).put("time", startSec.coerceAtLeast(0.0))
                if (headers.isNotEmpty()) play.put("headers", JSONObject(headers))
                s.send(OP_PLAY, play)
                s.lastTime = startSec.coerceAtLeast(0.0)
                s.lastTimeAt = System.currentTimeMillis()
                Thread({ s.readLoop() }, "cosmistream-fcast-read").apply { isDaemon = true; start() }
                return s
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw if (e is IOException) e else IOException(e.message ?: e.javaClass.simpleName, e)
            }
        }
    }
}
