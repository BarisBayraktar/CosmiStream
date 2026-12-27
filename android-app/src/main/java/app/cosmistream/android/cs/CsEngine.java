package app.cosmistream.android.cs;

import android.content.Context;
import com.lagradost.cloudstream3.APIHolder;
import com.lagradost.cloudstream3.AnimeLoadResponse;
import com.lagradost.cloudstream3.Episode;
import com.lagradost.cloudstream3.LiveStreamLoadResponse;
import com.lagradost.cloudstream3.LoadResponse;
import com.lagradost.cloudstream3.MainAPI;
import com.lagradost.cloudstream3.MainActivityKt;
import com.lagradost.cloudstream3.MovieLoadResponse;
import com.lagradost.cloudstream3.SearchResponse;
import com.lagradost.cloudstream3.SearchResponseList;
import com.lagradost.cloudstream3.SubtitleFile;
import com.lagradost.cloudstream3.TvSeriesLoadResponse;
import com.lagradost.cloudstream3.TvType;
import com.lagradost.cloudstream3.plugins.BasePlugin;
import com.lagradost.cloudstream3.plugins.Plugin;
import com.lagradost.cloudstream3.utils.ExtractorLink;
import com.lagradost.nicehttp.Requests;
import dalvik.system.DexClassLoader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.functions.Function1;
import kotlinx.coroutines.BuildersKt;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;

/**
 * Runs installed CloudStream {@code .cs3} plugins on Android exactly as the CloudStream app does: the
 * archive's DEX is loaded with {@link DexClassLoader} against the bundled CloudStream library, and the
 * plugin's own {@code search} / {@code load} / {@code loadLinks} (plus the extractors it registers)
 * produce directly playable links for the Details screen.
 */
public final class CsEngine {
  public static final class Sub {
    public final String lang, url;

    Sub(String lang, String url) {
      this.lang = lang;
      this.url = url;
    }
  }

  public static final class Link {
    public final String name, source, url, referer, type, matchedTitle;
    public final Map<String, String> headers;
    public final int quality;
    public final List<Sub> subtitles;

    Link(String name, String source, String url, String referer, Map<String, String> headers, int quality,
         String type, List<Sub> subtitles, String matchedTitle) {
      this.name = name;
      this.source = source;
      this.url = url;
      this.referer = referer;
      this.headers = headers;
      this.quality = quality;
      this.type = type;
      this.subtitles = subtitles;
      this.matchedTitle = matchedTitle;
    }

    public boolean isTorrent() {
      return "TORRENT".equals(type) || "MAGNET".equals(type) || url.regionMatches(true, 0, "magnet:", 0, 7);
    }

    /** "1080p" / "4K" / "" for the plugin's quality value. */
    public String qualityLabel() {
      int q = quality;
      if (q >= 2160) return "4K";
      if (q >= 1440) return "1440p";
      if (q >= 1080) return "1080p";
      if (q >= 720) return "720p";
      if (q >= 480) return "480p";
      if (q >= 360) return "360p";
      return q > 0 ? q + "p" : "";
    }

    /** mpv "Name: value" header lines other than User-Agent / Referer. */
    public List<String> extraHeaderLines() {
      List<String> out = new ArrayList<>();
      for (Map.Entry<String, String> h : headers.entrySet()) {
        String k = h.getKey();
        if (k == null || h.getValue() == null) continue;
        if (k.equalsIgnoreCase("user-agent") || k.equalsIgnoreCase("referer") || k.equalsIgnoreCase("referrer")) continue;
        out.add(k.trim() + ": " + h.getValue().replace("\n", " ").trim());
      }
      return out;
    }

    public String userAgent() {
      for (Map.Entry<String, String> h : headers.entrySet()) {
        if ("user-agent".equalsIgnoreCase(h.getKey())) return h.getValue();
      }
      return null;
    }

    public String effectiveReferer() {
      for (Map.Entry<String, String> h : headers.entrySet()) {
        if ("referer".equalsIgnoreCase(h.getKey()) || "referrer".equalsIgnoreCase(h.getKey())) return h.getValue();
      }
      return referer == null || referer.isEmpty() ? null : referer;
    }
  }

  private static final Pattern YEAR_RE = Pattern.compile("\\b(19|20)\\d{2}\\b");
  private static final Map<String, List<MainAPI>> LOADED = new ConcurrentHashMap<>();
  private static final ExecutorService POOL =
      Executors.newCachedThreadPool(app.cosmistream.android.BgThreads.factory("cloudstream-plugin"));
  private static volatile boolean networkReady;

  private CsEngine() {}

  static void forget(File cs3) {
    LOADED.keySet().removeIf(k -> k.startsWith(cs3.getAbsolutePath() + "@"));
  }

  // ---------- Network ----------

  private static synchronized void configureNetwork() {
    if (networkReady) return;
    Interceptor retry = chain -> {
      IOException last = null;
      for (int attempt = 0; attempt < CsSniBypass.MAX_ATTEMPTS; attempt++) {
        try {
          return chain.proceed(chain.request());
        } catch (IOException e) {
          last = e;
          if (!CsSniBypass.isRetryable(e) || "Canceled".equalsIgnoreCase(e.getMessage())) throw e;
        }
      }
      throw last;
    };
    for (Requests r : new Requests[]{MainActivityKt.getApp(), MainActivityKt.getInsecureApp()}) {
      if (r == null) continue;
      OkHttpClient.Builder b = r.getBaseClient().newBuilder().addInterceptor(retry).addInterceptor(CsGate.GLOBAL);
      if (CsSniBypass.enabled()) b.socketFactory(CsSniBypass.socketFactory());
      r.setBaseClient(b.build());
    }
    networkReady = true;
  }

  // ---------- Loading ----------

  private static List<MainAPI> load(Context ctx, File cs3) throws Exception {
    String key = cs3.getAbsolutePath() + "@" + cs3.lastModified() + ":" + cs3.length();
    List<MainAPI> have = LOADED.get(key);
    if (have != null) return have;
    String manifest = null;
    try (ZipFile z = new ZipFile(cs3)) {
      ZipEntry e = z.getEntry("manifest.json");
      if (e != null) {
        try (InputStream in = z.getInputStream(e)) {
          manifest = new String(readAll(in), StandardCharsets.UTF_8);
        }
      }
      if (z.getEntry("classes.dex") == null) throw new IOException("No classes.dex in " + cs3.getName());
    }
    String pluginClass = manifest == null ? null : jsonString(manifest, "pluginClassName");
    if (pluginClass == null || pluginClass.isEmpty()) throw new IOException("No pluginClassName in manifest.json");
    // Refuse a .cs3 whose bytes differ from what was downloaded at install time.
    CsRepos.verifyIntegrity(ctx, cs3);
    //noinspection ResultOfMethodCallIgnored
    cs3.setReadOnly(); // required for dynamic code on Android 14+
    DexClassLoader cl = new DexClassLoader(cs3.getAbsolutePath(), null, null, CsEngine.class.getClassLoader());
    Object instance = cl.loadClass(pluginClass).getDeclaredConstructor().newInstance();
    if (!(instance instanceof BasePlugin)) throw new IOException(pluginClass + " is not a CloudStream plugin");
    BasePlugin plugin = (BasePlugin) instance;
    String filename = cs3.getAbsolutePath();
    plugin.setFilename(filename);
    plugin.set__filename(filename);
    synchronized (APIHolder.INSTANCE) {
      try {
        if (plugin instanceof Plugin) ((Plugin) plugin).load(ctx.getApplicationContext());
        else plugin.load();
      } catch (Throwable t) {
        throw new IOException(pluginClass + " failed to start: " + describe(t), t);
      }
    }
    List<MainAPI> apis = new ArrayList<>();
    for (MainAPI api : new ArrayList<>(APIHolder.INSTANCE.getAllProviders())) {
      if (filename.equals(api.getSourcePlugin())) {
        apis.add(api);
        CsGate.addProviderHost(api.getMainUrl());
      }
    }
    if (apis.isEmpty()) throw new IOException(pluginClass + " registered no providers");
    LOADED.put(key, apis);
    return apis;
  }

  // ---------- Search / load / links ----------

  /** Blocking: the plugin's links for a movie, or for {@code season}/{@code episode} of a series. */
  public static List<Link> findLinks(Context ctx, CsRepos.Plugin p, List<String> titles, String year, boolean isSeries,
                                     Integer season, Integer episode) throws Exception {
    configureNetwork();
    List<Link> out = Collections.synchronizedList(new ArrayList<>());
    String[] failure = {null};
    Future<?> job = POOL.submit(() -> {
      try {
        for (MainAPI api : load(ctx, new File(p.localPath))) {
          if (!servesType(api, isSeries)) continue;
          try {
            collect(api, titles, year, isSeries, season, episode, out);
          } catch (Throwable t) {
            failure[0] = describe(t);
          }
          if (!out.isEmpty()) break;
        }
      } catch (Throwable t) {
        failure[0] = describe(t);
      }
      return null;
    });
    try {
      job.get(120, TimeUnit.SECONDS);
    } catch (TimeoutException te) {
      job.cancel(true);
      if (out.isEmpty()) throw new IOException(p.name + " took too long to answer");
    } catch (InterruptedException ie) {
      // The Details page was left (or its streams reloaded): the plugin's own search stops too.
      job.cancel(true);
      throw ie;
    }
    if (out.isEmpty() && failure[0] != null) throw new IOException(failure[0]);
    List<Link> sorted = new ArrayList<>(out);
    Collections.sort(sorted, (a, b) -> Integer.compare(b.quality, a.quality));
    return sorted;
  }

  private static boolean servesType(MainAPI api, boolean isSeries) {
    Set<TvType> types = api.getSupportedTypes();
    if (types == null || types.isEmpty()) return true;
    for (TvType t : types) {
      switch (t) {
        case TvSeries: case Anime: case AsianDrama: case Cartoon: case OVA: case Documentary:
          if (isSeries) return true;
          break;
        default:
          break;
      }
      switch (t) {
        case Movie: case AnimeMovie: case Anime: case Cartoon: case Documentary: case AsianDrama: case Torrent: case Others:
          if (!isSeries) return true;
          break;
        default:
          break;
      }
    }
    return false;
  }

  private static void collect(MainAPI api, List<String> titles, String year, boolean isSeries, Integer season,
                              Integer episode, List<Link> out) throws Throwable {
    SearchResponse best = null;
    int bestScore = 0;
    Set<String> tried = new LinkedHashSet<>();
    outer:
    for (String title : titles) {
      for (String q : queriesFor(title)) {
        if (!tried.add(q.toLowerCase(Locale.ROOT))) continue;
        for (SearchResponse r : search(api, q)) {
          int s = 0;
          for (String t : titles) s = Math.max(s, score(r, t, year, isSeries));
          if (s > bestScore) {
            bestScore = s;
            best = r;
          }
        }
        if (bestScore >= 100) break outer;
      }
    }
    if (best == null || bestScore < 55) throw new IOException("no matching title on " + CsRepos.hostOf(api.getMainUrl()));
    SearchResponse match = best;
    LoadResponse lr = suspend(c -> api.load(match.getUrl(), c));
    if (lr == null) throw new IOException("could not open \"" + match.getName() + "\"");
    List<String[]> data = new ArrayList<>();
    if (lr instanceof MovieLoadResponse) {
      data.add(new String[]{((MovieLoadResponse) lr).getDataUrl(), ""});
    } else if (lr instanceof LiveStreamLoadResponse) {
      data.add(new String[]{((LiveStreamLoadResponse) lr).getDataUrl(), ""});
    } else if (lr instanceof TvSeriesLoadResponse) {
      for (Episode e : pickEpisodes(((TvSeriesLoadResponse) lr).getEpisodes(), isSeries, season, episode)) {
        data.add(new String[]{e.getData(), ""});
      }
    } else if (lr instanceof AnimeLoadResponse) {
      for (Map.Entry<?, List<Episode>> en : ((AnimeLoadResponse) lr).getEpisodes().entrySet()) {
        String dub = en.getKey() == null ? "" : en.getKey().toString();
        for (Episode e : pickEpisodes(en.getValue(), isSeries, season, episode)) data.add(new String[]{e.getData(), dub});
      }
    }
    if (data.isEmpty()) {
      throw new IOException(isSeries && season != null
          ? "S" + season + " E" + episode + " not found on " + CsRepos.hostOf(api.getMainUrl())
          : "nothing playable on \"" + match.getName() + "\"");
    }
    String matched = match.getName();
    Set<String> seen = new LinkedHashSet<>();
    for (String[] d : data) {
      List<Sub> subs = Collections.synchronizedList(new ArrayList<>());
      List<ExtractorLink> links = Collections.synchronizedList(new ArrayList<>());
      Function1<SubtitleFile, Unit> subCb = s -> {
        subs.add(new Sub(s.getLang(), s.getUrl()));
        return Unit.INSTANCE;
      };
      Function1<ExtractorLink, Unit> linkCb = l -> {
        links.add(l);
        return Unit.INSTANCE;
      };
      try {
        suspend(c -> api.loadLinks(d[0], false, subCb, linkCb, c));
      } catch (Throwable t) {
        if (links.isEmpty()) throw t;
      }
      for (ExtractorLink l : new ArrayList<>(links)) {
        if (l.getUrl() == null || l.getUrl().isEmpty() || !seen.add(l.getUrl())) continue;
        Map<String, String> headers = new LinkedHashMap<>();
        if (l.getHeaders() != null) headers.putAll(l.getHeaders());
        String name = l.getName() == null || l.getName().isEmpty() ? l.getSource() : l.getName();
        if (!d[1].isEmpty() && !"None".equalsIgnoreCase(d[1])) name = name + " · " + d[1];
        out.add(new Link(name, l.getSource(), l.getUrl(), l.getReferer(), headers, l.getQuality(),
            l.getType() == null ? "VIDEO" : l.getType().name(), new ArrayList<>(subs), matched));
      }
    }
    if (out.isEmpty()) throw new IOException("\"" + matched + "\" has no working mirrors right now");
  }

  private static List<? extends SearchResponse> search(MainAPI api, String q) throws Throwable {
    try {
      SearchResponseList page = suspend(c -> api.search(q, 1, c));
      if (page != null && page.getItems() != null) return page.getItems();
    } catch (kotlin.NotImplementedError ignored) {
      // Older plugins only implement search(query).
    }
    List<? extends SearchResponse> r = suspend(c -> api.search(q, c));
    return r == null ? new ArrayList<>() : r;
  }

  private static List<Episode> pickEpisodes(List<Episode> eps, boolean isSeries, Integer season, Integer episode) {
    List<Episode> out = new ArrayList<>();
    if (eps == null || eps.isEmpty()) return out;
    if (!isSeries || episode == null) {
      out.add(eps.get(0));
      return out;
    }
    for (Episode e : eps) {
      Integer s = e.getSeason(), n = e.getEpisode();
      if (n != null && n.equals(episode) && (s == null ? (season == null || season == 1) : s.equals(season))) out.add(e);
    }
    return out;
  }

  private static List<String> queriesFor(String title) {
    List<String> q = new ArrayList<>();
    if (title == null || title.trim().isEmpty()) return q;
    String t = title.trim();
    q.add(t);
    int colon = t.indexOf(':');
    if (colon > 2) q.add(t.substring(0, colon).trim());
    return q;
  }

  private static int score(SearchResponse r, String title, String year, boolean isSeries) {
    String name = norm(r.getName());
    String target = norm(title);
    if (name.isEmpty() || target.isEmpty()) return 0;
    String bare = YEAR_RE.matcher(name).replaceAll("").replaceAll("\\s+", " ").trim();
    int s;
    if (bare.equals(target) || name.equals(target)) s = 100;
    else if (bare.startsWith(target + " ") || bare.endsWith(" " + target)) s = 80;
    else if (bare.contains(target) && target.length() >= 5) s = 70;
    else {
      int hits = 0, meaningful = 0;
      for (String w : target.split(" ")) {
        if (w.length() < 3) continue;
        meaningful++;
        if ((" " + bare + " ").contains(" " + w + " ")) hits++;
      }
      s = meaningful > 0 && hits == meaningful ? 60 : 0;
    }
    if (s == 0) return 0;
    Integer y = yearOf(r);
    if (y != null && year != null && year.length() >= 4) {
      try {
        s += Math.abs(y - Integer.parseInt(year.substring(0, 4))) <= 1 ? 15 : -30;
      } catch (NumberFormatException ignored) {}
    }
    TvType type = r.getType();
    if (type != null) {
      boolean seriesLike = type == TvType.TvSeries || type == TvType.AsianDrama || type == TvType.OVA;
      boolean movieLike = type == TvType.Movie || type == TvType.AnimeMovie;
      if (isSeries && movieLike || !isSeries && seriesLike) s -= 35;
    }
    return s;
  }

  private static Integer yearOf(SearchResponse r) {
    try {
      Object y = r.getClass().getMethod("getYear").invoke(r);
      if (y instanceof Integer) return (Integer) y;
    } catch (ReflectiveOperationException ignored) {}
    Matcher m = YEAR_RE.matcher(String.valueOf(r.getName()));
    return m.find() ? Integer.parseInt(m.group()) : null;
  }

  static String norm(String s) {
    if (s == null) return "";
    String t = s.toLowerCase(Locale.ROOT)
        .replace('ı', 'i').replace('ğ', 'g').replace('ü', 'u').replace('ş', 's').replace('ö', 'o').replace('ç', 'c');
    t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace("&", " and ");
    return t.replaceAll("[^a-z0-9]+", " ").trim();
  }

  // ---------- Torrents ----------

  private static final Pattern BTIH_RE = Pattern.compile("(?i)xt=urn:btih:([0-9a-f]{40}|[a-z2-7]{32})");

  /**
   * Blocking: {info hash, tracker…} for a magnet or {@code .torrent} link (the file is downloaded to read
   * its info hash), or null.
   */
  public static List<String> torrentInfo(Link l) {
    List<String> out = new ArrayList<>();
    String url = l.url.trim();
    if (url.regionMatches(true, 0, "magnet:", 0, 7)) {
      Matcher m = BTIH_RE.matcher(url);
      if (!m.find()) return null;
      out.add(m.group(1).length() == 32 ? base32ToHex(m.group(1)) : m.group(1).toLowerCase(Locale.ROOT));
      int q = url.indexOf('?');
      for (String part : (q < 0 ? "" : url.substring(q + 1)).split("&")) {
        int eq = part.indexOf('=');
        if (eq > 0 && part.substring(0, eq).equals("tr") && out.size() <= 20) {
          try {
            out.add(java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
          } catch (Exception ignored) {}
        }
      }
      return out;
    }
    try {
      byte[] b = CsRepos.fetch(url, 8 * 1024 * 1024);
      return parseTorrent(b);
    } catch (IOException e) {
      return null;
    }
  }

  static List<String> parseTorrent(byte[] b) {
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
          byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(info);
          StringBuilder hex = new StringBuilder();
          for (byte x : d) hex.append(String.format(Locale.ROOT, "%02x", x));
          hash = hex.toString();
        }
      }
      if (hash == null) return null;
      List<String> out = new ArrayList<>();
      out.add(hash);
      for (String t : trackers) if (out.size() <= 20) out.add(t);
      return out;
    } catch (Exception e) {
      return null;
    }
  }

  private static byte[] bencString(byte[] b, int[] pos) {
    int p = pos[0], colon = p;
    while (b[colon] != ':') colon++;
    int len = Integer.parseInt(new String(b, p, colon - p, StandardCharsets.US_ASCII));
    if (len < 0 || colon + 1 + len > b.length) throw new IllegalArgumentException("bad bencode string");
    pos[0] = colon + 1 + len;
    return java.util.Arrays.copyOfRange(b, colon + 1, colon + 1 + len);
  }

  private static void bencSkip(byte[] b, int[] pos) {
    byte c = b[pos[0]];
    if (c == 'i') {
      while (b[pos[0]] != 'e') pos[0]++;
      pos[0]++;
    } else if (c == 'l' || c == 'd') {
      pos[0]++;
      while (b[pos[0]] != 'e') bencSkip(b, pos);
      pos[0]++;
    } else if (c >= '0' && c <= '9') {
      bencString(b, pos);
    } else {
      throw new IllegalArgumentException("bad bencode");
    }
  }

  private static String base32ToHex(String b32) {
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    StringBuilder hex = new StringBuilder();
    long buffer = 0;
    int bits = 0;
    for (char c : b32.toUpperCase(Locale.ROOT).toCharArray()) {
      buffer = (buffer << 5) | alphabet.indexOf(c);
      bits += 5;
      while (bits >= 4) {
        bits -= 4;
        hex.append(Character.forDigit((int) ((buffer >> bits) & 0xF), 16));
      }
    }
    return hex.toString();
  }

  // ---------- Kotlin interop ----------

  private interface SuspendCall<T> {
    Object call(Continuation<? super T> c) throws Throwable;
  }

  @SuppressWarnings("unchecked")
  private static <T> T suspend(SuspendCall<T> call) throws Throwable {
    return (T) BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, cont) -> {
      try {
        return call.call((Continuation<? super T>) cont);
      } catch (RuntimeException | Error e) {
        throw e;
      } catch (Throwable t) {
        throw new RuntimeException(t);
      }
    });
  }

  private static String describe(Throwable t) {
    Throwable root = t;
    while (root.getCause() != null && root.getCause() != root
        && (root instanceof RuntimeException || root instanceof java.util.concurrent.ExecutionException)) {
      root = root.getCause();
    }
    String m = root.getMessage();
    String lower = m == null ? "" : m.toLowerCase(Locale.ROOT);
    if (root instanceof SecurityException && (lower.contains("writable") || lower.contains("dynamic")
        || lower.contains("dcl") || lower.contains("dex") || lower.contains("permission"))) {
      return "blocked by OS Exploit Protection (on GrapheneOS, enable \"Dynamic code loading via storage\" in App info → Exploit protection)";
    }
    if (root instanceof NoClassDefFoundError || root instanceof NoSuchMethodError || root instanceof AbstractMethodError) {
      return "uses a CloudStream app feature CosmiStream does not have (" + m + ")";
    }
    return m == null || m.isEmpty() ? root.getClass().getSimpleName() : m;
  }

  private static byte[] readAll(InputStream in) throws IOException {
    java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
    byte[] chunk = new byte[8192];
    int n, total = 0;
    while ((n = in.read(chunk)) >= 0) {
      total += n;
      if (total > 2 * 1024 * 1024) throw new IOException("Plugin manifest exceeds 2 MB limit");
      buf.write(chunk, 0, n);
    }
    return buf.toByteArray();
  }

  private static String jsonString(String json, String key) {
    Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
    return m.find() ? m.group(1) : null;
  }
}
