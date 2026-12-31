package app.cosmistream.android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.ARM64Options
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipFile
import kotlin.random.Random

class PackedToolsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun packed(entries: DataOutputStream.() -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("CSPK\u0001".toByteArray())
        out.write(ByteArray(32) { it.toByte() })
        val xz = XZOutputStream(out, arrayOf(ARM64Options(), LZMA2Options(1)))
        DataOutputStream(xz).apply(entries).flush()
        xz.finish()
        return out.toByteArray()
    }

    private fun DataOutputStream.file(name: String, data: ByteArray) {
        writeByte(1); writeUTF(name); writeInt(data.size)
        write(ByteArray((16 - size() % 16) % 16))
        write(data)
    }

    private fun DataOutputStream.copy(name: String, library: String, data: ByteArray) {
        writeByte(3); writeUTF(name); writeUTF(library); writeInt(data.size)
        writeInt(CRC32().apply { update(data) }.value.toInt())
    }

    @Test fun `files, links, copies and yt-dlp come out as they went in`() {
        val code = Random(1).nextBytes(200_003)
        val library = Random(2).nextBytes(70_000)
        val libraries = folder.newFolder("lib")
        File(libraries, "libkpy_z.so").writeBytes(library)
        val out = File(folder.root, "python")
        val ytdlp = File(folder.root, "yt-dlp/yt-dlp")
        val archive = packed {
            file("usr/lib/liba.so.1.2", code)
            file("usr/lib/python3.12/os.py", "import sys".toByteArray())
            writeByte(2); writeUTF("usr/lib/liba.so"); writeUTF("liba.so.1.2")
            copy("usr/lib/libz.so.1", "libkpy_z.so", library)
            writeByte(4); writeInt(1); writeUTF("__main__.py"); writeInt(5); write("hello".toByteArray())
            writeByte(0)
        }
        PackedTools.unpack(archive.inputStream(), out, libraries, ytdlp)
        assertArrayEquals(code, File(out, "usr/lib/liba.so.1.2").readBytes())
        assertArrayEquals(code, File(out, "usr/lib/liba.so").readBytes())
        assertTrue(Files.isSymbolicLink(File(out, "usr/lib/liba.so").toPath()))
        assertArrayEquals(library, File(out, "usr/lib/libz.so.1").readBytes())
        assertEquals("import sys", File(out, "usr/lib/python3.12/os.py").readText())
        assertTrue(ytdlp.readBytes().decodeToString(0, 22).startsWith("#!/usr/bin/env python3"))
        ZipFile(ytdlp).use { z -> assertEquals("hello", z.getInputStream(z.getEntry("__main__.py")).reader().readText()) }

        // One the user updated stays.
        ytdlp.writeText("newer")
        PackedTools.unpack(archive.inputStream(), File(folder.root, "again"), libraries, ytdlp)
        assertEquals("newer", ytdlp.readText())
    }

    @Test fun `a damaged archive, a wrong library and names outside the folder are refused`() {
        val libraries = folder.newFolder("lib")
        File(libraries, "x.so").writeText("other")
        fun fails(archive: ByteArray) =
            assertThrows(IOException::class.java) { PackedTools.unpack(archive.inputStream(), folder.newFolder(), libraries, null) }
        val good = packed { file("a", Random(3).nextBytes(50_000)); writeByte(0) }
        fails(good.clone().also { it[good.size / 2] = (it[good.size / 2] + 1).toByte() })
        fails(good.copyOf(good.size - 40))
        fails(packed { copy("a", "x.so", "right".toByteArray()); writeByte(0) })
        fails(packed { file("../out", ByteArray(1)); writeByte(0) })
        fails(packed { writeByte(2); writeUTF("l"); writeUTF("../../out"); writeByte(0) })
        assertFalse(File(folder.root, "out").exists())
    }

    /** Unpacks what the build packed, to compare it with the originals: -Ppack.check=<build/generated>,<libraries>,<output>. */
    @Test fun `the build's own archives unpack`() {
        val (generated, libraries, output) = System.getProperty("pack.check").also { assumeTrue(it != null) }!!.split(',').map(::File)
        listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").forEach { abi ->
            val out = File(output, abi)
            for (tool in listOf("python", "ffmpeg", "vlc")) {
                val name = if (tool == "vlc") "libvlc.xz.so" else "lib$tool.xz.so"
                val started = System.nanoTime()
                File(generated, "packed-$tool/$abi/$name").inputStream().use {
                    PackedTools.unpack(it, File(out, tool), File(libraries, abi), File(out, "yt-dlp"))
                }
                println("$abi $tool ${(System.nanoTime() - started) / 1_000_000} ms")
            }
        }
    }
}
