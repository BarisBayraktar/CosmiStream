package app.cosmistream.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.util.Log
import android.view.Display
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Letting the TV's own picture processor (Sony's Cognitive Processor XR / X1, and the like on other brands) work on
 * the video at its fullest:
 *
 *  - [nativePipeline]: every video goes through ExoPlayer, i.e. the TV's MediaCodec decoder straight to the video
 *    plane. That is the path the processor treats as video (XR upscaling, XR Contrast / Clear Image, HDR tone mapping
 *    with the stream's metadata). mpv's OpenGL output reaches it as already-rendered graphics.
 *  - [matchFrameRate]: the panel switches to the video's frame rate (23.976 / 24 / 25 / 50 / 59.94 Hz), so motion
 *    processing (XR Motion Clarity) gets every frame once, without 3:2 pulldown judder.
 */
internal object TvPicture {
    private const val TAG = "CosmiStreamTvPicture"
    const val PREF_NATIVE = "tv_native_video"
    const val PREF_MATCH_FPS = "tv_match_frame_rate"

    val isSony: Boolean get() = Build.MANUFACTURER.equals("Sony", ignoreCase = true)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)

    /** Default: on in CosmiStream TV on every TV (Sony XR, LG α, Samsung, Philips, TCL… processors); off on phones. */
    fun nativePipelineDefault(): Boolean = BuildConfig.TV_BUILD

    fun nativePipeline(ctx: Context): Boolean = prefs(ctx).getBoolean(PREF_NATIVE, nativePipelineDefault())

    /** Default: on in CosmiStream TV (a phone screen has no display modes worth switching). */
    fun matchFrameRate(ctx: Context): Boolean = prefs(ctx).getBoolean(PREF_MATCH_FPS, BuildConfig.TV_BUILD)

    private fun activityOf(ctx: Context): Activity? {
        var c: Context? = ctx
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun displayOf(a: Activity): Display? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) a.display else a.windowManager.defaultDisplay

    /**
     * The display mode (same resolution as now) whose refresh rate is the lowest whole multiple of [fps], or null
     * when there is none (then the mode stays as it is). Pure: tested on the JVM.
     */
    fun pickMode(currentW: Int, currentH: Int, modes: List<Triple<Int, Int, Float>>, fps: Float): Int? {
        if (fps < 10f || fps > 130f) return null
        var best: Int? = null
        var bestK = Int.MAX_VALUE
        var bestErr = Float.MAX_VALUE
        for ((i, m) in modes.withIndex()) {
            val (w, h, hz) = m
            if (w != currentW || h != currentH) continue
            val ratio = hz / fps
            val k = ratio.roundToInt()
            // Within 0.2 %, lowest multiple first, then the closest: 23.976 fps takes 23.976 Hz over 24 Hz when the
            // TV has both (24 Hz repeats a frame every 42 s), 24 Hz when that is all there is.
            val err = abs(ratio - k) / k
            if (k < 1 || err > 0.002f) continue
            if (k < bestK || (k == bestK && err < bestErr)) { best = i; bestK = k; bestErr = err }
        }
        return best
    }

    /** Switches the screen of [ctx]'s activity to [fps] when [matchFrameRate] is on. */
    fun applyFrameRate(ctx: Context, fps: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !matchFrameRate(ctx) || fps <= 0f) return
        val a = activityOf(ctx) ?: return
        runCatching {
            val d = displayOf(a) ?: return
            val cur = d.mode
            val modes = d.supportedModes.toList()
            val idx = pickMode(cur.physicalWidth, cur.physicalHeight,
                modes.map { Triple(it.physicalWidth, it.physicalHeight, it.refreshRate) }, fps) ?: return
            val target = modes[idx]
            val attrs = a.window.attributes
            if (target.modeId == cur.modeId && attrs.preferredDisplayModeId == target.modeId) return
            attrs.preferredDisplayModeId = target.modeId
            a.window.attributes = attrs
            Log.i(TAG, "Display ${cur.refreshRate} Hz -> ${target.refreshRate} Hz for $fps fps")
        }.onFailure { Log.w(TAG, "Frame rate switch failed: ${it.message}") }
    }

    /** Hands the display mode back to the system (player closed). */
    fun restoreFrameRate(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val a = activityOf(ctx) ?: return
        runCatching {
            val attrs = a.window.attributes
            if (attrs.preferredDisplayModeId != 0) {
                attrs.preferredDisplayModeId = 0
                a.window.attributes = attrs
            }
        }
    }
}
