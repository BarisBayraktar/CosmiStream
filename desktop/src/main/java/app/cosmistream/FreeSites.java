package app.cosmistream;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Built-in scrapers for the two free "Open Web" sources that get their own browse pages:
 * <ul>
 *   <li><b>IHavenoTV</b> (ihavenotv.com): documentaries. Each title page embeds one player: Abyss / Hydrax
 *   (most of the catalog, decoded here and played through a local range proxy), YouTube (played by the
 *   YouTube page), Streamtape (through {@link VideoExtractors}) or Google Drive (through yt-dlp in mpv).</li>
 *   <li><b>SuperCartoons</b> (supercartoons.net): classic cartoons, each a plain MP4 named in {@code og:video}.</li>
 * </ul>
 * Everything here is network I/O: call it off the EDT.
 */
final class FreeSites {
  private FreeSites() {}

  static final String DOCS_BASE = "https://ihavenotv.com";
  static final String CARTOONS_BASE = "https://www.supercartoons.net";
  static final String UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
  private static final int MAX_PAGE_BYTES = 4 * 1024 * 1024;

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NORMAL)
      .connectTimeout(Duration.ofSeconds(12))
      .build();

  /** One card: a playable title ({@code folder == false}) or a series / collection to open. */
  record Item(String url, String title, String subtitle, String thumb, String duration, String synopsis,
              String seriesUrl, String seriesName, boolean folder) {}

  /** One screen of results; {@code nextUrl} is the following page or null. */
  record Page(List<Item> items, String nextUrl) {}

  /** A browse chip (category, series, character). */
  record Section(String label, String url, String thumb, String note) {}

  /** What a title resolves to. Exactly one of {@code youTubeId} / {@code source} is set. */
  record Playable(String title, String youTubeId, PlayerOverlay.Source source, String via) {}

  // =========================================================================================================
  // IHavenoTV (documentaries)
  // =========================================================================================================

  private static final Pattern DOC_CARD = Pattern.compile("(?s)<article class=\"card\"([^>]*)>(.*?)</article>");
  private static final Pattern ATTR = Pattern.compile("([a-z-]+)=\"([^\"]*)\"");
  private static final Pattern DOC_SYNOPSIS = Pattern.compile("(?s)<p class=\"synopsis\">(.*?)</p>");
  private static final Pattern DOC_SERIES = Pattern.compile("<a href=\"(/series/[^\"]+)\">([^<]*)</a>");
  private static final Pattern DOC_EPCODE = Pattern.compile("<strong>(S\\d+E\\d+)</strong>");
  private static final Pattern DOC_CATEGORY = Pattern.compile("<a class=\"category\" href=\"[^\"]*\">([^<]*)</a>");
  private static final Pattern DOC_YEAR = Pattern.compile("</a>\\s*<span>(\\d{4})</span>");
  private static final Pattern NEXT_LINK = Pattern.compile("<a[^>]*rel=\"next\"[^>]*>|<link[^>]*rel=\"next\"[^>]*>");
  private static final Pattern HREF = Pattern.compile("href=\"([^\"]+)\"");
  private static final Pattern IFRAME = Pattern.compile("(?is)<iframe[^>]*\\ssrc=\"([^\"]+)\"");
  private static final Pattern OG = Pattern.compile("<meta[^>]*property=\"og:([a-z:]+)\"[^>]*content=\"([^\"]*)\"");
  private static final Pattern DOC_TOPIC = Pattern.compile("href=\"/category/([a-z0-9-]+)\"");

  /** Fixed tabs, then the topics the site lists (fallback: the ones it had when this was written). */
  static List<Section> documentaryTopics() {
    List<Section> out = new ArrayList<>();
    out.add(new Section("Latest", DOCS_BASE + "/latest", null, null));
    out.add(new Section("Recommended", DOCS_BASE + "/recommended", null, null));
    List<String> slugs = new ArrayList<>();
    try {
      Matcher m = DOC_TOPIC.matcher(get(DOCS_BASE + "/topics", DOCS_BASE + "/"));
      while (m.find()) if (!slugs.contains(m.group(1))) slugs.add(m.group(1));
    } catch (IOException ignored) {
    }
    if (slugs.isEmpty()) {
      slugs.addAll(List.of("astronomy", "brain", "creativity", "design", "economics", "environment", "health", "history",
          "lifehack", "math", "music", "nature", "people", "physics", "science", "technology", "travel"));
    }
    java.util.Collections.sort(slugs);
    for (String s : slugs) out.add(new Section(titleCase(s), DOCS_BASE + "/category/" + s, null, null));
    return out;
  }

  static Page documentaries(String url) throws IOException {
    String html = get(url, DOCS_BASE + "/");
    List<Item> items = new ArrayList<>();
    // On a series page the cards don't name their series: take it from the page.
    String pageSeriesUrl = null, pageSeriesName = null;
    Matcher su = Pattern.compile("^(https://ihavenotv\\.com/series/[a-z0-9-]+)").matcher(url);
    if (su.find()) {
      pageSeriesUrl = su.group(1);
      pageSeriesName = unescape(og(html).get("title"));
    }
    Matcher m = DOC_CARD.matcher(html);
    while (m.find()) {
      Map<String, String> a = attrs(m.group(1));
      String slug = a.get("data-slug");
      if (slug == null || slug.isBlank()) continue;
      String inner = m.group(2);
      String title = unescape(a.getOrDefault("data-title", slug));
      String thumb = docThumb(a.get("data-thumb"));
      String synopsis = group(DOC_SYNOPSIS, inner);
      Matcher sm = DOC_SERIES.matcher(inner);
      String seriesUrl = pageSeriesUrl, seriesName = pageSeriesName;
      if (sm.find()) {
        seriesUrl = DOCS_BASE + sm.group(1);
        seriesName = unescape(sm.group(2));
      }
      List<String> sub = new ArrayList<>();
      String ep = group(DOC_EPCODE, inner);
      if (seriesName != null) sub.add(ep == null ? seriesName : seriesName + " " + ep);
      String cat = group(DOC_CATEGORY, inner);
      if (cat != null && seriesName == null) sub.add(unescape(cat));
      String year = group(DOC_YEAR, inner);
      if (year != null) sub.add(year);
      items.add(new Item(DOCS_BASE + "/" + slug, title, String.join("  ·  ", sub), thumb, a.get("data-duration"),
          synopsis == null ? null : unescape(stripTags(synopsis)).trim(), seriesUrl, seriesName, false));
    }
    return new Page(items, docNextUrl(url, nextUrl(html, DOCS_BASE)));
  }

  /**
   * IHavenoTV's "next" links repeat (and re-escape) every filter of the page, so they grow on each page; only
   * the page number is taken from them and put on the URL this page was loaded from.
   */
  static String docNextUrl(String current, String next) {
    if (next == null) return null;
    Matcher pm = Pattern.compile("[?&;]page=(\\d+)").matcher(next);
    if (!pm.find()) return null;
    String base = current.replaceAll("([?&])page=\\d+&?", "$1").replaceAll("[?&]$", "");
    return base + (base.contains("?") ? "&" : "?") + "page=" + pm.group(1);
  }

  /**
   * The site's search, with the series it turns up whose name matches the query put first as folders
   * ("nova" → NOVA PBS, NOVA Universe Revealed): each opens to its episodes.
   */
  static Page searchDocumentaries(String query) throws IOException {
    Page p = documentaries(DOCS_BASE + "/search?q=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8));
    String[] words = normalize(query).split(" ");
    Map<String, String> series = new LinkedHashMap<>();
    for (Item it : p.items()) {
      if (it.seriesUrl() == null || it.seriesName() == null || series.containsKey(it.seriesUrl())) continue;
      String name = " " + normalize(it.seriesName()) + " ";
      boolean all = true;
      for (String w : words) if (!w.isEmpty() && !name.contains(" " + w)) { all = false; break; }
      if (all) series.put(it.seriesUrl(), it.seriesName());
      if (series.size() >= 8) break;
    }
    if (series.isEmpty()) return p;
    ExecutorService pool = Executors.newFixedThreadPool(Math.min(6, series.size()), r -> {
      Thread t = new Thread(r, "ihavenotv-series");
      t.setDaemon(true);
      return t;
    });
    try {
      List<Future<Item>> fs = new ArrayList<>();
      for (Map.Entry<String, String> e : series.entrySet()) fs.add(pool.submit(() -> seriesFolder(e.getKey(), e.getValue())));
      List<Item> items = new ArrayList<>();
      for (Future<Item> f : fs) {
        try {
          items.add(f.get(30, java.util.concurrent.TimeUnit.SECONDS));
        } catch (Exception ignored) {
        }
      }
      items.addAll(p.items());
      return new Page(items, p.nextUrl());
    } finally {
      pool.shutdownNow();
    }
  }

  private static final Map<String, Item> SERIES_FOLDERS = new ConcurrentHashMap<>();

  /** A series as a folder card: its artwork, episode count and description from the series page. */
  static Item seriesFolder(String url, String name) {
    Item cached = SERIES_FOLDERS.get(url);
    if (cached != null) return cached;
    String thumb = null, synopsis = null, note = null;
    try {
      String html = get(url, DOCS_BASE + "/");
      Map<String, String> og = og(html);
      thumb = og.get("image");
      synopsis = og.get("description");
      int eps = 0;
      Matcher m = DOC_CARD.matcher(html);
      while (m.find()) eps++;
      if (eps > 0) note = eps + (eps == 1 ? " episode" : " episodes") + (nextUrl(html, DOCS_BASE) != null ? "+" : "");
    } catch (IOException ignored) {
    }
    Item it = new Item(url, name, note, thumb, null, synopsis, url, name, true);
    if (thumb != null) SERIES_FOLDERS.put(url, it);
    return it;
  }

  /** IHavenoTV serves WebP thumbnails; the full-size JPEG behind them ({@code /img/<id>.jpg}) needs no decoder. */
  static String docThumb(String dataThumb) {
    if (dataThumb == null || dataThumb.isBlank()) return null;
    Matcher m = Pattern.compile("/img/thumbs/\\d+/([^/]+?\\.jpg)(?:\\.webp)?$").matcher(dataThumb);
    if (m.find()) return DOCS_BASE + "/img/" + m.group(1);
    return absolute(dataThumb, DOCS_BASE);
  }

  /** Resolves a documentary page to something CosmiStream can play. */
  static Playable resolveDocumentary(String pageUrl) throws IOException {
    String html = get(pageUrl, DOCS_BASE + "/");
    Map<String, String> og = og(html);
    String title = unescape(og.getOrDefault("title", "Documentary"));
    Matcher m = IFRAME.matcher(html);
    if (!m.find()) throw new IOException("IHavenoTV has no player for this title.");
    String embed = unescape(m.group(1)).trim();
    if (embed.startsWith("//")) embed = "https:" + embed;
    String low = embed.toLowerCase(Locale.ROOT);
    Matcher yt = Pattern.compile("youtube(?:-nocookie)?\\.com/embed/([A-Za-z0-9_-]{11})").matcher(embed);
    if (yt.find()) return new Playable(title, yt.group(1), null, "YouTube");
    if (low.contains("abyssplayer.") || low.contains("abyss.to") || low.contains("short.icu") || low.contains("hydrax.")) {
      return new Playable(title, null, Abyss.open(embed, pageUrl, title), "Abyss");
    }
    if (VideoExtractors.canExtract(embed)) {
      VideoExtractors.Extracted ex = VideoExtractors.tryExtract(embed, pageUrl);
      if (ex == null || ex.url() == null || ex.url().isBlank()) throw new IOException("Couldn't read the video from " + host(embed) + ".");
      Map<String, String> props = new LinkedHashMap<>();
      props.put("user-agent", UA);
      for (Map.Entry<String, String> e : ex.headers().entrySet()) props.putIfAbsent(e.getKey(), e.getValue());
      return new Playable(title, null, new PlayerOverlay.Source(ex.url(), props, List.of(), 0, "IHavenoTV"), host(embed));
    }
    if (low.contains("drive.google.com")) {
      Matcher d = Pattern.compile("/file/d/([A-Za-z0-9_-]+)").matcher(embed);
      if (!d.find()) throw new IOException("Unrecognised Google Drive link.");
      if (!YtDlp.available()) throw new IOException("This title is on Google Drive, which needs yt-dlp (Settings → YouTube).");
      // mpv's ytdl hook resolves Drive links through yt-dlp.
      Map<String, String> props = new LinkedHashMap<>();
      props.put("ytdl", "yes");
      String exe = YtDlp.executable();
      if (exe != null) props.put("script-opts", "ytdl_hook-ytdl_path=" + exe);
      return new Playable(title, null,
          new PlayerOverlay.Source("https://drive.google.com/file/d/" + d.group(1) + "/view", props, List.of(), 0, "IHavenoTV"), "Google Drive");
    }
    throw new IOException("This title plays from " + host(embed) + ", which CosmiStream can't play yet.");
  }

  // =========================================================================================================
  // As a source: the site's copy of a catalog title
  // =========================================================================================================

  /**
   * IHavenoTV's copy of a documentary: an episode must have the same episode title and a series whose name (without
   * broadcaster words: "NOVA PBS" is "Nova") is the catalog series' name; a film must have the same title and no
   * series. Empty when the site doesn't have it.
   */
  static List<Item> documentaryOnSite(String seriesTitle, String title) { return documentaryOnSite(seriesTitle, title, 0, 0); }

  /**
   * As above; for an episode ({@code season}/{@code episode} > 0) the series is also searched by name and its
   * episode matched by title or by the site's SxEy code, which catches spelling differences
   * ("Beetle Mania" / "Beetlemania").
   */
  static List<Item> documentaryOnSite(String seriesTitle, String title, int season, int episode) {
    if (title == null || title.isBlank()) return List.of();
    String want = squash(title);
    java.util.LinkedHashMap<String, Item> out = new java.util.LinkedHashMap<>();
    List<String> queries = new ArrayList<>(List.of(title));
    if (seriesTitle != null) queries.add(seriesTitle);
    for (String q : queries) {
      try {
        for (Item it : searchDocumentaries(q).items()) {
          if (it.folder()) continue;
          boolean sameTitle = squash(it.title()).equals(want);
          if (seriesTitle == null) {
            if (sameTitle && it.seriesName() == null) out.putIfAbsent(it.url(), it);
            continue;
          }
          if (it.seriesName() == null || !sameSeries(seriesTitle, it.seriesName())) continue;
          int[] code = episodeCode(it.subtitle());
          boolean sameCode = season > 0 && code != null && code[0] == season && code[1] == episode;
          boolean generic = want.matches("(episode|part|chapter)\\d+");
          if ((sameTitle && (!generic || sameCode || code == null)) || sameCode) out.putIfAbsent(it.url(), it);
        }
      } catch (IOException ignored) {
      }
      if (!out.isEmpty()) break;
    }
    return new ArrayList<>(out.values());
  }

  private static boolean sameSeries(String a, String b) {
    for (String x : nameVariants(a)) for (String y : nameVariants(b)) if (squash(x).equals(squash(y))) return true;
    return false;
  }

  /** Normalized with spaces removed: "Beetle Mania" = "Beetlemania". */
  private static String squash(String s) { return normalize(s).replace(" ", ""); }

  /** SuperCartoons' copy of a cartoon (short, film or episode): the same title. */
  static List<Item> cartoonOnSite(String title) {
    if (title == null || title.isBlank()) return List.of();
    String want = normalize(title);
    List<Item> out = new ArrayList<>();
    try {
      for (Item it : searchCartoons(title).items()) {
        if (!it.folder() && squash(it.title()).equals(squash(title))) out.add(it);
      }
    } catch (IOException ignored) {
    }
    return out;
  }

  // =========================================================================================================
  // IMDb match (so Stremio add-ons such as Torrentio can be asked for the same title)
  // =========================================================================================================

  /**
   * A title's IMDb identity: {@code videoId} is what Stremio stream add-ons take ({@code tt…} for a film,
   * {@code tt…:season:episode} for an episode). {@code label} describes the match for the UI.
   */
  record ImdbMatch(String type, String videoId, String imdbId, String label, String seriesTitle, int season, int episode,
                   String episodeTitle) {
    boolean isEpisode() { return "series".equals(type) && season > 0; }
  }

  private static final Map<String, Optional<ImdbMatch>> IMDB_CACHE = new ConcurrentHashMap<>();
  /** Broadcaster / brand words sites add to a series name ("NOVA PBS" is IMDb's "Nova"). */
  private static final java.util.Set<String> BRAND_WORDS = java.util.Set.of(
      "pbs", "bbc", "bbc2", "bbc4", "itv", "nat", "geo", "national", "geographic", "natgeo", "discovery",
      "smithsonian", "cbc", "nhk", "dw", "arte", "netflix", "documentary", "documentaries", "series", "tv",
      "ted", "ed", "teded", "the");

  /**
   * Looks the title up on Cinemeta. A series episode is matched by its series name (exact, after dropping
   * broadcaster words such as "PBS"), then by episode title in that series' episode list (the site's own S/E
   * numbers often differ from IMDb's, e.g. NOVA), falling back to the site's S/E code. Anything else must match a
   * film's name exactly (and its year when the site gives one). Returns null when nothing matches safely.
   */
  static ImdbMatch matchImdb(Item it) {
    Optional<ImdbMatch> hit = IMDB_CACHE.get(it.url());
    if (hit != null) return hit.orElse(null);
    // Looked up outside the cache's lock, and only an answer from a Cinemeta that replied is kept.
    boolean[] failed = {false};
    ImdbMatch match = findImdb(it, failed);
    if (!failed[0]) IMDB_CACHE.put(it.url(), Optional.ofNullable(match));
    return match;
  }

  private static ImdbMatch findImdb(Item it, boolean[] failed) {
    int[] code = episodeCode(it.subtitle());
    Integer year = yearOf(it.subtitle());
    if (it.seriesName() != null && !it.seriesName().isBlank()) {
      MediaCatalog.MediaCard series = null;
      for (String variant : nameVariants(it.seriesName())) {
        series = exactCard("series", variant, null, failed);
        if (series != null) break;
      }
      if (series != null) {
        String want = normalize(stripSeriesFromTitle(it.title(), it.seriesName()));
        MediaCatalog.EpisodeItem hit = null;
        boolean genericTitle = want.matches("(episode|part|chapter) ?\\d+") || want.isEmpty();
        try {
          Cinemeta.Meta meta = Cinemeta.meta("series", series.id());
          if (!genericTitle) {
            for (MediaCatalog.EpisodeItem e : meta.episodes()) {
              if (normalize(e.title()).equals(want)) { hit = e; break; }
            }
            if (hit == null) {
              // "Part 1" suffixes, subtitles: accept a unique containment either way.
              List<MediaCatalog.EpisodeItem> loose = new ArrayList<>();
              for (MediaCatalog.EpisodeItem e : meta.episodes()) {
                String n = normalize(e.title());
                if (n.length() >= 6 && want.length() >= 6 && (n.contains(want) || want.contains(n))) loose.add(e);
              }
              if (loose.size() == 1) hit = loose.get(0);
            }
          }
          if (hit == null && code != null) {
            for (MediaCatalog.EpisodeItem e : meta.episodes()) {
              if (e.season() == code[0] && e.episode() == code[1]) { hit = e; break; }
            }
          }
        } catch (IOException ignored) {
          failed[0] = true;
        }
        if (hit != null) {
          return new ImdbMatch("series", series.id() + ":" + hit.season() + ":" + hit.episode(), series.id(),
              series.title() + " " + hit.code() + " · " + hit.title(), series.title(), hit.season(), hit.episode(), hit.title());
        }
        if (code != null) {
          return new ImdbMatch("series", series.id() + ":" + code[0] + ":" + code[1], series.id(),
              series.title() + String.format(Locale.ROOT, " S%02dE%02d", code[0], code[1]), series.title(), code[0], code[1], it.title());
        }
        return null; // the series is known but not which episode this is
      }
    }
    for (String variant : nameVariants(it.title())) {
      MediaCatalog.MediaCard film = exactCard("movie", variant, year, failed);
      if (film != null) {
        return new ImdbMatch("movie", film.id(), film.id(), film.title() + (film.year() > 0 ? " (" + film.year() + ")" : ""),
            null, 0, 0, null);
      }
    }
    return null;
  }

  private static MediaCatalog.MediaCard exactCard(String type, String name, Integer year, boolean[] failed) {
    String want = normalize(name);
    if (want.isEmpty()) return null;
    try {
      for (MediaCatalog.MediaCard c : Cinemeta.catalog(type, name)) {
        if (c.id() == null || !c.id().matches("tt\\d+")) continue;
        if (!normalize(c.title()).equals(want)) continue;
        if (year != null && c.year() > 0 && Math.abs(c.year() - year) > 1) continue;
        return c;
      }
    } catch (IOException ignored) {
      failed[0] = true;
    }
    return null;
  }

  /** The name, then without leading / trailing broadcaster words ("NOVA PBS" → "NOVA", "PBS Nature" → "Nature"). */
  static List<String> nameVariants(String name) {
    List<String> out = new ArrayList<>();
    String base = name.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
    out.add(base);
    if (base.contains(":")) out.add(base.substring(0, base.indexOf(':')).trim());
    List<String> words = new ArrayList<>(Arrays.asList(base.replaceAll("[|–—-]", " ").trim().split("\\s+")));
    while (words.size() > 1 && BRAND_WORDS.contains(normalize(words.get(words.size() - 1)))) words.remove(words.size() - 1);
    while (words.size() > 1 && BRAND_WORDS.contains(normalize(words.get(0))) && !"the".equals(normalize(words.get(0)))) words.remove(0);
    String stripped = String.join(" ", words);
    if (!out.contains(stripped)) out.add(stripped);
    out.removeIf(String::isBlank);
    return out;
  }

  /** "Nova: Memory Hackers" → "Memory Hackers" when the series is NOVA. */
  private static String stripSeriesFromTitle(String title, String series) {
    for (String v : nameVariants(series)) {
      String t = title.replaceFirst("(?i)^" + Pattern.quote(v) + "\\s*[:\\-–]\\s*", "");
      if (!t.equals(title)) return t;
    }
    return title;
  }

  private static int[] episodeCode(String subtitle) {
    if (subtitle == null) return null;
    Matcher m = Pattern.compile("S(\\d+)E(\\d+)").matcher(subtitle);
    return m.find() ? new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))} : null;
  }

  private static Integer yearOf(String subtitle) {
    if (subtitle == null) return null;
    Matcher m = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b").matcher(subtitle);
    return m.find() ? Integer.parseInt(m.group(1)) : null;
  }

  // =========================================================================================================
  // SuperCartoons
  // =========================================================================================================

  private static final Pattern SC_CARD = Pattern.compile("(?s)<a class=\"c\" href=\"([^\"]+)\">(.*?)</a>");
  private static final Pattern SC_IMG = Pattern.compile("<img[^>]*\\ssrc=\"([^\"]+)\"");
  private static final Pattern SC_LEN = Pattern.compile("<span class=\"d\">([^<]*)</span>");
  private static final Pattern SC_TITLE = Pattern.compile("(?s)<b>(.*?)(?:<small>(.*?)</small>)?</b>");
  private static final Pattern SC_SERIES = Pattern.compile("(?s)<a class=\"scard\" href=\"([^\"]+)\">(.*?)</a>");
  private static final Pattern SC_CHAR = Pattern.compile("(?s)<a[^>]*href=\"(/character/[a-z0-9-]+/)\"[^>]*>(.*?)</a>");
  private static final Pattern SC_SITEMAP = Pattern.compile("<loc>(https://www\\.supercartoons\\.net/cartoon/([a-z0-9-]+)/)</loc>");
  private static volatile List<String[]> sitemap;

  private static volatile List<Section> seriesCache, charactersCache;

  static List<Section> cartoonSeries() throws IOException {
    if (seriesCache != null) return seriesCache;
    String html = get(CARTOONS_BASE + "/serie/series/", CARTOONS_BASE + "/");
    List<Section> out = new ArrayList<>();
    Matcher m = SC_SERIES.matcher(html);
    while (m.find()) {
      String inner = m.group(2);
      String img = group(SC_IMG, inner);
      List<String> texts = texts(inner);
      String name = texts.isEmpty() ? titleCase(m.group(1)) : texts.get(0);
      String note = texts.size() > 1 ? texts.get(1) : null;
      out.add(new Section(name, absolute(m.group(1), CARTOONS_BASE), absolute(img, CARTOONS_BASE), note));
    }
    if (!out.isEmpty()) seriesCache = List.copyOf(out);
    return out;
  }

  static List<Section> cartoonCharacters() throws IOException {
    if (charactersCache != null) return charactersCache;
    String html = get(CARTOONS_BASE + "/character/", CARTOONS_BASE + "/");
    List<Section> out = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    Matcher m = SC_CHAR.matcher(html);
    while (m.find()) {
      if (!seen.add(m.group(1))) continue;
      List<String> texts = texts(m.group(2));
      String name = texts.isEmpty() ? titleCase(m.group(1)) : texts.get(0);
      out.add(new Section(name, absolute(m.group(1), CARTOONS_BASE), absolute(group(SC_IMG, m.group(2)), CARTOONS_BASE),
          texts.size() > 1 ? texts.get(1) + " cartoons" : null));
    }
    if (!out.isEmpty()) charactersCache = List.copyOf(out);
    return out;
  }

  static Page cartoons(String url) throws IOException {
    String html = get(url, CARTOONS_BASE + "/");
    List<Item> items = new ArrayList<>();
    Matcher m = SC_CARD.matcher(html);
    while (m.find()) {
      String inner = m.group(2);
      Matcher t = SC_TITLE.matcher(inner);
      String title = null, series = null;
      if (t.find()) {
        title = unescape(stripTags(t.group(1))).trim();
        series = t.group(2) == null ? null : unescape(stripTags(t.group(2))).trim();
      }
      String href = absolute(m.group(1), CARTOONS_BASE);
      if (title == null || title.isEmpty()) title = titleCase(href);
      items.add(new Item(href, title, series, absolute(group(SC_IMG, inner), CARTOONS_BASE), group(SC_LEN, inner),
          null, null, series, false));
    }
    return new Page(items, nextUrl(html, CARTOONS_BASE));
  }

  /**
   * The site's own search runs in the browser (Pagefind), so this matches titles from its video sitemap
   * instead, then reads the first matches' pages for artwork.
   */
  static Page searchCartoons(String query) throws IOException {
    List<String[]> all = sitemap;
    if (all == null) {
      String xml = get(CARTOONS_BASE + "/video-sitemap.xml", CARTOONS_BASE + "/");
      List<String[]> list = new ArrayList<>();
      Matcher m = SC_SITEMAP.matcher(xml);
      while (m.find()) list.add(new String[]{m.group(1), m.group(2)});
      if (list.isEmpty()) throw new IOException("SuperCartoons' title list is empty.");
      sitemap = all = list;
    }
    String[] words = normalize(query).split(" ");
    List<String[]> hits = new ArrayList<>();
    for (String[] e : all) {
      String hay = " " + e[1].replace('-', ' ') + " ";
      boolean ok = true;
      for (String w : words) if (!w.isEmpty() && !hay.contains(" " + w)) { ok = false; break; }
      if (ok) hits.add(e);
    }
    hits.sort((x, y) -> {
      boolean sx = x[1].startsWith(String.join("-", words)), sy = y[1].startsWith(String.join("-", words));
      return sx == sy ? x[1].compareTo(y[1]) : sx ? -1 : 1;
    });
    if (hits.size() > 60) hits = hits.subList(0, 60);
    ExecutorService pool = Executors.newFixedThreadPool(8, r -> {
      Thread t = new Thread(r, "supercartoons-search");
      t.setDaemon(true);
      return t;
    });
    try {
      List<Future<Item>> fs = new ArrayList<>();
      for (String[] h : hits) {
        fs.add(pool.submit(() -> {
          String fallback = titleCase(h[1]);
          try {
            Map<String, String> og = og(get(h[0], CARTOONS_BASE + "/"));
            return new Item(h[0], unescape(og.getOrDefault("title", fallback)), null, og.get("image"), null,
                og.get("description") == null ? null : unescape(og.get("description")), null, null, false);
          } catch (IOException e) {
            return new Item(h[0], fallback, null, null, null, null, null, null, false);
          }
        }));
      }
      List<Item> items = new ArrayList<>();
      // Series and characters whose name matches come first, as folders ("popeye" → Popeye the Sailor).
      String q = " " + normalize(query) + " ";
      List<Section> folders = new ArrayList<>();
      try {
        folders.addAll(cartoonSeries());
        folders.addAll(cartoonCharacters());
      } catch (IOException ignored) {
      }
      for (Section s : folders) {
        String name = " " + normalize(s.label()) + " ";
        boolean every = true;
        for (String w : words) if (!w.isEmpty() && !name.contains(" " + w)) { every = false; break; }
        if (every || name.contains(q)) {
          items.add(new Item(s.url(), s.label(), s.note(), s.thumb(), null, null, null, null, true));
        }
      }
      // Characters have no artwork of their own: borrow their page's first cartoon still.
      List<Future<String>> arts = new ArrayList<>();
      for (Item f : items) {
        arts.add(f.thumb() != null ? null : pool.submit(() -> {
          List<Item> first = cartoons(f.url()).items();
          return first.isEmpty() ? null : first.get(0).thumb();
        }));
      }
      // The best-matching folder's first page of cartoons comes right after the folders.
      Future<Page> firstFolder = items.isEmpty() ? null : pool.submit(() -> cartoons(items.get(0).url()));
      for (int i = 0; i < items.size(); i++) {
        Future<String> af = arts.get(i);
        if (af == null) continue;
        try {
          String th = af.get(20, java.util.concurrent.TimeUnit.SECONDS);
          Item f = items.get(i);
          if (th != null) items.set(i, new Item(f.url(), f.title(), f.subtitle(), th, f.duration(), f.synopsis(), f.seriesUrl(), f.seriesName(), true));
        } catch (Exception ignored) {
        }
      }
      java.util.Set<String> seen = new java.util.HashSet<>();
      if (firstFolder != null) {
        try {
          for (Item it : firstFolder.get(20, java.util.concurrent.TimeUnit.SECONDS).items()) if (seen.add(it.url())) items.add(it);
        } catch (Exception ignored) {
        }
      }
      for (Future<Item> f : fs) {
        try {
          Item it = f.get();
          if (seen.add(it.url())) items.add(it);
        } catch (Exception ignored) {
        }
      }
      return new Page(items, null);
    } finally {
      pool.shutdownNow();
    }
  }

  static Playable resolveCartoon(String pageUrl) throws IOException {
    Map<String, String> og = og(get(pageUrl, CARTOONS_BASE + "/"));
    String video = og.get("video");
    if (video == null || video.isBlank()) video = og.get("video:url");
    if (video == null || video.isBlank()) throw new IOException("SuperCartoons has no video for this cartoon.");
    Map<String, String> props = new LinkedHashMap<>();
    props.put("user-agent", UA);
    props.put("referrer", CARTOONS_BASE + "/");
    return new Playable(unescape(og.getOrDefault("title", "Cartoon")), null,
        new PlayerOverlay.Source(absolute(unescape(video), CARTOONS_BASE), props, List.of(), 0, "SuperCartoons"), "SuperCartoons");
  }

  // =========================================================================================================
  // Abyss / Hydrax player
  // =========================================================================================================

  /**
   * Abyss (abyssplayer.com, formerly Hydrax) hides its sources: the embed page carries base64 JSON whose
   * {@code media} field is AES-CTR encrypted (key: MD5 hex of {@code user_id:slug:md5_id}, IV: first 16 key bytes).
   * The video itself is a plain MP4 served in 2 MiB fragments, each requested with an encrypted path token.
   * mpv can't speak that, so {@link #open} starts a loopback HTTP server that answers byte-range requests by
   * fetching the fragments that cover them.
   */
  static final class Abyss {
    private Abyss() {}

    static final long FRAGMENT = 2097152L;
    private static final Pattern DATAS = Pattern.compile("const\\s+datas\\s*=\\s*\"([^\"]+)\"");

    record Video(String base, long md5Id, long resId, long size, String label) {}

    static PlayerOverlay.Source open(String embedUrl, String referer, String title) throws IOException {
      Video v = decode(get(embedUrl, referer));
      String local = Proxy.get().register(v);
      return new PlayerOverlay.Source(local, Map.of(), List.of(), 0, "IHavenoTV · Abyss " + v.label());
    }

    /** Decodes the embed page and picks the best H.264 rendition (≤ 1080p). */
    static Video decode(String html) throws IOException {
      Matcher m = DATAS.matcher(html);
      if (!m.find()) throw new IOException("The Abyss player page has no video data (removed or region-locked).");
      try {
        String json = new String(Base64.getDecoder().decode(m.group(1)), StandardCharsets.ISO_8859_1);
        Map<?, ?> d = (Map<?, ?>) Json.parse(json);
        String media = (String) d.get("media");
        long md5Id = num(d.get("md5_id"));
        String key = md5Hex((num(d.get("user_id")) + ":" + d.get("slug") + ":" + md5Id).getBytes(StandardCharsets.UTF_8));
        byte[] enc = new byte[media.length()];
        for (int i = 0; i < enc.length; i++) enc[i] = (byte) media.charAt(i);
        String plain = new String(ctr(Cipher.DECRYPT_MODE, key, enc), StandardCharsets.UTF_8);
        Map<?, ?> mp4 = (Map<?, ?>) ((Map<?, ?>) Json.parse(plain)).get("mp4");
        if (mp4 == null) throw new IOException("The Abyss player returned no MP4 sources.");
        List<?> domains = (List<?>) mp4.get("domains");
        List<?> sources = (List<?>) mp4.get("sources");
        if (domains == null || domains.isEmpty() || sources == null || sources.isEmpty()) throw new IOException("The Abyss player returned no MP4 sources.");
        Map<?, ?> best = null;
        int bestRank = -1;
        for (Object o : sources) {
          if (!(o instanceof Map<?, ?> s)) continue;
          if (Boolean.FALSE.equals(s.get("status"))) continue;
          String codec = String.valueOf(s.get("codec")).toLowerCase(Locale.ROOT);
          int h = parseInt(String.valueOf(s.get("label")).replaceAll("\\D", ""));
          int rank = (codec.contains("264") ? 10000 : 0) + (h <= 1080 ? h : 0);
          if (rank > bestRank) {
            bestRank = rank;
            best = s;
          }
        }
        if (best == null) throw new IOException("The Abyss player returned no playable source.");
        String dom = String.valueOf(domains.get(0));
        String base = "https://" + best.get("sub") + "." + dom.substring(dom.indexOf('.') + 1);
        return new Video(base, md5Id, num(best.get("res_id")), num(best.get("size")), String.valueOf(best.get("label")));
      } catch (IOException e) {
        throw e;
      } catch (Exception e) {
        throw new IOException("Couldn't decode the Abyss player (" + e.getClass().getSimpleName() + ").", e);
      }
    }

    static String fragmentUrl(Video v, long index) throws IOException {
      try {
        String sz = Long.toString(v.size());
        byte[] digits = new byte[sz.length()];
        for (int i = 0; i < digits.length; i++) digits[i] = (byte) (sz.charAt(i) - '0');
        String path = "/mp4/" + v.md5Id() + "/" + v.resId() + "/" + v.size() + "/" + FRAGMENT + "/" + index;
        byte[] enc = ctr(Cipher.ENCRYPT_MODE, md5Hex(digits), path.getBytes(StandardCharsets.UTF_8));
        String first = Base64.getEncoder().encodeToString(enc).replace("=", "");
        String token = Base64.getEncoder().encodeToString(first.getBytes(StandardCharsets.ISO_8859_1)).replace("=", "");
        return v.base() + "/sora/" + v.size() + "/" + token;
      } catch (Exception e) {
        throw new IOException("Abyss token: " + e.getMessage(), e);
      }
    }

    static byte[] fragment(Video v, long index) throws IOException {
      IOException last = null;
      for (int attempt = 0; attempt < 3; attempt++) {
        try {
          HttpRequest req = HttpRequest.newBuilder(URI.create(fragmentUrl(v, index)))
              .timeout(Duration.ofSeconds(30))
              .header("User-Agent", UA)
              .header("Referer", "https://abysscdn.com/")
              .GET().build();
          HttpResponse<byte[]> r = HttpBodies.bytes(HTTP, req, (int) FRAGMENT + 64 * 1024, Duration.ofSeconds(60));
          long expected = Math.min(FRAGMENT, v.size() - index * FRAGMENT);
          if (r.statusCode() == 200 && r.body().length == expected) return r.body();
          last = new IOException("Abyss fragment " + index + ": HTTP " + r.statusCode() + ", " + r.body().length + " bytes");
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IOException("interrupted");
        } catch (IOException e) {
          last = e;
        }
      }
      throw last;
    }

    private static byte[] ctr(int mode, String hexKey, byte[] data) throws Exception {
      byte[] key = hexKey.getBytes(StandardCharsets.UTF_8);
      Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
      c.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(Arrays.copyOf(key, 16)));
      return c.doFinal(data);
    }

    private static String md5Hex(byte[] b) throws Exception {
      StringBuilder s = new StringBuilder();
      for (byte x : MessageDigest.getInstance("MD5").digest(b)) s.append(String.format("%02x", x));
      return s.toString();
    }

    private static long num(Object o) {
      if (o instanceof Number n) return n.longValue();
      try {
        return Long.parseLong(String.valueOf(o).trim());
      } catch (NumberFormatException e) {
        return 0;
      }
    }
  }

  /** A remote file the proxy serves in fixed-size pieces. */
  interface Chunked {
    long size();
    long chunkSize();
    /** A cache key for piece {@code index}. */
    String key(long index);
    byte[] fetch(long index) throws IOException;
  }

  /**
   * A plain HTTP(S) file whose server only answers bounded ranges (Bilibili's CDN refuses the open-ended
   * {@code bytes=0-} players send, with 403): fetched in 2 MiB {@code Range: bytes=a-b} pieces with its headers.
   */
  static final class RemoteFile implements Chunked {
    static final long PIECE = 2097152L;
    private final String url;
    private final Map<String, String> headers;
    private final long size;

    private RemoteFile(String url, Map<String, String> headers, long size) {
      this.url = url;
      this.headers = headers;
      this.size = size;
    }

    /** Learns the size with a one-byte range request. */
    static RemoteFile open(String url, Map<String, String> headers) throws IOException {
      HttpResponse<byte[]> r = send(url, headers, 0, 0);
      String cr = r.headers().firstValue("Content-Range").orElse("");
      Matcher m = Pattern.compile("/(\\d+)\\s*$").matcher(cr);
      if (r.statusCode() != 206 || !m.find()) throw new IOException(host(url) + " didn't answer a range request (HTTP " + r.statusCode() + ").");
      return new RemoteFile(url, headers, Long.parseLong(m.group(1)));
    }

    @Override public long size() { return size; }
    @Override public long chunkSize() { return PIECE; }
    @Override public String key(long index) { return url + "|" + index; }

    @Override public byte[] fetch(long index) throws IOException {
      long a = index * PIECE, b = Math.min(size, a + PIECE) - 1;
      IOException last = null;
      for (int attempt = 0; attempt < 3; attempt++) {
        HttpResponse<byte[]> r = send(url, headers, a, b);
        if (r.statusCode() == 206 && r.body().length == b - a + 1) return r.body();
        last = new IOException(host(url) + " piece " + index + ": HTTP " + r.statusCode());
      }
      throw last;
    }

    private static HttpResponse<byte[]> send(String url, Map<String, String> headers, long a, long b) throws IOException {
      HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).header("Range", "bytes=" + a + "-" + b);
      for (Map.Entry<String, String> h : headers.entrySet()) {
        String k = h.getKey();
        if (k.equalsIgnoreCase("Range") || k.equalsIgnoreCase("Host") || k.equalsIgnoreCase("Connection")
            || k.equalsIgnoreCase("Content-Length")) continue;
        try {
          rb.header(k, h.getValue());
        } catch (IllegalArgumentException ignored) {
          // a restricted header the JDK client sets itself
        }
      }
      try {
        // Capped at what was asked for: a server that ignores Range would put the whole video in memory.
        return HttpBodies.bytes(HTTP, rb.GET().build(), (int) Math.max(b - a + 1, 64 * 1024), Duration.ofSeconds(60));
      } catch (HttpBodies.TooLarge e) {
        throw new IOException(host(url) + " didn't answer a range request (HTTP 200).");
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException("interrupted");
      }
    }
  }

  /** Loopback-only HTTP server: {@code GET /abyss/<id>.mp4} with Range support, backed by {@link Chunked} pieces. */
  static final class Proxy {
    private static volatile Proxy instance;
    private final ServerSocket server;
    private final Map<String, Chunked> videos = new ConcurrentHashMap<>();
    /** Small LRU of fetched fragments (mpv re-reads around seeks and the moov atom). */
    private final Map<String, byte[]> cache = java.util.Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
      @Override protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) { return size() > 12; }
    });
    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
      Thread t = new Thread(r, "abyss-proxy");
      t.setDaemon(true);
      return t;
    });

    private Proxy() throws IOException {
      server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
      Thread t = new Thread(this::acceptLoop, "abyss-proxy-accept");
      t.setDaemon(true);
      t.start();
    }

    static Proxy get() throws IOException {
      Proxy p = instance;
      if (p == null) {
        synchronized (Proxy.class) {
          if (instance == null) instance = new Proxy();
          p = instance;
        }
      }
      return p;
    }

    String register(Abyss.Video v) {
      return register(new Chunked() {
        @Override public long size() { return v.size(); }
        @Override public long chunkSize() { return Abyss.FRAGMENT; }
        @Override public String key(long index) { return v.base() + "|" + v.md5Id() + "|" + v.resId() + "|" + index; }
        @Override public byte[] fetch(long index) throws IOException { return Abyss.fragment(v, index); }
      });
    }

    String register(Chunked v) {
      String id = Long.toHexString(Double.doubleToLongBits(Math.random())) + Long.toHexString(System.nanoTime());
      if (videos.size() > 32) videos.clear();
      videos.put(id, v);
      return "http://127.0.0.1:" + server.getLocalPort() + "/abyss/" + id + ".mp4";
    }

    private void acceptLoop() {
      while (!server.isClosed()) {
        try {
          Socket s = server.accept();
          workers.execute(() -> handle(s));
        } catch (IOException ignored) {
        }
      }
    }

    private void handle(Socket s) {
      try (s) {
        s.setSoTimeout(60_000);
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
        String line = in.readLine();
        if (line == null) return;
        String[] req = line.split(" ");
        String range = null;
        for (String h; (h = in.readLine()) != null && !h.isEmpty(); ) {
          if (h.regionMatches(true, 0, "Range:", 0, 6)) range = h.substring(6).trim();
        }
        OutputStream out = s.getOutputStream();
        Matcher m = Pattern.compile("^/abyss/([0-9a-f]+)\\.mp4$").matcher(req.length > 1 ? req[1] : "");
        Chunked v = m.matches() ? videos.get(m.group(1)) : null;
        if (v == null) {
          out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
          return;
        }
        long size = v.size(), start = 0, end = size - 1;
        boolean partial = false;
        if (range != null) {
          Matcher r = Pattern.compile("bytes=(\\d*)-(\\d*)").matcher(range);
          if (r.find()) {
            if (!r.group(1).isEmpty()) {
              start = Long.parseLong(r.group(1));
              if (!r.group(2).isEmpty()) end = Math.min(size - 1, Long.parseLong(r.group(2)));
            } else if (!r.group(2).isEmpty()) {
              start = Math.max(0, size - Long.parseLong(r.group(2)));
            }
            partial = true;
          }
        }
        if (start >= size || start > end) {
          out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + size + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
              .getBytes(StandardCharsets.ISO_8859_1));
          return;
        }
        String head = (partial ? "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + start + "-" + end + "/" + size + "\r\n" : "HTTP/1.1 200 OK\r\n")
            + "Content-Type: video/mp4\r\nAccept-Ranges: bytes\r\nContent-Length: " + (end - start + 1) + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        if ("HEAD".equals(req[0])) return;
        long pos = start;
        long piece = v.chunkSize();
        long idx = pos / piece;
        Future<byte[]> ahead = null;
        while (pos <= end) {
          byte[] frag = ahead != null ? ahead.get() : fragment(v, idx);
          long nextIdx = idx + 1;
          ahead = nextIdx * piece <= end ? workers.submit(() -> fragment(v, nextIdx)) : null;
          int off = (int) (pos - idx * piece);
          int len = (int) Math.min(frag.length - off, end - pos + 1);
          out.write(frag, off, len);
          pos += len;
          idx = nextIdx;
        }
        out.flush();
      } catch (Exception ignored) {
        // mpv closes connections when it seeks; nothing to report.
      }
    }

    private byte[] fragment(Chunked v, long idx) throws IOException {
      String key = v.key(idx);
      byte[] b = cache.get(key);
      if (b != null) return b;
      b = v.fetch(idx);
      cache.put(key, b);
      return b;
    }
  }

  // =========================================================================================================
  // helpers
  // =========================================================================================================

  static String get(String url, String referer) throws IOException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(25))
        .header("User-Agent", UA)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .header("Accept-Language", "en-US,en;q=0.8");
    if (referer != null) b.header("Referer", referer);
    try {
      HttpResponse<byte[]> r = HttpBodies.bytes(HTTP, b.GET().build(), 4 * MAX_PAGE_BYTES, Duration.ofSeconds(45));
      if (r.statusCode() == 404) throw new IOException("Not found (" + host(url) + ").");
      if (r.statusCode() >= 400) throw new IOException(host(url) + " answered HTTP " + r.statusCode() + ".");
      byte[] body = r.body();
      if (body.length > MAX_PAGE_BYTES) body = Arrays.copyOf(body, MAX_PAGE_BYTES);
      return new String(body, StandardCharsets.UTF_8);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted");
    }
  }

  private static Map<String, String> attrs(String s) {
    Map<String, String> out = new LinkedHashMap<>();
    Matcher m = ATTR.matcher(s);
    while (m.find()) out.put(m.group(1), m.group(2));
    return out;
  }

  static Map<String, String> og(String html) {
    Map<String, String> out = new LinkedHashMap<>();
    Matcher m = OG.matcher(html);
    while (m.find()) out.putIfAbsent(m.group(1), unescape(m.group(2)));
    return out;
  }

  private static String nextUrl(String html, String base) {
    Matcher m = NEXT_LINK.matcher(html);
    while (m.find()) {
      String href = group(HREF, m.group());
      if (href != null) return absolute(unescape(href), base);
    }
    return null;
  }

  private static String group(Pattern p, String s) {
    Matcher m = p.matcher(s);
    return m.find() ? m.group(1) : null;
  }

  /** Visible text runs of an HTML fragment, in order. */
  private static List<String> texts(String html) {
    List<String> out = new ArrayList<>();
    for (String part : html.split("<[^>]+>")) {
      String t = unescape(part).trim();
      if (!t.isEmpty()) out.add(t);
    }
    return out;
  }

  static String absolute(String href, String base) {
    if (href == null || href.isBlank()) return null;
    if (href.startsWith("//")) return "https:" + href;
    if (href.startsWith("http://") || href.startsWith("https://")) return href;
    return base + (href.startsWith("/") ? "" : "/") + href;
  }

  static String stripTags(String s) { return s == null ? null : s.replaceAll("<[^>]+>", ""); }

  static String unescape(String s) {
    if (s == null || s.indexOf('&') < 0) return s;
    Matcher m = Pattern.compile("&(#x[0-9a-fA-F]+|#\\d+|amp|lt|gt|quot|apos|#39|nbsp);").matcher(s);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String e = m.group(1);
      String r = switch (e) {
        case "amp" -> "&";
        case "lt" -> "<";
        case "gt" -> ">";
        case "quot" -> "\"";
        case "apos", "#39" -> "'";
        case "nbsp" -> " ";
        default -> {
          try {
            int cp = e.startsWith("#x") ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
            yield new String(Character.toChars(cp));
          } catch (RuntimeException ex) {
            yield m.group();
          }
        }
      };
      m.appendReplacement(sb, Matcher.quoteReplacement(r));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  private static String normalize(String s) {
    String n = java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return n.replace("'", "").replace("’", "").replace("&", " and ").replaceAll("[^a-z0-9]+", " ").trim();
  }

  /** "/serie/looney-tunes/" → "Looney Tunes". */
  static String titleCase(String slugOrUrl) {
    String s = slugOrUrl.replaceAll("/+$", "");
    s = s.substring(s.lastIndexOf('/') + 1).replace('-', ' ').trim();
    StringBuilder b = new StringBuilder();
    for (String w : s.split(" ")) {
      if (w.isEmpty()) continue;
      if (b.length() > 0) b.append(' ');
      b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
    }
    return b.toString();
  }

  /** True when {@code url} is a page on the site {@code base} names (same scheme and host, nothing glued to it). */
  static boolean isPageOf(String url, String base) {
    try {
      URI u = URI.create(url.trim()), b = URI.create(base);
      if (!b.getScheme().equalsIgnoreCase(u.getScheme()) || u.getHost() == null || u.getRawUserInfo() != null || u.getPort() != -1) return false;
      return u.getHost().replaceFirst("(?i)^www\\.", "").equalsIgnoreCase(b.getHost().replaceFirst("^www\\.", ""));
    } catch (RuntimeException e) {
      return false;
    }
  }

  static String host(String url) {
    try {
      String h = URI.create(url).getHost();
      return h == null ? url : h.replaceFirst("^www\\.", "");
    } catch (RuntimeException e) {
      return url;
    }
  }

  private static int parseInt(String s) {
    try {
      return Integer.parseInt(s);
    } catch (NumberFormatException e) {
      return 0;
    }
  }
}
