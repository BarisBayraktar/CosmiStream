package app.cosmistream.android

import kotlin.math.roundToInt

/** The player's Torrent health panel, worked out as on the desktop (PlayerOverlay.healthLevel / hdrStatus). */
internal object TorrentHealth {
    /**
     * 0..4 bars: connected peers, and the download rate against what the stream needs ([neededBytesPerSec]: file size /
     * duration; 0 when unknown). A finished file is always 4, a well buffered one at least 3.
     */
    fun level(st: TorrentStreamer.Status, neededBytesPerSec: Double, bufferedAheadSec: Double): Int {
        if (st.progress >= 0.999f) return 4
        if (st.peers <= 0) return 0
        val byPeers = when { st.peers >= 25 -> 4; st.peers >= 10 -> 3; st.peers >= 4 -> 2; else -> 1 }
        if (neededBytesPerSec <= 0.0) return byPeers
        val ratio = st.downloadBytesPerSec / neededBytesPerSec
        val byRate = when { ratio >= 2.0 -> 4; ratio >= 1.2 -> 3; ratio >= 0.7 -> 2; ratio > 0.05 -> 1; else -> 0 }
        val level = ((byPeers + byRate) / 2.0).roundToInt()
        return (if (bufferedAheadSec >= 60) maxOf(level, 3) else level).coerceIn(1, 4)
    }

    fun word(level: Int): String = when (level) {
        0 -> "No peers"
        1 -> "Weak"
        2 -> "Fair"
        3 -> "Good"
        else -> "Excellent"
    }

    /** "downloading_metadata" as "Downloading metadata". */
    fun state(raw: String): String = raw.lowercase(java.util.Locale.ROOT).replace('_', ' ').replaceFirstChar { it.uppercaseChar() }

    /** What mpv says of the picture: [gamma] / [primaries] of the file, [outGamma] of what it draws ("" when unknown). */
    data class Picture(val gamma: String = "", val primaries: String = "", val nits: Double = 0.0,
                       val outGamma: String = "", val outNits: Double = 0.0, val sceneNits: Double = 0.0)

    /** What the file is (SDR, HDR10, HLG, Dolby Vision) and what reaches the display; null until a frame is decoded. */
    fun hdr(p: Picture, dolbyVision: Boolean): String? {
        if (p.gamma.isEmpty() && p.primaries.isEmpty()) return null
        val pq = p.gamma == "pq"
        val hlg = p.gamma == "hlg"
        val parts = arrayListOf(if (dolbyVision) "Dolby Vision" else if (pq) "HDR10 (PQ)" else if (hlg) "HLG" else "SDR")
        if (!pq && !hlg && !dolbyVision) {
            if (p.primaries.isNotEmpty()) parts += p.primaries.replace("bt.", "BT.")
            if (p.gamma.isNotEmpty()) parts += p.gamma
            return parts.joinToString(" · ")
        }
        if (p.primaries == "bt.2020") parts += "BT.2020"
        if (p.nits > 0) parts += "${p.nits.roundToInt()} nits"
        val out = if (p.outNits > 0) " (${p.outNits.roundToInt()} nits)" else ""
        parts += when {
            p.outGamma.isEmpty() -> "output unknown"
            p.outGamma == "pq" || p.outGamma == "hlg" -> "sent to the display as HDR$out"
            p.outNits > SDR_WHITE_NITS * 1.1 -> "shown with extended range$out"
            else -> "tone mapped to SDR$out"
        }
        return parts.joinToString(" · ")
    }

    /** The player's badge: the kind of HDR that was decoded; null for SDR or before the first frame. */
    enum class HdrKind(val label: String) { HDR10("HDR10"), HDR10_PLUS("HDR10+"), HLG("HLG"), DOLBY_VISION("Dolby Vision") }

    /** [namedPlus]: the stream's name says HDR10+ (ExoPlayer doesn't tell; mpv gives the scene's brightness). */
    fun hdrKind(p: Picture, dolbyVision: Boolean, namedPlus: Boolean = false): HdrKind? = when {
        dolbyVision -> HdrKind.DOLBY_VISION
        p.gamma == "hlg" -> HdrKind.HLG
        p.gamma != "pq" -> null
        p.sceneNits > 0 || namedPlus -> HdrKind.HDR10_PLUS
        else -> HdrKind.HDR10
    }

    private val NAMED_PLUS = Regex("(?i)hdr10(\\+|[ ._-]?p(lus)?(?![a-z0-9]))")
    private val NAMED_DV = Regex("(?i)(?<![a-z0-9])(dv|dovi|dolby[ ._-]?vision)(?![a-z0-9])")
    private val NAMED_HLG = Regex("(?i)(?<![a-z0-9])hlg(?![a-z0-9])")

    /** The HDR a stream's name claims; null when it claims none. */
    fun namedHdr(name: String): HdrKind? = when {
        NAMED_DV.containsMatchIn(name) -> HdrKind.DOLBY_VISION
        NAMED_PLUS.containsMatchIn(name) -> HdrKind.HDR10_PLUS
        NAMED_HLG.containsMatchIn(name) -> HdrKind.HLG
        Hdr.isHdrName(name) -> HdrKind.HDR10
        else -> null
    }

    /** Whether a video of this codec and profile can be HDR at all: 10-bit HEVC, AV1 or VP9 (H.264 never is). */
    fun mayBeHdr(codec: String?, profile: String?): Boolean {
        val c = codec.orEmpty().lowercase(java.util.Locale.ROOT)
        val hevc = listOf("hevc", "h265", "h.265", "hev1", "hvc1", "dvh").any { it in c }
        val vp9 = listOf("vp9", "vp09", "vp90").any { it in c }
        if (!hevc && !vp9 && !listOf("av1", "av01", "dav1").any { it in c }) return false
        val p = profile?.lowercase(java.util.Locale.ROOT) ?: return true
        return when {
            hevc -> p != "main" && !p.startsWith("main still")
            vp9 -> p != "profile 0" && p != "profile 1"
            else -> true // AV1's Main profile covers 8 and 10 bits
        }
    }

    private const val SDR_WHITE_NITS = 203
}
