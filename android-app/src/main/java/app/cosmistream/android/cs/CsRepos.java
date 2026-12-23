package app.cosmistream.android.cs;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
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
    public final int version, status;
    public final List<String> tvTypes;

    Plugin(String internalName, String name, String description, int version, String url, String iconUrl,
           String language, List<String> tvTypes, int status, String repoName, String localPath) {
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
    }

    public boolean isInstalled() {
      return localPath != null && !localPath.isEmpty() && new File(localPath).isFile();
    }

    Plugin withPath(String path) {
      return new Plugin(internalName, name, description, version, url, iconUrl, language, tvTypes, status, repoName, path);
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
          String dec = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8).trim();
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
    if (!url.startsWith("http://") && !url.startsWith("https://")) {
      throw new IOException("A CloudStream repository link starts with https:// or cloudstreamrepo://");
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
    List<Repo> all = new ArrayList<>(loadRepos(c));
    all.removeIf(r -> r.url.equalsIgnoreCase(repo.url));
    all.add(repo);
    saveRepos(c, all);
    return repo;
  }

  public static void removeRepo(Context c, String url) throws IOException {
    List<Repo> all = new ArrayList<>(loadRepos(c));
    all.removeIf(r -> r.url.equalsIgnoreCase(url));
    saveRepos(c, all);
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
            strList(m.optJSONArray("tvTypes")), m.optInt("status", 1), repoName == null ? "" : repoName, ""));
      }
    } catch (JSONException ignored) {}
    return out;
  }

  /** Downloads {@code p}'s {@code .cs3} and records it as installed. Blocking. */
  public static Plugin install(Context c, Plugin p) throws IOException {
    if (p.url == null || p.url.isEmpty()) throw new IOException("No download link for " + p.name);
    byte[] bytes = fetch(p.url, MAX_CS3_BYTES);
    String safe = p.internalName.replaceAll("[^A-Za-z0-9._-]", "_");
    File dest = new File(pluginsDir(c), safe + ".cs3");
    File tmp = new File(pluginsDir(c), safe + ".cs3.tmp");
    try (FileOutputStream o = new FileOutputStream(tmp)) {
      o.write(bytes);
    }
    // Android 14+ only loads dynamic code from read-only files; replace the old file instead of writing over it.
    //noinspection ResultOfMethodCallIgnored
    dest.delete();
    if (!tmp.renameTo(dest)) throw new IOException("Couldn't save " + dest.getName());
    //noinspection ResultOfMethodCallIgnored
    dest.setReadOnly();
    Plugin stored = p.withPath(dest.getAbsolutePath());
    List<Plugin> all = new ArrayList<>(loadInstalled(c));
    all.removeIf(x -> x.internalName.equalsIgnoreCase(stored.internalName));
    all.add(stored);
    saveInstalled(c, all);
    CsEngine.forget(dest);
    return stored;
  }

  public static void uninstall(Context c, String internalName) throws IOException {
    List<Plugin> all = new ArrayList<>(loadInstalled(c));
    for (Plugin p : all) {
      if (p.internalName.equalsIgnoreCase(internalName) && p.localPath != null && !p.localPath.isEmpty()) {
        CsEngine.forget(new File(p.localPath));
        //noinspection ResultOfMethodCallIgnored
        new File(p.localPath).delete();
      }
    }
    all.removeIf(p -> p.internalName.equalsIgnoreCase(internalName));
    saveInstalled(c, all);
  }

  public static List<Repo> loadRepos(Context c) {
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

  public static List<Plugin> loadInstalled(Context c) {
    List<Plugin> out = new ArrayList<>();
    try {
      JSONArray arr = new JSONArray(readText(installedFile(c)));
      for (int i = 0; i < arr.length(); i++) {
        JSONObject m = arr.optJSONObject(i);
        if (m == null || m.optString("internalName", "").isEmpty()) continue;
        out.add(new Plugin(m.optString("internalName"), m.optString("name", m.optString("internalName")),
            m.optString("description", ""), m.optInt("version", 1), m.optString("url", ""), m.optString("iconUrl", ""),
            m.optString("language", ""), strList(m.optJSONArray("tvTypes")), m.optInt("status", 1),
            m.optString("repoName", ""), m.optString("localPath", "")));
      }
    } catch (IOException | JSONException ignored) {}
    return out;
  }

  private static void saveInstalled(Context c, List<Plugin> plugins) throws IOException {
    JSONArray arr = new JSONArray();
    try {
      for (Plugin p : plugins) {
        arr.put(new JSONObject().put("internalName", p.internalName).put("name", p.name)
            .put("description", p.description).put("version", p.version).put("url", p.url).put("iconUrl", p.iconUrl)
            .put("language", p.language).put("tvTypes", new JSONArray(p.tvTypes)).put("status", p.status)
            .put("repoName", p.repoName).put("localPath", p.localPath));
      }
    } catch (JSONException e) {
      throw new IOException(e);
    }
    writeText(installedFile(c), arr.toString());
  }

  // ---------- helpers ----------

  static byte[] fetch(String url, int maxBytes) throws IOException {
    IOException last = null;
    for (int attempt = 0; attempt < 3; attempt++) {
      HttpURLConnection conn = null;
      try {
        conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(30_000);
        conn.setRequestProperty("User-Agent", "CosmiStream");
        conn.setRequestProperty("Accept", "application/json, application/octet-stream, */*");
        int code = conn.getResponseCode();
        if (code / 100 != 2) throw new IOException("HTTP " + code + " for " + url);
        try (InputStream in = conn.getInputStream()) {
          ByteArrayOutputStream buf = new ByteArrayOutputStream();
          byte[] chunk = new byte[16384];
          int n, total = 0;
          while ((n = in.read(chunk)) >= 0) {
            total += n;
            if (total > maxBytes) throw new IOException("Too large: " + url);
            buf.write(chunk, 0, n);
          }
          return buf.toByteArray();
        }
      } catch (IOException e) {
        last = e;
        if (e.getMessage() != null && e.getMessage().startsWith("HTTP 4")) break;
      } finally {
        if (conn != null) conn.disconnect();
      }
    }
    throw last;
  }

  private static String readText(File f) throws IOException {
    if (!f.isFile()) return "[]";
    return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
  }

  private static void writeText(File f, String s) throws IOException {
    File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
    try (FileOutputStream o = new FileOutputStream(tmp)) {
      o.write(s.getBytes(StandardCharsets.UTF_8));
    }
    if (!tmp.renameTo(f)) throw new IOException("Couldn't save " + f.getName());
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
