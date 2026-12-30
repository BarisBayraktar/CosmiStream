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
                       val outGamma: String = "", val outNits: Double = 0.0)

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

    private const val SDR_WHITE_NITS = 203
}
