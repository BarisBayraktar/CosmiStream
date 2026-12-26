package app.cosmistream.android

import java.util.concurrent.ThreadFactory

/**
 * Threads for background work (source searches, plugins, parsing, images) at Android's background priority, so the
 * UI thread gets the CPU first: on a 4-core TV box (Cortex-A53) the searches were taking it from the remote's focus
 * moves. Daemon threads, named for logs and profiles.
 */
object BgThreads {
    @JvmStatic
    fun factory(name: String): ThreadFactory = ThreadFactory { r ->
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            r.run()
        }, name).apply { isDaemon = true }
    }
}
