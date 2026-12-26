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

    /** The report of the last crash, removed from the device once read; null when the app didn't crash. */
    fun takeReport(context: Context): String? {
        val f = File(context.filesDir, FILE)
        if (!f.isFile) return null
        val text = runCatching { f.readText() }.getOrNull()
        f.delete()
        return text?.takeIf { it.isNotBlank() }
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
            append(trace)
        }
    }
}
