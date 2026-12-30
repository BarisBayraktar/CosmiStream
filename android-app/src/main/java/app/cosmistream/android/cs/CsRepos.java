package app.cosmistream.android.cs;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * CloudStream repositories and {@code .cs3} plugins on Android (same files and behaviour as the desktop
 * {@code CloudStreamRepos}): {@code repo.json} / {@code plugins.json} catalogs, {@code cloudstreamrepo://}
 * links, downloads into {@code files/cloudstream/plugins/}.
 */
public final class CsRepos {
  private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
  private static final int MAX_CS3_BYTES = 32 * 1024 * 1024;
  private static final Object LOCK = new Object();

  public static final class Repo {
    public final String url, name, description;
    public final List<String> pluginLists;
    public final boolean enabled;

    Repo(String url, String name, String description, List<String> pluginLists, boolean enabled) {
      this.url = url;
      this.name = name;
      this.description = description;
      this.pluginLists = pluginLists;
      this.enabled = enabled;
    }
  }

  public static final class Plugin {
    public final String internalName, name, description, url, iconUrl, language, repoName, localPath;
    /** Lower-case hex SHA-256 of the installed {@code .cs3}, recorded at install time ("" when unknown). */
    public final String sha256;
    /** The list's "sha256-<hex>" of the .cs3, or "". Only a listing has it: it is checked while downloading. */
    public final String fileHash;
    public final int version, status;
    public final List<String> tvTypes;

    Plugin(String internalName, String name, String description, int version, String url, String iconUrl,
           String language, List<String> tvTypes, int status, String repoName, String localPath) {
      this(internalName, name, description, version, url, iconUrl, language, tvTypes, status, repoName, localPath, "");
    }

    Plugin(String internalName, String name, String description, int version, String url, String iconUrl,
           String language, List<String> tvTypes, int status, String repoName, String localPath, String sha256) {
      this(internalName, name, description, version, url, iconUrl, language, tvTypes, status, repoName, localPath, sha256, "");
    }

    Plugin(String internalName, String name, String description, int version, String url, String iconUrl,
           String language, List<String> tvTypes, int status, String repoName, String localPath, String sha256,
           String fileHash) {
      this.fileHash = fileHash == null ? "" : fileHash;
      this.internalName = internalName;
      this.name = name;
      this.description = description;
      this.version = version;
      this.url = url;
      this.iconUrl = iconUrl;
      this.language = language;
      this.tvTypes = tvTypes;
      this.status = status;
      this.repoName = repoName;
      this.localPath = localPath;
      this.sha256 = sha256 == null ? "" : sha256;
    }

    /** Host the {@code .cs3} is downloaded from (for consent dialogs). */
    public String downloadHost() {
      try {
        String h = new URL(url).getHost();
        return h == null ? "" : h;
      } catch (Exception e) {
        return "";
      }
    }

    public boolean isInstalled() {
      return localPath != null && !localPath.isEmpty() && new File(localPath).isFile();
    }

    Plugin withPath(String path) {
      return new Plugin(internalName, name, description, version, url, iconUrl, language, tvTypes, status, repoName, path, sha256,
          fileHash);
    }

    Plugin withPathAndHash(String path, String hash) {
      return new Plugin(internalName, name, description, version, url, iconUrl, language, tvTypes, status, repoName, path, hash,
          fileHash);
    }

    /** True when this plugin's {@code tvTypes} can serve a movie ({@code isSeries=false}) or a series. */
    public boolean serves(boolean isSeries) {
      if (tvTypes == null || tvTypes.isEmpty()) return true;
      for (String t : tvTypes) {
        String l = t.toLowerCase(Locale.ROOT);
        if (isSeries && (l.contains("series") || l.contains("anime") || l.contains("asian") || l.contains("cartoon")
            || l.contains("ova") || l.contains("documentary"))) return true;
        if (!isSeries && (l.contains("movie") || l.contains("anime") || l.contains("documentary") || l.contains("cartoon")
            || l.contains("torrent") || l.contains("others"))) return true;
      }
      return false;
    }
  }

  private CsRepos() {}

  static File root(Context c) {
    File d = new File(c.getFilesDir(), "cloudstream");
    //noinspection ResultOfMethodCallIgnored
    d.mkdirs();
    return d;
  }

  private static File reposFile(Context c) { return new File(root(c), "repos.json"); }
  private static File installedFile(Context c) { return new File(root(c), "installed.json"); }

  static File pluginsDir(Context c) {
    File d = new File(root(c), "plugins");
    //noinspection ResultOfMethodCallIgnored
    d.mkdirs();
    return d;
  }

  /** Unwraps {@code cloudstreamrepo://} links (plain, host-only, URL-encoded or Base64) to an https:// URL. */
  public static String normalizeRepoUrl(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    if (s.toLowerCase(Locale.ROOT).startsWith("cloudstreamrepo://")) {
      s = s.substring("cloudstreamrepo://".length()).trim();
      if (s.toLowerCase(Locale.ROOT).startsWith("http%3a") || s.toLowerCase(Locale.ROOT).startsWith("https%3a")) {
        try { s = URLDecoder.decode(s, "UTF-8").trim(); } catch (Exception ignored) {}
      }
      if (!s.startsWith("http://") && !s.startsWith("https://")) {
        try {
          String dec = new String(android.util.Base64.decode(s, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP), StandardCharsets.UTF_8).trim();
          if (dec.startsWith("http://") || dec.startsWith("https://")) s = dec;
        } catch (IllegalArgumentException ignored) {}
      }
      if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://" + s.replaceFirst("^/+", "");
    }
    return s;
  }

  /** Fetches a {@code repo.json} (or a direct {@code plugins.json}) and adds it to the repository list. Blocking. */
  public static Repo addRepository(Context c, String rawUrl) throws IOException {
    String url = normalizeRepoUrl(rawUrl);
    if (!isAllowedDownloadUrl(url)) {
      throw new IOException("CloudStream repositories must use https:// (or cloudstreamrepo://)");
    }
    String json = new String(fetch(url, MAX_JSON_BYTES), StandardCharsets.UTF_8).trim();
    Repo repo;
    try {
      if (json.startsWith("[")) {
        new JSONArray(json);
        repo = new Repo(url, hostOf(url), "Direct CloudStream plugins.json list", List.of(url), true);
      } else {
        JSONObject m = new JSONObject(json);
        List<String> lists = strList(m.optJSONArray("pluginLists"));
        if (lists.isEmpty()) throw new IOException("This repo.json lists no pluginLists.");
        String name = m.optString("name", "").trim();
        repo = new Repo(url, name.isEmpty() ? hostOf(url) : name, m.optString("description", "").trim(), lists, true);
      }
    } catch (JSONException e) {
      throw new IOException("Not a CloudStream repository: " + e.getMessage(), e);
    }
    synchronized (LOCK) {
      List<Repo> all = new ArrayList<>(loadRepos(c));
      all.removeIf(r -> r.url.equalsIgnoreCase(repo.url));
      all.add(repo);
      saveRepos(c, all);
    }
    return repo;
  }

  public static Repo createRepo(String url, String name, String description, List<String> pluginLists, boolean enabled) {
    return new Repo(url, name, description, pluginLists == null ? List.of() : pluginLists, enabled);
  }

  public static Plugin createPlugin(String internalName, String name, String description, int version, String url,
                                    String iconUrl, String language, List<String> tvTypes, int status, String repoName) {
    return new Plugin(internalName, name, description, version, url, iconUrl, language,
        tvTypes == null ? List.of() : tvTypes, status, repoName == null ? "" : repoName, "");
  }

  public static void restoreRepos(Context c, List<Repo> repos) throws IOException {
    synchronized (LOCK) {
      List<Repo> merged = new ArrayList<>(loadRepos(c));
      for (Repo r : repos) {
        if (r == null || r.url == null || r.url.isEmpty() || !isAllowedDownloadUrl(r.url)) continue;
        merged.removeIf(cur -> cur.url.equalsIgnoreCase(r.url));
        merged.add(r);
      }
      saveRepos(c, merged);
    }
  }

  public static void removeRepo(Context c, String url) throws IOException {
    synchronized (LOCK) {
      List<Repo> all = new ArrayList<>(loadRepos(c));
      all.removeIf(r -> r.url.equalsIgnoreCase(url));
      saveRepos(c, all);
    }
  }

  /** Every plugin listed by the enabled repositories, merged with installed ones. Blocking. */
  public static List<Plugin> fetchCatalog(Context c) {
    Map<String, Plugin> installed = new LinkedHashMap<>();
    for (Plugin p : loadInstalled(c)) installed.put(p.internalName.toLowerCase(Locale.ROOT), p);
    Map<String, Plugin> merged = new LinkedHashMap<>();
    for (Repo r : loadRepos(c)) {
      if (!r.enabled) continue;
      for (String list : r.pluginLists) {
        try {
          for (Plugin p : parsePluginsJson(new String(fetch(list, MAX_JSON_BYTES), StandardCharsets.UTF_8), r.name)) {
            String key = p.internalName.toLowerCase(Locale.ROOT);
            Plugin inst = installed.get(key);
            merged.putIfAbsent(key, inst != null && inst.isInstalled() ? p.withPath(inst.localPath) : p);
          }
        } catch (IOException ignored) {}
      }
    }
    for (Map.Entry<String, Plugin> e : installed.entrySet()) merged.putIfAbsent(e.getKey(), e.getValue());
    return new ArrayList<>(merged.values());
  }

  /** One {@code plugins.json} list, for the Marketplace; throws when it can't be read. Blocking. */
  public static List<Plugin> fetchPluginList(String url, String repoName) throws IOException {
    String json = new String(fetch(url, MAX_JSON_BYTES), StandardCharsets.UTF_8).trim();
    if (!json.startsWith("[")) throw new IOException("Not a plugins.json list");
    return parsePluginsJson(json, repoName);
  }

  static List<Plugin> parsePluginsJson(String json, String repoName) {
    List<Plugin> out = new ArrayList<>();
    try {
      JSONArray arr = new JSONArray(json);
      for (int i = 0; i < arr.length(); i++) {
        JSONObject m = arr.optJSONObject(i);
        if (m == null) continue;
        String internal = m.optString("internalName", "").trim();
        String name = m.optString("name", "").trim();
        if (internal.isEmpty() && name.isEmpty()) continue;
        if (internal.isEmpty()) internal = name;
        if (name.isEmpty()) name = internal;
        out.add(new Plugin(internal, name, m.optString("description", "").trim(), m.optInt("version", 1),
            m.optString("url", "").trim(), m.optString("iconUrl", "").trim(), m.optString("language", "").trim(),
            strList(m.optJSONArray("tvTypes")), m.optInt("status", 1), repoName == null ? "" : repoName, "", "",
            m.optString("fileHash", "").trim()));
      }
    } catch (JSONException ignored) {}
    return out;
  }

  /** Downloads {@code p}'s {@code .cs3} and records it as installed. Blocking. */
  public static Plugin install(Context c, Plugin p) throws IOException {
    if (p.url == null || p.url.isEmpty()) throw new IOException("No download link for " + p.name);
    if (!isAllowedDownloadUrl(p.url)) throw new IOException("Plugin download must use https://");
    byte[] bytes = fetch(p.url, MAX_CS3_BYTES);
    if (!matchesListHash(p.fileHash, bytes) || bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') {
      throw new IOException("Downloaded file for " + p.name + " is not a valid .cs3 archive");
    }
    String safe = p.internalName.replaceAll("[^A-Za-z0-9._-]", "_");
    File dir = pluginsDir(c);
    File dest = new File(dir, safe + ".cs3");
    File tmp = File.createTempFile(safe + "-", ".cs3.tmp", dir);
    try {
      try (FileOutputStream o = new FileOutputStream(tmp)) {
        o.write(bytes);
      }
      // Android 14+ only loads dynamic code from read-only files: mark read-only BEFORE renaming into place.
      //noinspection ResultOfMethodCallIgnored
      tmp.setReadOnly();
      synchronized (LOCK) {
        //noinspection ResultOfMethodCallIgnored
        dest.delete();
        if (!tmp.renameTo(dest)) throw new IOException("Couldn't save " + dest.getName());
        Plugin stored = p.withPathAndHash(dest.getAbsolutePath(), sha256Hex(bytes));
        List<Plugin> all = new ArrayList<>(loadInstalled(c));
        all.removeIf(x -> x.internalName.equalsIgnoreCase(stored.internalName));
        all.add(stored);
        saveInstalled(c, all);
        return stored;
      }
    } finally {
      if (tmp.exists()) {
        //noinspection ResultOfMethodCallIgnored
        tmp.delete();
      }
    }
  }

  /** False when the list gives a sha256 for the file and it isn't this one; lists without (or with another kind) pass. */
  static boolean matchesListHash(String fileHash, byte[] bytes) throws IOException {
    return !fileHash.regionMatches(true, 0, "sha256-", 0, 7) || fileHash.substring(7).equalsIgnoreCase(sha256Hex(bytes));
  }

  public static void uninstall(Context c, String internalName) throws IOException {
    synchronized (LOCK) {
      List<Plugin> all = new ArrayList<>(loadInstalled(c));
      for (Plugin p : all) {
        if (p.internalName.equalsIgnoreCase(internalName) && p.localPath != null && !p.localPath.isEmpty()) {
          //noinspection ResultOfMethodCallIgnored
          new File(p.localPath).delete();
        }
      }
      all.removeIf(p -> p.internalName.equalsIgnoreCase(internalName));
      saveInstalled(c, all);
    }
  }

  public static List<Repo> loadRepos(Context c) {
    synchronized (LOCK) {
      List<Repo> out = new ArrayList<>();
      try {
        JSONArray arr = new JSONArray(readText(reposFile(c)));
        for (int i = 0; i < arr.length(); i++) {
          JSONObject m = arr.optJSONObject(i);
          if (m == null || m.optString("url", "").isEmpty()) continue;
          out.add(new Repo(m.optString("url"), m.optString("name", m.optString("url")), m.optString("description", ""),
              strList(m.optJSONArray("pluginLists")), m.optBoolean("enabled", true)));
        }
      } catch (IOException | JSONException ignored) {}
      return out;
    }
  }

  private static void saveRepos(Context c, List<Repo> repos) throws IOException {
    JSONArray arr = new JSONArray();
    try {
      for (Repo r : repos) {
        arr.put(new JSONObject().put("url", r.url).put("name", r.name).put("description", r.description)
            .put("pluginLists", new JSONArray(r.pluginLists)).put("enabled", r.enabled));
      }
    } catch (JSONException e) {
      throw new IOException(e);
    }
    writeText(reposFile(c), arr.toString());
  }

  /** The list as last read, so pages don't parse the file again; dropped when the file changes. */
  private static final class Installed {
    final String stamp;
    final List<Plugin> plugins;
    Installed(String stamp, List<Plugin> plugins) { this.stamp = stamp; this.plugins = plugins; }
  }

  private static volatile Installed installedCache;

  private static String stamp(File f) { return f.getPath() + "|" + f.lastModified() + "|" + f.length(); }

  public static List<Plugin> loadInstalled(Context c) {
    // Outside the lock: an unchanged list never waits for an install in progress.
    Installed kept = installedCache;
    if (kept != null && kept.stamp.equals(stamp(installedFile(c)))) return new ArrayList<>(kept.plugins);
    synchronized (LOCK) {
      String now = stamp(installedFile(c));
      List<Plugin> out = new ArrayList<>();
      try {
        JSONArray arr = new JSONArray(readText(installedFile(c)));
        for (int i = 0; i < arr.length(); i++) {
          JSONObject m = arr.optJSONObject(i);
          if (m == null || m.optString("internalName", "").isEmpty()) continue;
          out.add(new Plugin(m.optString("internalName"), m.optString("name", m.optString("internalName")),
              m.optString("description", ""), m.optInt("version", 1), m.optString("url", ""), m.optString("iconUrl", ""),
              m.optString("language", ""), strList(m.optJSONArray("tvTypes")), m.optInt("status", 1),
              m.optString("repoName", ""), m.optString("localPath", ""), m.optString("sha256", "")));
        }
        installedCache = new Installed(now, new ArrayList<>(out));
      } catch (IOException | JSONException ignored) {}
      return out;
    }
  }

  private static void saveInstalled(Context c, List<Plugin> plugins) throws IOException {
    JSONArray arr = new JSONArray();
    try {
      for (Plugin p : plugins) {
        arr.put(new JSONObject().put("internalName", p.internalName).put("name", p.name)
            .put("description", p.description).put("version", p.version).put("url", p.url).put("iconUrl", p.iconUrl)
            .put("language", p.language).put("tvTypes", new JSONArray(p.tvTypes)).put("status", p.status)
            .put("repoName", p.repoName).put("localPath", p.localPath).put("sha256", p.sha256));
      }
    } catch (JSONException e) {
      throw new IOException(e);
    }
    installedCache = null;
    writeText(installedFile(c), arr.toString());
    installedCache = null;
  }

  /** True when {@code url} is an https:// URL (what restored-from-backup plugins must use; no localhost exception). */
  public static boolean isHttpsUrl(String url) {
    if (url == null) return false;
    try {
      return "https".equalsIgnoreCase(new URL(url).getProtocol());
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * Checks {@code bytes}, read from {@code cs3}, against the SHA-256 recorded at install time before the code is
   * loaded. Plugins installed by older versions (no hash recorded) get their current hash recorded once (trust on
   * first use). Returns the hash; throws when the file changed since it was installed.
   */
  static String verifyIntegrity(Context c, File cs3, byte[] bytes) throws IOException {
    String path = cs3.getAbsolutePath();
    String actual = sha256Hex(bytes);
    synchronized (LOCK) {
      List<Plugin> all = new ArrayList<>(loadInstalled(c));
      for (int i = 0; i < all.size(); i++) {
        Plugin p = all.get(i);
        if (p.localPath == null || !p.localPath.equals(path)) continue;
        if (p.sha256.isEmpty()) {
          all.set(i, p.withPathAndHash(p.localPath, actual));
          saveInstalled(c, all);
          return actual;
        }
        if (!p.sha256.equalsIgnoreCase(actual)) {
          throw new IOException(p.name + " was modified after it was installed and was not loaded."
              + " Uninstall and reinstall it from its repository.");
        }
        return actual;
      }
    }
    throw new IOException(cs3.getName() + " is not a recorded CloudStream install. Reinstall it from its repository.");
  }

  static String sha256Hex(byte[] bytes) throws IOException {
    try {
      byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
      StringBuilder sb = new StringBuilder(d.length * 2);
      for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
      return sb.toString();
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
  }

  // ---------- helpers ----------

  private static boolean isAllowedDownloadUrl(String url) {
    if (url == null) return false;
    try {
      URL u = new URL(url);
      String p = u.getProtocol().toLowerCase(Locale.ROOT);
      if ("https".equals(p)) return true;
      String h = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
      return "http".equals(p) && ("127.0.0.1".equals(h) || "localhost".equals(h));
    } catch (Exception e) {
      return false;
    }
  }

  static byte[] fetch(String url, int maxBytes) throws IOException {
    if (!isAllowedDownloadUrl(url)) throw new IOException("Refusing non-HTTPS URL: " + url);
    IOException last = null;
    for (int attempt = 0; attempt < 3; attempt++) {
      String current = url;
      for (int hop = 0; hop < 6; hop++) {
        if (!isAllowedDownloadUrl(current)) throw new IOException("Refusing non-HTTPS redirect: " + current);
        HttpURLConnection conn = null;
        try {
          conn = (HttpURLConnection) new URL(current).openConnection();
          conn.setConnectTimeout(15_000);
          conn.setReadTimeout(30_000);
          conn.setInstanceFollowRedirects(false);
          conn.setRequestProperty("User-Agent", "CosmiStream");
          conn.setRequestProperty("Accept", "application/json, application/octet-stream, */*");
          int code = conn.getResponseCode();
          if (code >= 301 && code <= 308) {
            String loc = conn.getHeaderField("Location");
            if (loc == null || loc.isEmpty()) throw new IOException("Redirect without Location");
            current = new URL(new URL(current), loc).toString();
            continue;
          }
          if (code / 100 != 2) throw new IOException("HTTP " + code + " for " + current);
          try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int n, total = 0;
            while ((n = in.read(chunk)) >= 0) {
              total += n;
              if (total > maxBytes) throw new IOException("Too large: " + current);
              buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
          }
        } catch (IOException e) {
          last = e;
          if (e.getMessage() != null && e.getMessage().startsWith("HTTP 4")) return throwIo(e);
          break;
        } finally {
          if (conn != null) conn.disconnect();
        }
      }
    }
    throw last != null ? last : new IOException("Too many redirects: " + url);
  }

  private static byte[] throwIo(IOException e) throws IOException { throw e; }

  private static byte[] readBytes(File f) throws IOException {
    try (FileInputStream in = new FileInputStream(f)) {
      ByteArrayOutputStream buf = new ByteArrayOutputStream();
      byte[] chunk = new byte[16384];
      int n;
      while ((n = in.read(chunk)) >= 0) buf.write(chunk, 0, n);
      return buf.toByteArray();
    }
  }

  private static String readText(File f) throws IOException {
    if (!f.isFile()) return "[]";
    return new String(readBytes(f), StandardCharsets.UTF_8);
  }

  private static void writeText(File f, String s) throws IOException {
    File dir = f.getParentFile();
    File tmp = File.createTempFile(f.getName() + "-", ".tmp", dir);
    try {
      try (FileOutputStream o = new FileOutputStream(tmp)) {
        o.write(s.getBytes(StandardCharsets.UTF_8));
      }
      if (!tmp.renameTo(f)) throw new IOException("Couldn't save " + f.getName());
    } finally {
      if (tmp.exists()) {
        //noinspection ResultOfMethodCallIgnored
        tmp.delete();
      }
    }
  }

  private static List<String> strList(JSONArray a) {
    List<String> out = new ArrayList<>();
    if (a == null) return out;
    for (int i = 0; i < a.length(); i++) {
      String s = a.optString(i, "").trim();
      if (!s.isEmpty()) out.add(s);
    }
    return out;
  }

  static String hostOf(String url) {
    try {
      String h = new URL(url).getHost();
      return h == null ? url : h.replaceFirst("^www\\.", "");
    } catch (Exception e) {
      return url;
    }
  }
}
