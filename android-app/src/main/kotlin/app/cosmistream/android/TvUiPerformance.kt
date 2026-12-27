package app.cosmistream.android

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Chooses how much visual work the 10-foot UI should do.
 *
 * Android does not expose a safe public API for rendering only an Activity's Views at 1080p while keeping
 * SurfaceView video at the display's native 4K resolution. Changing the display/window mode would also affect
 * playback. Instead the smooth profile cuts the expensive UI work: RGB_565/800 px artwork, flattened hero
 * scrims, settled-focus hero updates and no timed hero cross-fades/rotation.
 */
internal object TvUiPerformance {
    const val PREF_PROFILE = "tv_render_profile"
    const val AUTO = "auto"
    const val SMOOTH = "smooth"
    const val QUALITY = "quality"

    fun useSmoothProfile(ctx: Context, pref: String?): Boolean = when (pref) {
        SMOOTH -> true
        QUALITY -> false
        else -> weakDevice(ctx)
    }

    fun label(ctx: Context, pref: String?): String = when (pref) {
        SMOOTH -> "Smooth"
        QUALITY -> "Quality"
        else -> if (weakDevice(ctx)) "Auto (Smooth)" else "Auto (Quality)"
    }

    /**
     * Auto's choice: a known weak SoC ([weakGpuClass]), or a box that is weak whatever its chip is called: a 32-bit
     * userland (most cheap boxes, the H618 ones included), Android's low-RAM flag, or under 3 GB of memory. Before
     * these profiles every TV ran the Smooth path, so only devices that clearly have room get Quality.
     */
    fun weakDevice(ctx: Context): Boolean {
        if (weakGpuClass()) return true
        if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) return true
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return true
        if (am.isLowRamDevice) return true
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return mem.totalMem in 1 until 3L * 1024 * 1024 * 1024
    }

    /**
     * Conservative known-weak TV GPU/SoC families. Keep this narrow: an unknown TV stays on Quality in Auto and
     * can be switched to Smooth manually. H618/H616 and Amlogic S905X4/Y4 use Mali-G31-class graphics; RK3328 and
     * older Allwinner TV parts are included because their UI fill-rate is no better even though the GPU name differs.
     */
    fun weakGpuClass(): Boolean {
        val parts = ArrayList<String>(7)
        parts += Build.HARDWARE.orEmpty()
        parts += Build.BOARD.orEmpty()
        parts += Build.DEVICE.orEmpty()
        parts += Build.MODEL.orEmpty()
        parts += Build.PRODUCT.orEmpty()
        if (Build.VERSION.SDK_INT >= 31) {
            parts += Build.SOC_MODEL.orEmpty()
            parts += Build.SOC_MANUFACTURER.orEmpty()
        }
        val id = parts.joinToString(" ").lowercase()
        return listOf(
            "h618", "h616", "h313", "h6 ", "sun50iw9", "sun50iw6",
            "s905x4", "s905y4", "s805x2", "rk3328"
        ).any { it in id }
    }

    fun diagnostic(ctx: Context, pref: String?): String {
        val selected = pref ?: AUTO
        val effective = if (useSmoothProfile(ctx, selected)) SMOOTH else QUALITY
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.orEmpty() else ""
        return "TV UI profile=$effective selected=$selected weakSoc=${weakGpuClass()} weak=${weakDevice(ctx)} " +
            "64bit=${Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()} " +
            "soc=${soc.ifBlank { "?" }} hw=${Build.HARDWARE} model=${Build.MODEL}"
    }
}
