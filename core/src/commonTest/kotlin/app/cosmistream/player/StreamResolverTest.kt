package app.cosmistream.player

import app.cosmistream.addon.StreamCandidate
import app.cosmistream.torrent.TorrentEngine
import app.cosmistream.torrent.TorrentFile
import app.cosmistream.torrent.TorrentSession
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamResolverTest {

    private class FakeSession(
        override val files: List<TorrentFile>,
        private val url: String = "http://127.0.0.1:8080/stream/0"
    ) : TorrentSession {
        var prioritized: Int? = null
        var closed: Boolean = false
        override suspend fun prioritize(fileIndex: Int) { prioritized = fileIndex }
        override suspend fun seek(fileIndex: Int, offset: Long) {}
        override suspend fun streamUrl(fileIndex: Int): String = url
        override suspend fun close() { closed = true }
    }

    private class FakeEngine(private val session: FakeSession) : TorrentEngine {
        override suspend fun openMagnet(uri: String): TorrentSession = session
        override suspend fun openTorrent(bytes: ByteArray): TorrentSession = session
    }

    @Test
    fun resolvesDirectHttpsUrl() = runTest {
        val resolver = StreamResolver(FakeEngine(FakeSession(emptyList())))
        val resolved = resolver.resolve(StreamCandidate("Direct", url = "https://example.com/video.mp4"))
        assertEquals("https://example.com/video.mp4", resolved.url)
        assertNull(resolved.session)
    }

    @Test
    fun rejectsUnsafeUrlSchemesAndControlChars() = runTest {
        val resolver = StreamResolver(FakeEngine(FakeSession(emptyList())))
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve(StreamCandidate("Local", url = "file:///etc/passwd"))
        }
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve(StreamCandidate("Inject", url = "https://example.com/a\n{\"command\":[\"run\"]}"))
        }
    }

    @Test
    fun rejectsInvalidInfoHash() = runTest {
        val resolver = StreamResolver(FakeEngine(FakeSession(emptyList())))
        assertFailsWith<IllegalArgumentException> {
            resolver.resolve(StreamCandidate("BadHash", infoHash = "not-a-valid-hash&dn=evil"))
        }
    }

    @Test
    fun returnsTorrentSessionAndClosesOnError() = runTest {
        val okSession = FakeSession(
            listOf(
                TorrentFile(0, "sample.mkv", 100L, true),
                TorrentFile(1, "movie.mkv", 10_000L, true)
            )
        )
        val okResolver = StreamResolver(FakeEngine(okSession))
        val validHash = "0123456789abcdef0123456789abcdef01234567"
        val resolved = okResolver.resolve(StreamCandidate("Movie", infoHash = validHash))
        assertNotNull(resolved.session)
        assertEquals(1, okSession.prioritized)
        resolved.close()
        assertTrue(okSession.closed)

        val noVideoSession = FakeSession(listOf(TorrentFile(0, "readme.txt", 10L, false)))
        val badResolver = StreamResolver(FakeEngine(noVideoSession))
        assertFailsWith<IllegalStateException> {
            badResolver.resolve(StreamCandidate("NoVideo", infoHash = validHash))
        }
        assertTrue(noVideoSession.closed)
    }
}
