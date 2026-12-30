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
import dalvik.system.InMemoryDexClassLoader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Proxy;
import java.nio.ByteBuffer;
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
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.functions.Function1;
import kotlinx.coroutines.BuildersKt;
import okhttp3.Dns;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;

/**
 * Runs a CloudStream plugin as the CloudStream app does: its DEX is loaded against the bundled CloudStream
 * library, and the plugin's own {@code search} / {@code load} / {@code loadLinks} (plus the extractors it
 * registers) produce directly playable links. Only ever used inside the isolated {@link CsPluginService}.
 */
final class CsRunner {
  private static final Pattern YEAR_RE = Pattern.compile("\\b(19|20)\\d{2}\\b");
  private static final Pattern DEX_NAME = Pattern.compile("classes([2-9]|[1-9]\\d+)?\\.dex");
  private static final int MAX_DEX_BYTES = 64 * 1024 * 1024;
  private static final Map<String, List<MainAPI>> LOADED = new ConcurrentHashMap<>();
  private static final ExecutorService POOL =
      Executors.newCachedThreadPool(app.cosmistream.android.BgThreads.factory("cloudstream-plugin"));
  private static boolean networkReady;
  private static final ReentrantLock LOADING = new ReentrantLock();
  /** Set when plugin code would not stop: {@link CsPluginService} then ends the process. */
  static volatile boolean stuck;

  private CsRunner() {}

  // ---------- Network ----------

  static synchronized void configureNetwork(CsRemoteSocket.Connector connector) {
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
      // No network of its own here: the app resolves names and connects (CsRelay).
      b.socketFactory(CsRemoteSocket.factory(connector)).proxy(Proxy.NO_PROXY)
          .dns((Dns) host -> Collections.singletonList(CsRemoteSocket.placeholder(host)));
      r.setBaseClient(b.build());
    }
    networkReady = true;
  }

  // ---------- Loading ----------

  private static List<MainAPI> load(Context ctx, String sha, byte[] archive) throws Exception {
    List<MainAPI> have = LOADED.get(sha);
    if (have != null) return have;
    // Interruptible: a cancelled search queued behind a slow plugin must not count as stuck.
    LOADING.lockInterruptibly();
    try {
      return loadLocked(ctx, sha, archive);
    } finally {
      LOADING.unlock();
    }
  }

  private static List<MainAPI> loadLocked(Context ctx, String sha, byte[] archive) throws Exception {
    List<MainAPI> have = LOADED.get(sha);
    if (have != null) return have;
    String manifest = null;
    Map<String, byte[]> dex = new TreeMap<>((a, b) -> a.length() != b.length() ? a.length() - b.length() : a.compareTo(b));
    int total = 0;
    try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(archive))) {
      for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
        if (e.getName().equals("manifest.json")) {
          manifest = new String(CsProtocol.readCapped(z, 2 * 1024 * 1024), StandardCharsets.UTF_8);
        } else if (DEX_NAME.matcher(e.getName()).matches()) {
          byte[] b = CsProtocol.readCapped(z, MAX_DEX_BYTES - total);
          total += b.length;
          dex.put(e.getName(), b);
        }
      }
    }
    if (!dex.containsKey("classes.dex")) throw new IOException("No classes.dex in the plugin");
    String pluginClass = manifest == null ? null : jsonString(manifest, "pluginClassName");
    if (pluginClass == null || pluginClass.isEmpty()) throw new IOException("No pluginClassName in manifest.json");
    Class<?> type;
    try {
      type = classLoader(dex).loadClass(pluginClass);
    } catch (Throwable t) {
      if (CsEngine.refusedByOs(t)) throw new IOException(CsEngine.DCL_MEMORY_BLOCKED, t);
      throw t;
    }
    Object instance = type.getDeclaredConstructor().newInstance();
    if (!(instance instanceof BasePlugin)) throw new IOException(pluginClass + " is not a CloudStream plugin");
    BasePlugin plugin = (BasePlugin) instance;
    // Not a real path (the archive only exists in memory): the tag that ties providers to this plugin.
    String filename = "cs3/" + sha;
    plugin.setFilename(filename);
    plugin.set__filename(filename);
    synchronized (APIHolder.INSTANCE) {
      try {
        if (plugin instanceof Plugin) ((Plugin) plugin).load(ctx);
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
    LOADED.put(sha, apis);
    return apis;
  }

  private static ClassLoader classLoader(Map<String, byte[]> dex) throws IOException {
    ByteBuffer[] buffers = new ByteBuffer[dex.size()];
    int i = 0;
    for (byte[] b : dex.values()) buffers[i++] = ByteBuffer.wrap(b);
    ClassLoader parent = CsRunner.class.getClassLoader();
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
      return new InMemoryDexClassLoader(buffers, parent);
    }
    if (buffers.length > 1) throw new IOException("This plugin needs Android 8.1 or newer");
    return new InMemoryDexClassLoader(buffers[0], parent);
  }

  // ---------- Search / load / links ----------

  /** Blocking: the plugin's links for the request. */
  static List<CsEngine.Link> findLinks(Context ctx, byte[] archive, CsProtocol.Request q) throws Exception {
    List<String> titles = q.titles;
    String year = q.year;
    boolean isSeries = q.isSeries;
    Integer season = q.season, episode = q.episode;
    List<CsEngine.Link> out = Collections.synchronizedList(new ArrayList<>());
    String[] failure = {null};
    CsJob work = new CsJob(() -> {
      try {
        for (MainAPI api : load(ctx, q.sha256, archive)) {
          if (!servesType(api, isSeries)) continue;
          try {
            collect(api, titles, year, isSeries, season, episode, out);
          } catch (Throwable t) {
            if (outOfMemory(t)) throw t;
            if (t instanceof InterruptedException) break; // cancelled: not on to the next provider
            failure[0] = describe(t);
          }
          if (!out.isEmpty()) break;
        }
      } catch (Throwable t) {
        if (outOfMemory(t)) throw new OutOfMemoryError();
        failure[0] = describe(t);
      }
      return null;
    });
    Future<?> job = POOL.submit(work);
    try {
      job.get(120, TimeUnit.SECONDS);
    } catch (TimeoutException te) {
      job.cancel(true);
      if (!work.stopsWithin(5_000)) stuck = true;
      if (out.isEmpty()) throw new IOException(q.name + " took too long to answer");
    } catch (java.util.concurrent.ExecutionException ee) {
      if (outOfMemory(ee)) throw new OutOfMemoryError();
      throw ee;
    } catch (InterruptedException ie) {
      // The Details page was left (or its streams reloaded): the plugin's own search stops too.
      job.cancel(true);
      // Longer: a network read in progress only notices at its own timeout.
      if (!work.stopsWithin(20_000)) stuck = true;
      throw ie;
    }
    if (out.isEmpty() && failure[0] != null) throw new IOException(failure[0]);
    synchronized (out) {
      return new ArrayList<>(out);
    }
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
                              Integer episode, List<CsEngine.Link> out) throws Throwable {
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
      List<CsEngine.Sub> subs = Collections.synchronizedList(new ArrayList<>());
      List<ExtractorLink> links = Collections.synchronizedList(new ArrayList<>());
      Function1<SubtitleFile, Unit> subCb = s -> {
        subs.add(new CsEngine.Sub(s.getLang(), s.getUrl()));
        return Unit.INSTANCE;
      };
      Function1<ExtractorLink, Unit> linkCb = l -> {
        links.add(l);
        return Unit.INSTANCE;
      };
      try {
        suspend(c -> api.loadLinks(d[0], false, subCb, linkCb, c));
      } catch (Throwable t) {
        if (links.isEmpty() || t instanceof InterruptedException) throw t;
      }
      for (ExtractorLink l : new ArrayList<>(links)) {
        if (l.getUrl() == null || l.getUrl().isEmpty() || !seen.add(l.getUrl())) continue;
        Map<String, String> headers = new LinkedHashMap<>();
        if (l.getHeaders() != null) headers.putAll(l.getHeaders());
        String name = l.getName() == null || l.getName().isEmpty() ? l.getSource() : l.getName();
        if (!d[1].isEmpty() && !"None".equalsIgnoreCase(d[1])) name = name + " · " + d[1];
        out.add(new CsEngine.Link(name, l.getSource(), l.getUrl(), l.getReferer(), headers, l.getQuality(),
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

  static boolean outOfMemory(Throwable t) {
    for (int depth = 0; t != null && depth < 16; depth++, t = t.getCause()) {
      if (t instanceof OutOfMemoryError) return true;
    }
    return false;
  }

  private static String describe(Throwable t) {
    Throwable root = t;
    while (root.getCause() != null && root.getCause() != root
        && (root instanceof RuntimeException || root instanceof java.util.concurrent.ExecutionException)) {
      root = root.getCause();
    }
    String m = root.getMessage();
    String lower = m == null ? "" : m.toLowerCase(Locale.ROOT);
    // A plugin that loads more code of its own after starting.
    if (root instanceof SecurityException && (lower.contains("dynamic") || lower.contains("dcl"))) {
      return CsEngine.DCL_MEMORY_BLOCKED;
    }
    if (root instanceof NoClassDefFoundError || root instanceof NoSuchMethodError || root instanceof AbstractMethodError) {
      return "uses a CloudStream app feature CosmiStream does not have (" + m + ")";
    }
    return m == null || m.isEmpty() ? root.getClass().getSimpleName() : m;
  }

  private static String jsonString(String json, String key) {
    Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
    return m.find() ? m.group(1) : null;
  }
}
