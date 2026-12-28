package app.cosmistream;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Online subtitles from Stremio <b>subtitle add-ons</b> ({@code {base}/subtitles/{type}/{id}.json}): the official
 * OpenSubtitles v3 add-on (built in, no key) plus any installed add-on that provides the {@code subtitles} resource.
 * Local files add the OpenSubtitles movie hash ({@code videoHash} / {@code videoSize} / {@code filename} extra) so
 * release-matched subtitles sort first. All network calls block; run them off the EDT.
 */
final class OnlineSubtitles {
  static final String DEFAULT_ADDON = "https://opensubtitles-v3.strem.io/manifest.json";
  static final String DEFAULT_ADDON_NAME = "OpenSubtitles";
  /** Settings keys. */
  static final String PREF_LANGS = "subs.languages";
  static final String PREF_AUTOLOAD = "subs.autoload";
  static final String PREF_BUILTIN = "subs.opensubtitles";
  private static final int MAX_PER_ADDON = 300;

  private OnlineSubtitles() {}

  /** What to look subtitles up for: a movie ({@code season == null}) or a series episode, by IMDb id. */
  record Query(String type, String imdbId, Integer season, Integer episode, Path localFile, String filename,
               long videoSize) {
    Query(String type, String imdbId, Integer season, Integer episode, Path localFile, String filename) {
      this(type, imdbId, season, episode, localFile, filename, 0);
    }

    String videoId() {
      return "series".equals(type) && season != null && episode != null ? imdbId + ":" + season + ":" + episode : imdbId;
    }
  }

  /** A subtitle add-on to ask (manifest URL ending in /manifest.json). */
  record Source(String name, String manifestUrl) {
    String baseUrl() { return manifestUrl.substring(0, manifestUrl.length() - "/manifest.json".length()); }
  }

  /** One online subtitle; {@code lang} is the add-on's code (normally ISO 639-2), {@code hashMatch} = same release. */
  record Sub(String url, String lang, String title, String addon, boolean hashMatch) {
    String langKey() { return normalize(lang); }
  }

  /** The built-in add-on (unless switched off) plus installed add-ons with the {@code subtitles} resource. */
  static List<Source> sources(Properties prefs, List<StremioAddons.Addon> installed, java.util.function.Predicate<StremioAddons.Addon> enabled) {
    List<Source> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    if (!"false".equalsIgnoreCase(prefs.getProperty(PREF_BUILTIN, "true"))) {
      out.add(new Source(DEFAULT_ADDON_NAME, DEFAULT_ADDON));
      seen.add(DEFAULT_ADDON);
    }
    for (StremioAddons.Addon a : installed) {
      if (!a.resources().contains("subtitles") || !enabled.test(a) || !seen.add(a.manifestUrl())) continue;
      out.add(new Source(a.name(), a.manifestUrl()));
    }
    return out;
  }

  /** Asks every source in parallel (each capped at ~25 s) and merges the answers, hash matches first. */
  static List<Sub> fetchAll(List<Source> sources, Query q) {
    if (q == null || q.imdbId() == null || !q.imdbId().matches("tt\\d+") || sources.isEmpty()) return List.of();
    String extra = extraFor(q);
    List<CompletableFuture<List<Sub>>> futures = new ArrayList<>();
    for (Source s : sources) {
      futures.add(CompletableFuture.supplyAsync(() -> {
        try {
          return fetch(s, q, extra);
        } catch (IOException ex) {
          System.err.println("Subtitles: " + s.name() + " failed (" + ex.getMessage() + ")");
          return List.<Sub>of();
        }
      }, StremioAddons.EXECUTOR));
    }
    Map<String, Sub> byUrl = new LinkedHashMap<>();
    for (CompletableFuture<List<Sub>> f : futures) {
      try {
        for (Sub sub : f.get(35, TimeUnit.SECONDS)) byUrl.putIfAbsent(sub.url(), sub);
      } catch (Exception ex) {
        f.cancel(true);
      }
    }
    List<Sub> all = new ArrayList<>(byUrl.values());
    // Hash matches first, then the subtitles made for the playing release (its name's tags and group).
    String playing = q.filename() != null ? q.filename()
        : q.localFile() != null && q.localFile().getFileName() != null ? q.localFile().getFileName().toString() : null;
    all.sort(Comparator.comparing((Sub s) -> !s.hashMatch())
        .thenComparing(Comparator.comparingDouble((Sub s) -> releaseMatch(playing, s.title())).reversed()));
    return all;
  }

  static List<Sub> fetch(Source s, Query q, String extra) throws IOException {
    String id = URLEncoder.encode(q.videoId(), StandardCharsets.UTF_8).replace("%3A", ":");
    String type = "series".equals(q.type()) ? "series" : "movie";
    String url = s.baseUrl() + "/subtitles/" + type + "/" + id + (extra.isEmpty() ? "" : "/" + extra) + ".json";
    return parse(StremioAddons.fetchText(url), s.name());
  }

  static List<Sub> parse(String body, String addonName) throws IOException {
    Map<String, Object> root;
    try {
      root = Json.obj(Json.parse(body, StremioAddons.MAX_BYTES));
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid subtitles response: " + ex.getMessage());
    }
    List<Object> list = root == null ? null : Json.arr(root.get("subtitles"));
    List<Sub> out = new ArrayList<>();
    if (list == null) return out;
    for (Object o : list) {
      Map<String, Object> m = Json.obj(o);
      String u = Json.str(m, "url");
      String lang = Json.str(m, "lang");
      if (u == null || !(u.startsWith("https://") || u.startsWith("http://")) || lang == null || lang.isBlank()) continue;
      String title = firstNonBlank(Json.str(m, "subtitleFileName"), Json.str(m, "movieReleaseName"), Json.str(m, "releaseGroup"),
          Json.str(m, "title"), "");
      title = title.replaceAll("(?i)\\.(srt|vtt|ass|ssa|sub)$", "");
      boolean hash = "h".equals(Json.str(m, "m"));
      out.add(new Sub(u, lang.trim().toLowerCase(Locale.ROOT), title, addonName, hash));
      if (out.size() >= MAX_PER_ADDON) break;
    }
    return out;
  }

  /** The {@code videoHash=…&videoSize=…&filename=…} extra for a local file (or just the filename), else "". */
  static String extraFor(Query q) {
    List<String> parts = new ArrayList<>();
    if (q.localFile() != null) {
      try {
        long size = Files.size(q.localFile());
        String hash = openSubtitlesHash(q.localFile());
        parts.add("videoHash=" + hash);
        parts.add("videoSize=" + size);
      } catch (IOException ignored) {
        // unreadable: fall back to the plain id lookup
      }
    }
    // A streamed file (a torrent's): its size; the hash would need its first and last 64 KiB downloaded first.
    if (q.localFile() == null && q.videoSize() > 0) parts.add("videoSize=" + q.videoSize());
    String name = q.filename() != null ? q.filename() : q.localFile() != null && q.localFile().getFileName() != null
        ? q.localFile().getFileName().toString() : null;
    if (name != null && !name.isBlank()) {
      parts.add("filename=" + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"));
    }
    return String.join("&", parts);
  }

  /**
   * The OpenSubtitles movie hash: file size plus the 64-bit little-endian word sums of the first and the last
   * 64 KiB (wrapping), as 16 lowercase hex digits.
   */
  static String openSubtitlesHash(Path file) throws IOException {
    final int chunk = 64 * 1024;
    try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
      long size = ch.size();
      long hash = size;
      hash += sumWords(ch, 0, (int) Math.min(chunk, size));
      hash += sumWords(ch, Math.max(0, size - chunk), (int) Math.min(chunk, size));
      return String.format(Locale.ROOT, "%016x", hash);
    }
  }

  private static long sumWords(FileChannel ch, long offset, int length) throws IOException {
    ByteBuffer buf = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
    while (buf.hasRemaining()) {
      int n = ch.read(buf, offset + buf.position());
      if (n < 0) break;
    }
    buf.flip();
    long sum = 0;
    while (buf.remaining() >= 8) sum += buf.getLong();
    return sum;
  }

  /** Same as {@link #openSubtitlesHash(Path)} for a stream of known size (tests). */
  static String openSubtitlesHash(InputStream head, InputStream tail, long size) throws IOException {
    long hash = size;
    for (InputStream in : new InputStream[]{head, tail}) {
      byte[] b = in.readNBytes(64 * 1024);
      ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
      while (bb.remaining() >= 8) hash += bb.getLong();
    }
    return String.format(Locale.ROOT, "%016x", hash);
  }

  // ---- languages ----------------------------------------------------------------------------------------

  /** ISO 639-2/B codes and variants mapped to the ISO 639-2/T codes Java's Locale uses. */
  private static final Map<String, String> ALIASES = Map.ofEntries(
      Map.entry("ger", "deu"), Map.entry("fre", "fra"), Map.entry("chi", "zho"), Map.entry("cze", "ces"),
      Map.entry("dut", "nld"), Map.entry("gre", "ell"), Map.entry("per", "fas"), Map.entry("rum", "ron"),
      Map.entry("slo", "slk"), Map.entry("alb", "sqi"), Map.entry("arm", "hye"), Map.entry("baq", "eus"),
      Map.entry("bur", "mya"), Map.entry("geo", "kat"), Map.entry("ice", "isl"), Map.entry("mac", "mkd"),
      Map.entry("mao", "mri"), Map.entry("may", "msa"), Map.entry("wel", "cym"), Map.entry("tib", "bod"),
      Map.entry("scc", "srp"), Map.entry("scr", "hrv"), Map.entry("pob", "por-br"), Map.entry("pb", "por-br"),
      Map.entry("zht", "zho-tw"), Map.entry("zhe", "zho"), Map.entry("ze", "zho"));

  /** Lowercase ISO 639-2/T code (two-letter codes are widened, "pob" stays a Brazilian-Portuguese variant). */
  static String normalize(String code) {
    if (code == null) return "";
    String c = code.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    if (ALIASES.containsKey(c)) return ALIASES.get(c);
    if (c.length() == 2) {
      try {
        String three = new Locale(c).getISO3Language();
        if (!three.isEmpty()) return three;
      } catch (java.util.MissingResourceException ignored) {
        // unknown two-letter code
      }
    }
    int dash = c.indexOf('-');
    if (dash > 0 && dash <= 3) {
      String base = normalize(c.substring(0, dash));
      return base;
    }
    return c;
  }

  /** "por-br" / "zho-tw" match their base language too. */
  static boolean sameLanguage(String subLang, String preferred) {
    String a = normalize(subLang);
    String b = normalize(preferred);
    if (a.equals(b)) return true;
    return a.startsWith(b + "-") || b.startsWith(a + "-");
  }

  /** Human name for a code ("tur" → "Turkish"; "pob" → "Portuguese (Brazil)"). */
  static String languageName(String code) {
    String n = normalize(code);
    if (n.equals("por-br")) return "Portuguese (Brazil)";
    if (n.equals("zho-tw")) return "Chinese (Traditional)";
    for (Locale l : LanguageNames.isoLocales()) {
      try {
        if (!l.getLanguage().isEmpty() && l.getISO3Language().equals(n)) {
          String name = l.getDisplayLanguage(Locale.ENGLISH);
          if (!name.isBlank()) return name;
        }
      } catch (java.util.MissingResourceException ignored) {
        // locale without an ISO 639-2 code
      }
    }
    return code == null ? "Unknown" : code.toUpperCase(Locale.ROOT);
  }

  /** Preferred languages in order: the saved list, else the system language and then English. */
  static List<String> preferredLanguages(Properties prefs) {
    List<String> out = new ArrayList<>();
    String saved = prefs.getProperty(PREF_LANGS, "").trim();
    if (!saved.isEmpty()) {
      for (String s : saved.split("[,\\s]+")) {
        String n = normalize(s);
        if (!n.isEmpty() && !out.contains(n)) out.add(n);
      }
      if (!out.isEmpty()) return out;
    }
    return defaultLanguages();
  }

  static List<String> defaultLanguages() {
    List<String> out = new ArrayList<>();
    try {
      String sys = Locale.getDefault().getISO3Language();
      if (!sys.isEmpty()) out.add(sys);
    } catch (java.util.MissingResourceException ignored) {
      // no ISO 639-2 code for the system locale
    }
    if (!out.contains("eng")) out.add("eng");
    return out;
  }

  /** Languages offered in Settings: common subtitle languages by English name. */
  static final List<String> COMMON = List.of("eng", "tur", "deu", "fra", "spa", "ita", "por", "por-br", "nld", "pol",
      "rus", "ukr", "ara", "fas", "heb", "ell", "ron", "hun", "ces", "slk", "slv", "hrv", "srp", "bos", "bul", "swe",
      "nor", "dan", "fin", "est", "lav", "lit", "zho", "jpn", "kor", "vie", "tha", "ind", "msa", "hin", "kur", "aze");

  /** Rank of a language in the preference list (lower is better; unlisted languages sort after all of them). */
  static int rank(String lang, List<String> preferred) {
    for (int i = 0; i < preferred.size(); i++) if (sameLanguage(lang, preferred.get(i))) return i;
    return preferred.size();
  }

  /**
   * Groups subtitles by language: preferred languages first (in order), then the rest alphabetically by name.
   */
  static LinkedHashMap<String, List<Sub>> grouped(List<Sub> subs, List<String> preferred) {
    Map<String, List<Sub>> by = new LinkedHashMap<>();
    for (Sub s : subs) by.computeIfAbsent(s.langKey(), k -> new ArrayList<>()).add(s);
    List<String> keys = new ArrayList<>(by.keySet());
    keys.sort(Comparator.comparingInt((String k) -> rank(k, preferred)).thenComparing(OnlineSubtitles::languageName));
    LinkedHashMap<String, List<Sub>> out = new LinkedHashMap<>();
    for (String k : keys) out.put(k, by.get(k));
    return out;
  }

  /** The best subtitle in the first preferred language that has any (hash matches first), or null. */
  static Sub best(List<Sub> subs, List<String> preferred) { return best(subs, preferred, null); }

  /**
   * The subtitle to load: in the first preferred language that has any, a hash match, else the one whose release
   * name is closest to the playing file's ({@code playing}, may be null), else the first.
   */
  static Sub best(List<Sub> subs, List<String> preferred, String playing) {
    for (String p : preferred) {
      for (Sub s : subs) if (s.hashMatch() && sameLanguage(s.lang(), p)) return s;
      Sub top = null;
      double topScore = -1;
      for (Sub s : subs) {
        if (!sameLanguage(s.lang(), p)) continue;
        double sc = releaseMatch(playing, s.title());
        if (sc > topScore) { top = s; topScore = sc; }
      }
      if (top != null) return top;
    }
    return null;
  }

  /** Words of a release name that tell releases apart: source, resolution, codec, edition, group. */
  private static final java.util.Set<String> RELEASE_TAGS = java.util.Set.of("bluray", "bdrip", "brrip", "bdremux",
      "remux", "webdl", "webrip", "web", "hdtv", "dvdrip", "dvd", "hdrip", "amzn", "nf", "dsnp", "hmax", "atvp", "hulu",
      "pcok", "2160p", "1080p", "720p", "480p", "x264", "x265", "h264", "h265", "hevc", "avc", "xvid", "hdr", "dv",
      "extended", "unrated", "directors", "theatrical", "imax", "remastered", "proper", "repack");

  /**
   * How well a subtitle's release name fits the playing file's (0..1): shared release tags, the release group
   * (the last word) counting most. 0 when either is unknown.
   */
  static double releaseMatch(String playing, String subTitle) {
    if (playing == null || subTitle == null || playing.isBlank() || subTitle.isBlank()) return 0;
    List<String> a = releaseWords(playing), b = releaseWords(subTitle);
    if (a.isEmpty() || b.isEmpty()) return 0;
    double score = 0, max = 0;
    for (String w : a) {
      if (!RELEASE_TAGS.contains(w)) continue;
      max += 1;
      if (b.contains(w)) score += 1;
    }
    String groupA = a.get(a.size() - 1), groupB = b.get(b.size() - 1);
    max += 3;
    if (groupA.length() > 1 && groupA.equals(groupB) && !RELEASE_TAGS.contains(groupA)) score += 3;
    return score / max;
  }

  private static List<String> releaseWords(String name) {
    String n = name.toLowerCase(Locale.ROOT).replaceAll("\\.(mkv|mp4|avi|m4v|webm|ts|mov|srt|vtt|ass|ssa|sub)$", "")
        .replace("web-dl", "webdl").replace("web dl", "webdl").replace("h.264", "h264").replace("h.265", "h265");
    List<String> out = new ArrayList<>();
    for (String w : n.split("[^a-z0-9]+")) if (!w.isEmpty()) out.add(w);
    return out;
  }

  /** The video file name at the end of a stream URL ("…/Movie.2019.1080p.WEB-DL.mkv"), or null. */
  static String fileNameOfUrl(String url) {
    if (url == null) return null;
    try {
      String path = java.net.URI.create(url.trim()).getPath();
      if (path == null) return null;
      String last = path.substring(path.lastIndexOf('/') + 1);
      return last.matches("(?i).+\\.(mkv|mp4|avi|m4v|webm|mov)") && last.length() > 8 ? last : null;
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) if (v != null && !v.isBlank()) return v.trim();
    return "";
  }
}
