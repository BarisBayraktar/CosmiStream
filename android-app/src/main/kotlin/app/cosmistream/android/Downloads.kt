package app.cosmistream.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Download manager (process singleton): the persisted list, the scheduler (max concurrent, Wi-Fi only), HTTP and
 * torrent jobs on their own threads, completion notifications and [DownloadService] (the foreground service that keeps
 * the process alive while anything downloads).
 *
 * Threading: every record change goes through [lock]; listeners are called on the main thread (coalesced), so UI can
 * read [list] / [live] there. Persistence (filesDir/downloads.json) runs on a background executor.
 */
object Downloads {
    private const val TAG = "CosmiStreamDownloads"

    const val PREF_WIFI_ONLY = "dl_wifi_only"
    const val PREF_MAX_CONCURRENT = "dl_max_concurrent"
    const val PREF_SEED = "dl_seed_after"
    const val CHANNEL_PROGRESS = "downloads"
    const val CHANNEL_DONE = "downloads_done"
    const val ACTION_OPEN = "app.cosmistream.action.OPEN_DOWNLOAD"
    const val ACTION_SHOW = "app.cosmistream.action.SHOW_DOWNLOADS"
    const val EXTRA_ID = "download_id"

    private const val FILE = "downloads.json"
    private const val WORK_RESUME = "cosmistream-downloads-resume"
    private const val MAX_RETRIES = 6
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 8
    private const val PERSIST_EVERY_MS = 5_000L

    private enum class Stop { PAUSE, CANCEL, NETWORK }

    private class Job(val id: String) {
        @Volatile var stop: Stop? = null
        @Volatile var conn: HttpURLConnection? = null
        @Volatile var seeding = false
        /** yt-dlp process id while a yt-dlp job runs. */
        @Volatile var processId: String? = null
    }

    /** Stops a job's network IO (HTTP connection or yt-dlp process) so its thread notices [Job.stop]. */
    private fun interrupt(job: Job) {
        runCatching { job.conn?.disconnect() }
        job.processId?.let { YtDlp.cancel(it) }
    }

    private val lock = Any()
    private lateinit var app: Context
    private val records = LinkedHashMap<String, DownloadRecord>()
    private val liveMap = HashMap<String, DownloadLive>()
    private val jobs = HashMap<String, Job>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "cosmistream-downloads-io").apply { isDaemon = true } }
    private var torrentEngine: TorrentDownloader? = null
    private var initialized = false
    private var notifyPosted = false
    @Volatile private var networkOk = true
    @Volatile private var networkKnown = false

    private val prefs: SharedPreferences get() = app.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)

    // region setup

    /** Loads the list (once per process), watches the network and resumes what was running. */
    fun init(ctx: Context) {
        synchronized(lock) {
            if (initialized) return
            initialized = true
            app = ctx.applicationContext
            val raw = runCatching { File(app.filesDir, FILE).takeIf { it.isFile }?.readText() }.getOrNull()
            for (r in DownloadRecord.decodeList(raw)) records[r.id] = DownloadRecord.afterRestart(r)
        }
        ensureChannels(app)
        watchNetwork()
        schedule()
    }

    private fun watchNetwork() {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        networkOk = computeNetworkOk(cm)
        networkKnown = true
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = changed()
                override fun onLost(network: Network) = changed()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = changed()
                private fun changed() {
                    val ok = computeNetworkOk(cm)
                    if (ok != networkOk) {
                        networkOk = ok
                        schedule()
                    }
                }
            })
        }.onFailure { Log.w(TAG, "Network callback failed", it) }
    }

    private fun computeNetworkOk(cm: ConnectivityManager): Boolean {
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        // "Wi-Fi only" = only on unmetered networks (Wi-Fi, Ethernet); metered Wi-Fi hotspots pause too.
        return !wifiOnly() || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Re-evaluates the network after a settings change. */
    fun settingsChanged() {
        if (!initialized) return
        app.getSystemService(ConnectivityManager::class.java)?.let { networkOk = computeNetworkOk(it) }
        schedule()
    }

    fun wifiOnly(): Boolean = prefs.getBoolean(PREF_WIFI_ONLY, true)
    fun maxConcurrent(): Int = prefs.getInt(PREF_MAX_CONCURRENT, 2).coerceIn(1, 3)
    fun seedAfter(): Boolean = prefs.getBoolean(PREF_SEED, false)

    /** Why waiting downloads wait: "Waiting for Wi-Fi" / "Waiting for a connection". */
    fun waitingReason(): String {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val online = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } == true
        return if (online && wifiOnly()) "Waiting for Wi-Fi" else "Waiting for a connection"
    }

    /** App-specific external storage (no permission needed); internal storage when there's none. */
    fun baseDir(ctx: Context): File {
        val ext = runCatching { ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) }.getOrNull()
        return File(ext ?: File(ctx.filesDir, "downloads"), "CosmiStream")
    }

    private fun metaDir(): File = File(app.filesDir, "download-torrents")

    private fun torrents(): TorrentDownloader = synchronized(lock) {
        torrentEngine ?: TorrentDownloader(metaDir()).also { torrentEngine = it }
    }

    // endregion

    // region queries & listeners

    fun list(): List<DownloadRecord> = synchronized(lock) { records.values.sortedByDescending { it.createdAt } }
    fun get(id: String): DownloadRecord? = synchronized(lock) { records[id] }
    fun live(id: String): DownloadLive? = synchronized(lock) { liveMap[id] }
    fun isSeeding(id: String): Boolean = synchronized(lock) { jobs[id]?.seeding == true }

    /** Anything that needs the foreground service: running, queued, waiting or seeding. */
    fun hasWork(): Boolean = synchronized(lock) { records.values.any { it.state.isActive } || jobs.values.any { it.seeding } }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private fun notifyListeners() {
        synchronized(lock) {
            if (notifyPosted) return
            notifyPosted = true
        }
        main.post {
            synchronized(lock) { notifyPosted = false }
            listeners.forEach { runCatching { it() }.onFailure { e -> Log.w(TAG, "Listener failed", e) } }
        }
    }

    /** The finished (or partially downloaded torrent) file on disk, or null. */
    fun fileFor(r: DownloadRecord): File? {
        val name = r.fileName ?: return null
        return File(r.dir, name).takeIf { it.isFile }
    }

    // endregion

    // region commands

    /** Adds an HTTP(S) download; returns a message for the user when it isn't added. */
    fun enqueueHttp(ctx: Context, title: String, subtitle: String, source: String, url: String, headers: List<String> = emptyList()): String? {
        init(ctx)
        if (!DownloadMath.isDownloadableUrl(url)) return "This stream is a live / adaptive playlist and can't be saved as a file"
        synchronized(lock) {
            records.values.firstOrNull { it.url == url && it.state != DlState.FAILED }?.let { return "Already in Downloads" }
            val r = DownloadRecord(
                id = UUID.randomUUID().toString(), kind = DownloadRecord.KIND_HTTP, title = title, subtitle = subtitle, source = source,
                url = url, headers = headers, dir = baseDir(app).path, createdAt = System.currentTimeMillis()
            )
            records[r.id] = r
        }
        changed()
        return null
    }

    // region yt-dlp (official YouTube uploads)

    /** Adds a yt-dlp download of [pageUrl] with [options] (see [YtDlp.optionsFor]). */
    fun enqueueYtDlp(ctx: Context, title: String, subtitle: String, source: String, pageUrl: String, options: List<String>): String? {
        init(ctx)
        synchronized(lock) {
            records.values.firstOrNull { it.kind == DownloadRecord.KIND_YTDLP && it.url == pageUrl && it.options == options && it.state != DlState.FAILED }
                ?.let { return "Already in Downloads" }
            val r = DownloadRecord(
                id = UUID.randomUUID().toString(), kind = DownloadRecord.KIND_YTDLP, title = title, subtitle = subtitle, source = source,
                url = pageUrl, dir = File(baseDir(app), "youtube").path, createdAt = System.currentTimeMillis(), options = options
            )
            records[r.id] = r
        }
        changed()
        return null
    }

    private fun runYtDlpJob(job: Job) = runJob(job, torrent = false, ytdlp = true)

    private fun runYtDlp(job: Job) {
        val r = get(job.id) ?: return
        val url = r.url ?: run { fail(job.id, "Missing video URL"); return }
        setLive(job.id, DownloadLive(stage = "Starting yt-dlp…"))
        notifyListeners()
        job.processId = job.id
        var lastTick = 0L
        val file = try {
            YtDlp.download(app, url, File(r.dir), r.options, job.id) { pct, eta, line ->
                val now = System.currentTimeMillis()
                if (now - lastTick < 500L) return@download
                lastTick = now
                val stage = when {
                    line.contains("[Merger]") || line.contains("[ExtractAudio]") || line.contains("[VideoConvertor]") -> "Converting…"
                    line.contains("[Embed") || line.contains("[Metadata]") -> "Embedding…"
                    pct <= 0f -> "Preparing…"
                    eta > 0 -> DownloadMath.formatEta(eta) + " left"
                    else -> null
                }
                // yt-dlp reports a percentage, not bytes: progress is kept as per-mille of a nominal 1000.
                update(job.id) { it.copy(totalBytes = 1000L, doneBytes = (pct * 10).toLong().coerceIn(0L, 1000L)) }
                setLive(job.id, DownloadLive(stage = stage))
                notifyListeners()
            }
        } catch (t: Throwable) {
            if (job.stop != null) return
            fail(job.id, t.message?.takeIf { YtDlp.isExplanation(it) }
                ?: ("yt-dlp: " + (t.message?.lineSequence()?.lastOrNull { it.isNotBlank() }?.take(200) ?: t.javaClass.simpleName)))
            return
        } finally {
            job.processId = null
        }
        if (job.stop != null) return
        update(job.id) { it.copy(dir = file.parent ?: it.dir, fileName = file.name, totalBytes = file.length(), doneBytes = file.length()) }
        complete(job.id)
    }

    // endregion

    fun enqueueTorrent(ctx: Context, title: String, subtitle: String, source: String, infoHash: String, fileIdx: Int?, trackers: List<String>): String? {
        init(ctx)
        val hash = infoHash.trim().lowercase()
        if (!Regex("^[0-9a-f]{40}$").matches(hash)) return "Invalid torrent"
        synchronized(lock) {
            records.values.firstOrNull { it.infoHash == hash && it.fileIdx == fileIdx && it.state != DlState.FAILED }?.let { return "Already in Downloads" }
            // One folder per torrent: its downloads share it (see TorrentDownloader).
            val dir = records.values.firstOrNull { it.infoHash == hash && it.exportedUri == null }?.dir
                ?: File(File(baseDir(app), "torrents"), (DownloadMath.sanitizeFileName(title) ?: "Torrent") + " " + hash.take(8)).path
            val r = DownloadRecord(
                id = UUID.randomUUID().toString(), kind = DownloadRecord.KIND_TORRENT, title = title, subtitle = subtitle, source = source,
                infoHash = hash, fileIdx = fileIdx, trackers = trackers,
                dir = dir, createdAt = System.currentTimeMillis()
            )
            records[r.id] = r
        }
        changed()
        return null
    }

    fun pause(id: String) {
        synchronized(lock) {
            val r = records[id] ?: return
            jobs[id]?.let { job ->
                if (job.seeding) return@let
                job.stop = Stop.PAUSE
                interrupt(job)
            }
            if (r.state.isActive) records[id] = r.copy(state = DlState.PAUSED)
        }
        changed()
    }

    fun resume(id: String) {
        synchronized(lock) {
            val r = records[id] ?: return
            if (r.state == DlState.PAUSED || r.state == DlState.FAILED) records[id] = r.copy(state = DlState.QUEUED, error = null)
        }
        changed()
    }

    fun pauseAll() {
        list().filter { it.state.isActive }.forEach { pause(it.id) }
    }

    /** Stops sharing finished torrents: only [id] when given, else all of them. */
    fun stopSeeding(id: String? = null) {
        synchronized(lock) {
            jobs.values.filter { it.seeding && (id == null || it.id == id) }.forEach { it.stop = Stop.PAUSE }
        }
    }

    /**
     * Cancels (unfinished) or deletes (finished) download [id]: the record goes at once, its files are removed by
     * the job when one is running, else in the background. A file moved to the shared Movies collection stays.
     */
    fun delete(id: String) {
        val r: DownloadRecord
        synchronized(lock) {
            r = records.remove(id) ?: return
            liveMap.remove(id)
            val job = jobs[id]
            if (job != null) {
                pendingDeletes[id] = r
                job.stop = Stop.CANCEL
                interrupt(job)
            } else {
                io.execute { deleteFiles(r) }
            }
        }
        NotificationManagerCompat.from(app).cancel(notifId(id))
        changed()
    }

    /** Deletes every finished download; returns how many. */
    fun clearFinished(): Int {
        val done = list().filter { it.state == DlState.COMPLETED }
        done.forEach { delete(it.id) }
        return done.size
    }

    fun setPosition(id: String, positionMs: Long, durationMs: Long) {
        synchronized(lock) {
            val r = records[id] ?: return
            records[id] = r.copy(positionMs = positionMs.coerceAtLeast(0L), durationMs = durationMs.coerceAtLeast(0L))
        }
        persist()
    }

    /** Bytes used by downloads (blocking: walks the download folder). */
    fun storageUsed(ctx: Context): Long = baseDir(ctx).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /**
     * URL for the player: the exported content:// URI, the file path, or — for a torrent still downloading — a
     * loopback URL that waits for pieces. Null when there's nothing to play yet.
     */
    fun playableUrl(id: String): String? {
        val r = get(id) ?: return null
        r.exportedUri?.let { return it }
        if (r.state == DlState.COMPLETED) return fileFor(r)?.path
        if (r.isTorrent) {
            val src = torrentEngine?.source(id) ?: return null
            // No loopback socket with the network permission revoked: nothing to play until it has finished.
            return runCatching { LocalMedia.server.publish(r.fileName?.substringAfterLast('/') ?: "video.mkv", src) }.getOrNull()
        }
        return null
    }

    /**
     * Moves a finished file into the shared Movies/CosmiStream collection (MediaStore, Android 10+). Blocking; returns
     * an error message or null.
     */
    fun exportToMovies(id: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "Moving to Movies needs Android 10 or newer"
        val r0 = get(id) ?: return "Download not found"
        if (r0.state != DlState.COMPLETED) return "The download isn't finished"
        if (r0.exportedUri != null) return "Already in Movies"
        // Stop seeding first so the file isn't in use.
        synchronized(lock) { jobs[id]?.stop = Stop.PAUSE }
        for (i in 0 until 50) {
            if (synchronized(lock) { jobs[id] } == null) break
            Thread.sleep(100)
        }
        val r = get(id) ?: return "Download not found"
        val file = fileFor(r) ?: return "The file is missing"
        val name = file.name
        val mime = TorrentStreamer.mimeFor(name).takeIf { it.startsWith("video/") } ?: "video/mp4"
        val cr = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CosmiStream")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) }.getOrNull()
            ?: return "Couldn't create the file in Movies"
        try {
            cr.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } } ?: throw IOException("no output stream")
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { cr.delete(uri, null, null) }
            return "Couldn't copy the file: ${e.message ?: e.javaClass.simpleName}"
        }
        // The copy is complete: drop the app's copy (and torrent data / metadata).
        if (r.isTorrent) {
            deleteTorrentFiles(r)
        } else {
            file.delete()
        }
        synchronized(lock) { records[id]?.let { records[id] = it.copy(exportedUri = uri.toString()) } }
        changed()
        return null
    }

    // endregion

    // region scheduler

    private fun changed() {
        notifyListeners()
        persist()
        schedule()
    }

    /** Starts / stops jobs for the current network, settings and slots, then keeps the service in step. */
    fun schedule() {
        if (!initialized) return
        val allowed = (networkOk || !networkKnown) && !timeLimited
        val toStart = ArrayList<String>()
        synchronized(lock) {
            for (job in jobs.values) {
                if (job.stop != null) continue
                if (!allowed) {
                    job.stop = if (job.seeding) Stop.PAUSE else Stop.NETWORK
                    interrupt(job)
                } else if (job.seeding && !seedAfter()) {
                    job.stop = Stop.PAUSE
                }
            }
            var running = jobs.values.count { !it.seeding && it.stop == null }
            for (r in records.values.sortedBy { it.createdAt }) {
                if (r.state != DlState.QUEUED && r.state != DlState.WAITING_NETWORK) continue
                if (jobs.containsKey(r.id)) continue
                when {
                    !allowed -> if (r.state != DlState.WAITING_NETWORK) records[r.id] = r.copy(state = DlState.WAITING_NETWORK)
                    torrentBusyElsewhere(r) -> if (r.state == DlState.WAITING_NETWORK) records[r.id] = r.copy(state = DlState.QUEUED)
                    running < maxConcurrent() -> {
                        records[r.id] = r.copy(state = DlState.DOWNLOADING, error = null)
                        jobs[r.id] = Job(r.id)
                        toStart += r.id
                        running++
                    }
                    r.state == DlState.WAITING_NETWORK -> records[r.id] = r.copy(state = DlState.QUEUED)
                }
            }
        }
        for (id in toStart) {
            val job = synchronized(lock) { jobs[id] } ?: continue
            val r = get(id) ?: continue
            Thread({ if (r.kind == DownloadRecord.KIND_YTDLP) runYtDlpJob(job) else runJob(job, r.isTorrent) }, "cosmistream-download").apply { isDaemon = true; start() }
        }
        notifyListeners()
        if (!onlyWaiting()) parked = false
        if (hasWork() && !timeLimited && !parked) DownloadService.start(app)
    }

    /**
     * The service left the foreground because every download waits for a network: it stays away until one of them
     * can go on (Android 14+ gives dataSync services only 6 hours a day, which waiting would use up).
     */
    @Volatile private var parked = false

    fun onlyWaiting(): Boolean = synchronized(lock) {
        DownloadMath.onlyWaitingForNetwork(records.values.map { it.state }, jobs.values.any { it.seeding })
    }

    /** Called by the service as it leaves: WorkManager brings the process back once there is a network again. */
    fun park() {
        parked = true
        runCatching {
            val network = if (wifiOnly()) NetworkType.UNMETERED else NetworkType.CONNECTED
            WorkManager.getInstance(app).enqueueUniqueWork(WORK_RESUME, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DownloadResumeWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
                    .build())
        }.onFailure { Log.w(TAG, "Couldn't schedule the resume: ${LogRedact.err(it)}") }
    }

    fun downloading(): Boolean = synchronized(lock) { records.values.any { it.state == DlState.DOWNLOADING } }

    private fun runJob(job: Job, torrent: Boolean, ytdlp: Boolean = false) {
        try {
            if (ytdlp) runYtDlp(job) else if (torrent) runTorrent(job) else runHttp(job)
        } catch (t: Throwable) {
            Log.w(TAG, "Download job crashed: ${LogRedact.err(t)}")
            fail(job.id, t.message ?: t.javaClass.simpleName)
        } finally {
            val cancelled: DownloadRecord?
            synchronized(lock) {
                jobs.remove(job.id)
                liveMap[job.id]?.let { liveMap[job.id] = it.copy(bytesPerSec = 0L, uploadBytesPerSec = 0L, seeding = false, stage = null) }
                cancelled = pendingDeletes.remove(job.id)
                when (job.stop) {
                    Stop.NETWORK -> records[job.id]?.let { if (it.state == DlState.DOWNLOADING) records[job.id] = it.copy(state = DlState.WAITING_NETWORK) }
                    Stop.PAUSE -> records[job.id]?.let { if (it.state == DlState.DOWNLOADING) records[job.id] = it.copy(state = DlState.PAUSED) }
                    else -> Unit
                }
            }
            cancelled?.let { deleteFiles(it) }
            changed()
        }
    }

    /** Deleted while their job was running: the job's thread removes the files once it has stopped. */
    private val pendingDeletes = HashMap<String, DownloadRecord>()

    private fun update(id: String, f: (DownloadRecord) -> DownloadRecord): DownloadRecord? = synchronized(lock) {
        val r = records[id] ?: return null
        f(r).also { records[id] = it }
    }

    private fun setLive(id: String, l: DownloadLive) = synchronized(lock) { liveMap[id] = l }

    private fun fail(id: String, message: String) {
        val r = update(id) { it.copy(state = DlState.FAILED, error = message) } ?: return
        postDone(r, failed = true)
    }

    private fun complete(id: String): DownloadRecord? {
        val r = update(id) { it.copy(state = DlState.COMPLETED, error = null, completedAt = System.currentTimeMillis(),
            doneBytes = if (it.totalBytes > 0) it.totalBytes else it.doneBytes) } ?: return null
        postDone(r, failed = false)
        changed()
        return r
    }

    private fun deleteFiles(r: DownloadRecord) {
        if (r.exportedUri != null) return
        if (r.isTorrent) {
            deleteTorrentFiles(r)
        } else {
            File(r.dir, ".${r.id}.part").delete()
            // Unfinished, the name is only the wish: the file under it can be another download's.
            if (r.state == DlState.COMPLETED) r.fileName?.let { File(r.dir, it).takeIf { f -> f.isFile }?.delete() }
            // yt-dlp: its partial / intermediate files are named "… [<video id>].…".
            if (r.kind == DownloadRecord.KIND_YTDLP && r.state != DlState.COMPLETED) {
                r.url?.let { YouTube.videoIdOf(it) }?.let { vid ->
                    File(r.dir).listFiles()?.filter { it.name.contains("[$vid]") }?.forEach { it.delete() }
                }
            }
        }
    }

    /** Deletes what only torrent download [r] uses: other downloads of the same torrent keep their files. */
    private fun deleteTorrentFiles(r: DownloadRecord) {
        val engine = torrentEngine
        engine?.remove(r.id)
        val others = synchronized(lock) { records.values.filter { it.id != r.id && it.infoHash == r.infoHash && it.exportedUri == null } }
        if (others.isEmpty()) File(metaDir(), "${r.infoHash}.torrent").delete()
        val here = others.filter { it.dir == r.dir }
        if (here.isEmpty()) {
            File(r.dir).deleteRecursively()
            return
        }
        val name = r.fileName ?: return
        if (here.any { it.fileName == name || it.fileIdx == r.fileIdx || it.fileName == null && it.fileIdx == null }) return
        engine?.fileDeleted(r.infoHash, name)
        File(r.dir, name).delete()
    }

    /** A torrent can only run in one folder at a time: a download of it elsewhere (made by an older version) waits. */
    private fun torrentBusyElsewhere(r: DownloadRecord): Boolean {
        if (!r.isTorrent) return false
        var busy = false
        for (job in jobs.values) {
            val leaving = pendingDeletes[job.id]
            val o = leaving ?: records[job.id] ?: continue
            if (o.infoHash != r.infoHash || leaving == null && o.dir == r.dir) continue
            busy = true
            if (job.seeding) job.stop = Stop.PAUSE // sharing gives way to a download
        }
        return busy
    }

    private var lastPersist = 0L

    private fun persist() {
        if (!initialized) return
        val snapshot = synchronized(lock) { records.values.toList() }
        try {
            io.execute {
                runCatching {
                    val f = File(app.filesDir, FILE)
                    val tmp = File(app.filesDir, "$FILE.tmp")
                    tmp.writeText(DownloadRecord.encodeList(snapshot))
                    if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
                }.onFailure { Log.w(TAG, "Saving downloads failed", it) }
            }
        } catch (e: Exception) {
            // Executor gone (process ending).
        }
    }

    private fun persistThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastPersist >= PERSIST_EVERY_MS) {
            lastPersist = now
            persist()
        }
    }

    // endregion

    // region HTTP

    private class HttpFail(message: String, val retryable: Boolean) : IOException(message)

    private fun runHttp(job: Job) {
        var attempt = 0
        while (job.stop == null) {
            try {
                if (httpOnce(job)) return
            } catch (e: HttpFail) {
                if (job.stop != null) return
                if (!e.retryable || ++attempt > MAX_RETRIES) { fail(job.id, e.message ?: "Download failed"); return }
                backoff(job, attempt)
            } catch (e: IOException) {
                if (job.stop != null) return
                if (++attempt > MAX_RETRIES) { fail(job.id, "Network error: ${e.message ?: e.javaClass.simpleName}"); return }
                backoff(job, attempt)
            }
        }
    }

    private fun backoff(job: Job, attempt: Int) {
        setLive(job.id, DownloadLive(stage = "Retrying…"))
        notifyListeners()
        val until = System.currentTimeMillis() + minOf(60_000L, 2_000L shl (attempt - 1))
        while (job.stop == null && System.currentTimeMillis() < until) {
            try { Thread.sleep(250) } catch (e: InterruptedException) { return }
        }
    }

    /** One connection attempt; true when the download is finished (or stopped cleanly). */
    private fun httpOnce(job: Job): Boolean {
        val r0 = get(job.id) ?: return true
        val dir = File(r0.dir).apply { mkdirs() }
        val part = File(dir, ".${r0.id}.part")
        val partLen = if (part.isFile) part.length() else 0L
        val originalHost = runCatching { URI(r0.url).host }.getOrNull()
        var url = r0.url ?: throw HttpFail("No URL", retryable = false)
        var hops = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "CosmiStream-Android/0.4.0")
                setRequestProperty("Accept-Encoding", "identity")
                // Credentials (Jellyfin) only go to the host they were meant for, not to a redirect target.
                if (runCatching { URI(url).host }.getOrNull().equals(originalHost, ignoreCase = true)) {
                    for (h in r0.headers) {
                        val i = h.indexOf(':')
                        if (i > 0) setRequestProperty(h.substring(0, i).trim(), h.substring(i + 1).trim())
                    }
                }
                DownloadMath.rangeHeader(partLen)?.let { range ->
                    setRequestProperty("Range", range)
                    r0.validator?.let { setRequestProperty("If-Range", it) }
                }
            }
            job.conn = conn
            if (job.stop != null) { conn.disconnect(); return true }
            val code = conn.responseCode
            if (code in 300..399 && code != 304) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank() || ++hops > MAX_REDIRECTS) throw HttpFail("Too many redirects", retryable = false)
                url = URI(url).resolve(loc.trim().replace(" ", "%20")).toString()
                if (!url.startsWith("http://") && !url.startsWith("https://")) throw HttpFail("Redirected to an unsupported address", retryable = false)
                continue
            }
            break
        }
        try {
            val code = conn.responseCode
            val contentLength = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val decision = DownloadMath.resumeDecision(partLen, code, conn.getHeaderField("Content-Range"), contentLength, r0.totalBytes)
            val (offset, total) = when (decision) {
                is DownloadMath.Resume.Append -> decision.offset to decision.total
                is DownloadMath.Resume.Restart -> 0L to decision.total
                DownloadMath.Resume.Complete -> return finishHttp(job.id, part, dir, null)
                is DownloadMath.Resume.Fail -> {
                    // A server that won't resume this partial file: start over next attempt.
                    if (decision.retryable && partLen > 0 && (code == 206 || code == 416)) part.delete()
                    throw HttpFail(decision.message, decision.retryable)
                }
            }
            if (total > 0 && !DownloadMath.hasSpaceFor(total - offset, dir.usableSpace)) {
                throw HttpFail("Not enough free storage (needs ${(total - offset) / 1_000_000} MB more)", retryable = false)
            }
            val validator = conn.getHeaderField("ETag")?.takeIf { !it.startsWith("W/") } ?: conn.getHeaderField("Last-Modified")
            update(job.id) {
                it.copy(
                    fileName = it.fileName ?: DownloadMath.chooseFileName(conn.getHeaderField("Content-Disposition"), url, it.title, conn.contentType),
                    totalBytes = total, doneBytes = offset, validator = validator ?: it.validator.takeIf { offset > 0 }
                )
            }
            notifyListeners()
            persist()
            val meter = SpeedMeter()
            var done = offset
            var lastTick = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part, offset > 0).use { out ->
                    if (offset == 0L) out.channel.truncate(0)
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        if (job.stop != null) return true
                        val n = try { input.read(buf) } catch (e: IOException) { if (job.stop != null) return true else throw e }
                        if (n < 0) break
                        if (done == 0L && DownloadMath.isWebPage(conn.contentType, buf, n)) {
                            throw HttpFail("Unexpected response (HTTP $code)", retryable = false)
                        }
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastTick >= 500L) {
                            lastTick = now
                            meter.add(now, done)
                            update(job.id) { it.copy(doneBytes = done) }
                            setLive(job.id, DownloadLive(bytesPerSec = meter.bytesPerSec()))
                            notifyListeners()
                            persistThrottled()
                        }
                    }
                }
            }
            update(job.id) { it.copy(doneBytes = done) }
            if (total > 0 && done < total) throw IOException("connection closed early")
            return finishHttp(job.id, part, dir, done)
        } finally {
            job.conn = null
            conn.disconnect()
        }
    }

    private val moveLock = Any()

    private fun finishHttp(id: String, part: File, dir: File, size: Long?): Boolean {
        val r = get(id) ?: return true
        val wanted = r.fileName ?: DownloadMath.chooseFileName(null, r.url, r.title, null)
        // Two downloads of the same name can finish together, and a rename replaces what is there.
        val (name, dest) = synchronized(moveLock) {
            val name = DownloadMath.uniqueName(wanted) { File(dir, it).exists() }
            val dest = File(dir, name)
            if (!part.renameTo(dest)) throw HttpFail("Couldn't save the file", retryable = false)
            name to dest
        }
        // Deleted meanwhile: no record would ever name this file.
        if (update(id) { it.copy(fileName = name, totalBytes = size ?: dest.length(), doneBytes = dest.length()) } == null) dest.delete()
        complete(id)
        return true
    }

    // endregion

    // region torrent

    private fun runTorrent(job: Job) {
        val r0 = get(job.id) ?: return
        val engine = torrents()
        setLive(job.id, DownloadLive(stage = "Finding peers…"))
        notifyListeners()
        val added = try {
            engine.add(job.id, r0.infoHash.orEmpty(), r0.fileIdx, r0.title, r0.trackers, File(r0.dir),
                TorrentDownloader.METADATA_TIMEOUT_S) { job.stop != null }
        } catch (e: IOException) {
            if (job.stop == null) fail(job.id, e.message ?: "Torrent failed")
            return
        }
        update(job.id) { it.copy(fileName = added.relPath, totalBytes = added.fileSize) }
        notifyListeners()
        persist()
        try {
            while (true) {
                if (job.stop != null) return
                val s = engine.snapshot(job.id) ?: run { fail(job.id, "The torrent stopped unexpectedly"); return }
                if (s.error != null) { fail(job.id, "Torrent error: ${s.error}"); return }
                if (!job.seeding) update(job.id) { it.copy(doneBytes = s.done, totalBytes = if (s.total > 0) s.total else it.totalBytes) }
                setLive(job.id, DownloadLive(
                    bytesPerSec = s.downRate, uploadBytesPerSec = s.upRate, peers = s.peers, seeds = s.seeds, seeding = job.seeding,
                    stage = if (s.checking) "Checking files…" else if (s.peers == 0 && !job.seeding) "Finding peers…" else null
                ))
                if (s.finished && !job.seeding) {
                    // Decide first: a seeding job doesn't take a download slot when complete() reschedules.
                    val seed = seedAfter() && networkOk
                    job.seeding = seed
                    complete(job.id)
                    if (!seed) return
                }
                notifyListeners()
                persistThrottled()
                Thread.sleep(1_000)
            }
        } finally {
            engine.remove(job.id)
        }
    }

    // endregion

    // region notifications

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(listOf(
            NotificationChannel(CHANNEL_PROGRESS, AppI18n.t("Download progress"), NotificationManager.IMPORTANCE_LOW).apply {
                description = AppI18n.t("Ongoing downloads")
                setShowBadge(false)
            },
            NotificationChannel(CHANNEL_DONE, AppI18n.t("Finished downloads"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = AppI18n.t("A download finished or failed")
            }
        ))
    }

    fun notifId(id: String): Int = 0x4000_0000 or (id.hashCode() and 0x0FFF_FFFF)

    private fun postDone(r: DownloadRecord, failed: Boolean) {
        if (!ReleaseNotifications.canPost(app)) return
        val intent = Intent(app, CosmiStreamActivity::class.java).apply {
            action = if (failed) ACTION_SHOW else ACTION_OPEN
            putExtra(EXTRA_ID, r.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pending = PendingIntent.getActivity(app, notifId(r.id), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(app, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_cosmistream)
            .setContentTitle(AppI18n.t(if (failed) "Download failed" else "Downloaded"))
            .setContentText(listOf(r.title, r.subtitle).filter { it.isNotBlank() }.joinToString(" · ") +
                if (failed && r.error != null) " — ${AppI18n.t(r.error)}" else "")
            .apply {
                if (failed && YtDlp.isExplanation(r.error)) setStyle(NotificationCompat.BigTextStyle().bigText(AppI18n.t(r.error!!)))
            }
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(if (failed) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_STATUS)
            .build()
        try {
            NotificationManagerCompat.from(app).notify(notifId(r.id), n)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission revoked", e)
        }
    }

    /** Android's daily time for downloads in the background ran out: nothing starts until the app is opened again. */
    @Volatile private var timeLimited = false

    /** The app is on screen: Android gives a fresh allowance, so downloads go on. */
    fun appInForeground() {
        if (!timeLimited && !parked) return
        timeLimited = false
        parked = false
        schedule()
    }

    /** Pauses everything for the system's foreground-service time limit (Android 15+ dataSync). */
    fun onServiceTimeout() {
        timeLimited = true
        synchronized(lock) {
            for (job in jobs.values) {
                job.stop = if (job.seeding) Stop.PAUSE else Stop.NETWORK
                interrupt(job)
            }
        }
    }

    // endregion
}

/**
 * A network is back after [Downloads.park]: the waiting downloads go on. It stays while bytes move (WorkManager ends it
 * after some minutes; downloads go on for as long as the process lives, and with the service once the app is opened).
 */
class DownloadResumeWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Downloads.init(applicationContext)
        Downloads.settingsChanged()
        try {
            while (!isStopped && Downloads.downloading()) Thread.sleep(2_000)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return if (Downloads.onlyWaiting()) Result.retry() else Result.success()
    }
}
