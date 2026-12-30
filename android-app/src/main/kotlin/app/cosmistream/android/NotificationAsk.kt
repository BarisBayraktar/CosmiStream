package app.cosmistream.android

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat

/**
 * Asks for the Android 13+ notification permission when a feature that shows one is first used (downloads, recording,
 * casting through this device), once per feature. Everything works without it: only the notification stays hidden.
 */
internal object NotificationAsk {
    private const val REQUEST = 4722

    /** True when a permission prompt is being shown now. */
    fun once(ctx: Context, prefKey: String): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val activity = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
            ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        val prefs = activity.getSharedPreferences("cosmistream_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean(prefKey, false)) return false
        prefs.edit().putBoolean(prefKey, true).apply()
        return runCatching {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST)
        }.isSuccess
    }
}
