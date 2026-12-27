package app.cosmistream.android

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build

/** Conservative runtime profile for the very uneven Android-TV / TV-box ecosystem. */
internal object DeviceProfile {
    fun isTv(context: Context): Boolean = BuildConfig.TV_BUILD ||
        (context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    fun totalRamBytes(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
        return runCatching { ActivityManager.MemoryInfo().also(am::getMemoryInfo).totalMem }.getOrDefault(0L)
    }

    fun lowRam(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val total = totalRamBytes(context)
        return am?.isLowRamDevice == true || (total in 1L..(2L shl 30))
    }

    /** Cheap/older TV SoCs need conservative buffering/rendering even when firmware doesn't mark them low-RAM. */
    fun constrainedTv(context: Context): Boolean {
        if (!isTv(context)) return false
        if (lowRam(context)) return true
        val id = listOf(Build.HARDWARE, Build.BOARD, Build.DEVICE, Build.MODEL)
            .joinToString(" ").lowercase()
        return listOf("sun50iw9", "sun50iw12", "h313", "h616", "h618", "s905w", "s905x", "rk322", "rk3318")
            .any(id::contains)
    }
}
