package app.cosmistream.android

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display

/**
 * HDR output. mpv (vo=gpu, OpenGL ES) renders into an 8-bit SDR surface on Android, so an HDR10 / HLG stream played
 * through it is tone-mapped and the TV never switches into HDR mode. Real HDR needs MediaCodec decoding straight to
 * the SurfaceView, which is what the Media3 ExoPlayer engine ([ExoBackend]) does. [passthrough] decides when HDR
 * streams go there: the screen can show HDR and Settings → Video & HDR Pipeline is PASSTHROUGH, or AUTO in
 * CosmiStream TV (on phones AUTO keeps mpv, with its shaders, chapters and subtitle rendering).
 */
internal object Hdr {
    private val HDR_NAME = Regex(
        """(?<![a-z0-9])(hdr|hdr10|hdr10\+|hdr10[ ._-]?plus|hlg|dv|dovi|dolby[ ._-]?vision|pq10|bt\.?2020)(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    /** A release / stream name that says it is HDR (HDR, HDR10, HLG, DV, BT2020…). */
    fun isHdrName(text: String?): Boolean = text != null && HDR_NAME.containsMatchIn(text)

    /**
     * A YouTube / DASH codec string for an HDR format: VP9 profile 2 ("vp09.02…", YouTube's HDR VP9) or 10-bit AV1
     * ("av01.0.12M.10…": YouTube only serves 10-bit AV1 for HDR videos).
     */
    fun isHdrCodec(codec: String?): Boolean {
        val c = codec.orEmpty().lowercase()
        if (c.startsWith("vp09.02") || c.startsWith("vp9.2")) return true
        if (c.startsWith("av01.")) return c.split('.').getOrNull(3) == "10"
        return false
    }

    /** The screen this app is on can show HDR10, HLG or Dolby Vision. */
    fun displaySupportsHdr(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return runCatching {
            val d = (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && d.isHdr) return@runCatching true
            @Suppress("DEPRECATION")
            d.hdrCapabilities?.supportedHdrTypes?.isNotEmpty() == true
        }.getOrDefault(false)
    }

    /** HDR streams should play through ExoPlayer for native HDR output (not tone-mapped to SDR by mpv). */
    fun passthrough(ctx: Context): Boolean {
        val policy = ctx.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)
            .getString("hdr_policy", "AUTO") ?: "AUTO"
        val wanted = policy.equals("PASSTHROUGH", true) || (BuildConfig.TV_BUILD && policy.equals("AUTO", true))
        return wanted && displaySupportsHdr(ctx)
    }
}
