package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Direct stream discovery for downloaded CloudStream {@code .cs3} extensions in CosmiStream Desktop.
 * Safely reads the provider's {@code mainUrl} and search endpoint hints from the {@code .cs3} archive's
 * {@code classes.dex} string table (pure Java, without executing Android DEX bytecode), searches the
 * provider's site for the open movie or episode, extracts embedded/direct video streams, and resolves
 * them through {@link VideoExtractors} so they appear and play directly in the Sources panel just like Torrentio.
 */
final class CloudStreamStreamer {
  private static final int MAX_DEX_BYTES = 16 * 1024 * 1024;
  private static final int MAX_HTML_BYTES = 2 * 1024 * 1024;

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(8))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();

  private static final Pattern LINK_RE = Pattern.compile(
      "(?is)<a\\s+([^>]*?href\\s*=\\s*[\"']([^\"'#][^\"']*)[\"'][^>]*)>(.*?)</a>");
  private static final Pattern TITLE_ATTR_RE = Pattern.compile("(?is)title\\s*=\\s*[\"']([^\"']+)[\"']");
  private static final Pattern IFRAME_RE = Pattern.compile(
      "(?is)<iframe[^>]+(?:src|data-src|data-litespeed-src|data-lazy-src)\\s*=\\s*[\"']([^\"']+)[\"']");
  private static final Pattern DATA_EMBED_RE = Pattern.compile(
      "(?is)(?:data-embed|data-url|data-iframe|data-player|data-src)\\s*=\\s*[\"']((?:https?:)?//[^\"'\\s]+)[\"']");
  private static final Pattern TAG_STRIP_RE = Pattern.compile("(?is)<[^>]+>");
  private static final Pattern JSON_ITEM_RE = Pattern.compile(
      "(?is)\\{[^{}]*\"(?:title|name)\"\\s*:\\s*\"([^\"]{2,160})\"[^{}]*\"(?:url|link|slug|href)\"\\s*:\\s*\"([^\"]+)\"[^{}]*\\}");

  private static final Set<String> IGNORED_HOSTS = Set.of(
      "github.com", "raw.githubusercontent.com", "google.com", "googleapis.com", "gstatic.com",
      "w3.org", "apache.org", "android.com", "schema.org", "mozilla.org", "cloudflare.com",
      "themoviedb.org", "image.tmdb.org", "imdb.com", "jsdelivr.net", "cdnjs.cloudflare.com",
      "facebook.com", "twitter.com", "x.com", "instagram.com", "t.me", "telegram.me",
      "discord.gg", "discord.com", "youtube.com", "youtu.be", "googletagmanager.com",
      "googlesyndication.com", "doubleclick.net", "recaptcha.net", "hcaptcha.com",
      "challenges.cloudflare.com", "gravatar.com", "wp.org", "wordpress.org"
  );

  /** Video embed hosters: never chosen as a provider's mainUrl, but kept as playable embeds. */
  private static final Set<String> EMBED_HOSTERS = Set.of(
      "ok.ru", "odnoklassniki.ru", "vidmoly.to", "vidmoly.me", "vidmoly.net",
      "streamtape.com", "streamtape.to", "dood.to", "dood.so", "dood.la", "d000d.com",
      "filemoon.sx", "filemoon.to", "mixdrop.co", "mixdrop.to", "voe.sx", "rapidrame.com",
      "closeload.com", "molystream.org", "vk.com", "vimeo.com", "dailymotion.com",
      "player.vimeo.com", "openload.co", "fembed.com", "sibnet.ru", "mail.ru"
  );

  record Cs3Meta(String mainUrl, List<String> fallbackUrls, List<String> searchPaths) {
    Cs3Meta(String mainUrl, List<String> searchPaths) {
      this(mainUrl, List.of(), searchPaths);
    }
  }

  record DiscoveredStream(
      String pluginInternalName,
      String pluginName,
      String title,
      String details,
      String url,
      String referer,
      /** Set when the plugin itself produced this link (real CloudStream runtime): already playable. */
      CloudStreamEngine.Link link
  ) {
    DiscoveredStream(String pluginInternalName, String pluginName, String title, String details, String url, String referer) {
      this(pluginInternalName, pluginName, title, details, url, referer, null);
    }
  }

  private static final Map<String, Cs3Meta> META_CACHE = new ConcurrentHashMap<>();
  private static final Map<String, String> LAST_NOTE = new ConcurrentHashMap<>();

  private CloudStreamStreamer() {}

  private static final Map<String, String> LAST_TRACE = new ConcurrentHashMap<>();

  /** The last run's step-by-step log for a plugin (search results, match, episode, errors), or "". */
  static String lastTrace(String internalName) {
    return internalName == null ? "" : LAST_TRACE.getOrDefault(internalName, "");
  }

  static String lastNote(String internalName) {
    return internalName == null ? "" : LAST_NOTE.getOrDefault(internalName, "");
  }

  /** True when {@code plugin}'s {@code tvTypes} can serve a movie or series. */
  static boolean supportsMediaType(CloudStreamRepos.Plugin plugin, boolean isSeries) {
    if (plugin == null || !plugin.isInstalled()) return false;
    List<String> types = plugin.tvTypes();
    if (types == null || types.isEmpty()) return true;
    for (String t : types) {
      String l = t.toLowerCase(Locale.ROOT);
      if (isSeries && (l.contains("series") || l.contains("anime") || l.contains("asian") || l.contains("cartoon")
          || l.contains("ova") || l.contains("documentary"))) {
        return true;
      }
      if (!isSeries && (l.contains("movie") || l.contains("anime") || l.contains("documentary") || l.contains("cartoon")
          || l.contains("torrent") || l.contains("others"))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Reads the provider's {@code mainUrl} and search URL patterns from a {@code .cs3} archive's
   * {@code classes.dex} string table (pure Java, no DEX execution).
   */
  static Cs3Meta inspectCs3(CloudStreamRepos.Plugin plugin) {
    if (plugin == null || !plugin.isInstalled()) return new Cs3Meta("", List.of());
    Path p = Path.of(plugin.localPath());
    long mtime = 0L, sz = 0L;
    try { mtime = Files.getLastModifiedTime(p).toMillis(); sz = Files.size(p); } catch (IOException ignored) {}
    String key = plugin.localPath() + "@" + mtime + ":" + sz;
    Cs3Meta cached = META_CACHE.get(key);
    if (cached != null) return cached;
    Cs3Meta parsed = inspectDexArchive(p, plugin.name(), plugin.internalName());
    META_CACHE.put(key, parsed);
    return parsed;
  }

  static Cs3Meta inspectDexArchive(Path cs3Path, String pluginName, String internalName) {
    List<String> strings = new ArrayList<>();
    try (InputStream fis = Files.newInputStream(cs3Path); ZipInputStream zis = new ZipInputStream(fis)) {
      ZipEntry e;
      while ((e = zis.getNextEntry()) != null) {
        if (e.isDirectory()) continue;
        String n = e.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (n.endsWith(".dex")) {
          byte[] dex = readCapped(zis, MAX_DEX_BYTES);
          strings.addAll(extractDexStrings(dex));
        }
      }
    } catch (IOException ignored) {}
    return classifyDexStrings(strings, pluginName, internalName);
  }

  /** Pure DEX string-pool parser (standard Android DEX v035–v041 format). */
  static List<String> extractDexStrings(byte[] dex) {
    List<String> out = new ArrayList<>();
    if (dex == null || dex.length < 112) return out;
    if (dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x' || dex[3] != '\n') return out;
    ByteBuffer bb = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
    int strCount = bb.getInt(56);
    int strOff = bb.getInt(60);
    if (strCount <= 0 || strOff <= 0 || strOff >= dex.length) return out;
    int limit = Math.min(strCount, 30000);
    for (int i = 0; i < limit; i++) {
      int idPos = strOff + i * 4;
      if (idPos + 4 > dex.length) break;
      int dataOff = bb.getInt(idPos);
      if (dataOff <= 0 || dataOff >= dex.length) continue;
      // Skip ULEB128 utf16_size
      int p = dataOff;
      int shift = 0;
      while (p < dex.length && shift < 35) {
        int b = dex[p++] & 0xFF;
        if ((b & 0x80) == 0) break;
        shift += 7;
      }
      int start = p;
      int maxEnd = Math.min(dex.length, start + 512);
      while (p < maxEnd && dex[p] != 0) p++;
      if (p > start) {
        out.add(new String(dex, start, p - start, StandardCharsets.UTF_8));
      }
    }
    return out;
  }

  /** Identifies the provider's {@code mainUrl} and search endpoint hints from extracted DEX strings. */
  static Cs3Meta classifyDexStrings(List<String> strings, String pluginName, String internalName) {
    String nameHint = norm(pluginName + " " + internalName).replace(" ", "");
    String pName = norm(pluginName).replace(" ", "");
    String iName = norm(internalName).replace(" ", "");
    Map<String, Integer> hostScores = new LinkedHashMap<>();
    LinkedHashSet<String> searchPaths = new LinkedHashSet<>();

    for (String s : strings) {
      if (s == null || s.length() < 4 || s.length() > 260) continue;
      String t = s.trim();
      String l = t.toLowerCase(Locale.ROOT);
      if (l.startsWith("https://") || l.startsWith("http://")) {
        try {
          URI u = URI.create(t.replace(" ", "%20"));
          String host = u.getHost();
          if (host == null || !host.contains(".") || isIgnoredHost(host) || isEmbedHoster(host)) continue;
          String path = u.getPath() == null ? "" : u.getPath();
          String query = u.getQuery() == null ? "" : "?" + u.getQuery();
          int score = 10;
          if (path.isEmpty() || path.equals("/")) score += 35;
          if (query.isEmpty()) score += 10;
          String hostClean = host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
          String hostBase = hostClean.contains(".") ? hostClean.substring(0, hostClean.lastIndexOf('.')) : hostClean;
          String hostNorm = hostBase.replaceAll("[^a-z0-9]", "");
          // Penalize helper/API/CDN subdomains (e.g. api.wecollege.net) vs the provider's own main site
          if (hostClean.startsWith("api.") || hostClean.startsWith("cdn.") || hostClean.startsWith("static.")
              || hostClean.startsWith("img.") || hostClean.startsWith("images.") || hostClean.startsWith("assets.")) {
            score -= 55;
          }
          // Strongly boost domains matching the plugin name (e.g. "filmmodu" -> filmmodu17.com)
          if ((!pName.isEmpty() && (hostNorm.contains(pName) || pName.contains(hostNorm)))
              || (!iName.isEmpty() && (hostNorm.contains(iName) || iName.contains(hostNorm)))
              || hasSharedPrefix(hostNorm, nameHint, 5)) {
            score += 140;
          }
          if (l.startsWith("https://")) score += 5;
          if (l.contains(".png") || l.contains(".jpg") || l.contains(".svg") || l.contains(".ico")
              || l.contains(".js") || l.contains(".css")) score -= 80;
          String origin = u.getScheme() + "://" + host + (u.getPort() > 0 ? ":" + u.getPort() : "");
          hostScores.merge(origin, score, Math::max);

          if (l.contains("?s=") || l.contains("?term=") || l.contains("search?q=") || l.contains("arama?q=")
              || l.contains("/search/") || l.contains("/arama/") || l.contains("/film-ara")) {
            String rel = path + query;
            if (!rel.isEmpty() && rel.length() < 80) searchPaths.add(rel);
          }
        } catch (Exception ignored) {}
      } else if ((l.startsWith("/?") || l.startsWith("/search") || l.startsWith("/arama")
          || l.startsWith("/film-ara") || l.startsWith("/dizi-ara") || l.startsWith("/api/search"))
          && t.length() < 60 && !t.contains(" ") && !t.contains("\n")) {
        searchPaths.add(t);
      }
    }
    List<Map.Entry<String, Integer>> ranked = new ArrayList<>(hostScores.entrySet());
    ranked.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
    String bestUrl = ranked.isEmpty() ? "" : ranked.get(0).getKey();
    List<String> fallbacks = new ArrayList<>();
    for (int i = 1; i < Math.min(3, ranked.size()); i++) fallbacks.add(ranked.get(i).getKey());
    return new Cs3Meta(bestUrl, fallbacks, new ArrayList<>(searchPaths));
  }

  private static boolean hasSharedPrefix(String a, String b, int minLen) {
    if (a == null || b == null || a.length() < minLen || b.length() < minLen) return false;
    return a.startsWith(b.substring(0, minLen)) || b.startsWith(a.substring(0, minLen));
  }

  /** "tr" / "tur" / "Türkçe" / "Turkish (forced)" → "Turkish"; null when it isn't a language. */
  static String languageName(String raw) { return LanguageNames.english(raw); }

  /**
   * Searches a downloaded CloudStream provider's website for {@code title} (plus localized titles for
   * {@code plugin.language()} resolved via {@link MultiLangTitles}) and {@code season}/{@code episode}
   * when {@code isSeries}, returning playable stream/embed rows ready for the Sources panel.
   */
  static List<DiscoveredStream> searchStreams(CloudStreamRepos.Plugin plugin, String imdbId, String title, String year,
                                              boolean isSeries, Integer season, Integer episode) {
    if (plugin == null || !plugin.isInstalled() || title == null || title.isBlank()) return List.of();
    LAST_NOTE.remove(plugin.internalName());
    // Multilang title variants: localized title for plugin.language() (e.g. Turkish "Yüzüklerin Efendisi") + English title
    List<String> titleVariants = MultiLangTitles.titlesFor(imdbId, title, plugin.language());

    // Preferred: run the plugin's own search/load/loadLinks through the CloudStream runtime.
    if (CloudStreamRuntime.ready(CosmiStream.CONFIG_DIR)) {
      return runPlugin(plugin, titleVariants, title, year, isSeries, season, episode);
    }
    String why = CloudStreamRuntime.lastError();

    List<DiscoveredStream> scraped = scrapeStreams(plugin, titleVariants, title, year, isSeries, season, episode);
    if (scraped.isEmpty() && !why.isBlank()) {
      LAST_NOTE.put(plugin.internalName(), lastNote(plugin.internalName())
          + (lastNote(plugin.internalName()).isBlank() ? "" : " \u00B7 ") + why);
    }
    return scraped;
  }

  /**
   * {@code cosmistream --cloudstream-test <plugin> <title> [year] [season episode]}: runs an installed plugin
   * from the terminal and prints every step (conversion, results, match, episode, links) for troubleshooting.
   */
  static int cliTest(String[] a) {
    if (a.length < 2) {
      System.err.println("usage: cosmistream --cloudstream-test <plugin name> <title> [year] [season episode]");
      for (CloudStreamRepos.Plugin p : CloudStreamRepos.loadInstalled(CosmiStream.CONFIG_DIR)) {
        System.err.println("  installed: " + p.name() + (p.isInstalled() ? "" : " (file missing)"));
      }
      return 2;
    }
    CloudStreamRepos.Plugin plugin = null;
    for (CloudStreamRepos.Plugin p : CloudStreamRepos.loadInstalled(CosmiStream.CONFIG_DIR)) {
      if (p.name().equalsIgnoreCase(a[0]) || p.internalName().equalsIgnoreCase(a[0])) plugin = p;
    }
    if (plugin == null || !plugin.isInstalled()) {
      System.err.println("No installed CloudStream plugin named " + a[0]);
      return 2;
    }
    String year = a.length > 2 ? a[2] : "";
    boolean series = a.length > 4;
    Integer season = series ? Integer.valueOf(a[3]) : null;
    Integer episode = series ? Integer.valueOf(a[4]) : null;
    System.out.println("Plugin: " + plugin.name() + " (" + plugin.localPath() + ")");
    System.out.println("SNI split: " + (SniBypass.enabled() ? "on" : "off") + " \u00B7 browser for Cloudflare: "
        + java.util.Objects.requireNonNullElse(CloudflareSolver.findBrowser(), "none"));
    CloudflareSolver.configure(CosmiStream.CONFIG_DIR, m -> System.out.println("  [cloudflare] " + m));
    if (!CloudStreamRuntime.ready(CosmiStream.CONFIG_DIR)) {
      System.out.println("Runtime unavailable: " + CloudStreamRuntime.lastError());
      return 1;
    }
    List<String> titles = MultiLangTitles.titlesFor(null, a[1], plugin.language());
    System.out.println("Titles: " + titles);
    long t0 = System.currentTimeMillis();
    try {
      List<CloudStreamEngine.Link> links = CloudStreamRuntime.findLinks(CosmiStream.CONFIG_DIR, plugin, titles, year,
          series, season, episode, m -> System.out.println("  " + m));
      System.out.println(links.size() + " link(s) in " + (System.currentTimeMillis() - t0) + " ms");
      for (CloudStreamEngine.Link l : links) {
        System.out.println("  [" + l.type() + " " + CloudStreamRuntime.qualityLabel(l.quality()) + "] " + l.name()
            + "\n      " + l.url() + "\n      referer=" + l.referer() + " headers=" + l.headers().keySet()
            + " subs=" + l.subtitles().size());
      }
      return links.isEmpty() ? 1 : 0;
    } catch (Exception e) {
      System.out.println("FAILED after " + (System.currentTimeMillis() - t0) + " ms: " + e.getMessage());
      if (!CloudflareSolver.lastProblem().isBlank()) System.out.println("  " + CloudflareSolver.lastProblem());
      return 1;
    }
  }

  private static List<DiscoveredStream> runPlugin(CloudStreamRepos.Plugin plugin, List<String> titleVariants, String title,
                                                  String year, boolean isSeries, Integer season, Integer episode) {
    List<CloudStreamEngine.Link> links;
    StringBuffer trace = new StringBuffer();
    LAST_TRACE.remove(plugin.internalName());
    try {
      links = CloudStreamRuntime.findLinks(CosmiStream.CONFIG_DIR, plugin, titleVariants, year, isSeries, season, episode,
          msg -> {
            if (trace.length() < 6000) trace.append(msg).append('\n');
            LAST_TRACE.put(plugin.internalName(), trace.toString().trim());
          });
    } catch (Exception ex) {
      String m = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
      String cf = CloudflareSolver.lastProblem();
      String head = m.startsWith(plugin.name() + ":") ? m : plugin.name() + ": " + m;
      LAST_NOTE.put(plugin.internalName(), head + (cf.isBlank() ? "" : " \u00B7 " + cf));
      return List.of();
    }
    List<CloudStreamEngine.Link> playable = new ArrayList<>();
    for (CloudStreamEngine.Link l : links) {
      if (l.url() == null || l.url().isBlank()) continue;
      playable.add(l);
    }
    playable.sort((a, b) -> Integer.compare(b.quality(), a.quality()));
    List<DiscoveredStream> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (CloudStreamEngine.Link l : playable) {
      if (!seen.add(l.url())) continue;
      String q = CloudStreamRuntime.qualityLabel(l.quality());
      String kind = "M3U8".equals(l.type()) ? "HLS" : "DASH".equals(l.type()) ? "DASH"
          : isTorrentLink(l) ? "Torrent" : "";
      String name = l.name() == null || l.name().isBlank() ? plugin.name() : l.name();
      String head = (q.isEmpty() ? "" : q + " \u00B7 ") + name;
      // The link's source name (Turkish plugins write "Dublaj" / "Altyazı" there) and its subtitle languages
      // ("Turkish subs") go into the row, where the Sources language filter reads them.
      String source = l.source() == null || l.source().isBlank() || l.source().equalsIgnoreCase(name) ? "" : l.source();
      java.util.LinkedHashSet<String> subLangs = new java.util.LinkedHashSet<>();
      for (CloudStreamEngine.Subtitle sub : l.subtitles()) {
        String ln = languageName(sub.lang());
        if (ln != null) subLangs.add(ln + " subs");
      }
      String details = String.join(" \u00B7 ", java.util.stream.Stream.of(
              hostOf(l.url()), kind, source,
              subLangs.isEmpty() ? (l.subtitles().isEmpty() ? "" : l.subtitles().size() + " subs") : String.join(" \u00B7 ", subLangs),
              l.matchedTitle() == null || l.matchedTitle().isBlank() ? "" : "\u201C" + l.matchedTitle() + "\u201D")
          .filter(x -> !x.isBlank()).toList());
      out.add(new DiscoveredStream(plugin.internalName(), plugin.name(), head, details,
          isTorrentLink(l) ? "" : l.url(), l.referer(), l));
    }
    return out;
  }

  // ---------- Torrent / magnet links from plugins ----------

  private static final Pattern BTIH_RE = Pattern.compile("(?i)xt=urn:btih:([0-9a-f]{40}|[a-z2-7]{32})");

  /** True for a plugin link that is a magnet URI or a {@code .torrent} file (CloudStream TORRENT / MAGNET types). */
  static boolean isTorrentLink(CloudStreamEngine.Link l) {
    if (l == null || l.url() == null) return false;
    String t = l.type() == null ? "" : l.type();
    return t.equals("TORRENT") || t.equals("MAGNET") || l.url().regionMatches(true, 0, "magnet:", 0, 7);
  }

  /**
   * Turns a plugin's magnet / {@code .torrent} link into the same torrent stream Torrentio rows use
   * (info hash + {@code tracker:} sources), so it streams and downloads through {@link TorrentStreamer}.
   * Blocking for {@code .torrent} URLs (the file is fetched to read its info hash); call off the EDT.
   * Returns null when no info hash can be found.
   */
  static StremioAddons.Stream torrentStream(DiscoveredStream ds) {
    CloudStreamEngine.Link l = ds.link();
    if (l == null) return null;
    String url = l.url().trim();
    String hash = null;
    List<String> sources = new ArrayList<>();
    if (url.regionMatches(true, 0, "magnet:", 0, 7)) {
      Matcher m = BTIH_RE.matcher(url);
      if (!m.find()) return null;
      hash = m.group(1).length() == 32 ? CosmiStream.base32ToHex(m.group(1)) : m.group(1).toLowerCase(Locale.ROOT);
      int q = url.indexOf('?');
      for (String part : (q < 0 ? "" : url.substring(q + 1)).split("&")) {
        int eq = part.indexOf('=');
        if (eq > 0 && part.substring(0, eq).equals("tr") && sources.size() < 20) {
          try {
            sources.add("tracker:" + java.net.URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8));
          } catch (IllegalArgumentException ignored) {}
        }
      }
    } else {
      byte[] torrent = fetchBytes(url, l);
      if (torrent == null) return null;
      TorrentMeta tm = parseTorrent(torrent);
      if (tm == null) return null;
      hash = tm.infoHash();
      for (String tr : tm.trackers()) if (sources.size() < 20) sources.add("tracker:" + tr);
    }
    String name = ds.title();
    return new StremioAddons.Stream(ds.pluginName(), name, ds.details(), null, hash, null, sources);
  }

  private static byte[] fetchBytes(String url, CloudStreamEngine.Link l) {
    Map<String, String> h = new LinkedHashMap<>();
    h.put("User-Agent", VideoExtractors.BROWSER_UA);
    if (l.headers() != null) h.putAll(l.headers());
    if (l.referer() != null && !l.referer().isBlank()) h.put("Referer", l.referer());
    try {
      SniBypass.Response r = SniBypass.fetch(url, h, null, 8 * 1024 * 1024, 15_000);
      return r.status() / 100 == 2 ? r.bytes() : null;
    } catch (IOException e) {
      return null;
    }
  }

  record TorrentMeta(String infoHash, List<String> trackers) {}

  /** Reads the info hash (SHA-1 of the bencoded {@code info} dictionary) and trackers of a {@code .torrent} file. */
  static TorrentMeta parseTorrent(byte[] b) {
    try {
      if (b.length < 2 || b[0] != 'd') return null;
      int[] pos = {1};
      String hash = null;
      LinkedHashSet<String> trackers = new LinkedHashSet<>();
      while (pos[0] < b.length && b[pos[0]] != 'e') {
        String key = new String(bencString(b, pos), StandardCharsets.UTF_8);
        int start = pos[0];
        if (key.equals("announce") && b[start] >= '0' && b[start] <= '9') {
          trackers.add(new String(bencString(b, pos), StandardCharsets.UTF_8));
          continue;
        }
        if (key.equals("announce-list") && b[start] == 'l') {
          pos[0]++;
          while (b[pos[0]] != 'e') {
            if (b[pos[0]] == 'l') {
              pos[0]++;
              while (b[pos[0]] != 'e') trackers.add(new String(bencString(b, pos), StandardCharsets.UTF_8));
              pos[0]++;
            } else {
              bencSkip(b, pos);
            }
          }
          pos[0]++;
          continue;
        }
        bencSkip(b, pos);
        if (key.equals("info")) {
          byte[] info = java.util.Arrays.copyOfRange(b, start, pos[0]);
          hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(info));
        }
      }
      return hash == null ? null : new TorrentMeta(hash, new ArrayList<>(trackers));
    } catch (Exception e) {
      return null;
    }
  }

  private static byte[] bencString(byte[] b, int[] pos) {
    int p = pos[0];
    int colon = p;
    while (b[colon] != ':') colon++;
    int len = Integer.parseInt(new String(b, p, colon - p, StandardCharsets.US_ASCII));
    if (len < 0 || colon + 1 + len > b.length) throw new IllegalArgumentException("bad bencode string");
    pos[0] = colon + 1 + len;
    return java.util.Arrays.copyOfRange(b, colon + 1, colon + 1 + len);
  }

  private static void bencSkip(byte[] b, int[] pos) {
    bencSkip(b, pos, 0);
  }

  private static void bencSkip(byte[] b, int[] pos, int depth) {
    if (depth > 64) throw new IllegalArgumentException("bencode nesting too deep");
    byte c = b[pos[0]];
    if (c == 'i') {
      while (b[pos[0]] != 'e') pos[0]++;
      pos[0]++;
    } else if (c == 'l' || c == 'd') {
      pos[0]++;
      while (b[pos[0]] != 'e') bencSkip(b, pos, depth + 1);
      pos[0]++;
    } else if (c >= '0' && c <= '9') {
      bencString(b, pos);
    } else {
      throw new IllegalArgumentException("bad bencode");
    }
  }

  /** Built-in fallback when the CloudStream runtime is unavailable: guesses the site's search page and scrapes embeds. */
  private static List<DiscoveredStream> scrapeStreams(CloudStreamRepos.Plugin plugin, List<String> titleVariants, String title,
                                                      String year, boolean isSeries, Integer season, Integer episode) {
    Cs3Meta meta = inspectCs3(plugin);
    if (meta.mainUrl().isBlank()) {
      LAST_NOTE.put(plugin.internalName(), "No mainUrl found in " + plugin.name() + " (.cs3)");
      return List.of();
    }
    List<String> candidateBases = new ArrayList<>();
    candidateBases.add(meta.mainUrl());
    candidateBases.addAll(meta.fallbackUrls());

    LinkedHashSet<String> querySet = new LinkedHashSet<>();
    for (String tv : titleVariants) querySet.addAll(buildSearchQueries(tv));
    List<String> queries = new ArrayList<>(querySet);

    String base = meta.mainUrl();
    String matchedPageUrl = null;
    String matchedLabel = title;
    boolean hitBotGate = false;

    outer:
    for (String candBase : candidateBases) {
      base = candBase;
      LinkedHashSet<String> templates = new LinkedHashSet<>();
      for (String sp : meta.searchPaths()) {
        if (sp.endsWith("=") || sp.endsWith("/")) templates.add(base + sp + "%s");
        else if (sp.contains("%s")) templates.add(base + sp);
      }
      templates.add(base + "/?s=%s");
      templates.add(base + "/film-ara?term=%s");
      templates.add(base + "/arama/?s=%s");
      templates.add(base + "/search?q=%s");
      templates.add(base + "/arama?q=%s");
      templates.add(base + "/search/%s");

      for (String q : queries) {
        String enc = URLEncoder.encode(q, StandardCharsets.UTF_8);
        for (String tmpl : templates) {
          String searchUrl = tmpl.replace("%s", enc);
          FetchRes res = fetchText(searchUrl, base + "/");
          if (res.botGated) {
            hitBotGate = true;
            break; // Never attempt to bypass anti-bot/CAPTCHA; try next candidate host if any
          }
          if (res.body == null || res.body.isBlank()) continue;
          for (String variant : titleVariants) {
            String[] hit = findBestTitleLink(res.body, base, variant, year);
            if (hit != null) {
              matchedPageUrl = hit[0];
              matchedLabel = hit[1];
              hitBotGate = false;
              break outer;
            }
          }
        }
      }
    }

    if (hitBotGate) {
      LAST_NOTE.put(plugin.internalName(), plugin.name() + " (" + hostOf(base) + ") is gated by an anti-bot challenge");
      return List.of();
    }
    if (matchedPageUrl == null) {
      LAST_NOTE.put(plugin.internalName(), "No direct match on " + hostOf(base) + " for \"" + title + "\"");
      return List.of();
    }

    // Open the matched title page (and follow to the specific episode page if series)
    FetchRes pageRes = fetchText(matchedPageUrl, base + "/");
    if (pageRes.botGated || pageRes.body == null || pageRes.body.isBlank()) return List.of();

    String targetUrl = matchedPageUrl;
    String targetHtml = pageRes.body;
    if (isSeries && season != null && episode != null) {
      String epUrl = findEpisodeLink(pageRes.body, base, season, episode);
      if (epUrl != null && !epUrl.equals(matchedPageUrl)) {
        FetchRes epRes = fetchText(epUrl, matchedPageUrl);
        if (!epRes.botGated && epRes.body != null && !epRes.body.isBlank()) {
          targetUrl = epUrl;
          targetHtml = epRes.body;
        }
      }
    }

    // Extract direct HLS/MP4 streams and embedded video players from the target page
    List<DiscoveredStream> out = new ArrayList<>();
    Set<String> seenUrls = new LinkedHashSet<>();

    VideoExtractors.Extracted direct = VideoExtractors.extractFromHtml(targetHtml, targetUrl, plugin.name());
    if (direct != null && seenUrls.add(direct.url())) {
      out.add(new DiscoveredStream(plugin.internalName(), plugin.name(),
          matchedLabel + " · Direct Stream", hostOf(direct.url()) + " · " + plugin.name(),
          direct.url(), targetUrl));
    }

    List<String> embeds = extractEmbedUrls(targetHtml, base);
    int idx = 1;
    for (String emb : embeds) {
      if (!seenUrls.add(emb)) continue;
      String host = hostOf(emb);
      String label = host.isEmpty() ? ("Mirror " + idx) : capitalizeHost(host);
      out.add(new DiscoveredStream(plugin.internalName(), plugin.name(),
          label + " · " + matchedLabel,
          host + " · via " + plugin.name(),
          emb, targetUrl));
      if (++idx > 10) break;
    }
    return out;
  }

  /** Resolves a discovered CloudStream embed/stream row into a playable {@link PlayerOverlay.Source} for mpv. */
  static PlayerOverlay.Source resolveToPlayable(DiscoveredStream ds) throws IOException {
    if (ds == null || ds.url() == null || ds.url().isBlank()) throw new IOException("Empty stream URL");
    if (ds.link() != null) return CloudStreamRuntime.toSource(ds.link(), ds.pluginName());
    String url = ds.url().trim();
    String ref = (ds.referer() == null || ds.referer().isBlank()) ? originOf(url) + "/" : ds.referer();

    // Already direct HLS / MP4
    if (url.toLowerCase(Locale.ROOT).matches(".*\\.(m3u8|mp4|mkv|webm|ts)([?#].*)?$")) {
      Map<String, String> props = new LinkedHashMap<>();
      props.put("user-agent", VideoExtractors.BROWSER_UA);
      props.put("referrer", ref);
      return new PlayerOverlay.Source(url, props, List.of(), 0, ds.pluginName());
    }

    // Try direct extractor first (Vidmoly, OK.ru, Streamtape, Doodstream, Filemoon, P.A.C.K.E.R, JWPlayer)
    VideoExtractors.Extracted ex = VideoExtractors.tryExtract(url, ref);
    if (ex != null && !ex.url().isBlank()) {
      return new PlayerOverlay.Source(ex.url(), ex.headers(), List.of(), 0, ex.extractorName());
    }

    // Follow 1 inner iframe hop (many streaming sites wrap Vidmoly/OK.ru/Filemoon inside a local /player/ iframe)
    FetchRes inner = fetchText(url, ref);
    if (!inner.botGated && inner.body != null && !inner.body.isBlank()) {
      VideoExtractors.Extracted fromInner = VideoExtractors.extractFromHtml(inner.body, url, ds.pluginName());
      if (fromInner != null && !fromInner.url().isBlank()) {
        return new PlayerOverlay.Source(fromInner.url(), fromInner.headers(), List.of(), 0, fromInner.extractorName());
      }
      for (String nested : extractEmbedUrls(inner.body, originOf(url))) {
        if (nested.equals(url)) continue;
        VideoExtractors.Extracted ex2 = VideoExtractors.tryExtract(nested, url);
        if (ex2 != null && !ex2.url().isBlank()) {
          return new PlayerOverlay.Source(ex2.url(), ex2.headers(), List.of(), 0, ex2.extractorName());
        }
      }
    }
    throw new IOException("Couldn't extract a direct playable stream from " + hostOf(url)
        + " (the host may use an unsupported player or anti-bot protection).");
  }

  // ---------- HTML / Link Parsing Helpers ----------

  static String[] findBestTitleLink(String body, String base, String title, String year) {
    String target = norm(title);
    String shortTarget = title.contains(":") ? norm(title.substring(0, title.indexOf(':'))) : target;
    String[] targetWords = target.split("\\s+");
    String bestUrl = null;
    String bestLabel = null;
    int bestScore = 0;

    // 1. JSON search response items
    Matcher jm = JSON_ITEM_RE.matcher(body);
    while (jm.find()) {
      String lbl = jm.group(1).trim();
      String href = resolveUrl(base, jm.group(2).replace("\\/", "/"));
      int sc = scoreCandidate(lbl, href, target, shortTarget, targetWords, year);
      if (sc > bestScore) { bestScore = sc; bestUrl = href; bestLabel = lbl; }
    }

    // 2. HTML <a> links
    Matcher lm = LINK_RE.matcher(body);
    int seen = 0;
    while (lm.find() && seen++ < 600) {
      String attrs = lm.group(1);
      String rawHref = lm.group(2);
      String inner = TAG_STRIP_RE.matcher(lm.group(3)).replaceAll(" ").replaceAll("\\s+", " ").trim();
      Matcher tm = TITLE_ATTR_RE.matcher(attrs);
      String titleAttr = tm.find() ? tm.group(1).trim() : "";
      String lbl = titleAttr.length() > inner.length() ? titleAttr : inner;
      if (lbl.isBlank()) continue;
      String href = resolveUrl(base, rawHref);
      if (href == null || !href.startsWith("http")) continue;
      int sc = scoreCandidate(lbl, href, target, shortTarget, targetWords, year);
      if (sc > bestScore) { bestScore = sc; bestUrl = href; bestLabel = lbl; }
    }
    return bestScore >= 50 && bestUrl != null ? new String[]{bestUrl, bestLabel} : null;
  }

  private static int scoreCandidate(String label, String href, String target, String shortTarget,
                                    String[] targetWords, String year) {
    String nl = norm(label);
    String nh = norm(href);
    if (nl.isEmpty() || nl.equals("ara") || nl.equals("search") || nl.equals("home") || nl.equals("anasayfa")) return 0;
    if (href.contains("/category/") || href.contains("/tag/") || href.contains("/genre/") || href.contains("/tur/")) return 0;
    int score = 0;
    if (nl.equals(target) || (!shortTarget.isEmpty() && nl.equals(shortTarget))) score += 100;
    else if (nl.contains(target) || (shortTarget.length() >= 4 && nl.contains(shortTarget))) score += 75;
    else {
      int hits = 0, meaningful = 0;
      for (String w : targetWords) {
        if (w.length() >= 3 && !w.equals("the") && !w.equals("and")) {
          meaningful++;
          if (nl.contains(w) || nh.contains(w)) hits++;
        }
      }
      if (meaningful > 0 && hits == meaningful) score += 65;
      else if (meaningful >= 2 && hits * 2 >= meaningful) score += 45;
    }
    if (score > 0 && year != null && year.length() >= 4 && (nl.contains(year.substring(0, 4)) || nh.contains(year.substring(0, 4)))) {
      score += 20;
    }
    return score;
  }

  static String findEpisodeLink(String html, String base, int season, int episode) {
    String s2 = String.format(Locale.ROOT, "%02d", season);
    String e2 = String.format(Locale.ROOT, "%02d", episode);
    Pattern epPattern = Pattern.compile("(?i)(?:"
        + "s0?" + season + "[\\s._-]*e0?" + episode + "\\b"
        + "|" + season + "x0?" + episode + "\\b"
        + "|" + season + "[\\s._-]*sezon[\\s._-]*" + episode + "[\\s._-]*bolum"
        + "|sezon[\\s._-]*" + season + "[\\s._-]*bolum[\\s._-]*" + episode
        + "|season[\\s._-]*" + season + "[\\s._-]*episode[\\s._-]*" + episode
        + "|s" + s2 + "e" + e2 + ")");

    Matcher lm = LINK_RE.matcher(html);
    int seen = 0;
    while (lm.find() && seen++ < 800) {
      String href = resolveUrl(base, lm.group(2));
      if (href == null) continue;
      String text = TAG_STRIP_RE.matcher(lm.group(3)).replaceAll(" ").trim();
      if (epPattern.matcher(norm(href)).find() || epPattern.matcher(norm(text)).find()) {
        return href;
      }
    }
    return null;
  }

  static List<String> extractEmbedUrls(String html, String base) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    for (Pattern p : List.of(IFRAME_RE, DATA_EMBED_RE)) {
      Matcher m = p.matcher(html);
      while (m.find()) {
        String u = resolveUrl(base, m.group(1).trim());
        if (u == null || !u.startsWith("http")) continue;
        String host = hostOf(u);
        if (host.isEmpty() || isIgnoredHost(host)) continue;
        String l = u.toLowerCase(Locale.ROOT);
        if (l.contains("disqus") || l.contains("comment") || l.contains("chat") || l.contains("ads") || l.contains("banner")) continue;
        out.add(u);
        if (out.size() >= 12) return new ArrayList<>(out);
      }
    }
    return new ArrayList<>(out);
  }

  private record FetchRes(String body, boolean botGated) {}

  private static FetchRes fetchText(String url, String referer) {
    try {
      HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
          .timeout(Duration.ofSeconds(8))
          .header("User-Agent", VideoExtractors.BROWSER_UA)
          .header("Accept", "text/html,application/json,application/xhtml+xml,*/*;q=0.8")
          .GET();
      if (referer != null && !referer.isBlank()) b.header("Referer", referer);
      HttpResponse<InputStream> resp = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
      try (InputStream in = resp.body()) {
        int sc = resp.statusCode();
        String body = new String(readCapped(in, MAX_HTML_BYTES), StandardCharsets.UTF_8);
        String bl = body.toLowerCase(Locale.ROOT);
        if ((sc == 403 || sc == 503) && (bl.contains("cf-turnstile") || bl.contains("challenge-platform")
            || bl.contains("just a moment") || bl.contains("verify you are human"))) {
          return new FetchRes(null, true);
        }
        if (sc / 100 != 2) return new FetchRes(null, false);
        return new FetchRes(body, false);
      }
    } catch (Exception ex) {
      // A reset handshake is usually ISP hostname (SNI) filtering: retry with a split ClientHello.
      if (!SniBypass.enabled() || !(ex instanceof IOException io) || !SniBypass.isRetryable(io)) return new FetchRes(null, false);
      try {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("User-Agent", VideoExtractors.BROWSER_UA);
        h.put("Accept", "text/html,application/json,application/xhtml+xml,*/*;q=0.8");
        if (referer != null && !referer.isBlank()) h.put("Referer", referer);
        SniBypass.Response r = SniBypass.fetch(url, h, null, MAX_HTML_BYTES, 10_000);
        String bl = r.body().toLowerCase(Locale.ROOT);
        if ((r.status() == 403 || r.status() == 503) && (bl.contains("cf-turnstile") || bl.contains("challenge-platform")
            || bl.contains("just a moment") || bl.contains("verify you are human"))) {
          return new FetchRes(null, true);
        }
        return r.status() / 100 == 2 ? new FetchRes(r.body(), false) : new FetchRes(null, false);
      } catch (Exception ignored) {
        return new FetchRes(null, false);
      }
    }
  }

  private static byte[] readCapped(InputStream in, int maxBytes) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    byte[] chunk = new byte[8192];
    int total = 0, n;
    while ((n = in.read(chunk)) >= 0) {
      if (total + n > maxBytes) {
        buf.write(chunk, 0, maxBytes - total);
        break;
      }
      buf.write(chunk, 0, n);
      total += n;
    }
    return buf.toByteArray();
  }

  private static List<String> buildSearchQueries(String title) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    String trimmed = title == null ? "" : title.trim();
    if (!trimmed.isEmpty()) out.add(trimmed);
    int colon = trimmed.indexOf(':');
    if (colon > 2) {
      String before = trimmed.substring(0, colon).trim();
      if (before.toLowerCase(Locale.ROOT).startsWith("the ")) before = before.substring(4).trim();
      if (before.length() >= 3) out.add(before);
    }
    return new ArrayList<>(out);
  }

  private static boolean isEmbedHoster(String host) {
    String h = host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
    if (EMBED_HOSTERS.contains(h)) return true;
    for (String eh : EMBED_HOSTERS) if (h.endsWith("." + eh)) return true;
    return false;
  }

  private static boolean isIgnoredHost(String host) {
    String h = host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
    if (IGNORED_HOSTS.contains(h)) return true;
    for (String ig : IGNORED_HOSTS) if (h.endsWith("." + ig)) return true;
    return false;
  }

  private static String resolveUrl(String base, String rel) {
    if (rel == null || rel.isBlank()) return null;
    String r = rel.trim();
    if (r.startsWith("javascript:") || r.startsWith("mailto:") || r.startsWith("data:")) return null;
    if (r.startsWith("//")) return "https:" + r;
    if (r.startsWith("http://") || r.startsWith("https://")) return r;
    try {
      return URI.create(base + "/").resolve(r).toString();
    } catch (Exception ex) {
      return null;
    }
  }

  private static String originOf(String url) {
    try {
      URI u = URI.create(url);
      return u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
    } catch (Exception ex) {
      return "https://example.com";
    }
  }

  private static String hostOf(String url) {
    try {
      String h = URI.create(url).getHost();
      return h == null ? "" : h.replaceFirst("^www\\.", "");
    } catch (Exception ex) {
      return "";
    }
  }

  private static String capitalizeHost(String host) {
    if (host == null || host.isBlank()) return "Embed";
    String base = host.contains(".") ? host.substring(0, host.indexOf('.')) : host;
    return base.isEmpty() ? host : Character.toUpperCase(base.charAt(0)) + base.substring(1);
  }

  private static String norm(String s) {
    if (s == null || s.isEmpty()) return "";
    String t = s.toLowerCase(Locale.ROOT)
        .replace('ı', 'i').replace('İ', 'i').replace('ğ', 'g').replace('ü', 'u')
        .replace('ş', 's').replace('ö', 'o').replace('ç', 'c');
    return t.replaceAll("[^a-z0-9]+", " ").trim();
  }
}
