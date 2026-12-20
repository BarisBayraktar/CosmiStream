package app.cosmistream.player

import app.cosmistream.addon.StreamCandidate
import app.cosmistream.torrent.TorrentEngine
import app.cosmistream.torrent.TorrentSession

data class ResolvedStream(
    val url: String,
    val session: TorrentSession? = null,
    val fileIndex: Int? = null
) {
    suspend fun close() {
        session?.close()
    }
}

class StreamResolver(private val torrents: TorrentEngine) {
    suspend fun resolve(candidate: StreamCandidate): ResolvedStream {
        candidate.url?.let { rawUrl ->
            return ResolvedStream(url = validateStreamUrl(rawUrl))
        }
        val hash = candidate.infoHash?.trim()
            ?: error("Stream has neither URL nor torrent infoHash")
        require(INFO_HASH_REGEX.matches(hash)) { "Invalid torrent infoHash" }

        val session = torrents.openMagnet("magnet:?xt=urn:btih:$hash")
        try {
            val idx = candidate.fileIdx?.also { requested ->
                require(session.files.any { it.index == requested }) {
                    "Requested fileIdx $requested not found in torrent"
                }
            } ?: session.files
                .filter { it.video }
                .maxByOrNull { it.size }
                ?.index
                ?: error("No video file")

            session.prioritize(idx)
            val streamUrl = validateStreamUrl(session.streamUrl(idx))
            return ResolvedStream(url = streamUrl, session = session, fileIndex = idx)
        } catch (t: Throwable) {
            runCatching { session.close() }
            throw t
        }
    }

    companion object {
        private val INFO_HASH_REGEX = Regex("^([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})$")

        fun validateStreamUrl(url: String): String {
            val trimmed = url.trim()
            require(trimmed.isNotEmpty()) { "Stream URL must not be blank" }
            require(trimmed.none { it == '\r' || it == '\n' || it == '\u0000' }) {
                "Stream URL contains illegal control characters"
            }
            val lower = trimmed.lowercase()
            require(lower.startsWith("http://") || lower.startsWith("https://")) {
                "Unsupported stream URL scheme"
            }
            return trimmed
        }
    }
}
