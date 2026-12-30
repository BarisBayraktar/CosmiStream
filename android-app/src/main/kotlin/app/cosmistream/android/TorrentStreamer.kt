package app.cosmistream.android

import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Streams a single file out of a torrent:
 *  1. resolves magnet metadata,
 *  2. downloads only the chosen file, sequentially, with deadlines on the pieces the player needs next,
 *  3. serves it on 127.0.0.1 with HTTP Range support, blocking reads until the requested pieces exist.
 *
 * One stream at a time. All callbacks run on the streamer's worker thread.
 */
class TorrentStreamer(private val cacheRoot: File) {

    /**
     * Engine snapshot. [peers]/[seeds] are connected peers (seeds included in [peers]); [swarmPeers]/[swarmSeeds]
     * are the tracker-reported swarm size (-1 when unknown); [availability] is libtorrent's distributed copies
     * (-1 when unknown); [progressPercent] is how much of the chosen file is on disk.
     */
    data class Status(
        val stage: String,
        val peers: Int,
        val downloadBytesPerSec: Int,
        val bufferedPercent: Int,
        val seeds: Int = 0,
        val uploadBytesPerSec: Int = 0,
        val progressPercent: Int = 0,
        val swarmPeers: Int = -1,
        val swarmSeeds: Int = -1,
        val availability: Float = -1f,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L
    ) {
        /** 0..4 bars of "peer strength" for the player's signal indicator. */
        val signalBars: Int get() = TorrentStreamer.signalBars(peers, seeds, downloadBytesPerSec)
    }

    interface Callbacks {
        fun onStatus(status: Status)
        fun onReady(url: String, fileName: String)
        fun onError(message: String)
    }

    // Written by the worker thread, read/cleared by stop()/shutdown() from other threads.
    // Check-then-act on these goes through [lock]; a resource published after stop()/shutdown()
    // was requested is torn down by the worker itself.
    private val lock = Any()
    @Volatile private var session: SessionManager? = null
    @Volatile private var handle: TorrentHandle? = null
    @Volatile private var server: ServerSocket? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var shutDown = false
    private val stopped = AtomicBoolean(false)
    private val activeClients = AtomicInteger(0)

    private val dataDir: File get() = File(cacheRoot, "torrents")

    /** Info hash this streamer is streaming (counted in [activeHashes]); guarded by [prefetchLock]. */
    private var activeHash: String? = null

    private fun markActive(hash: String) {
        synchronized(prefetchLock) {
            releaseActive()
            activeHash = hash
            activeHashes[hash] = (activeHashes[hash] ?: 0) + 1
            syncWifiLock()
        }
    }

    private fun releaseActive() {
        synchronized(prefetchLock) {
            val old = activeHash
            if (old != null) {
                activeHash = null
                val n = (activeHashes[old] ?: 1) - 1
                if (n <= 0) activeHashes.remove(old) else activeHashes.put(old, n)
            }
            syncWifiLock()
        }
    }

    fun start(infoHash: String, fileIdx: Int?, displayName: String, extraTrackers: List<String>, cb: Callbacks) {
        stop()
        synchronized(lock) {
            stopped.set(false)
            shutDown = false
        }
        val hash = infoHash.trim().lowercase()
        if (!Regex("^[0-9a-f]{40}$").matches(hash)) {
            cb.onError("Invalid info hash")
            return
        }
        worker = Thread({ run(hash, fileIdx, displayName, extraTrackers, cb) }, "cosmistream-torrent").apply {
            isDaemon = true
            start()
        }
    }

    private fun run(hash: String, fileIdx: Int?, displayName: String, extraTrackers: List<String>, cb: Callbacks) {
        // While this stream owns the hash, a hover prefetch of it never adds a second handle to the shared session.
        markActive(hash)
        try {
            dataDir.mkdirs()
            // One session shared by every stream (and warmed up when a title opens), so its DHT and peers are ready.
            val sm = session ?: acquireSession().also {
                val keep = synchronized(lock) {
                    if (!shutDown) { session = it; true } else false
                }
                if (!keep) {
                    releaseSessionLater()
                    return
                }
            }
            if (stopped.get()) return
            cb.onStatus(Status("Finding peers…", 0, 0, 0))
            val trackers = (extraTrackers + DEFAULT_TRACKERS).distinct()
            val magnet = buildMagnet(hash, displayName, trackers)
            // A hover / focus prefetch of this torrent may be about to deliver (and cache) its metadata.
            awaitPrefetch(hash, PREFETCH_TIMEOUT_S + 5)
            if (stopped.get()) return
            // Add the magnet itself and wait for its metadata on that torrent: the peers found meanwhile keep
            // downloading (fetching the metadata separately and re-adding the torrent dropped them).
            val sha = Sha1Hash.parseHex(hash)
            // The same torrent from the previous stream (e.g. the next episode of a season pack) may still be
            // being removed from the shared session; adding it again before that finishes would be a no-op.
            for (i in 0 until 50) {
                val old = sm.find(sha)
                if (old == null || !old.isValid) break
                Thread.sleep(100)
            }
            if (stopped.get()) return
            val cachedInfo = cachedMetadata(cacheRoot, hash)
            if (cachedInfo != null) {
                // Seen before: add with the remembered metadata, so peers are asked for video data right away.
                val chosenCached = chooseFile(cachedInfo, fileIdx)
                val startPrios = Array(cachedInfo.numFiles()) { if (it == chosenCached) Priority.TOP_PRIORITY else Priority.IGNORE }
                sm.download(cachedInfo, dataDir, null, startPrios, null, TorrentFlags.SEQUENTIAL_DOWNLOAD)
            } else {
                sm.download(magnet, dataDir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
            }
            var found: TorrentHandle? = null
            for (i in 0 until 100) {
                found = sm.find(sha)
                if (found != null && found.isValid) break
                Thread.sleep(100)
            }
            val h = found?.takeIf { it.isValid } ?: run {
                cb.onError("Couldn't start the torrent")
                return
            }
            val keepHandle = synchronized(lock) {
                if (!stopped.get()) { handle = h; true } else false
            }
            if (!keepHandle) {
                runCatching { sm.remove(h, SessionHandle.DELETE_FILES) }
                return
            }
            if (cachedInfo != null) {
                // A .torrent made from the info section has no trackers: re-add the magnet's.
                for (tr in trackers) runCatching { h.addTracker(AnnounceEntry(tr)) }
            }
            h.resume()
            val metaDeadline = System.currentTimeMillis() + METADATA_TIMEOUT_S * 1000L
            while (!h.status().hasMetadata()) {
                if (stopped.get()) return
                if (System.currentTimeMillis() > metaDeadline) {
                    cb.onError("Couldn't get torrent metadata within ${METADATA_TIMEOUT_S}s. The torrent may have no peers.")
                    return
                }
                val peers = h.status().numPeers()
                cb.onStatus(Status(if (peers > 0) "Fetching torrent info…" else "Finding peers…", peers, 0, 0))
                Thread.sleep(150)
            }
            if (stopped.get()) return
            val ti = h.torrentFile() ?: run {
                cb.onError("Torrent metadata unavailable")
                return
            }
            if (cachedInfo == null) saveMetadata(cacheRoot, hash, ti) // next time: no metadata fetch
            val fs = ti.files()
            val chosen = chooseFile(ti, fileIdx)
            val priorities = Array(fs.numFiles()) { if (it == chosen) Priority.TOP_PRIORITY else Priority.IGNORE }
            h.prioritizeFiles(priorities)
            h.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)

            val pieceLen = ti.pieceLength().toLong()
            val fileOffset = fs.fileOffset(chosen)
            val fileSize = fs.fileSize(chosen)
            val firstPiece = (fileOffset / pieceLen).toInt()
            val lastPiece = ((fileOffset + fileSize - 1) / pieceLen).toInt()
            val file = File(dataDir, fs.filePath(chosen))

            // Prime the start (playback) and the end (container index, e.g. MP4 moov / MKV cues).
            val headPieces = (firstPiece..minOf(lastPiece, firstPiece + HEAD_PIECES - 1)).toList()
            val tailPieces = (maxOf(firstPiece, lastPiece - 1)..lastPiece).toList()
            // The planner sets their deadlines (see PiecePlanner).
            val planner = PiecePlanner(h, ti.numPieces(), firstPiece, lastPiece, pieceLen, fileSize)
            planner.start()

            val needed = (headPieces + tailPieces).distinct()
            while (!stopped.get()) {
                val have = needed.count { h.havePiece(it) }
                val st = h.status()
                if (st.errorCode().isError()) {
                    if (!stopped.get()) cb.onError("Torrent error: ${st.errorCode().getMessage()}")
                    return
                }
                cb.onStatus(statusOf("Buffering", st, have * 100 / needed.size))
                // Hand the stream to the player once the container header is in: it buffers the rest itself
                // (reads block until pieces arrive) instead of waiting here for the whole head and tail.
                if (have == needed.size || h.havePiece(firstPiece)) break
                Thread.sleep(500)
            }
            if (stopped.get()) return

            val token = randomToken()
            val srv = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            val keepServer = synchronized(lock) {
                if (!stopped.get()) { server = srv; true } else false
            }
            if (!keepServer) {
                runCatching { srv.close() }
                return
            }
            Thread({ serve(srv, token, h, file, fileOffset, fileSize, pieceLen, lastPiece, planner) }, "cosmistream-torrent-http")
                .apply { isDaemon = true; start() }

            cb.onReady("http://127.0.0.1:${srv.localPort}/$token/${URLEncoder.encode(fs.fileName(chosen), "UTF-8")}", fs.fileName(chosen))

            // Keep reporting progress while playing.
            while (!stopped.get()) {
                val st = h.status()
                if (st.errorCode().isError()) {
                    if (!stopped.get()) cb.onError("Torrent error: ${st.errorCode().getMessage()}")
                    return
                }
                cb.onStatus(statusOf("Streaming", st, (st.progress() * 100).toInt()))
                Thread.sleep(1000)
            }
        } catch (e: InterruptedException) {
            // stopped
        } catch (e: Throwable) {
            if (!stopped.get()) cb.onError(e.message ?: e.javaClass.simpleName)
        } finally {
            if (stopped.get()) releaseActive()
        }
    }

    private fun serve(
        srv: ServerSocket, token: String, h: TorrentHandle, file: File,
        fileOffset: Long, fileSize: Long, pieceLen: Long, lastPiece: Int, planner: PiecePlanner
    ) {
        while (!stopped.get() && !srv.isClosed) {
            val socket = try {
                srv.accept()
            } catch (e: IOException) {
                if (stopped.get() || srv.isClosed) return
                // Transient failure (e.g. out of file descriptors): back off instead of spinning.
                try { Thread.sleep(ACCEPT_BACKOFF_MS) } catch (ie: InterruptedException) { return }
                continue
            }
            if (activeClients.incrementAndGet() > MAX_CLIENTS) {
                activeClients.decrementAndGet()
                runCatching {
                    socket.use { writeHead(it.getOutputStream(), "503 Service Unavailable", listOf("Content-Length: 0", "Connection: close")) }
                }
                continue
            }
            try {
                Thread({
                    try {
                        socket.use { handleClient(it, token, h, file, fileOffset, fileSize, pieceLen, lastPiece, planner) }
                    } catch (e: Throwable) {
                        // Never let a client thread crash the app (interrupted, torrent removed, I/O error…).
                    } finally {
                        activeClients.decrementAndGet()
                    }
                }, "cosmistream-torrent-client").apply { isDaemon = true; start() }
            } catch (e: Throwable) {
                activeClients.decrementAndGet()
                runCatching { socket.close() }
            }
        }
    }

    private fun handleClient(
        socket: Socket, token: String, h: TorrentHandle, file: File,
        fileOffset: Long, fileSize: Long, pieceLen: Long, lastPiece: Int, planner: PiecePlanner
    ) {
        socket.soTimeout = 30_000
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = reader.readLine() ?: return
        var rangeHeader: String? = null
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) rangeHeader = line.substringAfter(':').trim()
        }
        val parts = requestLine.split(' ')
        val out = socket.getOutputStream()
        if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD") || !parts[1].startsWith("/$token/")) {
            writeHead(out, "404 Not Found", listOf("Content-Length: 0"))
            return
        }
        var start = 0L
        var end = fileSize - 1
        var partial = false
        var badRange = false
        rangeHeader?.let { r ->
            val m = Regex("""bytes=(\d*)-(\d*)""").find(r)
            if (m != null) {
                partial = true
                val a = m.groupValues[1]
                val b = m.groupValues[2]
                // Digits-only per the regex, but may still overflow Long -> treat as unsatisfiable.
                val aNum = if (a.isEmpty()) null else a.toLongOrNull()
                val bNum = if (b.isEmpty()) null else b.toLongOrNull()
                if ((a.isNotEmpty() && aNum == null) || (b.isNotEmpty() && bNum == null)) {
                    badRange = true
                } else if (aNum == null && bNum != null) {
                    start = maxOf(0L, fileSize - bNum)
                } else {
                    start = aNum ?: 0L
                    if (bNum != null) end = minOf(end, bNum)
                }
            }
        }
        if (badRange || start > end || start >= fileSize) {
            writeHead(out, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$fileSize", "Content-Length: 0"))
            return
        }
        val length = end - start + 1
        val headers = mutableListOf(
            "Content-Type: ${mimeFor(file.name)}",
            "Accept-Ranges: bytes",
            "Content-Length: $length",
            "Connection: close"
        )
        if (partial) headers += "Content-Range: bytes $start-$end/$fileSize"
        writeHead(out, if (partial) "206 Partial Content" else "200 OK", headers)
        if (parts[0] == "HEAD") return

        var pos = start
        val buf = ByteArray(64 * 1024)
        var raf: RandomAccessFile? = null
        // Each Range request (players seek by reconnecting) re-centres the piece plan on its offset.
        val readerId = planner.register(((fileOffset + start) / pieceLen).toInt())
        try {
            while (pos <= end && !stopped.get()) {
                val piece = ((fileOffset + pos) / pieceLen).toInt()
                // Pull the window around this position forward, then wait for the piece we need.
                planner.advance(readerId, piece, !h.havePiece(piece))
                var lastDone = -1L
                var lastProgressAt = System.currentTimeMillis()
                var polls = 0
                while (!h.havePiece(piece)) {
                    if (stopped.get()) return
                    if (polls++ % 10 == 0) {
                        // Abandoned connection (seek / stop): free the thread instead of waiting on its piece.
                        if (clientGone(socket)) return
                        val st = h.status()
                        if (st.errorCode().isError()) return
                        val done = st.totalDone()
                        val now = System.currentTimeMillis()
                        if (done != lastDone) {
                            lastDone = done
                            lastProgressAt = now
                        } else if (now - lastProgressAt > STALL_TIMEOUT_MS) {
                            return
                        }
                    }
                    Thread.sleep(100)
                }
                if (raf == null) raf = RandomAccessFile(file, "r")
                val pieceEndInFile = minOf(end + 1, (piece + 1L) * pieceLen - fileOffset)
                raf.seek(pos)
                while (pos < pieceEndInFile) {
                    val n = raf.read(buf, 0, minOf(buf.size.toLong(), pieceEndInFile - pos).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    pos += n
                }
            }
            out.flush()
        } catch (e: SocketException) {
            // Player closed the connection (seek / stop) — normal.
        } finally {
            planner.unregister(readerId)
            raf?.close()
        }
    }

    /**
     * Seek-aware piece scheduling for the streamed file (mirrors the desktop TorrentStreamer.Stream):
     * head/tail edges (container header, MP4 moov / MKV cues) stay priority 7 with deadlines only until on disk;
     * around the playhead and every live reader, staggered deadlines on the next [urgentPieces] (~15 s of video).
     * Deadlines from an old position are reset on each replan. Concurrent readers (a player's second connection
     * near the end for the index) each keep a window instead of fighting.
     *
     * SEQUENTIAL_DOWNLOAD stays on: the sequential picker takes priority-7 pieces, then fills in order from the
     * first missing piece whose priority isn't 0, and deadlines override both. Missing pieces behind the playhead
     * get priority 0 so that cursor restarts at the playhead after a seek (data on disk is kept; seeking back
     * restores them). Dropping sequential for a priority-7/6 window measured slower on desktop (rarest-first
     * scatter across the window).
     */
    private inner class PiecePlanner(
        private val h: TorrentHandle,
        private val numPieces: Int,
        private val firstPiece: Int,
        private val lastPiece: Int,
        pieceLen: Long,
        fileSize: Long
    ) {
        private val urgentPieces: Int
        private val readAheadPieces: Int
        private val deadlineStepMs: Int
        private val readers = HashMap<Long, Int>()
        private val planned = HashMap<Long, Int>()
        private var nextId = 0L
        /** Playhead: piece of the newest non-index-probe reader; kept when that reader disconnects. */
        private var anchor = firstPiece
        private var anchorOwner = -1L
        private val deadlined = HashSet<Int>()
        private var lastPrios: Array<Priority>? = null

        init {
            // Bitrate guess without a duration: episodes (< 3 GB) ~45 min, films ~110 min. Only sizes the windows.
            val bps = maxOf(250_000L, fileSize / (if (fileSize < (3L shl 30)) 2_700L else 6_600L))
            val perPieceMs = maxOf(1L, pieceLen * 1000L / bps)
            // At least 8 MiB ahead is urgent (small-piece torrents), otherwise ~URGENT_SECONDS of video, at most 64.
            val minUrgent = maxOf(6L, ((8L shl 20) + pieceLen - 1) / pieceLen)
            urgentPieces = maxOf(minUrgent, minOf(64L, (bps * URGENT_SECONDS + pieceLen - 1) / pieceLen)).toInt()
            readAheadPieces = minOf(96, urgentPieces * 2)
            deadlineStepMs = (perPieceMs / 2).coerceIn(40L, 1_500L).toInt()
        }

        private fun isIndexProbe(piece: Int): Boolean =
            piece > lastPiece - maxOf(TAIL_PIECES, (lastPiece - firstPiece) / 100)

        @Synchronized fun start() {
            // Never let the session queue (active_downloads) pause or delay the torrent being watched.
            runCatching { h.unsetFlags(TorrentFlags.AUTO_MANAGED); h.resume() }
            replan()
        }

        @Synchronized fun register(piece: Int): Long {
            val id = ++nextId
            readers[id] = piece
            if (!isIndexProbe(piece)) {
                anchorOwner = id
                anchor = piece
            }
            return id // no planned entry yet: the first advance() replans
        }

        /** Replans on a new request, when the reader must wait, or after moving a quarter window. */
        @Synchronized fun advance(id: Long, piece: Int, waiting: Boolean) {
            readers[id] = piece
            if (id == anchorOwner) anchor = piece
            val at = planned[id]
            if (waiting || at == null || kotlin.math.abs(piece - at) >= maxOf(1, urgentPieces / 4)) replan()
        }

        @Synchronized fun unregister(id: Long) {
            readers.remove(id)
            planned.remove(id)
            if (!stopped.get()) replan()
        }

        private fun replan() {
            try {
                if (stopped.get() || !h.isValid) return
                val want = HashMap<Int, Int>()
                val edges = ArrayList<Int>()
                fun need(p: Int, ms: Int): Boolean {
                    if (h.havePiece(p)) return false
                    want[p] = minOf(ms, want[p] ?: Int.MAX_VALUE)
                    return true
                }
                val head = minOf(HEAD_PIECES, lastPiece - firstPiece + 1)
                for (i in 0 until head) if (need(firstPiece + i, i * 150)) edges += firstPiece + i
                for (i in 0 until TAIL_PIECES) {
                    if (lastPiece - i < firstPiece + head) break
                    if (need(lastPiece - i, 400 + i * 150)) edges += lastPiece - i
                }
                // Before the player's first request only the edges are urgent (more deadlines slow the header down).
                val positions = HashSet(readers.values).apply { if (anchorOwner >= 0) add(anchor) }
                for (pos in positions) {
                    for (k in 0 until urgentPieces) {
                        if (pos + k > lastPiece) break
                        need(pos + k, 100 + k * deadlineStepMs)
                    }
                }
                for (p in deadlined) if (p !in want) h.resetPieceDeadline(p)
                for ((p, ms) in want) h.setPieceDeadline(p, ms)
                deadlined.clear()
                deadlined.addAll(want.keys)
                planned.clear()
                planned.putAll(readers)

                val pr = Array(numPieces) { Priority.IGNORE }
                // Quantised so the array (and prioritizePieces) only changes every quarter window of movement.
                val q = maxOf(1, urgentPieces / 4)
                val behind = firstPiece + ((anchor - firstPiece) / q) * q
                for (p in behind..lastPiece) pr[p] = Priority.DEFAULT
                for (pos in positions) {
                    for (k in 0 until urgentPieces + readAheadPieces) {
                        if (pos + k > lastPiece) break
                        pr[pos + k] = Priority.DEFAULT
                    }
                }
                for (p in edges) pr[p] = Priority.TOP_PRIORITY
                if (lastPrios?.contentEquals(pr) != true) {
                    h.prioritizePieces(pr)
                    lastPrios = pr
                }
            } catch (e: Throwable) {
                // handle being torn down
            }
        }
    }

    /**
     * True once the player has closed its side. Players send nothing after the request headers, so a
     * 1 ms read either times out (still connected) or hits EOF. Not "newest request wins": players may
     * keep two connections open at once, and aborting the live one truncates playback.
     */
    private fun clientGone(socket: Socket): Boolean = try {
        val old = socket.soTimeout
        socket.soTimeout = 1
        try { socket.getInputStream().read() < 0 } finally { socket.soTimeout = old }
    } catch (e: java.net.SocketTimeoutException) {
        false
    } catch (e: IOException) {
        true
    }

    private fun writeHead(out: OutputStream, status: String, headers: List<String>) {
        val sb = StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
        headers.forEach { sb.append(it).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    /** Stops streaming, removes the torrent and deletes downloaded data. */
    fun stop() {
        stopped.set(true)
        var srv: ServerSocket? = null
        var w: Thread? = null
        var h: TorrentHandle? = null
        var sm: SessionManager? = null
        synchronized(lock) {
            srv = server; server = null
            w = worker; worker = null
            h = handle; handle = null
            sm = session
        }
        runCatching { srv?.close() }
        releaseActive()
        w?.interrupt()
        h?.let { th -> runCatching { sm?.remove(th, SessionHandle.DELETE_FILES) } }
        runCatching { dataDir.deleteRecursively() }
    }

    /** Shuts the BitTorrent session down entirely (activity destroyed). */
    fun shutdown() {
        stop()
        var sm: SessionManager? = null
        synchronized(lock) {
            shutDown = true
            sm = session
            session = null
        }
        // The shared session stays up a few minutes for the next stream (see releaseSessionLater).
        if (sm != null) releaseSessionLater()
    }

    private fun statusOf(stage: String, st: TorrentStatus, bufferedPercent: Int): Status {
        // Scrape counts (numComplete/numIncomplete) are -1 until a tracker answers; fall back to the peer list.
        val swarmSeeds = st.numComplete().takeIf { it >= 0 } ?: st.listSeeds()
        val swarmLeechers = st.numIncomplete().takeIf { it >= 0 } ?: (st.listPeers() - st.listSeeds()).coerceAtLeast(0)
        return Status(
            stage = stage,
            peers = st.numPeers(),
            downloadBytesPerSec = st.downloadPayloadRate(),
            bufferedPercent = bufferedPercent.coerceIn(0, 100),
            seeds = st.numSeeds(),
            uploadBytesPerSec = st.uploadPayloadRate(),
            progressPercent = (st.progress() * 100).toInt().coerceIn(0, 100),
            swarmPeers = swarmSeeds + swarmLeechers,
            swarmSeeds = swarmSeeds,
            availability = st.distributedCopies(),
            downloadedBytes = st.totalWantedDone(),
            totalBytes = st.totalWanted()
        )
    }

    private fun randomToken(): String {
        val b = ByteArray(16)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val METADATA_TIMEOUT_S = 60
        /** How long the shared session stays up after the last stream (keeps its DHT warm for the next one). */
        private const val SESSION_IDLE_MS = 5 * 60 * 1000L
        private const val DHT_BOOTSTRAP = "dht.libtorrent.org:25401,router.bittorrent.com:6881,router.utorrent.com:6881," +
            "dht.transmissionbt.com:6881,router.bitcomet.com:6881"

        private val sessionLock = Any()
        private var shared: SessionManager? = null
        private var idleGeneration = 0L
        private val idleTimer by lazy { java.util.Timer("cosmistream-torrent-idle", true) }
        @Volatile private var torrentProfile: String = "Default"
        @Volatile private var customMaxConnections: Int = 250
        /** UPnP / NAT-PMP port mapping on the router: off unless the user enables "Open router ports". */
        @Volatile var openRouterPorts: Boolean = false
            private set

        fun configure(profile: String?, customConns: Int = 250, openPorts: Boolean = false) = synchronized(sessionLock) {
            torrentProfile = profile?.takeIf { it.isNotBlank() } ?: "Default"
            customMaxConnections = customConns.coerceIn(40, 800)
            openRouterPorts = openPorts
            shared?.let { sm ->
                val sp = SettingsPack()
                applyProfile(sp)
                sm.applySettings(sp)
            }
        }

        /** Router port mapping (UPnP + NAT-PMP) per [openRouterPorts]; also used by [TorrentDownloader]. */
        fun applyPortMapping(sp: SettingsPack) {
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_upnp.swigValue(), openRouterPorts)
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_natpmp.swigValue(), openRouterPorts)
        }

        private fun applyProfile(sp: SettingsPack) {
            applyPortMapping(sp)
            // Peer timeouts follow Nuvio's streaming engine (3 s connect): dead peers are dropped fast so live ones fill in.
            val (conns, speed, boost, timeout) = when (torrentProfile.lowercase()) {
                "soft" -> listOf(80, 60, 35, 5)
                "fast" -> listOf(350, 350, 200, 3)
                "ultra fast" -> listOf(500, 500, 200, 3)
                "custom" -> listOf(customMaxConnections, customMaxConnections, (customMaxConnections / 2).coerceAtMost(200), 3)
                else -> listOf(200, 200, 120, 3)
            }
            sp.setEnableDht(true)
            // Local peer discovery (LAN multicast only): peers on the same network are the fastest source.
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_lsd.swigValue(), true)
            sp.setDhtBootstrapNodes(DHT_BOOTSTRAP)
            sp.connectionsLimit(conns)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.connection_speed.swigValue(), speed)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.torrent_connect_boost.swigValue(), boost)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.peer_connect_timeout.swigValue(), timeout)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.min_reconnect_time.swigValue(), 4)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.request_timeout.swigValue(), 4)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.handshake_timeout.swigValue(), 20)
            // Short request queues (1 s worth, at most 64 blocks per peer): urgent pieces aren't stuck behind a slow
            // peer's backlog; a 100 ms tick lets deadlines and choking react quickly; TCP only (uTP ramps up slower).
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.request_queue_time.swigValue(), 1)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.max_out_request_queue.swigValue(), 64)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.tick_interval.swigValue(), 100)
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_outgoing_utp.swigValue(), false)
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.close_redundant_connections.swigValue(), false)
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.smooth_connects.swigValue(), false)
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
            // Urgent pieces: never hand a whole piece to one peer (0: its blocks spread over every peer, so it arrives
            // sooner); time out a silent request after 10 s (default 20 s); non-strict end game so the last blocks of a
            // deadline piece can be requested twice instead of waiting on the slowest peer.
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.whole_pieces_threshold.swigValue(), 0)
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.piece_timeout.swigValue(), 10)
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.strict_end_game_mode.swigValue(), false)
        }

        /** The shared session (started on first use) with settings that find peers and start streams sooner. */
        fun acquireSession(): SessionManager = synchronized(sessionLock) {
            idleGeneration++ // cancels a pending idle stop
            shared ?: SessionManager(false).also { sm ->
                val sp = SettingsPack()
                applyProfile(sp)
                // POSIX disk I/O instead of libtorrent 2's mmap storage, which installs process-wide
                // SIGSEGV/SIGBUS handlers (on desktop this crashed the JVM; avoid it on ART too).
                sm.start(SessionParams(sp).apply { setPosixDiskIO() })
                shared = sm
            }
        }

        /** Stops the shared session after [SESSION_IDLE_MS] unless a stream (or warm-up) uses it again. */
        fun releaseSessionLater() {
            val gen = synchronized(sessionLock) { ++idleGeneration }
            idleTimer.schedule(object : java.util.TimerTask() {
                override fun run() {
                    val sm = synchronized(sessionLock) {
                        if (idleGeneration != gen) return
                        // A stream still uses the session (a prefetch / warm-up released it meanwhile): keep it;
                        // that stream's shutdown() schedules the stop again.
                        if (synchronized(prefetchLock) { activeHashes.isNotEmpty() }) return
                        shared.also { shared = null }
                    }
                    runCatching { sm?.stop() }
                }
            }, SESSION_IDLE_MS)
        }

        /** Starts the session in the background when a title opens, so a stream picked next connects faster. */
        fun warmUp() {
            Thread({
                runCatching { acquireSession() }
                releaseSessionLater()
            }, "cosmistream-torrent-warmup").apply { isDaemon = true; start() }
        }

        /** Stops the shared session now (the app is closing). */
        fun stopSessionNow() {
            val sm = synchronized(sessionLock) {
                idleGeneration++
                shared.also { shared = null }
            }
            runCatching { sm?.stop() }
        }
        // ------------------------------------------------------------ metadata cache + hover prefetch

        private const val META_CACHE_DIR = ".meta-cache"
        private const val META_CACHE_KEEP = 500
        private const val PREFETCH_TIMEOUT_S = 25
        private val HASH_RE = Regex("^[0-9a-f]{40}$")

        /** Guards [activeHashes] and [prefetching]. */
        private val prefetchLock = Any()
        /** Info hashes being streamed (count per hash): never prefetched, so no second handle is added. */
        private val activeHashes = HashMap<String, Int>()

        /**
         * Held while a torrent streams: Wi-Fi power saving (aggressive on Android TV boxes) otherwise sleeps the radio
         * between packets and cuts BitTorrent throughput. Low-latency mode on Android 10+, high-performance before.
         */
        @Volatile private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

        fun initWifiLock(ctx: android.content.Context) {
            if (wifiLock != null) return
            wifiLock = runCatching {
                val wm = ctx.applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
                @Suppress("DEPRECATION")
                val mode = if (android.os.Build.VERSION.SDK_INT >= 29) android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    else android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
                wm.createWifiLock(mode, "cosmistream:torrent").apply { setReferenceCounted(false) }
            }.getOrNull()
        }

        /** Call with [prefetchLock] held. */
        private fun syncWifiLock() {
            val l = wifiLock ?: return
            runCatching {
                if (activeHashes.isNotEmpty()) { if (!l.isHeld) l.acquire() } else if (l.isHeld) l.release()
            }
        }
        /** Metadata fetches started from a focused / hovered row, by info hash; counted down when done. */
        private val prefetching = HashMap<String, java.util.concurrent.CountDownLatch>()

        fun buildMagnet(hash: String, displayName: String, trackers: List<String>): String = buildString {
            append("magnet:?xt=urn:btih:").append(hash)
            append("&dn=").append(URLEncoder.encode(displayName, "UTF-8"))
            for (t in trackers) append("&tr=").append(URLEncoder.encode(t, "UTF-8"))
        }

        /** [fileIdx] when valid, else the largest video file (else the largest file). */
        fun chooseFile(ti: TorrentInfo, fileIdx: Int?): Int {
            val fs = ti.files()
            return when {
                fileIdx != null && fileIdx in 0 until fs.numFiles() -> fileIdx
                else -> (0 until fs.numFiles())
                    .sortedWith(compareByDescending<Int> { isVideo(fs.fileName(it)) }.thenByDescending { fs.fileSize(it) })
                    .first()
            }
        }

        private fun metaFile(cacheRoot: File, hash: String) = File(File(cacheRoot, META_CACHE_DIR), "${hash.lowercase()}.torrent")

        /** Cached .torrent for [hash] (checked to have that info hash), or null: replays skip the metadata fetch. */
        fun cachedMetadata(cacheRoot: File, hash: String): TorrentInfo? {
            val f = metaFile(cacheRoot, hash)
            if (!f.isFile) return null
            return try {
                val ti = TorrentInfo(f.readBytes())
                if (ti.infoHash().toHex().equals(hash, ignoreCase = true)) {
                    f.setLastModified(System.currentTimeMillis())
                    ti
                } else {
                    f.delete()
                    null
                }
            } catch (e: Throwable) {
                f.delete()
                null
            }
        }

        /** Remembers a torrent's metadata as a minimal .torrent ("d4:info…e"); trackers come from the magnet. */
        fun saveMetadata(cacheRoot: File, hash: String, ti: TorrentInfo) {
            try {
                val span = ti.swig().get_info_section()
                val n = span.size().toInt()
                if (n <= 0 || n > 16 * 1024 * 1024) return
                val info = ByteArray(n) { span.at(it.toLong()) }
                saveMetadataBytes(cacheRoot, hash, info, wrapInfo = true)
            } catch (e: Throwable) {
                // the cache is only an optimisation
            }
        }

        /** [data] is a whole .torrent, or ([wrapInfo]) just its info dictionary. Kept only if the hash matches. */
        fun saveMetadataBytes(cacheRoot: File, hash: String, data: ByteArray, wrapInfo: Boolean) {
            try {
                val torrent = if (wrapInfo) "d4:info".toByteArray(Charsets.US_ASCII) + data + 'e'.code.toByte() else data
                if (!TorrentInfo(torrent).infoHash().toHex().equals(hash, ignoreCase = true)) return
                val dir = File(cacheRoot, META_CACHE_DIR)
                dir.mkdirs()
                val f = metaFile(cacheRoot, hash)
                val tmp = File(dir, f.name + ".tmp")
                tmp.writeBytes(torrent)
                if (!tmp.renameTo(f)) { // rename(2) replaces atomically
                    tmp.delete()
                    return
                }
                val all = (dir.listFiles() ?: return).filter { it.name.endsWith(".torrent") }.sortedBy { it.lastModified() }
                for (i in 0 until all.size - META_CACHE_KEEP) all[i].delete() // keep the newest
            } catch (e: Throwable) {
                // the cache is only an optimisation
            }
        }

        /**
         * Fetches and caches a torrent's metadata in the background (a few KB from its peers) with the shared session,
         * so pressing Play starts downloading video at once. No-op when cached, already prefetching, or being streamed.
         * SessionManager.fetchMagnet adds (and afterwards removes) its own temporary handle.
         */
        fun prefetchMetadata(cacheRoot: File, infoHash: String, displayName: String, extraTrackers: List<String>) {
            val hash = infoHash.trim().lowercase()
            if (!HASH_RE.matches(hash) || metaFile(cacheRoot, hash).isFile) return
            val done = java.util.concurrent.CountDownLatch(1)
            synchronized(prefetchLock) {
                if (activeHashes.containsKey(hash) || prefetching.containsKey(hash)) return
                prefetching[hash] = done
            }
            try {
                Thread({
                    try {
                        val sm = acquireSession()
                        val tmp = File(cacheRoot, ".meta").apply { mkdirs() }
                        val magnet = buildMagnet(hash, displayName, (extraTrackers + DEFAULT_TRACKERS).distinct())
                        val data: ByteArray? = sm.fetchMagnet(magnet, PREFETCH_TIMEOUT_S, tmp)
                        if (data != null) saveMetadataBytes(cacheRoot, hash, data, wrapInfo = false)
                    } catch (e: Throwable) {
                        // no peers yet: Play fetches it as usual
                    } finally {
                        synchronized(prefetchLock) { prefetching.remove(hash) }
                        done.countDown()
                        releaseSessionLater()
                    }
                }, "cosmistream-torrent-prefetch").apply { isDaemon = true; start() }
            } catch (e: Throwable) {
                synchronized(prefetchLock) { prefetching.remove(hash) }
                done.countDown()
            }
        }

        /** Lets a running prefetch of [hash] finish (it saves the metadata and removes its handle) before streaming. */
        private fun awaitPrefetch(hash: String, maxSeconds: Int) {
            val latch = synchronized(prefetchLock) { prefetching[hash] } ?: return
            latch.await(maxSeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS)
        }

        private const val HEAD_PIECES = 6
        private const val TAIL_PIECES = 2
        private const val URGENT_SECONDS = 15L
        private const val MAX_CLIENTS = 8
        private const val STALL_TIMEOUT_MS = 180_000L
        private const val ACCEPT_BACKOFF_MS = 250L
        private val VIDEO_EXT = setOf("mkv", "mp4", "m4v", "webm", "avi", "mov", "ts", "m2ts", "wmv", "flv")

        val DEFAULT_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://zer0day.ch:1337/announce",
            "udp://tracker.publictracker.xyz:6969/announce",
            "http://tracker.renfei.net:8080/announce",
            "udp://udp.tracker.projectk.org:23333/announce",
            "udp://tracker.tryhackx.org:6969/announce",
            "udp://tracker.theoks.net:6969/announce",
            "udp://tracker.startwork.cv:1337/announce",
            "udp://tracker.qu.ax:6969/announce",
            "udp://tracker.plx.im:6969/announce",
            "udp://tracker.nyaa.vc:6969/announce",
            "udp://tracker.iperson.xyz:6969/announce",
            "udp://tracker.gmi.gd:6969/announce",
            "udp://tracker.fnix.net:6969/announce",
            "udp://tracker.flatuslifir.is:6969/announce",
            "udp://tracker.ducks.party:1984/announce",
            "udp://tracker.bluefrog.pw:2710/announce"
        )

        /**
         * Peer strength in bars (0..4): the mean of a seed score and a speed score, rounded up,
         * so a well-seeded but idle torrent and a fast torrent with few seeds both read as healthy.
         */
        fun signalBars(peers: Int, seeds: Int, downloadBytesPerSec: Int): Int {
            if (peers <= 0) return 0
            val bySeeds = when {
                seeds >= 10 -> 4
                seeds >= 5 -> 3
                seeds >= 2 -> 2
                else -> 1
            }
            val bySpeed = when {
                downloadBytesPerSec >= 2_000_000 -> 4
                downloadBytesPerSec >= 700_000 -> 3
                downloadBytesPerSec >= 150_000 -> 2
                downloadBytesPerSec > 0 -> 1
                else -> 0
            }
            return ((bySeeds + bySpeed + 1) / 2).coerceIn(1, 4)
        }

        fun isVideo(name: String) = name.substringAfterLast('.', "").lowercase() in VIDEO_EXT

        fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "ts", "m2ts" -> "video/mp2t"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "flac" -> "audio/flac"
            else -> "application/octet-stream"
        }
    }
}
