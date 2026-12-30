package app.cosmistream.android

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.GZIPOutputStream

/**
 * The on-device copy of the Live TV playlist and guide, so the page opens from it while a fresh one downloads.
 * Playlist addresses (and the stream addresses inside) carry the provider's username and password, so:
 * it lives in the app's private cache directory (never backed up or transferred; "Clear cache" removes it), it is
 * encrypted with the app's Keystore-wrapped key (no key, no copy), and nothing about it is logged.
 *
 * One entry per kind: saving another address drops the previous one. A file is a list of separately sealed chunks,
 * the last one marked, so it is read as a stream and a cut-off or changed file is refused. Writes go to a temporary
 * file that replaces the old one only once complete.
 */
internal class LiveCache(private val dir: File, private val box: () -> SecretBox?) {
    enum class Kind(val maxBytes: Long) { PLAYLIST(32L shl 20), GUIDE(64L shl 20) }

    /** The address each kind is for now; a slower download of another one must not be saved. */
    private val wanted = HashMap<Kind, String>()
    private var generation = 0

    private fun file(kind: Kind, address: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "${kind.name.lowercase()}-$hash")
    }

    /** Keeps only the copy for [address] of this kind (none when null). */
    @Synchronized fun retain(kind: Kind, address: String?) {
        wanted[kind] = address.orEmpty()
        val keep = address?.let { file(kind, it).name }
        dir.listFiles()?.forEach { if (it.name.startsWith("${kind.name.lowercase()}-") && it.name != keep && !it.name.endsWith(".tmp")) it.delete() }
    }

    @Synchronized fun clear() {
        generation++
        wanted.clear()
        dir.listFiles()?.forEach { it.delete() }
    }

    /** Milliseconds since the copy was saved; null when there is none. */
    fun age(kind: Kind, address: String, now: Long = System.currentTimeMillis()): Long? =
        file(kind, address).takeIf { it.isFile }?.let { now - it.lastModified() }

    fun read(kind: Kind, address: String): InputStream? {
        val f = file(kind, address).takeIf { it.isFile } ?: return null
        val key = box() ?: return null
        return runCatching { ChunkInput(DataInputStream(f.inputStream().buffered(CHUNK)), key, f.name) }.getOrNull()
    }

    /** Somewhere to write a new copy; nothing changes until [Writer.commit]. Null when it can't be encrypted now. */
    fun write(kind: Kind, address: String, compress: Boolean = false): Writer? {
        val key = box() ?: return null
        val started = synchronized(this) { generation }
        return runCatching {
            dir.mkdirs()
            val target = file(kind, address)
            val tmp = File.createTempFile(target.name, ".tmp", dir)
            val chunks = ChunkOutput(DataOutputStream(tmp.outputStream().buffered(CHUNK)), key, target.name, kind.maxBytes)
            Writer(chunks, compress) { complete ->
                synchronized(this) {
                    val still = generation == started && (wanted[kind] == null || wanted[kind] == address)
                    if (!complete || !still || !tmp.renameTo(target)) {
                        tmp.delete()
                        false
                    } else {
                        retain(kind, address)
                        true
                    }
                }
            }
        }.getOrNull()
    }

    /**
     * Takes the bytes of a new copy. A failure (full disk, over the size limit) never reaches whoever is writing: the
     * copy is just not kept. With [compress], data that isn't gzip already is stored as gzip.
     */
    class Writer internal constructor(
        private val chunks: OutputStream,
        private val compress: Boolean,
        private val finish: (complete: Boolean) -> Boolean
    ) : OutputStream() {
        private var out: OutputStream? = null
        private var failed = false
        private var done = false
        private var first = -1

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (failed || done || len <= 0) return
            try {
                var from = off
                var left = len
                var target = out
                if (target == null) {
                    // Two bytes tell gzip from plain text; the first may arrive alone.
                    if (compress && first < 0 && left == 1) {
                        first = b[from].toInt() and 0xff
                        return
                    }
                    val b0 = if (first >= 0) first else b[from].toInt() and 0xff
                    val b1 = if (first >= 0) b[from].toInt() and 0xff else if (left > 1) b[from + 1].toInt() and 0xff else -1
                    target = if (compress && !(b0 == 0x1f && b1 == 0x8b)) {
                        object : GZIPOutputStream(chunks, 16 * 1024) { init { def.setLevel(Deflater.BEST_SPEED) } }
                    } else chunks
                    out = target
                    if (first >= 0) target.write(first)
                }
                target.write(b, from, left)
            } catch (e: IOException) {
                failed = true
            }
        }

        /** True when the copy was saved. */
        fun commit(): Boolean = end(true)

        fun abort() {
            end(false)
        }

        private fun end(keep: Boolean): Boolean {
            if (done) return false
            done = true
            val closed = runCatching { (out ?: chunks).close() }.isSuccess
            return finish(keep && closed && !failed && out != null)
        }
    }

    private class ChunkOutput(
        private val out: DataOutputStream,
        private val box: SecretBox,
        private val name: String,
        private val max: Long
    ) : OutputStream() {
        private val buf = ByteArray(CHUNK)
        private var filled = 0
        private var total = 0L
        private var index = 0
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            total += len
            if (total > max) throw IOException("too large to keep")
            var done = 0
            while (done < len) {
                // A full buffer is written only when more follows: the last chunk is marked as such.
                if (filled == buf.size) emit(last = false)
                val n = minOf(buf.size - filled, len - done)
                System.arraycopy(b, off + done, buf, filled, n)
                filled += n
                done += n
            }
        }

        private fun emit(last: Boolean) {
            val sealed = box.sealBytes(chunkAad(name, index++, last), buf, filled)
            out.writeInt(if (last) -sealed.size else sealed.size)
            out.write(sealed)
            filled = 0
        }

        override fun close() {
            if (closed) return
            closed = true
            out.use { if (total <= max) emit(last = true) }
        }
    }

    private class ChunkInput(private val input: DataInputStream, private val box: SecretBox, private val name: String) : InputStream() {
        private var chunk = ByteArray(0)
        private var at = 0
        private var index = 0
        private var last = false

        /** False at the end. A file that stops before its last chunk, or was changed, throws. */
        private fun fill(): Boolean {
            while (at >= chunk.size) {
                if (last) return false
                val header = input.readInt()
                val size = Math.abs(header)
                if (size <= 0 || size > CHUNK + 64) throw IOException("damaged copy")
                val sealed = ByteArray(size).also { input.readFully(it) }
                last = header < 0
                chunk = try {
                    box.openBytes(chunkAad(name, index++, last), sealed)
                } catch (e: java.security.GeneralSecurityException) {
                    throw IOException("damaged copy")
                }
                at = 0
            }
            return true
        }

        override fun read(): Int = if (fill()) chunk[at++].toInt() and 0xff else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val n = minOf(len, chunk.size - at)
            System.arraycopy(chunk, at, b, off, n)
            at += n
            return n
        }

        override fun close() = input.close()
    }

    private companion object {
        const val CHUNK = 64 * 1024
        fun chunkAad(name: String, index: Int, last: Boolean) = "$name|$index|$last".toByteArray()
    }
}
