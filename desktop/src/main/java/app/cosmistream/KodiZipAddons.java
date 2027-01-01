package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Safe importer & registry for user-uploaded Kodi add-on {@code .zip} archives (both standalone
 * Kodi add-ons and Kodi repository ZIPs). Reads {@code addon.xml} without executing any code
 * and stores the archive in {@code CONFIG_DIR/kodi-addons/}.
 */
final class KodiZipAddons {
  private static final long MAX_ZIP_BYTES = 64L * 1024 * 1024;
  private static final int MAX_XML_BYTES = 2 * 1024 * 1024;

  private static final Pattern ADDON_TAG_RE = Pattern.compile("(?is)<addon\\s+([^>]+)>");
  private static final Pattern XML_ATTR_RE = Pattern.compile("([a-zA-Z0-9_-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
  private static final Pattern SUMMARY_EN_RE = Pattern.compile("(?is)<summary[^>]*lang=[\"']en[^\"']*[\"'][^>]*>(.*?)</summary>");
  private static final Pattern SUMMARY_ANY_RE = Pattern.compile("(?is)<summary[^>]*>(.*?)</summary>");
  private static final Pattern DESC_EN_RE = Pattern.compile("(?is)<description[^>]*lang=[\"']en[^\"']*[\"'][^>]*>(.*?)</description>");
  private static final Pattern DESC_ANY_RE = Pattern.compile("(?is)<description[^>]*>(.*?)</description>");
  private static final Pattern PROVIDES_RE = Pattern.compile("(?is)<provides>(.*?)</provides>");
  private static final Pattern REPO_INFO_RE = Pattern.compile("(?is)<info[^>]*>\\s*(https?://[^<\\s]+)\\s*</info>");
  private static final Pattern REPO_DATADIR_RE = Pattern.compile("(?is)<datadir[^>]*>\\s*(https?://[^<\\s]+)\\s*</datadir>");

  record KodiZipAddon(
      String id,
      String name,
      String version,
      String provider,
      String description,
      List<String> provides,
      String repoInfoUrl,
      String repoDatadirUrl,
      String zipPath,
      boolean enabled
  ) {
    boolean isRepository() { return repoInfoUrl != null && !repoInfoUrl.isBlank(); }

    boolean isVideoPlugin() {
      if (id != null && id.toLowerCase(Locale.ROOT).startsWith("plugin.video.")) return true;
      if (provides != null) {
        for (String p : provides) if ("video".equalsIgnoreCase(p)) return true;
      }
      return !isRepository();
    }

    KodiZipAddon withEnabled(boolean on) {
      return new KodiZipAddon(id, name, version, provider, description, provides, repoInfoUrl, repoDatadirUrl, zipPath, on);
    }
  }

  private KodiZipAddons() {}

  /** Held while the index is read, changed and written back: several installs can run at once. */
  private static final Object LOCK = new Object();

  static Path addonsDir(Path configDir) { return configDir.resolve("kodi-addons"); }
  static Path indexFile(Path configDir) { return configDir.resolve("kodi-addons.json"); }

  private static final java.util.Map<String, java.awt.image.BufferedImage> ICON_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
  private static final java.util.Set<String> ICON_MISSING = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /** Extracts (and caches) {@code icon.png} / {@code icon.jpg} from an installed Kodi ZIP, or null if none. */
  static java.awt.image.BufferedImage loadIcon(KodiZipAddon kz) {
    if (kz == null || kz.zipPath() == null || kz.zipPath().isBlank()) return null;
    String key = kz.id() + "|" + kz.zipPath();
    java.awt.image.BufferedImage hit = ICON_CACHE.get(key);
    if (hit != null) return hit;
    if (ICON_MISSING.contains(key)) return null;
    Path zip = Path.of(kz.zipPath());
    if (!Files.isRegularFile(zip)) { ICON_MISSING.add(key); return null; }
    try (InputStream fis = Files.newInputStream(zip); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry entry;
      int seen = 0;
      while ((entry = zis.getNextEntry()) != null && seen++ < 2000) {
        if (entry.isDirectory()) continue;
        String lower = entry.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (lower.endsWith("/icon.png") || lower.equals("icon.png")
            || lower.endsWith("/icon.jpg") || lower.equals("icon.jpg")
            || lower.endsWith("/resources/icon.png")) {
          ByteArrayOutputStream bos = new ByteArrayOutputStream();
          byte[] buf = new byte[8192];
          int n, total = 0;
          while ((n = zis.read(buf)) > 0 && total < 2 * 1024 * 1024) {
            bos.write(buf, 0, n);
            total += n;
          }
          java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bos.toByteArray()));
          if (img != null) {
            ICON_CACHE.put(key, img);
            return img;
          }
        }
      }
    } catch (IOException | RuntimeException ignored) {
    }
    ICON_MISSING.add(key);
    return null;
  }

  /** Imports a Kodi {@code .zip} file, parses {@code addon.xml}, stores the archive, and updates the index. */
  static KodiZipAddon importZip(Path configDir, Path sourceZip) throws IOException {
    if (Libre.ENABLED) throw new IOException(Libre.unavailable("Kodi add-ons"));
    if (sourceZip == null || !Files.isRegularFile(sourceZip)) throw new IOException("ZIP file not found");
    long sz = Files.size(sourceZip);
    if (sz <= 0 || sz > MAX_ZIP_BYTES) throw new IOException("ZIP file must be between 1 B and 64 MB");

    String addonXml = null;
    int bestDepth = Integer.MAX_VALUE;
    try (InputStream fis = Files.newInputStream(sourceZip); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry entry;
      int seen = 0;
      while ((entry = zis.getNextEntry()) != null && seen++ < 2000) {
        if (entry.isDirectory()) continue;
        String name = entry.getName().replace('\\', '/');
        if (name.contains("..")) continue;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.equals("addon.xml") || lower.endsWith("/addon.xml")) {
          int depth = name.split("/").length;
          if (depth <= 4 && depth < bestDepth) {
            addonXml = readCappedUtf8(zis, MAX_XML_BYTES);
            bestDepth = depth;
            if (depth <= 2) break;
          }
        }
      }
    }
    if (addonXml == null || addonXml.isBlank()) {
      throw new IOException("This ZIP does not contain a Kodi addon.xml file");
    }

    KodiZipAddon parsed = parseAddonXml(addonXml, "");
    String safeId = parsed.id().replaceAll("[^A-Za-z0-9._-]", "_");
    Path dir = addonsDir(configDir);
    Files.createDirectories(dir);
    Path dest = dir.resolve(safeId + ".zip");
    synchronized (LOCK) {
      Files.copy(sourceZip, dest, StandardCopyOption.REPLACE_EXISTING);

      KodiZipAddon stored = new KodiZipAddon(parsed.id(), parsed.name(), parsed.version(), parsed.provider(),
          parsed.description(), parsed.provides(), parsed.repoInfoUrl(), parsed.repoDatadirUrl(),
          dest.toAbsolutePath().toString(), true);
      List<KodiZipAddon> all = new ArrayList<>(loadInstalled(configDir));
      all.removeIf(a -> a.id().equalsIgnoreCase(stored.id()));
      all.add(stored);
      saveInstalled(configDir, all);
      return stored;
    }
  }

  private static final Pattern ADDON_ID_RE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");

  static boolean isValidAddonId(String id) {
    return id != null && !id.isEmpty() && !id.equals(".") && !id.equals("..") && !id.contains("..")
        && ADDON_ID_RE.matcher(id).matches();
  }

  static KodiZipAddon parseAddonXml(String xml, String zipPath) throws IOException {
    Matcher tagM = ADDON_TAG_RE.matcher(xml);
    if (!tagM.find()) throw new IOException("Invalid addon.xml: missing <addon> element");
    Map<String, String> attrs = new LinkedHashMap<>();
    Matcher am = XML_ATTR_RE.matcher(tagM.group(1));
    while (am.find()) {
      String val = am.group(2) != null ? am.group(2) : am.group(3);
      attrs.put(am.group(1), unescapeXml(val));
    }
    String id = clean(attrs.get("id"));
    String name = clean(attrs.get("name"));
    String version = clean(attrs.get("version"));
    String provider = clean(attrs.get("provider-name"));
    if (!isValidAddonId(id)) throw new IOException("Invalid addon.xml: unsafe or missing addon id");
    if (name.isEmpty()) name = id;
    String desc = firstGroup(xml, DESC_EN_RE, SUMMARY_EN_RE, DESC_ANY_RE, SUMMARY_ANY_RE);
    String provRaw = firstGroup(xml, PROVIDES_RE).toLowerCase(Locale.ROOT);
    List<String> provides = new ArrayList<>();
    for (String p : provRaw.split("\\s+")) if (!p.isBlank() && !provides.contains(p)) provides.add(p);
    if (provides.isEmpty()) {
      if (id.startsWith("plugin.video.")) provides.add("video");
      else if (id.startsWith("plugin.audio.")) provides.add("audio");
      else if (id.startsWith("service.subtitles.")) provides.add("subtitles");
      else if (id.startsWith("repository.")) provides.add("repository");
    }
    String repoInfo = firstGroup(xml, REPO_INFO_RE);
    String repoData = firstGroup(xml, REPO_DATADIR_RE);
    if (!repoData.isEmpty() && !repoData.endsWith("/")) repoData = repoData + "/";
    return new KodiZipAddon(id, name, version, provider, clean(desc), provides, repoInfo, repoData, zipPath, true);
  }

  static List<KodiZipAddon> loadInstalled(Path configDir) {
    if (Libre.ENABLED) return List.of();
    Path file = indexFile(configDir);
    if (!Files.isRegularFile(file)) return List.of();
    try {
      List<Object> arr = Json.arr(Json.parse(Files.readString(file, StandardCharsets.UTF_8), MAX_XML_BYTES));
      if (arr == null) return List.of();
      List<KodiZipAddon> out = new ArrayList<>();
      for (Object o : arr) {
        Map<String, Object> m = Json.obj(o);
        if (m == null) continue;
        String id = clean(Json.str(m, "id"));
        String name = clean(Json.str(m, "name"));
        if (id.isEmpty() || name.isEmpty()) continue;
        List<String> provs = new ArrayList<>();
        List<Object> pa = Json.arr(m.get("provides"));
        if (pa != null) for (Object po : pa) if (po instanceof String s && !s.isBlank()) provs.add(s);
        out.add(new KodiZipAddon(
            id,
            name,
            clean(Json.str(m, "version")),
            clean(Json.str(m, "provider")),
            clean(Json.str(m, "description")),
            provs,
            clean(Json.str(m, "repoInfoUrl")),
            clean(Json.str(m, "repoDatadirUrl")),
            clean(Json.str(m, "zipPath")),
            !Boolean.FALSE.equals(m.get("enabled"))
        ));
      }
      return out;
    } catch (IOException | Json.ParseException ex) {
      return List.of();
    }
  }

  static void saveInstalled(Path configDir, List<KodiZipAddon> list) throws IOException {
    synchronized (LOCK) {
      writeIndex(configDir, list);
    }
  }

  /** Changes the index as one step, so an install running meanwhile isn't overwritten. */
  static void update(Path configDir, java.util.function.UnaryOperator<List<KodiZipAddon>> change) throws IOException {
    synchronized (LOCK) {
      writeIndex(configDir, change.apply(new ArrayList<>(loadInstalled(configDir))));
    }
  }

  private static void writeIndex(Path configDir, List<KodiZipAddon> list) throws IOException {
    List<Object> arr = new ArrayList<>();
    for (KodiZipAddon a : list) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", a.id());
      m.put("name", a.name());
      m.put("version", a.version());
      m.put("provider", a.provider());
      m.put("description", a.description());
      m.put("provides", new ArrayList<Object>(a.provides()));
      m.put("repoInfoUrl", a.repoInfoUrl());
      m.put("repoDatadirUrl", a.repoDatadirUrl());
      m.put("zipPath", a.zipPath());
      m.put("enabled", a.enabled());
      arr.add(m);
    }
    Files.createDirectories(configDir);
    Path file = indexFile(configDir);
    Path tmp = Files.createTempFile(configDir, "kodi-addons-", ".tmp");
    try {
      Files.writeString(tmp, Json.write(arr), StandardCharsets.UTF_8);
      try {
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  static void remove(Path configDir, String id) throws IOException {
    synchronized (LOCK) {
      List<KodiZipAddon> all = new ArrayList<>(loadInstalled(configDir));
      for (KodiZipAddon a : all) {
        if (a.id().equalsIgnoreCase(id) && !a.zipPath().isBlank()) {
          try { Files.deleteIfExists(Path.of(a.zipPath())); } catch (IOException ignored) {}
        }
      }
      all.removeIf(a -> a.id().equalsIgnoreCase(id));
      saveInstalled(configDir, all);
    }
  }

  /** Safely extracts an uploaded Kodi ZIP archive scoped strictly under ~/.kodi/addons/<addon.id>. */
  static Path installToLocalKodi(KodiZipAddon addon) throws IOException {
    if (addon == null || !isValidAddonId(addon.id()) || addon.zipPath() == null || addon.zipPath().isBlank()) {
      throw new IOException("Uploaded ZIP archive is missing or has an invalid add-on ID");
    }
    Path zip = Path.of(addon.zipPath());
    if (!Files.isRegularFile(zip)) throw new IOException("ZIP file no longer exists: " + zip);
    Path kodiAddons = Path.of(System.getProperty("user.home", "."), ".kodi", "addons").toAbsolutePath().normalize();
    Path addonRoot = kodiAddons.resolve(addon.id()).normalize();
    if (!addonRoot.getParent().equals(kodiAddons)) throw new IOException("Unsafe add-on ID: " + addon.id());
    if (Files.isSymbolicLink(addonRoot)) throw new IOException("Refusing to write through symlink: " + addonRoot);
    Files.createDirectories(addonRoot);
    String prefix = findAddonPrefix(zip);
    long totalOut = 0L;
    int entries = 0;
    try (InputStream fis = Files.newInputStream(zip); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry e;
      byte[] buf = new byte[16 * 1024];
      while ((e = zis.getNextEntry()) != null && entries++ < 5000) {
        String name = e.getName().replace('\\', '/');
        if (name.isBlank() || name.startsWith("/") || name.contains("..")) continue;
        String rel = prefix.isEmpty() ? name : (name.startsWith(prefix) ? name.substring(prefix.length()) : "");
        if (rel.isBlank()) continue;
        Path target = addonRoot.resolve(rel).normalize();
        if (!target.startsWith(addonRoot) || target.equals(addonRoot)) throw new IOException("Unsafe path in ZIP: " + name);
        if (Files.isSymbolicLink(target)) continue;
        if (e.isDirectory()) {
          Files.createDirectories(target);
        } else {
          if (target.getParent() != null) Files.createDirectories(target.getParent());
          try (java.io.OutputStream out = Files.newOutputStream(target)) {
            int n;
            while ((n = zis.read(buf)) >= 0) {
              totalOut += n;
              if (totalOut > MAX_ZIP_BYTES * 4) throw new IOException("Uncompressed ZIP exceeds safety limit");
              out.write(buf, 0, n);
            }
          }
        }
      }
    }
    return addonRoot;
  }

  private static String findAddonPrefix(Path zip) throws IOException {
    String best = "";
    int bestDepth = Integer.MAX_VALUE;
    try (InputStream fis = Files.newInputStream(zip); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry e;
      int seen = 0;
      while ((e = zis.getNextEntry()) != null && seen++ < 2000) {
        if (e.isDirectory()) continue;
        String name = e.getName().replace('\\', '/');
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.equals("addon.xml") || lower.endsWith("/addon.xml")) {
          int depth = name.split("/").length;
          if (depth < bestDepth) {
            bestDepth = depth;
            int slash = name.lastIndexOf('/');
            best = slash >= 0 ? name.substring(0, slash + 1) : "";
          }
        }
      }
    }
    return best;
  }

  /** Opens a Kodi plugin in a running local Kodi via JSON-RPC (127.0.0.1:8080), or launches Kodi if available. */
  static String openInLocalKodi(KodiZipAddon addon) {
    if (addon == null || !isValidAddonId(addon.id())) return "Invalid Kodi add-on ID";
    // Ensure the uploaded ZIP is extracted into ~/.kodi/addons if not already present so Kodi sees it.
    try {
      Path kodiDir = Path.of(System.getProperty("user.home", "."), ".kodi", "addons", addon.id()).normalize();
      if (!Files.exists(kodiDir) && addon.zipPath() != null && !addon.zipPath().isBlank()
          && Files.isRegularFile(Path.of(addon.zipPath()))) {
        installToLocalKodi(addon);
      }
    } catch (Exception ignored) {}

    if (addon.isVideoPlugin()) {
      String pluginUrl = "plugin://" + addon.id() + "/";
      try {
        java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(2)).build();
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("window", "videos");
        params.put("parameters", List.of(pluginUrl, "return"));
        Map<String, Object> rpc = new LinkedHashMap<>();
        rpc.put("jsonrpc", "2.0");
        rpc.put("id", 1);
        rpc.put("method", "GUI.ActivateWindow");
        rpc.put("params", params);
        java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:8080/jsonrpc"))
            .timeout(java.time.Duration.ofSeconds(3))
            .header("Content-Type", "application/json")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(Json.write(rpc), StandardCharsets.UTF_8))
            .build();
        java.net.http.HttpResponse<String> resp = http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() / 100 == 2) return null;
      } catch (Exception ignored) {
        // Local Kodi JSON-RPC not reachable; try launching kodi binary below
      }
    }
    try {
      new ProcessBuilder("kodi").start();
      return null;
    } catch (IOException ex) {
      return "Kodi isn't running or installed on PATH. Kodi Python plugins like " + addon.name()
          + " require Kodi's Python runtime; native in-app sources use Stremio HTTP add-ons.";
    }
  }

  private static String readCappedUtf8(InputStream in, int maxBytes) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    int total = 0;
    int n;
    while ((n = in.read(buf)) >= 0) {
      total += n;
      if (total > maxBytes) throw new IOException("addon.xml exceeds size limit");
      out.write(buf, 0, n);
    }
    return out.toString(StandardCharsets.UTF_8);
  }

  private static String firstGroup(String s, Pattern... patterns) {
    for (Pattern p : patterns) {
      Matcher m = p.matcher(s);
      if (m.find()) {
        String g = unescapeXml(m.group(1)).trim();
        if (!g.isEmpty()) return g;
      }
    }
    return "";
  }

  private static String unescapeXml(String s) {
    if (s == null) return "";
    return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'");
  }

  private static String clean(String s) {
    if (s == null) return "";
    String t = s.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
    return t.length() > 600 ? t.substring(0, 600) + "\u2026" : t;
  }
}
