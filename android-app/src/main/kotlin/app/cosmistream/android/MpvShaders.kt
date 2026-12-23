package app.cosmistream.android

import android.content.Context
import dev.jdtech.mpv.MPVLib
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Manages mpv GLSL upscaling & sharpening shader presets (NVIDIA NIS, ArtCNN, Sony Reality Creation
 * style, AMD CAS, Anime4K v4, FSRCNNX) on Android under `filesDir/shaders/`, matching PC Desktop.
 */
internal object MpvShaders {
    private const val ANIME4K_BASE = "https://raw.githubusercontent.com/bloc97/Anime4K/v4.0.1/glsl/"
    private const val ANIME4K_FALLBACK = "https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl/"
    private const val FSRCNNX_BASE = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/"
    private const val ARTCNN_BASE = "https://github.com/Artoriuz/ArtCNN/releases/download/v1.6.2/"
    private const val NVSCALER_URL = "https://gist.githubusercontent.com/agyild/14a38d72dfb94ec174a7cb2c0e86eb16/raw/NVScaler.glsl"
    private const val ADAPTIVE_SHARPEN_URL = "https://gist.githubusercontent.com/igv/8a77e4eb8276753b54bb94c1c50c317e/raw/adaptive-sharpen.glsl"
    private const val MAX_SHADER_BYTES = 4 * 1024 * 1024

    data class ShaderFile(
        val filename: String,
        val url: String? = null,
        val fallbackUrl: String? = null,
        val embeddedContent: String? = null
    )

    data class Preset(
        val id: String,
        val group: String,
        val title: String,
        val description: String,
        val files: List<ShaderFile>,
        val extraOpts: Map<String, String> = emptyMap()
    ) {
        val isBypass: Boolean get() = files.isEmpty()
    }

    private fun casSource(sharpness: String): String = """
//!HOOK MAIN
//!BIND HOOKED
//!DESC CosmiStream AMD CAS Sharpen
#define SHARPNESS $sharpness

vec4 hook() {
    vec3 a = HOOKED_texOff(vec2(-1.0, -1.0)).rgb;
    vec3 b = HOOKED_texOff(vec2( 0.0, -1.0)).rgb;
    vec3 c = HOOKED_texOff(vec2( 1.0, -1.0)).rgb;
    vec3 d = HOOKED_texOff(vec2(-1.0,  0.0)).rgb;
    vec3 e = HOOKED_texOff(vec2( 0.0,  0.0)).rgb;
    vec3 f = HOOKED_texOff(vec2( 1.0,  0.0)).rgb;
    vec3 g = HOOKED_texOff(vec2(-1.0,  1.0)).rgb;
    vec3 h = HOOKED_texOff(vec2( 0.0,  1.0)).rgb;
    vec3 i = HOOKED_texOff(vec2( 1.0,  1.0)).rgb;
    vec3 mn = min(min(min(d, e), min(f, b)), h);
    mn += min(mn, min(min(a, c), min(g, i)));
    vec3 mx = max(max(max(d, e), max(f, b)), h);
    mx += max(mx, max(max(a, c), max(g, i)));
    vec3 rcpM = 1.0 / max(mx, vec3(1e-5));
    vec3 amp = sqrt(clamp(min(mn, 2.0 - mx) * rcpM, 0.0, 1.0));
    float peak = -1.0 / mix(8.0, 5.0, clamp(SHARPNESS, 0.0, 1.0));
    vec3 w = amp * peak;
    vec3 outColor = clamp(((b + d + f + h) * w + e) / (1.0 + 4.0 * w), 0.0, 1.0);
    return vec4(outColor, HOOKED_texOff(vec2(0.0)).a);
}
""".trimIndent()

    private fun a4k(rel: String, file: String) = ShaderFile(file, ANIME4K_BASE + rel, ANIME4K_FALLBACK + rel)
    private fun fsrcnnx(file: String) = ShaderFile(file, FSRCNNX_BASE + file)

    private val CAS_BALANCED = ShaderFile("AMD_CAS_Balanced.glsl", embeddedContent = casSource("0.40"))
    private val CAS_STRONG = ShaderFile("AMD_CAS_Strong.glsl", embeddedContent = casSource("0.85"))
    private val A4K_CLAMP = a4k("Restore/Anime4K_Clamp_Highlights.glsl", "Anime4K_Clamp_Highlights.glsl")
    private val A4K_RESTORE_M = a4k("Restore/Anime4K_Restore_CNN_M.glsl", "Anime4K_Restore_CNN_M.glsl")
    private val A4K_RESTORE_VL = a4k("Restore/Anime4K_Restore_CNN_VL.glsl", "Anime4K_Restore_CNN_VL.glsl")
    private val A4K_RESTORE_SOFT_M = a4k("Restore/Anime4K_Restore_CNN_Soft_M.glsl", "Anime4K_Restore_CNN_Soft_M.glsl")
    private val A4K_RESTORE_SOFT_VL = a4k("Restore/Anime4K_Restore_CNN_Soft_VL.glsl", "Anime4K_Restore_CNN_Soft_VL.glsl")
    private val A4K_UPSCALE_S = a4k("Upscale/Anime4K_Upscale_CNN_x2_S.glsl", "Anime4K_Upscale_CNN_x2_S.glsl")
    private val A4K_UPSCALE_M = a4k("Upscale/Anime4K_Upscale_CNN_x2_M.glsl", "Anime4K_Upscale_CNN_x2_M.glsl")
    private val A4K_UPSCALE_VL = a4k("Upscale/Anime4K_Upscale_CNN_x2_VL.glsl", "Anime4K_Upscale_CNN_x2_VL.glsl")
    private val A4K_DENOISE_M = a4k("Upscale+Denoise/Anime4K_Upscale_Denoise_CNN_x2_M.glsl", "Anime4K_Upscale_Denoise_CNN_x2_M.glsl")
    private val A4K_DENOISE_VL = a4k("Upscale+Denoise/Anime4K_Upscale_Denoise_CNN_x2_VL.glsl", "Anime4K_Upscale_Denoise_CNN_x2_VL.glsl")
    private val A4K_DOWN_X2 = a4k("Restore/Anime4K_AutoDownscalePre_x2.glsl", "Anime4K_AutoDownscalePre_x2.glsl")
    private val A4K_DOWN_X4 = a4k("Restore/Anime4K_AutoDownscalePre_x4.glsl", "Anime4K_AutoDownscalePre_x4.glsl")
    private val FSRCNNX_8 = fsrcnnx("FSRCNNX_x2_8-0-4-1.glsl")
    private val FSRCNNX_16 = fsrcnnx("FSRCNNX_x2_16-0-4-1.glsl")
    private val NVSCALER = ShaderFile("NVScaler.glsl", NVSCALER_URL)
    private val ARTCNN_C4F32 = ShaderFile("ArtCNN_C4F32.glsl", ARTCNN_BASE + "ArtCNN_C4F32.glsl")
    private val ARTCNN_C4F32_DS = ShaderFile("ArtCNN_C4F32_DS.glsl", ARTCNN_BASE + "ArtCNN_C4F32_DS.glsl")
    private val ARTCNN_C4F16 = ShaderFile("ArtCNN_C4F16.glsl", ARTCNN_BASE + "ArtCNN_C4F16.glsl")
    private val ADAPTIVE_SHARPEN = ShaderFile("adaptive-sharpen.glsl", ADAPTIVE_SHARPEN_URL)

    val GROUPS = listOf(
        "DEFAULT",
        "NVIDIA / NEURAL UPSCALING",
        "SONY REALITY CREATION (XR STYLE)",
        "SHARPENING (1:1)",
        "ANIME4K",
        "FSRCNNX"
    )

    val PRESETS = listOf(
        Preset("off", "DEFAULT", "Off (Default)",
            "Disable GLSL upscaling shaders and use standard MPV scaling.", emptyList()),
        Preset("nvidia_nis", "NVIDIA / NEURAL UPSCALING", "NVIDIA Image Scaling (NIS)",
            "NVIDIA's official spatial upscaler & directional sharpener (NVScaler.glsl).",
            listOf(NVSCALER)),
        Preset("nvidia_artcnn_hq", "NVIDIA / NEURAL UPSCALING", "Neural Upscaler (ArtCNN HQ)",
            "Modern CNN neural luma upscaler (ArtCNN C4F32); sharper and cleaner than FSRCNNX.",
            listOf(ARTCNN_C4F32)),
        Preset("nvidia_artcnn_ds", "NVIDIA / NEURAL UPSCALING", "ArtCNN Denoise + Sharpen (HQ)",
            "ArtCNN C4F32 DS neural upscaler with built-in compression cleanup and detail recovery.",
            listOf(ARTCNN_C4F32_DS)),
        Preset("nvidia_artcnn_fast", "NVIDIA / NEURAL UPSCALING", "ArtCNN Neural (Fast)",
            "Lightweight ArtCNN C4F16 neural upscaler tuned for mobile & TV GPUs.",
            listOf(ARTCNN_C4F16)),
        Preset("sony_rc_balanced", "SONY REALITY CREATION (XR STYLE)", "Sony Reality Creation (Balanced)",
            "Replicates Sony XR Clear Image: ArtCNN C4F16 + Adaptive-Sharpen (no halos) + deband.",
            listOf(ARTCNN_C4F16, ADAPTIVE_SHARPEN), mapOf("scale" to "ewa_lanczos", "deband" to "yes")),
        Preset("sony_rc_hq", "SONY REALITY CREATION (XR STYLE)", "Sony Reality Creation (Cinema HQ)",
            "Maximum Sony XR-style detail: FSRCNNX x2 HQ + Adaptive-Sharpen + EWA Lanczos & deband.",
            listOf(FSRCNNX_16, ADAPTIVE_SHARPEN), mapOf("scale" to "ewa_lanczos", "deband" to "yes")),
        Preset("cas_balanced", "SHARPENING (1:1)", "AMD CAS Sharpen (Balanced)",
            "Contrast-adaptive sharpening that works at 1:1 native 1080p/4K without halos.",
            listOf(CAS_BALANCED)),
        Preset("cas_strong", "SHARPENING (1:1)", "AMD CAS Sharpen (Strong)",
            "Stronger contrast-adaptive sharpening at 1:1 native resolution for crisp detail.",
            listOf(CAS_STRONG)),
        Preset("fsrcnnx_cas", "SHARPENING (1:1)", "FSRCNNX x2 + CAS Sharpen",
            "Upscales low-res video (>1.3x) with FSRCNNX and sharpens native 1080p/4K with AMD CAS.",
            listOf(FSRCNNX_8, CAS_BALANCED)),
        Preset("anime4k_a_fast", "ANIME4K", "Anime4K Mode A (Fast)",
            "Optimized for most 1080p anime with compression artifacts; light GPU load.",
            listOf(A4K_CLAMP, A4K_RESTORE_M, A4K_UPSCALE_M, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_S)),
        Preset("anime4k_a_hq", "ANIME4K", "Anime4K Mode A (HQ)",
            "High-quality Mode A restoration and upscaling for flagship GPUs.",
            listOf(A4K_CLAMP, A4K_RESTORE_VL, A4K_UPSCALE_VL, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_M)),
        Preset("anime4k_b_fast", "ANIME4K", "Anime4K Mode B (Fast)",
            "Softer restoration for clean/soft anime (720p/1080p) with minimal ringing.",
            listOf(A4K_CLAMP, A4K_RESTORE_SOFT_M, A4K_UPSCALE_M, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_S)),
        Preset("anime4k_b_hq", "ANIME4K", "Anime4K Mode B (HQ)",
            "High-quality soft restoration for clean anime sources.",
            listOf(A4K_CLAMP, A4K_RESTORE_SOFT_VL, A4K_UPSCALE_VL, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_M)),
        Preset("anime4k_c_fast", "ANIME4K", "Anime4K Mode C (Fast)",
            "Upscale + denoise chain for noisy/low-bitrate anime; fast preset.",
            listOf(A4K_CLAMP, A4K_DENOISE_M, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_S)),
        Preset("anime4k_c_hq", "ANIME4K", "Anime4K Mode C (HQ)",
            "High-quality upscale + denoise chain for noisy anime sources.",
            listOf(A4K_CLAMP, A4K_DENOISE_VL, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_M)),
        Preset("fsrcnnx_fast", "FSRCNNX", "FSRCNNX x2 (Fast)",
            "Neural network 2x luma upscaler (FSRCNNX 8-0-4-1) for live-action; light GPU load.",
            listOf(FSRCNNX_8)),
        Preset("fsrcnnx_hq", "FSRCNNX", "FSRCNNX x2 (HQ)",
            "High-quality neural network 2x luma upscaler (FSRCNNX 16-0-4-1).",
            listOf(FSRCNNX_16))
    )

    private val byId = PRESETS.associateBy { it.id }

    fun byId(id: String?): Preset = byId[id] ?: PRESETS.first()

    fun shadersDir(ctx: Context): File = File(ctx.filesDir, "shaders")

    fun isDownloaded(ctx: Context, preset: Preset): Boolean {
        if (preset.isBypass) return true
        val dir = shadersDir(ctx)
        return preset.files.all { f ->
            val target = File(dir, f.filename)
            target.isFile && target.length() >= 64
        }
    }

    fun downloadPreset(ctx: Context, preset: Preset) {
        if (preset.isBypass) return
        val dir = shadersDir(ctx).apply { mkdirs() }
        for (f in preset.files) {
            val target = File(dir, f.filename)
            if (target.isFile && target.length() >= 64) continue
            if (f.embeddedContent != null) {
                target.writeText(f.embeddedContent, Charsets.UTF_8)
                continue
            }
            val bytes = try {
                fetchBytes(f.url!!)
            } catch (ex: IOException) {
                if (f.fallbackUrl != null) fetchBytes(f.fallbackUrl) else throw ex
            }
            if (bytes.size < 64) throw IOException("Downloaded shader is empty: ${f.filename}")
            val tmp = File(dir, "${f.filename}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun applyToMpv(ctx: Context, mpv: MPVLib, presetId: String?) {
        val preset = byId(presetId)
        if (preset.isBypass || !isDownloaded(ctx, preset)) return
        val dir = shadersDir(ctx)
        val joined = preset.files.joinToString(":") { File(dir, it.filename).absolutePath }
        if (joined.isNotBlank()) {
            for ((k, v) in preset.extraOpts) runCatching { mpv.setOptionString(k, v) }
            runCatching { mpv.setOptionString("glsl-shaders", joined) }
        }
    }

    private fun fetchBytes(urlStr: String): ByteArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CosmiStream-Android")
        }
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} for $urlStr")
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > MAX_SHADER_BYTES) throw IOException("Shader exceeds size limit")
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}
