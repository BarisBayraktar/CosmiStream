package app.cosmistream.android.cs

import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The data formats and path rules between the app and the isolated add-on process. No Android here. */
internal object KodiProtocol {
    const val MAX_HEADER = 1 shl 20
    const val MAX_PAYLOAD = 32 shl 20
    private const val MAX_BUNDLE_BYTES = 96L shl 20
    private const val MAX_FILE_BYTES = 16L shl 20
    private const val MAX_STORED_BYTES = 128L shl 20
    private const val MAX_STORED_FILES = 4000
    private const val MAX_LISTENERS = 4

    class Frame(val header: JSONObject, val payload: ByteArray)

    fun writeFrame(out: OutputStream, header: JSONObject, payload: ByteArray = ByteArray(0)) {
        val head = header.toString().toByteArray()
        val d = DataOutputStream(out)
        d.writeInt(head.size)
        d.writeInt(payload.size)
        d.write(head)
        d.write(payload)
        d.flush()
    }

    fun readFrame(input: InputStream): Frame {
        val d = DataInputStream(input)
        val headSize = d.readInt()
        val size = d.readInt()
        if (headSize !in 2..MAX_HEADER || size !in 0..MAX_PAYLOAD) throw IOException("Bad frame")
        val head = ByteArray(headSize).also { d.readFully(it) }
        val payload = ByteArray(size).also { d.readFully(it) }
        return try {
            Frame(JSONObject(String(head)), payload)
        } catch (e: org.json.JSONException) {
            throw IOException("Bad frame")
        }
    }

    /** meta.json and the [dirs] under [root] as `fs/…`. Links and bytecode are left out, as is anything oversized. */
    fun writeBundle(out: OutputStream, meta: JSONObject, root: File, dirs: List<String>) {
        ZipOutputStream(out).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            zip.putNextEntry(ZipEntry("meta.json"))
            zip.write(meta.toString().toByteArray())
            var total = 0L
            val done = HashSet<String>()
            for (dir in dirs) {
                val top = confine(root, dir) ?: continue
                for (f in top.walkTopDown().onEnter { it.name != "__pycache__" && !isLink(it) }) {
                    if (f == top || isLink(f)) continue
                    val name = "fs/" + f.relativeTo(root).invariantSeparatorsPath
                    if (f.isDirectory) {
                        if (done.add("$name/")) zip.putNextEntry(ZipEntry("$name/"))
                    } else if (f.isFile && f.length() <= MAX_FILE_BYTES && done.add(name)) {
                        total += f.length()
                        if (total > MAX_BUNDLE_BYTES) throw IOException("The add-on and its modules are too large")
                        zip.putNextEntry(ZipEntry(name))
                        f.inputStream().use { it.copyTo(zip) }
                    }
                }
            }
        }
    }

    private fun isLink(f: File) = Files.isSymbolicLink(f.toPath())

    /** [rel] under [root], or null if it could lead elsewhere: absolute, "..", or through a symbolic link. */
    fun confine(root: File, rel: String): File? {
        if (rel.isEmpty() || rel.length > 1024 || rel.any { it == '\\' || it == '\u0000' }) return null
        var f = root
        for (part in rel.split('/')) {
            if (part.isEmpty() || part == "." || part == "..") return null
            f = File(f, part)
            if (isLink(f)) return null
        }
        return f
    }

    /** Like [confine], but only strictly inside one of the [writable] folders. */
    fun confineWritable(root: File, writable: List<String>, rel: String): File? =
        if (writable.none { rel.startsWith("$it/") }) null else confine(root, rel)

    /** Applies the file changes a run reports, to its own folders only. Refused paths are skipped. */
    fun applyChanges(root: File, writable: List<String>, header: JSONObject, payload: ByteArray) {
        val deleted = header.optJSONArray("deleted")
        for (i in 0 until (deleted?.length() ?: 0)) {
            val f = confineWritable(root, writable, deleted!!.optString(i)) ?: continue
            if (f.isFile) f.delete()
        }
        val files = header.optJSONArray("files") ?: return
        var stored = 0L
        var count = 0
        for (dir in writable) {
            val top = confine(root, dir) ?: continue
            top.walkTopDown().onEnter { !isLink(it) }.filter { it.isFile }.forEach { stored += it.length(); count++ }
        }
        var offset = 0
        for (i in 0 until files.length()) {
            val entry = files.optJSONArray(i) ?: break
            val size = entry.optInt(1, -1)
            if (size < 0 || size > payload.size - offset) throw IOException("Bad change list")
            val start = offset
            offset += size
            val f = confineWritable(root, writable, entry.optString(0)) ?: continue
            if (f.isDirectory) continue
            val old = if (f.isFile) f.length() else 0L
            if (stored - old + size > MAX_STORED_BYTES || (!f.isFile && count >= MAX_STORED_FILES)) continue
            val parent = f.parentFile ?: continue
            if (!parent.isDirectory && !parent.mkdirs()) continue
            val tmp = File.createTempFile(".new-", null, parent)
            try {
                tmp.outputStream().use { it.write(payload, start, size) }
                if (!tmp.renameTo(f)) continue
                stored += size - old
                if (old == 0L) count++
            } finally {
                tmp.delete()
            }
        }
    }

    fun isLoopback(host: String): Boolean =
        host.lowercase().removeSurrounding("[", "]") in setOf("127.0.0.1", "localhost", "::1")

    /** An add-on may serve on a free or an unprivileged port, a few at a time. */
    fun mayListen(port: Int, open: Int): Boolean = open < MAX_LISTENERS && (port == 0 || port in 1024..65535)
}
