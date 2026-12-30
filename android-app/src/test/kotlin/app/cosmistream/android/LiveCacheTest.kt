package app.cosmistream.android

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LiveCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val box = SecretBox(ByteArray(32) { it.toByte() })
    private val list = LiveCache.Kind.PLAYLIST
    private val url = "https://p.example/get.php?username=u&password=secret"

    private fun cache(dir: File = folder.root, key: SecretBox? = box) = LiveCache(dir) { key }

    private fun save(c: LiveCache, bytes: ByteArray, address: String = url): Boolean {
        val w = c.write(list, address)!!
        w.write(bytes)
        return w.commit()
    }

    @Test fun roundTripsSeveralChunksAndKeepsNothingReadable() {
        val data = ByteArray(200_000) { "#EXTINF secret\n"[it % 15].code.toByte() }
        val c = cache()
        assertTrue(save(c, data))
        assertArrayEquals(data, c.read(list, url)!!.use { it.readBytes() })
        val file = folder.root.listFiles()!!.single()
        assertFalse(file.name.contains("secret"))
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("secret"))
    }

    @Test fun exactChunkSizeRoundTrips() {
        val data = ByteArray(128 * 1024) { it.toByte() }
        val c = cache()
        assertTrue(save(c, data))
        assertArrayEquals(data, c.read(list, url)!!.use { it.readBytes() })
    }

    @Test fun cutOffOrChangedFilesAreRefused() {
        val c = cache()
        assertTrue(save(c, ByteArray(150_000) { 7 }))
        val file = folder.root.listFiles()!!.single()
        val whole = file.readBytes()
        for (bad in listOf(whole.copyOf(70_000), whole.clone().also { it[100] = (it[100] + 1).toByte() })) {
            file.writeBytes(bad)
            try {
                c.read(list, url)!!.use { it.readBytes() }
                fail("read a damaged copy")
            } catch (expected: java.io.IOException) {
            }
        }
    }

    @Test fun anotherAddressReplacesTheCopy() {
        val c = cache()
        assertTrue(save(c, byteArrayOf(1, 2, 3)))
        c.retain(list, "https://other.example/list.m3u")
        assertNull(c.read(list, url))
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test fun aWriteOutlivedByClearOrAnotherAddressIsDropped() {
        val c = cache()
        val late = c.write(list, url)!!
        late.write(byteArrayOf(1, 2, 3))
        c.clear()
        assertFalse(late.commit())
        val old = c.write(list, url)!!
        old.write(byteArrayOf(1, 2, 3))
        c.retain(list, "https://other.example/list.m3u")
        assertFalse(old.commit())
        assertNull(c.read(list, url))
    }

    @Test fun nothingIsKeptWithoutAKey() {
        assertNull(cache(key = null).write(list, url))
    }

    @Test fun guideIsStoredAsGzip() {
        val c = cache()
        val w = c.write(LiveCache.Kind.GUIDE, url, compress = true)!!
        w.write("<tv></tv>".toByteArray())
        assertTrue(w.commit())
        val stored = c.read(LiveCache.Kind.GUIDE, url)!!.use { java.util.zip.GZIPInputStream(it).readBytes() }
        assertEquals("<tv></tv>", String(stored))
        assertNotNull(c.age(LiveCache.Kind.GUIDE, url))
    }
}
