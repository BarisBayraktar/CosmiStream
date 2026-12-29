package app.cosmistream.android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImageCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun keepsFindsAndForgets() {
        val dir = File(tmp.root, "a/b")
        var now = System.currentTimeMillis()
        val c = ImageDiskCache(dir, 100_000, minFree = 0) { now }
        assertNull(c.get("https://x/1?token=abc"))
        c.put("https://x/1?token=abc", byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), c.get("https://x/1?token=abc"))
        assertNull(c.get("https://x/1"))
        assertTrue(dir.list()!!.none { "token" in it || it.endsWith(".tmp") })
        now += 15L * 86_400_000
        assertNull(c.get("https://x/1?token=abc"))
        now -= 15L * 86_400_000
        c.remove("https://x/1?token=abc")
        assertNull(c.get("https://x/1?token=abc"))
    }

    @Test
    fun staysWithinItsSizeAndDropsTheOldest() {
        val dir = File(tmp.root, "c")
        val c = ImageDiskCache(dir, 100_000, minFree = 0)
        val start = System.currentTimeMillis() - 1_000_000
        for (i in 0 until 60) {
            val before = dir.list().orEmpty().toSet()
            c.put("u$i", ByteArray(5_000))
            dir.listFiles()!!.filter { it.name !in before }.forEach { it.setLastModified(start + i * 1000L) }
            assertTrue(dir.listFiles()!!.sumOf { it.length() } <= 100_000)
        }
        assertNull(c.get("u0"))
        assertEquals(5_000, c.get("u58")!!.size)
    }

    @Test
    fun aFullDiskIsNoProblem() {
        val c = ImageDiskCache(File(tmp.root, "d"), 100_000, minFree = Long.MAX_VALUE)
        c.put("u", ByteArray(10))
        assertNull(c.get("u"))
        val blocked = ImageDiskCache(File(tmp.newFile("file"), "x"), 100_000, minFree = 0)
        blocked.put("u", ByteArray(10))
        assertNull(blocked.get("u"))
    }

    @Test
    fun theNewestScreenfulLoadsFirstInItsOwnOrder() {
        var now = 1000L
        val q = NewestBatchFirst { now }
        val done = ArrayList<String>()
        for (s in listOf("a1", "a2", "a3")) { q.add { done += s }; now += 10 }
        q.runNext()
        now += 500
        for (s in listOf("b1", "b2")) { q.add { done += s }; now += 10 }
        repeat(6) { q.runNext() }
        assertEquals(listOf("a1", "b1", "b2", "a2", "a3"), done)
    }
}
