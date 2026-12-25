package app.cosmistream;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * ffmpeg for Windows, which has none: yt-dlp's own FFmpeg builds (github.com/yt-dlp/FFmpeg-Builds, GPL, the
 * builds yt-dlp recommends), checked against the release's checksums.sha256, of which only ffmpeg.exe and
 * ffprobe.exe are kept, in CosmiStream's bin folder next to yt-dlp.exe. Started by itself when ffmpeg is missing
 * (never in the Libre edition, which installs no binaries); GNU/Linux and macOS use the system's ffmpeg.
 */
final class FfmpegInstaller {
  private FfmpegInstaller() {}

  private static final String BASE = "https://github.com/yt-dlp/FFmpeg-Builds/releases/latest/download/";
  private static final long MAX_ZIP = 400L * 1024 * 1024;

  /** Latest progress text while an install runs ("" when idle), for the Settings row. */
  static volatile String status = "";
  private static volatile boolean running;
  private static volatile String lastError;

  /** True where CosmiStream installs ffmpeg itself (Windows x64 / ARM64, not Libre). */
  static boolean supported() {
    return Platform.isWindows() && !Libre.ENABLED && asset() != null;
  }

  static boolean running() { return running; }

  static String lastError() { return lastError; }

  private static String asset() {
    String a = Platform.arch();
    if ("x86_64".equals(a)) return "ffmpeg-master-latest-win64-gpl.zip";
    if ("arm64".equals(a)) return "ffmpeg-master-latest-winarm64-gpl.zip";
    return null;
  }

  /** Where the installed ffmpeg.exe lives (null before {@link YtDlp#init}). */
  static Path installedFfmpeg() {
    Path yt = YtDlp.installedBinary();
    return yt == null ? null : yt.resolveSibling(Platform.isWindows() ? "ffmpeg.exe" : "ffmpeg");
  }

  /**
   * Installs in the background when this system needs it and ffmpeg is missing; {@code done} runs (on this
   * background thread) after a successful install.
   */
  static void ensureInBackground(Runnable done) {
    if (!supported() || running || YtDlp.ffmpegAvailable()) return;
    Thread t = new Thread(() -> {
      try {
        install(s -> status = s);
        if (done != null) done.run();
      } catch (IOException ex) {
        lastError = ex.getMessage();
        System.err.println("ffmpeg install failed: " + ex.getMessage());
      }
    }, "cosmistream-ffmpeg-install");
    t.setDaemon(true);
    t.start();
  }

  /** Downloads, verifies and installs ffmpeg.exe + ffprobe.exe. Blocking. */
  static synchronized void install(Consumer<String> progress) throws IOException {
    if (!supported()) throw new IOException("ffmpeg is installed by CosmiStream only on Windows");
    Path target = installedFfmpeg();
    if (target == null) throw new IOException("Not initialised");
    running = true;
    lastError = null;
    Path dir = target.getParent();
    Path zip = null;
    try {
      Files.createDirectories(dir);
      HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
          .connectTimeout(Duration.ofSeconds(20)).build();
      String asset = asset();
      progress.accept("Fetching checksums…");
      String expected = null;
      String sums = new String(get(http, BASE + "checksums.sha256").readNBytes(1024 * 1024), StandardCharsets.UTF_8);
      for (String line : sums.split("\\R")) {
        String[] p = line.trim().split("\\s+");
        if (p.length == 2 && p[1].replace("*", "").equals(asset) && p[0].matches("[0-9a-fA-F]{64}")) {
          expected = p[0].toLowerCase(Locale.ROOT);
        }
      }
      if (expected == null) throw new IOException("The release has no checksum for " + asset);

      // Stream to disk (about 200 MB), hashing as it goes.
      zip = Files.createTempFile(dir, ".ffmpeg-", ".zip");
      MessageDigest sha;
      try {
        sha = MessageDigest.getInstance("SHA-256");
      } catch (NoSuchAlgorithmException e) {
        throw new IOException("SHA-256 unavailable");
      }
      HttpResponse<InputStream> resp = send(http, BASE + asset);
      long total = resp.headers().firstValueAsLong("Content-Length").orElse(-1);
      long done = 0;
      int lastPct = -1;
      try (InputStream in = resp.body(); OutputStream out = Files.newOutputStream(zip)) {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) {
          out.write(buf, 0, n);
          sha.update(buf, 0, n);
          done += n;
          if (done > MAX_ZIP) throw new IOException("Download too large");
          int pct = total > 0 ? (int) (done * 100 / total) : -1;
          if (pct != lastPct) {
            lastPct = pct;
            progress.accept(pct >= 0 ? "Downloading ffmpeg… " + pct + "%" : "Downloading ffmpeg… " + (done >> 20) + " MB");
          }
        }
      }
      if (!HexFormat.of().formatHex(sha.digest()).equals(expected)) {
        throw new IOException("Checksum mismatch: the download was not installed");
      }

      progress.accept("Installing ffmpeg…");
      boolean gotFfmpeg = false;
      try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(zip))) {
        ZipEntry e;
        while ((e = zin.getNextEntry()) != null) {
          String name = e.getName().replace('\\', '/');
          String file = name.substring(name.lastIndexOf('/') + 1);
          if (e.isDirectory() || !name.contains("/bin/") || !(file.equals("ffmpeg.exe") || file.equals("ffprobe.exe"))) continue;
          Path tmp = Files.createTempFile(dir, "." + file + "-", ".tmp");
          try {
            Files.copy(zin, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
          } finally {
            Files.deleteIfExists(tmp);
          }
          if (file.equals("ffmpeg.exe")) gotFfmpeg = true;
        }
      }
      if (!gotFfmpeg) throw new IOException("ffmpeg.exe wasn't in the download");
      progress.accept("");
    } catch (IOException ex) {
      progress.accept("");
      throw ex;
    } finally {
      if (zip != null) Files.deleteIfExists(zip);
      running = false;
    }
  }

  private static InputStream get(HttpClient http, String url) throws IOException {
    return send(http, url).body();
  }

  private static HttpResponse<InputStream> send(HttpClient http, String url) throws IOException {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(20))
        .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION).GET().build();
    try {
      HttpResponse<InputStream> r = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
      if (r.statusCode() / 100 != 2) {
        r.body().close();
        throw new IOException("HTTP " + r.statusCode() + " for " + url);
      }
      return r;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
  }
}
