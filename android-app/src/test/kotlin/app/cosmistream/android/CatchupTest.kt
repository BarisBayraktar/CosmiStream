package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CatchupTest {
    private val start = 1766800800000L // 2025-12-27 02:00 UTC
    private val stop = start + 3_600_000L
    private val now = start + 7_200_000L

    private fun info(url: String, vararg attrs: Pair<String, String>): Catchup.Info? {
        Catchup.register(url, mapOf(*attrs))
        return Catchup.of(url)
    }

    @Test fun shift() {
        val i = info("http://h/a/index.m3u8", "catchup" to "shift", "catchup-days" to "5")
        assertEquals(5, i!!.days)
        assertEquals("http://h/a/index.m3u8?utc=1766800800&lutc=1766808000", Catchup.url("http://h/a/index.m3u8", i, start, stop, now))
    }

    @Test fun defaultTemplate() {
        val i = info("http://h/b/live.ts", "catchup" to "default", "catchup-source" to "http://h/b/{Y}{m}{d}-{H}{M}.ts?d={duration:60}")
        assertEquals("http://h/b/20251227-0200.ts?d=60", Catchup.url("http://h/b/live.ts", i, start, stop, now))
    }

    @Test fun append() {
        val i = info("http://h/c.m3u8", "catchup" to "append", "catchup-source" to "?start=\${start}&end={utcend}")
        assertEquals("http://h/c.m3u8?start=1766800800&end=1766804400", Catchup.url("http://h/c.m3u8", i, start, stop, now))
    }

    @Test fun flussonic() {
        val i = info("http://fl/ch/index.m3u8", "catchup" to "fs")
        assertEquals("http://fl/ch/archive-1766800800-3600.m3u8", Catchup.url("http://fl/ch/index.m3u8", i, start, stop, now))
    }

    @Test fun xtreamInServerTimeZone() {
        val url = "http://x.tv:8080/live/u/p/7.ts"
        val i = info(url, "catchup" to "xc", "catchup-days" to "2", "catchup-tz" to "Europe/Istanbul")
        assertEquals("http://x.tv:8080/timeshift/u/p/60/2025-12-27:05-00/7.ts", Catchup.url(url, i, start, stop, now))
        assertFalse(Catchup.available(i, start - 3 * 86_400_000L, now))
    }

    @Test fun noCatchup() {
        assertNull(info("http://h/plain.m3u8", "tvg-id" to "x"))
    }
}
