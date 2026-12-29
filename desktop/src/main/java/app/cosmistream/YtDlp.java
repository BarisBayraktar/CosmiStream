package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs the user's <a href="https://github.com/yt-dlp/yt-dlp">yt-dlp</a> (from PATH, or the official standalone binary
 * the user chose to install into the config dir) without a shell: every argument is passed as-is, user text is never
 * parsed as an option (search terms carry a {@code ytsearchN:} prefix, URLs follow {@code --}), and the user's own
 * yt-dlp config is ignored so output stays parseable. All calls block; run them off the EDT.
 */
final class YtDlp {
  static final String RELEASE_BASE = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/";
  private static volatile Path configBin;
  private static volatile String cachedExe;
  private static volatile long cachedAt;

  private YtDlp() {}

  /** Where an installed standalone binary lives ({@code <config>/bin/yt-dlp}, {@code yt-dlp.exe} on Windows). */
  static void init(Path configDir) {
    configBin = configDir.resolve("bin").resolve(Platform.isWindows() ? "yt-dlp.exe" : "yt-dlp");
  }

  /**
   * The release file for this system: the self-contained builds (no Python needed) where yt-dlp publishes one
   * (Windows, macOS, GNU/Linux x86_64 / arm64), else the zipapp, which needs python3 (BSD, GNU/Hurd, others).
   */
  static String releaseAsset() {
    if (Platform.isWindows()) return "arm64".equals(Platform.arch()) ? "yt-dlp_arm64.exe" : "yt-dlp.exe";
    if (Platform.isMac()) return "yt-dlp_macos";
    if (Platform.OS == Platform.Os.LINUX) {
      if ("x86_64".equals(Platform.arch())) return "yt-dlp_linux";
      if ("arm64".equals(Platform.arch())) return "yt-dlp_linux_aarch64";
    }
    return "yt-dlp";
  }

  /** True when {@link #releaseAsset} is the Python zipapp (python3 must be installed). */
  static boolean needsPython() { return "yt-dlp".equals(releaseAsset()); }

  static Path installedBinary() { return configBin; }

  /** The yt-dlp executable (config-dir binary first, then PATH), or null. Cached for 30 s. */
  static String executable() {
    long now = System.currentTimeMillis();
    if (now - cachedAt < 30_000) return cachedExe;
    String found = null;
    Path bin = configBin;
    if (bin != null && Files.isRegularFile(bin) && Files.isExecutable(bin)) found = bin.toString();
    if (found == null) found = onPath("yt-dlp");
    cachedExe = found;
    cachedAt = now;
    return found;
  }

  static void invalidate() { cachedAt = 0; }

  static boolean available() { return executable() != null; }

  /** ffmpeg on PATH, or the copy CosmiStream installed next to yt-dlp (Windows). */
  static boolean ffmpegAvailable() { return onPath("ffmpeg") != null || installedFfmpegDir() != null; }

  /** The folder of the ffmpeg CosmiStream installed, when there is one and no ffmpeg on PATH. */
  static Path installedFfmpegDir() {
    Path f = FfmpegInstaller.installedFfmpeg();
    return f != null && Files.isRegularFile(f) ? f.getParent() : null;
  }

  /** True inside a Flatpak sandbox (its bundled mpv has no ytdl hook, the host's yt-dlp isn't visible). */
  static boolean inFlatpak() {
    return System.getenv("FLATPAK_ID") != null || Files.exists(Paths.get("/.flatpak-info"));
  }

  /** A short hint for when yt-dlp is missing. */
  static String installHint() {
    return inFlatpak()
        ? "YouTube needs yt-dlp. The Flatpak can't use a yt-dlp installed on the host; install the official yt-dlp "
            + "binary from Settings › YouTube (it is downloaded from the yt-dlp GitHub releases and checksum-verified)."
        : "YouTube needs yt-dlp. Install it with your package manager (e.g. \"sudo apt install yt-dlp\", "
            + "\"sudo dnf install yt-dlp\", \"sudo pacman -S yt-dlp\") or install the official binary from Settings › YouTube.";
  }

  static String onPath(String name) { return Platform.which(name); }

  /** Builds the full command line: executable, fixed safety options, then {@code args}. */
  static List<String> command(List<String> args) throws IOException {
    String exe = executable();
    if (exe == null) throw new IOException(installHint());
    List<String> cmd = new ArrayList<>();
    cmd.add(exe);
    cmd.add("--ignore-config");
    cmd.add("--no-warnings");
    cmd.add("--no-cookies-from-browser");
    Path ff = onPath("ffmpeg") == null ? installedFfmpegDir() : null;
    if (ff != null) {
      cmd.add("--ffmpeg-location");
      cmd.add(ff.toString());
    }
    cmd.addAll(args);
    return cmd;
  }

  /** Runs yt-dlp and returns its stdout (capped at {@code maxBytes}); a non-zero exit becomes an IOException. */
  static String run(List<String> args, int timeoutSec, int maxBytes) throws IOException {
    ProcessBuilder pb = new ProcessBuilder(command(args));
    Process p = pb.start();
    p.getOutputStream().close();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    Thread errPump = new Thread(() -> {
      try (InputStream in = p.getErrorStream()) {
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) >= 0) {
          synchronized (err) {
            if (err.size() < 64 * 1024) err.write(b, 0, n);
          }
        }
      } catch (IOException ignored) {
        // process ended
      }
    }, "cosmistream-ytdlp-stderr");
    errPump.setDaemon(true);
    errPump.start();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Thread killer = new Thread(() -> {
      try {
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
          p.descendants().forEach(ProcessHandle::destroyForcibly);
          p.destroyForcibly();
        }
      } catch (InterruptedException ignored) {
        p.destroyForcibly();
      }
    }, "cosmistream-ytdlp-timeout");
    killer.setDaemon(true);
    killer.start();
    try (InputStream in = p.getInputStream()) {
      byte[] b = new byte[16384];
      int n;
      while ((n = in.read(b)) >= 0) {
        if (out.size() + n > maxBytes) {
          p.destroyForcibly();
          throw new IOException("yt-dlp output too large");
        }
        out.write(b, 0, n);
      }
    }
    int code;
    try {
      code = p.waitFor();
      errPump.join(2000);
    } catch (InterruptedException ex) {
      p.destroyForcibly();
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
    if (code != 0) {
      String e;
      synchronized (err) { e = err.toString(StandardCharsets.UTF_8); }
      throw new IOException(errorLine(e, code));
    }
    return out.toString(StandardCharsets.UTF_8);
  }

  /** The most useful line of yt-dlp's stderr ("ERROR: ..."), shortened. */
  static String errorLine(String stderr, int code) {
    String best = null;
    for (String l : stderr.split("\\R")) {
      if (l.startsWith("ERROR:")) best = l.substring(6).trim();
      else if (best == null && !l.isBlank()) best = l.trim();
    }
    if (best == null) best = "yt-dlp failed (exit " + code + ")";
    best = best.replaceFirst("^\\[[^\\]]+\\]\\s*[A-Za-z0-9_-]*:\\s*", "");
    return best.length() > 240 ? best.substring(0, 240) + "…" : best;
  }

  static Map<String, Object> json(String text) throws IOException {
    try {
      Map<String, Object> m = Json.obj(Json.parse(text.trim(), 32 * 1024 * 1024));
      if (m == null) throw new IOException("Unexpected yt-dlp output");
      return m;
    } catch (Json.ParseException ex) {
      throw new IOException("Unreadable yt-dlp output: " + ex.getMessage());
    }
  }

  static List<Map<String, Object>> jsonLines(String text) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (String l : text.split("\\R")) {
      if (l.isBlank()) continue;
      try {
        Map<String, Object> m = Json.obj(Json.parse(l, 8 * 1024 * 1024));
        if (m != null) out.add(m);
      } catch (Json.ParseException ignored) {
        // not a JSON line
      }
    }
    return out;
  }

  /** {@code yt-dlp --version}, or null. */
  static String version() {
    try {
      return run(List.of("--version"), 20, 4096).trim();
    } catch (IOException ex) {
      return null;
    }
  }

  // ---- installing the official standalone binary ------------------------------------------------------

  /**
   * Downloads the official yt-dlp for this system ({@link #releaseAsset}) from the latest GitHub release into
   * {@code <config>/bin/yt-dlp}, verified against the release's {@code SHA2-256SUMS}; owner-only permissions.
   * Returns the installed version.
   *
   * <p>Not verified: {@code SHA2-256SUMS.sig}. yt-dlp signs it with an OpenPGP (GnuPG) key; checking that needs an
   * OpenPGP implementation (packet parsing, v4 signature trailers, key import), which the JDK lacks and this app
   * doesn't bundle (no BouncyCastle, and no gpg in the Flatpak). The checksum therefore only proves the binary matches
   * what the same GitHub release (over HTTPS) lists, not that the yt-dlp maintainers signed it.
   */
  static String installOfficial(java.util.function.Consumer<String> progress) throws IOException {
    Path target = configBin;
    if (target == null) throw new IOException("Not initialised");
    HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15)).build();
    String asset = releaseAsset();
    progress.accept("Fetching checksums…");
    String sums = new String(get(http, RELEASE_BASE + "SHA2-256SUMS", 1024 * 1024), StandardCharsets.UTF_8);
    String expected = null;
    for (String line : sums.split("\\R")) {
      String[] parts = line.trim().split("\\s+");
      if (parts.length == 2 && parts[1].replace("*", "").equals(asset) && parts[0].matches("[0-9a-fA-F]{64}")) {
        expected = parts[0].toLowerCase(Locale.ROOT);
      }
    }
    if (expected == null) throw new IOException("The release has no checksum for " + asset);
    progress.accept("Downloading " + asset + "…");
    byte[] bin = get(http, RELEASE_BASE + asset, 80 * 1024 * 1024);
    String actual;
    try {
      actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bin));
    } catch (NoSuchAlgorithmException ex) {
      throw new IOException("SHA-256 unavailable");
    }
    if (!actual.equals(expected)) throw new IOException("Checksum mismatch: the download was not installed");
    Path dir = target.getParent();
    Files.createDirectories(dir);
    Path tmp;
    try {
      tmp = Files.createTempFile(dir, ".yt-dlp-", ".tmp", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    } catch (UnsupportedOperationException ex) {
      tmp = Files.createTempFile(dir, ".yt-dlp-", ".tmp");
    }
    try {
      Files.write(tmp, bin);
      try {
        Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rwx------"));
      } catch (UnsupportedOperationException ignored) {
        // non-POSIX file system
      }
      Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(tmp);
    }
    invalidate();
    progress.accept("Checking…");
    String v = version();
    if (v == null) {
      throw new IOException(needsPython()
          ? "Installed, but it doesn't run here (this yt-dlp build needs python3 on PATH)"
          : "Installed, but it doesn't run here");
    }
    return v;
  }

  private static byte[] get(HttpClient http, String url, int max) throws IOException {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(120))
        .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION).GET().build();
    try {
      HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
      if (resp.statusCode() / 100 != 2) throw new IOException("HTTP " + resp.statusCode() + " for " + url);
      try (InputStream in = resp.body()) {
        byte[] b = in.readNBytes(max + 1);
        if (b.length > max) throw new IOException("Download too large");
        return b;
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
  }
}
