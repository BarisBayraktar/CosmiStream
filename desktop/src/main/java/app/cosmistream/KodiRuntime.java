package app.cosmistream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * In-app Kodi repository installer and Python 3 plugin runtime for CosmiStream Desktop.
 * Extracts uploaded Kodi add-on ZIPs and {@code script.module.*} dependencies under
 * {@code CONFIG_DIR/kodi-runtime/addons/}, executes Kodi Python plugins through a lightweight
 * {@code xbmc}/{@code xbmcgui}/{@code xbmcplugin}/{@code xbmcaddon}/{@code xbmcvfs} shim, and
 * converts resolved stream URLs (including Kodi {@code url|Header=Value} syntax) into
 * {@link PlayerOverlay.Source} objects that play directly inside CosmiStream's mpv player.
 */
final class KodiRuntime {
  private static final int SHIM_VERSION = 10;
  private static final int MAX_XML_BYTES = 16 * 1024 * 1024;
  private static final long MAX_ZIP_BYTES = 64L * 1024 * 1024;
  private static final int RUN_TIMEOUT_SEC = 30;
  private static volatile String cachedPython3;

  private static final Pattern ADDON_BLOCK_RE = Pattern.compile("(?is)<addon\\s+([^>]+)>(.*?)</addon>");
  private static final Pattern XML_ATTR_RE = Pattern.compile("([a-zA-Z0-9_-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
  private static final Pattern DIR_BLOCK_RE = Pattern.compile("(?is)<dir([^>]*)>(.*?)</dir>");
  private static final Pattern INFO_RE = Pattern.compile("(?is)<info[^>]*>\\s*(https?://[^<\\s]+)\\s*</info>");
  private static final Pattern DATADIR_RE = Pattern.compile("(?is)<datadir[^>]*>\\s*(https?://[^<\\s]+)\\s*</datadir>");
  private static final Pattern PROVIDES_RE = Pattern.compile("(?is)<provides>(.*?)</provides>");
  private static final Pattern SUMMARY_EN_RE = Pattern.compile("(?is)<summary[^>]*lang=[\"']en[^\"']*[\"'][^>]*>(.*?)</summary>");
  private static final Pattern SUMMARY_ANY_RE = Pattern.compile("(?is)<summary[^>]*>(.*?)</summary>");
  private static final Pattern DESC_EN_RE = Pattern.compile("(?is)<description[^>]*lang=[\"']en[^\"']*[\"'][^>]*>(.*?)</description>");
  private static final Pattern DESC_ANY_RE = Pattern.compile("(?is)<description[^>]*>(.*?)</description>");
  private static final Pattern ICON_RE = Pattern.compile("(?is)<icon>(.*?)</icon>");
  private static final Pattern IMPORT_RE = Pattern.compile("(?is)<import\\s+([^>]+)/?>");
  private static final Pattern EXT_TAG_RE = Pattern.compile("(?is)<extension\\s+([^>]+)>");
  private static final Pattern KODI_TAG_RE = Pattern.compile("(?is)\\[(?:/?(?:COLOR|B|I|UPPERCASE|LOWERCASE|LIGHT|CR)(?:\\s+[^\\]]*)?)\\]");

  record RepoAddon(
      String id,
      String name,
      String version,
      String provider,
      String description,
      String iconUrl,
      String zipUrl,
      List<String> provides,
      List<String> requires,
      boolean isVideo
  ) {
    boolean isUserFacing() {
      String l = id.toLowerCase(Locale.ROOT);
      return isVideo || l.startsWith("plugin.") || (l.startsWith("script.") && !l.startsWith("script.module."));
    }
  }

  record PluginItem(
      String label,
      String label2,
      String url,
      boolean folder,
      boolean playable,
      String thumb,
      String fanart,
      String plot,
      String year,
      String mediaType,
      List<String> subtitles,
      String streamHeaders
  ) {
    PluginItem(String label, String label2, String url, boolean folder, boolean playable,
               String thumb, String fanart, String plot, String year, String mediaType,
               List<String> subtitles) {
      this(label, label2, url, folder, playable, thumb, fanart, plot, year, mediaType, subtitles, "");
    }

    boolean isDirectStream() {
      if (url == null) return false;
      String l = url.toLowerCase(Locale.ROOT);
      return l.startsWith("http://") || l.startsWith("https://") || l.startsWith("//")
          || l.startsWith("rtmp://") || l.startsWith("rtsp://") || l.startsWith("udp://") || l.startsWith("magnet:");
    }
  }

  /** A playable stream discovered from a Kodi video plugin, ready to show in Sources just like Torrentio. */
  record DiscoveredStream(
      String addonId,
      String addonName,
      String title,
      String details,
      PluginItem item
  ) {}

  private record CachedMenu(long atMs, List<PluginItem> items) {}
  private static final Map<String, CachedMenu> MENU_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
  private static final Map<String, String> LAST_SEARCH_TRACE = new java.util.concurrent.ConcurrentHashMap<>();
  private static final Map<String, String> LAST_SEARCH_NOTICE = new java.util.concurrent.ConcurrentHashMap<>();
  private static final long MENU_CACHE_TTL_MS = 10L * 60 * 1000;
  /** Live background Python process when a Kodi plugin starts a local 127.0.0.1 HTTP HLS proxy. */
  private static volatile Process activeProxyProcess;

  static synchronized void stopActiveProxy() {
    Process p = activeProxyProcess;
    activeProxyProcess = null;
    if (p != null && p.isAlive()) killTree(p, Set.of());
  }

  static boolean isLocalAddress(String url) {
    return url != null && url.toLowerCase(Locale.ROOT).matches("https?://(127\\.\\d+\\.\\d+\\.\\d+|localhost|\\[::1\\])([:/].*)?");
  }

  /**
   * Leaves the running add-on's local server to a download: it goes on after the player closes and another add-on
   * starts, until {@code needed} says no. False when no such server runs.
   */
  static synchronized boolean keepProxyWhile(java.util.function.BooleanSupplier needed) {
    Process p = activeProxyProcess;
    if (p == null || !p.isAlive()) return false;
    if (!keptProxyHook) {
      Runtime.getRuntime().addShutdownHook(new Thread(() -> KEPT_PROXIES.forEach(k -> killTree(k, Set.of())), "cosmistream-kept-proxies"));
      keptProxyHook = true;
    }
    activeProxyProcess = null;
    KEPT_PROXIES.add(p);
    Thread t = new Thread(() -> {
      try {
        while (p.isAlive() && needed.getAsBoolean()) Thread.sleep(2_000);
        while (p.isAlive() && PlayerOverlay.playing()) Thread.sleep(2_000); // it may still feed the player
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        killTree(p, Set.of());
        KEPT_PROXIES.remove(p);
      }
    }, "cosmistream-kept-proxy");
    t.setDaemon(true);
    t.start();
    return true;
  }

  /** Ends with the app, like the one a player uses. */
  private static final Set<Process> KEPT_PROXIES = java.util.concurrent.ConcurrentHashMap.newKeySet();

  private static boolean keptProxyHook;

  private static synchronized void replaceActiveProxy(Process proc) {
    Process prev = activeProxyProcess;
    activeProxyProcess = proc;
    if (prev != null && prev != proc && prev.isAlive()) killTree(prev, Set.of());
  }

  /** Kills the add-on and what it started ({@code seen}: children noted while it ran, orphaned once it exits). */
  private static void killTree(Process p, Set<ProcessHandle> seen) {
    Set<ProcessHandle> all = new LinkedHashSet<>(seen);
    if (p.isAlive()) p.descendants().forEach(all::add);
    all.forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
  }

  static String lastSearchTrace(String addonId) {
    return addonId == null ? "" : LAST_SEARCH_TRACE.getOrDefault(addonId, "");
  }

  static String lastSearchNotice(String addonId) {
    return addonId == null ? "" : LAST_SEARCH_NOTICE.getOrDefault(addonId, "");
  }

  record RunResult(
      List<PluginItem> items,
      PluginItem resolved,
      String redirectUrl,
      String inputHeading,
      String inputDefault,
      String selectHeading,
      List<String> selectOptions,
      List<String> notices,
      String error,
      String stderrLog
  ) {}

  private KodiRuntime() {}

  static Path runtimeRoot(Path configDir) { return configDir.resolve("kodi-runtime"); }
  static Path addonsDir(Path configDir) { return runtimeRoot(configDir).resolve("addons"); }
  static Path shimDir(Path configDir) { return runtimeRoot(configDir).resolve("shim"); }

  /** Strips Kodi BBCode-style tags like [COLOR yellow] / [B] from display labels. */
  static String stripKodiTags(String s) {
    if (s == null || s.isEmpty()) return "";
    return KODI_TAG_RE.matcher(s).replaceAll("").replaceAll("\\s+", " ").trim();
  }

  /** Resolves the best (highest minversion / Python 3) repository info & datadir URLs from an uploaded repo ZIP. */
  static String[] resolveRepoUrls(KodiZipAddons.KodiZipAddon repo) {
    String bestInfo = repo.repoInfoUrl();
    String bestData = repo.repoDatadirUrl();
    if (repo.zipPath() != null && !repo.zipPath().isBlank()) {
      Path zp = Path.of(repo.zipPath());
      if (Files.isRegularFile(zp)) {
        try {
          String xml = readAddonXmlFromZip(zp);
          if (xml != null && !xml.isBlank()) {
            Matcher dm = DIR_BLOCK_RE.matcher(xml);
            int bestRank = -1;
            while (dm.find()) {
              Map<String, String> dAttrs = parseAttrs(dm.group(1));
              int rank = parseMinVersionRank(dAttrs.get("minversion"));
              String info = firstGroup(dm.group(2), INFO_RE);
              String data = firstGroup(dm.group(2), DATADIR_RE);
              if (!info.isEmpty() && rank >= bestRank) {
                bestRank = rank;
                bestInfo = info;
                if (!data.isEmpty()) bestData = data.endsWith("/") ? data : data + "/";
              }
            }
          }
        } catch (IOException ignored) {}
      }
    }
    if (bestData != null && !bestData.isBlank() && !bestData.endsWith("/")) bestData = bestData + "/";
    return new String[]{bestInfo == null ? "" : bestInfo, bestData == null ? "" : bestData};
  }

  /** Fetches and parses all add-ons (including dependencies) advertised by a Kodi repository. */
  static List<RepoAddon> fetchRepoAddons(KodiZipAddons.KodiZipAddon repo) throws IOException {
    String[] urls = resolveRepoUrls(repo);
    String infoUrl = urls[0];
    String dataUrl = urls[1];
    if (infoUrl.isBlank()) throw new IOException("Repository " + repo.name() + " has no addons.xml URL.");
    if (dataUrl.isBlank()) {
      int slash = infoUrl.lastIndexOf('/');
      dataUrl = slash > 0 ? infoUrl.substring(0, slash + 1) : AddonMarketplace.KODI_MIRROR_BASE;
    }
    String xml = fetchXmlMaybeGzip(infoUrl);
    return parseAddonsXml(xml, dataUrl);
  }

  /** Parses a Kodi repository {@code addons.xml} into all add-on entries (plugins and modules). */
  static List<RepoAddon> parseAddonsXml(String xml, String datadirBase) {
    List<RepoAddon> out = new ArrayList<>();
    if (xml == null || xml.isBlank()) return out;
    String base = datadirBase.endsWith("/") ? datadirBase : datadirBase + "/";
    Matcher m = ADDON_BLOCK_RE.matcher(xml);
    while (m.find()) {
      Map<String, String> attrs = parseAttrs(m.group(1));
      String id = clean(attrs.get("id"));
      String name = stripKodiTags(clean(attrs.get("name")));
      String ver = clean(attrs.get("version"));
      String prov = clean(attrs.get("provider-name"));
      if (id.isEmpty()) continue;
      if (name.isEmpty()) name = id;
      String body = m.group(2);
      String desc = stripKodiTags(firstGroup(body, DESC_EN_RE, SUMMARY_EN_RE, DESC_ANY_RE, SUMMARY_ANY_RE));
      String iconRel = firstGroup(body, ICON_RE);
      String iconUrl = iconRel.isEmpty() ? "" : base + id + "/" + iconRel.replaceFirst("^/+", "");
      String provRaw = firstGroup(body, PROVIDES_RE).toLowerCase(Locale.ROOT);
      List<String> provides = new ArrayList<>();
      for (String p : provRaw.split("\\s+")) if (!p.isBlank() && !provides.contains(p)) provides.add(p);
      boolean isVideo = id.toLowerCase(Locale.ROOT).startsWith("plugin.video.") || provides.contains("video");
      List<String> requires = parseRequires(body);
      String zipUrl = ver.isEmpty() ? "" : base + id + "/" + id + "-" + ver + ".zip";
      out.add(new RepoAddon(id, name, ver, prov, desc, iconUrl, zipUrl, provides, requires, isVideo));
    }
    out.sort(Comparator.comparing((RepoAddon a) -> !a.isVideo()).thenComparing(a -> a.name().toLowerCase(Locale.ROOT)));
    return out;
  }

  /**
   * Downloads a Kodi add-on ZIP from a repository, imports it into {@link KodiZipAddons}, extracts it
   * into CosmiStream's Kodi runtime, and fetches any missing {@code script.module.*} dependencies.
   */
  static KodiZipAddons.KodiZipAddon installFromRepo(Path configDir, RepoAddon target,
                                                    List<RepoAddon> repoCatalog,
                                                    Consumer<String> onStatus) throws IOException {
    if (target.zipUrl().isBlank()) throw new IOException("No ZIP download URL found for " + target.name());
    if (onStatus != null) onStatus.accept("Downloading " + target.name() + "…");
    KodiZipAddons.KodiZipAddon installed = downloadAndImportZip(configDir, target.zipUrl(), target.id());
    if (onStatus != null) onStatus.accept("Extracting " + installed.name() + "…");
    Path addonDir = extractZipToRuntime(configDir, Path.of(installed.zipPath()), installed.id());
    resolveDependencies(configDir, addonDir, repoCatalog, new HashSet<>(Set.of(installed.id().toLowerCase(Locale.ROOT))), onStatus);
    return installed;
  }

  /** Downloads a Kodi add-on ZIP from any direct HTTPS URL (e.g. Marketplace) and installs it into CosmiStream. */
  static KodiZipAddons.KodiZipAddon installFromZipUrl(Path configDir, String zipUrl, String fallbackId,
                                                      Consumer<String> onStatus) throws IOException {
    if (onStatus != null) onStatus.accept("Downloading add-on ZIP…");
    KodiZipAddons.KodiZipAddon installed = downloadAndImportZip(configDir, zipUrl, fallbackId);
    if (onStatus != null) onStatus.accept("Extracting " + installed.name() + "…");
    Path addonDir = extractZipToRuntime(configDir, Path.of(installed.zipPath()), installed.id());
    resolveDependencies(configDir, addonDir, List.of(), new HashSet<>(Set.of(installed.id().toLowerCase(Locale.ROOT))), onStatus);
    return installed;
  }

  /** Ensures an uploaded Kodi add-on ZIP is extracted under {@code kodi-runtime/addons/<id>/} with dependencies ready. */
  static Path ensureExtracted(Path configDir, KodiZipAddons.KodiZipAddon addon,
                              Consumer<String> onStatus) throws IOException {
    Path addonDir = addonsDir(configDir).resolve(addon.id());
    if (!Files.isRegularFile(addonDir.resolve("addon.xml"))) {
      if (addon.zipPath() == null || addon.zipPath().isBlank() || !Files.isRegularFile(Path.of(addon.zipPath()))) {
        throw new IOException("Uploaded ZIP for " + addon.name() + " is missing.");
      }
      if (onStatus != null) onStatus.accept("Preparing " + addon.name() + "…");
      addonDir = extractZipToRuntime(configDir, Path.of(addon.zipPath()), addon.id());
    }
    resolveDependencies(configDir, addonDir, List.of(), new HashSet<>(Set.of(addon.id().toLowerCase(Locale.ROOT))), onStatus);
    return addonDir;
  }

  /** Executes a Kodi Python plugin URL via Python 3 + CosmiStream's lightweight Kodi API shim. */
  static RunResult runPlugin(Path configDir, String addonId, String pluginUrl,
                             String searchQuery, Integer selectIndex) {
    try {
      if (!KodiZipAddons.isValidAddonId(addonId)) {
        return errorResult("Invalid Kodi add-on id.", "");
      }
      ensureShim(configDir);
      Path base = addonsDir(configDir).toAbsolutePath().normalize();
      Path addonDir = base.resolve(addonId).normalize();
      if (!base.equals(addonDir.getParent()) || !Files.isRegularFile(addonDir.resolve("addon.xml"))) {
        return errorResult("Add-on directory not found for " + addonId + ". Try reinstalling the ZIP.", "");
      }
      String entryPoint = findEntryPoint(addonDir);
      if (entryPoint == null) {
        return errorResult("No Python entry script found in " + addonId + "/addon.xml.", "");
      }
      String python = findPython3();
      if (python == null) {
        return errorResult("Python 3 is required to run Kodi add-ons inside CosmiStream (python3 was not found on PATH).", "");
      }

      // Untrusted add-on code runs in PluginSandbox: it sees its own code, the shim and the module
      // libraries read-only, and only its own profile/temp dirs (plus the profiles of the script modules it
      // imports) writable. CosmiStream's config (tokens, other add-ons' data) and $HOME stay out of reach.
      Path rt = runtimeRoot(configDir).toAbsolutePath().normalize();
      Path tempDir = rt.resolve("temp").resolve(addonId);
      Path sandboxHome = rt.resolve("sandbox-home").resolve(addonId);
      PluginSandbox.ownDirectory(tempDir);
      Path outFile = Files.createTempFile(tempDir, "cosmi-kodi-", ".json");
      try {
        List<String> pyPaths = buildPythonPath(configDir, addonDir, addonId);
        PluginSandbox.Spec spec = new PluginSandbox.Spec();
        spec.home = sandboxHome;
        spec.workDir = addonDir;
        spec.ro(shimDir(configDir)).ro(addonsDir(configDir));
        for (String pp : pyPaths) {
          Path pth = Path.of(pp).toAbsolutePath().normalize();
          if (!pth.startsWith(base)) spec.ro(pth);
        }
        spec.rw(tempDir);
        for (String id : profileIdsFor(configDir, addonId)) spec.rw(rt.resolve("userdata").resolve("addon_data").resolve(id));
        String pyExe = sandboxPython(python);
        List<String> cmd = List.of(pyExe, "-u", shimDir(configDir).resolve("_cosmi_runner.py").toString());
        spec.env("PYTHONPATH", String.join(java.io.File.pathSeparator, pyPaths));
        spec.env("PYTHONIOENCODING", "utf-8");
        spec.env("PYTHONDONTWRITEBYTECODE", "1");
        spec.env("PYTHONNOUSERSITE", "1");
        spec.env("COSMI_ADDON_ID", addonId);
        spec.env("COSMI_ADDON_DIR", addonDir.toString());
        spec.env("COSMI_ENTRY_SCRIPT", addonDir.resolve(entryPoint).toAbsolutePath().toString());
        spec.env("COSMI_RUNTIME_DIR", rt.toString());
        spec.env("COSMI_TEMP_DIR", tempDir.toString());
        spec.env("COSMI_PLUGIN_URL", pluginUrl == null || pluginUrl.isBlank() ? "plugin://" + addonId + "/" : pluginUrl);
        spec.env("COSMI_RESULTS_FILE", outFile.toAbsolutePath().toString());
        if (searchQuery != null) spec.env("COSMI_SEARCH_QUERY", searchQuery);
        if (selectIndex != null) spec.env("COSMI_SELECT_INDEX", Integer.toString(selectIndex));
        ProcessBuilder pb = PluginSandbox.builder(spec, cmd);

        pb.redirectErrorStream(true);
        Process proc = PluginSandbox.start(pb); // may stay on as the video's local proxy
        ByteArrayOutputStream logBuf = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
          try (InputStream in = proc.getInputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
              if (logBuf.size() < 64 * 1024) logBuf.write(buf, 0, n);
            }
          } catch (IOException ignored) {}
        }, "kodi-plugin-log");
        reader.setDaemon(true);
        reader.start();

        // Only bubblewrap, Flatpak and Windows' job object end an add-on's children with it.
        PluginSandbox.Mode mode = PluginSandbox.mode();
        boolean trackChildren = mode != PluginSandbox.Mode.BWRAP && mode != PluginSandbox.Mode.FLATPAK
            && mode != PluginSandbox.Mode.APPCONTAINER;
        Set<ProcessHandle> children = new LinkedHashSet<>();
        boolean handedOver = false;
        try {
          boolean keepAliveProxy = false;
          long deadline = System.currentTimeMillis() + RUN_TIMEOUT_SEC * 1000L;
          String jsonText = null;
          while (System.currentTimeMillis() < deadline) {
            if (!proc.isAlive()) break;
            if (trackChildren) proc.descendants().forEach(children::add);
            // If the plugin flushed a localhost proxy URL (e.g. seyirTURK's http://127.0.0.1:PORT/*.m3u8),
            // return immediately and keep the Python proxy process alive while mpv streams from it!
            if (isPlainFile(outFile) && Files.size(outFile) > 2) {
              String candidate = readResults(outFile);
              if (candidate.trim().endsWith("}")) {
                RunResult probeRes = parseRunResult(candidate, "", tempDir);
                if (probeRes.resolved() != null && isLocalProxyUrl(probeRes.resolved().url())) {
                  jsonText = candidate;
                  keepAliveProxy = true;
                  break;
                }
              }
            }
            try { Thread.sleep(100); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
          }
          if (keepAliveProxy && PluginSandbox.mode() == PluginSandbox.Mode.APPCONTAINER) {
            // Windows lets no other program connect to a container, so the player couldn't open this address.
            PluginSandbox.kill(proc);
            return errorResult("This add-on plays through its own local server, which the plugin sandbox on Windows doesn't allow.", "");
          }
          if (keepAliveProxy) {
            replaceActiveProxy(proc);
            handedOver = true;
            return parseRunResult(jsonText, logBuf.toString(StandardCharsets.UTF_8).trim(), tempDir);
          }
          if (proc.isAlive()) {
            return errorResult("Kodi add-on timed out after " + RUN_TIMEOUT_SEC + "s.", logBuf.toString(StandardCharsets.UTF_8));
          }
          try { reader.join(500); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
          String log = logBuf.toString(StandardCharsets.UTF_8).trim();

          if (!isPlainFile(outFile) || Files.size(outFile) == 0) {
            String msg = log.isEmpty() ? "Add-on exited without returning any items (exit " + proc.exitValue() + ")."
                : summarizePythonError(log);
            return errorResult(msg, log);
          }
          jsonText = readResults(outFile);
          return parseRunResult(jsonText, log, tempDir);
        } finally {
          // Every way out, so results that can't be read don't leave the add-on running.
          if (!handedOver) killTree(proc, children);
        }
      } finally {
        try { Files.deleteIfExists(outFile); } catch (IOException ignored) {}
      }
    } catch (Exception ex) {
      return errorResult(ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName(), "");
    }
  }

  /** Normalizes a Kodi plugin URL (handling relative {@code ?mode=...} or file-path prefixed URLs). */
  static String normalizePluginUrl(String rawUrl, String addonId) {
    if (rawUrl == null || rawUrl.isBlank()) return "plugin://" + addonId + "/";
    String u = rawUrl.trim();
    String l = u.toLowerCase(Locale.ROOT);
    if (l.startsWith("plugin://") || l.startsWith("http://") || l.startsWith("https://")
        || l.startsWith("rtmp://") || l.startsWith("rtsp://") || l.startsWith("udp://") || l.startsWith("magnet:")) {
      return u;
    }
    if (u.startsWith("?")) return "plugin://" + addonId + "/" + u;
    int q = u.indexOf('?');
    if (q >= 0) return "plugin://" + addonId + "/" + u.substring(q);
    return u;
  }

  /**
   * Automatically searches an installed Kodi video plugin (such as seyirTURK) for a movie or series episode
   * and returns playable stream items that can be rendered directly in the Sources panel alongside Torrentio.
   */
  static List<DiscoveredStream> searchStreamsForTitle(Path configDir, KodiZipAddons.KodiZipAddon addon,
                                                      String title, String year, boolean isSeries,
                                                      Integer season, Integer episode) {
    if (addon == null || !addon.isVideoPlugin() || title == null || title.isBlank()) return List.of();
    LAST_SEARCH_NOTICE.remove(addon.id());
    StringBuilder trace = new StringBuilder();
    try {
      ensureExtracted(configDir, addon, null);
    } catch (IOException ex) {
      LAST_SEARCH_TRACE.put(addon.id(), "extract failed: " + ex.getMessage());
      return List.of();
    }
    String addonId = addon.id();
    List<PluginItem> rootItems = runCachedMenu(configDir, addonId, "plugin://" + addonId + "/");
    trace.append("Root(").append(rootItems.size()).append("): ").append(sampleLabels(rootItems));
    if (rootItems.isEmpty()) {
      recordTrace(addonId, trace.toString());
      return List.of();
    }

    // 1. Collect Search candidates across root, Filmler/Diziler, Kategoriler, and depth-2 site folders.
    List<PluginItem> searchCandidates = new ArrayList<>();
    Set<String> seenSearchUrls = new HashSet<>();
    for (PluginItem pi : rootItems) {
      if (isSearchLabel(pi.label(), isSeries) && seenSearchUrls.add(pi.url())) searchCandidates.add(pi);
    }
    List<PluginItem> catFolders = new ArrayList<>();
    for (PluginItem pi : rootItems) {
      if (matchesCategoryLabel(pi.label(), isSeries)) catFolders.add(pi);
    }
    for (PluginItem pi : rootItems) {
      String nl = norm(pi.label());
      if ((nl.contains("kategori") || nl.contains("categor")) && !catFolders.contains(pi)) catFolders.add(pi);
    }
    List<PluginItem> depth2Sites = new ArrayList<>();
    for (int i = 0; i < Math.min(3, catFolders.size()); i++) {
      String subUrl = normalizePluginUrl(catFolders.get(i).url(), addonId);
      List<PluginItem> subItems = runCachedMenu(configDir, addonId, subUrl);
      trace.append(" | ").append(catFolders.get(i).label()).append("(").append(subItems.size()).append("): ")
          .append(sampleLabels(subItems));
      for (PluginItem si : subItems) {
        if (isSearchLabel(si.label(), isSeries) && seenSearchUrls.add(si.url())) searchCandidates.add(si);
        else if (!isMetaNoise(si.label()) && depth2Sites.size() < 4) depth2Sites.add(si);
      }
    }
    if (searchCandidates.isEmpty()) {
      for (PluginItem site : depth2Sites) {
        String siteUrl = normalizePluginUrl(site.url(), addonId);
        List<PluginItem> siteItems = runCachedMenu(configDir, addonId, siteUrl);
        for (PluginItem si : siteItems) {
          if (isSearchLabel(si.label(), isSeries) && seenSearchUrls.add(si.url())) searchCandidates.add(si);
        }
        if (searchCandidates.size() >= 3) break;
      }
    }
    trace.append(" | SearchCandidates(").append(searchCandidates.size()).append("): ").append(sampleLabels(searchCandidates));
    if (searchCandidates.isEmpty()) {
      recordTrace(addonId, trace.toString());
      return List.of();
    }

    // 2. Execute each search candidate (following nested "Arama -> Yeni Arama" sub-menus automatically!)
    List<String> queries = buildSearchQueries(title);
    List<PluginItem> searchResults = new ArrayList<>();
    for (int i = 0; i < Math.min(4, searchCandidates.size()); i++) {
      String sUrl = normalizePluginUrl(searchCandidates.get(i).url(), addonId);
      for (String q : queries) {
        RunResult sr = runSearchFollowingNested(configDir, addonId, sUrl, q, isSeries, 0);
        if (sr.resolved() != null && !sr.resolved().url().isBlank()) {
          recordTrace(addonId, trace + " | DirectResolve: " + sr.resolved().label());
          return List.of(new DiscoveredStream(addonId, addon.name(), sr.resolved().label(), addon.name(), sr.resolved()));
        }
        if (!sr.items().isEmpty()) {
          trace.append(" | Q[").append(q).append("]->").append(sr.items().size()).append(": ").append(sampleLabels(sr.items()));
          for (PluginItem pi : sr.items()) {
            if (isVipLockNotice(pi.label()) || isVipLockNotice(pi.plot())) {
              LAST_SEARCH_NOTICE.put(addonId, addon.name() + "'s built-in search requires VIP — use Browse to pick from free categories.");
            }
          }
          List<PluginItem> matched = rankTitleMatches(sr.items(), title, year);
          if (!matched.isEmpty()) {
            searchResults.addAll(matched);
            break;
          }
        } else if (!sr.error().isBlank()) {
          trace.append(" | Q[").append(q).append("]ERR: ").append(sr.error());
        }
      }
      if (!searchResults.isEmpty()) break;
    }
    if (searchResults.isEmpty()) {
      recordTrace(addonId, trace.toString());
      return List.of();
    }

    // 3. Drill down into matched movie or series episode to collect playable mirrors/streams
    List<DiscoveredStream> found = new ArrayList<>();
    for (int t = 0; t < Math.min(2, searchResults.size()); t++) {
      PluginItem match = searchResults.get(t);
      trace.append(" | Match: ").append(match.label());
      if (!isSeries) {
        collectStreamsFromLeaf(configDir, addon, match, match.label(), found);
      } else {
        collectSeriesEpisodeStreams(configDir, addon, match, season, episode, found);
      }
      if (!found.isEmpty()) break;
    }
    trace.append(" | FoundStreams=").append(found.size());
    recordTrace(addonId, trace.toString());
    return found;
  }

  private static RunResult runSearchFollowingNested(Path configDir, String addonId, String url,
                                                    String query, boolean isSeries, int depth) {
    RunResult sr = runWithAutoSelect(configDir, addonId, url, query, isSeries);
    if (sr.resolved() != null || depth >= 2 || sr.items().isEmpty()) return sr;
    // Many Kodi plugins (including Turkish ones) open a sub-folder on "Arama" containing "Yeni Arama" / "New Search".
    boolean onlySearchMenu = sr.items().size() <= 8;
    PluginItem nestedSearch = null;
    for (PluginItem pi : sr.items()) {
      String nl = norm(pi.label());
      if (nl.contains("yeni ara") || nl.contains("new search") || nl.equals("ara") || nl.equals("arama")
          || (isSeries && nl.contains("dizi") && nl.contains("ara"))
          || (!isSeries && nl.contains("film") && nl.contains("ara"))) {
        nestedSearch = pi;
        break;
      }
    }
    if (nestedSearch != null && onlySearchMenu && !nestedSearch.url().equals(url)) {
      RunResult deeper = runSearchFollowingNested(
          configDir, addonId, normalizePluginUrl(nestedSearch.url(), addonId), query, isSeries, depth + 1);
      if (!deeper.items().isEmpty() || deeper.resolved() != null) return deeper;
    }
    return sr;
  }

  private static String sampleLabels(List<PluginItem> items) {
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < Math.min(6, items.size()); i++) {
      if (i > 0) sb.append(", ");
      sb.append(items.get(i).label());
    }
    if (items.size() > 6) sb.append(", …");
    return sb.append("]").toString();
  }

  private static void recordTrace(String addonId, String msg) {
    LAST_SEARCH_TRACE.put(addonId, msg);
    System.err.println("[KodiSearch:" + addonId + "] " + msg);
  }

  /**
   * Resolves a Kodi stream item to a playable {@link PlayerOverlay.Source}. Handles plugins that return
   * {@code setResolvedUrl}, {@code xbmc.Player().play}, {@code Dialog.select} quality pickers, or one
   * final mirror list.
   */
  static PlayerOverlay.Source resolveToPlayable(Path configDir, String addonId, String addonName, PluginItem item,
                                                java.util.function.BiFunction<String, List<String>, Integer> pickOption) throws IOException {
    if (item == null || item.url().isBlank()) throw new IOException("Empty Kodi stream URL");
    if (item.isDirectStream() && !item.folder()) {
      return toPlayerSource(item, addonName);
    }
    String url = normalizePluginUrl(item.url(), addonId);
    Integer selIdx = null;
    for (int step = 0; step < 5; step++) {
      RunResult r = runPlugin(configDir, addonId, url, null, selIdx);
      selIdx = null;
      if (r.resolved() != null && !r.resolved().url().isBlank()) {
        if (r.resolved().isDirectStream()) {
          return toPlayerSource(r.resolved(), addonName);
        }
        url = normalizePluginUrl(r.resolved().url(), addonId);
        continue;
      }
      if (!r.selectOptions().isEmpty()) {
        Integer chosen = pickOption != null
            ? pickOption.apply(r.selectHeading().isBlank() ? "Choose quality / server" : r.selectHeading(), r.selectOptions())
            : 0;
        if (chosen == null || chosen < 0) return null; // user cancelled
        selIdx = chosen;
        continue;
      }
      if (!r.redirectUrl().isBlank() && !r.redirectUrl().equals(url)) {
        String red = normalizePluginUrl(r.redirectUrl(), addonId);
        if (red.startsWith("http://") || red.startsWith("https://")) {
          return toPlayerSource(new PluginItem(item.label(), "", red, false, true, "", "", "", "", "", List.of()), addonName);
        }
        url = red;
        continue;
      }
      if (!r.items().isEmpty()) {
        // Direct stream inside single item or let user pick among sub-mirrors
        List<PluginItem> candidates = r.items();
        PluginItem picked;
        if (candidates.size() == 1) {
          picked = candidates.get(0);
        } else if (pickOption != null) {
          List<String> labels = new ArrayList<>();
          for (PluginItem c : candidates) labels.add(c.label() + (c.label2().isBlank() ? "" : " · " + c.label2()));
          Integer chosen = pickOption.apply("Choose source (" + addonName + ")", labels);
          if (chosen == null || chosen < 0 || chosen >= candidates.size()) return null;
          picked = candidates.get(chosen);
        } else {
          picked = candidates.get(0);
        }
        if (picked.isDirectStream() && !picked.folder()) {
          return toPlayerSource(picked, addonName);
        }
        url = normalizePluginUrl(picked.url(), addonId);
        continue;
      }
      if (!r.error().isBlank()) throw new IOException(r.error());
      break;
    }
    throw new IOException(addonName + " did not return a playable stream URL for this item.");
  }

  private static List<PluginItem> runCachedMenu(Path configDir, String addonId, String url) {
    String key = addonId + "|" + url;
    CachedMenu cm = MENU_CACHE.get(key);
    long now = System.currentTimeMillis();
    if (cm != null && now - cm.atMs() < MENU_CACHE_TTL_MS) return cm.items();
    RunResult r = runPlugin(configDir, addonId, url, null, null);
    if (!r.items().isEmpty()) {
      MENU_CACHE.put(key, new CachedMenu(now, r.items()));
      return r.items();
    }
    return List.of();
  }

  private static RunResult runWithAutoSelect(Path configDir, String addonId, String url, String query, boolean isSeries) {
    RunResult r = runPlugin(configDir, addonId, url, query, null);
    if (!r.selectOptions().isEmpty()) {
      int best = 0;
      for (int i = 0; i < r.selectOptions().size(); i++) {
        String opt = norm(r.selectOptions().get(i));
        if (isSeries && (opt.contains("dizi") || opt.contains("series") || opt.contains("tv"))) { best = i; break; }
        if (!isSeries && (opt.contains("film") || opt.contains("movie"))) { best = i; break; }
      }
      r = runPlugin(configDir, addonId, url, query, best);
    }
    if (r.items().isEmpty() && !r.redirectUrl().isBlank() && !r.redirectUrl().equals(url)) {
      r = runPlugin(configDir, addonId, normalizePluginUrl(r.redirectUrl(), addonId), query, null);
    }
    return r;
  }

  private static void collectSeriesEpisodeStreams(Path configDir, KodiZipAddons.KodiZipAddon addon, PluginItem showItem,
                                                  Integer season, Integer episode, List<DiscoveredStream> out) {
    String addonId = addon.id();
    RunResult showRes = runPlugin(configDir, addonId, normalizePluginUrl(showItem.url(), addonId), null, null);
    if (showRes.items().isEmpty()) {
      if (showRes.resolved() != null && !showRes.resolved().url().isBlank()) {
        out.add(new DiscoveredStream(addonId, addon.name(), showItem.label(), addon.name(), showRes.resolved()));
      }
      return;
    }
    int sNum = season != null ? season : 1;
    int eNum = episode != null ? episode : 1;

    // 1. Check if episodes are listed directly under the show
    PluginItem directEp = findMatchingEpisode(showRes.items(), sNum, eNum);
    if (directEp != null) {
      collectStreamsFromLeaf(configDir, addon, directEp, showItem.label() + " · " + directEp.label(), out);
      if (!out.isEmpty()) return;
    }

    // 2. Otherwise find the matching season folder, then the episode inside it
    PluginItem seasonFolder = findMatchingSeason(showRes.items(), sNum);
    if (seasonFolder != null) {
      RunResult seasonRes = runPlugin(configDir, addonId, normalizePluginUrl(seasonFolder.url(), addonId), null, null);
      PluginItem ep = findMatchingEpisode(seasonRes.items(), sNum, eNum);
      if (ep != null) {
        collectStreamsFromLeaf(configDir, addon, ep, showItem.label() + " · " + ep.label(), out);
      }
    }
  }

  private static void collectStreamsFromLeaf(Path configDir, KodiZipAddons.KodiZipAddon addon, PluginItem leaf,
                                             String contextTitle, List<DiscoveredStream> out) {
    if (leaf.isDirectStream() && !leaf.folder()) {
      out.add(new DiscoveredStream(addon.id(), addon.name(), leaf.label(), contextTitle, leaf));
      return;
    }
    if (!leaf.folder() && leaf.playable()) {
      out.add(new DiscoveredStream(addon.id(), addon.name(), leaf.label(), contextTitle, leaf));
      return;
    }
    // Open the movie / episode folder to list its mirrors / dub-sub sources (e.g. Vidmoly, Ok.ru, 1080p)
    RunResult res = runPlugin(configDir, addon.id(), normalizePluginUrl(leaf.url(), addon.id()), null, null);
    if (res.resolved() != null && !res.resolved().url().isBlank()) {
      out.add(new DiscoveredStream(addon.id(), addon.name(), leaf.label(), contextTitle, res.resolved()));
      return;
    }
    if (!res.selectOptions().isEmpty()) {
      // The plugin itself pops up a quality/mirror selector when played -> expose the leaf directly as playable!
      out.add(new DiscoveredStream(addon.id(), addon.name(), leaf.label(),
          contextTitle + " · " + res.selectOptions().size() + " sources", leaf));
      return;
    }
    int added = 0;
    for (PluginItem pi : res.items()) {
      if (isMetaNoise(pi.label())) continue;
      String det = pi.plot().isBlank() ? (pi.label2().isBlank() ? contextTitle : pi.label2()) : pi.plot();
      out.add(new DiscoveredStream(addon.id(), addon.name(), pi.label(), det, pi));
      if (++added >= 16) break;
    }
    if (added == 0 && !leaf.url().isBlank()) {
      out.add(new DiscoveredStream(addon.id(), addon.name(), leaf.label(), contextTitle, leaf));
    }
  }

  private static boolean isSearchLabel(String label, boolean isSeries) {
    String n = norm(label);
    if (n.isEmpty()) return false;
    boolean hasSearch = n.equals("ara") || n.equals("arama") || n.equals("arat") || n.equals("bul") || n.equals("search")
        || n.contains(" ara") || n.startsWith("ara ") || n.contains("arama") || n.contains("arat")
        || n.contains("bul") || n.contains("sorgu") || n.contains("search") || n.contains("find");
    if (!hasSearch) return false;
    // Avoid picking "Film Ara" when searching for a series if possible
    if (isSeries && n.contains("film") && !n.contains("dizi")) return false;
    if (!isSeries && n.contains("dizi") && !n.contains("film")) return false;
    return true;
  }

  private static boolean matchesCategoryLabel(String label, boolean isSeries) {
    String n = norm(label);
    if (isSeries) return n.contains("dizi") || n.contains("series") || n.contains("tv show");
    return n.contains("film") || n.contains("movie");
  }

  private static boolean isVipLockNotice(String s) {
    String n = norm(s);
    return n.contains("vip olmaniz") || n.contains("vip uye") || n.contains("foruma bakabilirsiniz")
        || (n.contains("vip") && (n.contains("gerekiyor") || n.contains("ozelligi")));
  }

  private static boolean isMetaNoise(String label) {
    String n = norm(label);
    return isVipLockNotice(label) || n.contains("fragman") || n.contains("trailer")
        || n.contains("favori") || n.contains("ayar");
  }

  private static List<String> buildSearchQueries(String title) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    String trimmed = title == null ? "" : title.trim();
    if (!trimmed.isEmpty()) out.add(trimmed);
    int colon = trimmed.indexOf(':');
    if (colon > 2) {
      String before = trimmed.substring(0, colon).trim();
      String after = trimmed.substring(colon + 1).trim();
      if (before.toLowerCase(Locale.ROOT).startsWith("the ")) before = before.substring(4).trim();
      if (before.length() >= 3) out.add(before);
      if (after.length() >= 4) out.add(after);
    } else if (trimmed.toLowerCase(Locale.ROOT).startsWith("the ") && trimmed.length() > 6) {
      out.add(trimmed.substring(4).trim());
    }
    return new ArrayList<>(out);
  }

  private static List<PluginItem> rankTitleMatches(List<PluginItem> items, String title, String year) {
    String target = norm(title);
    String shortTarget = title != null && title.contains(":") ? norm(title.substring(0, title.indexOf(':'))) : target;
    String[] targetWords = target.split("\\s+");
    record Scored(PluginItem item, int score) {}
    List<Scored> scored = new ArrayList<>();
    for (PluginItem pi : items) {
      String nl = norm(pi.label());
      if (nl.isEmpty() || isVipLockNotice(pi.label()) || isVipLockNotice(pi.plot())
          || isSearchLabel(pi.label(), false) || isSearchLabel(pi.label(), true)) continue;
      int score = 0;
      if (nl.equals(target) || (!shortTarget.isEmpty() && nl.equals(shortTarget))) score += 100;
      else if (nl.startsWith(target + " ") || nl.contains(" " + target + " ") || nl.endsWith(" " + target)) score += 80;
      else if (nl.contains(target) || (shortTarget.length() >= 4 && nl.contains(shortTarget))) score += 70;
      else {
        int hits = 0;
        int meaningful = 0;
        for (String w : targetWords) {
          if (w.length() >= 3 && !w.equals("the") && !w.equals("and")) {
            meaningful++;
            if (nl.contains(w)) hits++;
          }
        }
        if (meaningful > 0 && hits == meaningful) score += 60;
        else if (meaningful >= 2 && hits * 2 >= meaningful) score += 40;
      }
      if (score > 0 && year != null && year.length() >= 4
          && (nl.contains(year.substring(0, 4)) || (!pi.year().isEmpty() && year.startsWith(pi.year())))) {
        score += 20;
      }
      if (score >= 40) scored.add(new Scored(pi, score));
    }
    scored.sort((a, b) -> Integer.compare(b.score(), a.score()));
    List<PluginItem> out = new ArrayList<>();
    for (Scored s : scored) out.add(s.item());
    return out;
  }

  private static PluginItem findMatchingSeason(List<PluginItem> items, int season) {
    Pattern p = Pattern.compile("(?i)(?:^|\\b)(?:sezon\\s*0?" + season + "|0?" + season + "\\.?\\s*sezon|season\\s*0?" + season + "|s0?" + season + ")(?:\\b|$)");
    for (PluginItem pi : items) {
      if (p.matcher(norm(pi.label())).find()) return pi;
    }
    return null;
  }

  private static PluginItem findMatchingEpisode(List<PluginItem> items, int season, int episode) {
    String s2 = String.format(Locale.ROOT, "%02d", season);
    String e2 = String.format(Locale.ROOT, "%02d", episode);
    Pattern exact = Pattern.compile("(?i)(?:s0?" + season + "\\s*e0?" + episode + "\\b|" + season + "x0?" + episode + "\\b|"
        + "0?" + season + "\\.?\\s*sezon\\s*0?" + episode + "\\.?\\s*bolum)");
    for (PluginItem pi : items) {
      if (exact.matcher(norm(pi.label())).find()) return pi;
    }
    Pattern epOnly = Pattern.compile("(?i)(?:^|\\b)(?:0?" + episode + "\\.?\\s*bolum|bolum\\s*0?" + episode
        + "|episode\\s*0?" + episode + "|ep\\.?\\s*0?" + episode + "|e" + e2 + ")(?:\\b|$)");
    for (PluginItem pi : items) {
      if (epOnly.matcher(norm(pi.label())).find()) return pi;
    }
    // Check for "S01E01" in label2 or url
    String token = "s" + s2 + "e" + e2;
    for (PluginItem pi : items) {
      if (norm(pi.label2()).contains(token) || norm(pi.url()).contains(token)) return pi;
    }
    return null;
  }

  private static String norm(String s) {
    if (s == null || s.isEmpty()) return "";
    String t = s.toLowerCase(Locale.ROOT)
        .replace('ı', 'i').replace('İ', 'i').replace('ğ', 'g').replace('ü', 'u')
        .replace('ş', 's').replace('ö', 'o').replace('ç', 'c');
    return t.replaceAll("[^a-z0-9]+", " ").trim();
  }
  /**
   * Converts a Kodi resolved stream URL (including pipe-separated headers like
   * {@code https://.../master.m3u8|User-Agent=...&Referer=...&verifypeer=false} and
   * {@code inputstream.adaptive.stream_headers}) into a {@link PlayerOverlay.Source}
   * ready to play inside CosmiStream's built-in mpv player.
   */
  static PlayerOverlay.Source toPlayerSource(PluginItem item, String label) {
    String raw = item.url() == null ? "" : item.url().trim();
    if (raw.startsWith("//")) raw = "https:" + raw;
    String streamUrl = raw;
    Map<String, String> props = new LinkedHashMap<>();
    List<String> extraHeaders = new ArrayList<>();
    StringBuilder headerBlob = new StringBuilder();
    int pipe = raw.indexOf('|');
    if (pipe > 0) {
      streamUrl = raw.substring(0, pipe).trim();
      headerBlob.append(raw.substring(pipe + 1));
    }
    if (item.streamHeaders() != null && !item.streamHeaders().isBlank()) {
      if (headerBlob.length() > 0) headerBlob.append('&');
      headerBlob.append(item.streamHeaders().trim());
    }
    if (headerBlob.length() > 0) {
      for (String pair : headerBlob.toString().split("&")) {
        int eq = pair.indexOf('=');
        if (eq <= 0) continue;
        String k = stripCrlf(urlDecode(pair.substring(0, eq))).trim();
        String v = stripCrlf(urlDecode(pair.substring(eq + 1))).trim();
        if (k.isEmpty() || v.isEmpty()) continue;
        if ("user-agent".equalsIgnoreCase(k)) {
          props.put("user-agent", v);
        } else if ("referer".equalsIgnoreCase(k) || "referrer".equalsIgnoreCase(k)) {
          props.put("referrer", v);
        } else if ("verifypeer".equalsIgnoreCase(k)) {
          // Never allow untrusted plugin URLs to disable TLS certificate verification.
        } else if (!"seekable".equalsIgnoreCase(k) && !"connection-timeout".equalsIgnoreCase(k)) {
          extraHeaders.add(k + ": " + v);
        }
      }
    }
    // If the resolved URL is a hoster embed page (Vidmoly, OK.ru, Streamtape, Doodstream, Filemoon, etc.),
    // extract the direct HLS/MP4 stream + Referer automatically via CosmiStream's built-in extractors.
    if (VideoExtractors.canExtract(streamUrl)) {
      VideoExtractors.Extracted ex = VideoExtractors.tryExtract(streamUrl, props.get("referrer"));
      if (ex != null && ex.url() != null && !ex.url().isBlank()) {
        streamUrl = ex.url();
        for (Map.Entry<String, String> he : ex.headers().entrySet()) {
          props.putIfAbsent(he.getKey(), he.getValue());
        }
      }
    }
    // Many streaming CDNs block mpv's default libmpv User-Agent; supply a standard browser UA if plugin didn't set one.
    if ((streamUrl.startsWith("http://") || streamUrl.startsWith("https://")) && !props.containsKey("user-agent")) {
      props.put("user-agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
    }
    // The add-on chose this, and mpv runs outside its sandbox: web addresses only (its local proxy is one), never
    // a file, a Windows share or one of mpv's own protocols.
    if (!isWebUrl(streamUrl)) throw new IllegalArgumentException("unsupported link type");
    if (!extraHeaders.isEmpty()) {
      // EmbeddedMpv splits newline-separated http-header-fields into a JSON array so commas in headers stay intact.
      props.put("http-header-fields", String.join("\n", extraHeaders));
    }
    List<PlayerOverlay.ExternalSub> subs = new ArrayList<>();
    if (item.subtitles() != null) {
      int idx = 1;
      for (String subUrl : item.subtitles()) {
        if (subUrl != null && !subUrl.isBlank()) {
          String su = subUrl.trim();
          if (su.startsWith("//")) su = "https:" + su;
          subs.add(new PlayerOverlay.ExternalSub(su, "Subtitle " + idx, "", idx == 1));
          idx++;
        }
      }
    }
    return new PlayerOverlay.Source(streamUrl, props, subs, 0, label);
  }

  // ---------- Internals: download, extract, dependency resolution ----------

  private static KodiZipAddons.KodiZipAddon downloadAndImportZip(Path configDir, String zipUrl, String fallbackId) throws IOException {
    requireHttpsUrl(zipUrl);
    byte[] bytes = StremioAddons.fetchBytes(zipUrl, "application/zip, application/octet-stream, */*", (int) Math.min(MAX_ZIP_BYTES, 48 * 1024 * 1024));
    Path tmp = Files.createTempFile("cosmi-kodi-dl-" + (fallbackId == null ? "addon" : fallbackId.replaceAll("[^A-Za-z0-9._-]", "_")), ".zip");
    try {
      Files.write(tmp, bytes);
      return KodiZipAddons.importZip(configDir, tmp);
    } finally {
      try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
    }
  }

  private static Path extractZipToRuntime(Path configDir, Path zipPath, String addonId) throws IOException {
    if (!KodiZipAddons.isValidAddonId(addonId)) throw new IOException("Invalid addon id: " + addonId);
    Path base = addonsDir(configDir).toAbsolutePath().normalize();
    Files.createDirectories(base);
    // Find prefix containing addon.xml so nested archive wrappers (e.g. repo-main/plugin.video.foo/addon.xml) extract cleanly to addons/<id>/
    String prefix = findAddonPrefixInZip(zipPath);
    Path targetRoot = base.resolve(addonId).normalize();
    if (!base.equals(targetRoot.getParent())) throw new IOException("Invalid addon id: " + addonId);
    Files.createDirectories(targetRoot);

    long totalOut = 0L;
    int entries = 0;
    try (InputStream fis = Files.newInputStream(zipPath); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry e;
      byte[] buf = new byte[16 * 1024];
      while ((e = zis.getNextEntry()) != null && entries++ < 8000) {
        String name = e.getName().replace('\\', '/');
        if (name.isBlank() || name.startsWith("/") || name.contains("..")) continue;
        String rel;
        if (!prefix.isEmpty()) {
          if (!name.startsWith(prefix)) continue;
          rel = name.substring(prefix.length());
        } else {
          rel = name;
        }
        if (rel.isBlank()) continue;
        Path dest = targetRoot.resolve(rel).normalize();
        if (!dest.startsWith(targetRoot)) continue;
        if (e.isDirectory()) {
          Files.createDirectories(dest);
        } else {
          if (dest.getParent() != null) Files.createDirectories(dest.getParent());
          try (java.io.OutputStream out = Files.newOutputStream(dest)) {
            int n;
            while ((n = zis.read(buf)) >= 0) {
              totalOut += n;
              if (totalOut > MAX_ZIP_BYTES * 4) throw new IOException("Uncompressed ZIP exceeds limit");
              out.write(buf, 0, n);
            }
          }
        }
      }
    }
    return targetRoot;
  }

  private static String findAddonPrefixInZip(Path zipPath) throws IOException {
    String best = "";
    int bestDepth = Integer.MAX_VALUE;
    try (InputStream fis = Files.newInputStream(zipPath); ZipInputStream zis = new ZipInputStream(fis)) {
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

  /**
   * Asked (from a background thread) before missing dependencies are installed. Receives one human-readable line
   * per add-on ({@code id version - host}) and returns true to install them all. When unset, nothing is installed.
   */
  static volatile java.util.function.Predicate<List<String>> dependencyConsent = null;

  private record PendingDep(RepoAddon addon, Path zip) {}

  private static void resolveDependencies(Path configDir, Path addonDir, List<RepoAddon> repoCatalog,
                                          Set<String> visited, Consumer<String> onStatus) {
    Path xmlPath = addonDir.resolve("addon.xml");
    if (!Files.isRegularFile(xmlPath)) return;
    String xml;
    try { xml = Files.readString(xmlPath, StandardCharsets.UTF_8); } catch (IOException ex) { return; }
    // Phase 1: download (never extract or run) every missing transitive dependency, reading each ZIP's addon.xml
    // for its own requirements, so the user can see the complete list before anything is installed.
    List<PendingDep> plan = new ArrayList<>();
    Object[] officialCache = {null};
    try {
      collectDependencies(configDir, parseRequires(xml), repoCatalog, visited, onStatus, plan, officialCache);
      if (plan.isEmpty()) return;
      List<String> lines = new ArrayList<>();
      for (PendingDep d : plan) {
        String host = "";
        try { host = java.net.URI.create(d.addon().zipUrl()).getHost(); } catch (RuntimeException ignored) {}
        lines.add(d.addon().id() + (d.addon().version().isBlank() ? "" : " " + d.addon().version())
            + "  \u2014  " + (host == null ? "" : host));
      }
      java.util.function.Predicate<List<String>> consent = dependencyConsent;
      if (consent == null || !consent.test(lines)) {
        if (onStatus != null) onStatus.accept("Dependencies not installed (declined).");
        return;
      }
      // Phase 2: install what the user approved.
      for (PendingDep d : plan) {
        if (onStatus != null) onStatus.accept("Installing dependency " + d.addon().id() + "\u2026");
        try {
          extractZipToRuntime(configDir, d.zip(), d.addon().id());
        } catch (IOException ignored) {
          // Best-effort: some optional/system modules (requests, bs4, etc.) exist in host Python
        }
      }
    } finally {
      for (PendingDep d : plan) {
        try { Files.deleteIfExists(d.zip()); } catch (IOException ignored) {}
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static void collectDependencies(Path configDir, List<String> deps, List<RepoAddon> repoCatalog,
                                          Set<String> visited, Consumer<String> onStatus,
                                          List<PendingDep> plan, Object[] officialCache) {
    if (deps.isEmpty()) return;
    Map<String, RepoAddon> catalogIndex = new LinkedHashMap<>();
    for (RepoAddon ra : repoCatalog) catalogIndex.putIfAbsent(ra.id().toLowerCase(Locale.ROOT), ra);

    for (String depId : deps) {
      if (!KodiZipAddons.isValidAddonId(depId)) continue;
      String key = depId.toLowerCase(Locale.ROOT);
      if (key.startsWith("xbmc.") || key.startsWith("kodi.") || !visited.add(key)) continue;
      Path existing = addonsDir(configDir).resolve(depId);
      if (Files.isRegularFile(existing.resolve("addon.xml"))) {
        try {
          collectDependencies(configDir, parseRequires(Files.readString(existing.resolve("addon.xml"), StandardCharsets.UTF_8)),
              repoCatalog, visited, onStatus, plan, officialCache);
        } catch (IOException ignored) {}
        continue;
      }
      // Also check if user already has it installed in local ~/.kodi/addons/
      Path localKodi = Path.of(System.getProperty("user.home", "."), ".kodi", "addons", depId);
      if (Files.isRegularFile(localKodi.resolve("addon.xml"))) {
        continue;
      }
      RepoAddon found = catalogIndex.get(key);
      if (found == null) {
        // Search any installed custom Kodi repos first, then official Kodi Omega mirror
        if (officialCache[0] == null) officialCache[0] = loadOfficialKodiDeps(configDir);
        for (RepoAddon oa : (List<RepoAddon>) officialCache[0]) {
          if (oa.id().equalsIgnoreCase(depId)) { found = oa; break; }
        }
      }
      if (found != null && !found.zipUrl().isBlank() && KodiZipAddons.isValidAddonId(found.id())) {
        Path tmp = null;
        try {
          requireHttpsUrl(found.zipUrl());
          if (onStatus != null) onStatus.accept("Checking dependency " + depId + "\u2026");
          byte[] bytes = StremioAddons.fetchBytes(found.zipUrl(), "application/zip, */*", 24 * 1024 * 1024);
          tmp = Files.createTempFile("cosmi-kodi-dep-", ".zip");
          Files.write(tmp, bytes);
          Path owned = tmp;
          plan.add(new PendingDep(found, owned));
          tmp = null; // owned by the plan now
          String depXml = readAddonXmlFromZip(owned);
          if (depXml != null) {
            collectDependencies(configDir, parseRequires(depXml), repoCatalog, visited, onStatus, plan, officialCache);
          }
        } catch (IOException ignored) {
          // Best-effort: some optional/system modules (requests, bs4, etc.) exist in host Python
        } finally {
          if (tmp != null) {
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
          }
        }
      }
    }
  }

  private static List<RepoAddon> loadOfficialKodiDeps(Path configDir) {
    List<RepoAddon> out = new ArrayList<>();
    // Include any installed custom Kodi repositories first
    for (KodiZipAddons.KodiZipAddon kz : KodiZipAddons.loadInstalled(configDir)) {
      if (kz.enabled() && kz.isRepository()) {
        try { out.addAll(fetchRepoAddons(kz)); } catch (IOException ignored) {}
      }
    }
    Path cache = configDir.resolve("marketplace-kodi.xml");
    try {
      String xml = Files.isRegularFile(cache)
          ? Files.readString(cache, StandardCharsets.UTF_8)
          : fetchXmlMaybeGzip(AddonMarketplace.KODI_REPO_URL);
      out.addAll(parseAddonsXml(xml, AddonMarketplace.KODI_MIRROR_BASE));
    } catch (IOException ignored) {}
    return out;
  }

  private static String fetchXmlMaybeGzip(String url) throws IOException {
    requireHttpsUrl(url);
    byte[] raw = StremioAddons.fetchBytes(url, "application/gzip, application/xml, text/xml, */*", MAX_XML_BYTES);
    if (raw.length >= 2 && (raw[0] & 0xFF) == 0x1F && (raw[1] & 0xFF) == 0x8B) {
      try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(raw))) {
        return new String(readCapped(gz, MAX_XML_BYTES), StandardCharsets.UTF_8);
      }
    }
    return new String(raw, StandardCharsets.UTF_8);
  }

  private static String readAddonXmlFromZip(Path zipPath) throws IOException {
    String best = null;
    int bestDepth = Integer.MAX_VALUE;
    try (InputStream fis = Files.newInputStream(zipPath); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry e;
      int seen = 0;
      while ((e = zis.getNextEntry()) != null && seen++ < 2000) {
        if (e.isDirectory()) continue;
        String name = e.getName().replace('\\', '/');
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.equals("addon.xml") || lower.endsWith("/addon.xml")) {
          int depth = name.split("/").length;
          if (depth <= 4 && depth < bestDepth) {
            bestDepth = depth;
            best = new String(readCapped(zis, MAX_XML_BYTES), StandardCharsets.UTF_8);
            if (depth <= 2) break;
          }
        }
      }
    }
    return best;
  }

  private static byte[] readCapped(InputStream in, int maxBytes) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[16 * 1024];
    int total = 0;
    int n;
    while ((n = in.read(buf)) >= 0) {
      total += n;
      if (total > maxBytes) throw new IOException("Kodi XML exceeds size limit");
      out.write(buf, 0, n);
    }
    return out.toByteArray();
  }

  private static void requireHttpsUrl(String url) throws IOException {
    if (url == null || url.isBlank()) throw new IOException("Missing URL");
    try {
      java.net.URI u = new java.net.URI(url.trim());
      String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
      String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
      if (u.getRawUserInfo() == null && !host.isEmpty()) {
        if (scheme.equals("https")) return;
        // Plain http only to this machine (host must match exactly: "http://localhost.evil.com" is not local).
        if (scheme.equals("http") && (host.equals("127.0.0.1") || host.equals("localhost")
            || host.equals("[::1]") || host.equals("::1"))) return;
      }
    } catch (java.net.URISyntaxException ignored) {}
    throw new IOException("Only HTTPS URLs are allowed for Kodi repository and add-on downloads: " + url);
  }

  private static String stripCrlf(String s) {
    if (s == null) return "";
    return s.replace("\r", "").replace("\n", "");
  }

  /**
   * The add-on and everything it imports, directly or not: breadth first in the order declared, id → installed
   * folder (null when not installed). Folders in CosmiStream's runtime win over {@code ~/.kodi/addons}.
   */
  private static Map<String, Path> dependencyClosure(Path configDir, String addonId) {
    List<Path> roots = List.of(addonsDir(configDir).toAbsolutePath().normalize(),
        Path.of(System.getProperty("user.home", "."), ".kodi", "addons").toAbsolutePath().normalize());
    Map<String, Path> out = new LinkedHashMap<>();
    ArrayDeque<String> todo = new ArrayDeque<>(List.of(addonId));
    while (!todo.isEmpty() && out.size() < 256) {
      String id = todo.removeFirst();
      if (!KodiZipAddons.isValidAddonId(id) || out.containsKey(id)) continue;
      out.put(id, null);
      for (Path root : roots) {
        Path dir = root.resolve(id).normalize();
        if (!root.equals(dir.getParent()) || !Files.isRegularFile(dir.resolve("addon.xml"))) continue;
        out.put(id, dir);
        try {
          for (String dep : parseRequires(Files.readString(dir.resolve("addon.xml"), StandardCharsets.UTF_8))) {
            if (!dep.startsWith("xbmc.") && !dep.equals("kodi.resource")) todo.addLast(dep);
          }
        } catch (IOException ignored) {}
        break;
      }
    }
    return out;
  }

  /** The shim, the add-on, and the libraries of the modules it declares; no other installed module. */
  private static List<String> buildPythonPath(Path configDir, Path addonDir, String addonId) {
    LinkedHashSet<String> paths = new LinkedHashSet<>();
    paths.add(shimDir(configDir).toAbsolutePath().toString());
    paths.add(addonDir.toAbsolutePath().toString());
    for (Path dir : dependencyClosure(configDir, addonId).values()) {
      if (dir != null) addModuleLibs(dir, paths);
    }
    return new ArrayList<>(paths);
  }

  private static void addModuleLibs(Path dir, Set<String> out) {
    try {
      String xml = Files.readString(dir.resolve("addon.xml"), StandardCharsets.UTF_8);
      Matcher em = EXT_TAG_RE.matcher(xml);
      while (em.find()) {
        Map<String, String> attrs = parseAttrs(em.group(1));
        if ("xbmc.python.module".equalsIgnoreCase(attrs.get("point"))) {
          String lib = clean(attrs.get("library"));
          Path libPath = (lib.isEmpty() ? dir.resolve("lib") : dir.resolve(lib)).normalize();
          if (libPath.startsWith(dir) && Files.isDirectory(libPath)) out.add(libPath.toString());
        }
      }
    } catch (IOException ignored) {}
  }

  private static String findEntryPoint(Path addonDir) throws IOException {
    Path normDir = addonDir.toAbsolutePath().normalize();
    String xml = Files.readString(normDir.resolve("addon.xml"), StandardCharsets.UTF_8);
    Matcher em = EXT_TAG_RE.matcher(xml);
    while (em.find()) {
      Map<String, String> attrs = parseAttrs(em.group(1));
      String pt = clean(attrs.get("point")).toLowerCase(Locale.ROOT);
      if (pt.equals("xbmc.python.pluginsource") || pt.equals("xbmc.python.script")) {
        String lib = clean(attrs.get("library"));
        if (!lib.isEmpty()) {
          Path candidate = normDir.resolve(lib).normalize();
          if (candidate.startsWith(normDir) && Files.isRegularFile(candidate)) return lib;
        }
      }
    }
    for (String fallback : List.of("default.py", "addon.py", "main.py")) {
      if (Files.isRegularFile(normDir.resolve(fallback))) return fallback;
    }
    return null;
  }

  /** The add-on's results file, only if it is still a regular file (not a symlink the add-on swapped in). */
  private static boolean isPlainFile(Path f) {
    return Files.isRegularFile(f, java.nio.file.LinkOption.NOFOLLOW_LINKS);
  }

  private static String readResults(Path f) throws IOException {
    try (var ch = java.nio.channels.FileChannel.open(f, java.nio.file.StandardOpenOption.READ,
        java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
      long size = ch.size();
      if (size > 16L * 1024 * 1024) throw new IOException("Kodi add-on returned too much data");
      java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate((int) size);
      while (buf.hasRemaining() && ch.read(buf) >= 0) {}
      return new String(buf.array(), 0, buf.position(), StandardCharsets.UTF_8);
    }
  }

  /**
   * Add-on ids whose profile ({@code userdata/addon_data/<id>}) this add-on may write: its own, and those of the
   * script modules it imports (script.module.resolveurl keeps its settings there). Never another add-on's just
   * because addon.xml names it: its settings hold that add-on's logins.
   */
  private static List<String> profileIdsFor(Path configDir, String addonId) {
    List<String> ids = new ArrayList<>(List.of(addonId));
    for (String id : dependencyClosure(configDir, addonId).keySet()) {
      if (!id.equals(addonId) && id.startsWith("script.module.")) ids.add(id);
    }
    return ids;
  }

  /** python3 as an absolute path that also exists inside the sandbox (host /usr, or the Flatpak runtime). */
  private static String sandboxPython(String found) throws IOException {
    if (!PluginSandbox.isolated()) return found;
    if (Platform.isMac() || Platform.isWindows()) {
      // Whichever python3 is on PATH (Homebrew, python.org, the command line tools): the sandbox covers its folder.
      String full = Path.of(found).isAbsolute() ? found : Platform.which(found);
      if (full == null) throw new IOException("python3 was not found on PATH.");
      return full;
    }
    for (String c : List.of("/usr/bin/python3", "/usr/local/bin/python3")) {
      if (Files.isExecutable(Path.of(c))) return c;
    }
    // GNU Guix: python3 from the profile, run by its /gnu/store path (the store is bound into the sandbox).
    String w = PluginSandbox.isGuix() ? Platform.which("python3") : null;
    if (w != null) {
      Path real = Path.of(w).toRealPath();
      if (real.startsWith("/gnu/store")) return real.toString();
    }
    throw new IOException("Python 3 must be installed (in /usr/bin, or a Guix profile) to run Kodi add-ons in the plugin sandbox.");
  }

  private static String findPython3() {
    String cached = cachedPython3;
    if (cached != null) return cached;
    // python.org's Windows installer has no python3.exe, only python.exe (and py.exe).
    for (String cand : Platform.isWindows() ? List.of("python3", "python")
        : List.of("python3", "/usr/bin/python3", "/usr/local/bin/python3")) {
      try {
        Process p = new ProcessBuilder(cand, "--version")
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start();
        if (p.waitFor(3, TimeUnit.SECONDS)) {
          if (p.exitValue() == 0) {
            cachedPython3 = cand;
            return cand;
          }
        } else {
          p.destroyForcibly();
        }
      } catch (Exception ignored) {}
    }
    return null;
  }

  private static RunResult parseRunResult(String jsonText, String log, Path tempDir) {
    try {
      Map<String, Object> root = Json.obj(Json.parse(jsonText, MAX_XML_BYTES));
      if (root == null) return errorResult("Unexpected plugin response.", log);
      List<PluginItem> items = new ArrayList<>();
      List<Object> arr = Json.arr(root.get("items"));
      if (arr != null) {
        for (Object o : arr) {
          PluginItem pi = parseItem(Json.obj(o), tempDir);
          if (pi != null) items.add(pi);
        }
      }
      PluginItem resolved = parseItem(Json.obj(root.get("resolved")), tempDir);
      String redirect = clean(Json.str(root, "redirect"));
      String inputHeading = clean(Json.str(root, "inputHeading"));
      String inputDefault = clean(Json.str(root, "inputDefault"));
      String selectHeading = clean(Json.str(root, "selectHeading"));
      List<String> selectOptions = new ArrayList<>();
      List<Object> so = Json.arr(root.get("selectOptions"));
      if (so != null) for (Object x : so) if (x instanceof String s) selectOptions.add(stripKodiTags(s));
      List<String> notices = new ArrayList<>();
      List<Object> no = Json.arr(root.get("notices"));
      if (no != null) for (Object x : no) if (x instanceof String s && !s.isBlank()) notices.add(stripKodiTags(s));
      String err = clean(Json.str(root, "error"));
      return new RunResult(items, resolved, redirect, inputHeading, inputDefault, selectHeading, selectOptions, notices, err, log);
    } catch (Exception ex) {
      return errorResult("Couldn't read Kodi plugin output: " + ex.getMessage(), log);
    }
  }

  private static PluginItem parseItem(Map<String, Object> m, Path tempDir) {
    if (m == null) return null;
    String url = clean(Json.str(m, "url"));
    String label = stripKodiTags(clean(Json.str(m, "label")));
    if (url.isEmpty() && label.isEmpty()) return null;
    if (label.isEmpty()) label = url;
    List<String> subs = new ArrayList<>();
    List<Object> sa = Json.arr(m.get("subtitles"));
    if (sa != null) for (Object x : sa) if (x instanceof String s && isSafeSubtitle(s.trim(), tempDir)) subs.add(s);
    return new PluginItem(
        label,
        stripKodiTags(clean(Json.str(m, "label2"))),
        url,
        Boolean.TRUE.equals(m.get("folder")),
        Boolean.TRUE.equals(m.get("playable")),
        clean(Json.str(m, "thumb")),
        clean(Json.str(m, "fanart")),
        stripKodiTags(clean(Json.str(m, "plot"))),
        clean(Json.str(m, "year")),
        clean(Json.str(m, "mediaType")),
        subs,
        clean(Json.str(m, "streamHeaders"))
    );
  }

  private static boolean isWebUrl(String url) {
    return url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8);
  }

  /**
   * A subtitle the player may open: a web address, or a subtitle file the add-on saved in its own temp folder.
   * The content is checked too, because mpv goes by it, not the name: an EDL or playlist named .srt would open
   * other files.
   */
  private static boolean isSafeSubtitle(String s, Path tempDir) {
    if (s.startsWith("//") || isWebUrl(s)) return true; // "//host" gets "https:" in toPlayerSource
    if (!s.toLowerCase(Locale.ROOT).matches("(?s).+\\.(srt|vtt|ass|ssa)")) return false;
    try {
      Path p = Path.of(s);
      // Compared as text first: resolving a Windows share would already connect to it.
      if (!p.isAbsolute() || !p.normalize().startsWith(tempDir)) return false;
      Path real = p.toRealPath();
      if (!real.startsWith(tempDir.toRealPath()) || !Files.isRegularFile(real)) return false;
      try (InputStream in = Files.newInputStream(real)) {
        byte[] head = in.readNBytes(512);
        boolean utf16 = head.length > 1 && (head[0] == (byte) 0xFF && head[1] == (byte) 0xFE
            || head[0] == (byte) 0xFE && head[1] == (byte) 0xFF);
        String t = new String(head, utf16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8)
            .replace("\uFEFF", "").stripLeading();
        return t.startsWith("WEBVTT") || t.startsWith("[Script Info]")
            || !t.isEmpty() && t.charAt(0) >= '0' && t.charAt(0) <= '9';
      }
    } catch (IOException | java.nio.file.InvalidPathException e) {
      return false;
    }
  }

  private static RunResult errorResult(String msg, String log) {
    return new RunResult(List.of(), null, "", "", "", "", List.of(), List.of(), msg, log);
  }

  private static boolean isLocalProxyUrl(String url) {
    if (url == null) return false;
    String l = url.toLowerCase(Locale.ROOT);
    return l.startsWith("http://127.0.0.1:") || l.startsWith("http://localhost:");
  }

  private static String summarizePythonError(String log) {
    String[] lines = log.split("\\R");
    for (int i = lines.length - 1; i >= 0; i--) {
      String l = lines[i].trim();
      if (!l.isEmpty()) return l;
    }
    return "Kodi plugin failed to run.";
  }

  private static List<String> parseRequires(String xml) {
    List<String> out = new ArrayList<>();
    Matcher im = IMPORT_RE.matcher(xml);
    while (im.find()) {
      Map<String, String> attrs = parseAttrs(im.group(1));
      String dep = clean(attrs.get("addon"));
      if (!dep.isEmpty() && !out.contains(dep)) out.add(dep);
    }
    return out;
  }

  private static Map<String, String> parseAttrs(String tagBody) {
    Map<String, String> attrs = new LinkedHashMap<>();
    if (tagBody == null) return attrs;
    Matcher am = XML_ATTR_RE.matcher(tagBody);
    while (am.find()) {
      String val = am.group(2) != null ? am.group(2) : am.group(3);
      attrs.put(am.group(1), unescapeXml(val));
    }
    return attrs;
  }

  private static int parseMinVersionRank(String v) {
    if (v == null || v.isBlank()) return 0;
    String[] parts = v.trim().split("\\.");
    int rank = 0;
    for (int i = 0; i < Math.min(3, parts.length); i++) {
      try { rank = rank * 1000 + Integer.parseInt(parts[i].replaceAll("[^0-9]", "")); }
      catch (NumberFormatException ignored) { rank *= 1000; }
    }
    return rank;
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
    return s == null ? "" : s.trim();
  }

  private static String urlDecode(String s) {
    try { return URLDecoder.decode(s, StandardCharsets.UTF_8); }
    catch (IllegalArgumentException ex) { return s; }
  }

  // ---------- Embedded Python 3 Kodi API Shim ----------

  private static synchronized void ensureShim(Path configDir) throws IOException {
    Path dir = shimDir(configDir);
    Path stamp = dir.resolve(".shim-version");
    if (Files.isRegularFile(stamp)) {
      try {
        if (Integer.toString(SHIM_VERSION).equals(Files.readString(stamp, StandardCharsets.UTF_8).trim())) return;
      } catch (IOException ignored) {}
    }
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("_cosmi_state.py"), PY_STATE, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("xbmc.py"), PY_XBMC, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("xbmcgui.py"), PY_XBMCGUI, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("xbmcplugin.py"), PY_XBMCPLUGIN, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("xbmcaddon.py"), PY_XBMCADDON, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("xbmcvfs.py"), PY_XBMCVFS, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("imp.py"), PY_IMP_COMPAT, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("cgi.py"), PY_CGI_COMPAT, StandardCharsets.UTF_8);
    Files.writeString(dir.resolve("_cosmi_runner.py"), PY_RUNNER, StandardCharsets.UTF_8);
    Files.writeString(stamp, Integer.toString(SHIM_VERSION), StandardCharsets.UTF_8);
  }

  private static final String PY_STATE = """
import json, os, sys

ITEMS = []
RESOLVED = None
REDIRECT = ""
INPUT_REQ = None
SELECT_REQ = None
NOTICES = []
ERROR = ""

class NeedsPrompt(BaseException):
    pass

def runtime_dir():
    return os.environ.get("COSMI_RUNTIME_DIR", os.path.expanduser("~/.config/cosmistream/kodi-runtime"))

def temp_dir():
    return os.environ.get("COSMI_TEMP_DIR") or os.path.join(runtime_dir(), "temp")

def translate_path(path):
    if not path:
        return ""
    rt = runtime_dir()
    tmp = temp_dir()
    p = str(path).replace("\\\\", "/")
    pl = p.lower()
    mapping = [
        ("special://home/", rt + "/"),
        ("special://home", rt),
        ("special://profile/", os.path.join(rt, "userdata") + "/"),
        ("special://profile", os.path.join(rt, "userdata")),
        ("special://userdata/", os.path.join(rt, "userdata") + "/"),
        ("special://userdata", os.path.join(rt, "userdata")),
        ("special://masterprofile/", os.path.join(rt, "userdata") + "/"),
        ("special://temp/", tmp + "/"),
        ("special://temp", tmp),
        ("special://xbmc/", rt + "/"),
        ("special://xbmcbin/", rt + "/"),
        ("special://logpath/", tmp + "/"),
    ]
    for k, v in mapping:
        if pl.startswith(k):
            return v + p[len(k):]
    return p

def item_to_dict(url, listitem, is_folder=False):
    art = getattr(listitem, "_art", {}) if listitem is not None else {}
    info = getattr(listitem, "_info", {}) if listitem is not None else {}
    props = getattr(listitem, "_props", {}) if listitem is not None else {}
    subs = getattr(listitem, "_subs", []) if listitem is not None else []
    label = getattr(listitem, "_label", "") if listitem is not None else ""
    label2 = getattr(listitem, "_label2", "") if listitem is not None else ""
    path = getattr(listitem, "_path", "") if listitem is not None else ""
    final_url = str(url or path or "")
    if final_url.lower().startswith("special://"):
        final_url = translate_path(final_url)
    thumb = art.get("thumb") or art.get("poster") or art.get("icon") or art.get("landscape") or ""
    fanart = art.get("fanart") or art.get("banner") or ""
    playable = str(props.get("isplayable", "")).lower() in ("true", "1", "yes")
    hdr_parts = []
    for hk in ("inputstream.adaptive.stream_headers", "inputstream.adaptive.manifest_headers"):
        hv = props.get(hk)
        if hv:
            hdr_parts.append(str(hv))
    return {
        "label": str(label or info.get("title") or final_url),
        "label2": str(label2 or ""),
        "url": final_url,
        "folder": bool(is_folder),
        "playable": bool(playable),
        "thumb": str(thumb),
        "fanart": str(fanart),
        "plot": str(info.get("plot") or info.get("plotoutline") or ""),
        "year": str(info.get("year") or ""),
        "mediaType": str(info.get("mediatype") or ""),
        "subtitles": [str(s) for s in subs if s],
        "streamHeaders": "&".join(hdr_parts),
    }

def flush():
    out = os.environ.get("COSMI_RESULTS_FILE")
    if not out:
        return
    data = {
        "items": ITEMS,
        "resolved": RESOLVED,
        "redirect": REDIRECT,
        "inputHeading": INPUT_REQ[0] if INPUT_REQ else "",
        "inputDefault": INPUT_REQ[1] if INPUT_REQ else "",
        "selectHeading": SELECT_REQ[0] if SELECT_REQ else "",
        "selectOptions": SELECT_REQ[1] if SELECT_REQ else [],
        "notices": NOTICES,
        "error": ERROR,
    }
    tmp = out + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, out)
""";

  private static final String PY_XBMC = """
import os, re, sys, time
import _cosmi_state as _st

LOGDEBUG = 0
LOGINFO = 1
LOGNOTICE = 1
LOGWARNING = 2
LOGERROR = 3
LOGFATAL = 4
LOGNONE = 5
ISO_639_1 = 0
ISO_639_2 = 1
ENGLISH_NAME = 2
PLAYER_CORE_AUTO = 0
PLAYLIST_MUSIC = 0
PLAYLIST_VIDEO = 1

def log(msg, level=LOGINFO):
    try:
        sys.stderr.write(f"[xbmc:{level}] {msg}\\n")
    except Exception:
        pass

def translatePath(path):
    return _st.translate_path(path)

def getInfoLabel(label):
    l = str(label or "").lower()
    if "buildversion" in l:
        return "21.0 (21.0.0) CosmiStream"
    if "language" in l:
        return "English"
    if "folderpath" in l:
        return os.environ.get("COSMI_PLUGIN_URL", "")
    return ""

def getCondVisibility(cond):
    c = str(cond or "").lower()
    if "platform.linux" in c:
        return True
    if "hasaddon(" in c:
        m = re.search(r"hasaddon\\(([^)]+)\\)", c)
        if m:
            aid = m.group(1).strip("'\\" ")
            return os.path.isdir(os.path.join(_st.runtime_dir(), "addons", aid))
    return False

def getLanguage(format=ENGLISH_NAME, region=False):
    if format == ISO_639_1:
        return "en"
    if format == ISO_639_2:
        return "eng"
    return "English"

def sleep(ms):
    try:
        time.sleep(min(max(int(ms), 0), 2000) / 1000.0)
    except Exception:
        pass

def executebuiltin(cmd, wait=False):
    s = str(cmd or "").strip()
    m = re.match(r"(?i)(?:Container\\.Update|RunPlugin|ActivateWindow|PlayMedia)\\((.*)\\)", s)
    if m:
        inner = m.group(1).strip()
        pm = re.search(r"(plugin://[^,'\\"\\s)]+|https?://[^,'\\"\\s)]+)", inner)
        if pm:
            target = pm.group(1)
            if s.lower().startswith("playmedia"):
                _st.RESOLVED = _st.item_to_dict(target, None, False)
            else:
                _st.REDIRECT = target

def executeJSONRPC(cmd):
    return '{"jsonrpc":"2.0","id":1,"result":{}}'

def getSkinDir():
    return "skin.estuary"

def getLocalizedString(id):
    return str(id)

class Monitor:
    def abortRequested(self):
        return False
    def waitForAbort(self, timeout=0):
        return False

class PlayList:
    def __init__(self, playlist_type=PLAYLIST_VIDEO):
        self._items = []
        self._type = playlist_type
    def clear(self):
        self._items.clear()
    def add(self, url, listitem=None, index=-1):
        self._items.append((url, listitem))
    def size(self):
        return len(self._items)
    def getposition(self):
        return 0

class Player:
    def __init__(self, *args, **kwargs):
        pass
    def play(self, item="", listitem=None, windowed=False, startpos=-1):
        if isinstance(item, PlayList) and item._items:
            u, li = item._items[0]
            _st.RESOLVED = _st.item_to_dict(u, li, False)
        elif item:
            _st.RESOLVED = _st.item_to_dict(str(item), listitem, False)
        elif listitem is not None:
            _st.RESOLVED = _st.item_to_dict(getattr(listitem, "_path", ""), listitem, False)
    def isPlaying(self):
        return False
    def isPlayingVideo(self):
        return False
    def stop(self):
        pass
    def setSubtitles(self, path):
        if _st.RESOLVED and path:
            _st.RESOLVED.setdefault("subtitles", []).append(str(path))

class Keyboard:
    def __init__(self, default="", heading="", hidden=False):
        self._default = str(default or "")
        self._heading = str(heading or "Search")
        self._text = self._default
        self._confirmed = False
    def setDefault(self, default):
        self._default = str(default or "")
    def setHeading(self, heading):
        self._heading = str(heading or "Search")
    def setHiddenInput(self, hidden):
        pass
    def doModal(self, autoclose=0):
        q = os.environ.get("COSMI_SEARCH_QUERY")
        if q is not None:
            self._text = q
            self._confirmed = bool(q.strip())
        else:
            _st.INPUT_REQ = (self._heading, self._default)
            raise _st.NeedsPrompt()
    def isConfirmed(self):
        return self._confirmed
    def getText(self):
        return self._text

def __getattr__(name):
    return 0
""";

  private static final String PY_XBMCGUI = """
import os
import _cosmi_state as _st

INPUT_ALPHANUM = 0
INPUT_NUMERIC = 1
INPUT_DATE = 2
INPUT_TIME = 3
INPUT_IPADDRESS = 4
INPUT_PASSWORD = 5
NOTIFICATION_INFO = "info"
NOTIFICATION_WARNING = "warning"
NOTIFICATION_ERROR = "error"

class InfoTagVideo:
    def __init__(self, info):
        self._info = info
    def setTitle(self, v): self._info["title"] = str(v or "")
    def setOriginalTitle(self, v): self._info.setdefault("title", str(v or ""))
    def setPlot(self, v): self._info["plot"] = str(v or "")
    def setPlotOutline(self, v): self._info["plotoutline"] = str(v or "")
    def setYear(self, v): self._info["year"] = str(v or "")
    def setMediaType(self, v): self._info["mediatype"] = str(v or "")
    def setGenres(self, v): self._info["genre"] = ", ".join(v) if isinstance(v, (list, tuple)) else str(v or "")
    def setRating(self, v, *a, **kw): self._info["rating"] = str(v or "")
    def setDuration(self, v): self._info["duration"] = str(v or "")
    def setSeason(self, v): self._info["season"] = str(v or "")
    def setEpisode(self, v): self._info["episode"] = str(v or "")
    def setPremiered(self, v): self._info["premiered"] = str(v or "")
    def setTagLine(self, v): self._info["tagline"] = str(v or "")
    def setIMDBNumber(self, v): self._info["imdbnumber"] = str(v or "")
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class ListItem:
    def __init__(self, label="", label2="", path="", offscreen=False, iconImage="", thumbnailImage=""):
        self._label = str(label or "")
        self._label2 = str(label2 or "")
        self._path = str(path or "")
        self._art = {}
        if iconImage:
            self._art["icon"] = str(iconImage)
        if thumbnailImage:
            self._art["thumb"] = str(thumbnailImage)
        self._info = {}
        self._props = {}
        self._subs = []
    def setLabel(self, label): self._label = str(label or "")
    def getLabel(self): return self._label
    def setLabel2(self, label2): self._label2 = str(label2 or "")
    def getLabel2(self): return self._label2
    def setPath(self, path): self._path = str(path or "")
    def getPath(self): return self._path
    def setArt(self, values):
        if isinstance(values, dict):
            for k, v in values.items():
                if v:
                    self._art[str(k).lower()] = str(v)
    def getArt(self, key): return self._art.get(str(key).lower(), "")
    def setInfo(self, type, infoLabels):
        if isinstance(infoLabels, dict):
            for k, v in infoLabels.items():
                self._info[str(k).lower()] = v
    def setProperty(self, key, value):
        self._props[str(key).lower()] = str(value)
    def setProperties(self, values):
        if isinstance(values, dict):
            for k, v in values.items():
                self._props[str(k).lower()] = str(v)
    def getProperty(self, key):
        return self._props.get(str(key).lower(), "")
    def setSubtitles(self, subtitleFiles):
        if isinstance(subtitleFiles, (list, tuple)):
            self._subs = [str(x) for x in subtitleFiles if x]
    def setMimeType(self, mimetype): self._props["mimetype"] = str(mimetype or "")
    def setContentLookup(self, enable): pass
    def addStreamInfo(self, cType, dictionary): pass
    def addContextMenuItems(self, items, replaceItems=False): pass
    def getVideoInfoTag(self): return InfoTagVideo(self._info)
    def getMusicInfoTag(self): return InfoTagVideo(self._info)
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class Dialog:
    def ok(self, heading, message="", *args):
        _st.NOTICES.append(f"{heading}: {message}" if message else str(heading))
        return True
    def notification(self, heading, message, icon="", time=5000, sound=True):
        _st.NOTICES.append(f"{heading}: {message}" if message else str(heading))
    def yesno(self, heading, message="", *args, **kwargs):
        return True
    def input(self, heading, defaultt="", type=INPUT_ALPHANUM, option=0, autoclose=0):
        q = os.environ.get("COSMI_SEARCH_QUERY")
        if q is not None:
            return q
        _st.INPUT_REQ = (str(heading or "Input"), str(defaultt or ""))
        raise _st.NeedsPrompt()
    def select(self, heading, list, autoclose=0, preselect=-1, useDetails=False):
        opts = [x.getLabel() if hasattr(x, "getLabel") else str(x) for x in (list or [])]
        if not opts:
            return -1
        sel = os.environ.get("COSMI_SELECT_INDEX")
        if sel is not None and sel != "":
            try:
                idx = int(sel)
                if 0 <= idx < len(opts):
                    return idx
            except ValueError:
                pass
        _st.SELECT_REQ = (str(heading or "Choose"), opts)
        raise _st.NeedsPrompt()
    def multiselect(self, heading, options, *args, **kwargs):
        return []
    def textviewer(self, heading, text, *args, **kwargs):
        _st.NOTICES.append(f"{heading}: {str(text)[:240]}")
    def browse(self, *args, **kwargs):
        return ""
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class DialogProgress:
    def create(self, *args, **kwargs): pass
    def update(self, *args, **kwargs): pass
    def iscanceled(self): return False
    def close(self): pass

class DialogProgressBG(DialogProgress):
    pass

class Window:
    _PROPS = {}
    def __init__(self, existingWindowId=-1):
        self._id = existingWindowId
    def getProperty(self, key): return self._PROPS.get((self._id, str(key)), "")
    def setProperty(self, key, val): self._PROPS[(self._id, str(key))] = str(val)
    def clearProperty(self, key): self._PROPS.pop((self._id, str(key)), None)
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class WindowDialog(Window):
    pass

class WindowXML(Window):
    pass

class WindowXMLDialog(Window):
    pass

def getCurrentWindowId():
    return 10025

def __getattr__(name):
    return 0
""";

  private static final String PY_XBMCPLUGIN = """
import _cosmi_state as _st

def addDirectoryItem(handle, url, listitem, isFolder=False, totalItems=0):
    _st.ITEMS.append(_st.item_to_dict(url, listitem, isFolder))
    return True

def addDirectoryItems(handle, items, totalItems=0):
    for entry in (items or []):
        url = entry[0] if len(entry) > 0 else ""
        li = entry[1] if len(entry) > 1 else None
        is_folder = entry[2] if len(entry) > 2 else False
        _st.ITEMS.append(_st.item_to_dict(url, li, is_folder))
    return True

def endOfDirectory(handle, succeeded=True, updateListing=False, cacheToDisc=True):
    pass

def setResolvedUrl(handle, succeeded, listitem):
    if succeeded and listitem is not None:
        _st.RESOLVED = _st.item_to_dict(getattr(listitem, "_path", ""), listitem, False)

def setContent(handle, content): pass
def addSortMethod(handle, sortMethod, *args, **kwargs): pass
def setPluginCategory(handle, category): pass
def setPluginFanart(handle, image, *args, **kwargs): pass
def setProperty(handle, key, value): pass

def __getattr__(name):
    return 0
""";

  private static final String PY_XBMCADDON = """
import json, os, re
import xml.etree.ElementTree as ET
import _cosmi_state as _st

class Addon:
    def __init__(self, id=None):
        self._id = id or os.environ.get("COSMI_ADDON_ID", "")
        self._dir = os.path.join(_st.runtime_dir(), "addons", self._id)
        if not os.path.isdir(self._dir):
            alt = os.environ.get("COSMI_ADDON_DIR", "")
            if alt and (not id or id == os.environ.get("COSMI_ADDON_ID")):
                self._dir = alt
        self._profile = os.path.join(_st.runtime_dir(), "userdata", "addon_data", self._id)
        try:
            os.makedirs(self._profile, exist_ok=True)
        except OSError:
            pass  # another add-on's profile that the plugin sandbox does not expose
        self._meta = self._load_meta()
        self._defaults = self._load_default_settings()
        self._settings = self._load_saved_settings()
        self._strings = None

    def _load_meta(self):
        meta = {"id": self._id, "name": self._id, "version": "1.0.0", "author": "", "summary": "", "description": ""}
        xml_path = os.path.join(self._dir, "addon.xml")
        if os.path.isfile(xml_path):
            try:
                root = ET.parse(xml_path).getroot()
                meta["id"] = root.attrib.get("id", meta["id"])
                meta["name"] = root.attrib.get("name", meta["name"])
                meta["version"] = root.attrib.get("version", meta["version"])
                meta["author"] = root.attrib.get("provider-name", "")
            except Exception:
                pass
        return meta

    def _load_default_settings(self):
        out = {}
        sp = os.path.join(self._dir, "resources", "settings.xml")
        if os.path.isfile(sp):
            try:
                txt = open(sp, "r", encoding="utf-8", errors="ignore").read()
                for m in re.finditer(r'<setting\\s+([^>]+)>', txt, re.I):
                    attrs = dict(re.findall(r'([a-zA-Z0-9_-]+)\\s*=\\s*["\\']([^"\\']*)["\\']', m.group(1)))
                    if "id" in attrs and "default" in attrs:
                        out[attrs["id"]] = attrs["default"]
            except Exception:
                pass
        return out

    def _settings_file(self):
        return os.path.join(self._profile, "settings.json")

    def _load_saved_settings(self):
        sf = self._settings_file()
        if os.path.isfile(sf):
            try:
                return json.load(open(sf, "r", encoding="utf-8"))
            except Exception:
                pass
        return {}

    def getAddonInfo(self, key):
        k = str(key or "").lower()
        if k == "path":
            return self._dir + "/"
        if k == "profile":
            return self._profile + "/"
        if k == "icon":
            for cand in ("icon.png", "resources/icon.png"):
                p = os.path.join(self._dir, cand)
                if os.path.isfile(p):
                    return p
            return ""
        if k == "fanart":
            for cand in ("fanart.jpg", "fanart.png", "resources/fanart.jpg"):
                p = os.path.join(self._dir, cand)
                if os.path.isfile(p):
                    return p
            return ""
        return self._meta.get(k, "")

    def getSetting(self, id):
        if id in self._settings:
            return str(self._settings[id])
        return str(self._defaults.get(id, ""))

    def getSettingBool(self, id):
        return self.getSetting(id).lower() in ("true", "1", "yes")

    def getSettingInt(self, id):
        try:
            return int(float(self.getSetting(id)))
        except Exception:
            return 0

    def getSettingNumber(self, id):
        try:
            return float(self.getSetting(id))
        except Exception:
            return 0.0

    def getSettingString(self, id):
        return self.getSetting(id)

    def setSetting(self, id, value):
        self._settings[str(id)] = str(value)
        try:
            json.dump(self._settings, open(self._settings_file(), "w", encoding="utf-8"))
        except Exception:
            pass

    def setSettingBool(self, id, value): self.setSetting(id, "true" if value else "false")
    def setSettingInt(self, id, value): self.setSetting(id, str(int(value)))
    def setSettingNumber(self, id, value): self.setSetting(id, str(float(value)))
    def setSettingString(self, id, value): self.setSetting(id, str(value))

    def getLocalizedString(self, id):
        if self._strings is None:
            self._strings = {}
            for rel in ("resources/language/resource.language.en_gb/strings.po",
                        "resources/language/English/strings.po"):
                p = os.path.join(self._dir, rel)
                if os.path.isfile(p):
                    try:
                        txt = open(p, "r", encoding="utf-8", errors="ignore").read()
                        for m in re.finditer(r'msgctxt\\s+"#(\\d+)"\\s+msgid\\s+"([^"]*)"', txt):
                            self._strings[int(m.group(1))] = m.group(2)
                    except Exception:
                        pass
                    break
        return self._strings.get(int(id), str(id))

    def openSettings(self):
        pass
""";

  private static final String PY_XBMCVFS = """
import os, shutil
import _cosmi_state as _st

def translatePath(path):
    return _st.translate_path(path)

def exists(path):
    return os.path.exists(translatePath(path))

def mkdir(path):
    try:
        os.makedirs(translatePath(path), exist_ok=True)
        return True
    except Exception:
        return False

def mkdirs(path):
    try:
        os.makedirs(translatePath(path), exist_ok=True)
        return True
    except Exception:
        return False

def delete(file):
    try:
        os.remove(translatePath(file))
        return True
    except Exception:
        return False

def rmdir(path, force=False):
    p = translatePath(path)
    try:
        if force:
            shutil.rmtree(p, ignore_errors=True)
        else:
            os.rmdir(p)
        return True
    except Exception:
        return False

def copy(src, dst):
    try:
        shutil.copy2(translatePath(src), translatePath(dst))
        return True
    except Exception:
        return False

def rename(src, dst):
    try:
        os.rename(translatePath(src), translatePath(dst))
        return True
    except Exception:
        return False

def listdir(path):
    p = translatePath(path)
    dirs, files = [], []
    if os.path.isdir(p):
        for entry in os.listdir(p):
            if os.path.isdir(os.path.join(p, entry)):
                dirs.append(entry)
            else:
                files.append(entry)
    return dirs, files

class Stat:
    def __init__(self, path):
        self._st = os.stat(translatePath(path))
    def st_size(self): return self._st.st_size
    def st_mtime(self): return int(self._st.st_mtime)

class File:
    def __init__(self, filepath, mode="r"):
        p = translatePath(filepath)
        if "w" in mode:
            os.makedirs(os.path.dirname(p) or ".", exist_ok=True)
        self._mode = "wb" if "w" in mode else "rb"
        self._f = open(p, self._mode)
    def read(self, numBytes=0):
        data = self._f.read(numBytes) if numBytes else self._f.read()
        return data.decode("utf-8", errors="ignore")
    def readBytes(self, numBytes=0):
        return self._f.read(numBytes) if numBytes else self._f.read()
    def write(self, data):
        b = data.encode("utf-8") if isinstance(data, str) else bytes(data)
        self._f.write(b)
        return True
    def size(self):
        pos = self._f.tell()
        self._f.seek(0, os.SEEK_END)
        sz = self._f.tell()
        self._f.seek(pos)
        return sz
    def seek(self, offset, whence=0):
        return self._f.seek(offset, whence)
    def close(self):
        self._f.close()
    def __enter__(self): return self
    def __exit__(self, *args): self.close()
""";

  private static final String PY_IMP_COMPAT = """
import importlib.util, sys, types

def new_module(name):
    return types.ModuleType(name)

def load_source(name, pathname):
    spec = importlib.util.spec_from_file_location(name, pathname)
    mod = importlib.util.module_from_spec(spec)
    sys.modules[name] = mod
    spec.loader.exec_module(mod)
    return mod
""";

  private static final String PY_CGI_COMPAT = """
import html
from urllib.parse import parse_qs, parse_qsl

def escape(s, quote=False):
    return html.escape(s, quote=quote)

def parse_header(line):
    parts = [p.strip() for p in str(line or "").split(";")]
    key = parts[0].lower() if parts else ""
    pdict = {}
    for p in parts[1:]:
        if "=" in p:
            k, v = p.split("=", 1)
            pdict[k.strip().lower()] = v.strip().strip('"')
    return key, pdict
""";

  private static final String PY_RUNNER = """
import builtins, codecs, os, sys, traceback
from urllib.parse import urlsplit
import _cosmi_state as _st

def _install_runtime_dir_guards(rt):
    rt_abs = os.path.abspath(rt) + os.sep
    for sub in ("temp", "userdata", "addons", os.path.join("userdata", "addon_data", os.environ.get("COSMI_ADDON_ID", ""))):
        try:
            os.makedirs(os.path.join(rt, sub), exist_ok=True)
        except OSError:
            pass  # read-only or not exposed inside the plugin sandbox
    try:
        os.makedirs(_st.temp_dir(), exist_ok=True)
    except OSError:
        pass

    _orig_open = builtins.open
    def _safe_open(file, mode="r", *args, **kwargs):
        if isinstance(file, (str, os.PathLike)) and any(c in str(mode) for c in ("w", "a", "x", "+")):
            fp = os.path.abspath(os.fspath(file))
            if fp.startswith(rt_abs):
                os.makedirs(os.path.dirname(fp), exist_ok=True)
        return _orig_open(file, mode, *args, **kwargs)
    builtins.open = _safe_open

    _orig_codecs_open = codecs.open
    def _safe_codecs_open(filename, mode="r", *args, **kwargs):
        if isinstance(filename, (str, os.PathLike)) and any(c in str(mode) for c in ("w", "a", "x", "+")):
            fp = os.path.abspath(os.fspath(filename))
            if fp.startswith(rt_abs):
                os.makedirs(os.path.dirname(fp), exist_ok=True)
        return _orig_codecs_open(filename, mode, *args, **kwargs)
    codecs.open = _safe_codecs_open

def main():
    if sys.platform == "linux":
        # Python 3.14's default, forkserver, needs a Unix socket, which the plugin sandbox refuses.
        import multiprocessing
        multiprocessing.set_start_method("fork", force=True)
    _install_runtime_dir_guards(_st.runtime_dir())
    plugin_url = os.environ.get("COSMI_PLUGIN_URL", "")
    entry = os.environ.get("COSMI_ENTRY_SCRIPT", "")
    parts = urlsplit(plugin_url)
    base = f"{parts.scheme}://{parts.netloc}{parts.path}" if parts.scheme else plugin_url
    qs = f"?{parts.query}" if parts.query else ""
    # Preserve sys.argv[0] = "plugin://<addon.id>/" exactly like Kodi (runpy.run_path overwrites argv[0]).
    sys.argv = [base, "1", qs, "resume:false"]
    try:
        with open(entry, "rb") as _f:
            _code = compile(_f.read(), entry, "exec")
        _ns = {"__name__": "__main__", "__file__": entry, "__package__": None, "__builtins__": builtins}
        exec(_code, _ns)
    except _st.NeedsPrompt:
        pass
    except SystemExit:
        pass
    except Exception as ex:
        _st.ERROR = f"{type(ex).__name__}: {ex}"
        traceback.print_exc(file=sys.stderr)
    finally:
        _st.flush()
        # If the plugin started a local 127.0.0.1 HLS/HTTP proxy thread, keep Python alive while mpv streams!
        _res = _st.RESOLVED
        if isinstance(_res, dict):
            _u = str(_res.get("url") or "").lower()
            if _u.startswith("http://127.0.0.1:") or _u.startswith("http://localhost:"):
                import time
                try:
                    time.sleep(14400)
                except BaseException:
                    pass

if __name__ == "__main__":
    main()
""";
}
