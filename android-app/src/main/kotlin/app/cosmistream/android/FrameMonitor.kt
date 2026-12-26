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
 * 10 s with slow frames, one "CosmiFrames" line with the screen, the number of frames and of slow ones (over 32 ms,
 * two refreshes), the worst, and where the slow frames' time went (input, animation, layout, draw, sync, GPU
 * commands, GPU). Android 7+ (FrameMetrics); the listener runs on its own thread and only sums numbers.
 */
object FrameMonitor {
    private const val TAG = "CosmiFrames"
    private const val SLOW_MS = 32.0
    private const val REPORT_MS = 10_000L

    fun attach(activity: Activity, screen: () -> String) {
        if (Build.VERSION.SDK_INT < 24) return
        val thread = HandlerThread("frame-monitor").apply { start() }
        val handler = Handler(thread.looper)
        val s = Stats()
        val listener = Window.OnFrameMetricsAvailableListener { _, m, dropped ->
            fun ms(id: Int) = m.getMetric(id) / 1_000_000.0
            val total = ms(FrameMetrics.TOTAL_DURATION)
            s.frames++
            s.dropped += dropped
            if (total > SLOW_MS) {
                s.slow++
                if (total > s.worst) s.worst = total
                s.input += ms(FrameMetrics.INPUT_HANDLING_DURATION)
                s.anim += ms(FrameMetrics.ANIMATION_DURATION)
                s.layout += ms(FrameMetrics.LAYOUT_MEASURE_DURATION)
                s.draw += ms(FrameMetrics.DRAW_DURATION)
                s.sync += ms(FrameMetrics.SYNC_DURATION)
                s.cmd += ms(FrameMetrics.COMMAND_ISSUE_DURATION) + ms(FrameMetrics.SWAP_BUFFERS_DURATION)
                if (Build.VERSION.SDK_INT >= 31) s.gpu += ms(FrameMetrics.GPU_DURATION)
                s.delay += ms(FrameMetrics.UNKNOWN_DELAY_DURATION)
            }
            val now = System.currentTimeMillis()
            if (now - s.since >= REPORT_MS) {
                if (s.slow > 0) {
                    val n = s.slow.toDouble()
                    fun avg(v: Double) = String.format(java.util.Locale.ROOT, "%.1f", v / n)
                    val name = runCatching(screen).getOrDefault("?")
                    Log.i(TAG, "screen=$name frames=${s.frames} slow=${s.slow} worst=${s.worst.toInt()}ms dropped=${s.dropped} " +
                        "avg-slow: delay=${avg(s.delay)} input=${avg(s.input)} anim=${avg(s.anim)} layout=${avg(s.layout)} " +
                        "draw=${avg(s.draw)} sync=${avg(s.sync)} cmd=${avg(s.cmd)} gpu=${avg(s.gpu)}")
                }
                s.reset(now)
            }
        }
        runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, handler) }
    }

    private class Stats {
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
        var gpu = 0.0

        fun reset(now: Long) {
            since = now; frames = 0; slow = 0; dropped = 0; worst = 0.0
            delay = 0.0; input = 0.0; anim = 0.0; layout = 0.0; draw = 0.0; sync = 0.0; cmd = 0.0; gpu = 0.0
        }
    }
}
