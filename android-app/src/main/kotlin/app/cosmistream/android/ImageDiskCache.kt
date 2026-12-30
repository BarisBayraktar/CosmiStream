package app.cosmistream.android

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Downloaded posters and backdrops on disk (the app's cache folder, which Android may empty and which isn't backed up).
 * Without it, everything the small in-memory cache of a TV box had dropped was downloaded again: on each start and
 * whenever a row was scrolled back to.
 *
 * Files are named by a hash of the address (addresses can carry tokens) and thrown away oldest first. Never fails:
 * a full or read-only disk just means no cache. Used from the image threads.
 */
internal class ImageDiskCache(
    private val dir: File,
    private val maxBytes: Long,
    private val minFree: Long = 200L * 1024 * 1024,
    private val now: () -> Long = System::currentTimeMillis
) {
    private var size = -1L // unknown until the first write

    private fun file(url: String): File {
        val d = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        val sb = StringBuilder(40)
        for (i in 0 until 20) { val b = d[i].toInt() and 0xff; sb.append(HEX[b shr 4]).append(HEX[b and 15]) }
        return File(dir, sb.toString())
    }

    fun get(url: String): ByteArray? {
        val f = file(url)
        val age = now() - f.lastModified() // a missing file's time is 0: far too old
        if (age > MAX_AGE_MS || age < -DAY_MS) return null
        return try { f.readBytes().takeIf { it.isNotEmpty() } } catch (e: IOException) { null }
    }

    fun remove(url: String) { file(url).delete() }

    fun put(url: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > maxBytes / 8) return
        val f = file(url)
        val tmp = File(dir, f.name + "." + Thread.currentThread().id + TMP)
        try {
            if (!dir.isDirectory && !dir.mkdirs()) return
            if (dir.usableSpace < minFree) return
            tmp.writeBytes(bytes)
            // Renamed when complete, so a cut-off write never looks like an image.
            if (!tmp.renameTo(f)) { tmp.delete(); return }
        } catch (e: IOException) {
            tmp.delete()
            return
        }
        synchronized(this) {
            if (size >= 0) size += bytes.size
            if (size < 0 || size > maxBytes) trim()
        }
    }

    /** Down to three quarters, so it doesn't run again for every new image. */
    private fun trim() {
        val files = dir.listFiles().orEmpty().map { Triple(it, it.lastModified(), it.length()) }.sortedBy { it.second }
        size = files.sumOf { it.third }
        val old = now() - MAX_AGE_MS
        val target = if (size > maxBytes) maxBytes * 3 / 4 else maxBytes
        for ((f, time, len) in files) {
            val stale = time < if (f.name.endsWith(TMP)) now() - DAY_MS else old
            if (!stale && size <= target) continue
            if (f.delete()) size -= len
        }
    }

    private companion object {
        const val HEX = "0123456789abcdef"
        const val TMP = ".tmp"
        const val DAY_MS = 86_400_000L
        /** Artwork at one address hardly ever changes; a new poster shows after at most two weeks. */
        const val MAX_AGE_MS = 14 * DAY_MS
    }
}

/**
 * Order of waiting image loads: the newest screenful first, in its own order. Strictly first come first served, the
 * cards on screen after a fast scroll waited for all the ones scrolled past. [boost] puts chosen ones (the focused
 * row) ahead of everything.
 */
internal class NewestBatchFirst(private val now: () -> Long) {
    /** A request's place in line; it keeps it from one stage (disk, network, decode) to the next. */
    class Ticket(var batch: Int, val seq: Int) { var run: () -> Unit = {} }

    private val queue = java.util.PriorityQueue<Ticket>(16) { a, b -> if (a.batch != b.batch) b.batch.compareTo(a.batch) else a.seq.compareTo(b.seq) }
    private var batch = 0
    private var seq = 0
    private var boosts = 0
    private var last = Long.MIN_VALUE / 2

    /** Requests less than [GAP_MS] after the previous one belong to the same screenful. */
    @Synchronized fun add(run: () -> Unit): Ticket {
        val t = now()
        if (t - last > GAP_MS) batch++
        last = t
        return Ticket(batch, seq++).also { it.run = run; queue += it }
    }

    /** Queues [run] in the place [like] had (in this queue or another). */
    @Synchronized fun add(like: Ticket, run: () -> Unit): Ticket =
        Ticket(like.batch, like.seq).also { it.run = run; queue += it }

    /** Takes a waiting request out; false when it already ran or runs. */
    @Synchronized fun remove(ticket: Ticket): Boolean = queue.remove(ticket)

    /** Ahead of all others, keeping their order among themselves. */
    @Synchronized fun boost(tickets: List<Ticket>) {
        if (tickets.isEmpty()) return
        val top = BOOSTED + ++boosts
        // Only those waiting here: changing a ticket that waits in another queue would upset that one's order.
        for (t in tickets) if (queue.remove(t)) {
            t.batch = top
            queue += t
        }
    }

    fun runNext() { synchronized(this) { queue.poll() }?.run?.invoke() }

    companion object {
        const val GAP_MS = 120L
        private const val BOOSTED = Int.MAX_VALUE / 2
    }
}
