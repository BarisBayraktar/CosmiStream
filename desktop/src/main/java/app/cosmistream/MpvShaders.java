package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages mpv GLSL upscaling & sharpening shader presets (AMD CAS, Anime4K v4, FSRCNNX)
 * stored under {@code CONFIG_DIR/shaders/}. Downloaded shaders are passed to mpv via
 * {@code --glsl-shaders=...}.
 */
final class MpvShaders {
  private static final String ANIME4K_BASE = "https://raw.githubusercontent.com/bloc97/Anime4K/v4.0.1/glsl/";
  private static final String ANIME4K_FALLBACK = "https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl/";
  private static final String FSRCNNX_BASE = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/";
  private static final String ARTCNN_BASE = "https://github.com/Artoriuz/ArtCNN/releases/download/v1.6.2/";
  private static final String NVSCALER_URL = "https://gist.githubusercontent.com/agyild/14a38d72dfb94ec174a7cb2c0e86eb16/raw/NVScaler.glsl";
  private static final String ADAPTIVE_SHARPEN_URL = "https://gist.githubusercontent.com/igv/8a77e4eb8276753b54bb94c1c50c317e/raw/adaptive-sharpen.glsl";
  private static final int MAX_SHADER_BYTES = 4 * 1024 * 1024;

  record ShaderFile(String filename, String url, String fallbackUrl, String embeddedContent) {}

  record Preset(String id, String group, String title, String description,
                List<ShaderFile> files, List<String> extraMpvOpts) {
    Preset(String id, String group, String title, String description, List<ShaderFile> files) {
      this(id, group, title, description, files, List.of());
    }
    boolean isBypass() { return files.isEmpty(); }
  }

  // Open-source contrast-adaptive sharpening (CAS-style) GLSL hook for mpv (1:1 native sharpening without halos).
  private static String casShaderSource(String sharpness) {
    return """
//!HOOK MAIN
//!BIND HOOKED
//!DESC CosmiStream AMD CAS Sharpen
#define SHARPNESS %s

vec4 hook() {
    vec2 pt = HOOKED_pt;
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
    vec3 mn2 = min(mn, min(min(a, c), min(g, i)));
    mn += mn2;

    vec3 mx = max(max(max(d, e), max(f, b)), h);
    vec3 mx2 = max(mx, max(max(a, c), max(g, i)));
    mx += mx2;

    vec3 rcpM = 1.0 / max(mx, vec3(1e-5));
    vec3 amp = clamp(min(mn, 2.0 - mx) * rcpM, 0.0, 1.0);
    amp = sqrt(amp);

    float peak = -1.0 / mix(8.0, 5.0, clamp(SHARPNESS, 0.0, 1.0));
    vec3 w = amp * peak;
    vec3 rcpW = 1.0 / (1.0 + 4.0 * w);

    vec3 outColor = clamp(((b + d + f + h) * w + e) * rcpW, 0.0, 1.0);
    return vec4(outColor, HOOKED_texOff(vec2(0.0)).a);
}
""".formatted(sharpness);
  }

  private static ShaderFile anime4k(String relPath, String filename) {
    return new ShaderFile(filename, ANIME4K_BASE + relPath, ANIME4K_FALLBACK + relPath, null);
  }

  private static ShaderFile fsrcnnx(String filename) {
    return new ShaderFile(filename, FSRCNNX_BASE + filename, null, null);
  }

  private static final ShaderFile CAS_BALANCED = new ShaderFile("AMD_CAS_Balanced.glsl", null, null, casShaderSource("0.40"));
  private static final ShaderFile CAS_STRONG = new ShaderFile("AMD_CAS_Strong.glsl", null, null, casShaderSource("0.85"));

  private static final ShaderFile A4K_CLAMP = anime4k("Restore/Anime4K_Clamp_Highlights.glsl", "Anime4K_Clamp_Highlights.glsl");
  private static final ShaderFile A4K_RESTORE_M = anime4k("Restore/Anime4K_Restore_CNN_M.glsl", "Anime4K_Restore_CNN_M.glsl");
  private static final ShaderFile A4K_RESTORE_VL = anime4k("Restore/Anime4K_Restore_CNN_VL.glsl", "Anime4K_Restore_CNN_VL.glsl");
  private static final ShaderFile A4K_RESTORE_SOFT_M = anime4k("Restore/Anime4K_Restore_CNN_Soft_M.glsl", "Anime4K_Restore_CNN_Soft_M.glsl");
  private static final ShaderFile A4K_RESTORE_SOFT_VL = anime4k("Restore/Anime4K_Restore_CNN_Soft_VL.glsl", "Anime4K_Restore_CNN_Soft_VL.glsl");
  private static final ShaderFile A4K_UPSCALE_S = anime4k("Upscale/Anime4K_Upscale_CNN_x2_S.glsl", "Anime4K_Upscale_CNN_x2_S.glsl");
  private static final ShaderFile A4K_UPSCALE_M = anime4k("Upscale/Anime4K_Upscale_CNN_x2_M.glsl", "Anime4K_Upscale_CNN_x2_M.glsl");
  private static final ShaderFile A4K_UPSCALE_VL = anime4k("Upscale/Anime4K_Upscale_CNN_x2_VL.glsl", "Anime4K_Upscale_CNN_x2_VL.glsl");
  private static final ShaderFile A4K_DENOISE_M = anime4k("Upscale+Denoise/Anime4K_Upscale_Denoise_CNN_x2_M.glsl", "Anime4K_Upscale_Denoise_CNN_x2_M.glsl");
  private static final ShaderFile A4K_DENOISE_VL = anime4k("Upscale+Denoise/Anime4K_Upscale_Denoise_CNN_x2_VL.glsl", "Anime4K_Upscale_Denoise_CNN_x2_VL.glsl");
  private static final ShaderFile A4K_DOWN_X2 = anime4k("Restore/Anime4K_AutoDownscalePre_x2.glsl", "Anime4K_AutoDownscalePre_x2.glsl");
  private static final ShaderFile A4K_DOWN_X4 = anime4k("Restore/Anime4K_AutoDownscalePre_x4.glsl", "Anime4K_AutoDownscalePre_x4.glsl");
  private static final ShaderFile FSRCNNX_8 = fsrcnnx("FSRCNNX_x2_8-0-4-1.glsl");
  private static final ShaderFile FSRCNNX_16 = fsrcnnx("FSRCNNX_x2_16-0-4-1.glsl");
  private static final ShaderFile NVSCALER = new ShaderFile("NVScaler.glsl", NVSCALER_URL, null, null);
  private static final ShaderFile ARTCNN_C4F32 = new ShaderFile("ArtCNN_C4F32.glsl", ARTCNN_BASE + "ArtCNN_C4F32.glsl", null, null);
  private static final ShaderFile ARTCNN_C4F32_DS = new ShaderFile("ArtCNN_C4F32_DS.glsl", ARTCNN_BASE + "ArtCNN_C4F32_DS.glsl", null, null);
  private static final ShaderFile ARTCNN_C4F16 = new ShaderFile("ArtCNN_C4F16.glsl", ARTCNN_BASE + "ArtCNN_C4F16.glsl", null, null);
  private static final ShaderFile ADAPTIVE_SHARPEN = new ShaderFile("adaptive-sharpen.glsl", ADAPTIVE_SHARPEN_URL, null, null);

  static final List<Preset> PRESETS = List.of(
      new Preset("off", "DEFAULT", "Off (Default)",
          "Disable GLSL upscaling shaders and use standard MPV scaling.", List.of()),

      new Preset("nvidia_nis", "NVIDIA / NEURAL UPSCALING", "NVIDIA Image Scaling (NIS)",
          "NVIDIA's official spatial upscaler & directional sharpener (NVScaler.glsl); crisp scaling with very low GPU load.",
          List.of(NVSCALER), List.of("--vo=gpu-next", "--glsl-shader-opts=NVScaler/Sharpness=0.25")),
      new Preset("nvidia_artcnn_hq", "NVIDIA / NEURAL UPSCALING", "NVIDIA / RTX Neural (ArtCNN HQ)",
          "Modern CNN neural luma upscaler (ArtCNN C4F32) tuned for NVIDIA RTX & dedicated GPUs; cleaner than FSRCNNX.",
          List.of(ARTCNN_C4F32), List.of("--vo=gpu-next")),
      new Preset("nvidia_artcnn_ds", "NVIDIA / NEURAL UPSCALING", "ArtCNN Denoise + Sharpen (HQ)",
          "ArtCNN C4F32 DS neural upscaler with built-in compression artifact cleanup and detail recovery.",
          List.of(ARTCNN_C4F32_DS), List.of("--vo=gpu-next")),
      new Preset("nvidia_artcnn_fast", "NVIDIA / NEURAL UPSCALING", "ArtCNN Neural (Fast)",
          "Lightweight ArtCNN C4F16 neural upscaler for mid-range and laptop GPUs.",
          List.of(ARTCNN_C4F16), List.of("--vo=gpu-next")),

      new Preset("sony_rc_balanced", "SONY REALITY CREATION (XR STYLE)", "Sony Reality Creation (Balanced)",
          "Replicates Sony XR Clear Image: ArtCNN C4F16 neural reconstruction + Adaptive-Sharpen texture recovery (no halos) + deband.",
          List.of(ARTCNN_C4F16, ADAPTIVE_SHARPEN), List.of("--scale=ewa_lanczos", "--deband=yes")),
      new Preset("sony_rc_hq", "SONY REALITY CREATION (XR STYLE)", "Sony Reality Creation (Cinema HQ)",
          "Maximum Sony XR-style dimensionality: FSRCNNX x2 HQ neural upscaler + Adaptive-Sharpen micro-texture pop + EWA Lanczos & deband.",
          List.of(FSRCNNX_16, ADAPTIVE_SHARPEN), List.of("--scale=ewa_lanczos", "--deband=yes")),

      new Preset("cas_balanced", "SHARPENING (1:1)", "AMD CAS Sharpen (Balanced)",
          "Contrast-adaptive sharpening that works at 1:1 native 1080p/4K without halos.",
          List.of(CAS_BALANCED)),
      new Preset("cas_strong", "SHARPENING (1:1)", "AMD CAS Sharpen (Strong)",
          "Stronger contrast-adaptive sharpening at 1:1 native resolution for crisp detail.",
          List.of(CAS_STRONG)),
      new Preset("fsrcnnx_cas", "SHARPENING (1:1)", "FSRCNNX x2 + CAS Sharpen",
          "Upscales low-res video (>1.3x) with FSRCNNX and sharpens native 1080p/4K with AMD CAS.",
          List.of(FSRCNNX_8, CAS_BALANCED)),

      new Preset("anime4k_a_fast", "ANIME4K", "Anime4K Mode A (Fast)",
          "Optimized for most 1080p anime with compression artifacts; light GPU load.",
          List.of(A4K_CLAMP, A4K_RESTORE_M, A4K_UPSCALE_M, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_S)),
      new Preset("anime4k_a_hq", "ANIME4K", "Anime4K Mode A (HQ)",
          "High-quality Mode A restoration and upscaling for mid/high-end GPUs.",
          List.of(A4K_CLAMP, A4K_RESTORE_VL, A4K_UPSCALE_VL, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_M)),
      new Preset("anime4k_b_fast", "ANIME4K", "Anime4K Mode B (Fast)",
          "Softer restoration for clean/soft anime (720p/1080p) with minimal ringing.",
          List.of(A4K_CLAMP, A4K_RESTORE_SOFT_M, A4K_UPSCALE_M, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_S)),
      new Preset("anime4k_b_hq", "ANIME4K", "Anime4K Mode B (HQ)",
          "High-quality soft restoration for clean anime sources.",
          List.of(A4K_CLAMP, A4K_RESTORE_SOFT_VL, A4K_UPSCALE_VL, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_M)),
      new Preset("anime4k_c_fast", "ANIME4K", "Anime4K Mode C (Fast)",
          "Upscale + denoise chain for noisy/low-bitrate anime; fast preset.",
          List.of(A4K_CLAMP, A4K_DENOISE_M, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_S)),
      new Preset("anime4k_c_hq", "ANIME4K", "Anime4K Mode C (HQ)",
          "High-quality upscale + denoise chain for noisy anime sources.",
          List.of(A4K_CLAMP, A4K_DENOISE_VL, A4K_DOWN_X2, A4K_DOWN_X4, A4K_UPSCALE_M)),

      new Preset("fsrcnnx_fast", "FSRCNNX", "FSRCNNX x2 (Fast)",
          "Neural network 2x luma upscaler (FSRCNNX 8-0-4-1) for crisp live-action upscaling; light GPU load.",
          List.of(FSRCNNX_8)),
      new Preset("fsrcnnx_hq", "FSRCNNX", "FSRCNNX x2 (HQ)",
          "High-quality neural network 2x luma upscaler (FSRCNNX 16-0-4-1) for mid/high-end GPUs.",
          List.of(FSRCNNX_16))
  );

  private static final Map<String, Preset> BY_ID = new LinkedHashMap<>();
  static {
    for (Preset p : PRESETS) BY_ID.put(p.id(), p);
  }

  private MpvShaders() {}

  static Path shadersDir(Path configDir) { return configDir.resolve("shaders"); }

  static Preset byId(String id) {
    if (id == null || id.isBlank()) return BY_ID.get("off");
    return BY_ID.getOrDefault(id, BY_ID.get("off"));
  }

  static boolean isDownloaded(Path configDir, Preset preset) {
    if (preset == null || preset.isBypass()) return true;
    Path dir = shadersDir(configDir);
    for (ShaderFile f : preset.files()) {
      Path p = dir.resolve(f.filename());
      try {
        if (!Files.isRegularFile(p) || Files.size(p) < 64) return false;
      } catch (IOException ex) {
        return false;
      }
    }
    return true;
  }

  /** Downloads (or writes built-in) all GLSL shader files needed by {@code preset}. */
  static void downloadPreset(Path configDir, Preset preset) throws IOException {
    if (preset == null || preset.isBypass()) return;
    Path dir = shadersDir(configDir);
    Files.createDirectories(dir);
    for (ShaderFile f : preset.files()) {
      Path target = dir.resolve(f.filename());
      if (Files.isRegularFile(target) && Files.size(target) >= 64) continue;
      if (f.embeddedContent() != null) {
        Files.writeString(target, f.embeddedContent(), StandardCharsets.UTF_8);
        continue;
      }
      byte[] raw;
      try {
        raw = StremioAddons.fetchBytes(f.url(), "text/plain, */*", MAX_SHADER_BYTES);
      } catch (IOException primaryEx) {
        if (f.fallbackUrl() != null) {
          raw = StremioAddons.fetchBytes(f.fallbackUrl(), "text/plain, */*", MAX_SHADER_BYTES);
        } else {
          throw primaryEx;
        }
      }
      if (raw.length < 64) throw new IOException("Shader download looks empty: " + f.filename());
      Path tmp = dir.resolve(f.filename() + ".tmp");
      Files.write(tmp, raw);
      Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
  }

  /** Returns mpv CLI options ({@code --glsl-shaders=...} plus preset companion options) for {@code presetId}. */
  static List<String> mpvOptions(Path configDir, String presetId) {
    Preset preset = byId(presetId);
    if (preset == null || preset.isBypass() || !isDownloaded(configDir, preset)) return List.of();
    Path dir = shadersDir(configDir);
    List<String> paths = new ArrayList<>();
    for (ShaderFile f : preset.files()) {
      paths.add(dir.resolve(f.filename()).toAbsolutePath().toString());
    }
    if (paths.isEmpty()) return List.of();
    List<String> opts = new ArrayList<>(preset.extraMpvOpts());
    opts.add("--glsl-shaders=" + String.join(java.io.File.pathSeparator, paths));
    return opts;
  }

  /**
   * Builds the mpv {@code --vf-add=vapoursynth=...} option for a user-supplied {@code .vpy} script
   * (such as an NVIDIA Maxine VFX SDK / {@code vs-nvvsr} / {@code mpv-sr} RTX VSR script).
   */
  static String vapourSynthMpvOption(Path scriptPath, int bufferedFrames, String concurrentFrames) {
    if (scriptPath == null || !Files.isRegularFile(scriptPath)) return null;
    String abs = scriptPath.toAbsolutePath().toString();
    // Escape mpv filter argument delimiters cleanly
    String escaped = abs.replace("\\", "\\\\").replace(":", "\\:").replace(",", "\\,");
    int buf = Math.max(1, Math.min(64, bufferedFrames));
    String conc = (concurrentFrames == null || concurrentFrames.isBlank()) ? "auto" : concurrentFrames.trim();
    return "--vf-add=vapoursynth=file=\"" + escaped + "\":buffered-frames=" + buf + ":concurrent-frames=" + conc;
  }

  /**
   * Writes a starter NVIDIA Maxine VFX SDK / {@code vs-nvvsr} VapourSynth template script under
   * {@code CONFIG_DIR/shaders/nvidia_rtx_vsr.vpy} with safe passthrough fallback when {@code nvvsr}
   * is not installed yet.
   */
  static Path writeRtxVsrTemplate(Path configDir, int scaleFactor, int qualityMode) throws IOException {
    Path dir = shadersDir(configDir);
    Files.createDirectories(dir);
    Path out = dir.resolve("nvidia_rtx_vsr.vpy");
    int scale = (scaleFactor == 4) ? 4 : 2;
    int mode = Math.max(0, Math.min(4, qualityMode));
    String script = """
# CosmiStream NVIDIA RTX Video Super Resolution (Linux VapourSynth template)
#
# Prerequisites (installed separately by the user):
#   1. NVIDIA RTX 20/30/40/50 GPU + NVIDIA Linux driver (570+ recommended)
#   2. NVIDIA Maxine Video Effects SDK (Linux x86_64) + TensorRT models
#   3. VapourSynth + vs-nvvsr / libnvvsr plugin (e.g. mpv-sr)
#   4. mpv built with --enable-vapoursynth (CosmiStream sets --hwdec=auto-copy automatically)

import vapoursynth as vs
core = vs.core
clip = video_in

SCALE = %d       # 2 or 4 (2x recommended for 720p/1080p -> 4K)
QUALITY = %d     # Artifact reduction / VSR strength (1-4)

# Only upscale lower-resolution SDR 8-bit video (skip native 4K / HDR to save GPU load)
try:
    is_sdr_8bit = clip.format is not None and clip.format.bits_per_sample == 8
    needs_scale = clip.width <= 1920 and clip.height <= 1080
    if is_sdr_8bit and needs_scale and hasattr(core, "nvvsr"):
        # Standard vs-nvvsr / mpv-sr interface (adjust parameter names if your wrapper differs)
        clip = core.nvvsr.SuperRes(clip, scale=SCALE, mode=QUALITY)
except Exception:
    # Safe passthrough if nvvsr plugin or VFX SDK is unavailable
    clip = video_in

clip.set_output()
""".formatted(scale, mode);
    Files.writeString(out, script, StandardCharsets.UTF_8);
    return out;
  }
}
