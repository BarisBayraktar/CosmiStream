package app.cosmistream.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Live TV recording, as in the desktop app's Recorder.java: a channel (or a catch-up programme) saved to a file
 * from a start time to a stop time. Plain streams are copied (reconnecting until the stop time); HLS is followed
 * from the best variant, AES-128 segments decrypted, fMP4 saved as .mp4. [RecordingService] keeps the process
 * alive while a recording runs or is about to.
 *
 * Recordings are saved (encrypted: the addresses carry IPTV logins) until they end, and each has an alarm, so a
 * scheduled one starts with the app closed or after a restart, and one that was cut off goes on ([restore]).
 */
internal object Recorder {
    enum class State { WAITING, RECORDING, DONE, FAILED, CANCELLED }

    class Job(val title: String, val folder: File, val startAtMs: Long, @Volatile var stopAtMs: Long,
              val url: String = "", val headers: Map<String, String> = emptyMap(), val id: String = UUID.randomUUID().toString()) {
        @Volatile var state = State.WAITING
        @Volatile var bytes = 0L
        @Volatile var file: File? = null
        @Volatile var error: String? = null
        @Volatile var mp4 = false
        /** Where the finished file was moved (a content:// address in Movies/CosmiStream), else null. */
        @Volatile var uri: String? = null
        @Volatile internal var thread: Thread? = null
        val active get() = state == State.WAITING || state == State.RECORDING
        /** Recording, or so close to its start that the device has to stay awake. */
        fun near(now: Long = System.currentTimeMillis()) = state == State.RECORDING || state == State.WAITING && startAtMs - now < NEAR_MS
        fun cancel() {
            val waiting = synchronized(this) {
                if (!active) return
                (state == State.WAITING).also { state = State.CANCELLED }
            }
            thread?.interrupt()
            if (waiting) ended(this)
        }

        internal fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("folder", folder.path)
            .put("start", startAtMs).put("stop", stopAtMs).put("url", url).put("headers", JSONObject(headers as Map<*, *>))
            .put("part", file?.path ?: "").put("mp4", mp4)

        companion object {
            internal fun fromJson(o: JSONObject): Job {
                val h = o.optJSONObject("headers") ?: JSONObject()
                return Job(o.getString("title"), File(o.getString("folder")), o.getLong("start"), o.getLong("stop"), o.getString("url"),
                    h.keys().asSequence().associateWith { h.optString(it) }, o.getString("id")).also {
                    it.file = o.optString("part").takeIf { p -> p.isNotEmpty() }?.let { p -> File(p) }
                    it.mp4 = o.optBoolean("mp4")
                }
            }
        }
    }

    private const val NEAR_MS = 120_000L
    private const val PREFS = "cosmistream_recordings"
    private const val KEY_JOBS = "jobs"
    /** New recordings while [KEY_JOBS] can't be read (Keystore unavailable): merged back once it can. */
    private const val KEY_PENDING = "jobs_pending"
    private const val KEY_RETRIES = "retries"
    private const val MAX_RETRIES = 10
    private const val MAX_PLAYLIST_BYTES = 4 * 1024 * 1024
    /** A recording that got something gives up only after this long without a byte (or at its stop time). */
    private const val SILENCE_MS = 30 * 60_000L

    val jobs = CopyOnWriteArrayList<Job>()
    /** Told when a recording ended (on the recording's thread). */
    @Volatile var onEnded: ((Job) -> Unit)? = null
    @Volatile private var app: Context? = null

    /** Whether [RecordingService] is needed: something records or starts soon, or waits without an alarm to rely on. */
    fun needsService(ctx: Context): Boolean = hasNear() || !exactAlarms(ctx) && jobs.any { it.active }
    /** Something to stay awake for: recording, about to, or still moving a finished file. */
    fun hasNear() = publishing.get() > 0 || jobs.any { it.near() }
    private val publishing = java.util.concurrent.atomic.AtomicInteger()
    /** The title of a file being moved to Movies, for the notification. */
    @Volatile var publishingTitle: String? = null
        private set

    /** Records [url] (a channel, a Stalker placeholder or a catch-up address) between the two times, in the background. */
    @Synchronized fun start(ctx: Context, title: String, url: String, headers: Map<String, String>, folder: File, startAtMs: Long, stopAtMs: Long): Job {
        app = ctx.applicationContext
        // Saving below replaces the stored list: what an earlier process left has to be in it.
        if (!restored) restore(ctx, report = true)
        val job = Job(title, folder, startAtMs, stopAtMs, url, headers)
        jobs += job
        save()
        setAlarm(ctx, job)
        startDue()
        return job
    }

    /**
     * Brings back the recordings of an earlier process: due ones start (a cut-off one goes on in a new file, what it had
     * is kept), later ones get their alarm. Ones missed entirely are only reported with [report] (the app is open).
     * Blocking (reads files). What was already recorded is moved to Movies on the returned thread, after the due ones
     * have started: that copy can be gigabytes.
     */
    fun restore(ctx: Context, report: Boolean): Thread? {
        val pieces = ArrayList<Job>()
        synchronized(this) { restoreList(ctx, report, pieces) }
        if (locked(ctx)) retryLater(ctx)
        startDue()
        if (pieces.isEmpty()) return null
        publishing.incrementAndGet() // before the thread runs, so the service is asked for
        return Thread({
            try {
                for (p in pieces) publish(ctx.applicationContext, p)
            } finally {
                publishing.decrementAndGet()
            }
        }, "cosmistream-publish").apply { start() }
    }

    /** The saved list can't be read right now; nothing of it is touched. */
    private fun locked(ctx: Context): Boolean = store(ctx).isLocked(KEY_JOBS)

    /** Another try in a few minutes (after a restart there is no other alarm yet); a limited number of them. */
    private fun retryLater(ctx: Context) {
        val sp = store(ctx)
        val n = sp.getInt(KEY_RETRIES, 0)
        if (n >= MAX_RETRIES) return
        sp.edit().putInt(KEY_RETRIES, n + 1).apply()
        wake(ctx, "retry", System.currentTimeMillis() + 120_000L)
    }

    /** Missed recordings nobody has been told about yet: they stay in the list until the app is opened. */
    private val unreported = ArrayList<JSONObject>()
    @Volatile private var restored = false

    private fun restoreList(ctx: Context, report: Boolean, pieces: MutableList<Job>) {
        app = ctx.applicationContext
        val now = System.currentTimeMillis()
        val known = jobs.mapTo(HashSet()) { it.id }
        val store = store(ctx)
        val readable = !store.isLocked(KEY_JOBS)
        for (o in saved(store, KEY_JOBS) + saved(store, KEY_PENDING)) {
            val job = runCatching { Job.fromJson(o) }.getOrNull() ?: continue
            if (!known.add(job.id)) continue
            val over = job.stopAtMs <= now
            if (over && !report) {
                if (unreported.none { it.optString("id") == job.id }) unreported += o
                continue
            }
            val part = job.file
            if (part != null && part.isFile && part.length() > 0L) {
                val piece = Job(job.title, job.folder, job.startAtMs, job.stopAtMs)
                piece.file = part
                piece.bytes = part.length()
                piece.mp4 = job.mp4
                piece.state = State.DONE
                finish(piece)
                pieces += piece
                jobs += piece
                job.file = null
                if (over) continue
            } else {
                job.file = null
            }
            if (over) {
                job.state = State.FAILED
                job.error = AppI18n.t("The device was off at that time")
            }
            jobs += job
            if (!over) setAlarm(ctx, job)
        }
        if (readable) {
            if (report) unreported.clear()
            restored = true
            if (store.getInt(KEY_RETRIES, 0) != 0) store.edit().remove(KEY_RETRIES).apply()
        }
        save()
    }

    private fun saved(store: android.content.SharedPreferences, key: String): List<JSONObject> {
        val arr = runCatching { JSONArray(store.getString(key, "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    /** Starts every recording whose time has come. Cheap; called by the alarm, the service and [restore]. */
    fun startDue() {
        for (job in jobs) {
            if (job.state != State.WAITING || job.startAtMs > System.currentTimeMillis()) continue
            synchronized(job) {
                if (job.state != State.WAITING) return@synchronized
                if (job.stopAtMs <= System.currentTimeMillis()) {
                    job.state = State.FAILED
                    job.error = AppI18n.t("The device was off at that time")
                    ended(job)
                    return@synchronized
                }
                job.state = State.RECORDING
                run(job)
            }
        }
    }

    private fun run(job: Job) {
        val t = Thread({
            // Background priority: a recording must never take CPU from the UI or the player (weak TV boxes).
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            try {
                recordWhenOnline(job)
                if (job.state == State.RECORDING) job.state = if (job.bytes > 0) State.DONE else State.FAILED
                if (job.state == State.FAILED && job.error == null) job.error = "Nothing was received"
            } catch (e: InterruptedException) {
                if (job.state != State.CANCELLED) job.state = if (job.bytes > 0) State.DONE else State.FAILED
            } catch (e: Exception) {
                if (job.state != State.CANCELLED) {
                    if (job.error == null) job.error = LogRedact.text(e.message ?: e.javaClass.simpleName)
                    job.state = if (job.bytes > 0) State.DONE else State.FAILED
                }
            } finally {
                finish(job)
                app?.let { publish(it, job) }
                ended(job)
            }
        }, "cosmistream-record")
        t.isDaemon = true
        job.thread = t
        t.start()
    }

    /** The server's answer was no; trying again won't help. */
    private class Refused(message: String) : IOException(message)

    /** Just woken or restarted, a device may need a while to get its Wi-Fi back: a start that fails is repeated. */
    private fun recordWhenOnline(job: Job) {
        val giveUp = minOf(job.stopAtMs, System.currentTimeMillis() + 180_000L)
        while (true) {
            try {
                return record(job, if (Stalker.isPlaceholder(job.url)) Stalker.resolve(job.url) else job.url, job.headers)
            } catch (e: IOException) {
                if (e is Refused || e is Stalker.Refused || job.bytes > 0L || job.state != State.RECORDING ||
                    System.currentTimeMillis() + 5_000L >= giveUp) throw e
                job.file?.delete() // empty; the next try makes its own
                job.file = null
                Thread.sleep(5_000)
            }
        }
    }

    /** Android's daily time for work in the background is over: what is recorded so far is kept. */
    fun timeUp() {
        for (job in jobs) if (job.state == State.RECORDING) {
            job.error = AppI18n.t("Stopped: Android's time limit for background work")
            job.stopAtMs = 0L
            job.thread?.interrupt()
        }
    }

    private fun ended(job: Job) {
        app?.let { ctx -> cancelAlarm(ctx, job) }
        save()
        runCatching { onEnded?.invoke(job) }
    }

    private fun store(ctx: Context) = SecretPrefs.open(ctx, PREFS)

    /** The list of unfinished recordings, for the next process. */
    private fun save() {
        val ctx = app ?: return
        synchronized(this) {
            val store = store(ctx)
            val key = if (store.isLocked(KEY_JOBS)) KEY_PENDING else KEY_JOBS
            if (store.isLocked(key)) return
            val arr = JSONArray()
            val mine = jobs.mapTo(HashSet()) { it.id }
            for (o in unreported) if (mine.add(o.optString("id"))) arr.put(o)
            for (j in jobs) if (j.active) arr.put(j.toJson())
            // What this process hasn't read yet stays.
            if (!restored) {
                val old = if (key == KEY_JOBS) saved(store, KEY_JOBS) + saved(store, KEY_PENDING) else saved(store, KEY_PENDING)
                for (o in old) if (mine.add(o.optString("id"))) arr.put(o)
            }
            val ed = store.edit().putString(key, arr.toString())
            if (key == KEY_JOBS) ed.remove(KEY_PENDING)
            ed.commit()
        }
    }

    private fun alarms(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun exactAlarms(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || runCatching { alarms(ctx)?.canScheduleExactAlarms() == true }.getOrDefault(false)

    private fun alarmIntent(ctx: Context, id: String): PendingIntent = PendingIntent.getBroadcast(ctx, 0,
        Intent(ctx, RecordingReceiver::class.java).setAction(RecordingReceiver.ACTION_DUE).setData(android.net.Uri.parse("cosmistream-recording:$id")),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Wakes the device a little before the start; right away for a recording that is already due (after a restart). */
    private fun setAlarm(ctx: Context, job: Job) =
        wake(ctx, job.id, maxOf(System.currentTimeMillis() + 3_000L, job.startAtMs - 30_000L))

    private fun wake(ctx: Context, id: String, at: Long) {
        val am = alarms(ctx) ?: return
        runCatching {
            if (exactAlarms(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(ctx, id))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(ctx, id))
        }.onFailure { android.util.Log.w("CosmiRecord", "No alarm: ${it.javaClass.simpleName}") }
    }

    private fun cancelAlarm(ctx: Context, job: Job) {
        runCatching { alarms(ctx)?.cancel(alarmIntent(ctx, job.id)) }
    }

    /** A finished recording goes to the shared Movies/CosmiStream folder (Android 10+), where gallery apps see it. */
    private fun publish(ctx: Context, job: Job) {
        publishing.incrementAndGet()
        publishingTitle = job.title
        try {
            moveToMovies(ctx, job)
        } finally {
            publishing.decrementAndGet()
        }
    }

    private fun moveToMovies(ctx: Context, job: Job) {
        val f = job.file ?: return
        if (job.state != State.DONE && job.state != State.CANCELLED) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !f.exists()) return
        val cr = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (f.name.endsWith(".mp4")) "video/mp4" else "video/mp2t")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CosmiStream")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching {
            cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        }.getOrNull() ?: return
        try {
            cr.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out, 256 * 1024) } } ?: throw IOException("no output")
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            f.delete()
            job.uri = uri.toString()
        } catch (e: Exception) {
            runCatching { cr.delete(uri, null, null) }
        }
    }

    fun fileName(title: String, startMs: Long): String {
        var safe = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), " ").replace(Regex("\\s+"), " ").trim()
        if (safe.length > 90) safe = safe.substring(0, 90).trim()
        val whenStr = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm").format(Instant.ofEpochMilli(startMs).atZone(ZoneId.systemDefault()))
        return (safe.ifEmpty { "Recording" }) + " " + whenStr
    }

    private fun partFile(job: Job): File {
        job.folder.mkdirs()
        return File(job.folder, fileName(job.title, maxOf(job.startAtMs, System.currentTimeMillis())) + ".part").also { job.file = it; save() }
    }

    private fun finish(job: Job) {
        val p = job.file ?: return
        if (!p.name.endsWith(".part")) return
        if (job.bytes == 0L) { p.delete(); job.file = null; return }
        val base = p.name.removeSuffix(".part")
        val ext = if (job.mp4) ".mp4" else ".ts"
        var out = File(p.parentFile, base + ext)
        var i = 2
        while (out.exists()) out = File(p.parentFile, "$base (${i++})$ext")
        if (p.renameTo(out)) job.file = out
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            for ((k, v) in headers) if (v.isNotBlank()) setRequestProperty(k, v)
            if (headers.keys.none { it.equals("User-Agent", true) }) setRequestProperty("User-Agent", "CosmiStream-Android")
        }

    private fun record(job: Job, url: String, headers: Map<String, String>) {
        var hls = ".m3u8" in url.lowercase(Locale.ROOT)
        if (!hls) {
            val c = open(url, headers)
            try {
                if (c.responseCode / 100 != 2) throw Refused("The stream answered HTTP ${c.responseCode}")
                val type = c.contentType.orEmpty().lowercase(Locale.ROOT)
                val input = c.inputStream
                val head = ByteArray(7)
                var n = 0
                while (n < 7) { val r = input.read(head, n, 7 - n); if (r < 0) break; n += r }
                if ("mpegurl" in type || String(head, 0, n, Charsets.ISO_8859_1).startsWith("#EXTM3U")) {
                    hls = true
                } else {
                    partFile(job).outputStream().use { out ->
                        out.write(head, 0, n); job.bytes += n
                        try {
                            copyUntilStop(job, input, out)
                        } catch (e: IOException) {
                            if (job.bytes == 0L) throw e // nothing yet: [recordWhenOnline] starts over
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
            if (!hls) {
                reconnect(job, url, headers)
                return
            }
        }
        recordHls(job, url, headers)
    }

    /** A live stream ends or breaks: appended to from a new connection until the stop time. */
    private fun reconnect(job: Job, url: String, headers: Map<String, String>) {
        var failures = 0
        var lastData = System.currentTimeMillis()
        while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
            Thread.sleep(minOf(15_000L, 2_000L * (failures + 1)))
            val before = job.bytes
            var why: Exception? = null
            try {
                // A portal's address is good once or for a short while: asked for again.
                val again = open(if (Stalker.isPlaceholder(job.url)) Stalker.resolve(job.url) else url, headers)
                try {
                    if (again.responseCode / 100 != 2) throw IOException("The stream answered HTTP ${again.responseCode}")
                    java.io.FileOutputStream(job.file!!, true).use { out -> copyUntilStop(job, again.inputStream, out) }
                } finally {
                    again.disconnect()
                }
            } catch (e: IOException) {
                why = e
            }
            val now = System.currentTimeMillis()
            if (job.bytes > before) {
                failures = 0
                lastData = now
            } else {
                failures++
                if (now - lastData >= SILENCE_MS) {
                    job.error = LogRedact.text(why?.message ?: "Nothing was received")
                    return
                }
            }
        }
    }

    private fun copyUntilStop(job: Job, input: InputStream, out: OutputStream) {
        val buf = ByteArray(64 * 1024)
        input.use {
            while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
                val n = it.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                job.bytes += n
            }
        }
    }

    private fun bytes(url: String, headers: Map<String, String>): ByteArray {
        val c = open(url, headers)
        try {
            if (c.responseCode / 100 != 2) throw Refused("HTTP ${c.responseCode}")
            return c.inputStream.use { readCapped(it, MAX_PLAYLIST_BYTES) }
        } finally {
            c.disconnect()
        }
    }

    /** An address that says it is a playlist may serve an endless stream: never read without a limit. */
    fun readCapped(input: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) throw Refused("HTTP 200") // not a playlist
            out.write(buf, 0, n)
        }
    }

    /** Sequence numbers started over (the provider restarted), as opposed to a slightly older copy of the list. */
    fun sequenceReset(newest: Long, seenUpTo: Long, listed: Int): Boolean = newest < seenUpTo - maxOf(listed, 10)

    data class Segment(val seq: Long, val url: String, val keyUrl: String?, val iv: ByteArray?, val mapUrl: String?)

    fun bestVariant(base: String, playlist: String): String? {
        var best: String? = null
        var bestBw = -1L
        var separate = false
        val lines = playlist.lines()
        // Audio groups whose sound comes only from playlists of its own (a group entry without URI is in the video).
        val audio = lines.filter { it.startsWith("#EXT-X-MEDIA:") && "TYPE=AUDIO" in it }
            .groupBy { Regex("GROUP-ID=\"([^\"]*)\"").find(it)?.groupValues?.get(1) }
        val apart = audio.filterValues { g -> g.all { "URI=\"" in it } }.keys
        for (i in lines.indices) {
            if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue
            val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val u = lines.drop(i + 1).map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
            val group = Regex("[:,]AUDIO=\"([^\"]*)\"").find(lines[i])?.groupValues?.get(1)
            if (group != null && group in apart) { separate = true; continue }
            if (bw > bestBw) { bestBw = bw; best = resolve(base, u) }
        }
        // Recording only the picture would look like success and play silent.
        if (best == null && separate) throw IllegalStateException("This stream is a live / adaptive playlist and can't be saved as a file")
        return best
    }

    fun segments(base: String, playlist: String): List<Segment> {
        val out = ArrayList<Segment>()
        var seq = 0L
        var keyUrl: String? = null
        var iv: ByteArray? = null
        var map: String? = null
        val uriRe = Regex("URI=\"([^\"]+)\"")
        for (raw in playlist.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = line.substring(22).trim().toLongOrNull() ?: seq
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([A-Z0-9-]+)").find(line)?.groupValues?.get(1) ?: "NONE"
                    when (method) {
                        "NONE" -> { keyUrl = null; iv = null }
                        "AES-128" -> {
                            keyUrl = uriRe.find(line)?.groupValues?.get(1)?.let { resolve(base, it) }
                            iv = Regex("IV=0[xX]([0-9a-fA-F]+)").find(line)?.groupValues?.get(1)?.let { hex(it) }
                        }
                        else -> throw IllegalStateException("This channel's stream is DRM-protected ($method) and can't be recorded")
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> map = uriRe.find(line)?.groupValues?.get(1)?.let { resolve(base, it) }
                line.isNotEmpty() && !line.startsWith("#") -> out += Segment(seq++, resolve(base, line), keyUrl, iv, map)
            }
        }
        return out
    }

    private fun recordHls(job: Job, url: String, headers: Map<String, String>) {
        var master = url
        var first = String(bytes(master, headers), Charsets.UTF_8)
        val variant = bestVariant(master, first)
        var media = variant ?: master
        val seen = HashSet<Long>()
        var seenUpTo = -1L
        val keys = HashMap<String, ByteArray>()
        var writtenMap: String? = null
        var failures = 0
        var lastData = System.currentTimeMillis()
        val buf = ByteArray(64 * 1024) // one buffer for every segment: no per-segment allocations (GC on low-RAM boxes)
        partFile(job).outputStream().buffered(256 * 1024).use { out ->
            var playlist: String? = if (variant == null) first else null
            while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
                val before = job.bytes
                try {
                    val pl = playlist ?: String(bytes(media, headers), Charsets.UTF_8)
                    val list = segments(media, pl)
                    if (list.isNotEmpty() && sequenceReset(list.last().seq, seenUpTo, list.size)) {
                        seen.clear()
                        keys.clear()
                        seenUpTo = -1L
                    }
                    for (s in list) {
                        if (job.state != State.RECORDING || System.currentTimeMillis() >= job.stopAtMs) break
                        if (!seen.add(s.seq)) continue
                        seenUpTo = maxOf(seenUpTo, s.seq)
                        if (s.mapUrl != null && s.mapUrl != writtenMap) {
                            val init = bytes(s.mapUrl, headers)
                            out.write(init); job.bytes += init.size
                            writtenMap = s.mapUrl
                            if (!job.mp4) { job.mp4 = true; save() }
                        }
                        val key = s.keyUrl?.let { k -> keys.getOrPut(k) { bytes(k, headers) } }
                        streamSegment(job, s.url, headers, key, s.iv ?: seqIv(s.seq), out, buf)
                    }
                    failures = 0
                    if ("#EXT-X-ENDLIST" in pl) return
                    val target = Regex("#EXT-X-TARGETDURATION:(\\d+)").find(pl)?.groupValues?.get(1)?.toIntOrNull() ?: 6
                    Thread.sleep(maxOf(1000L, target * 500L))
                } catch (e: IOException) {
                    failures++
                    // Nothing at all yet: fail soon. Otherwise an outage is waited out.
                    if (job.bytes == 0L && failures >= 8) throw e
                    if (job.bytes > before) lastData = System.currentTimeMillis()
                    else if (job.bytes > 0L && System.currentTimeMillis() - lastData >= SILENCE_MS) throw e
                    Thread.sleep(minOf(15_000L, 2_000L * failures))
                    // The addresses may have expired (portals, tokens): ask for them again now and then.
                    if (failures % 4 == 0) runCatching {
                        master = if (Stalker.isPlaceholder(job.url)) Stalker.resolve(job.url) else url
                        first = String(bytes(master, headers), Charsets.UTF_8)
                        media = bestVariant(master, first) ?: master
                    }
                }
                if (job.bytes > before) lastData = System.currentTimeMillis()
                playlist = null
            }
        }
    }

    /** Copies one segment to [out] through [buf], decrypting AES-128 on the fly; never holds the whole segment. */
    private fun streamSegment(job: Job, url: String, headers: Map<String, String>, key: ByteArray?, iv: ByteArray,
                              out: OutputStream, buf: ByteArray) {
        val c = open(url, headers)
        try {
            if (c.responseCode / 100 != 2) throw Refused("HTTP ${c.responseCode}")
            var input: InputStream = c.inputStream
            if (key != null) {
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                input = javax.crypto.CipherInputStream(input, cipher)
            }
            input.use {
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    out.write(buf, 0, n)
                    job.bytes += n
                }
            }
        } finally {
            c.disconnect()
        }
    }

    fun decrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray = try {
        Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(data)
        }
    } catch (e: java.security.GeneralSecurityException) {
        throw IOException("A segment couldn't be decrypted")
    }

    private fun seqIv(seq: Long): ByteArray {
        val iv = ByteArray(16)
        var v = seq
        for (i in 15 downTo 8) { iv[i] = v.toByte(); v = v ushr 8 }
        return iv
    }

    private fun hex(h0: String): ByteArray {
        val h = if (h0.length % 2 == 1) "0$h0" else h0
        val raw = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val out = ByteArray(16)
        System.arraycopy(raw, maxOf(0, raw.size - 16), out, maxOf(0, 16 - raw.size), minOf(16, raw.size))
        return out
    }

    fun resolve(base: String, ref: String): String = runCatching { URI(base).resolve(ref.replace(" ", "%20")).toString() }.getOrDefault(ref)
}
