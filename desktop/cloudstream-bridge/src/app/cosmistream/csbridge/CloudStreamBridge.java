package app.cosmistream.csbridge;

import android.content.Context;
import app.cosmistream.CloudStreamEngine;
import app.cosmistream.SniBypass;
import com.googlecode.d2j.dex.Dex2jar;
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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.functions.Function1;
import kotlinx.coroutines.BuildersKt;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Response;

/**
 * Runs real CloudStream {@code .cs3} plugins on the desktop JVM: the plugin's {@code classes.dex} is
 * translated to JVM bytecode with dex2jar (once, cached), loaded against the CloudStream library, and
 * its own {@code search} / {@code load} / {@code loadLinks} (including the extractors it registers)
 * produce the links, exactly as in the CloudStream app.
 */
public final class CloudStreamBridge implements CloudStreamEngine {
  private static final Pattern YEAR_RE = Pattern.compile("\\b(19|20)\\d{2}\\b");

  private record Loaded(List<MainAPI> apis, URLClassLoader loader) {}

  /** Bump when the DEX → JVM translation changes, so cached translations are rebuilt (with SandboxedCloudStreamEngine.CONVERSION). */
  private static final String CONVERSION_FORMAT = "c2";

  private final Map<String, Loaded> loaded = new ConcurrentHashMap<>();
  private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
    Thread t = new Thread(r, "cloudstream-plugin");
    t.setDaemon(true);
    return t;
  });

  public CloudStreamBridge() {
    configureNetwork();
  }

  // ---------- Network ----------

  private static void configureNetwork() {
    Interceptor retry = chain -> {
      IOException last = null;
      for (int attempt = 0; attempt < SniBypass.MAX_ATTEMPTS; attempt++) {
        try {
          return chain.proceed(chain.request());
        } catch (IOException e) {
          last = e;
          if (!SniBypass.isRetryable(e) || "Canceled".equalsIgnoreCase(e.getMessage())) throw e;
        }
      }
      throw last;
    };
    for (Requests r : new Requests[]{MainActivityKt.getApp(), MainActivityKt.getInsecureApp()}) {
      if (r == null) continue;
      OkHttpClient.Builder b = r.getBaseClient().newBuilder().addInterceptor(retry).addInterceptor(CfGate.GLOBAL);
      if (SniBypass.enabled()) b.socketFactory(SniBypass.socketFactory());
      r.setBaseClient(b.build());
    }
  }

  // ---------- Plugin loading ----------

  private record Converted(Path jar, Path stubs, String pluginClass) {}

  /**
   * Translates the plugin's DEX into {@code jvmCacheDir} unless that is already there. Loads none of the plugin's
   * code: the sandboxed worker runs this in a process of its own, the only one allowed to write the folder.
   */
  public static void convert(Path cs3, Path jvmCacheDir, Consumer<String> log) throws Exception {
    translate(cs3, Files.readAllBytes(cs3), jvmCacheDir, log);
  }

  private static Converted translate(Path cs3, byte[] archive, Path jvmCacheDir, Consumer<String> log)
      throws Exception {
    String hash = hash(archive);

    byte[] dex = null;
    String manifest = null;
    try (ZipInputStream zis = new ZipInputStream(new java.io.ByteArrayInputStream(archive))) {
      ZipEntry e;
      int entries = 0;
      while ((e = zis.getNextEntry()) != null && entries++ < 2000) {
        String n = e.getName();
        if (n.equals("classes.dex")) dex = readCapped(zis, 64 * 1024 * 1024);
        else if (n.equals("manifest.json")) manifest = new String(readCapped(zis, 2 * 1024 * 1024), StandardCharsets.UTF_8);
      }
    }
    if (dex == null) throw new IOException("No classes.dex in " + cs3.getFileName());
    String pluginClass = manifest == null ? null : jsonString(manifest, "pluginClassName");
    if (pluginClass == null || pluginClass.isBlank()) throw new IOException("No pluginClassName in manifest.json");

    Files.createDirectories(jvmCacheDir);
    String base = cs3.getFileName().toString().replaceFirst("\\.cs3$", "").replaceAll("[^A-Za-z0-9._-]", "_");
    // CONVERSION_FORMAT is part of the name so translations made by older CosmiStream versions are redone.
    String stem = base + "-" + hash + "-" + CONVERSION_FORMAT;
    Path jar = jvmCacheDir.resolve(stem + ".jar");
    if (!Files.isRegularFile(jar)) {
      log.accept("Converting " + base + " for desktop");
      Path tmp = jvmCacheDir.resolve(stem + ".tmp.jar");
      Files.deleteIfExists(tmp);
      // dontSanitizeNames: keep names exactly as compiled. Kotlin's inline / value classes use names such as
      // kotlin.Result.constructor-impl; dex2jar's default "sanitizing" rewrites them (constructor_impl), and
      // the plugin's calls then miss the real methods in kotlin-stdlib (NoSuchMethodError).
      Dex2jar.from(dex).reUseReg(false).topoLogicalSort().skipDebug(false).optimizeSynchronized()
          .printIR(false).noCode(false).skipExceptions(false).dontSanitizeNames(true).to(tmp);
      Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      // Drop translations of older versions of this plugin.
      try (var old = Files.list(jvmCacheDir)) {
        old.filter(p -> p.getFileName().toString().startsWith(base + "-") && !p.getFileName().toString().startsWith(stem))
            .forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignored) {} });
      }
    }

    // Do-nothing stand-ins for Android classes the plugin mentions (settings dialogs, views …).
    Path stubs = jvmCacheDir.resolve(stem + ".android-stubs.jar");
    if (!Files.isRegularFile(stubs)) {
      int stubCount = AndroidStubs.generate(jar, stubs, CloudStreamBridge.class.getClassLoader());
      if (stubCount > 0) log.accept(base + ": " + stubCount + " Android classes stubbed");
    }
    return new Converted(jar, stubs, pluginClass);
  }

  private static String hash(byte[] archive) throws java.security.NoSuchAlgorithmException {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(archive)).substring(0, 16);
  }

  private Loaded load(Path cs3, Path jvmCacheDir, Consumer<String> log) throws Exception {
    byte[] archive = Files.readAllBytes(cs3);
    String key = cs3.toAbsolutePath() + "@" + hash(archive);
    Loaded have = loaded.get(key);
    if (have != null) return have;

    Converted converted = translate(cs3, archive, jvmCacheDir, log);
    Path jar = converted.jar(), stubs = converted.stubs();
    String pluginClass = converted.pluginClass();
    URLClassLoader cl = new URLClassLoader(new URL[]{jar.toUri().toURL(), stubs.toUri().toURL()},
        CloudStreamBridge.class.getClassLoader());
    Object instance = cl.loadClass(pluginClass).getDeclaredConstructor().newInstance();
    if (!(instance instanceof BasePlugin plugin)) throw new IOException(pluginClass + " is not a CloudStream plugin");
    String filename = cs3.toAbsolutePath().toString();
    plugin.setFilename(filename);
    plugin.set__filename(filename);
    synchronized (APIHolder.INSTANCE) {
      try {
        if (plugin instanceof Plugin p) p.load(new Context());
        else plugin.load();
      } catch (Throwable t) {
        throw new IOException(pluginClass + " failed to start: " + describe(t), t);
      }
    }
    List<MainAPI> apis = new ArrayList<>();
    for (MainAPI api : new ArrayList<>(APIHolder.INSTANCE.getAllProviders())) {
      if (filename.equals(api.getSourcePlugin())) {
        apis.add(api);
        CfGate.addProviderHost(api.getMainUrl());
      }
    }
    if (apis.isEmpty()) throw new IOException(pluginClass + " registered no providers");
    Loaded l = new Loaded(apis, cl);
    loaded.put(key, l);
    return l;
  }

  // ---------- Search / load / links ----------

  @Override
  public List<Link> findLinks(Path cs3, String pluginName, Path jvmCacheDir, List<String> titles, String year,
                              boolean isSeries, Integer season, Integer episode, long timeoutMs,
                              Consumer<String> log) throws Exception {
    Consumer<String> safeLog = log == null ? s -> {} : log;
    List<Pending> out = Collections.synchronizedList(new ArrayList<>());
    AtomicLong lastLinkAt = new AtomicLong();
    String[] failure = {null};
    Future<?> job = pool.submit(() -> {
      try {
        Loaded l = load(cs3, jvmCacheDir, safeLog);
        for (MainAPI api : l.apis()) {
          if (!servesType(api, isSeries)) continue;
          try {
            collect(api, titles, year, isSeries, season, episode, out, lastLinkAt, safeLog);
          } catch (Throwable t) {
            failure[0] = api.getName() + ": " + describe(t);
            safeLog.accept(failure[0]);
          }
          if (!out.isEmpty()) break;
        }
      } catch (Throwable t) {
        failure[0] = describe(t);
        safeLog.accept(failure[0]);
      }
      return null;
    });
    // loadLinks only returns once every mirror the plugin tries has answered, and one dead hoster can hold it
    // until the timeout. Links arrive as they are found, so answer once some came and then none for a while.
    long deadline = System.currentTimeMillis() + timeoutMs;
    while (true) {
      long now = System.currentTimeMillis();
      long last = lastLinkAt.get();
      if (last > 0 && now - last >= LINKS_QUIET_MS) {
        safeLog.accept(pluginName + ": " + out.size() + " link(s); not waiting for slower mirrors");
        job.cancel(true);
        break;
      }
      if (now >= deadline) {
        job.cancel(true);
        if (out.isEmpty()) throw new IOException(pluginName + " took too long to answer");
        break;
      }
      long wait = Math.min(deadline - now, last > 0 ? LINKS_QUIET_MS - (now - last) : 250);
      try {
        job.get(Math.max(1, wait), TimeUnit.MILLISECONDS);
        break;
      } catch (TimeoutException ignored) {
        // check again
      } catch (java.util.concurrent.ExecutionException e) {
        break; // collect reports its own failures
      }
    }
    if (out.isEmpty() && failure[0] != null) throw new IOException(failure[0]);
    List<Link> links = new ArrayList<>();
    synchronized (out) {
      for (Pending p : out) links.add(p.toLink());
    }
    return links;
  }

  /** How long after the latest link findLinks stops waiting for more. */
  private static final long LINKS_QUIET_MS = 2_500;

  /** A link as the plugin reported it; its subtitles may still arrive until it is returned. */
  private record Pending(ExtractorLink link, String dub, List<Subtitle> subs, String matchedTitle) {
    Link toLink() {
      Map<String, String> headers = new LinkedHashMap<>();
      if (link.getHeaders() != null) headers.putAll(link.getHeaders());
      String type = link.getType() == null ? "VIDEO" : link.getType().name();
      String name = link.getName() == null || link.getName().isBlank() ? link.getSource() : link.getName();
      if (!dub.isEmpty() && !"None".equalsIgnoreCase(dub)) name = name + " · " + dub;
      List<Subtitle> s;
      synchronized (subs) { s = List.copyOf(subs); }
      return new Link(name, link.getSource(), link.getUrl(), link.getReferer(), headers, link.getQuality(), type, s,
          matchedTitle);
    }
  }

  private static boolean servesType(MainAPI api, boolean isSeries) {
    Set<TvType> types = api.getSupportedTypes();
    if (types == null || types.isEmpty()) return true;
    for (TvType t : types) {
      switch (t) {
        case TvSeries, Anime, AsianDrama, Cartoon, OVA, Documentary -> { if (isSeries) return true; }
        default -> {}
      }
      switch (t) {
        case Movie, AnimeMovie, Anime, Cartoon, Documentary, AsianDrama, Torrent, Others -> { if (!isSeries) return true; }
        default -> {}
      }
    }
    return false;
  }

  private void collect(MainAPI api, List<String> titles, String year, boolean isSeries, Integer season, Integer episode,
                       List<Pending> out, AtomicLong lastLinkAt, Consumer<String> log) throws Throwable {
    // 1. Search every title variant at once (each was a full round trip, one after another) and rank the results;
    //    ties go to the earlier query, as before. Nothing fits: once more with the year, for sites that rank badly.
    Set<String> tried = new LinkedHashSet<>();
    List<String> queries = new ArrayList<>();
    for (String title : titles) {
      for (String q : queriesFor(title)) if (tried.add(q.toLowerCase(Locale.ROOT))) queries.add(q);
    }
    Throwable[] searchError = {null};
    List<Candidate> found = rank(api, queries, titles, year, isSeries, searchError, log);
    if (found.isEmpty() && year != null && year.length() >= 4 && !titles.isEmpty()) {
      found = rank(api, List.of(titles.get(0).trim() + " " + year.substring(0, 4)), titles, year, isSeries, searchError, log);
    }
    if (found.isEmpty()) {
      if (searchError[0] != null) throw searchError[0];
      throw new IOException("no matching title on " + host(api.getMainUrl()));
    }
    // The best match, then the next ones when it has nothing to play (a dead page, another upload of the film).
    Throwable first = null;
    long since = System.currentTimeMillis();
    for (Candidate c : found.subList(0, Math.min(MAX_CANDIDATES, found.size()))) {
      if (first != null && c.score() < found.get(0).score() - 15) break; // clearly another title
      if (first != null && System.currentTimeMillis() - since > NEXT_CANDIDATE_MS) break;
      try {
        open(api, c.result(), isSeries, season, episode, out, lastLinkAt, log);
        return;
      } catch (InterruptedException | java.util.concurrent.CancellationException e) {
        throw e;
      } catch (Throwable e) {
        if (!out.isEmpty()) return;
        if (e instanceof OutOfMemoryError) throw e;
        log.accept(api.getName() + ":   " + e.getMessage());
        if (first == null) first = e;
      }
    }
    throw first;
  }

  private static final int MAX_CANDIDATES = 3;

  /** How long the other queries may still answer once one found the exact title. */
  private static final long SURE_WAIT_MS = 700;
  /** After this, a match without links isn't followed by the next one. */
  private static final long NEXT_CANDIDATE_MS = 12_000;

  private record Candidate(SearchResponse result, int score, int query) {}

  /** The results of all [queries] that fit the title, best first; each page once. */
  private List<Candidate> rank(MainAPI api, List<String> queries, List<String> titles, String year, boolean isSeries,
                               Throwable[] searchError, Consumer<String> log) throws InterruptedException {
    // Read as they answer: one slow query (a title in another language) must not hold up a match already found.
    var answers = new java.util.concurrent.ExecutorCompletionService<List<? extends SearchResponse>>(pool);
    List<Future<List<? extends SearchResponse>>> pending = new ArrayList<>();
    for (String q : queries) {
      pending.add(answers.submit(() -> {
        try {
          return search(api, q);
        } catch (Exception | Error e) {
          throw e;
        } catch (Throwable t) {
          throw new Exception(t);
        }
      }));
    }
    List<Candidate> fits = new ArrayList<>();
    Set<String> pages = new java.util.HashSet<>();
    List<String> ranked = new ArrayList<>(); // "score name (year) url", for the trace
    try {
      boolean sure = false; // the exact name, and the year where the site gives one
      for (int n = 0; n < queries.size(); n++) {
        Future<List<? extends SearchResponse>> answer = sure ? answers.poll(SURE_WAIT_MS, TimeUnit.MILLISECONDS) : answers.take();
        if (answer == null) break;
        int i = pending.indexOf(answer);
        List<? extends SearchResponse> results;
        try {
          results = answer.get();
        } catch (java.util.concurrent.ExecutionException e) {
          if (searchError[0] == null) searchError[0] = e.getCause() == null ? e : e.getCause();
          continue;
        }
        log.accept(api.getName() + ": " + results.size() + " results for \"" + queries.get(i) + "\"");
        for (SearchResponse r : results) {
          int s = 0;
          for (String t : titles) s = Math.max(s, score(r, t, year, isSeries));
          if (s >= 55 && pages.add(String.valueOf(r.getUrl()))) fits.add(new Candidate(r, s, i));
          if (s >= 100) sure = true;
          if (s > 0) {
            Integer y = yearOf(r);
            ranked.add(String.format("%03d", s) + " \"" + r.getName() + "\"" + (y == null ? "" : " (" + y + ")")
                + " " + r.getUrl());
          }
        }
      }
      ranked.sort(java.util.Comparator.reverseOrder());
      for (int i = 0; i < Math.min(4, ranked.size()); i++) log.accept(api.getName() + ":   candidate " + ranked.get(i));
    } finally {
      for (Future<?> f : pending) f.cancel(true); // on cancellation of the whole search
    }
    fits.sort(java.util.Comparator.comparingInt((Candidate c) -> -c.score()).thenComparingInt(Candidate::query)); // ties: the earlier query
    return fits;
  }

  /** Opens one search result and collects its links; throws when it has none. */
  private void open(MainAPI api, SearchResponse match, boolean isSeries, Integer season, Integer episode,
                    List<Pending> out, AtomicLong lastLinkAt, Consumer<String> log) throws Throwable {
    log.accept(api.getName() + ": matched \"" + match.getName() + "\" (" + match.getUrl() + ")");

    // 2. Load it and pick the data string for the movie / episode.
    LoadResponse lr = suspend(c -> api.load(match.getUrl(), c));
    if (lr == null) throw new IOException("could not open \"" + match.getName() + "\"");
    List<String[]> data = new ArrayList<>(); // {data, label}
    if (lr instanceof MovieLoadResponse m) {
      data.add(new String[]{m.getDataUrl(), ""});
    } else if (lr instanceof LiveStreamLoadResponse ls) {
      data.add(new String[]{ls.getDataUrl(), ""});
    } else if (lr instanceof TvSeriesLoadResponse tv) {
      for (Episode e : pickEpisodes(tv.getEpisodes(), isSeries, season, episode)) data.add(new String[]{e.getData(), ""});
    } else if (lr instanceof AnimeLoadResponse an) {
      for (var en : an.getEpisodes().entrySet()) {
        String dub = en.getKey() == null ? "" : en.getKey().name();
        for (Episode e : pickEpisodes(en.getValue(), isSeries, season, episode)) data.add(new String[]{e.getData(), dub});
      }
    }
    if (data.isEmpty()) {
      throw new IOException(isSeries && season != null
          ? "S" + season + " E" + episode + " not found on " + host(api.getMainUrl())
          : "nothing playable on \"" + match.getName() + "\"");
    }

    // 3. Let the plugin (and its extractors) produce the links.
    String matchedTitle = match.getName();
    for (String[] d : data) {
      List<Subtitle> subs = Collections.synchronizedList(new ArrayList<>());
      int before = out.size();
      Function1<SubtitleFile, Unit> subCb = s -> {
        subs.add(new Subtitle(s.getLang(), s.getUrl(), s.getHeaders() == null ? Map.of() : Map.copyOf(s.getHeaders())));
        return Unit.INSTANCE;
      };
      // Each link counts right away, so findLinks can answer without waiting for the slowest mirror.
      Function1<ExtractorLink, Unit> linkCb = link -> {
        out.add(new Pending(link, d[1], subs, matchedTitle));
        lastLinkAt.set(System.currentTimeMillis());
        return Unit.INSTANCE;
      };
      try {
        suspend(c -> api.loadLinks(d[0], false, subCb, linkCb, c));
      } catch (Throwable t) {
        if (out.size() == before) throw t;
      }
    }
    if (out.isEmpty()) throw new IOException("\"" + matchedTitle + "\" has no working mirrors right now");
  }

  private static List<? extends SearchResponse> search(MainAPI api, String q) throws Throwable {
    try {
      SearchResponseList page = suspend(c -> api.search(q, 1, c));
      if (page != null && page.getItems() != null) return page.getItems();
    } catch (kotlin.NotImplementedError ignored) {
      // Older plugins only implement search(query).
    }
    List<? extends SearchResponse> r = suspend(c -> api.search(q, c));
    return r == null ? List.of() : r;
  }

  private static List<Episode> pickEpisodes(List<Episode> eps, boolean isSeries, Integer season, Integer episode) {
    if (eps == null || eps.isEmpty()) return List.of();
    if (!isSeries || episode == null) return List.of(eps.get(0));
    List<Episode> exact = new ArrayList<>();
    for (Episode e : eps) {
      Integer s = e.getSeason(), n = e.getEpisode();
      if (n != null && n.equals(episode) && (s == null ? (season == null || season == 1) : s.equals(season))) exact.add(e);
    }
    return exact;
  }

  // ---------- Matching ----------

  private static List<String> queriesFor(String title) {
    List<String> q = new ArrayList<>();
    if (title == null || title.isBlank()) return q;
    String t = title.trim();
    q.add(t);
    int colon = t.indexOf(':');
    if (colon > 2) q.add(t.substring(0, colon).trim());
    return q;
  }

  /** Sites list one title under several names ("Dune Çöl Gezegeni - Dune"): " - ", " – ", " | " or " / " apart. */
  private static final Pattern NAME_SEPARATOR = Pattern.compile("\\s+[-\u2013\u2014|/]\\s+");
  /** Words that mark a sequel or part; a name with one the wanted title doesn't have is another film. */
  private static final Set<String> SEQUEL_WORDS = Set.of("part", "chapter", "two", "three", "four", "five", "ii", "iii",
      "iv", "2", "3", "4", "5", "6", "bolum", "iki", "uc", "dort", "returns", "reloaded", "resurrection");

  /** Words of an upload that isn't the film itself. */
  private static final Set<String> EXTRA_WORDS = Set.of("trailer", "teaser", "clip", "review", "podcast", "soundtrack",
      "commentary", "fragman", "episode");

  private static int score(SearchResponse r, String title, String year, boolean isSeries) {
    String target = norm(title);
    if (target.isEmpty()) return 0;
    // The best of the whole name and each of its alternative names.
    int s = nameScore(norm(r.getName()), target);
    String raw = r.getName() == null ? "" : r.getName();
    for (String part : NAME_SEPARATOR.split(raw)) {
      if (!part.equals(raw)) s = Math.max(s, nameScore(norm(part), target));
    }
    return s == 0 ? 0 : adjust(r, s, year, isSeries);
  }

  private static int nameScore(String name, String target) {
    if (name.isEmpty()) return 0;
    String nameNoYear = YEAR_RE.matcher(name).replaceAll("").replaceAll("\\s+", " ").trim();
    int s;
    if (nameNoYear.equals(target) || name.equals(target)) s = 100;
    else if (nameNoYear.startsWith(target + " ") || nameNoYear.endsWith(" " + target)) s = 80;
    else if (nameNoYear.contains(target) && target.length() >= 5) s = 70;
    else {
      String[] words = target.split(" ");
      int hits = 0, meaningful = 0;
      for (String w : words) {
        if (w.length() < 3) continue;
        meaningful++;
        if ((" " + nameNoYear + " ").contains(" " + w + " ")) hits++;
      }
      s = meaningful > 0 && hits == meaningful ? 60 : 0;
    }
    if (s == 0 || s == 100) return s;
    // A trailer or clip only when nothing better turns up.
    for (String w : nameNoYear.split(" ")) {
      if (EXTRA_WORDS.contains(w) && !(" " + target + " ").contains(" " + w + " ")) return Math.max(1, s - 40);
    }
    // "Dune Part Three" for "Dune": the extra words make it a sequel, not the film asked for.
    Set<String> wanted = new java.util.HashSet<>(List.of(target.split(" ")));
    for (String w : nameNoYear.split(" ")) {
      if (SEQUEL_WORDS.contains(w) && !wanted.contains(w)) return Math.max(1, s - 40);
    }
    return s;
  }

  /** Year and movie / series kind on top of the name score. */
  private static int adjust(SearchResponse r, int s, String year, boolean isSeries) {
    Integer y = yearOf(r);
    if (y != null && year != null && year.length() >= 4) {
      try {
        int want = Integer.parseInt(year.substring(0, 4));
        s += Math.abs(y - want) <= 1 ? 15 : -30;
      } catch (NumberFormatException ignored) {}
    }
    TvType type = r.getType();
    if (type != null) {
      boolean seriesLike = type == TvType.TvSeries || type == TvType.Anime || type == TvType.AsianDrama
          || type == TvType.Cartoon || type == TvType.OVA;
      boolean movieLike = type == TvType.Movie || type == TvType.AnimeMovie;
      if (isSeries && movieLike || !isSeries && seriesLike && type != TvType.Cartoon && type != TvType.Anime) s -= 35;
    }
    return s;
  }

  private static Integer yearOf(SearchResponse r) {
    try {
      Object y = r.getClass().getMethod("getYear").invoke(r);
      if (y instanceof Integer i) return i;
    } catch (ReflectiveOperationException ignored) {}
    Matcher m = YEAR_RE.matcher(String.valueOf(r.getName()));
    return m.find() ? Integer.parseInt(m.group()) : null;
  }

  static String norm(String s) {
    if (s == null) return "";
    String t = s.toLowerCase(Locale.ROOT)
        .replace('ı', 'i').replace('ğ', 'g').replace('ü', 'u').replace('ş', 's').replace('ö', 'o').replace('ç', 'c');
    t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    t = t.replace("&", " and ");
    return t.replaceAll("[^a-z0-9]+", " ").trim();
  }

  // ---------- Kotlin interop ----------

  @FunctionalInterface
  private interface SuspendCall<T> {
    Object call(Continuation<? super T> c) throws Throwable;
  }

  /** Runs one Kotlin {@code suspend} call to completion on the current thread. */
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

  // ---------- Helpers ----------

  private static String describe(Throwable t) {
    Throwable root = t;
    while (root.getCause() != null && root.getCause() != root
        && (root instanceof RuntimeException || root instanceof java.util.concurrent.ExecutionException)) {
      root = root.getCause();
    }
    String m = root.getMessage();
    String cls = root.getClass().getSimpleName();
    if (root instanceof NoClassDefFoundError || root instanceof NoSuchMethodError || root instanceof AbstractMethodError
        || root instanceof NoSuchFieldError || root instanceof IncompatibleClassChangeError) {
      String what = m == null ? cls : m;
      return what.contains("android") ? "uses an Android feature CosmiStream Desktop does not have (" + what + ")"
          : "is not compatible with the bundled CloudStream runtime (" + cls + ": " + what + ")";
    }
    return m == null || m.isBlank() ? cls : m;
  }

  private static String host(String url) {
    try {
      String h = java.net.URI.create(url).getHost();
      return h == null ? url : h.replaceFirst("^www\\.", "");
    } catch (Exception e) {
      return url;
    }
  }

  private static byte[] readCapped(InputStream in, int maxBytes) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    byte[] chunk = new byte[16 * 1024];
    int n, total = 0;
    while ((n = in.read(chunk)) >= 0) {
      total += n;
      if (total > maxBytes) throw new IOException("Archive entry exceeds " + maxBytes + " byte limit");
      buf.write(chunk, 0, n);
    }
    return buf.toByteArray();
  }

  private static String jsonString(String json, String key) {
    Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
    return m.find() ? m.group(1) : null;
  }
}
