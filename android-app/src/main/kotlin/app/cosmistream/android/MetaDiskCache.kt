package app.cosmistream.android

import java.io.File
import java.security.MessageDigest

/**
 * Offline metadata: Cinemeta's answers (title details with episodes and cast, the top catalogs) kept on disk. Every
 * successful answer is stored; when the network fails, the stored one is used, so titles opened before keep their
 * page and Home keeps its rows without a connection. At most [MAX_FILES] answers / [MAX_BYTES], oldest out first.
 */
internal object MetaDiskCache {
    private const val MAX_FILES = 3000
    private const val MAX_BYTES = 40L * 1024 * 1024

    /** Set once at start-up (the app's no-backup files folder); null keeps the cache off. */
    @Volatile var dir: File? = null
    private var writes = 0

    private fun fileFor(url: String): File? {
        val d = dir ?: return null
        return File(d, hex(MessageDigest.getInstance("SHA-256").digest(url.toByteArray()), 20) + ".json")
    }

    fun put(url: String, body: String) {
        val f = fileFor(url) ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(body, Charsets.UTF_8)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            if (++writes % 50 == 0) prune()
        }
    }

    fun get(url: String): String? {
        val f = fileFor(url) ?: return null
        return runCatching { if (f.isFile) f.readText(Charsets.UTF_8).also { f.setLastModified(System.currentTimeMillis()) } else null }.getOrNull()
    }

    /** The saved answer if it is younger than [maxAgeMs]. */
    fun recent(url: String, maxAgeMs: Long): String? {
        val f = fileFor(url) ?: return null
        val age = System.currentTimeMillis() - f.lastModified()
        return if (age in 0..maxAgeMs) runCatching { f.readText(Charsets.UTF_8) }.getOrNull() else null
    }

    /** The first [bytes] of [digest] in hex, without a format() (and its Formatter) per byte. */
    fun hex(digest: ByteArray, bytes: Int = digest.size): String {
        val out = CharArray(bytes * 2)
        for (i in 0 until bytes) {
            val b = digest[i].toInt() and 0xff
            out[i * 2] = HEX[b shr 4]
            out[i * 2 + 1] = HEX[b and 15]
        }
        return String(out)
    }

    private const val HEX = "0123456789abcdef"

    /** Oldest files out until under the limits. */
    private fun prune() {
        // Each time and size read once: sorting asked the file system again at every comparison.
        val files = dir?.listFiles { f -> f.name.endsWith(".json") }?.map { Triple(it, it.lastModified(), it.length()) }
            ?.sortedBy { it.second } ?: return
        var total = files.sumOf { it.third }
        var count = files.size
        for ((f, _, length) in files) {
            if (count <= MAX_FILES && total <= MAX_BYTES) break
            total -= length; count--
            f.delete()
        }
    }
}
