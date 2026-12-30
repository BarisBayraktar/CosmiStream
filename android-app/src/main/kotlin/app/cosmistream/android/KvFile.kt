package app.cosmistream.android

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A small key/value file of its own for cached lookups that arrive one by one (poster ids per title). SharedPreferences
 * rewrote the whole growing file for every one of them, and the activity waited for those writes when it stopped.
 * Here changes are collected and written together a few seconds later, off the main thread; losing the last ones when
 * the process is killed only means they are looked up again.
 *
 * One "key<TAB>value" line each; keys have no tabs, neither has line breaks. [seed] gives the entries to start with when
 * there is no file yet (moving them from where they were kept before), and [seeded] is told once they are safely written.
 */
internal class KvFile(
    private val file: File,
    private val seed: () -> Map<String, String> = { emptyMap() },
    private val seeded: () -> Unit = {},
    private val delayMs: Long = 4_000L
) {
    private val map = HashMap<String, String>()
    private var loaded = false
    private val pending = AtomicBoolean()

    @Synchronized private fun load() {
        if (loaded) return
        loaded = true
        if (file.isFile) {
            runCatching {
                file.useLines { lines ->
                    for (line in lines) {
                        val tab = line.indexOf('\t')
                        if (tab > 0) map[line.substring(0, tab)] = line.substring(tab + 1)
                    }
                }
            }
            return
        }
        val old = runCatching { seed() }.getOrDefault(emptyMap())
        if (old.isEmpty()) return
        map.putAll(old)
        if (write()) runCatching { seeded() }
    }

    @Synchronized fun get(key: String): String? {
        load()
        return map[key]
    }

    fun put(key: String, value: String) {
        synchronized(this) {
            load()
            val clean = value.replace('\n', ' ').replace('\r', ' ')
            if (map.put(key, clean) == clean) return
        }
        if (pending.compareAndSet(false, true)) writer.schedule({ flush() }, delayMs, TimeUnit.MILLISECONDS)
    }

    /** Writes what is waiting now. */
    fun flush() {
        if (pending.compareAndSet(true, false)) synchronized(this) { write() }
    }

    private fun write(): Boolean = runCatching {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.bufferedWriter().use { out -> for ((k, v) in map) { out.write(k); out.write("\t"); out.write(v); out.write("\n") } }
        tmp.renameTo(file)
    }.getOrDefault(false)

    private companion object {
        val writer by lazy { Executors.newSingleThreadScheduledExecutor(BgThreads.factory("cosmistream-kv")) }
    }
}
