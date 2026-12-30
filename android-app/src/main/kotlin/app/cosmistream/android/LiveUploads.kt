package app.cosmistream.android

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * The playlist and TV guide the user uploaded. They are the only copy (not a cache), and a playlist carries the
 * provider's username and password, so they are sealed ([SealedFiles]) with care:
 * - without a key a file is kept in the clear, as before, rather than lost;
 * - a plain file is deleted only once its sealed copy is on the disk, opens and matches;
 * - a sealed file that can't be opened is never deleted here: only replacing or clearing it does that.
 * Where both forms exist (a killed run), the newer one counts. Nothing about the contents is logged.
 */
internal class LiveUploads(private val dir: File, private val box: () -> SecretBox?) {
    enum class Kind(val fileName: String, val maxBytes: Long) {
        // Room above the 12 MB import limit: text saved again as UTF-8 can grow.
        PLAYLIST("live_uploaded.m3u", 40L shl 20),
        GUIDE("live_uploaded.epg", XmltvEpg.MAX_FILE_BYTES)
    }

    /** The sealed file is there, but there is no key to open it with right now. */
    class Locked : IOException("The saved file can't be opened right now")

    private fun plain(kind: Kind) = File(dir, kind.fileName)
    private fun sealedFile(kind: Kind) = File(dir, kind.fileName + SealedFiles.SUFFIX)

    /** The file that counts: null when there is none. */
    private fun current(kind: Kind): File? {
        val p = plain(kind)
        val s = sealedFile(kind)
        return when {
            p.isFile && (!s.isFile || p.lastModified() > s.lastModified()) -> p
            s.isFile -> s
            else -> null
        }
    }

    fun exists(kind: Kind): Boolean = current(kind) != null

    private fun chunks(file: File, name: String, key: SecretBox) =
        SealedFiles.ChunkInput(DataInputStream(file.inputStream().buffered(SealedFiles.CHUNK)), key, name)

    /**
     * The upload's bytes, decrypted as they are read; null when there is none. Throws [Locked] without a key, and
     * reading throws [SealedFiles.Damaged] when the file can't be opened with it.
     */
    fun open(kind: Kind): InputStream? {
        val f = current(kind) ?: return null
        if (f.name.endsWith(SealedFiles.SUFFIX)) return chunks(f, f.name, box() ?: throw Locked())
        // Just sealed and removed by [migrate]: read the sealed one.
        return try { f.inputStream() } catch (e: java.io.FileNotFoundException) { if (sealedFile(kind).isFile) open(kind) else throw e }
    }

    /** A sealed upload the key at hand can't open (the key was lost, or the file is damaged). */
    fun unreadable(kind: Kind): Boolean {
        val f = current(kind)?.takeIf { it.name.endsWith(SealedFiles.SUFFIX) } ?: return false
        val key = box() ?: return false
        return try {
            chunks(f, f.name, key).use { it.read() }
            false
        } catch (e: SealedFiles.Damaged) {
            true
        } catch (e: IOException) {
            false
        }
    }

    /**
     * Replaces the upload with the bytes of [input], sealed when there is a key. Returns how many there were. Throws,
     * keeping the old upload, when they can't be read or written, or are fewer than [minBytes].
     */
    fun save(kind: Kind, input: InputStream, minBytes: Long = 1): Long {
        val key = box()
        val target = if (key != null) sealedFile(kind) else plain(kind)
        dir.mkdirs()
        val tmp = File.createTempFile(target.name, PART, dir)
        try {
            var count = 0L
            sink(tmp, target.name, key, kind).use { out ->
                val buf = ByteArray(SealedFiles.CHUNK)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    count += n
                    if (count > kind.maxBytes) throw IOException("File is too large")
                    out.write(buf, 0, n)
                }
            }
            if (count < minBytes) throw IOException("File is empty")
            sync(tmp)
            synchronized(lock) {
                generation++
                if (!tmp.renameTo(target)) throw IOException("Couldn't save the file")
                (if (key != null) plain(kind) else sealedFile(kind)).delete()
            }
            return count
        } finally {
            tmp.delete()
        }
    }

    fun delete(kind: Kind) = synchronized(lock) {
        generation++
        plain(kind).delete()
        sealedFile(kind).delete()
        Unit
    }

    /** Seals what older versions (or a time without a key) left in the clear. Safe to stop anywhere and run again. */
    fun migrate(now: Long = System.currentTimeMillis()) {
        // Half-written files of a killed run; they can hold the plain text.
        dir.listFiles { f -> f.name.startsWith("live_uploaded.") && f.name.endsWith(PART) && now - f.lastModified() > STALE_MS }
            ?.forEach { it.delete() }
        for (kind in Kind.values()) runCatching { migrate(kind) }
    }

    private fun migrate(kind: Kind) {
        val started = synchronized(lock) { generation }
        val from = plain(kind).takeIf { it.isFile } ?: return
        val key = box() ?: return
        val to = sealedFile(kind)
        // A sealed copy at least as new that opens to its end: the run that made it was stopped before the delete.
        if (to.isFile && to.lastModified() >= from.lastModified() &&
            runCatching { digest(chunks(to, to.name, key)) }.isSuccess) {
            synchronized(lock) { if (generation == started) from.delete() }
            return
        }
        val tmp = File.createTempFile(to.name, PART, dir)
        try {
            val original = MessageDigest.getInstance("SHA-256")
            sink(tmp, to.name, key, kind).use { out ->
                from.inputStream().use { input ->
                    val buf = ByteArray(SealedFiles.CHUNK)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        original.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            }
            sync(tmp)
            if (!digest(chunks(tmp, to.name, key)).contentEquals(original.digest())) return
            synchronized(lock) {
                // Replaced or cleared meanwhile: leave that as it is.
                if (generation == started && tmp.renameTo(to)) from.delete()
            }
        } finally {
            tmp.delete()
        }
    }

    private fun sink(file: File, name: String, key: SecretBox?, kind: Kind): OutputStream =
        if (key == null) file.outputStream()
        else SealedFiles.ChunkOutput(DataOutputStream(file.outputStream().buffered(SealedFiles.CHUNK)), key, name, kind.maxBytes)

    private fun sync(file: File) = java.io.FileOutputStream(file, true).use { it.fd.sync() }

    private fun digest(input: InputStream): ByteArray = input.use {
        val d = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(SealedFiles.CHUNK)
        while (true) {
            val n = it.read(buf)
            if (n < 0) break
            d.update(buf, 0, n)
        }
        d.digest()
    }

    companion object {
        private const val PART = ".part"
        private const val STALE_MS = 3_600_000L
        /** One for the process: an activity made again must not undo another's write. */
        private val lock = Any()
        private var generation = 0

        const val PLAYLIST_UNREADABLE = "The saved playlist can't be opened on this device. Add your playlist again."
        const val GUIDE_UNREADABLE = "The saved TV guide can't be opened on this device. Add your TV guide again."
    }
}
