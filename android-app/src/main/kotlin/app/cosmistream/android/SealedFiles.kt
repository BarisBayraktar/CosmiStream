package app.cosmistream.android

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Cache files encrypted with the app's Keystore-wrapped key, for copies of what can carry a sign-in (playlists,
 * stream lists with signed links, add-on addresses with tokens). A file is a list of separately sealed chunks, the
 * last one marked, each bound to the file's name and its place, so a cut-off, changed or renamed file is refused.
 * Without a key nothing is written. Nothing about the contents is logged.
 */
internal object SealedFiles {
    const val CHUNK = 64 * 1024
    /** Small cache entries end in this; anything else in their folders is an old plain copy or a leftover. */
    const val SUFFIX = ".sealed"

    /** The file is cut off, was changed, or was sealed with another key. */
    class Damaged : IOException("damaged copy")

    /**
     * Replaces [file] with [text], through a temporary file. False when it couldn't be kept (no key, too large, disk);
     * then no older [file] is left either.
     */
    fun writeText(file: File, box: SecretBox?, text: String, maxBytes: Int): Boolean {
        var tmp: File? = null
        val saved = box != null && runCatching {
            val bytes = text.toByteArray()
            val dir = file.parentFile
            if (bytes.size > maxBytes || dir == null) return@runCatching false
            dir.mkdirs()
            val t = File.createTempFile(file.name, ".tmp", dir).also { tmp = it }
            ChunkOutput(DataOutputStream(t.outputStream().buffered()), box, file.name, maxBytes.toLong()).use { it.write(bytes) }
            t.renameTo(file)
        }.getOrDefault(false)
        if (!saved) {
            tmp?.delete()
            file.delete()
        }
        return saved
    }

    /** The text of [file]; null when there is none or no key. One that can't be opened is deleted. */
    fun readText(file: File, box: SecretBox?): String? {
        if (box == null || !file.isFile) return null
        return runCatching {
            ChunkInput(DataInputStream(file.inputStream().buffered()), box, file.name).use { String(it.readBytes()) }
        }.getOrElse {
            file.delete()
            null
        }
    }

    /** Removes what isn't sealed from a folder of sealed entries: copies older versions wrote in the clear. */
    fun dropPlain(dir: File?) {
        dir?.listFiles()?.forEach { if (!it.name.endsWith(SUFFIX)) it.delete() }
    }

    class ChunkOutput(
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
            val sealed = box.sealBytes(aad(name, index++, last), buf, filled)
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

    class ChunkInput(private val input: DataInputStream, private val box: SecretBox, private val name: String) : InputStream() {
        private var chunk = ByteArray(0)
        private var at = 0
        private var index = 0
        private var last = false

        /** False at the end. A file that stops before its last chunk, or was changed, throws. */
        private fun fill(): Boolean {
            while (at >= chunk.size) {
                if (last) return false
                val header: Int
                val sealed: ByteArray
                try {
                    header = input.readInt()
                    val size = Math.abs(header)
                    if (size <= 0 || size > CHUNK + 64) throw Damaged()
                    sealed = ByteArray(size).also { input.readFully(it) }
                } catch (e: java.io.EOFException) {
                    throw Damaged()
                }
                last = header < 0
                chunk = try {
                    box.openBytes(aad(name, index++, last), sealed)
                } catch (e: java.security.GeneralSecurityException) {
                    throw Damaged()
                }
                at = 0
            }
            return true
        }

        override fun read(): Int = if (fill()) chunk[at++].toInt() and 0xff else -1

        /** More than nothing until the end: a gzip reader looks for a further member only then. */
        override fun available(): Int = if (at < chunk.size) chunk.size - at else if (last) 0 else 1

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

    private fun aad(name: String, index: Int, last: Boolean) = "$name|$index|$last".toByteArray()
}
