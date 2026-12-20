package app.cosmistream.player

import app.cosmistream.hdr.HdrDecision
import app.cosmistream.playback.MediaChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.roundToLong
import java.io.ByteArrayOutputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

/**
 * mpv controller using its JSON IPC protocol. Requires mpv installed on the host.
 */
class MpvIpcPlayer(
    private val socket: Path = defaultSocketPath()
) : Player, AutoCloseable {

    private var process: Process? = null
    private var pendingHdr: HdrDecision? = null

    @Synchronized
    override fun open(uri: String) {
        val safeUri = validatePlayableTarget(uri)
        ensureStarted()
        command("loadfile", safeUri, "replace")
    }

    @Synchronized
    override fun play() {
        if (process?.isAlive == true) {
            setProperty("pause", false)
        }
    }

    @Synchronized
    override fun pause() {
        if (process?.isAlive == true) {
            setProperty("pause", true)
        }
    }

    @Synchronized
    override fun seekTo(ms: Long) {
        require(ms >= 0L) { "Seek position must be non-negative" }
        if (process?.isAlive == true) {
            command("seek", ms / 1000.0, "absolute", "exact")
        }
    }

    @Synchronized
    override fun stop() {
        val proc = process
        if (proc != null) {
            if (proc.isAlive) {
                runCatching { sendCommand(formatCommand("stop")) }
                proc.destroy()
            }
            process = null
        }
        runCatching { Files.deleteIfExists(socket) }
    }

    override fun close() = stop()

    @Synchronized
    fun applyHdr(decision: HdrDecision) {
        pendingHdr = decision
        if (process?.isAlive == true) {
            applyHdrNow(decision)
        }
    }

    @Synchronized
    fun getPositionMs(): Long? {
        if (process?.isAlive != true) return null
        return parseNumericProperty(sendCommand(formatCommand("get_property", "time-pos")))
            ?.times(1000.0)?.roundToLong()
    }

    @Synchronized
    fun getDurationMs(): Long? {
        if (process?.isAlive != true) return null
        return parseNumericProperty(sendCommand(formatCommand("get_property", "duration")))
            ?.times(1000.0)?.roundToLong()
    }

    @Synchronized
    fun getChapters(): List<MediaChapter> {
        if (process?.isAlive != true) return emptyList()
        val durationMs = getDurationMs()
        val raw = sendCommand(formatCommand("get_property", "chapter-list"))
        return parseChapterList(raw, durationMs)
    }

    @Synchronized
    fun showOsdMessage(text: String, durationMs: Int = 2500) {
        if (process?.isAlive == true) {
            val clean = text.replace(Regex("[\\r\\n\\u0000]"), " ").trim()
            if (clean.isNotEmpty()) {
                command("show-text", clean, durationMs.coerceIn(500, 15_000))
            }
        }
    }

    private fun applyHdrNow(decision: HdrDecision) {
        if (decision.toneMapped) {
            setProperty("target-colorspace-hint", false)
            setProperty("tone-mapping", "auto")
        } else {
            setProperty("target-colorspace-hint", true)
        }
    }

    private fun ensureStarted() {
        if (process?.isAlive == true) return
        val parent = socket.parent
        if (parent != null && !Files.exists(parent)) {
            createPrivateDirectory(parent)
        }
        Files.deleteIfExists(socket)

        val started = ProcessBuilder(
            "mpv",
            "--idle=yes",
            "--force-window=yes",
            "--input-ipc-server=$socket",
            "--vo=gpu-next",
            "--hwdec=auto-safe",
            "--target-colorspace-hint=yes"
        ).inheritIO().start()
        process = started

        var connected = false
        repeat(50) {
            if (!started.isAlive) {
                process = null
                error("mpv exited early with code ${started.exitValue()}")
            }
            if (Files.exists(socket)) {
                val probeOk = runCatching {
                    SocketChannel.open(StandardProtocolFamily.UNIX).use { ch ->
                        ch.connect(UnixDomainSocketAddress.of(socket))
                    }
                    true
                }.getOrDefault(false)
                if (probeOk) {
                    connected = true
                    return@repeat
                }
            }
            Thread.sleep(50)
        }
        if (!connected) {
            started.destroy()
            process = null
            error("mpv IPC socket did not become ready: $socket")
        }
        pendingHdr?.let { applyHdrNow(it) }
    }

    private fun setProperty(name: String, value: Any) {
        command("set_property", name, value)
    }

    private fun command(vararg args: Any) {
        ensureStarted()
        sendCommand(formatCommand(*args))
    }

    private fun sendCommand(payload: String): String {
        SocketChannel.open(StandardProtocolFamily.UNIX).use { ch ->
            ch.connect(UnixDomainSocketAddress.of(socket))
            val outBuf = ByteBuffer.wrap(payload.toByteArray(StandardCharsets.UTF_8))
            while (outBuf.hasRemaining()) {
                ch.write(outBuf)
            }
            // Read one JSON-IPC response line (best effort).
            val reply = ByteArrayOutputStream()
            val readBuf = ByteBuffer.allocate(1024)
            while (reply.size() < 65536) {
                readBuf.clear()
                val n = ch.read(readBuf)
                if (n <= 0) break
                val arr = readBuf.array()
                var newlineIdx = -1
                for (i in 0 until n) {
                    if (arr[i] == '\n'.code.toByte()) {
                        newlineIdx = i
                        break
                    }
                }
                if (newlineIdx >= 0) {
                    reply.write(arr, 0, newlineIdx)
                    break
                }
                reply.write(arr, 0, n)
            }
            return reply.toString(StandardCharsets.UTF_8)
        }
    }

    internal companion object {
        private val ipcJson = Json { ignoreUnknownKeys = true }

        fun parseNumericProperty(replyJson: String): Double? = runCatching {
            val obj = ipcJson.parseToJsonElement(replyJson).jsonObject
            if ((obj["error"] as? JsonPrimitive)?.contentOrNull != "success") return@runCatching null
            (obj["data"] as? JsonPrimitive)?.doubleOrNull
        }.getOrNull()

        fun parseChapterList(replyJson: String, durationMs: Long? = null): List<MediaChapter> = runCatching {
            val obj = ipcJson.parseToJsonElement(replyJson).jsonObject
            if ((obj["error"] as? JsonPrimitive)?.contentOrNull != "success") return@runCatching emptyList()
            val list = obj["data"] as? JsonArray ?: return@runCatching emptyList()
            val rawChapters = list.mapNotNull { elem ->
                val ch = elem as? JsonObject ?: return@mapNotNull null
                val title = (ch["title"] as? JsonPrimitive)?.contentOrNull ?: ""
                val startSec = (ch["time"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                title to (startSec * 1000.0).roundToLong().coerceAtLeast(0L)
            }
            rawChapters.mapIndexedNotNull { idx, (title, startMs) ->
                val endMs = rawChapters.getOrNull(idx + 1)?.second ?: durationMs ?: return@mapIndexedNotNull null
                if (endMs > startMs) MediaChapter(title, startMs, endMs) else null
            }
        }.getOrDefault(emptyList())

        fun formatCommand(vararg args: Any?): String {
            val elements: List<JsonElement> = args.map { v ->
                when (v) {
                    null -> JsonNull
                    is Boolean -> JsonPrimitive(v)
                    is Number -> JsonPrimitive(v)
                    else -> JsonPrimitive(v.toString())
                }
            }
            val obj = buildJsonObject {
                put("command", JsonArray(elements))
            }
            return obj.toString() + "\n"
        }

        fun validatePlayableTarget(uri: String): String {
            val trimmed = uri.trim()
            require(trimmed.isNotEmpty()) { "Media URI must not be blank" }
            require(trimmed.none { it == '\r' || it == '\n' || it == '\u0000' }) {
                "Media URI contains illegal control characters"
            }
            val lower = trimmed.lowercase()
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                return trimmed
            }
            if (lower.contains("://")) {
                throw IllegalArgumentException("Unsupported media URI scheme")
            }
            require(!trimmed.startsWith("-")) {
                "Local media path must not start with '-'"
            }
            return trimmed
        }

        fun defaultSocketPath(): Path {
            val runtimeDir = System.getenv("XDG_RUNTIME_DIR")
                ?.takeIf { it.isNotBlank() }
                ?.let { Path.of(it, "cosmistream") }
            val dir = if (runtimeDir != null) {
                createPrivateDirectory(runtimeDir)
                runtimeDir
            } else {
                Files.createTempDirectory(
                    "cosmistream-mpv-",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
                )
            }
            val pid = ProcessHandle.current().pid()
            val id = UUID.randomUUID().toString().substring(0, 8)
            return dir.resolve("mpv-$pid-$id.sock")
        }

        private fun createPrivateDirectory(dir: Path) {
            if (!Files.exists(dir)) {
                runCatching {
                    Files.createDirectories(
                        dir,
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
                    )
                }.onFailure {
                    Files.createDirectories(dir)
                }
            }
        }
    }
}
