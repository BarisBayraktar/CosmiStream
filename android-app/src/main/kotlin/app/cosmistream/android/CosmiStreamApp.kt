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
        // The Android Keystore can take a noticeable moment on TV boxes: opened while the activity is still being
        // created, instead of on the main thread when the first encrypted setting is read.
        Thread({ runCatching { SecretPrefs.open(this, SplitPrefs.SECRET_FILE) } }, "cosmistream-secrets").start()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
