package app.cosmistream.android

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Live TV recording, as in the desktop app's Recorder.java: a channel (or a catch-up programme) saved to a file
 * from a start time to a stop time. Plain streams are copied (reconnecting until the stop time); HLS is followed
 * from the best variant, AES-128 segments decrypted, fMP4 saved as .mp4. [RecordingService] keeps the process
 * alive while a recording waits or runs.
 */
internal object Recorder {
    enum class State { WAITING, RECORDING, DONE, FAILED, CANCELLED }

    class Job(val title: String, val folder: File, val startAtMs: Long, val stopAtMs: Long) {
        @Volatile var state = State.WAITING
        @Volatile var bytes = 0L
        @Volatile var file: File? = null
        @Volatile var error: String? = null
        @Volatile var mp4 = false
        /** Where the finished file was moved (a content:// address in Movies/CosmiStream), else null. */
        @Volatile var uri: String? = null
        @Volatile internal var thread: Thread? = null
        val active get() = state == State.WAITING || state == State.RECORDING
        fun cancel() {
            if (!active) return
            state = State.CANCELLED
            thread?.interrupt()
        }
    }

    val jobs = CopyOnWriteArrayList<Job>()
    fun hasActive() = jobs.any { it.active }

    fun start(title: String, source: () -> String, headers: Map<String, String>, folder: File, startAtMs: Long, stopAtMs: Long,
              done: ((Job) -> Unit)? = null): Job {
        val job = Job(title, folder, startAtMs, stopAtMs)
        jobs += job
        val t = Thread({
            // Background priority: a recording must never take CPU from the UI or the player (weak TV boxes).
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            try {
                val wait = startAtMs - System.currentTimeMillis()
                if (wait > 0) Thread.sleep(wait)
                if (job.state != State.CANCELLED) {
                    job.state = State.RECORDING
                    record(job, source(), headers)
                    if (job.state == State.RECORDING) job.state = if (job.bytes > 0) State.DONE else State.FAILED
                    if (job.state == State.FAILED && job.error == null) job.error = "Nothing was received"
                }
            } catch (e: InterruptedException) {
                if (job.state != State.CANCELLED) job.state = State.FAILED
            } catch (e: Exception) {
                if (job.state != State.CANCELLED) {
                    job.error = e.message ?: e.javaClass.simpleName
                    job.state = if (job.bytes > 0) State.DONE else State.FAILED
                }
            } finally {
                finish(job)
                done?.invoke(job)
            }
        }, "cosmistream-record")
        t.isDaemon = true
        job.thread = t
        t.start()
        return job
    }

    fun fileName(title: String, startMs: Long): String {
        var safe = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), " ").replace(Regex("\\s+"), " ").trim()
        if (safe.length > 90) safe = safe.substring(0, 90).trim()
        val whenStr = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm").format(Instant.ofEpochMilli(startMs).atZone(ZoneId.systemDefault()))
        return (safe.ifEmpty { "Recording" }) + " " + whenStr
    }

    private fun partFile(job: Job): File {
        job.folder.mkdirs()
        return File(job.folder, fileName(job.title, maxOf(job.startAtMs, System.currentTimeMillis())) + ".part").also { job.file = it }
    }

    private fun finish(job: Job) {
        val p = job.file ?: return
        if (!p.name.endsWith(".part")) return
        if (job.bytes == 0L) { p.delete(); job.file = null; return }
        val base = p.name.removeSuffix(".part")
        val ext = if (job.mp4) ".mp4" else ".ts"
        var out = File(p.parentFile, base + ext)
        var i = 2
        while (out.exists()) out = File(p.parentFile, "$base (${i++})$ext")
        if (p.renameTo(out)) job.file = out
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            for ((k, v) in headers) if (v.isNotBlank()) setRequestProperty(k, v)
            if (headers.keys.none { it.equals("User-Agent", true) }) setRequestProperty("User-Agent", "CosmiStream-Android")
        }

    private fun record(job: Job, url: String, headers: Map<String, String>) {
        var hls = ".m3u8" in url.lowercase(Locale.ROOT)
        if (!hls) {
            val c = open(url, headers)
            try {
                if (c.responseCode / 100 != 2) throw IOException("The stream answered HTTP ${c.responseCode}")
                val type = c.contentType.orEmpty().lowercase(Locale.ROOT)
                val input = c.inputStream
                val head = ByteArray(7)
                var n = 0
                while (n < 7) { val r = input.read(head, n, 7 - n); if (r < 0) break; n += r }
                if ("mpegurl" in type || String(head, 0, n, Charsets.ISO_8859_1).startsWith("#EXTM3U")) {
                    hls = true
                } else {
                    partFile(job).outputStream().use { out ->
                        out.write(head, 0, n); job.bytes += n
                        copyUntilStop(job, input, out)
                    }
                }
            } finally {
                c.disconnect()
            }
            if (!hls) {
                while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
                    Thread.sleep(2000)
                    val again = runCatching { open(url, headers) }.getOrNull() ?: continue
                    try {
                        if (again.responseCode / 100 != 2) continue
                        java.io.FileOutputStream(job.file!!, true).use { out -> copyUntilStop(job, again.inputStream, out) }
                    } catch (e: IOException) {
                        // Try again until the stop time.
                    } finally {
                        again.disconnect()
                    }
                }
                return
            }
        }
        recordHls(job, url, headers)
    }

    private fun copyUntilStop(job: Job, input: InputStream, out: OutputStream) {
        val buf = ByteArray(64 * 1024)
        input.use {
            while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
                val n = it.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                job.bytes += n
            }
        }
    }

    private fun bytes(url: String, headers: Map<String, String>): ByteArray {
        val c = open(url, headers)
        try {
            if (c.responseCode / 100 != 2) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    data class Segment(val seq: Long, val url: String, val keyUrl: String?, val iv: ByteArray?, val mapUrl: String?)

    fun bestVariant(base: String, playlist: String): String? {
        var best: String? = null
        var bestBw = -1L
        val lines = playlist.lines()
        for (i in lines.indices) {
            if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue
            val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val u = lines.drop(i + 1).map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
            if (bw > bestBw) { bestBw = bw; best = resolve(base, u) }
        }
        return best
    }

    fun segments(base: String, playlist: String): List<Segment> {
        val out = ArrayList<Segment>()
        var seq = 0L
        var keyUrl: String? = null
        var iv: ByteArray? = null
        var map: String? = null
        val uriRe = Regex("URI=\"([^\"]+)\"")
        for (raw in playlist.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = line.substring(22).trim().toLongOrNull() ?: seq
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([A-Z0-9-]+)").find(line)?.groupValues?.get(1) ?: "NONE"
                    when (method) {
                        "NONE" -> { keyUrl = null; iv = null }
                        "AES-128" -> {
                            keyUrl = uriRe.find(line)?.groupValues?.get(1)?.let { resolve(base, it) }
                            iv = Regex("IV=0[xX]([0-9a-fA-F]+)").find(line)?.groupValues?.get(1)?.let { hex(it) }
                        }
                        else -> throw IllegalStateException("This channel's stream is DRM-protected ($method) and can't be recorded")
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> map = uriRe.find(line)?.groupValues?.get(1)?.let { resolve(base, it) }
                line.isNotEmpty() && !line.startsWith("#") -> out += Segment(seq++, resolve(base, line), keyUrl, iv, map)
            }
        }
        return out
    }

    private fun recordHls(job: Job, url: String, headers: Map<String, String>) {
        val first = String(bytes(url, headers), Charsets.UTF_8)
        val variant = bestVariant(url, first)
        val media = variant ?: url
        val seen = HashSet<Long>()
        val keys = HashMap<String, ByteArray>()
        var writtenMap: String? = null
        var failures = 0
        val buf = ByteArray(64 * 1024) // one buffer for every segment: no per-segment allocations (GC on low-RAM boxes)
        partFile(job).outputStream().buffered(256 * 1024).use { out ->
            var playlist: String? = if (variant == null) first else null
            while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
                try {
                    val pl = playlist ?: String(bytes(media, headers), Charsets.UTF_8)
                    for (s in segments(media, pl)) {
                        if (job.state != State.RECORDING || System.currentTimeMillis() >= job.stopAtMs) break
                        if (!seen.add(s.seq)) continue
                        if (s.mapUrl != null && s.mapUrl != writtenMap) {
                            val init = bytes(s.mapUrl, headers)
                            out.write(init); job.bytes += init.size
                            writtenMap = s.mapUrl
                            job.mp4 = true
                        }
                        val key = s.keyUrl?.let { k -> keys.getOrPut(k) { bytes(k, headers) } }
                        streamSegment(job, s.url, headers, key, s.iv ?: seqIv(s.seq), out, buf)
                    }
                    failures = 0
                    if ("#EXT-X-ENDLIST" in pl) return
                    val target = Regex("#EXT-X-TARGETDURATION:(\\d+)").find(pl)?.groupValues?.get(1)?.toIntOrNull() ?: 6
                    Thread.sleep(maxOf(1000L, target * 500L))
                } catch (e: IOException) {
                    if (++failures >= 8) throw e
                    Thread.sleep(2000)
                }
                playlist = null
            }
        }
    }

    /** Copies one segment to [out] through [buf], decrypting AES-128 on the fly; never holds the whole segment. */
    private fun streamSegment(job: Job, url: String, headers: Map<String, String>, key: ByteArray?, iv: ByteArray,
                              out: OutputStream, buf: ByteArray) {
        val c = open(url, headers)
        try {
            if (c.responseCode / 100 != 2) throw IOException("HTTP ${c.responseCode}")
            var input: InputStream = c.inputStream
            if (key != null) {
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                input = javax.crypto.CipherInputStream(input, cipher)
            }
            input.use {
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    out.write(buf, 0, n)
                    job.bytes += n
                }
            }
        } finally {
            c.disconnect()
        }
    }

    fun decrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray = try {
        Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(data)
        }
    } catch (e: java.security.GeneralSecurityException) {
        throw IOException("A segment couldn't be decrypted")
    }

    private fun seqIv(seq: Long): ByteArray {
        val iv = ByteArray(16)
        var v = seq
        for (i in 15 downTo 8) { iv[i] = v.toByte(); v = v ushr 8 }
        return iv
    }

    private fun hex(h0: String): ByteArray {
        val h = if (h0.length % 2 == 1) "0$h0" else h0
        val raw = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val out = ByteArray(16)
        System.arraycopy(raw, maxOf(0, raw.size - 16), out, maxOf(0, 16 - raw.size), minOf(16, raw.size))
        return out
    }

    fun resolve(base: String, ref: String): String = runCatching { URI(base).resolve(ref.replace(" ", "%20")).toString() }.getOrDefault(ref)
}
