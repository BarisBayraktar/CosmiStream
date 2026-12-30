package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities

/** Settings → Audio: surround sound and passthrough, as every engine reads them. */
internal object AudioOutput {
    const val KEY_SURROUND = "player_surround_sound"
    const val KEY_PASSTHROUGH = "player_audio_passthrough"
    const val AUTO = "auto"
    const val OFF = "off"

    fun surround(p: SharedPreferences): Boolean = p.getBoolean(KEY_SURROUND, true)

    /** The passthrough setting: unset is Auto on a TV and Off on a phone. */
    fun passthroughMode(p: SharedPreferences, tv: Boolean): String = p.getString(KEY_PASSTHROUGH, null) ?: if (tv) AUTO else OFF

    /** A bitstream is multi-channel audio: with surround off there is none. */
    fun passthrough(context: Context, p: SharedPreferences): Boolean =
        surround(p) && passthroughMode(p, DeviceProfile.isTv(context)) == AUTO

    /**
     * mpv's `audio-spdif` for what the current output takes. Only AC-3 and DTS: its AudioTrack output can't carry
     * E-AC-3, TrueHD or DTS-HD.
     */
    fun spdifCodecs(ac3: Boolean, dts: Boolean): String = listOfNotNull("ac3".takeIf { ac3 }, "dts".takeIf { dts }).joinToString(",")

    @androidx.annotation.OptIn(UnstableApi::class)
    fun deviceSpdif(context: Context): String = runCatching {
        val movie = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val caps = AudioCapabilities.getCapabilities(context.applicationContext, movie, null)
        spdifCodecs(caps.supportsEncoding(C.ENCODING_AC3), caps.supportsEncoding(C.ENCODING_DTS))
    }.getOrDefault("")

    private val DTS_X = Regex("""dts[:\-]?x\b""")
    private val LOSSLESS_OR_DTS = Regex("""\b(truehd|dts(-?hd)?|dts[:\-]?x)\b""", RegexOption.IGNORE_CASE)

    /** What an audio track really is, from its [codec] and what [profile] and [title] add (Atmos, DTS-HD MA, DTS:X). */
    fun codecName(codec: String?, profile: String?, title: String?): String? {
        val c = codec?.lowercase(java.util.Locale.ROOT) ?: return null
        val hint = listOfNotNull(profile, title).joinToString(" ").lowercase(java.util.Locale.ROOT)
        return when {
            c == "truehd" -> if ("atmos" in hint) "truehd atmos" else c
            c == "eac3" -> if ("atmos" in hint || "joc" in hint) "eac3 atmos" else c
            c.startsWith("dts") -> when {
                DTS_X.containsMatchIn("$c $hint") -> "dts:x"
                "dts-hd ma" in hint || "dts-hd master" in hint -> "dts-hd ma"
                "dts-hd hr" in hint -> "dts-hd hra"
                "dts-hd" in hint -> "dts-hd"
                else -> c
            }
            else -> c
        }
    }

    /**
     * Whether a Chromecast is left without sound: it plays the file's default (else first) audio track, TrueHD and DTS
     * not at all. Without track information the release [name] is what there is.
     */
    fun chromecastCantPlay(tracks: List<MpvPlayer.Track>, name: String): Boolean {
        val audio = tracks.filter { it.type == "audio" }
        val played = audio.firstOrNull { it.isDefault } ?: audio.firstOrNull()
        val codec = played?.codec ?: return LOSSLESS_OR_DTS.containsMatchIn(name)
        return codec.startsWith("truehd", true) || codec.startsWith("dts", true) || codec.equals("mlp", true)
    }

    /**
     * The mix of [channels] (Android's order: FL FR FC LFE BL BR, then BC or SL SR) down to left and right, as
     * input rows of [left, right]: ITU-R BS.775 gains, LFE left out. Mono and stereo pass as they are.
     */
    fun stereoMix(channels: Int): FloatArray {
        val h = 0.707f
        val l = floatArrayOf(1f, 0f)
        val r = floatArrayOf(0f, 1f)
        val c = floatArrayOf(h, h)
        val none = floatArrayOf(0f, 0f)
        val sl = floatArrayOf(h, 0f)
        val sr = floatArrayOf(0f, h)
        val rows = when (channels) {
            3 -> listOf(l, r, c)
            4 -> listOf(l, r, sl, sr)
            5 -> listOf(l, r, c, sl, sr)
            6 -> listOf(l, r, c, none, sl, sr)
            7 -> listOf(l, r, c, none, sl, sr, floatArrayOf(0.5f, 0.5f))
            8 -> listOf(l, r, c, none, sl, sr, sl, sr)
            else -> throw IllegalArgumentException("No stereo mix for $channels channels")
        }
        return rows.flatMap { it.asList() }.toFloatArray()
    }
}
