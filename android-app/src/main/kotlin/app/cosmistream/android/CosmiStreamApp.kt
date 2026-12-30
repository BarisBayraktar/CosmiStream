package app.cosmistream.android

import android.app.Application
import androidx.work.Configuration

/**
 * Process application with lazy WorkManager configuration.
 *
 * WorkManager is only used by the optional release-notification fallback.  Its default AndroidX Startup
 * initializer used to bring the scheduler/database into every CosmiStream process start, including ordinary TV
 * browsing.  The manifest removes that initializer; WorkManager.getInstance(context) asks this provider for the
 * configuration and initializes it on first real use instead.
 */
class CosmiStreamApp : Application(), Configuration.Provider {
    override fun onCreate() {
        super.onCreate()
        // The isolated CloudStream plugin process runs this too: no keys, files or singletons there.
        if (app.cosmistream.android.cs.CsProcess.isIsolated()) return
        // Cheap (no IO): where the caches are.
        ImdbPosters.init(this)
        Franchises.dir = java.io.File(cacheDir, "franchises")
        // The Android Keystore can take a noticeable moment on TV boxes: opened while the activity is still being
        // created, instead of on the main thread when the first encrypted setting is read.
        Thread({
            runCatching { SecretPrefs.open(this, SplitPrefs.SECRET_FILE) }
            runCatching { SecretPrefs.open(this, "cosmistream_jellyfin") }
        }, "cosmistream-secrets").start()
        // Also before the activity asks: the translation tables and the poster lookups. Not behind the Keystore.
        Thread({
            runCatching {
                val prefs = getSharedPreferences(SplitPrefs.MAIN_FILE, MODE_PRIVATE)
                AppI18n.preload(this, prefs.getString(AppI18n.PREF_APP_LANGUAGE, AppI18n.AUTO))
            }
            runCatching { ImdbPosters.preload() }
        }, "cosmistream-preload").start()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The app is out of sight: what is waiting to be written goes now.
        if (level >= TRIM_MEMORY_UI_HIDDEN && !app.cosmistream.android.cs.CsProcess.isIsolated()) {
            Thread({ runCatching { ImdbPosters.flush() } }, "cosmistream-flush").start()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
