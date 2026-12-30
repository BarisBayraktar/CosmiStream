package app.cosmistream.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SearchCacheTest {
    @Volatile private var time = 0L
    private val calls = AtomicInteger()
    private val cache = SearchCache(2) { time }
    private fun look(key: String, answer: List<String> = listOf("x")) =
        cache.list(key) { calls.incrementAndGet(); answer }

    @Test
    fun aSecondLookDoesNotSearchUntilTheAnswerIsOld() {
        repeat(3) { assertEquals(listOf("x"), look("a")) }
        time = SearchCache.PAGES_MS - 1
        look("a")
        assertEquals(1, calls.get())
        time++
        look("a")
        assertEquals(2, calls.get())
        cache.clear()
        look("a")
        assertEquals(3, calls.get())
    }

    @Test
    fun nothingFoundIsKeptForMinutesAndFailuresNotAtAll() {
        repeat(2) { look("e", emptyList()) }
        assertEquals(1, calls.get())
        time = SearchCache.EMPTY_MS
        assertEquals(listOf("x"), look("e"))
        val failed = runCatching { cache.list<String>("f") { throw java.io.IOException("down") } }
        assertTrue(failed.exceptionOrNull() is java.io.IOException)
        assertEquals(listOf("x"), look("f"))
    }

    @Test
    fun theOldestGoesWhenFull() {
        look("a"); time = 1; look("b"); time = 2; look("c")
        calls.set(0)
        look("b"); look("c")
        assertEquals(0, calls.get())
        look("a")
        assertEquals(1, calls.get())
    }

    private fun duringASearch(meanwhile: () -> Unit): Pair<List<String>, List<String>> {
        val pool = Executors.newFixedThreadPool(2)
        try {
            val started = CountDownLatch(1)
            val go = CountDownLatch(1)
            val first = pool.submit<List<String>> {
                cache.list("s") { calls.incrementAndGet(); started.countDown(); go.await(10, TimeUnit.SECONDS); listOf("first") }
            }
            assertTrue(started.await(10, TimeUnit.SECONDS))
            meanwhile()
            val second = pool.submit<List<String>> { cache.list("s") { calls.incrementAndGet(); listOf("second") } }
            Thread.sleep(200)
            go.countDown()
            return first.get(10, TimeUnit.SECONDS) to second.get(10, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun aPageRebuiltDuringASearchSharesIt() {
        assertEquals(listOf("first") to listOf("first"), duringASearch {})
        assertEquals(1, calls.get())
    }

    @Test
    fun aCancelledSearchIsNeitherSharedNorKept() {
        assertEquals(listOf("second"), duringASearch { cache.cancelled() }.second)
        assertEquals(listOf("second"), look("s", listOf("third")))
    }
}
