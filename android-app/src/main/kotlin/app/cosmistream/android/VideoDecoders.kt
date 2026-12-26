package app.cosmistream.android

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import java.util.Locale

/**
 * The video codecs this device decodes in hardware, and the largest frame height each one handles. Weak TV boxes
 * (Allwinner H618 / H313, Amlogic S905W…) have no VP9 or AV1 decoder: those formats then fall back to FFmpeg on a few
 * Cortex-A53 cores and stutter, so YouTube format selection skips them (see [YouTube.hardwareDecoders]).
 */
internal object VideoDecoders {
    /** Codec family ("avc", "hevc", "vp9", "av1") → max decodable height. Probed once. */
    val hardware: Map<String, Int> by lazy { probe() }

    private val MIMES = mapOf(
        "video/avc" to "avc",
        "video/hevc" to "hevc",
        "video/x-vnd.on2.vp9" to "vp9",
        "video/av01" to "av1"
    )

    private fun probe(): Map<String, Int> = runCatching {
        val out = HashMap<String, Int>()
        for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
            if (info.isEncoder || !isHardware(info)) continue
            for (type in info.supportedTypes) {
                val family = MIMES[type.lowercase(Locale.ROOT)] ?: continue
                val maxH = runCatching {
                    info.getCapabilitiesForType(type).videoCapabilities?.supportedHeights?.upper
                }.getOrNull() ?: 1080
                out[family] = maxOf(out[family] ?: 0, maxH)
            }
        }
        out
    }.getOrDefault(emptyMap())

    private fun isHardware(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 29) return info.isHardwareAccelerated && !info.isSoftwareOnly
        val n = info.name.lowercase(Locale.ROOT)
        return !(n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.contains(".sw.") ||
            n.startsWith("omx.ffmpeg.") || n.contains("software"))
    }
}
