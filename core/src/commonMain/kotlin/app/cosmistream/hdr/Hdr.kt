package app.cosmistream.hdr

enum class HdrFormat { SDR, HDR10, HDR10_PLUS, HLG, DOLBY_VISION }

enum class HdrPolicy { AUTO, PASSTHROUGH, TONE_MAP, FORCE_SDR }

data class HdrCapabilities(
    val formats: Set<HdrFormat> = setOf(HdrFormat.SDR),
    val maxLuminanceNits: Int? = null
)

data class HdrDecision(
    val source: HdrFormat,
    val output: HdrFormat,
    val toneMapped: Boolean,
    val reason: String
)

object HdrNegotiator {
    fun choose(
        source: HdrFormat,
        caps: HdrCapabilities,
        policy: HdrPolicy = HdrPolicy.AUTO
    ): HdrDecision {
        if (source == HdrFormat.SDR || policy == HdrPolicy.FORCE_SDR) {
            return HdrDecision(source, HdrFormat.SDR, source != HdrFormat.SDR, "SDR output")
        }
        if (policy == HdrPolicy.TONE_MAP) {
            return HdrDecision(source, HdrFormat.SDR, true, "HDR tone-mapped to SDR by policy")
        }
        if (policy == HdrPolicy.PASSTHROUGH) {
            return HdrDecision(source, source, false, "HDR passthrough forced by policy")
        }
        if (source in caps.formats) {
            return HdrDecision(source, source, false, "Native HDR output supported")
        }
        if (source == HdrFormat.DOLBY_VISION && HdrFormat.HDR10 in caps.formats) {
            return HdrDecision(source, HdrFormat.HDR10, false, "Dolby Vision fallback to HDR10")
        }
        if (source == HdrFormat.HDR10_PLUS && HdrFormat.HDR10 in caps.formats) {
            return HdrDecision(source, HdrFormat.HDR10, false, "HDR10+ fallback to HDR10")
        }
        return HdrDecision(source, HdrFormat.SDR, true, "HDR tone-mapped to SDR")
    }
}
