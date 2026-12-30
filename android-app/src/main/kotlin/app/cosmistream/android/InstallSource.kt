package app.cosmistream.android

import android.content.Context
import android.os.Build

/**
 * Who installed the app, for the update check: an app store delivers updates itself, so automatic checks are off
 * then unless the user turned them on.
 *
 * Obtainium is recognised when it installs with its own PackageInstaller session (its default): Android then records
 * Obtainium as the installer. Handing the APK to another installer (a third-party one, Shizuku set to another name)
 * leaves that installer's name, and nothing tells it apart from a manual install.
 */
object InstallSource {
    private val STORES = setOf(
        "org.fdroid.fdroid", "org.fdroid.basic", "org.fdroid.fdroid.privileged",
        "com.looker.droidify", // Droid-ify
        "com.machiavelli.fdroid", // Neo Store
        "nya.kitsunyan.foxydroid",
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid",
        "app.accrescent.client",
        "com.aurora.store",
        "com.android.vending",
    )

    fun isStore(installer: String?): Boolean = installer != null && installer in STORES

    @Volatile private var cached: Boolean? = null

    fun fromStore(ctx: Context): Boolean = cached ?: isStore(installer(ctx)).also { cached = it }

    private fun installer(ctx: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getInstallerPackageName(ctx.packageName)
        }
    }.getOrNull()
}
