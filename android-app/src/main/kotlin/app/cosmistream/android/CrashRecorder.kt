package app.cosmistream.android

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the last crash on the device so it can be shown on the next start (Android TV boxes rarely have adb at
 * hand): the uncaught exception's stack trace with the thread, app version and the device's memory. Nothing is
 * sent anywhere; the user can copy the report from the dialog.
 */
object CrashRecorder {
    private const val FILE = "last-crash.txt"
    private const val MAX_CHARS = 48_000

    /** Installs the recorder in front of the existing handler (which still runs, so Android's crash flow is kept). */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Recorder) return
        Thread.setDefaultUncaughtExceptionHandler(Recorder(app, previous))
    }

    /**
     * The report of the last crash, removed from the device once read; null when the app didn't crash. A Java
     * crash is recorded by [install]'s handler. A death that never reaches Java (the low-memory killer, a native
     * crash in mpv / VLC / libtorrent / Python, an ANR) comes from Android's own exit record (Android 11+).
     */
    fun takeReport(context: Context): String? {
        val f = File(context.filesDir, FILE)
        val javaReport = if (f.isFile) runCatching { f.readText() }.getOrNull().also { f.delete() } else null
        val exit = lastAbnormalExit(context)
        return when {
            !javaReport.isNullOrBlank() -> LogRedact.text(javaReport) + "\n--- Last log lines ---\n" + appLog(300).takeLast(MAX_CHARS)
            exit != null -> exit
            else -> null
        }
    }

    /**
     * CosmiStream's own recent log lines (main, system and crash buffers). Android lets an app read its own UID's
     * entries without any permission, including those of a process that just died, so this shows what the app was
     * doing before it closed. Blocking (runs logcat); a few hundred ms.
     */
    fun appLog(maxLines: Int = 1500): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", "main,system,crash", "-t", maxLines.toString())
            .redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor()
        LogRedact.text(text).ifBlank { "(Android returned no log lines for CosmiStream.)" }
    }.getOrElse { "(Couldn't read the log: ${it.message})" }

    private const val PREFS = "crash_recorder"
    private const val SEEN_EXIT = "last_seen_exit"

    /** Android 11+: why the previous process ended, when that wasn't a normal exit (each exit is reported once). */
    private fun lastAbnormalExit(context: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val info = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 1) }.getOrNull()
            ?.firstOrNull() ?: return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (info.timestamp <= prefs.getLong(SEEN_EXIT, 0L)) return null
        prefs.edit().putLong(SEEN_EXIT, info.timestamp).apply()
        val reason = when (info.reason) {
            android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "killed by Android for low memory"
            android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
            android.app.ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
            android.app.ApplicationExitInfo.REASON_CRASH -> "Java crash"
            android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "killed for excessive resource use"
            android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
            android.app.ApplicationExitInfo.REASON_SIGNALED -> "killed by signal ${info.status}"
            else -> return null // normal exits: closed by the user, by Android in the background, updated, ...
        }
        val trace = runCatching {
            info.traceInputStream?.bufferedReader()?.use { r ->
                val sb = StringBuilder()
                var line = r.readLine()
                while (line != null && sb.length < MAX_CHARS) { sb.appendLine(line); line = r.readLine() }
                sb.toString()
            }
        }.getOrNull()
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        fun mb(kb: Long) = "${kb / 1024} MB"
        return buildString {
            appendLine("CosmiStream ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR}) closed: $reason")
            appendLine("Time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(info.timestamp)))
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
            appendLine("CPU ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("App memory when it closed: ${mb(info.pss)} PSS, ${mb(info.rss)} RSS")
            appendLine("Device RAM: ${mi.totalMem / (1024 * 1024)} MB total")
            appendLine("Android's note: ${LogRedact.text(info.description).ifEmpty { "-" }}  (importance ${info.importance}, status ${info.status})")
            if (!trace.isNullOrBlank()) {
                appendLine()
                append(LogRedact.text(trace))
            }
            appendLine()
            appendLine("--- Last log lines ---")
            append(appLog(300).takeLast(MAX_CHARS))
        }
    }

    private class Recorder(
        private val app: Context,
        private val previous: Thread.UncaughtExceptionHandler?
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching { File(app.filesDir, FILE).writeText(report(app, t, e)) }
            if (previous != null) previous.uncaughtException(t, e) else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private fun report(app: Context, t: Thread, e: Throwable): String {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val trace = sw.toString().let { if (it.length > MAX_CHARS) it.take(MAX_CHARS) + "\n…" else it }
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val rt = Runtime.getRuntime()
        fun mb(b: Long) = "${b / (1024 * 1024)} MB"
        return buildString {
            appendLine("CosmiStream ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR}) crashed")
            appendLine("Time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()))
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
            appendLine("CPU ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("RAM: ${mb(mi.totalMem)} total, ${mb(mi.availMem)} free" + if (mi.lowMemory) " (low)" else "")
            appendLine("App heap: ${mb(rt.totalMemory() - rt.freeMemory())} used of ${mb(rt.maxMemory())}; " +
                "memory class ${am?.memoryClass ?: "?"} MB, large ${am?.largeMemoryClass ?: "?"} MB" +
                if (am?.isLowRamDevice == true) ", low-RAM device" else "")
            appendLine("Thread: ${t.name}")
            appendLine()
            append(LogRedact.text(trace))
        }
    }
}
