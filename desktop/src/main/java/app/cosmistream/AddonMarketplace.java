package app.cosmistream;

import java.io.ByteArrayInputStream;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Community add-on marketplace: Stremio's official add-on collection, the stremio-addons.net community
 * catalog, Kodi's official Omega repository (video, audio, subtitles & metadata add-ons), and CloudStream plugins
 * (the user's repositories plus CloudStream's own official one), merged and de-duplicated. Raw responses are cached on disk for {@link #CACHE_TTL}.
 */
final class AddonMarketplace {
  static final String OFFICIAL_URL = "https://api.strem.io/addonscollection.json";
  static final String COMMUNITY_URL = "https://stremio-addons.net/api/addon_catalog/all/stremio-addons.net.json";
  static final String KODI_REPO_URL = "https://mirrors.kodi.tv/addons/omega/addons.xml.gz";
  static final String KODI_MIRROR_BASE = "https://mirrors.kodi.tv/addons/omega/";
  static final String KODI_WEB_BASE = "https://kodi.tv/addons/omega/";
  /** The CloudStream project's own plugin repository; every other one is for the user to add. */
  static final String CLOUDSTREAM_URL = "https://raw.githubusercontent.com/recloudstream/extensions/builds/plugins.json";
  static final String SUBMIT_URL = "https://stremio-addons.net/";
  private static final Duration CACHE_TTL = Duration.ofHours(12);
  private static final int MAX_BYTES = 10 * 1024 * 1024;
  private static final int MAX_CHARS = 16 * 1024 * 1024;

  private static final Pattern KODI_ADDON_RE = Pattern.compile("(?is)<addon\\s+([^>]+)>(.*?)</addon>");
  private static final Pattern XML_ATTR_RE = Pattern.compile("([a-zA-Z0-9_-]+)\\s*=\\s*\"([^\"]*)\"");
  private static final Pattern KODI_SUMMARY_EN_RE = Pattern.compile("(?is)<summary[^>]*lang=\"en[^\"]*\"[^>]*>(.*?)</summary>");
  private static final Pattern KODI_SUMMARY_ANY_RE = Pattern.compile("(?is)<summary[^>]*>(.*?)</summary>");
  private static final Pattern KODI_DESC_EN_RE = Pattern.compile("(?is)<description[^>]*lang=\"en[^\"]*\"[^>]*>(.*?)</description>");
  private static final Pattern KODI_DESC_ANY_RE = Pattern.compile("(?is)<description[^>]*>(.*?)</description>");
  private static final Pattern KODI_ICON_RE = Pattern.compile("(?is)<icon>(.*?)</icon>");
  private static final Pattern KODI_PROVIDES_RE = Pattern.compile("(?is)<provides>(.*?)</provides>");

  /** One installable add-on. {@code transportUrl} is an https manifest URL (Stremio) or official ZIP URL (Kodi). */
  record Entry(String transportUrl, String id, String name, String version, String description, String logo,
               List<String> types, List<String> resources, boolean configurable, boolean configurationRequired,
               boolean official, boolean kodi, CloudStreamRepos.Plugin cloudStream) {

    Entry(String transportUrl, String id, String name, String version, String description, String logo, List<String> types,
          List<String> resources, boolean configurable, boolean configurationRequired, boolean official, boolean kodi) {
      this(transportUrl, id, name, version, description, logo, types, resources, configurable, configurationRequired,
          official, kodi, null);
    }

    /** The add-on's configuration page (Stremio: ".../configure", Kodi: official kodi.tv addon page). */
    String configureUrl() {
      if (kodi) return KODI_WEB_BASE + id + "/";
      String base = transportUrl.endsWith("/manifest.json")
          ? transportUrl.substring(0, transportUrl.length() - "/manifest.json".length()) : transportUrl;
      return base + "/configure";
    }
  }

  private AddonMarketplace() {}

  /** Loads Stremio official + community + Kodi official catalogs (cache first unless {@code refresh}). Blocking. */
  static List<Entry> load(Path configDir, boolean refresh) throws IOException {
    List<Entry> all = loadAll(configDir, refresh);
    if (!Libre.ENABLED) return all;
    List<Entry> out = new java.util.ArrayList<>();
    for (Entry e : all) if (!e.kodi()) out.add(e); // Kodi repository add-ons: see Libre
    return out;
  }

  private static List<Entry> loadAll(Path configDir, boolean refresh) throws IOException {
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
    try {
      String kodiXml = cachedFetchKodi(configDir, refresh);
      for (Entry e : parseKodiXml(kodiXml, KODI_MIRROR_BASE, true)) merged.putIfAbsent("kodi:" + e.id().toLowerCase(Locale.ROOT), e);
    } catch (IOException ex) {
      if (firstError == null) firstError = ex;
    }
    // Also merge add-ons from any user-uploaded Kodi repository ZIPs!
    for (KodiZipAddons.KodiZipAddon kz : KodiZipAddons.loadInstalled(configDir)) {
      if (!kz.enabled() || !kz.isRepository()) continue;
      try {
        byte[] raw = StremioAddons.fetchBytes(kz.repoInfoUrl(), "application/gzip, application/xml, */*", MAX_BYTES);
        String xml = (raw.length >= 2 && (raw[0] & 0xFF) == 0x1F && (raw[1] & 0xFF) == 0x8B)
            ? new String(gunzipCapped(raw, MAX_BYTES), StandardCharsets.UTF_8)
            : new String(raw, StandardCharsets.UTF_8);
        String base = kz.repoDatadirUrl().isBlank() ? KODI_MIRROR_BASE : kz.repoDatadirUrl();
        for (Entry e : parseKodiXml(xml, base, false)) {
          merged.putIfAbsent("kodi:" + e.id().toLowerCase(Locale.ROOT), e);
        }
      } catch (IOException ignored) {
        // One unreachable custom Kodi repo shouldn't break the rest of Marketplace
      }
    }
    if (!Libre.ENABLED) {
      for (Entry e : loadCloudStream(configDir, refresh)) merged.putIfAbsent("cs:" + e.id().toLowerCase(Locale.ROOT), e);
    }
    if (merged.isEmpty() && firstError != null) throw firstError;
    return new ArrayList<>(merged.values());
  }

  /** The plugins of the user's enabled CloudStream repositories, then the official ones. An unreachable list is left out. */
  private static List<Entry> loadCloudStream(Path configDir, boolean refresh) {
    List<CloudStreamRepos.Plugin> official = List.of();
    try {
      official = CloudStreamRepos.parsePluginsJson(
          cachedFetch(configDir, CLOUDSTREAM_URL, "marketplace-cloudstream.json", refresh), "CloudStream");
    } catch (IOException ignored) {}
    return cloudStreamEntries(CloudStreamRepos.fetchCatalog(configDir), official, CloudStreamRepos.loadInstalled(configDir));
  }

  /**
   * One entry per internal name. {@code own} ({@link CloudStreamRepos#fetchCatalog}: the user's repositories and the
   * installed plugins no repository lists) comes first, except that an installed plugin takes the newest entry of the
   * source it came from, or its Update button would never show.
   */
  static List<Entry> cloudStreamEntries(List<CloudStreamRepos.Plugin> own, List<CloudStreamRepos.Plugin> official,
      List<CloudStreamRepos.Plugin> installed) {
    java.util.Set<String> officialUrls = new java.util.HashSet<>();
    for (CloudStreamRepos.Plugin p : official) officialUrls.add(p.url());
    List<CloudStreamRepos.Plugin> listed = new ArrayList<>(own);
    listed.addAll(official);
    List<Entry> out = new ArrayList<>();
    for (CloudStreamRepos.Plugin p : CloudStreamRepos.merge(listed, installed)) {
      String icon = p.iconUrl().replace("%size%", "128").replace("%exact_size%", "128");
      out.add(new Entry(p.url(), p.internalName(), clean(p.name()),
          String.valueOf(p.version()), clean(p.description()), icon.startsWith("https://") ? icon : null, p.tvTypes(),
          List.of(), false, false, !p.url().isBlank() && officialUrls.contains(p.url()), false, p));
    }
    return out;
  }

  /**
   * A newer version from where {@code installed} came from. Versions of different sources are unrelated, and
   * "updating" across them would swap in another author's code.
   */
  static boolean updateAvailable(CloudStreamRepos.Plugin p, CloudStreamRepos.Plugin installed) {
    return p.version() > installed.version() && sameSource(p.url(), installed.url());
  }

  /**
   * Whether two addresses name the same plugin file of the same source: server, folder and file name (CloudStream
   * builds "InternalName.cs3", the same at every version). The repository's display name is its own choice.
   */
  static boolean sameSource(String a, String b) {
    String x = sourceFile(a);
    return x != null && x.equals(sourceFile(b));
  }

  /** "scheme://host:port/path" of a file address, or null when it has none that can be trusted. */
  private static String sourceFile(String url) {
    try {
      java.net.URI u = new java.net.URI(url);
      String scheme = u.getScheme(), host = u.getHost(), path = u.getRawPath();
      if (scheme == null || host == null || u.getRawUserInfo() != null || path == null || !path.startsWith("/")
          || path.endsWith("/")) return null;
      // A server may decode these into a way out of the folder.
      String low = path.toLowerCase(Locale.ROOT);
      if (low.contains("%2f") || low.contains("%5c") || low.contains("%2e") || (path + "/").contains("/../")) return null;
      scheme = scheme.toLowerCase(Locale.ROOT);
      int port = u.getPort() != -1 ? u.getPort() : scheme.equals("https") ? 443 : 80;
      return scheme + "://" + host.toLowerCase(Locale.ROOT) + ":" + port + path;
    } catch (java.net.URISyntaxException e) {
      return null;
    }
  }

  /** Whether {@code e} belongs under the Marketplace's type filter and contains every word of {@code query}. */
  static boolean matches(Entry e, String type, String query) {
    CloudStreamRepos.Plugin cs = e.cloudStream();
    boolean typeOk = switch (type) {
      case "Kodi" -> e.kodi();
      case "CloudStream" -> cs != null;
      case "Streams" -> cs != null || e.resources().contains("stream");
      case "Catalogs" -> e.resources().contains("catalog");
      case "Subtitles" -> e.resources().contains("subtitles");
      case "Movies" -> hasType(e, "movie", "animemovie");
      case "Series" -> hasType(e, "series", "tvseries");
      case "TV" -> hasType(e, "tv", "channel", "live");
      case "Anime" -> hasType(e, "anime", "animemovie", "ova")
          || (e.name() + " " + e.description()).toLowerCase(Locale.ROOT).contains("anime");
      default -> true;
    };
    if (!typeOk) return false;
    if (query.isBlank()) return true;
    String hay = e.name() + " " + e.description();
    if (cs != null) {
      hay += " " + cs.internalName() + " " + cs.repoName() + " " + cs.language() + " " + String.join(" ", cs.tvTypes())
          + " " + String.join(" ", cs.authors()) + " cloudstream";
    }
    hay = hay.toLowerCase(Locale.ROOT);
    for (String w : query.trim().toLowerCase(Locale.ROOT).split("\\s+")) if (!hay.contains(w)) return false;
    return true;
  }

  private static boolean hasType(Entry e, String... wanted) {
    for (String t : e.types()) for (String w : wanted) if (t.equalsIgnoreCase(w)) return true;
    return false;
  }

  /** Unpacks a gzipped repository list, refusing one that grows past {@code max} bytes. */
  static byte[] gunzipCapped(byte[] raw, int max) throws IOException {
    try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(raw))) {
      byte[] out = gz.readNBytes(max + 1);
      if (out.length > max) throw new IOException("Compressed repository XML exceeds size limit");
      return out;
    }
  }

  private static String cachedFetchKodi(Path configDir, boolean refresh) throws IOException {
    Path cache = configDir.resolve("marketplace-kodi.xml");
    boolean fresh = false;
    try {
      fresh = Files.isRegularFile(cache) && Files.getLastModifiedTime(cache).toMillis()
          > System.currentTimeMillis() - CACHE_TTL.toMillis();
    } catch (IOException ignored) {}
    if (fresh && !refresh) return Files.readString(cache, StandardCharsets.UTF_8);
    try {
      byte[] raw = StremioAddons.fetchBytes(KODI_REPO_URL, "application/gzip, application/xml, */*", MAX_BYTES);
      String xml;
      if (raw.length >= 2 && (raw[0] & 0xFF) == 0x1F && (raw[1] & 0xFF) == 0x8B) {
        xml = new String(gunzipCapped(raw, MAX_BYTES), StandardCharsets.UTF_8);
      } else {
        xml = new String(raw, StandardCharsets.UTF_8);
      }
      if (!xml.contains("<addon")) throw new IOException("Unexpected Kodi addons.xml");
      writeCache(cache, xml);
      return xml;
    } catch (IOException ex) {
      if (Files.isRegularFile(cache)) return Files.readString(cache, StandardCharsets.UTF_8);
      throw ex;
    }
  }

  /** Parses Kodi repository addons.xml into video/audio/subtitle/metadata marketplace entries. */
  static List<Entry> parseKodiXml(String xml) {
    return parseKodiXml(xml, KODI_MIRROR_BASE, true);
  }

  static List<Entry> parseKodiXml(String xml, String mirrorBase, boolean officialRepo) {
    List<Entry> out = new ArrayList<>();
    if (xml == null || xml.isBlank()) return out;
    String base = mirrorBase.endsWith("/") ? mirrorBase : mirrorBase + "/";
    Matcher m = KODI_ADDON_RE.matcher(xml);
    while (m.find()) {
      Map<String, String> attrs = new LinkedHashMap<>();
      Matcher am = XML_ATTR_RE.matcher(m.group(1));
      while (am.find()) attrs.put(am.group(1), unescapeXml(am.group(2)));
      String id = clean(attrs.get("id"));
      String name = clean(attrs.get("name"));
      String ver = clean(attrs.get("version"));
      if (id.isEmpty() || name.isEmpty()) continue;
      boolean isVideo = id.startsWith("plugin.video.");
      boolean isSubs = id.startsWith("service.subtitles.");
      boolean isAudio = id.startsWith("plugin.audio.");
      boolean isMeta = id.startsWith("metadata.");
      if (!isVideo && !isSubs && !isAudio && !isMeta) continue;
      String body = m.group(2);
      String desc = firstGroup(body, KODI_DESC_EN_RE, KODI_SUMMARY_EN_RE, KODI_DESC_ANY_RE, KODI_SUMMARY_ANY_RE);
      String iconRel = firstGroup(body, KODI_ICON_RE);
      String logo = iconRel.isEmpty() ? null : base + id + "/" + iconRel.replaceFirst("^/+", "");
      String provides = firstGroup(body, KODI_PROVIDES_RE).toLowerCase(Locale.ROOT);
      List<String> types = new ArrayList<>();
      types.add("kodi");
      if (isVideo || provides.contains("video")) { types.add("movie"); types.add("series"); types.add("tv"); }
      if (isAudio || provides.contains("audio")) types.add("music");
      List<String> resources = new ArrayList<>();
      resources.add("kodi");
      if (isVideo) resources.add("stream");
      if (isSubs) resources.add("subtitles");
      if (isMeta) resources.add("meta");
      String zipUrl = ver.isEmpty() ? KODI_WEB_BASE + id + "/" : base + id + "/" + id + "-" + ver + ".zip";
      out.add(new Entry(zipUrl, id, name, ver, clean(desc), logo, types, resources, true, false, officialRepo, true));
    }
    return out;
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
      writeCache(cache, text);
      return text;
    } catch (IOException ex) {
      if (Files.isRegularFile(cache)) return Files.readString(cache, StandardCharsets.UTF_8); // stale beats nothing
      throw ex;
    }
  }

  /** A temp file of its own each time: two loads at once must not write into each other's. */
  private static void writeCache(Path cache, String text) throws IOException {
    Files.createDirectories(cache.getParent());
    Path tmp = Files.createTempFile(cache.getParent(), cache.getFileName().toString() + "-", ".tmp");
    try {
      Files.writeString(tmp, text, StandardCharsets.UTF_8);
      Files.move(tmp, cache, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(tmp);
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
          configurable || required, required, official, false));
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
