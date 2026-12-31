package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * CloudStream ({@code recloudstream/cloudstream}) repository & {@code .cs3} extension manager:
 * fetches {@code repo.json} manifests and {@code plugins.json} catalogs, unwraps
 * {@code cloudstreamrepo://} deep links, downloads and inspects {@code .cs3} archives safely
 * (reading {@code manifest.json} without executing untrusted DEX bytecode), and persists the
 * user's repositories and downloaded extensions under {@code CONFIG_DIR}.
 */
final class CloudStreamRepos {
  private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
  private static final int MAX_CS3_BYTES = 32 * 1024 * 1024;

  record Repo(
      String url,
      String name,
      String description,
      int manifestVersion,
      List<String> pluginLists,
      boolean enabled
  ) {
    Repo withEnabled(boolean on) {
      return new Repo(url, name, description, manifestVersion, pluginLists, on);
    }
  }

  record Plugin(
      String internalName,
      String name,
      String description,
      int version,
      int apiVersion,
      String url,
      String iconUrl,
      String language,
      List<String> authors,
      List<String> tvTypes,
      int status,
      String repoName,
      String localPath,
      /** The list's "sha256-<hex>" of the .cs3, or "". Only a listing has it: it is checked while downloading. */
      String fileHash
  ) {
    Plugin(String internalName, String name, String description, int version, int apiVersion, String url, String iconUrl,
        String language, List<String> authors, List<String> tvTypes, int status, String repoName, String localPath) {
      this(internalName, name, description, version, apiVersion, url, iconUrl, language, authors, tvTypes, status, repoName,
          localPath, "");
    }

    boolean isOnline() { return status == 1; }
    boolean isInstalled() { return localPath != null && !localPath.isBlank() && Files.isRegularFile(Path.of(localPath)); }
    Plugin withLocalPath(String path) {
      return new Plugin(internalName, name, description, version, apiVersion, url, iconUrl, language, authors, tvTypes, status, repoName, path == null ? "" : path,
          fileHash);
    }
  }

  private CloudStreamRepos() {}

  static Path reposFile(Path configDir) { return configDir.resolve("cloudstream-repos.json"); }
  static Path pluginsDir(Path configDir) { return configDir.resolve("cloudstream-plugins"); }
  static Path installedFile(Path configDir) { return configDir.resolve("cloudstream-installed.json"); }

  /**
   * Unwraps {@code cloudstreamrepo://...} deep links (plain HTTPS, host-only, URL-encoded, or Base64)
   * into a normal {@code https://...} URL suitable for fetching {@code repo.json} or {@code plugins.json}.
   */
  static String normalizeRepoUrl(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    if (s.toLowerCase(Locale.ROOT).startsWith("cloudstreamrepo://")) {
      s = s.substring("cloudstreamrepo://".length()).trim();
      if (s.startsWith("http%3A") || s.startsWith("https%3A") || s.startsWith("http%3a") || s.startsWith("https%3a")) {
        try { s = URLDecoder.decode(s, StandardCharsets.UTF_8).trim(); } catch (IllegalArgumentException ignored) {}
      }
      if (!s.startsWith("http://") && !s.startsWith("https://")) {
        // Check if Base64-encoded HTTPS URL
        try {
          String dec = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8).trim();
          if (dec.startsWith("http://") || dec.startsWith("https://")) s = dec;
        } catch (IllegalArgumentException ignored) {}
      }
      if (!s.startsWith("http://") && !s.startsWith("https://")) {
        s = "https://" + s.replaceFirst("^/+", "");
      }
    }
    return s;
  }

  /** Fetches a CloudStream {@code repo.json} (or direct {@code plugins.json}) and saves it to the user's repo list. */
  static Repo addRepository(Path configDir, String rawUrl) throws IOException {
    if (Libre.ENABLED) throw new IOException(Libre.unavailable("CloudStream plugins"));
    String url = normalizeRepoUrl(rawUrl);
    if (!isHttpsUrl(url)) {
      throw new IOException("CloudStream repository URL must use https:// (or cloudstreamrepo://)");
    }
    byte[] raw = StremioAddons.fetchBytes(url, "application/json, */*", MAX_JSON_BYTES);
    String json = new String(raw, StandardCharsets.UTF_8);
    Object parsed;
    try {
      parsed = Json.parse(json, MAX_JSON_BYTES);
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid CloudStream JSON: " + ex.getMessage(), ex);
    }
    Repo repo;
    if (parsed instanceof List<?>) {
      // User pasted a plugins.json URL directly
      String host = url.replaceFirst("^https?://", "").split("/")[0];
      repo = new Repo(url, host, "Direct CloudStream plugins.json list", 1, List.of(url), true);
    } else {
      Map<String, Object> m = Json.obj(parsed);
      if (m == null) throw new IOException("Invalid CloudStream repo.json");
      String name = clean(Json.str(m, "name"));
      String desc = clean(Json.str(m, "description"));
      int mver = numInt(m, "manifestVersion", 1);
      List<String> lists = new ArrayList<>();
      List<Object> pl = Json.arr(m.get("pluginLists"));
      if (pl != null) {
        for (Object o : pl) {
          if (o instanceof String s && !s.isBlank()) lists.add(s.trim());
        }
      }
      if (lists.isEmpty()) throw new IOException("This repo.json does not contain any pluginLists URLs.");
      for (String l : lists) {
        if (!isHttpsUrl(l)) throw new IOException("This repo.json lists a non-HTTPS plugin list: " + l);
      }
      if (name.isEmpty()) name = url.replaceFirst("^https?://", "").split("/")[0];
      repo = new Repo(url, name, desc, mver, lists, true);
    }

    update(configDir, all -> {
      all.removeIf(r -> r.url().equalsIgnoreCase(repo.url()));
      all.add(repo);
      return all;
    });
    return repo;
  }

  /** Fetches all plugins advertised across the user's enabled CloudStream repositories, merged with installed .cs3 files. */
  private static final Object LOCK = new Object();
  private static volatile String lastCatalogError = "";

  static String lastCatalogError() { return lastCatalogError; }

  private static boolean isAllowedDownloadUrl(String url) {
    if (url == null) return false;
    try {
      java.net.URI u = java.net.URI.create(url.trim());
      String sc = u.getScheme();
      if ("https".equalsIgnoreCase(sc)) return true;
      String h = u.getHost();
      return "http".equalsIgnoreCase(sc) && ("127.0.0.1".equalsIgnoreCase(h) || "localhost".equalsIgnoreCase(h));
    } catch (Exception e) {
      return false;
    }
  }

  static boolean isHttpsUrl(String url) {
    if (url == null) return false;
    try {
      java.net.URI u = new java.net.URI(url.trim());
      return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && !u.getHost().isBlank();
    } catch (java.net.URISyntaxException e) {
      return false;
    }
  }

  // ---- .cs3 integrity: SHA-256 recorded at install time, checked before the plugin's code is loaded ----

  static Path hashesFile(Path configDir) { return configDir.resolve("cloudstream-plugin-hashes.properties"); }

  static String sha256Hex(byte[] data) {
    try {
      return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  static String sha256Hex(Path file) throws IOException {
    try (InputStream in = Files.newInputStream(file)) {
      java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) >= 0) md.update(buf, 0, n);
      return java.util.HexFormat.of().formatHex(md.digest());
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static java.util.Properties loadHashes(Path configDir) {
    java.util.Properties p = new java.util.Properties();
    Path f = hashesFile(configDir);
    if (Files.isRegularFile(f)) {
      try (InputStream in = Files.newInputStream(f)) { p.load(in); } catch (IOException | IllegalArgumentException ignored) {}
    }
    return p;
  }

  private static void recordHash(Path configDir, Path cs3, String sha) throws IOException {
    synchronized (LOCK) {
      java.util.Properties p = loadHashes(configDir);
      p.setProperty(cs3.getFileName().toString(), sha);
      java.io.StringWriter w = new java.io.StringWriter();
      p.store(w, "SHA-256 of installed CloudStream .cs3 plugins (checked before loading)");
      SecureFiles.writeString(hashesFile(configDir), w.toString());
    }
  }

  /**
   * Verifies the plugin file still has the SHA-256 recorded when it was installed; throws when it was modified.
   * Plugins installed by older versions (no recorded hash) are pinned on first use.
   */
  static void verifyInstalledPlugin(Path configDir, Plugin p) throws IOException {
    if (p == null || !p.isInstalled()) throw new IOException("Plugin file is missing");
    Path file = Path.of(p.localPath()).toAbsolutePath().normalize();
    Path dir = pluginsDir(configDir).toAbsolutePath().normalize();
    if (!file.startsWith(dir)) throw new IOException("Plugin " + p.name() + " is outside the plugins folder");
    String actual = sha256Hex(file);
    String expected;
    synchronized (LOCK) {
      expected = loadHashes(configDir).getProperty(file.getFileName().toString());
    }
    if (expected == null || expected.isBlank()) {
      recordHash(configDir, file, actual); // trust on first use for pre-existing installs
      return;
    }
    if (!java.security.MessageDigest.isEqual(expected.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII),
        actual.getBytes(StandardCharsets.US_ASCII))) {
      throw new IOException("Plugin " + p.name() + " was modified after it was installed (SHA-256 mismatch). "
          + "Remove and reinstall it.");
    }
  }

  static List<Plugin> fetchCatalog(Path configDir) {
    if (Libre.ENABLED) return List.of();
    lastCatalogError = "";
    List<Plugin> listed = new ArrayList<>();
    List<String> errors = new ArrayList<>();
    for (Repo r : loadRepos(configDir)) {
      if (!r.enabled()) continue;
      for (String listUrl : r.pluginLists()) {
        try {
          if (!isAllowedDownloadUrl(listUrl)) throw new IOException("Non-HTTPS plugin list URL: " + listUrl);
          byte[] raw = StremioAddons.fetchBytes(listUrl, "application/json, */*", MAX_JSON_BYTES);
          listed.addAll(parsePluginsJson(new String(raw, StandardCharsets.UTF_8), r.name()));
        } catch (IOException ex) {
          errors.add(r.name() + ": " + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));
        }
      }
    }
    if (!errors.isEmpty()) lastCatalogError = String.join("; ", errors);
    return merge(listed, loadInstalled(configDir));
  }

  /**
   * One plugin per internal name: the first listed, except that for an installed plugin the newest entry of its own
   * source wins (another repository may carry the same name). Installed plugins nobody lists come last.
   */
  static List<Plugin> merge(List<Plugin> listed, List<Plugin> installed) {
    Map<String, Plugin> installedByKey = new LinkedHashMap<>();
    for (Plugin p : installed) installedByKey.put(p.internalName().toLowerCase(Locale.ROOT), p);
    Map<String, Plugin> merged = new LinkedHashMap<>();
    for (Plugin p : listed) {
      String key = p.internalName().toLowerCase(Locale.ROOT);
      Plugin inst = installedByKey.get(key);
      if (inst != null && !inst.isInstalled()) inst = null;
      if (inst != null) p = p.withLocalPath(inst.localPath());
      Plugin have = merged.get(key);
      if (have == null || inst != null && AddonMarketplace.sameSource(p.url(), inst.url())
          && (!AddonMarketplace.sameSource(have.url(), inst.url()) || p.version() > have.version())) {
        merged.put(key, p);
      }
    }
    installedByKey.forEach(merged::putIfAbsent);
    return new ArrayList<>(merged.values());
  }

  /** Pure parser for CloudStream {@code plugins.json}. */
  static List<Plugin> parsePluginsJson(String json, String repoName) {
    List<Plugin> out = new ArrayList<>();
    if (json == null || json.isBlank()) return out;
    List<Object> arr;
    try {
      arr = Json.arr(Json.parse(json, MAX_JSON_BYTES));
    } catch (Json.ParseException ex) {
      return out;
    }
    if (arr == null) return out;
    for (Object o : arr) {
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      String internal = clean(Json.str(m, "internalName"));
      String name = clean(Json.str(m, "name"));
      if (internal.isEmpty() && name.isEmpty()) continue;
      if (internal.isEmpty()) internal = name;
      if (name.isEmpty()) name = internal;
      String desc = clean(Json.str(m, "description"));
      int ver = numInt(m, "version", 1);
      int apiVer = numInt(m, "apiVersion", 1);
      String url = clean(Json.str(m, "url"));
      String icon = clean(Json.str(m, "iconUrl"));
      String lang = clean(Json.str(m, "language"));
      int status = numInt(m, "status", 1);
      List<String> authors = strList(m.get("authors"));
      List<String> tvTypes = strList(m.get("tvTypes"));
      out.add(new Plugin(internal, name, desc, ver, apiVer, url, icon, lang, authors, tvTypes, status,
          repoName == null ? "" : repoName, "", clean(Json.str(m, "fileHash"))));
    }
    return out;
  }

  /** Downloads a CloudStream {@code .cs3} extension into {@code CONFIG_DIR/cloudstream-plugins/} and records it. */
  static Plugin downloadPlugin(Path configDir, Plugin p) throws IOException {
    if (p == null || p.url().isBlank()) throw new IOException("No .cs3 download URL for " + (p == null ? "plugin" : p.name()));
    if (!isAllowedDownloadUrl(p.url())) throw new IOException("Plugin download must use https://");
    byte[] bytes = StremioAddons.fetchBytes(p.url(), "application/octet-stream, application/zip, */*", MAX_CS3_BYTES);
    // Lists without a hash (or with another kind) are taken as they come.
    boolean wrongHash = p.fileHash().regionMatches(true, 0, "sha256-", 0, 7)
        && !p.fileHash().substring(7).equalsIgnoreCase(sha256Hex(bytes));
    if (wrongHash || bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') {
      throw new IOException("Downloaded file for " + p.name() + " is not a valid .cs3 archive");
    }
    Path dir = pluginsDir(configDir);
    Files.createDirectories(dir);
    String safe = p.internalName().replaceAll("[^A-Za-z0-9._-]", "_");
    String suffix = Integer.toHexString(p.internalName().hashCode());
    Path dest = dir.resolve(safe + "-" + suffix + ".cs3");
    Path tmp = Files.createTempFile(dir, safe + "-", ".cs3.tmp");
    try {
      Files.write(tmp, bytes);
      moveReplacing(tmp, dest);
    } finally {
      try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
    }
    recordHash(configDir, dest, sha256Hex(bytes));

    Plugin stored = new Plugin(p.internalName(), p.name(), p.description(), p.version(), p.apiVersion(),
        p.url(), p.iconUrl(), p.language(), p.authors(), p.tvTypes(), p.status(), p.repoName(),
        dest.toAbsolutePath().toString());
    synchronized (LOCK) {
      List<Plugin> all = new ArrayList<>(loadInstalled(configDir));
      all.removeIf(x -> x.internalName().equalsIgnoreCase(stored.internalName()));
      all.add(stored);
      saveInstalled(configDir, all);
    }
    CloudStreamRuntime.prepareLater(configDir, 1_500);
    return stored;
  }

  /** Imports a local {@code .cs3} file, safely inspecting its {@code manifest.json} without executing bytecode. */
  static Plugin importLocalCs3(Path configDir, Path sourceCs3) throws IOException {
    if (sourceCs3 == null || !Files.isRegularFile(sourceCs3)) throw new IOException(".cs3 file not found");
    long sz = Files.size(sourceCs3);
    if (sz <= 0 || sz > MAX_CS3_BYTES) throw new IOException(".cs3 file size must be between 1 B and 32 MB");
    String manifestJson = readManifestFromCs3(sourceCs3);
    String fallbackName = sourceCs3.getFileName().toString().replaceFirst("(?i)\\.cs3$", "");
    String internal = fallbackName;
    String name = fallbackName;
    int version = 1;
    String desc = "Local CloudStream .cs3 extension";
    if (manifestJson != null && !manifestJson.isBlank()) {
      try {
        Map<String, Object> m = Json.obj(Json.parse(manifestJson, 512 * 1024));
        if (m != null) {
          String mn = clean(Json.str(m, "name"));
          String mp = clean(Json.str(m, "pluginClassName"));
          if (!mn.isEmpty()) name = mn;
          if (!mp.isEmpty()) internal = mp;
          else if (!mn.isEmpty()) internal = mn;
          version = numInt(m, "version", 1);
          String md = clean(Json.str(m, "description"));
          if (!md.isEmpty()) desc = md;
        }
      } catch (Json.ParseException ignored) {}
    }
    Path dir = pluginsDir(configDir);
    Files.createDirectories(dir);
    String safe = internal.replaceAll("[^A-Za-z0-9._-]", "_");
    String suffix = Integer.toHexString(internal.hashCode());
    Path dest = dir.resolve(safe + "-" + suffix + ".cs3");
    byte[] cs3Bytes = Files.readAllBytes(sourceCs3);
    Files.write(dest, cs3Bytes);
    recordHash(configDir, dest, sha256Hex(cs3Bytes));

    Plugin stored = new Plugin(internal, name, desc, version, 1, "", "", "", List.of(), List.of(), 1, "Local .cs3",
        dest.toAbsolutePath().toString());
    synchronized (LOCK) {
      List<Plugin> all = new ArrayList<>(loadInstalled(configDir));
      all.removeIf(x -> x.internalName().equalsIgnoreCase(stored.internalName()));
      all.add(stored);
      saveInstalled(configDir, all);
    }
    CloudStreamRuntime.prepareLater(configDir, 1_500);
    return stored;
  }

  static void removeRepo(Path configDir, String repoUrl) throws IOException {
    update(configDir, all -> {
      all.removeIf(r -> r.url().equalsIgnoreCase(repoUrl));
      return all;
    });
  }

  /** Changes the repository list as one step, so an add running meanwhile isn't overwritten. */
  static void update(Path configDir, java.util.function.UnaryOperator<List<Repo>> change) throws IOException {
    synchronized (LOCK) {
      saveRepos(configDir, change.apply(new ArrayList<>(loadRepos(configDir))));
    }
  }

  static void removeInstalledPlugin(Path configDir, String internalName) throws IOException {
    synchronized (LOCK) {
      List<Plugin> all = new ArrayList<>(loadInstalled(configDir));
      for (Plugin p : all) {
        if (p.internalName().equalsIgnoreCase(internalName) && !p.localPath().isBlank()) {
          try { Files.deleteIfExists(Path.of(p.localPath())); } catch (IOException ignored) {}
        }
      }
      all.removeIf(p -> p.internalName().equalsIgnoreCase(internalName));
      saveInstalled(configDir, all);
    }
  }

  static List<Repo> loadRepos(Path configDir) {
    synchronized (LOCK) {
      Path file = reposFile(configDir);
      if (!Files.isRegularFile(file)) return List.of();
      try {
        List<Object> arr = Json.arr(Json.parse(Files.readString(file, StandardCharsets.UTF_8), MAX_JSON_BYTES));
        if (arr == null) return List.of();
        List<Repo> out = new ArrayList<>();
        for (Object o : arr) {
          Map<String, Object> m = Json.obj(o);
          if (m == null) continue;
          String url = clean(Json.str(m, "url"));
          String name = clean(Json.str(m, "name"));
          if (url.isEmpty()) continue;
          out.add(new Repo(url, name.isEmpty() ? url : name, clean(Json.str(m, "description")),
              numInt(m, "manifestVersion", 1),
              strList(m.get("pluginLists")), !Boolean.FALSE.equals(m.get("enabled"))));
        }
        return out;
      } catch (IOException | Json.ParseException ex) {
        return List.of();
      }
    }
  }

  static void saveRepos(Path configDir, List<Repo> repos) throws IOException {
    synchronized (LOCK) {
      List<Object> arr = new ArrayList<>();
      for (Repo r : repos) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("url", r.url());
        m.put("name", r.name());
        m.put("description", r.description());
        m.put("manifestVersion", r.manifestVersion());
        m.put("pluginLists", new ArrayList<Object>(r.pluginLists()));
        m.put("enabled", r.enabled());
        arr.add(m);
      }
      Files.createDirectories(configDir);
      Path file = reposFile(configDir);
      Path tmp = Files.createTempFile(configDir, "cloudstream-repos-", ".tmp");
      try {
        Files.writeString(tmp, Json.write(arr), StandardCharsets.UTF_8);
        moveReplacing(tmp, file);
      } finally {
        try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
      }
    }
  }

  static List<Plugin> loadInstalled(Path configDir) {
    if (Libre.ENABLED) return List.of();
    synchronized (LOCK) {
      Path file = installedFile(configDir);
      if (!Files.isRegularFile(file)) return List.of();
      try {
        List<Object> arr = Json.arr(Json.parse(Files.readString(file, StandardCharsets.UTF_8), MAX_JSON_BYTES));
        if (arr == null) return List.of();
        List<Plugin> out = new ArrayList<>();
        for (Object o : arr) {
          Map<String, Object> m = Json.obj(o);
          if (m == null) continue;
          String internal = clean(Json.str(m, "internalName"));
          if (internal.isEmpty()) continue;
          out.add(new Plugin(
              internal,
              clean(Json.str(m, "name")).isEmpty() ? internal : clean(Json.str(m, "name")),
              clean(Json.str(m, "description")),
              numInt(m, "version", 1),
              numInt(m, "apiVersion", 1),
              clean(Json.str(m, "url")),
              clean(Json.str(m, "iconUrl")),
              clean(Json.str(m, "language")),
              strList(m.get("authors")),
              strList(m.get("tvTypes")),
              numInt(m, "status", 1),
              clean(Json.str(m, "repoName")),
              clean(Json.str(m, "localPath"))
          ));
        }
        return out;
      } catch (IOException | Json.ParseException ex) {
        return List.of();
      }
    }
  }

  static void saveInstalled(Path configDir, List<Plugin> plugins) throws IOException {
    synchronized (LOCK) {
      List<Object> arr = new ArrayList<>();
      for (Plugin p : plugins) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("internalName", p.internalName());
        m.put("name", p.name());
        m.put("description", p.description());
        m.put("version", p.version());
        m.put("apiVersion", p.apiVersion());
        m.put("url", p.url());
        m.put("iconUrl", p.iconUrl());
        m.put("language", p.language());
        m.put("authors", new ArrayList<Object>(p.authors()));
        m.put("tvTypes", new ArrayList<Object>(p.tvTypes()));
        m.put("status", p.status());
        m.put("repoName", p.repoName());
        m.put("localPath", p.localPath());
        arr.add(m);
      }
      Files.createDirectories(configDir);
      Path file = installedFile(configDir);
      Path tmp = Files.createTempFile(configDir, "cloudstream-installed-", ".tmp");
      try {
        Files.writeString(tmp, Json.write(arr), StandardCharsets.UTF_8);
        moveReplacing(tmp, file);
      } finally {
        try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
      }
    }
  }

  private static void moveReplacing(Path tmp, Path dest) throws IOException {
    try {
      Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
      Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private static String readManifestFromCs3(Path cs3) throws IOException {
    try (InputStream fis = Files.newInputStream(cs3); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry e;
      int seen = 0;
      while ((e = zis.getNextEntry()) != null && seen++ < 500) {
        if (e.isDirectory()) continue;
        String name = e.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (name.equals("manifest.json") || name.endsWith("/manifest.json")) {
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          byte[] buf = new byte[4096];
          int total = 0, n;
          while ((n = zis.read(buf)) >= 0) {
            total += n;
            if (total > 512 * 1024) break;
            out.write(buf, 0, n);
          }
          return out.toString(StandardCharsets.UTF_8);
        }
      }
    }
    return null;
  }

  private static List<String> strList(Object obj) {
    List<String> out = new ArrayList<>();
    List<Object> arr = Json.arr(obj);
    if (arr != null) {
      for (Object o : arr) if (o instanceof String s && !s.isBlank()) out.add(s.trim());
    } else if (obj instanceof String s && !s.isBlank()) {
      out.add(s.trim());
    }
    return out;
  }

  private static int numInt(Map<String, Object> m, String key, int def) {
    Long d = Json.num(m, key);
    return d == null ? def : d.intValue();
  }

  private static String clean(String s) {
    return s == null ? "" : s.trim();
  }
}
