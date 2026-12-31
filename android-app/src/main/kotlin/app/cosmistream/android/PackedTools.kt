package app.cosmistream.android

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import org.tukaani.xz.XZInputStream
import org.videolan.libvlc.LibVLC
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Python and, in the phone app, FFmpeg (for downloads) and libVLC, which the APK holds as one xz stream each: much
 * smaller than with Android's own compression. The PackTools task in build.gradle.kts writes them; here they are unpacked, once per app version
 * that changes them. All calls block: never on the main thread, except [loadVlc], which rarely has anything left to do.
 */
internal object PackedTools {
    private const val TAG = "PackedTools"
    private const val MARK = ".packed"
    private const val HEADER = 5 + 32
    private val vlcLock = Any()

    /**
     * Python and yt-dlp, before youtubedl-android starts: it finds its folder in place, and the size it noted for its
     * own zip (0: there is none) unchanged, so it unpacks nothing itself.
     */
    fun preparePython(ctx: Context) {
        val base = File(ctx.noBackupFilesDir, "youtubedl-android")
        val ytdlp = File(base, "yt-dlp/yt-dlp")
        unpackOnce(ctx, "libpython.xz.so", File(base, "packages/python"), ytdlp)
        noted(ctx, "pythonLibVersion")
    }

    fun prepareFfmpeg(ctx: Context) {
        unpackOnce(ctx, "libffmpeg.xz.so", File(ctx.noBackupFilesDir, "youtubedl-android/packages/ffmpeg"), null)
        noted(ctx, "ffmpegLibVersion")
    }

    /** Unpacks libVLC ahead of time, so that a video that needs it doesn't have to wait. */
    fun prepareVlc(ctx: Context): File? = synchronized(vlcLock) {
        // The TV app has it as an ordinary library.
        if (!File(ctx.applicationInfo.nativeLibraryDir, "libvlc.xz.so").isFile) return null
        val dir = File(ctx.noBackupFilesDir, "libvlc")
        unpackOnce(ctx, "libvlc.xz.so", dir, null)
        File(dir, "libvlc.so")
    }

    /**
     * Loads libVLC's native code in place of LibVLC.loadLibraries(), which looks for it in the APK only and ends the
     * app when it isn't there.
     */
    @SuppressLint("UnsafeDynamicallyLoadedCode") // our own file, from the signed APK
    fun loadVlc(ctx: Context) = synchronized(vlcLock) {
        val library = prepareVlc(ctx) ?: return@synchronized
        val loaded = LibVLC::class.java.getDeclaredField("sLoaded").apply { isAccessible = true }
        if (loaded.getBoolean(null)) return@synchronized
        System.loadLibrary("c++_shared")
        System.load(library.path)
        System.loadLibrary("vlcjni")
        loaded.setBoolean(null, true)
    }

    private fun noted(ctx: Context, key: String) {
        val prefs = ctx.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        if (prefs.getString(key, null) != "0") prefs.edit().putString(key, "0").apply()
    }

    private fun unpackOnce(ctx: Context, name: String, target: File, ytdlp: File?) {
        val libraries = File(ctx.applicationInfo.nativeLibraryDir)
        val archive = File(libraries, name)
        val id = archive.inputStream().use { header(DataInputStream(it)) }
        val current = runCatching { File(target, MARK).readText() }.getOrNull() == id
        if (current && (ytdlp == null || ytdlp.length() > 0)) return
        val started = System.nanoTime()
        // The old version goes first: a TV box may not have room for both.
        target.deleteRecursively()
        val fresh = File(target.path + ".new")
        fresh.deleteRecursively()
        try {
            archive.inputStream().use { unpack(it, fresh, libraries, ytdlp) }
            File(fresh, MARK).writeText(id)
            if (!fresh.renameTo(target)) throw IOException("could not rename ${fresh.name}")
        } catch (t: Throwable) {
            fresh.deleteRecursively()
            throw t
        }
        Log.i(TAG, "$name unpacked in ${(System.nanoTime() - started) / 1_000_000} ms")
    }

    /** The archive's id: the SHA-256 of what is in it. */
    internal fun header(input: DataInputStream): String {
        val head = ByteArray(HEADER).also { input.readFully(it) }
        if (String(head, 0, 5, Charsets.ISO_8859_1) != "CSPK\u0001") throw IOException("not a packed archive")
        return head.drop(5).joinToString("") { "%02x".format(it) }
    }

    /**
     * Unpacks [archive] into [dir]. Files the APK also has among its [libraries] are copied from there. yt-dlp goes to
     * [ytdlp], unless there is one already: the user may have updated it.
     */
    internal fun unpack(archive: InputStream, dir: File, libraries: File, ytdlp: File?) {
        header(DataInputStream(archive))
        val root = dir.canonicalFile
        fun place(name: String): File {
            val file = File(root, name)
            if (!file.toPath().normalize().startsWith(root.toPath())) throw IOException("bad name: $name")
            file.parentFile?.mkdirs()
            return file
        }
        root.mkdirs()
        val buffer = ByteArray(64 * 1024)
        var at = 0L
        val counted = object : java.io.FilterInputStream(BufferedInputStream(XZInputStream(archive.buffered()), 64 * 1024)) {
            override fun read(): Int = super.read().also { if (it >= 0) at++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) at += it }
        }
        val input = DataInputStream(counted)
        fun copy(size: Int, write: (ByteArray, Int) -> Unit) {
            var left = size
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(left, buffer.size))
                if (n < 0) throw EOFException()
                write(buffer, n)
                left -= n
            }
        }
        while (true) when (val kind = input.readUnsignedByte()) {
            0 -> {
                // Reads on to the end, where xz checks what it unpacked.
                if (input.read() >= 0) throw IOException("more than expected")
                return
            }
            1 -> {
                val file = place(input.readUTF())
                val size = input.readInt()
                copy(((16 - at % 16) % 16).toInt()) { _, _ -> }
                file.outputStream().use { out -> copy(size) { b, n -> out.write(b, 0, n) } }
            }
            2 -> {
                val link = place(input.readUTF())
                val to = input.readUTF()
                val target = link.toPath().resolveSibling(to).normalize()
                if (!target.startsWith(root.toPath())) throw IOException("bad link: $to")
                Files.createSymbolicLink(link.toPath(), Paths.get(to))
            }
            3 -> {
                val file = place(input.readUTF())
                val library = File(libraries, input.readUTF())
                val size = input.readInt()
                val crc = CRC32()
                val sum = input.readInt()
                library.inputStream().use { from ->
                    file.outputStream().use { out ->
                        while (true) {
                            val n = from.read(buffer)
                            if (n < 0) break
                            crc.update(buffer, 0, n)
                            out.write(buffer, 0, n)
                        }
                    }
                }
                if (file.length() != size.toLong() || crc.value.toInt() != sum) throw IOException("${library.name} is not the expected file")
            }
            4 -> {
                val wanted = ytdlp != null && ytdlp.length() == 0L
                val part = ytdlp?.let { File(it.path + ".new") }
                val zip = if (wanted) {
                    part!!.parentFile?.mkdirs()
                    val out = part.outputStream().buffered()
                    out.write("#!/usr/bin/env python3\n".toByteArray())
                    ZipOutputStream(out).apply { setLevel(Deflater.BEST_SPEED) }
                } else null
                zip.use {
                    repeat(input.readInt()) {
                        zip?.putNextEntry(ZipEntry(input.readUTF()).apply { time = 1_000_000_000_000L }) ?: input.readUTF()
                        copy(input.readInt()) { b, n -> zip?.write(b, 0, n) }
                        zip?.closeEntry()
                    }
                }
                if (wanted && !part!!.renameTo(ytdlp!!)) throw IOException("could not store yt-dlp")
            }
            else -> throw IOException("unknown entry $kind")
        }
    }
}
