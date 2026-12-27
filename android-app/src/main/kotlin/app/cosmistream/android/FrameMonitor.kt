package app.cosmistream.android

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window

/**
 * Frame timing for the App log (Settings → About → App log), so jank on a TV box can be seen without adb: every
 * 10 s with slow frames, one "CosmiFrames" line with the screen, its refresh rate, the number of frames and of slow
 * ones (longer than two refreshes at the screen's actual rate: 33 ms at 60 Hz, 40 ms at 50 Hz), the worst, and where the slow frames' time went (input, animation, layout, draw, sync, GPU
 * commands, GPU). Android 7+ (FrameMetrics); the listener runs on its own thread and only sums numbers.
 */
object FrameMonitor {
    private const val TAG = "CosmiFrames"
    /** Two refreshes at 60 Hz, until the screen's own rate is known. */
    private const val DEFAULT_HZ = 60f
    private const val REPORT_MS = 10_000L

    fun attach(activity: Activity, screen: () -> String) {
        if (Build.VERSION.SDK_INT < 24) return
        val thread = HandlerThread("frame-monitor").apply { start() }
        val handler = Handler(thread.looper)
        val s = Stats()
        // The screen's refresh rate, read on the UI thread at each report: a 50 Hz TV, or 24 Hz while the
        // panel follows a film's frame rate, has a longer frame budget than 60 Hz.
        fun readHz() {
            activity.runOnUiThread {
                val rate = runCatching {
                    @Suppress("DEPRECATION")
                    (if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay)?.refreshRate
                }.getOrNull()
                if (rate != null && rate in 10f..500f) s.hz = rate
            }
        }
        readHz()
        val listener = Window.OnFrameMetricsAvailableListener { _, m, dropped ->
            fun ms(id: Int) = m.getMetric(id) / 1_000_000.0
            // Some box drivers (Allwinner H618's Mali) report nonsense GPU times (~292 years), and TOTAL_DURATION
            // includes them: the frame's time is summed from its parts, with the GPU's only when plausible.
            val gpuMs = if (Build.VERSION.SDK_INT >= 31) ms(FrameMetrics.GPU_DURATION).takeIf { it in 0.0..1000.0 } ?: 0.0 else 0.0
            val cmdMs = ms(FrameMetrics.COMMAND_ISSUE_DURATION)
            val swapMs = ms(FrameMetrics.SWAP_BUFFERS_DURATION)
            val cpu = ms(FrameMetrics.UNKNOWN_DELAY_DURATION) + ms(FrameMetrics.INPUT_HANDLING_DURATION) +
                ms(FrameMetrics.ANIMATION_DURATION) + ms(FrameMetrics.LAYOUT_MEASURE_DURATION) + ms(FrameMetrics.DRAW_DURATION) +
                ms(FrameMetrics.SYNC_DURATION) + cmdMs + swapMs
            val total = maxOf(cpu, ms(FrameMetrics.TOTAL_DURATION).takeIf { it < 10_000.0 } ?: 0.0)
            s.frames++
            s.dropped += dropped
            if (total > 2000.0 / s.hz) {
                s.slow++
                if (total > s.worst) s.worst = total
                s.input += ms(FrameMetrics.INPUT_HANDLING_DURATION)
                s.anim += ms(FrameMetrics.ANIMATION_DURATION)
                s.layout += ms(FrameMetrics.LAYOUT_MEASURE_DURATION)
                s.draw += ms(FrameMetrics.DRAW_DURATION)
                s.sync += ms(FrameMetrics.SYNC_DURATION)
                s.cmd += cmdMs
                s.swap += swapMs
                s.gpu += gpuMs
                s.delay += ms(FrameMetrics.UNKNOWN_DELAY_DURATION)
            }
            val now = System.currentTimeMillis()
            if (now - s.since >= REPORT_MS) {
                if (s.slow > 0) {
                    val n = s.slow.toDouble()
                    fun avg(v: Double) = String.format(java.util.Locale.ROOT, "%.1f", v / n)
                    val name = runCatching(screen).getOrDefault("?")
                    Log.i(TAG, "screen=$name hz=${s.hz.toInt()} frames=${s.frames} slow=${s.slow} worst=${s.worst.toInt()}ms dropped=${s.dropped} " +
                        "avg-slow: delay=${avg(s.delay)} input=${avg(s.input)} anim=${avg(s.anim)} layout=${avg(s.layout)} " +
                        "draw=${avg(s.draw)} sync=${avg(s.sync)} cmd=${avg(s.cmd)} swap=${avg(s.swap)} gpu=${avg(s.gpu)}")
                }
                s.reset(now)
                readHz()
            }
        }
        runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, handler) }
    }

    private class Stats {
        @Volatile var hz = DEFAULT_HZ
        var since = System.currentTimeMillis()
        var frames = 0
        var slow = 0
        var dropped = 0
        var worst = 0.0
        var delay = 0.0
        var input = 0.0
        var anim = 0.0
        var layout = 0.0
        var draw = 0.0
        var sync = 0.0
        var cmd = 0.0
        var swap = 0.0
        var gpu = 0.0

        fun reset(now: Long) {
            since = now; frames = 0; slow = 0; dropped = 0; worst = 0.0
            delay = 0.0; input = 0.0; anim = 0.0; layout = 0.0; draw = 0.0; sync = 0.0; cmd = 0.0; swap = 0.0; gpu = 0.0
        }
    }
}
