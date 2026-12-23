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
  // Every download is pinned to an immutable location (git commit / gist blob / release tag) AND to its SHA-256, so a
  // changed upstream file is never handed to mpv. Anime4K v4.0.1 = commit 4029bf70.
  private static final String ANIME4K_BASE =
      "https://raw.githubusercontent.com/bloc97/Anime4K/4029bf701ecaa15f163cdc49cffe5501c1acf410/glsl/";
  private static final String FSRCNNX_BASE = "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/";
  private static final String ARTCNN_BASE = "https://github.com/Artoriuz/ArtCNN/releases/download/v1.6.2/";
  // agyild's NVScaler gist (the old 14a38d72... gist id returns 404); raw URL pinned to the file's blob hash.
  private static final String NVSCALER_URL = "https://gist.githubusercontent.com/agyild/7e8951915b2bf24526a9343d951db214/raw/"
      + "e48c39c5c0f4ae18a2470a0ae40cb805bbc55ecb/NVScaler.glsl";
  private static final String ADAPTIVE_SHARPEN_URL = "https://gist.githubusercontent.com/igv/8a77e4eb8276753b54bb94c1c50c317e/raw/"
      + "f496fcc10f7e9602ff9fd12f6ab4930ffb3ac470/adaptive-sharpen.glsl";
  private static final int MAX_SHADER_BYTES = 4 * 1024 * 1024;

  /** A shader: embedded source, or a pinned {@code url} whose content must hash to {@code sha256}. */
  record ShaderFile(String filename, String url, String sha256, String embeddedContent) {}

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

  private static ShaderFile anime4k(String relPath, String filename, String sha256) {
    return new ShaderFile(filename, ANIME4K_BASE + relPath, sha256, null);
  }

  private static ShaderFile fsrcnnx(String filename, String sha256) {
    return new ShaderFile(filename, FSRCNNX_BASE + filename, sha256, null);
  }

  private static final ShaderFile CAS_BALANCED = new ShaderFile("AMD_CAS_Balanced.glsl", null, null, casShaderSource("0.40"));
  private static final ShaderFile CAS_STRONG = new ShaderFile("AMD_CAS_Strong.glsl", null, null, casShaderSource("0.85"));

  private static final ShaderFile A4K_CLAMP = anime4k("Restore/Anime4K_Clamp_Highlights.glsl", "Anime4K_Clamp_Highlights.glsl",
      "a2a9bf7fbc1d75d09660ca2e701e4d7fb0cf5457b94da47e1825032fa2b3671a");
  private static final ShaderFile A4K_RESTORE_M = anime4k("Restore/Anime4K_Restore_CNN_M.glsl", "Anime4K_Restore_CNN_M.glsl",
      "67ea3ed26539e8de3b7d307688535d2ff17e8d147e11dda0247da7770dbecf41");
  private static final ShaderFile A4K_RESTORE_VL = anime4k("Restore/Anime4K_Restore_CNN_VL.glsl", "Anime4K_Restore_CNN_VL.glsl",
      "35036722733305cd4d4e57660b883bbe2569ba2914033c254327107d7b77e35e");
  private static final ShaderFile A4K_RESTORE_SOFT_M = anime4k("Restore/Anime4K_Restore_CNN_Soft_M.glsl", "Anime4K_Restore_CNN_Soft_M.glsl",
      "a78a2c76898e08e09e442a9628c64208c26e8e15789649b8755223f009794c02");
  private static final ShaderFile A4K_RESTORE_SOFT_VL = anime4k("Restore/Anime4K_Restore_CNN_Soft_VL.glsl", "Anime4K_Restore_CNN_Soft_VL.glsl",
      "094334b0e20c1a201fe4941c7c68de72451e5aee9efb5524d7fb82b12dca64b9");
  private static final ShaderFile A4K_UPSCALE_S = anime4k("Upscale/Anime4K_Upscale_CNN_x2_S.glsl", "Anime4K_Upscale_CNN_x2_S.glsl",
      "4c53ec2e287908f7ee7bcb266b0170421626d663576468b7d7dafc62962649a4");
  private static final ShaderFile A4K_UPSCALE_M = anime4k("Upscale/Anime4K_Upscale_CNN_x2_M.glsl", "Anime4K_Upscale_CNN_x2_M.glsl",
      "716e02098a68f0d648761f2b96b4dd139e1cb09b174bb369fca3aa34328fff7e");
  private static final ShaderFile A4K_UPSCALE_VL = anime4k("Upscale/Anime4K_Upscale_CNN_x2_VL.glsl", "Anime4K_Upscale_CNN_x2_VL.glsl",
      "5638fe31c37c151a3443fea3451a3ef91af073f4dbb9615f6c0d1e29db11493d");
  private static final ShaderFile A4K_DENOISE_M = anime4k("Upscale+Denoise/Anime4K_Upscale_Denoise_CNN_x2_M.glsl", "Anime4K_Upscale_Denoise_CNN_x2_M.glsl",
      "8c72b042e2301fe66a45c3089720459148e2504cd72af16f9c0d5017ff14181e");
  private static final ShaderFile A4K_DENOISE_VL = anime4k("Upscale+Denoise/Anime4K_Upscale_Denoise_CNN_x2_VL.glsl", "Anime4K_Upscale_Denoise_CNN_x2_VL.glsl",
      "359c48fe5a317fbc6b706ce368401eef496e84ed98abac7a43efebca2b65d79b");
  private static final ShaderFile A4K_DOWN_X2 = anime4k("Upscale/Anime4K_AutoDownscalePre_x2.glsl", "Anime4K_AutoDownscalePre_x2.glsl",
      "8c58291740146bd766a4d73f132775a797fe80f7d07919b5d767e27a5dc85656");
  private static final ShaderFile A4K_DOWN_X4 = anime4k("Upscale/Anime4K_AutoDownscalePre_x4.glsl", "Anime4K_AutoDownscalePre_x4.glsl",
      "5af62d8cd844916dc1126613e13bad3beab195787f93a71200b47c6ec78f2e41");
  private static final ShaderFile FSRCNNX_8 = fsrcnnx("FSRCNNX_x2_8-0-4-1.glsl", "e800dbc5c1c95185cc82216c597724533ff5f2880179f256eef600f03e8dc2ae");
  private static final ShaderFile FSRCNNX_16 = fsrcnnx("FSRCNNX_x2_16-0-4-1.glsl", "d5a24a271e5d9a3f7f7a053b150c460a44c25b3cf7f770857d57cc3a2e1c9965");
  private static final ShaderFile NVSCALER = new ShaderFile("NVScaler.glsl", NVSCALER_URL,
      "cd897c1f1cce62dbb62a145a8398f781f94cc2421306cbb0005b075e9c385c78", null);
  private static final ShaderFile ARTCNN_C4F32 = new ShaderFile("ArtCNN_C4F32.glsl", ARTCNN_BASE + "ArtCNN_C4F32.glsl",
      "f773bce6cf5fe7e5e5d599a695edd40df5cd7a20c3d08c4d164d07591d5bead3", null);
  private static final ShaderFile ARTCNN_C4F32_DS = new ShaderFile("ArtCNN_C4F32_DS.glsl", ARTCNN_BASE + "ArtCNN_C4F32_DS.glsl",
      "a04c9cba6fbb8e6db9239d61848390208aedf8e348ef116e12174c803d22077e", null);
  private static final ShaderFile ARTCNN_C4F16 = new ShaderFile("ArtCNN_C4F16.glsl", ARTCNN_BASE + "ArtCNN_C4F16.glsl",
      "03d0b3d31cb82c898a94a46663021a3e8f02c5a21d69c5cfdf0208de4bfd453e", null);
  private static final ShaderFile ADAPTIVE_SHARPEN = new ShaderFile("adaptive-sharpen.glsl", ADAPTIVE_SHARPEN_URL,
      "827fb3d662ac9a91b4075e9117fe6e1dbc1c06d85959ba719cdb954dfb7fb8e4", null);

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
      if (!isValid(dir.resolve(f.filename()), f)) return false;
    }
    return true;
  }

  /** True when the file exists and (for downloaded shaders) still matches its pinned SHA-256. */
  private static boolean isValid(Path p, ShaderFile f) {
    try {
      if (!Files.isRegularFile(p) || Files.size(p) < 64) return false;
      if (f.embeddedContent() != null) return true;
      return f.sha256() != null && f.sha256().equals(CloudStreamRepos.sha256Hex(Files.readAllBytes(p)));
    } catch (IOException ex) {
      return false;
    }
  }

  /** Downloads (or writes built-in) all GLSL shader files needed by {@code preset}. */
  static void downloadPreset(Path configDir, Preset preset) throws IOException {
    if (preset == null || preset.isBypass()) return;
    Path dir = shadersDir(configDir);
    Files.createDirectories(dir);
    for (ShaderFile f : preset.files()) {
      Path target = dir.resolve(f.filename());
      if (f.embeddedContent() != null) {
        if (!Files.isRegularFile(target) || !Files.readString(target, StandardCharsets.UTF_8).equals(f.embeddedContent())) {
          Files.writeString(target, f.embeddedContent(), StandardCharsets.UTF_8);
        }
        continue;
      }
      if (isValid(target, f)) continue;
      byte[] raw = StremioAddons.fetchBytes(f.url(), "text/plain, */*", MAX_SHADER_BYTES);
      if (raw.length < 64) throw new IOException("Shader download looks empty: " + f.filename());
      String actual = CloudStreamRepos.sha256Hex(raw);
      if (!actual.equals(f.sha256())) {
        throw new IOException("Shader " + f.filename() + " does not match its pinned SHA-256 (got " + actual + ")");
      }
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
