package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Community add-on marketplace: Stremio's official add-on collection plus the stremio-addons.net community
 * catalog, merged (official first) and de-duplicated by manifest URL. Raw responses are cached on disk for
 * {@link #CACHE_TTL} so opening Settings doesn't hit the network every time.
 */
final class AddonMarketplace {
  static final String OFFICIAL_URL = "https://api.strem.io/addonscollection.json";
  static final String COMMUNITY_URL = "https://stremio-addons.net/api/addon_catalog/all/stremio-addons.net.json";
  static final String SUBMIT_URL = "https://stremio-addons.net/";
  private static final Duration CACHE_TTL = Duration.ofHours(12);
  private static final int MAX_BYTES = 8 * 1024 * 1024;
  private static final int MAX_CHARS = 16 * 1024 * 1024;

  /** One installable add-on. {@code transportUrl} is always an https manifest URL. */
  record Entry(String transportUrl, String id, String name, String version, String description, String logo,
               List<String> types, List<String> resources, boolean configurable, boolean configurationRequired,
               boolean official) {

    /** The add-on's configuration page (Stremio convention: ".../configure" next to the manifest). */
    String configureUrl() {
      String base = transportUrl.endsWith("/manifest.json")
          ? transportUrl.substring(0, transportUrl.length() - "/manifest.json".length()) : transportUrl;
      return base + "/configure";
    }
  }

  private AddonMarketplace() {}

  /** Loads both catalogs (cache first unless {@code refresh}); a source that fails is skipped. Blocking. */
  static List<Entry> load(Path configDir, boolean refresh) throws IOException {
    IOException firstError = null;
    Map<String, Entry> merged = new LinkedHashMap<>();
    for (boolean official : new boolean[]{true, false}) {
      try {
        String text = cachedFetch(configDir, official ? OFFICIAL_URL : COMMUNITY_URL,
            official ? "marketplace-official.json" : "marketplace-community.json", refresh);
        for (Entry e : parse(text, official)) merged.putIfAbsent(key(e.transportUrl()), e);
      } catch (IOException ex) {
        if (firstError == null) firstError = ex;
      }
    }
    if (merged.isEmpty() && firstError != null) throw firstError;
    return new ArrayList<>(merged.values());
  }

  private static String key(String url) {
    String k = url.toLowerCase(Locale.ROOT);
    return k.endsWith("/") ? k.substring(0, k.length() - 1) : k;
  }

  private static String cachedFetch(Path configDir, String url, String fileName, boolean refresh) throws IOException {
    Path cache = configDir.resolve(fileName);
    boolean fresh = false;
    try {
      fresh = Files.isRegularFile(cache) && Files.getLastModifiedTime(cache).toMillis()
          > System.currentTimeMillis() - CACHE_TTL.toMillis();
    } catch (IOException ignored) {}
    if (fresh && !refresh) return Files.readString(cache, StandardCharsets.UTF_8);
    try {
      String text = new String(StremioAddons.fetchBytes(url, "application/json", MAX_BYTES), StandardCharsets.UTF_8);
      parse(text, false); // only cache what parses
      Files.createDirectories(configDir);
      Path tmp = configDir.resolve(fileName + ".tmp");
      Files.writeString(tmp, text, StandardCharsets.UTF_8);
      Files.move(tmp, cache, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      return text;
    } catch (IOException ex) {
      if (Files.isRegularFile(cache)) return Files.readString(cache, StandardCharsets.UTF_8); // stale beats nothing
      throw ex;
    }
  }

  /** Parses either a bare array (official collection) or {"addons": [...]} (stremio-addons.net). */
  static List<Entry> parse(String text, boolean official) throws IOException {
    Object root;
    try {
      root = Json.parse(text, MAX_CHARS);
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid catalog JSON: " + ex.getMessage());
    }
    List<Object> items = Json.arr(root);
    if (items == null) {
      Map<String, Object> o = Json.obj(root);
      items = o == null ? null : Json.arr(o.get("addons"));
    }
    if (items == null) throw new IOException("Unexpected catalog format");
    List<Entry> out = new ArrayList<>();
    for (Object it : items) {
      Map<String, Object> d = Json.obj(it);
      if (d == null) continue;
      String url = Json.str(d, "transportUrl");
      Map<String, Object> m = Json.obj(d.get("manifest"));
      if (url == null || m == null || !url.startsWith("https://")) continue; // https only: we install from it
      String name = clean(Json.str(m, "name"));
      if (name.isEmpty()) continue;
      Map<String, Object> hints = Json.obj(m.get("behaviorHints"));
      boolean configurable = hints != null && Boolean.TRUE.equals(hints.get("configurable"));
      boolean required = hints != null && Boolean.TRUE.equals(hints.get("configurationRequired"));
      String logo = Json.str(m, "logo");
      if (logo != null && !logo.startsWith("https://")) logo = null;
      out.add(new Entry(url, clean(Json.str(m, "id")), name, clean(Json.str(m, "version")),
          clean(Json.str(m, "description")), logo, names(m.get("types")), names(m.get("resources")),
          configurable || required, required, official));
    }
    return out;
  }

  /** Strings, or the "name" of objects (resources may be {"name": "stream", ...}). */
  private static List<String> names(Object v) {
    List<String> out = new ArrayList<>();
    List<Object> l = Json.arr(v);
    if (l == null) return out;
    for (Object o : l) {
      String s = o instanceof String str ? str : Json.obj(o) != null ? Json.str(Json.obj(o), "name") : null;
      s = clean(s);
      if (!s.isEmpty() && !out.contains(s)) out.add(s);
    }
    return out;
  }

  /** Single-line plain text, capped (manifests are untrusted). */
  private static String clean(String s) {
    if (s == null) return "";
    String t = s.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
    return t.length() > 600 ? t.substring(0, 600) + "…" : t;
  }
}
