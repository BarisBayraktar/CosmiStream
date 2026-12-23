package app.cosmistream;

import java.awt.Desktop;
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
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.EnumSet;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-contained HTTPS auto-update client for CosmiStream Desktop (AppImage & Flatpak).
 * Queries CodeFloe (Forgejo) / GitHub Releases API, compares SemVer, downloads matching
 * assets over HTTPS, and supports atomic AppImage replacement.
 */
final class AutoUpdateClient {
  static final String CURRENT_VERSION = "0.3.6";
  static final String RELEASES_API_URL =
      // Newest release first, pre-releases included (/releases/latest skips them). With limit=1 the first
      // tag_name and asset URLs in the response all belong to that one release.
      "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases?limit=1";
  static final String RELEASES_PAGE_URL =
      "https://codefloe.com/BarisBayraktar/CosmiStream/releases";

  private static final long MAX_JSON_BYTES = 2L * 1024L * 1024L;
  private static final long MAX_PACKAGE_BYTES = 350L * 1024L * 1024L;

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(12))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();

  record UpdateInfo(
      boolean updateAvailable,
      String latestVersion,
      String title,
      String notes,
      String releaseUrl,
      String assetName,
      String assetDownloadUrl,
      String errorMessage
  ) {
    static UpdateInfo upToDate() {
      return new UpdateInfo(false, CURRENT_VERSION, "", "", RELEASES_PAGE_URL, null, null, null);
    }

    static UpdateInfo failed(String error) {
      return new UpdateInfo(false, CURRENT_VERSION, "", "", RELEASES_PAGE_URL, null, null, error);
    }
  }

  enum PackageMode { APPIMAGE, FLATPAK, STANDALONE }

  static PackageMode detectMode() {
    String appImage = System.getenv("APPIMAGE");
    if (appImage != null && !appImage.isBlank()) {
      return PackageMode.APPIMAGE;
    }
    String flatpak = System.getenv("FLATPAK_ID");
    if (flatpak != null && !flatpak.isBlank()) {
      return PackageMode.FLATPAK;
    }
    return PackageMode.STANDALONE;
  }

  static UpdateInfo checkLatest() {
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(RELEASES_API_URL))
          .timeout(Duration.ofSeconds(20))
          .header("Accept", "application/json")
          .header("User-Agent", "CosmiStream/" + CURRENT_VERSION)
          .GET()
          .build();
      HttpResponse<InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
      int status = res.statusCode();
      byte[] bytes = readBounded(res.body(), MAX_JSON_BYTES);
      if (status == 404) {
        return UpdateInfo.upToDate();
      }
      if (status < 200 || status > 299) {
        return UpdateInfo.failed("Update server returned HTTP " + status);
      }
      String json = new String(bytes, StandardCharsets.UTF_8);
      Object parsed = Json.parse(json, (int) MAX_JSON_BYTES);
      java.util.Map<String, Object> rel = parsed instanceof java.util.List<?> arr && !arr.isEmpty()
          ? Json.obj(arr.get(0)) : Json.obj(parsed);
      if (rel == null) return UpdateInfo.upToDate();
      String tag = Json.str(rel, "tag_name");
      if (tag == null || tag.isBlank()) {
        return UpdateInfo.upToDate();
      }
      String latest = tag.replaceFirst("^[vV]", "");
      if (!isNewer(CURRENT_VERSION, latest)) {
        return UpdateInfo.upToDate();
      }
      String title = Json.str(rel, "name");
      String notes = Json.str(rel, "body");
      String htmlUrl = Json.str(rel, "html_url");
      if (!isAllowedUpdateUrl(htmlUrl)) {
        htmlUrl = RELEASES_PAGE_URL;
      }

      PackageMode mode = detectMode();
      String ext = (mode == PackageMode.FLATPAK) ? ".flatpak" : ".AppImage";
      String[] asset = findAssetByExtension(rel, ext);

      return new UpdateInfo(
          true,
          latest,
          title != null ? title : tag,
          notes != null ? notes : "",
          htmlUrl,
          asset != null ? asset[0] : null,
          asset != null ? asset[1] : null,
          null
      );
    } catch (Exception ex) {
      return UpdateInfo.failed(ex.getMessage() != null ? ex.getMessage() : "Network error");
    }
  }

  static Path downloadUpdate(
      String downloadUrl,
      Path destination,
      BiConsumer<Long, Long> progress
  ) throws IOException, InterruptedException {
    return downloadUpdate(downloadUrl, destination, progress, () -> false);
  }

  private static boolean isAllowedUpdateUrl(String url) {
    if (url == null || !url.startsWith("https://")) return false;
    try {
      String h = URI.create(url).getHost();
      if (h == null) return false;
      String hl = h.toLowerCase(java.util.Locale.ROOT);
      return hl.equals("codefloe.com") || hl.endsWith(".codefloe.com")
          || hl.equals("github.com") || hl.equals("objects.githubusercontent.com")
          || hl.equals("release-assets.githubusercontent.com");
    } catch (Exception e) {
      return false;
    }
  }

  static Path downloadUpdate(
      String downloadUrl,
      Path destination,
      BiConsumer<Long, Long> progress,
      java.util.function.BooleanSupplier cancelled
  ) throws IOException, InterruptedException {
    if (!isAllowedUpdateUrl(downloadUrl)) {
      throw new IllegalArgumentException("Update download URL must be a trusted HTTPS release host");
    }
    HttpRequest req = HttpRequest.newBuilder(URI.create(downloadUrl))
        .timeout(Duration.ofSeconds(30))
        .header("User-Agent", "CosmiStream-Updater/" + CURRENT_VERSION)
        .GET()
        .build();
    HttpResponse<InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
    if (res.statusCode() < 200 || res.statusCode() > 299) {
      try (InputStream ignored = res.body()) {} catch (IOException ignored) {}
      throw new IOException("Download failed with HTTP " + res.statusCode());
    }
    if (!isAllowedUpdateUrl(res.uri().toString())) {
      try (InputStream ignored = res.body()) {} catch (IOException ignored) {}
      throw new IOException("Refusing untrusted redirect host: " + res.uri().getHost());
    }
    long total = res.headers().firstValueAsLong("Content-Length").orElse(-1L);
    if (total > MAX_PACKAGE_BYTES) {
      try (InputStream ignored = res.body()) {} catch (IOException ignored) {}
      throw new IOException("Update archive exceeds maximum size limit");
    }
    if (destination.getParent() != null) {
      Files.createDirectories(destination.getParent());
    }
    Path tmp = Files.createTempFile(destination.getParent(), destination.getFileName().toString() + "-", ".part");
    long deadline = System.currentTimeMillis() + Duration.ofMinutes(10).toMillis();
    boolean moved = false;
    try {
      try (InputStream in = res.body(); OutputStream out = Files.newOutputStream(tmp)) {
        byte[] buf = new byte[16384];
        long copied = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
          if (cancelled != null && cancelled.getAsBoolean()) {
            throw new InterruptedException("Download cancelled");
          }
          if (System.currentTimeMillis() > deadline) {
            throw new IOException("Update download timed out");
          }
          copied += n;
          if (copied > MAX_PACKAGE_BYTES) {
            throw new IOException("Update archive exceeded maximum size limit");
          }
          out.write(buf, 0, n);
          if (progress != null) {
            progress.accept(copied, total);
          }
        }
        if (total > 0 && copied != total) {
          throw new IOException("Update download truncated (" + copied + " / " + total + " bytes)");
        }
        if (copied == 0) {
          throw new IOException("Update download was empty");
        }
      }

      if (destination.getFileName().toString().endsWith(".AppImage")) {
        try {
          Files.setPosixFilePermissions(tmp, EnumSet.of(
              PosixFilePermission.OWNER_READ,
              PosixFilePermission.OWNER_WRITE,
              PosixFilePermission.OWNER_EXECUTE,
              PosixFilePermission.GROUP_READ,
              PosixFilePermission.GROUP_EXECUTE,
              PosixFilePermission.OTHERS_READ,
              PosixFilePermission.OTHERS_EXECUTE
          ));
        } catch (UnsupportedOperationException ignored) {}
      }

      try {
        Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
        Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING);
      }
      moved = true;
      return destination;
    } finally {
      if (!moved) {
        try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
      }
    }
  }

  /**
   * Automatically installs a downloaded {@code .flatpak} bundle for the current user. Inside the
   * Flatpak sandbox this runs on the host via {@code flatpak-spawn --host}.
   */
  static void installFlatpak(Path bundle) throws IOException, InterruptedException {
    String path = bundle.toAbsolutePath().toString();
    java.util.List<String> cmd = detectMode() == PackageMode.FLATPAK
        ? java.util.List.of("flatpak-spawn", "--host", "flatpak", "install", "--user", "--or-update", "-y", "--noninteractive", path)
        : java.util.List.of("flatpak", "install", "--user", "--or-update", "-y", "--noninteractive", path);
    Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
    var outBuf = new java.io.ByteArrayOutputStream();
    Thread reader = new Thread(() -> {
      try (InputStream in = p.getInputStream()) {
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) >= 0) {
          if (outBuf.size() < 64 * 1024) outBuf.write(b, 0, n);
        }
      } catch (IOException ignored) {}
    }, "cosmistream-flatpak-install");
    reader.setDaemon(true);
    reader.start();
    try {
      if (!p.waitFor(10, java.util.concurrent.TimeUnit.MINUTES)) {
        p.destroyForcibly();
        throw new IOException("Flatpak installation timed out after 10 minutes");
      }
      reader.join(1000);
      int code = p.exitValue();
      if (code != 0) {
        String output = outBuf.toString(StandardCharsets.UTF_8).trim();
        String detail = output.isEmpty() ? ("exit code " + code) : output;
        if (detail.length() > 400) detail = detail.substring(detail.length() - 400);
        throw new IOException(detail);
      }
    } finally {
      if (p.isAlive()) p.destroyForcibly();
    }
  }

  /** Launches the newly installed AppImage or Flatpak and returns without waiting. */
  static void relaunch(PackageMode mode, Path target) throws IOException {
    ProcessBuilder pb;
    if (mode == PackageMode.FLATPAK) {
      String appId = System.getenv("FLATPAK_ID");
      if (appId == null || appId.isBlank()) appId = "app.cosmistream.CosmiStream";
      pb = new ProcessBuilder("flatpak-spawn", "--host", "flatpak", "run", appId);
    } else if (target != null && target.getFileName().toString().endsWith(".AppImage")) {
      pb = new ProcessBuilder(target.toAbsolutePath().toString());
    } else {
      pb = new ProcessBuilder("flatpak", "run", "app.cosmistream.CosmiStream");
    }
    pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  /** Opens a local file (e.g. a {@code .flatpak} bundle in Software Center / Discover). */
  static boolean openFile(Path file) {
    try {
      new ProcessBuilder("xdg-open", file.toAbsolutePath().toString())
          .redirectOutput(ProcessBuilder.Redirect.DISCARD)
          .redirectError(ProcessBuilder.Redirect.DISCARD)
          .start();
      return true;
    } catch (IOException ignored) {
      return false;
    }
  }

  static void openUrl(String url) {
    if (url == null || !url.startsWith("https://")) return;
    try {
      if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI.create(url));
        return;
      }
    } catch (Exception ignored) {}
    try {
      new ProcessBuilder("xdg-open", url)
          .redirectOutput(ProcessBuilder.Redirect.DISCARD)
          .redirectError(ProcessBuilder.Redirect.DISCARD)
          .start();
    } catch (IOException ignored) {}
  }

  /** SemVer 2.0 precedence, including pre-release identifiers (0.1.0-alpha < 0.1.0-alpha.1 < 0.1.0). */
  static boolean isNewer(String current, String candidate) {
    Matcher a = semVer(current);
    Matcher b = semVer(candidate);
    if (a == null || b == null) return false;
    for (int i = 1; i <= 3; i++) {
      int c = Long.compare(Long.parseLong(b.group(i)), Long.parseLong(a.group(i)));
      if (c != 0) return c > 0;
    }
    String pa = a.group(4), pb = b.group(4);
    if (pa == null || pb == null) return pa != null && pb == null; // a release beats its pre-releases
    String[] x = pb.split("\\."), y = pa.split("\\.");
    for (int i = 0; i < Math.min(x.length, y.length); i++) {
      boolean nx = x[i].matches("\\d+"), ny = y[i].matches("\\d+");
      int c = nx && ny ? Long.compare(Long.parseLong(x[i]), Long.parseLong(y[i]))
          : nx ? -1 : ny ? 1 : x[i].compareTo(y[i]);
      if (c != 0) return c > 0;
    }
    return x.length > y.length;
  }

  private static Matcher semVer(String raw) {
    if (raw == null) return null;
    Matcher m = Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z.-]+))?$").matcher(raw.trim());
    return m.matches() ? m : null;
  }

  private static String[] findAssetByExtension(java.util.Map<String, Object> rel, String ext) {
    java.util.List<Object> assets = Json.arr(rel.get("assets"));
    if (assets == null) return null;
    String extLower = ext.toLowerCase(java.util.Locale.ROOT);
    for (Object o : assets) {
      java.util.Map<String, Object> a = Json.obj(o);
      if (a == null) continue;
      String url = Json.str(a, "browser_download_url");
      if (!isAllowedUpdateUrl(url)) continue;
      String rawName = Json.str(a, "name");
      int slash = url.lastIndexOf('/');
      String fallbackName = slash >= 0 ? url.substring(slash + 1) : ("CosmiStream" + ext);
      String name = (rawName != null && !rawName.isBlank()) ? rawName : fallbackName;
      if (url.toLowerCase(java.util.Locale.ROOT).endsWith(extLower) || name.toLowerCase(java.util.Locale.ROOT).endsWith(extLower)) {
        String safeName = name.replaceAll("[^A-Za-z0-9._-]", "_");
        return new String[]{safeName, url};
      }
    }
    return null;
  }

  private static byte[] readBounded(InputStream in, long maxBytes) throws IOException {
    try (in; var out = new java.io.ByteArrayOutputStream()) {
      byte[] buf = new byte[8192];
      long total = 0;
      int n;
      while ((n = in.read(buf)) >= 0) {
        total += n;
        if (total > maxBytes) {
          throw new IOException("Response exceeded limit");
        }
        out.write(buf, 0, n);
      }
      return out.toByteArray();
    }
  }
}
