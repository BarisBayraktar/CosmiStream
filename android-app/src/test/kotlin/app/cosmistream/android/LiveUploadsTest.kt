package app.cosmistream.android

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LiveUploadsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val key = SecretBox(ByteArray(32) { it.toByte() })
    private val playlist = LiveUploads.Kind.PLAYLIST
    private val text = "#EXTM3U\n#EXTINF:-1,News\nhttp://tv.example/live/USER-77/PASS-88/1.ts\n" + "#".repeat(150_000)

    private val dir by lazy { tmp.newFolder("files") }
    private val plain by lazy { File(dir, "live_uploaded.m3u") }
    private val sealed by lazy { File(dir, "live_uploaded.m3u" + SealedFiles.SUFFIX) }

    private fun uploads(box: SecretBox? = key) = LiveUploads(dir) { box }
    private fun LiveUploads.text(): String? = open(playlist)?.use { String(it.readBytes()) }
    private fun assertOnlySealed() {
        assertEquals(listOf(sealed.name), dir.list()!!.toList())
        assertFalse(String(sealed.readBytes(), Charsets.ISO_8859_1).contains("PASS-88"))
    }

    @Test fun uploadIsSealedAndReadsBack() {
        uploads().save(playlist, text.byteInputStream())
        assertOnlySealed()
        assertEquals(text, uploads().text())
    }

    @Test fun plainFileIsSealedThenRemovedAndRunningAgainChangesNothing() {
        plain.writeText(text)
        uploads().migrate()
        assertOnlySealed()
        val bytes = sealed.readBytes()
        uploads().migrate()
        assertArrayEquals(bytes, sealed.readBytes())
        assertEquals(text, uploads().text())
    }

    @Test fun killedWhileSealingKeepsThePlainFile() {
        plain.writeText(text)
        val half = File(dir, sealed.name + "123.part").apply { writeText("half") }
        half.setLastModified(System.currentTimeMillis() - 7_200_000)
        assertEquals(text, uploads().text())
        uploads().migrate()
        assertOnlySealed()
    }

    @Test fun killedBeforeDeletingThePlainFileFinishes() {
        uploads().save(playlist, text.byteInputStream())
        plain.writeText(text)
        plain.setLastModified(sealed.lastModified() - 5_000)
        uploads().migrate()
        assertOnlySealed()
        assertEquals(text, uploads().text())
    }

    @Test fun aCutOffSealedCopyIsMadeAgainFromThePlainFile() {
        uploads().save(playlist, text.byteInputStream())
        sealed.writeBytes(sealed.readBytes().copyOf(70_000))
        plain.writeText(text)
        plain.setLastModified(sealed.lastModified() - 5_000)
        uploads().migrate()
        assertOnlySealed()
        assertEquals(text, uploads().text())
    }

    @Test fun aNewerPlainFileCounts() {
        uploads().save(playlist, "old".byteInputStream())
        plain.writeText(text)
        plain.setLastModified(sealed.lastModified() + 5_000)
        assertEquals(text, uploads().text())
        uploads().migrate()
        assertOnlySealed()
        assertEquals(text, uploads().text())
    }

    @Test fun withoutAKeyThePlainFileStays() {
        plain.writeText(text)
        uploads(null).migrate()
        assertEquals(text, plain.readText())
        assertFalse(sealed.exists())
        assertEquals(text, uploads(null).text())
        uploads(null).save(playlist, "newer".byteInputStream())
        assertEquals("newer", uploads(null).text())
    }

    @Test fun withoutAKeyASealedFileIsLockedNotLost() {
        uploads().save(playlist, text.byteInputStream())
        assertThrows(LiveUploads.Locked::class.java) { uploads(null).open(playlist) }
        assertFalse(uploads(null).unreadable(playlist))
        uploads(null).migrate()
        assertTrue(sealed.exists())
        // A new upload replaces it.
        uploads(null).save(playlist, "newer".byteInputStream())
        assertFalse(sealed.exists())
    }

    @Test fun anotherKeyLeavesTheFileUntilReplacedOrCleared() {
        uploads().save(playlist, text.byteInputStream())
        val other = uploads(SecretBox(ByteArray(32)))
        assertTrue(other.unreadable(playlist))
        assertThrows(SealedFiles.Damaged::class.java) { other.text() }
        other.migrate()
        assertTrue(sealed.exists())
        other.save(playlist, "newer".byteInputStream())
        assertEquals("newer", other.text())
        assertFalse(other.unreadable(playlist))
        other.delete(playlist)
        assertNull(other.text())
        assertEquals(0, dir.list()!!.size)
    }

    @Test fun aFailedUploadKeepsTheOldOne() {
        uploads().save(playlist, text.byteInputStream())
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("gone")
        }
        assertThrows(IOException::class.java) { uploads().save(playlist, broken) }
        assertThrows(IOException::class.java) { uploads().save(playlist, "".byteInputStream()) }
        assertOnlySealed()
        assertEquals(text, uploads().text())
    }

    @Test fun gzipGuideOfTwoMembersReadsWhole() {
        val out = ByteArrayOutputStream()
        for (part in listOf("first ", "second")) GZIPOutputStream(out).apply { write(part.toByteArray()); finish() }
        val guide = LiveUploads.Kind.GUIDE
        uploads().save(guide, out.toByteArray().inputStream())
        val read = uploads().open(guide)!!.use { java.util.zip.GZIPInputStream(it.buffered()).readBytes() }
        assertEquals("first second", String(read))
    }
}
