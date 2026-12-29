package app.cosmistream.android

import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.URLEncoder

/**
 * Full (rarest-first, non-sequential) downloads of single files out of torrents, in a libtorrent session of their own — the
 * streaming session ([TorrentStreamer]) deletes its data when playback stops, downloads keep it.
 *
 * libtorrent has one handle and one folder per torrent, so downloads of several files of the same torrent (episodes of
 * a season pack) share a [Torrent]; each has its own priority, progress and end.
 *
 * Same engine setup as the streamer (POSIX disk I/O instead of libtorrent 2's mmap storage). Metadata is saved to
 * [metaDir] so a download can be added again after a restart without the swarm: libtorrent then checks the files
 * already on disk and continues where it left off. Thread-safe; calls block (run them off the main thread).
 */
class TorrentDownloader(private val metaDir: File) {

    data class Added(val relPath: String, val fileSize: Long)

    data class Snapshot(
        val done: Long,
        val total: Long,
        val downRate: Long,
        val upRate: Long,
        val peers: Int,
        val seeds: Int,
        val finished: Boolean,
        val checking: Boolean,
        val error: String?
    )

    private class Torrent(val hash: String, val handle: TorrentHandle, val ti: TorrentInfo, val saveDir: File) {
        val users = HashMap<String, Entry>()
        /** Files deleted while the torrent went on: libtorrent still believes it has their pieces. */
        val deleted = HashSet<Int>()
        fun wants(file: Int) = users.values.any { it.fileIdx == file }
    }

    private class Entry(val torrent: Torrent, val fileIdx: Int, val file: File) {
        val handle: TorrentHandle get() = torrent.handle
        val ti: TorrentInfo get() = torrent.ti
        val size: Long = torrent.ti.files().fileSize(fileIdx)
        private val pieceLen = torrent.ti.pieceLength().toLong()
        private val first = (torrent.ti.files().fileOffset(fileIdx) / pieceLen).toInt()
        private val last = ((torrent.ti.files().fileOffset(fileIdx) + maxOf(1L, size) - 1) / pieceLen).toInt()
        /** Every piece of the file is there and checked. */
        fun complete(): Boolean = (first..last).all { handle.havePiece(it) }
    }

    private val lock = Any()
    private var session: SessionManager? = null
    private val entries = HashMap<String, Entry>()
    private val torrents = HashMap<String, Torrent>()

    private fun session(): SessionManager = synchronized(lock) {
        session ?: SessionManager(false).also {
            val sp = SettingsPack()
            TorrentStreamer.applyPortMapping(sp) // no UPnP / NAT-PMP unless "Open router ports" is on
            it.start(SessionParams(sp).apply { setPosixDiskIO() })
            session = it
        }
    }

    /**
     * Adds download [id] (metadata from [metaDir] or the swarm, up to [timeoutS] s), downloading only [fileIdx]
     * (null = largest video file) into [saveDir]. [stopped] aborts while waiting. Throws IOException with a
     * user-facing message.
     */
    fun add(id: String, infoHash: String, fileIdx: Int?, title: String, trackers: List<String>, saveDir: File,
            timeoutS: Int, stopped: () -> Boolean): Added {
        synchronized(lock) { entries[id] }?.let { e -> return Added(e.ti.files().filePath(e.fileIdx), e.ti.files().fileSize(e.fileIdx)) }
        val hash = infoHash.trim().lowercase()
        if (!Regex("^[0-9a-f]{40}$").matches(hash)) throw IOException("Invalid info hash")
        val sm = session()
        metaDir.mkdirs()
        saveDir.mkdirs()
        val metaFile = File(metaDir, "$hash.torrent")
        val ti = runCatching { if (metaFile.isFile) TorrentInfo.bdecode(metaFile.readBytes()) else null }.getOrNull() ?: run {
            val magnet = buildString {
                append("magnet:?xt=urn:btih:").append(hash)
                append("&dn=").append(URLEncoder.encode(title, "UTF-8"))
                for (t in (trackers + TorrentStreamer.DEFAULT_TRACKERS).distinct()) append("&tr=").append(URLEncoder.encode(t, "UTF-8"))
            }
            val bytes = sm.fetchMagnet(magnet, timeoutS, saveDir)
                ?: throw IOException("Couldn't get the torrent's metadata within ${timeoutS}s. It may have no peers.")
            runCatching {
                val tmp = File(metaDir, "$hash.torrent.tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(metaFile)
            }
            TorrentInfo.bdecode(bytes)
        }
        if (stopped()) throw IOException("Stopped")
        val fs = ti.files()
        val chosen = when {
            fileIdx != null && fileIdx in 0 until fs.numFiles() -> fileIdx
            else -> (0 until fs.numFiles())
                .sortedWith(compareByDescending<Int> { TorrentStreamer.isVideo(fs.fileName(it)) }.thenByDescending { fs.fileSize(it) })
                .first()
        }
        val path = fs.filePath(chosen)
        synchronized(lock) {
            val running = torrents[hash]
            if (running != null) {
                if (running.saveDir != saveDir) throw IOException("Another download of this torrent is still running")
                running.users[id] = Entry(running, chosen, File(saveDir, path)).also { entries[id] = it }
                running.handle.filePriority(chosen, Priority.DEFAULT)
                if (running.deleted.remove(chosen)) running.handle.forceRecheck()
            } else {
                val priorities = Array(fs.numFiles()) { if (it == chosen) Priority.DEFAULT else Priority.IGNORE }
                // Existing data in saveDir is verified (hash check) when the torrent is added, then the rest is downloaded.
                sm.download(ti, saveDir, null, priorities, null, torrent_flags_t())
                val h = sm.find(ti.infoHash()) ?: throw IOException("Couldn't start the torrent")
                h.resume()
                val t = Torrent(hash, h, ti, saveDir)
                t.users[id] = Entry(t, chosen, File(saveDir, path)).also { entries[id] = it }
                torrents[hash] = t
            }
        }
        if (stopped()) {
            remove(id)
            throw IOException("Stopped")
        }
        return Added(path, fs.fileSize(chosen))
    }

    fun snapshot(id: String): Snapshot? {
        val e = synchronized(lock) { entries[id] } ?: return null
        val st = runCatching { e.handle.status() }.getOrNull() ?: return null
        val err = if (st.errorCode().isError()) st.errorCode().getMessage() else null
        val state = st.state()
        val checking = state == org.libtorrent4j.TorrentStatus.State.CHECKING_FILES ||
            state == org.libtorrent4j.TorrentStatus.State.CHECKING_RESUME_DATA
        // This file's own bytes: the torrent's totals cover every file being downloaded from it.
        val total = e.size
        val got = runCatching { e.handle.fileProgress()[e.fileIdx] }.getOrDefault(0L).coerceIn(0L, total)
        val finished = !checking && got >= total && e.complete()
        val sharing = synchronized(lock) { e.torrent.users.size }.coerceAtLeast(1)
        return Snapshot(
            done = got, total = total,
            downRate = st.downloadPayloadRate().toLong() / sharing, upRate = st.uploadPayloadRate().toLong() / sharing,
            peers = st.numPeers(), seeds = st.numSeeds(),
            finished = finished,
            checking = checking, error = err
        )
    }

    /** Takes download [id] out of the session (the torrent goes with its last download); the files stay on disk. */
    fun remove(id: String): Unit = synchronized(lock) {
        val e = entries.remove(id) ?: return
        val t = e.torrent
        t.users.remove(id)
        if (t.users.isEmpty()) {
            torrents.remove(t.hash)
            session?.let { sm -> runCatching { sm.remove(t.handle) } }
        } else if (!t.wants(e.fileIdx)) {
            runCatching { t.handle.filePriority(e.fileIdx, Priority.IGNORE) }
        }
    }

    /** The file at [relPath] of [infoHash] is about to be deleted while other downloads of that torrent may go on. */
    fun fileDeleted(infoHash: String?, relPath: String?): Unit = synchronized(lock) {
        val t = torrents[infoHash?.lowercase()] ?: return
        val fs = t.ti.files()
        (0 until fs.numFiles()).firstOrNull { fs.filePath(it) == relPath }?.let { t.deleted += it }
    }

    /** Deletes the saved metadata of [infoHash]. */
    fun forgetMetadata(infoHash: String?) {
        infoHash?.let { File(metaDir, "${it.lowercase()}.torrent").delete() }
    }

    /**
     * Source for playing download [id] while it downloads: reads wait for the needed pieces and pull them forward
     * with deadlines (like the streamer). Null when the download isn't in the session.
     */
    fun source(id: String): LoopbackHttpServer.Source? {
        val e = synchronized(lock) { entries[id] } ?: return null
        val fs = e.ti.files()
        val pieceLen = e.ti.pieceLength().toLong()
        val fileOffset = fs.fileOffset(e.fileIdx)
        val fileSize = fs.fileSize(e.fileIdx)
        val lastPiece = ((fileOffset + fileSize - 1) / pieceLen).toInt()
        // Container index at the end (MP4 moov / MKV cues) first, like the streamer.
        val tailFirst = ((fileOffset + maxOf(0L, fileSize - 2 * pieceLen)) / pieceLen).toInt()
        for ((i, p) in (tailFirst..lastPiece).withIndex()) if (!e.handle.havePiece(p)) e.handle.setPieceDeadline(p, 1_000 + i * 200)
        return object : LoopbackHttpServer.Source {
            override val length: Long = fileSize
            override val mime: String = TorrentStreamer.mimeFor(e.file.name)
            override fun openAt(pos: Long, clientAlive: () -> Boolean): InputStream =
                PieceStream(e, pos, fileOffset, fileSize, pieceLen, lastPiece, clientAlive)
        }
    }

    private inner class PieceStream(
        private val e: Entry, private var pos: Long, private val fileOffset: Long, private val fileSize: Long,
        private val pieceLen: Long, private val lastPiece: Int, private val clientAlive: () -> Boolean
    ) : InputStream() {
        private var raf: RandomAccessFile? = null

        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) <= 0) -1 else b[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= fileSize) return -1
            val piece = ((fileOffset + pos) / pieceLen).toInt()
            for (i in 0 until READAHEAD_PIECES) {
                val p = piece + i
                if (p > lastPiece) break
                if (!e.handle.havePiece(p)) e.handle.setPieceDeadline(p, 200 + i * 150)
            }
            var waited = 0L
            while (!e.handle.havePiece(piece)) {
                if (!isActive()) return -1
                if (waited % 1_000L == 0L && !clientAlive()) return -1
                if (waited > STALL_TIMEOUT_MS) return -1
                Thread.sleep(100)
                waited += 100
            }
            val r = raf ?: RandomAccessFile(e.file, "r").also { raf = it }
            val pieceEnd = minOf(fileSize, (piece + 1L) * pieceLen - fileOffset)
            r.seek(pos)
            val n = r.read(b, off, minOf(len.toLong(), pieceEnd - pos).toInt())
            if (n > 0) pos += n
            return n
        }

        private fun isActive(): Boolean = synchronized(lock) { entries.values.any { it === e } }

        override fun close() {
            runCatching { raf?.close() }
        }
    }

    fun shutdown() {
        val sm = synchronized(lock) {
            entries.clear()
            torrents.clear()
            session.also { session = null }
        }
        runCatching { sm?.stop() }
    }

    companion object {
        const val METADATA_TIMEOUT_S = 90
        private const val READAHEAD_PIECES = 12
        private const val STALL_TIMEOUT_MS = 180_000L
    }
}
