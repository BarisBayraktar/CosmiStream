package app.cosmistream.android

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import java.util.Locale

/**
 * The video codecs this device decodes in hardware, and the largest frame height each one handles. Weak TV boxes
 * may expose incomplete or misleading MediaCodec capabilities. Probe the codecs Android actually exposes instead of
 * hard-coding SoC families: H618 firmware, in particular, varies between vendors and Android builds.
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
                    val caps = info.getCapabilitiesForType(type)
                    val vc = caps.videoCapabilities
                    // Some vendor codecs report absurd/unbounded ranges. Cap the value used for stream selection
                    // to 8K; actual playback still gets MediaCodec/ExoPlayer fallback if the firmware lies.
                    vc?.supportedHeights?.upper?.coerceIn(240, 4320)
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
