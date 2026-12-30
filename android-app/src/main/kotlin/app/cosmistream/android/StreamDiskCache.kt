package app.cosmistream.android

import java.io.File
import java.security.MessageDigest

/**
 * Small on-disk cache of a title's stream lists (JSON text, one file per key, encrypted: [SealedFiles], since stream
 * addresses can be signed links), so the streams of a title opened
 * in the last [maxAgeMs] show at once, also after the app was closed or killed (weak TV boxes kill it often).
 * At most [MAX_FILES] entries; the oldest go first.
 */
internal object StreamDiskCache {
    @Volatile var dir: File? = null
    /** The key; while there is none, nothing is kept on disk. */
    @Volatile var box: () -> SecretBox? = { null }
    private const val MAX_FILES = 300
    private const val MAX_BYTES = 8 * 1024 * 1024

    private fun fileFor(key: String): File? {
        val d = dir ?: return null
        val hash = MetaDiskCache.hex(MessageDigest.getInstance("SHA-1").digest(key.toByteArray()))
        return File(d, hash + SealedFiles.SUFFIX)
    }

    /** The text stored for [key] if it is younger than [maxAgeMs], else null. */
    fun get(key: String, maxAgeMs: Long): String? {
        val f = fileFor(key) ?: return null
        if (!f.isFile || System.currentTimeMillis() - f.lastModified() > maxAgeMs) return null
        return SealedFiles.readText(f, box())
    }

    fun put(key: String, text: String) {
        val f = fileFor(key) ?: return
        if (SealedFiles.writeText(f, box(), text, MAX_BYTES)) prune(f.parentFile ?: return)
    }

    fun remove(key: String) {
        fileFor(key)?.delete()
    }

    fun clear() {
        dir?.listFiles()?.forEach { it.delete() }
    }

    private fun prune(d: File) {
        val files = d.listFiles { x -> x.name.endsWith(SealedFiles.SUFFIX) } ?: return
        if (files.size <= MAX_FILES) return
        files.map { it to it.lastModified() }.sortedBy { it.second }.take(files.size - MAX_FILES).forEach { it.first.delete() }
    }
}
