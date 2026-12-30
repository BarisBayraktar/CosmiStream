package app.cosmistream.android

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Launcher icon styles, the same eight as the desktop app's App Icon setting. Android can only switch between
 * icons built into the app, so each style is an activity-alias in AndroidManifest.xml (".LauncherDark" …) with its
 * own adaptive icon (mipmap-anydpi-v26/ic_launcher_<id>.xml, with a themed-icon layer) and Android TV banner
 * (drawable-xhdpi/tv_banner_<id>.webp); exactly one alias is enabled. "auto" follows the app theme: Cosmic Light on
 * a light theme, Cosmic Dark otherwise. Icons are made by packaging/android-icons/generate.py.
 */
object AppIcons {
    data class Style(val id: String, val label: String, val alias: String?, val iconRes: Int, val bannerRes: Int = 0)

    const val PREF = "app_icon"

    val STYLES = listOf(
        Style("auto", "Auto", null, R.mipmap.ic_launcher_dark),
        Style("dark", "Cosmic Dark", "LauncherDark", R.mipmap.ic_launcher_dark, R.drawable.tv_banner_dark),
        Style("light", "Cosmic Light", "LauncherLight", R.mipmap.ic_launcher_light, R.drawable.tv_banner_light),
        Style("gold", "Solar Gold", "LauncherGold", R.mipmap.ic_launcher_gold, R.drawable.tv_banner_gold),
        Style("crimson", "Red Giant", "LauncherCrimson", R.mipmap.ic_launcher_crimson, R.drawable.tv_banner_crimson),
        Style("emerald", "Aurora Mint", "LauncherEmerald", R.mipmap.ic_launcher_emerald, R.drawable.tv_banner_emerald),
        Style("oled", "Midnight OLED", "LauncherOled", R.mipmap.ic_launcher_oled, R.drawable.tv_banner_oled),
        Style("sakura", "Nebula Rose", "LauncherSakura", R.mipmap.ic_launcher_sakura, R.drawable.tv_banner_sakura),
    )

    /** The chosen style id; Cosmic Dark (the icon before this setting existed) when never chosen. */
    fun chosen(ctx: Context): String = prefsOf(ctx).getString(PREF, "dark") ?: "dark"

    /** The style the launcher shows now (recorded when it is switched); Cosmic Dark before any switch. */
    fun shownStyle(ctx: Context): Style {
        // Icons switched before this was recorded: the enabled launcher alias tells.
        val id = prefsOf(ctx).getString(PREF_SHOWN, null) ?: runCatching {
            val pm = ctx.packageManager
            STYLES.firstOrNull { it.alias != null && it.id != "dark" &&
                pm.getComponentEnabledSetting(component(ctx, it.alias)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED }?.id
        }.getOrNull() ?: "dark"
        return STYLES.firstOrNull { it.id == id && it.alias != null } ?: STYLES.first { it.id == "dark" }
    }

    private const val PREF_SHOWN = "app_icon_shown"

    /** The style the launcher shows for [id] ("auto" resolved with the app theme). */
    fun effective(id: String, lightTheme: Boolean): String =
        if (id == "auto") (if (lightTheme) "light" else "dark") else id

    /** Saves [id] and switches the launcher alias. Returns true when the launcher icon changed. */
    fun choose(ctx: Context, id: String, lightTheme: Boolean): Boolean {
        prefsOf(ctx).edit().putString(PREF, id).apply()
        return apply(ctx, effective(id, lightTheme))
    }

    /** With "auto", keeps the launcher icon in step with the app theme (call after the theme changes). */
    fun syncAuto(ctx: Context, lightTheme: Boolean) {
        if (chosen(ctx) == "auto") apply(ctx, effective("auto", lightTheme))
    }

    /** Enables the alias of style [effectiveId] and disables the others; no-op when it is already the one shown. */
    private fun apply(ctx: Context, effectiveId: String): Boolean {
        val target = STYLES.firstOrNull { it.id == effectiveId && it.alias != null } ?: return false
        prefsOf(ctx).edit().putString(PREF_SHOWN, target.id).apply()
        val pm = ctx.packageManager
        val wanted = component(ctx, target.alias!!)
        if (isEnabled(ctx, pm, wanted, default = target.id == "dark") &&
            STYLES.none { it.alias != null && it.alias != target.alias && isEnabled(ctx, pm, component(ctx, it.alias), it.id == "dark") }) {
            return false
        }
        // Enable the new entry first, so the app never has zero launcher entries.
        pm.setComponentEnabledSetting(wanted, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (s in STYLES) {
            val alias = s.alias ?: continue
            if (alias == target.alias) continue
            pm.setComponentEnabledSetting(component(ctx, alias), PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
        }
        return true
    }

    /** The alias class lives in the app's namespace (app.cosmistream.android), whatever the build's package id. */
    private fun component(ctx: Context, alias: String) = ComponentName(ctx.packageName, "app.cosmistream.android.$alias")

    private fun isEnabled(ctx: Context, pm: PackageManager, c: ComponentName, default: Boolean): Boolean =
        when (pm.getComponentEnabledSetting(c)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> default
            else -> false
        }

    /** Device-wide like the launcher itself (not per profile). */
    private fun prefsOf(ctx: Context) = ctx.getSharedPreferences("cosmistream_app_icon", Context.MODE_PRIVATE)
}
