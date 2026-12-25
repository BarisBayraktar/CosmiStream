package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

/**
 * Settings → Subtitles → Preferred Audio Languages (port of Desktop's "audio.languages"): ISO 639-2 codes in order,
 * comma-separated, global like the subtitle languages. A non-empty list replaces the players' default (the device
 * language, then English): mpv `alang`, ExoPlayer preferred audio languages, VLC `--audio-language`.
 */
internal object AudioLanguages {
    const val KEY = "audio_preferred_langs"

    fun preferred(prefs: SharedPreferences): List<String> =
        prefs.getString(KEY, "").orEmpty().split(Regex("[,\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun preferred(ctx: Context): List<String> = runCatching { preferred(SplitPrefs.open(ctx)) }.getOrDefault(emptyList())

    /** The device language (ISO 639-2), for the empty list's default; null when unknown or English. */
    fun deviceLanguage(): String? = runCatching { Locale.getDefault().isO3Language }.getOrNull()
        ?.takeIf { it.isNotBlank() && it != "eng" }

    fun save(prefs: SharedPreferences, codes: List<String>) {
        prefs.edit().putString(KEY, codes.distinct().joinToString(",")).apply()
    }

    /** The codes plus their 2-letter forms, as tracks are tagged with either ("tur,tr"); empty when none are set. */
    fun withTwoLetter(codes: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (c in codes) {
            out += c
            val two = Locale.getAvailableLocales().firstOrNull { l ->
                l.language.isNotEmpty() && runCatching { l.isO3Language == c }.getOrDefault(false)
            }?.language
            if (two != null) out += two
            if (c == "pob") out += "pt"
        }
        return out.toList()
    }
}
