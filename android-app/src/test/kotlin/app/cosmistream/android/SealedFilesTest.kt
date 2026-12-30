package app.cosmistream.android

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SealedFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val key = SecretBox(ByteArray(32) { it.toByte() })
    private val secret = "https://debrid.example/dl/SIGNED-TOKEN-123/film.mkv"

    @After fun reset() {
        StreamDiskCache.dir = null
        StreamDiskCache.box = { null }
        AddonManifests.dir = null
        AddonManifests.box = { null }
    }

    private fun assertNoPlainText(dir: File, text: String) {
        val files = dir.listFiles().orEmpty()
        assertTrue(files.isNotEmpty())
        for (f in files) assertFalse(f.name, String(f.readBytes(), Charsets.ISO_8859_1).contains(text))
    }

    @Test fun streamListRoundTripsAndStaysSealed() {
        val dir = tmp.newFolder("streams")
        StreamDiskCache.dir = dir
        StreamDiskCache.box = { key }
        // More than one chunk.
        val text = "[\"$secret\",\"" + "x".repeat(3 * SealedFiles.CHUNK) + "\"]"
        StreamDiskCache.put("movie|tt1", text)
        assertEquals(text, StreamDiskCache.get("movie|tt1", 60_000))
        assertNoPlainText(dir, "SIGNED-TOKEN")
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test fun changedOrMovedFileIsRefused() {
        val f = File(tmp.newFolder(), "a" + SealedFiles.SUFFIX)
        assertTrue(SealedFiles.writeText(f, key, secret, 1000))
        val other = File(f.parentFile, "b" + SealedFiles.SUFFIX)
        f.copyTo(other)
        assertNull(SealedFiles.readText(other, key))
        val bytes = f.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1] + 1).toByte()
        f.writeBytes(bytes)
        assertNull(SealedFiles.readText(f, key))
        assertFalse(f.exists())
    }

    @Test fun noKeyKeepsNothingOnDisk() {
        val dir = tmp.newFolder("streams")
        StreamDiskCache.dir = dir
        StreamDiskCache.box = { key }
        StreamDiskCache.put("k", "old")
        StreamDiskCache.box = { null }
        assertNull(StreamDiskCache.get("k", 60_000))
        StreamDiskCache.put("k", secret)
        // Not written, and the older answer doesn't stay in its place.
        assertEquals(0, dir.listFiles()!!.size)

        val manifests = tmp.newFolder("manifests")
        AddonManifests.dir = manifests
        AddonManifests.save("https://addon.example/TOKEN/manifest.json", "{}")
        assertEquals(0, manifests.listFiles()!!.size)
    }

    @Test fun plainFilesOfOlderVersionsAreRemoved() {
        val dir = tmp.newFolder("streams")
        val plain = File(dir, "0123.json").apply { writeText(secret) }
        val leftover = File(dir, "0123.json.tmp").apply { writeText(secret) }
        StreamDiskCache.dir = dir
        StreamDiskCache.box = { key }
        StreamDiskCache.put("k", "new")
        SealedFiles.dropPlain(dir)
        assertFalse(plain.exists())
        assertFalse(leftover.exists())
        assertEquals("new", StreamDiskCache.get("k", 60_000))
    }

    @Test fun addonManifestRoundTripsAndStaysSealed() {
        val dir = tmp.newFolder("manifests")
        AddonManifests.dir = dir
        AddonManifests.box = { key }
        val url = "https://addon.example/CONFIG-TOKEN-9/manifest.json"
        val text = """{"id":"a.b","name":"Sealed add-on","version":"1.0.0","resources":["stream"],"types":["movie"],""" +
            """"logo":"https://addon.example/CONFIG-TOKEN-9/logo.png"}"""
        AddonManifests.save(url, text)
        assertNoPlainText(dir, "CONFIG-TOKEN")
        // Read back from disk: the address can't be reached.
        assertEquals("Sealed add-on", AddonManifests.get(url)?.name)
    }
}
