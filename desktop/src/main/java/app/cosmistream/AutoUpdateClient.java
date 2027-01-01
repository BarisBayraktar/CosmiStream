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
  static final String CURRENT_VERSION = "0.7.10";
  static final String RELEASES_API_URL =
      // Newest release first, pre-releases included (/releases/latest skips them). The update is the first one; the
      // older ones are only read for their notes (What's new since the installed version).
      "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases?limit=10";
  static final String RELEASES_PAGE_URL =
      "https://codefloe.com/BarisBayraktar/CosmiStream/releases";

  private static final long MAX_JSON_BYTES = 2L * 1024L * 1024L;
  private static final long MAX_SUMS_BYTES = 256L * 1024L;

  /** Release path prefix every asset URL must live under (CodeFloe and the GitHub mirror). */
  static final String RELEASE_DOWNLOAD_PATH = "/BarisBayraktar/CosmiStream/releases/download/";

  /**
   * Ed25519 release-signing public key (X.509 SubjectPublicKeyInfo, base64). Releases ship {@code SHA256SUMS}
   * ({@code sha256sum} format) and {@code SHA256SUMS.sig} (base64 of the raw 64-byte signature over the exact
   * {@code SHA256SUMS} bytes). An update is only installed when the signature verifies and the downloaded file's
   * SHA-256 matches its line.
   */
  static final String RELEASE_SIGNING_KEY = "MCowBQYDK2VwAyEAF+/pTC+j3UfRGR5ZEtEHfpyjvFBwRv+vnyp9eLb023U=";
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
      String sumsUrl,
      String sumsSigUrl,
      String errorMessage
  ) {
    static UpdateInfo upToDate() {
      return new UpdateInfo(false, CURRENT_VERSION, "", "", RELEASES_PAGE_URL, null, null, null, null, null);
    }

    static UpdateInfo failed(String error) {
      return new UpdateInfo(false, CURRENT_VERSION, "", "", RELEASES_PAGE_URL, null, null, null, null, error);
    }
  }

  /**
   * How this copy was installed, which decides the update file: the AppImage, the Flatpak bundle, the Windows
   * installer (.msi) or portable zip, the macOS app (.dmg) and the portable Unix tarball (BSD, GNU/Hurd, GNU/Linux).
   * STANDALONE (a source build, a read-only install, an Intel Mac) gets the release page instead of a download.
   */
  enum PackageMode { APPIMAGE, FLATPAK, WINDOWS_MSI, WINDOWS_PORTABLE, MAC_APP, UNIX_PORTABLE, STANDALONE }

  static PackageMode detectMode() {
    String appImage = System.getenv("APPIMAGE");
    if (appImage != null && !appImage.isBlank()) {
      return PackageMode.APPIMAGE;
    }
    String flatpak = System.getenv("FLATPAK_ID");
    if (flatpak != null && !flatpak.isBlank()) {
      return PackageMode.FLATPAK;
    }
    if (Platform.isWindows()) {
      Path root = windowsAppRoot();
      if (root != null) {
        // The portable zip carries app/cosmistream-portable (packaging/build-jpackage.sh); the installer doesn't.
        return Files.exists(root.resolve("app").resolve("cosmistream-portable"))
            ? PackageMode.WINDOWS_PORTABLE : PackageMode.WINDOWS_MSI;
      }
    }
    if (Platform.isMac()) {
      // Apple Silicon and Intel builds exist; the bundle's folder (e.g. /Applications) must be writable to replace it.
      Path bundle = macAppBundle();
      String arch = Platform.arch();
      if (bundle != null && ("arm64".equals(arch) || "x86_64".equals(arch)) && bundle.getParent() != null
          && Files.isWritable(bundle.getParent())) return PackageMode.MAC_APP;
    }
    if (Platform.isUnixDesktop() && !Libre.ENABLED) {
      Path root = portableRoot();
      if (root != null && Files.isWritable(root) && Files.isWritable(root.resolve("lib"))) return PackageMode.UNIX_PORTABLE;
    }
    return PackageMode.STANDALONE;
  }

  /** CosmiStream.app when running from the macOS bundle (-Dcosmistream.home is its Contents/app folder), or null. */
  static Path macAppBundle() {
    Path app = Platform.appDir();
    if (app == null || app.getParent() == null || app.getParent().getParent() == null) return null;
    Path bundle = app.getParent().getParent();
    return bundle.getFileName() != null && bundle.getFileName().toString().endsWith(".app") ? bundle : null;
  }

  /** The portable Unix tarball's folder (bin/cosmistream + lib/cosmistream-desktop.jar), or null. */
  static Path portableRoot() {
    Path root = Platform.appDir();
    if (root == null) return null;
    return Files.isRegularFile(root.resolve("bin").resolve("cosmistream"))
        && Files.isRegularFile(root.resolve("lib").resolve("cosmistream-desktop.jar")) ? root : null;
  }

  private static String winArch() { return "arm64".equals(Platform.arch()) ? "arm64" : "x86_64"; }

  /** The GNU/Linux ARM64 package: the portable layout with its own Java in jre/. */
  private static boolean bundledJre() {
    Path root = portableRoot();
    return root != null && Files.isDirectory(root.resolve("jre"));
  }

  /** Modes whose update is installed by a script after CosmiStream exits (its files are in use while it runs). */
  static boolean installsAfterExit(PackageMode mode) {
    return mode == PackageMode.WINDOWS_MSI || mode == PackageMode.WINDOWS_PORTABLE
        || mode == PackageMode.MAC_APP || mode == PackageMode.UNIX_PORTABLE;
  }

  /** The Windows app folder (holds CosmiStream.exe; jpackage sets -Dcosmistream.home to its app\ subfolder), or null. */
  static Path windowsAppRoot() {
    Path app = Platform.appDir();
    if (app == null || app.getParent() == null) return null;
    Path root = app.getParent();
    return Files.isRegularFile(root.resolve("CosmiStream.exe")) ? root : null;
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
      String notes = notesSince(CURRENT_VERSION, parsed instanceof java.util.List<?> arr ? arr : java.util.List.of(rel),
          notesByVersion(translatedNotes(tag, I18n.currentCode())));
      String htmlUrl = Json.str(rel, "html_url");
      if (!isAllowedUpdateUrl(htmlUrl)) {
        htmlUrl = RELEASES_PAGE_URL;
      }

      PackageMode mode = detectMode();
      String ext = switch (mode) {
        case FLATPAK -> ".flatpak";
        case APPIMAGE -> ".AppImage";
        case WINDOWS_MSI -> "-windows-" + winArch() + ".msi";
        case WINDOWS_PORTABLE -> "-windows-" + winArch() + ".zip";
        case MAC_APP -> "x86_64".equals(Platform.arch()) ? "-macos-x86_64.dmg" : "-macos-arm64.dmg"; // same CPU as this build
        case UNIX_PORTABLE -> bundledJre() ? "-linux-arm64.tar.gz" : "-unix-portable.tar.gz"; // not the Libre tarball ("-Libre-…-portable.tar.gz")
        case STANDALONE -> null; // no in-place update for this build: offer the release page
      };
      String[] asset = ext == null ? null : findAssetByExtension(rel, ext);
      String[] sums = findAssetByName(rel, "SHA256SUMS");
      String[] sig = findAssetByName(rel, "SHA256SUMS.sig");

      return new UpdateInfo(
          true,
          latest,
          title != null ? title : tag,
          notes,
          htmlUrl,
          asset != null ? asset[0] : null,
          asset != null ? asset[1] : null,
          sums != null ? sums[1] : null,
          sig != null ? sig[1] : null,
          null
      );
    } catch (Exception ex) {
      return UpdateInfo.failed(ex.getMessage() != null ? ex.getMessage() : "Network error");
    }
  }


  /** Where the notes in a language are (release-notes/tr.md as of the release), or null. (Android: ReleaseNotes.translationUrl.) */
  static String translationUrl(String tag, String language) {
    if ("en".equals(language) || !language.matches("[a-z]{2}") || !tag.matches("v?\\d+(\\.\\d+)+([.-][0-9A-Za-z.]+)?")) return null;
    return "https://codefloe.com/BarisBayraktar/CosmiStream/raw/tag/" + tag + "/release-notes/" + language + ".md";
  }

  /** That file's text; "" when there is none, and the notes are then shown as published. */
  private static String translatedNotes(String tag, String language) {
    String url = translationUrl(tag, language);
    if (url == null) return "";
    try {
      HttpResponse<InputStream> res = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
          .header("User-Agent", "CosmiStream/" + CURRENT_VERSION).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
      byte[] bytes = readBounded(res.body(), MAX_SUMS_BYTES);
      return res.statusCode() == 200 ? new String(bytes, StandardCharsets.UTF_8) : "";
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return "";
    } catch (Exception ex) {
      return "";
    }
  }

  /** A release-notes file by version: each version's notes start with a line "0.7.6: summary". */
  static java.util.Map<String, String> notesByVersion(String translated) {
    java.util.Map<String, StringBuilder> found = new java.util.HashMap<>();
    StringBuilder notes = null;
    for (String line : translated.replace("\r", "").split("\n")) {
      Matcher version = Pattern.compile("(\\d+(?:\\.\\d+)+)(?::\\s.*)?").matcher(line);
      if (version.matches()) notes = found.computeIfAbsent(version.group(1), v -> new StringBuilder());
      if (notes != null) notes.append(line).append('\n');
    }
    java.util.Map<String, String> out = new java.util.HashMap<>();
    found.forEach((version, text) -> out.put(version, text.toString().strip()));
    return out;
  }

  /**
   * The notes of every listed release newer than {@code current}, newest first, each starting with its version;
   * {@code translated} holds the ones there are in the app's language.
   */
  static String notesSince(String current, java.util.List<?> releases, java.util.Map<String, String> translated) {
    StringBuilder out = new StringBuilder();
    for (Object o : releases) {
      java.util.Map<String, Object> rel = Json.obj(o);
      String tag = rel == null ? null : Json.str(rel, "tag_name");
      String body = rel == null ? null : Json.str(rel, "body");
      if (tag == null || body == null || body.isBlank()) continue;
      String version = tag.replaceFirst("^[vV]", "");
      if (!isNewer(current, version)) continue;
      String notes = translated.getOrDefault(version, body).strip().replaceFirst("^Release (?=\\d)", "");
      if (!notes.startsWith(version)) notes = version + "\n\n" + notes;
      if (out.length() > 0) out.append("\n\n");
      out.append(notes);
    }
    return out.toString();
  }

  /** Release page / html_url links: CodeFloe or the GitHub mirror of this project only. */
  private static boolean isAllowedUpdateUrl(String url) {
    if (url == null || !url.startsWith("https://")) return false;
    try {
      URI u = URI.create(url);
      String h = u.getHost();
      if (h == null) return false;
      String hl = h.toLowerCase(java.util.Locale.ROOT);
      String path = u.getPath() == null ? "" : u.getPath();
      return (hl.equals("codefloe.com") || hl.equals("github.com"))
          && path.startsWith("/BarisBayraktar/CosmiStream/");
    } catch (Exception e) {
      return false;
    }
  }

  /** Asset URLs listed by the releases API: must be a release download of this repository. */
  static boolean isAllowedAssetUrl(String url) {
    if (url == null || !url.startsWith("https://")) return false;
    try {
      URI u = URI.create(url);
      String h = u.getHost();
      if (h == null || u.getRawUserInfo() != null || (u.getPort() != -1 && u.getPort() != 443)) return false;
      String hl = h.toLowerCase(java.util.Locale.ROOT);
      String path = u.getPath() == null ? "" : u.getPath();
      return (hl.equals("codefloe.com") || hl.equals("github.com"))
          && path.startsWith(RELEASE_DOWNLOAD_PATH) && !path.contains("/../");
    } catch (Exception e) {
      return false;
    }
  }

  /** Where a release download may end up after redirects (Forgejo attachments / GitHub's asset CDN). */
  private static boolean isAllowedRedirectTarget(URI u) {
    if (u == null || !"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null) return false;
    String hl = u.getHost().toLowerCase(java.util.Locale.ROOT);
    if (isAllowedAssetUrl(u.toString())) return true;
    return hl.equals("codefloe.com") || hl.endsWith(".codefloe.com")
        || hl.equals("objects.githubusercontent.com") || hl.equals("release-assets.githubusercontent.com");
  }

  /** Verifies a base64 Ed25519 signature over {@code message} with {@link #RELEASE_SIGNING_KEY}. */
  static boolean verifyReleaseSignature(byte[] message, String signatureBase64) {
    try {
      byte[] sig = java.util.Base64.getMimeDecoder().decode(signatureBase64.trim());
      if (sig.length != 64) return false;
      java.security.PublicKey key = java.security.KeyFactory.getInstance("Ed25519").generatePublic(
          new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(RELEASE_SIGNING_KEY)));
      java.security.Signature v = java.security.Signature.getInstance("Ed25519");
      v.initVerify(key);
      v.update(message);
      return v.verify(sig);
    } catch (Exception ex) {
      return false;
    }
  }

  /** Finds the lower-case hex SHA-256 for {@code basename} in {@code sha256sum}-format text, or null. */
  static String expectedSha256(String sums, String basename) {
    if (sums == null || basename == null) return null;
    for (String line : sums.split("\\r?\\n")) {
      java.util.regex.Matcher m = Pattern.compile("^([0-9a-fA-F]{64}) [ *](.+)$").matcher(line.trim());
      if (!m.matches()) continue;
      String name = m.group(2).trim();
      int slash = name.lastIndexOf('/');
      if (slash >= 0) name = name.substring(slash + 1);
      if (name.equals(basename)) return m.group(1).toLowerCase(java.util.Locale.ROOT);
    }
    return null;
  }

  /** The version a SHA256SUMS file was signed for: its line "# CosmiStream 0.7.3" (a comment to sha256sum), or null. */
  static String signedVersion(String sums) {
    java.util.regex.Matcher m = Pattern.compile("(?m)^# CosmiStream (\\S+)\r?$").matcher(sums == null ? "" : sums);
    return m.find() ? normalizeVersion(m.group(1)) : null;
  }

  private static String normalizeVersion(String v) { return v == null ? "" : v.trim().replaceFirst("^[vV]", ""); }

  private static byte[] fetchSmall(String url, long max) throws IOException, InterruptedException {
    if (!isAllowedAssetUrl(url)) throw new IOException("Untrusted release URL: " + url);
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(30))
        .header("User-Agent", "CosmiStream-Updater/" + CURRENT_VERSION)
        .GET()
        .build();
    HttpResponse<InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
    if (!isAllowedRedirectTarget(res.uri())) {
      try (InputStream ignored = res.body()) {} catch (IOException ignored) {}
      throw new IOException("Refusing untrusted redirect host: " + res.uri().getHost());
    }
    if (res.statusCode() < 200 || res.statusCode() > 299) {
      try (InputStream ignored = res.body()) {} catch (IOException ignored) {}
      throw new IOException("HTTP " + res.statusCode() + " for " + url);
    }
    return readBounded(res.body(), max);
  }

  /**
   * Downloads {@code SHA256SUMS} and {@code SHA256SUMS.sig}, verifies the Ed25519 signature, and returns the
   * expected SHA-256 for the asset's basename. Throws when anything is missing or does not verify.
   */
  static String fetchVerifiedSha256(UpdateInfo info) throws IOException, InterruptedException {
    if (info.sumsUrl() == null || info.sumsSigUrl() == null) {
      throw new IOException("This release has no signed SHA256SUMS; refusing to install it automatically. "
          + "Download it manually from the releases page.");
    }
    byte[] sums = fetchSmall(info.sumsUrl(), MAX_SUMS_BYTES);
    byte[] sig = fetchSmall(info.sumsSigUrl(), 4096);
    if (!verifyReleaseSignature(sums, new String(sig, StandardCharsets.US_ASCII))) {
      throw new IOException("The release signature (SHA256SUMS.sig) is invalid; refusing to install this update.");
    }
    // Signed together with the files, so an older release can't be passed off as this one. Every release since 0.7.3
    // has the line, and nothing older is ever offered as an update.
    String signedFor = signedVersion(new String(sums, StandardCharsets.UTF_8));
    if (signedFor == null || !signedFor.equals(normalizeVersion(info.latestVersion()))) {
      throw new IOException("The release files are signed for version " + (signedFor == null ? "?" : signedFor) + ", not "
          + info.latestVersion() + "; refusing to install this update.");
    }
    String basename = assetBasename(info.assetDownloadUrl());
    String expected = expectedSha256(new String(sums, StandardCharsets.UTF_8), basename);
    if (expected == null) {
      throw new IOException("SHA256SUMS has no entry for " + basename + "; refusing to install this update.");
    }
    return expected;
  }

  /** Last path segment of an asset URL (percent-decoded), as listed in SHA256SUMS. */
  static String assetBasename(String url) {
    String path = URI.create(url).getPath();
    int slash = path.lastIndexOf('/');
    return slash >= 0 ? path.substring(slash + 1) : path;
  }

  /** Downloads the update asset, verifying the signed SHA-256 before the file is moved into place. */
  static Path downloadVerifiedUpdate(
      UpdateInfo info,
      Path destination,
      BiConsumer<Long, Long> progress,
      java.util.function.BooleanSupplier cancelled
  ) throws IOException, InterruptedException {
    String expected = fetchVerifiedSha256(info);
    return downloadUpdate(info.assetDownloadUrl(), destination, progress, cancelled, expected);
  }

  static Path downloadUpdate(
      String downloadUrl,
      Path destination,
      BiConsumer<Long, Long> progress,
      java.util.function.BooleanSupplier cancelled,
      String expectedSha256
  ) throws IOException, InterruptedException {
    if (!isAllowedAssetUrl(downloadUrl)) {
      throw new IllegalArgumentException("Update download URL must be a CosmiStream release download");
    }
    if (expectedSha256 == null || !expectedSha256.matches("[0-9a-f]{64}")) {
      throw new IOException("No verified checksum for this update");
    }
    java.security.MessageDigest sha;
    try {
      sha = java.security.MessageDigest.getInstance("SHA-256");
    } catch (java.security.NoSuchAlgorithmException ex) {
      throw new IOException(ex);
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
    if (!isAllowedRedirectTarget(res.uri())) {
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
      java.util.concurrent.atomic.AtomicLong lastData = new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
      try (InputStream in = res.body(); OutputStream out = Files.newOutputStream(tmp);
          Watchdog dog = new Watchdog(in, () -> cancelled != null && cancelled.getAsBoolean()
              || System.currentTimeMillis() - lastData.get() > STALL_MS || System.currentTimeMillis() > deadline)) {
        byte[] buf = new byte[16384];
        long copied = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
          lastData.set(System.currentTimeMillis());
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
          sha.update(buf, 0, n);
          if (progress != null) {
            progress.accept(copied, total);
          }
        }
        if (cancelled != null && cancelled.getAsBoolean()) throw new InterruptedException("Download cancelled");
        if (dog.fired()) throw new IOException("Update download timed out");
        if (total > 0 && copied != total) {
          throw new IOException("Update download truncated (" + copied + " / " + total + " bytes)");
        }
        if (copied == 0) {
          throw new IOException("Update download was empty");
        }
      }
      String actual = java.util.HexFormat.of().formatHex(sha.digest());
      if (!java.security.MessageDigest.isEqual(actual.getBytes(StandardCharsets.US_ASCII),
          expectedSha256.getBytes(StandardCharsets.US_ASCII))) {
        throw new IOException("Downloaded update does not match the signed SHA-256 checksum; it was discarded.");
      }

      keepPermissions(tmp, destination, detectMode() == PackageMode.APPIMAGE);

      try {
        Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
        Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING);
      }
      moved = true;
      return destination;
    } catch (IOException ex) {
      // The watchdog closing the body on Cancel ends the read with an error.
      if (cancelled != null && cancelled.getAsBoolean()) throw new InterruptedException("Download cancelled");
      throw ex;
    } finally {
      if (!moved) {
        try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
      }
    }
  }

  /**
   * Gives {@code tmp} the permissions of the file it replaces (temp files are private). An AppImage is made
   * executable whatever it is called: users and AppImage managers rename it.
   */
  static void keepPermissions(Path tmp, Path destination, boolean appImage) throws IOException {
    try {
      java.util.Set<PosixFilePermission> p;
      if (Files.exists(destination)) {
        p = EnumSet.noneOf(PosixFilePermission.class);
        p.addAll(Files.getPosixFilePermissions(destination));
      } else if (appImage) {
        p = java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x");
      } else {
        return;
      }
      p.add(PosixFilePermission.OWNER_READ);
      p.add(PosixFilePermission.OWNER_WRITE);
      if (appImage) p.add(PosixFilePermission.OWNER_EXECUTE);
      Files.setPosixFilePermissions(tmp, p);
    } catch (UnsupportedOperationException ignored) {
      // Windows
    }
  }

  private static final long STALL_MS = 60_000;

  /** Closes a response body once {@code give up} holds: a blocked read has no timeout of its own. */
  private static final class Watchdog implements AutoCloseable {
    private final Thread thread;
    private volatile boolean fired;

    Watchdog(InputStream body, java.util.function.BooleanSupplier giveUp) {
      thread = new Thread(() -> {
        try {
          while (!giveUp.getAsBoolean()) Thread.sleep(250);
          fired = true;
          body.close();
        } catch (InterruptedException | IOException ignored) {
          // the download finished
        }
      }, "cosmistream-update-watchdog");
      thread.setDaemon(true);
      thread.start();
    }

    boolean fired() { return fired; }

    @Override public void close() { thread.interrupt(); }
  }

  /**
   * Installs a downloaded, already signature-verified {@code .flatpak} bundle for the current user. Inside the
   * Flatpak sandbox this runs on the host via {@code flatpak-spawn --host}. Callers must only pass a file returned by
   * {@link #downloadVerifiedUpdate}.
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

  /**
   * Launches the newly installed AppImage or Flatpak and returns without waiting. On Windows, where a running app's
   * files are locked, it starts a hidden PowerShell script that waits for CosmiStream to exit, installs the verified
   * download (msiexec for the installer, unpack-and-copy for the portable zip) and starts CosmiStream.exe again;
   * the caller then exits.
   */
  static void relaunch(PackageMode mode, Path target) throws IOException {
    if (mode == PackageMode.WINDOWS_MSI || mode == PackageMode.WINDOWS_PORTABLE) {
      startWindowsInstaller(mode, target);
      return;
    }
    if (mode == PackageMode.MAC_APP || mode == PackageMode.UNIX_PORTABLE) {
      startUnixInstaller(mode, target);
      return;
    }
    ProcessBuilder pb = new ProcessBuilder(relaunchCommand(mode, target));
    pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  static java.util.List<String> relaunchCommand(PackageMode mode, Path target) {
    if (mode == PackageMode.FLATPAK) {
      String appId = System.getenv("FLATPAK_ID");
      if (appId == null || appId.isBlank()) appId = "app.cosmistream.CosmiStream";
      return java.util.List.of("flatpak-spawn", "--host", "flatpak", "run", appId);
    }
    if (mode == PackageMode.APPIMAGE && target != null) return java.util.List.of(target.toAbsolutePath().toString());
    return java.util.List.of("flatpak", "run", "app.cosmistream.CosmiStream");
  }

  // PowerShell also ends a '…' string at the typographic single quotes (O’Brien).
  static String psQuote(String s) { return "'" + s.replaceAll("['\u2018-\u201B]", "$0$0") + "'"; }

  private static String shQuote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

  /**
   * The update script for macOS and the portable tarball (visible for tests). It waits for CosmiStream to exit,
   * swaps in the new app (old copy kept until the new one is in place) and starts it; a failed install starts the
   * old version again. Log: cosmistream-update.log next to the download (not a fixed name in the shared temp folder).
   */
  static String unixInstallScript(PackageMode mode, Path download, Path target, long pid) {
    String d = shQuote(download.toString()), t = shQuote(target.toString());
    StringBuilder sh = new StringBuilder("#!/bin/sh\n");
    sh.append("exec >").append(shQuote(download.resolveSibling("cosmistream-update.log").toString())).append(" 2>&1\nset -u\n");
    sh.append("while kill -0 ").append(pid).append(" 2>/dev/null; do sleep 0.5; done\nsleep 1\n");
    sh.append("T=").append(t).append("\nD=").append(d).append("\n");
    if (mode == PackageMode.MAC_APP) {
      sh.append("MNT=$(mktemp -d \"${TMPDIR:-/tmp}/cosmistream-dmg.XXXXXX\")\n");
      sh.append("if hdiutil attach -nobrowse -readonly -noautoopen -mountpoint \"$MNT\" \"$D\"; then\n");
      sh.append("  if [ -d \"$MNT/CosmiStream.app\" ] && rm -rf \"$T.new\" && ditto \"$MNT/CosmiStream.app\" \"$T.new\"; then\n");
      sh.append("    rm -rf \"$T.old\" && mv \"$T\" \"$T.old\" && mv \"$T.new\" \"$T\" && rm -rf \"$T.old\" || { [ -d \"$T\" ] || mv \"$T.old\" \"$T\"; }\n");
      sh.append("  else echo \"copy failed\"; rm -rf \"$T.new\"; fi\n");
      sh.append("  hdiutil detach \"$MNT\" -quiet || hdiutil detach \"$MNT\" -force -quiet\n");
      sh.append("else echo \"hdiutil attach failed\"; fi\n");
      sh.append("rmdir \"$MNT\" 2>/dev/null; rm -f \"$D\"\n");
      sh.append("open \"$T\"\n");
    } else {
      sh.append("X=$(mktemp -d \"${TMPDIR:-/tmp}/cosmistream-update.XXXXXX\")\n");
      // The tarball holds one CosmiStream-<version>/ folder (no --strip-components: OpenBSD's tar lacks it).
      sh.append("if tar -xzf \"$D\" -C \"$X\"; then\n");
      sh.append("  S=\"$X/$(ls \"$X\" | head -n 1)\"\n");
      sh.append("  if [ -f \"$S/lib/cosmistream-desktop.jar\" ] && [ -x \"$S/bin/cosmistream\" ]; then\n");
      // The new folder is only removed again once the old one is safely aside.
      sh.append("    if rm -rf \"$T/lib.old\" && mv \"$T/lib\" \"$T/lib.old\"; then\n");
      sh.append("      if cp -R \"$S/lib\" \"$T/lib\"; then rm -rf \"$T/lib.old\"; else rm -rf \"$T/lib\"; mv \"$T/lib.old\" \"$T/lib\"; fi\n");
      sh.append("    fi\n");
      sh.append("    cp \"$S/bin/cosmistream\" \"$T/bin/cosmistream\" && chmod +x \"$T/bin/cosmistream\"\n");
      // GNU/Linux ARM64: the package's own Java.
      sh.append("    if [ -d \"$S/jre\" ] && rm -rf \"$T/jre.old\" && mv \"$T/jre\" \"$T/jre.old\"; then\n");
      sh.append("      if cp -R \"$S/jre\" \"$T/jre\"; then rm -rf \"$T/jre.old\"; else rm -rf \"$T/jre\"; mv \"$T/jre.old\" \"$T/jre\"; fi\n");
      sh.append("    fi\n");
      sh.append("    rm -rf \"$T/share/cosmistream-web\"; cp -R \"$S/share/.\" \"$T/share/\"\n");
      sh.append("    for f in README.txt LICENSE install.sh; do [ -f \"$S/$f\" ] && cp \"$S/$f\" \"$T/$f\"; done\n");
      sh.append("  else echo \"unexpected tarball layout\"; fi\n");
      sh.append("else echo \"tar failed\"; fi\n");
      sh.append("rm -rf \"$X\" \"$D\"\n");
      sh.append("nohup \"$T/bin/cosmistream\" >/dev/null 2>&1 &\n");
    }
    return sh.toString();
  }

  private static void startUnixInstaller(PackageMode mode, Path download) throws IOException {
    Path target = mode == PackageMode.MAC_APP ? macAppBundle() : portableRoot();
    if (target == null) throw new IOException("CosmiStream's install folder wasn't found");
    Path script = download.toAbsolutePath().getParent().resolve("install-update.sh");
    Files.writeString(script, unixInstallScript(mode, download.toAbsolutePath(), target, ProcessHandle.current().pid()),
        StandardCharsets.UTF_8);
    new ProcessBuilder("/bin/sh", script.toString())
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  /** The update script for Windows (visible for tests). */
  static String windowsInstallScript(PackageMode mode, Path download, Path appRoot, long pid) {
    String exe = appRoot.resolve("CosmiStream.exe").toString();
    StringBuilder ps = new StringBuilder();
    ps.append("$ErrorActionPreference = 'Stop'\r\n");
    ps.append("$log = ").append(psQuote(download.resolveSibling("cosmistream-update.log").toString())).append("\r\n");
    ps.append("Start-Transcript -Path $log -Force | Out-Null\r\n");
    ps.append("try {\r\n");
    // Wait for this CosmiStream to exit (its files are locked while it runs).
    ps.append("  Wait-Process -Id ").append(pid).append(" -Timeout 120 -ErrorAction SilentlyContinue\r\n");
    ps.append("  Start-Sleep -Milliseconds 800\r\n");
    if (mode == PackageMode.WINDOWS_MSI) {
      // Same UpgradeCode, higher version: an in-place major upgrade. /passive shows progress, needs no clicks.
      ps.append("  $p = Start-Process -FilePath 'msiexec.exe' -ArgumentList @('/i', ")
          .append(psQuote("\"" + download + "\"")).append(", '/passive', '/norestart') -Wait -PassThru\r\n");
      ps.append("  if ($p.ExitCode -ne 0 -and $p.ExitCode -ne 3010) { throw \"msiexec exit code $($p.ExitCode)\" }\r\n");
    } else {
      ps.append("  $tmp = Join-Path $env:TEMP ('cosmistream-update-' + [guid]::NewGuid())\r\n");
      ps.append("  Expand-Archive -LiteralPath ").append(psQuote(download.toString())).append(" -DestinationPath $tmp -Force\r\n");
      // The zip holds a CosmiStream\ folder; copy it over this one (keeps files the user added; settings live in %APPDATA%).
      ps.append("  robocopy (Join-Path $tmp 'CosmiStream') ").append(psQuote(appRoot.toString()))
          .append(" /E /R:5 /W:1 /NFL /NDL /NJH /NJS /NP | Out-Null\r\n");
      ps.append("  if ($LASTEXITCODE -ge 8) { throw \"robocopy exit code $LASTEXITCODE\" }\r\n");
      ps.append("  Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue\r\n");
    }
    ps.append("  Remove-Item -LiteralPath ").append(psQuote(download.toString())).append(" -Force -ErrorAction SilentlyContinue\r\n");
    ps.append("} catch {\r\n  Write-Output $_\r\n} finally {\r\n");
    // Start CosmiStream again either way (the old version if the install failed).
    ps.append("  Start-Process -FilePath ").append(psQuote(exe)).append("\r\n");
    ps.append("  Stop-Transcript | Out-Null\r\n}\r\n");
    return ps.toString();
  }

  /**
   * Windows PowerShell by its full path: a bare "powershell.exe" fails (CreateProcess error=2) when the app was
   * started with a PATH that lacks System32\\WindowsPowerShell, as some launchers and VMs do. PowerShell 7 (pwsh)
   * is the fallback.
   */
  static String windowsPowerShell() throws IOException {
    for (String var : new String[]{"SystemRoot", "windir"}) {
      String root = System.getenv(var);
      if (root == null || root.isBlank()) continue;
      for (String sub : new String[]{"System32", "Sysnative"}) {
        Path ps = Path.of(root, sub, "WindowsPowerShell", "v1.0", "powershell.exe");
        if (Files.isRegularFile(ps)) return ps.toString();
      }
    }
    Path def = Path.of("C:\\Windows", "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
    if (Files.isRegularFile(def)) return def.toString();
    String onPath = Platform.which("powershell.exe");
    if (onPath != null) return onPath;
    for (String pf : new String[]{System.getenv("ProgramFiles"), "C:\\Program Files"}) {
      if (pf == null) continue;
      Path pwsh = Path.of(pf, "PowerShell", "7", "pwsh.exe");
      if (Files.isRegularFile(pwsh)) return pwsh.toString();
    }
    String pwsh = Platform.which("pwsh.exe");
    if (pwsh != null) return pwsh;
    throw new IOException("PowerShell wasn't found on this PC; install the update by running the downloaded installer");
  }

  private static void startWindowsInstaller(PackageMode mode, Path download) throws IOException {
    Path root = windowsAppRoot();
    if (root == null) throw new IOException("CosmiStream's install folder wasn't found");
    Path script = download.toAbsolutePath().getParent().resolve("install-update.ps1");
    // UTF-8 with BOM: Windows PowerShell 5 reads non-ASCII paths (e.g. a Turkish user name) correctly only with one.
    byte[] body = windowsInstallScript(mode, download.toAbsolutePath(), root, ProcessHandle.current().pid())
        .getBytes(StandardCharsets.UTF_8);
    byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    byte[] all = new byte[bom.length + body.length];
    System.arraycopy(bom, 0, all, 0, bom.length);
    System.arraycopy(body, 0, all, bom.length, body.length);
    Files.write(script, all);
    new ProcessBuilder(windowsPowerShell(), "-NoProfile", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden",
        "-File", script.toString())
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  /** Opens a local file (e.g. a {@code .flatpak} bundle in Software Center / Discover). */
  static boolean openFile(Path file) {
    return Platform.open(file.toAbsolutePath().toString());
  }

  static void openUrl(String url) {
    if (url == null || !url.startsWith("https://")) return;
    try {
      if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI.create(url));
        return;
      }
    } catch (Exception ignored) {}
    Platform.open(url);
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

  /**
   * The release asset whose file name ends in {@code ext}: {safe name, URL}. The checksum is looked up by the URL's
   * file name, so the listed name has to be that one, or another signed file could be passed off as this one.
   */
  static String[] findAssetByExtension(java.util.Map<String, Object> rel, String ext) {
    java.util.List<Object> assets = Json.arr(rel.get("assets"));
    if (assets == null) return null;
    String extLower = ext.toLowerCase(java.util.Locale.ROOT);
    for (Object o : assets) {
      java.util.Map<String, Object> a = Json.obj(o);
      if (a == null) continue;
      String url = Json.str(a, "browser_download_url");
      if (!isAllowedAssetUrl(url)) continue;
      String file = assetBasename(url), name = Json.str(a, "name");
      if (name != null && !name.isBlank() && !name.equals(file)) continue;
      if (!file.toLowerCase(java.util.Locale.ROOT).endsWith(extLower)) continue;
      return new String[]{file.replaceAll("[^A-Za-z0-9._-]", "_"), url};
    }
    return null;
  }

  private static String[] findAssetByName(java.util.Map<String, Object> rel, String exactName) {
    java.util.List<Object> assets = Json.arr(rel.get("assets"));
    if (assets == null) return null;
    for (Object o : assets) {
      java.util.Map<String, Object> a = Json.obj(o);
      if (a == null) continue;
      String url = Json.str(a, "browser_download_url");
      if (!isAllowedAssetUrl(url)) continue;
      String name = Json.str(a, "name");
      if (exactName.equals(name) || exactName.equals(assetBasename(url))) return new String[]{exactName, url};
    }
    return null;
  }

  private static byte[] readBounded(InputStream in, long maxBytes) throws IOException {
    long deadline = System.currentTimeMillis() + STALL_MS;
    try (in; var out = new java.io.ByteArrayOutputStream();
        Watchdog dog = new Watchdog(in, () -> System.currentTimeMillis() > deadline)) {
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
      if (dog.fired()) throw new IOException("Response timed out");
      return out.toByteArray();
    }
  }
}
