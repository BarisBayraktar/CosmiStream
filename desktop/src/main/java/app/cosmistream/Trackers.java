package app.cosmistream;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Alternative watch-history & scrobble trackers alongside Trakt — including both cloud services
 * (Simkl, MDBList) and FOSS self-hosted trackers (MediaTracker, Ryot, Yamtrack, Watcharr, and
 * generic/Jellyfin-compatible webhooks).
 * <p>
 * Credentials live in an owner-only (0600) {@code trackers.properties} file in the config dir
 * (never included in portable backups). Synced history lives in {@code trackers_state.json}.
 */
final class Trackers {
  static final String SIMKL_API = "https://api.simkl.com";
  static final String SIMKL_APPS_URL = "https://simkl.com/settings/developer/new/";
  static final String MDBLIST_API = "https://api.mdblist.com";
  static final String MDBLIST_PREFS_URL = "https://mdblist.com/preferences/";
  static final String MEDIATRACKER_URL = "https://github.com/bonukai/MediaTracker";
  static final String RYOT_URL = "https://github.com/IgnisDa/ryot";
  static final String YAMTRACK_URL = "https://github.com/FuzzyGrim/Yamtrack";
  static final String WATCHARR_URL = "https://github.com/sbondCo/Watcharr";
  static final String LETTERBOXD_URL = "https://letterboxd.com/";

  private static final Pattern YEAR_RE = Pattern.compile("(\\d{4})");
  private static final Pattern XML_ITEM_RE = Pattern.compile("(?is)<item>(.*?)</item>");
  private static final Pattern LB_TITLE_RE = Pattern.compile("(?is)<letterboxd:filmTitle>(.*?)</letterboxd:filmTitle>");
  private static final Pattern LB_YEAR_RE = Pattern.compile("(?is)<letterboxd:filmYear>(\\d{4})</letterboxd:filmYear>");
  private static final Pattern LB_DATE_RE = Pattern.compile("(?is)<letterboxd:watchedDate>(\\d{4}-\\d{2}-\\d{2})</letterboxd:watchedDate>");

  /** Single ordered worker so scrobbles & sync writes stay in sequence. */
  static final ExecutorService IO = Trakt.worker("cosmistream-trackers", r -> {
    Trackers t = Trackers.app;
    return t == null ? r : pin(t.current, r);
  });

  /** Fires the delayed retry of queued tracker writes (the retry itself runs on {@link #IO}). */
  private static final ScheduledExecutorService RETRY = Executors.newSingleThreadScheduledExecutor(r -> {
    Thread t = new Thread(r, "cosmistream-trackers-retry");
    t.setDaemon(true);
    return t;
  });

  private static final String CINEMETA = "https://v3-cinemeta.strem.io";
  /** Offline / failed-write queue limits (mirrors Trakt's queue: capped size and age, plus an attempt cap). */
  private static final int PUSH_QUEUE_MAX = 200;
  private static final long PUSH_QUEUE_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000;
  private static final int PUSH_MAX_ATTEMPTS = 10;
  private static final long PUSH_RETRY_DELAY_MS = 5L * 60 * 1000;
  /** New Ryot metadata -> IMDb resolutions per sync (each costs a GraphQL call plus Cinemeta lookups). */
  private static final int RYOT_LOOKUPS_PER_SYNC = 60;
  private static final int TMDB_CACHE_MAX = 3000;

  record SimklPin(String userCode, String verificationUrl, int expiresIn, int interval) {}

  record SyncResult(
      Set<String> watched,
      List<Trakt.HistoryEntry> history,
      Set<String> watchlistAdd,
      List<String> syncedProviders,
      String warning,
      Object profile
  ) {}

  /**
   * One profile's files and state. Work keeps the session of the profile it was queued for, so a profile switch
   * can't send its writes with another profile's credentials or save them into that profile's files.
   */
  private static final class Session {
    final Trackers owner;
    final Path configFile;
    final Path stateFile;
    final Properties cfg = new Properties();
    final List<Trakt.HistoryEntry> historyItems = new ArrayList<>();
    /** MediaTracker IMDb id -> internal MediaTracker item id (for watchlist/seen updates). */
    final Map<String, Long> mediaTrackerIds = new LinkedHashMap<>();
    /** Cache of "title|year" -> IMDb id for Letterboxd RSS / CSV resolution. */
    final Map<String, String> letterboxdImdbCache = new LinkedHashMap<>();
    /**
     * Failed tracker writes waiting for a retry. Each entry names the tracker ("t") and holds either a raw request
     * (method "m", path "p" relative to the tracker's base URL, body "b") or a high-level action ("a"); credentials
     * and base/webhook URLs are never stored here, they are re-read from the tracker config at send time.
     */
    final List<Map<String, Object>> pushQueue = new ArrayList<>();
    /** Tracker ids whose credentials were rejected (401/403) and need reconnecting. */
    final Set<String> authFailed = new LinkedHashSet<>();
    /** "movie:tt1" / "tv:tt1" -> TMDB id (0 = Cinemeta has none). */
    final Map<String, Long> tmdbCache = new LinkedHashMap<>();
    /** Ryot metadata id -> {imdb, title, year} (imdb "" = can't be mapped to IMDb). */
    final Map<String, Map<String, Object>> ryotCache = new LinkedHashMap<>();
    /** Watcharr IMDb id -> watched entry (Watcharr keys content by TMDB id; entries come from the last list pull). */
    final Map<String, WatcharrEntry> watcharrEntries = new LinkedHashMap<>();
    final AtomicBoolean retryScheduled = new AtomicBoolean();
    final AtomicBoolean flushing = new AtomicBoolean();
    volatile long lastSync;
    final AtomicInteger tasks = new AtomicInteger();

    Session(Trackers owner, Path configFile, Path stateFile) {
      this.owner = owner;
      this.configFile = configFile;
      this.stateFile = stateFile;
    }
  }

  private record WatcharrEntry(long id, String status) {}

  private static final ThreadLocal<Session> PINNED = new ThreadLocal<>();
  private static volatile Trackers app;
  private final Path configDir;
  private String profileKey;
  private volatile Session current;
  private final Map<String, Session> sessions = new HashMap<>();
  private final HttpClient http = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NEVER)
      .connectTimeout(Duration.ofSeconds(12))
      .build();

  private Session s() {
    Session p = PINNED.get();
    return p != null && p.owner == this ? p : current;
  }

  /** The profile the calling task works for; hand it to {@link #isCurrent} before applying what the task found. */
  Object profile() { return s(); }

  /** False once another profile was chosen: results belonging to {@code profile} must be thrown away. */
  boolean isCurrent(Object profile) { return profile == current; }

  private static Runnable pin(Session session, Runnable task) {
    session.tasks.incrementAndGet();
    return () -> {
      Session before = PINNED.get();
      PINNED.set(session);
      try {
        task.run();
      } finally {
        if (before == null) PINNED.remove(); else PINNED.set(before);
        session.tasks.decrementAndGet();
      }
    };
  }

  /** Runs slow work (PIN polling, CSV import) off {@link #IO}, so scrobbles and syncs don't wait behind it. */
  void background(Runnable task) {
    Thread t = new Thread(pin(s(), task), "cosmistream-trackers-background");
    t.setDaemon(true);
    t.start();
  }

  Trackers(Path configDir) {
    this.configDir = configDir;
    this.current = new Session(this, configDir.resolve("trackers.properties"), configDir.resolve("trackers_state.json"));
    app = this;
    loadConfig();
    loadState();
  }

  /** Each profile has its own tracker connections and synced state (like Trakt.useProfile). */
  synchronized void profileMoved(String oldKey, String newKey) {
    sessions.remove(oldKey);
    if (!oldKey.equals(profileKey)) return;
    profileKey = null;
    if (newKey != null) useProfile(newKey, false);
  }

  synchronized void useProfile(String key, boolean legacyOwner) {
    if (key == null || key.equals(profileKey)) return;
    Path cf = configDir.resolve("trackers-" + key + ".properties");
    Path st = configDir.resolve("trackers_state-" + key + ".json");
    Trakt.adoptLegacyFile(configDir.resolve("trackers.properties"), cf, legacyOwner);
    Trakt.adoptLegacyFile(configDir.resolve("trackers_state.json"), st, legacyOwner);
    profileKey = key;
    Session known = sessions.get(key);
    if (known != null && known.tasks.get() > 0) { // still in use: keep the one object that owns these files
      current = known;
      return;
    }
    current = new Session(this, cf, st);
    sessions.put(key, current);
    loadConfig();
    loadState();
  }

  // =====================================================================================================
  // Config accessors
  // =====================================================================================================

  synchronized String get(String key) { return s().cfg.getProperty(key, "").trim(); }

  synchronized boolean bool(String key, boolean fallback) {
    String v = s().cfg.getProperty(key);
    return v == null ? fallback : "true".equalsIgnoreCase(v.trim());
  }

  synchronized void set(String key, String value) throws IOException {
    String v = value == null ? "" : value.trim();
    if (v.isEmpty()) s().cfg.remove(key); else s().cfg.setProperty(key, v);
    saveConfig();
    configChanged(List.of(key));
  }

  synchronized void setMany(Map<String, String> values) throws IOException {
    for (Map.Entry<String, String> e : values.entrySet()) {
      String v = e.getValue() == null ? "" : e.getValue().trim();
      if (v.isEmpty()) s().cfg.remove(e.getKey()); else s().cfg.setProperty(e.getKey(), v);
    }
    saveConfig();
    configChanged(values.keySet());
  }

  /** A (re)connect or disconnect: clears that tracker's "reconnect" flag and its server-specific id caches. */
  private synchronized void configChanged(Collection<String> keys) {
    boolean changed = false;
    for (String k : keys) {
      if (!k.toLowerCase(Locale.ROOT).matches(".*(token|apikey|url|clientid|username)$")) continue; // option toggles
      int dot = k.indexOf('.');
      String id = dot > 0 ? k.substring(0, dot) : k;
      changed |= s().authFailed.remove(id);
      switch (id) {
        case "mediatracker" -> s().mediaTrackerIds.clear();
        case "watcharr" -> s().watcharrEntries.clear();
        case "ryot" -> changed |= !s().ryotCache.isEmpty() && s().ryotCache.keySet().removeIf(x -> true);
        default -> {}
      }
    }
    if (changed) saveState();
  }

  synchronized boolean simklConnected() { return !get("simkl.accessToken").isEmpty() && !get("simkl.clientId").isEmpty(); }
  synchronized boolean mdblistConnected() { return !get("mdblist.apiKey").isEmpty(); }
  synchronized boolean mediaTrackerConnected() { return !get("mediatracker.url").isEmpty() && !get("mediatracker.token").isEmpty(); }
  synchronized boolean ryotConnected() {
    return !get("ryot.webhookUrl").isEmpty() || (!get("ryot.url").isEmpty() && !get("ryot.token").isEmpty());
  }
  synchronized boolean yamtrackConnected() { return !get("yamtrack.webhookUrl").isEmpty(); }
  synchronized boolean watcharrConnected() { return !get("watcharr.url").isEmpty() && !get("watcharr.token").isEmpty(); }
  synchronized boolean letterboxdConnected() { return !get("letterboxd.username").isEmpty(); }
  synchronized boolean webhookConnected() { return !get("webhook.url").isEmpty(); }

  synchronized boolean anyConnected() {
    return simklConnected() || mdblistConnected() || mediaTrackerConnected()
        || ryotConnected() || yamtrackConnected() || watcharrConnected()
        || letterboxdConnected() || webhookConnected();
  }

  synchronized List<String> connectedNames() {
    List<String> out = new ArrayList<>();
    if (simklConnected()) out.add("Simkl");
    if (mdblistConnected()) out.add("MDBList");
    if (letterboxdConnected()) out.add("Letterboxd");
    if (mediaTrackerConnected()) out.add("MediaTracker");
    if (ryotConnected()) out.add("Ryot");
    if (yamtrackConnected()) out.add("Yamtrack");
    if (watcharrConnected()) out.add("Watcharr");
    if (webhookConnected()) out.add("Webhook");
    return out;
  }

  long lastSync() { return s().lastSync; }

  synchronized List<Trakt.HistoryEntry> historyItems() { return new ArrayList<>(s().historyItems); }

  // =====================================================================================================
  // URL validation & HTTP helpers
  // =====================================================================================================

  static String normalizeBaseUrl(String raw) throws IOException {
    if (raw == null || raw.isBlank()) throw new IOException("Server URL is empty");
    String s = raw.trim();
    if (!s.contains("://")) s = "https://" + s;
    URI u;
    try {
      u = URI.create(s);
    } catch (IllegalArgumentException ex) {
      throw new IOException("Invalid URL: " + s);
    }
    String scheme = u.getScheme();
    if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
      throw new IOException("Only http:// or https:// URLs are allowed");
    }
    if (u.getHost() == null || u.getHost().isBlank()) throw new IOException("URL is missing a host");
    while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
    return s;
  }

  private record Resp(int status, String body) {
    Object json() throws IOException {
      if (body == null || body.isBlank()) return null;
      try {
        return Json.parse(body, StremioAddons.MAX_BYTES);
      } catch (Json.ParseException ex) {
        throw new IOException("Invalid JSON response");
      }
    }
  }

  private Resp send(String method, String url, Map<String, String> headers, Object body) throws IOException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(25))
        .header("Accept", "application/json")
        .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION);
    if (body != null) b.header("Content-Type", "application/json");
    if (headers != null) {
      for (Map.Entry<String, String> e : headers.entrySet()) {
        if (e.getKey() != null && e.getValue() != null) b.header(e.getKey(), e.getValue());
      }
    }
    String payload = body == null ? null : Json.write(body);
    switch (method) {
      case "GET" -> b.GET();
      case "DELETE" -> b.DELETE();
      default -> b.method(method, payload == null ? HttpRequest.BodyPublishers.noBody()
          : HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
    }
    HttpResponse<String> resp;
    try {
      resp = HttpBodies.text(http, b.build(), 16 * 1024 * 1024, Duration.ofSeconds(90));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
    return new Resp(resp.statusCode(), resp.body());
  }

  private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

  // =====================================================================================================
  // 1. Simkl (Cloud: Movies, TV, Anime — PIN / Device OAuth)
  // =====================================================================================================

  SimklPin startSimklPin(String clientId) throws IOException {
    String cid = clientId == null ? "" : clientId.trim();
    if (cid.isEmpty()) throw new IOException("Enter a Simkl Client ID first");
    Resp r = send("GET", SIMKL_API + "/oauth/pin?client_id=" + enc(cid), Map.of("simkl-api-key", cid), null);
    if (r.status() / 100 != 2) throw new IOException("Simkl returned HTTP " + r.status());
    Map<String, Object> o = Json.obj(r.json());
    String code = Json.str(o, "user_code");
    String url = Json.str(o, "verification_url");
    if (code == null || code.isBlank()) throw new IOException("Simkl did not return a PIN code");
    if (url == null || url.isBlank()) url = "https://simkl.com/pin";
    Long exp = Json.num(o, "expires_in");
    Long iv = Json.num(o, "interval");
    return new SimklPin(code, url, exp == null ? 900 : exp.intValue(), iv == null ? 5 : Math.max(2, iv.intValue()));
  }

  /** Polls a Simkl PIN once; returns the access token when approved, or null while still pending. */
  String pollSimklPin(String clientId, String userCode) throws IOException {
    String cid = clientId.trim();
    Resp r = send("GET", SIMKL_API + "/oauth/pin/" + enc(userCode) + "?client_id=" + enc(cid),
        Map.of("simkl-api-key", cid), null);
    if (r.status() / 100 != 2) throw new IOException("Simkl returned HTTP " + r.status());
    Map<String, Object> o = Json.obj(r.json());
    String res = Json.str(o, "result");
    if ("OK".equalsIgnoreCase(res)) {
      String token = Json.str(o, "access_token");
      if (token != null && !token.isBlank()) {
        String user = fetchSimklUser(cid, token);
        Map<String, String> vals = new LinkedHashMap<>();
        vals.put("simkl.clientId", cid);
        vals.put("simkl.accessToken", token);
        vals.put("simkl.user", user == null ? "" : user);
        setMany(vals);
        return token;
      }
    }
    return null;
  }

  String saveSimklToken(String clientId, String token) throws IOException {
    String cid = clientId == null ? "" : clientId.trim();
    String tok = token == null ? "" : token.trim();
    if (cid.isEmpty() || tok.isEmpty()) throw new IOException("Client ID and Access Token are required");
    String user = fetchSimklUser(cid, tok);
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("simkl.clientId", cid);
    vals.put("simkl.accessToken", tok);
    vals.put("simkl.user", user == null ? "" : user);
    setMany(vals);
    return user;
  }

  private String fetchSimklUser(String clientId, String token) throws IOException {
    Resp r = send("POST", SIMKL_API + "/users/settings",
        Map.of("simkl-api-key", clientId, "Authorization", "Bearer " + token), Map.of());
    if (r.status() == 401) throw new IOException("Simkl rejected the token (HTTP 401)");
    if (r.status() / 100 != 2) return null;
    Map<String, Object> o = Json.obj(r.json());
    Map<String, Object> u = o == null ? null : Json.obj(o.get("user"));
    return Json.str(u, "name");
  }

  void disconnectSimkl() throws IOException {
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("simkl.accessToken", "");
    vals.put("simkl.user", "");
    setMany(vals);
  }

  private void syncSimkl(Set<String> watched, Map<String, Trakt.HistoryEntry> history, Set<String> watchlist) throws IOException {
    String cid = get("simkl.clientId");
    String tok = get("simkl.accessToken");
    Map<String, String> headers = Map.of("simkl-api-key", cid, "Authorization", "Bearer " + tok);
    Resp r = send("GET", SIMKL_API + "/sync/all-items/movies,shows,anime/?extended=full", headers, null);
    if (r.status() / 100 != 2) throw new IOException("Simkl HTTP " + r.status());
    Map<String, Object> root = Json.obj(r.json());
    if (root == null) return;
    // Movies
    List<Object> movies = Json.arr(root.get("movies"));
    if (movies != null) {
      for (Object o : movies) {
        Map<String, Object> item = Json.obj(o);
        if (item == null) continue;
        String status = strOrEmpty(Json.str(item, "status")).toLowerCase(Locale.ROOT);
        Map<String, Object> mv = Json.obj(item.get("movie"));
        String imdb = imdbOf(mv);
        if (imdb == null) continue;
        if ("plantowatch".equals(status)) {
          watchlist.add(imdb);
        } else if ("completed".equals(status)) {
          watched.add(imdb);
          long at = parseInstant(Json.str(item, "last_watched_at"));
          String title = Json.str(mv, "title");
          Long yr = Json.num(mv, "year");
          mergeHistory(history, new Trakt.HistoryEntry(imdb, false,
              title == null || title.isBlank() ? imdb : title, yr == null ? 0 : yr.intValue(), at, 1));
        }
      }
    }
    // Shows & Anime
    for (String kind : List.of("shows", "anime")) {
      List<Object> list = Json.arr(root.get(kind));
      if (list == null) continue;
      for (Object o : list) {
        Map<String, Object> item = Json.obj(o);
        if (item == null) continue;
        String status = strOrEmpty(Json.str(item, "status")).toLowerCase(Locale.ROOT);
        Map<String, Object> show = Json.obj(item.get("show"));
        String imdb = imdbOf(show);
        if (imdb == null) continue;
        if ("plantowatch".equals(status)) watchlist.add(imdb);
        int epCount = 0;
        List<Object> seasons = Json.arr(item.get("seasons"));
        if (seasons != null) {
          for (Object so : seasons) {
            Map<String, Object> sm = Json.obj(so);
            Long sn = Json.num(sm, "number");
            List<Object> eps = sm == null ? null : Json.arr(sm.get("episodes"));
            if (sn == null || eps == null) continue;
            for (Object eo : eps) {
              Long en = Json.num(Json.obj(eo), "number");
              if (en != null) {
                watched.add(imdb + ":" + sn + ":" + en);
                epCount++;
              }
            }
          }
        }
        if (epCount > 0 || "completed".equals(status) || "watching".equals(status)) {
          if ("completed".equals(status) && epCount == 0) watched.add(imdb);
          long at = parseInstant(Json.str(item, "last_watched_at"));
          String title = Json.str(show, "title");
          Long yr = Json.num(show, "year");
          mergeHistory(history, new Trakt.HistoryEntry(imdb, true,
              title == null || title.isBlank() ? imdb : title, yr == null ? 0 : yr.intValue(), at, epCount));
        }
      }
    }
  }

  private void simklPushHistory(Collection<Trakt.Ref> refs, boolean add) {
    if (!simklConnected() || !bool("simkl.history", true)) return;
    deliver(rawOp("simkl", "POST", add ? "/sync/history" : "/sync/history/remove", Trakt.itemsBody(refs)), true);
  }

  /**
   * True when the title (or any of its episodes) has local watch history. Simkl has no "remove from plan to
   * watch" call; its only removal, /sync/history/remove, also deletes every play, so it is skipped then.
   */
  java.util.function.Predicate<String> hasWatchHistory = id -> false;

  private void simklPushWatchlist(Trakt.Ref ref, boolean add) {
    if (!simklConnected() || !bool("simkl.watchlist", true)) return;
    // Keep the user's Simkl history; after a profile switch it can't be checked, so keep it then too.
    if (!add && (!isCurrent(profile()) || hasWatchHistory.test(ref.imdbId()))) return;
    if (add) {
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("to", "plantowatch");
      entry.put("ids", Map.of("imdb", ref.imdbId()));
      String key = "show".equals(ref.type()) ? "shows" : "movies";
      deliver(rawOp("simkl", "POST", "/sync/add-to-list", Map.of(key, List.of(entry))), true);
    } else {
      deliver(rawOp("simkl", "POST", "/sync/history/remove", Trakt.itemsBody(List.of(ref))), true);
    }
  }

  /** Scrobbles to Simkl; a finished (stop >= 80 %) play that can't get through is queued as a history entry. */
  private void simklScrobble(String action, PlayerOverlay.Media m, double progress, Trakt.Ref watchedRef) {
    if (!simklConnected() || !bool("simkl.scrobble", true)) return;
    Map<String, Object> body = Trakt.scrobbleBody(m, progress);
    if (body == null) return;
    try {
      runOp(rawOp("simkl", "POST", "/scrobble/" + action, body));
    } catch (PushException ex) {
      if ((ex.retryable || ex.auth) && watchedRef != null) {
        enqueuePush(rawOp("simkl", "POST", "/sync/history", Trakt.itemsBody(List.of(watchedRef))));
      } else {
        System.err.println("Trackers (Simkl): scrobble failed (" + ex.getMessage() + ")");
      }
    } catch (IOException ex) {
      System.err.println("Trackers (Simkl): scrobble failed (" + brief(ex) + ")");
      if (watchedRef != null) enqueuePush(rawOp("simkl", "POST", "/sync/history", Trakt.itemsBody(List.of(watchedRef))));
    }
  }

  // =====================================================================================================
  // 2. MDBList (Cloud: API Key)
  // =====================================================================================================

  String connectMdblist(String apiKey) throws IOException {
    String key = apiKey == null ? "" : apiKey.trim();
    if (key.isEmpty()) throw new IOException("Enter your MDBList API key");
    Resp r = send("GET", MDBLIST_API + "/user?apikey=" + enc(key), null, null);
    if (r.status() / 100 != 2) throw new IOException("MDBList rejected the API key (HTTP " + r.status() + ")");
    Map<String, Object> o = Json.obj(r.json());
    String user = firstNonBlank(Json.str(o, "username"), Json.str(o, "patron_status"), "Connected");
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("mdblist.apiKey", key);
    vals.put("mdblist.user", user);
    setMany(vals);
    return user;
  }

  void disconnectMdblist() throws IOException {
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("mdblist.apiKey", "");
    vals.put("mdblist.user", "");
    setMany(vals);
  }

  private void syncMdblist(Set<String> watched, Map<String, Trakt.HistoryEntry> history, Set<String> watchlist) throws IOException {
    String key = get("mdblist.apiKey");
    Resp r = send("GET", MDBLIST_API + "/sync/watched?apikey=" + enc(key), null, null);
    if (r.status() / 100 == 2) {
      Object parsed = r.json();
      Map<String, Object> root = Json.obj(parsed);
      if (root != null) {
        parseMdblistWatchedList(Json.arr(root.get("movies")), false, watched, history);
        parseMdblistWatchedList(Json.arr(root.get("shows")), true, watched, history);
        parseMdblistWatchedList(Json.arr(root.get("episodes")), true, watched, history);
      } else if (Json.arr(parsed) != null) {
        parseMdblistWatchedList(Json.arr(parsed), false, watched, history);
      }
    } else if (r.status() == 401 || r.status() == 403) {
      throw new IOException("MDBList API key invalid (HTTP " + r.status() + ")");
    }
    if (bool("mdblist.watchlist", true)) {
      Resp wl = send("GET", MDBLIST_API + "/watchlist/items?apikey=" + enc(key), null, null);
      if (wl.status() / 100 == 2) {
        Map<String, Object> root = Json.obj(wl.json());
        if (root != null) {
          for (String k : List.of("movies", "shows")) {
            List<Object> arr = Json.arr(root.get(k));
            if (arr == null) continue;
            for (Object o : arr) {
              String id = extractImdbFlexible(Json.obj(o));
              if (id != null) watchlist.add(id);
            }
          }
        }
      }
    }
  }

  private static void parseMdblistWatchedList(List<Object> list, boolean defaultSeries,
                                              Set<String> watched, Map<String, Trakt.HistoryEntry> history) {
    if (list == null) return;
    for (Object o : list) {
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      Map<String, Object> inner = Json.obj(m.get("movie"));
      boolean series = defaultSeries;
      if (inner == null) {
        inner = Json.obj(m.get("show"));
        if (inner != null) series = true;
      }
      String mediatype = strOrEmpty(Json.str(m, "mediatype")).toLowerCase(Locale.ROOT);
      if ("show".equals(mediatype) || "series".equals(mediatype) || "episode".equals(mediatype)) series = true;
      Map<String, Object> src = inner != null ? inner : m;
      String imdb = extractImdbFlexible(src);
      if (imdb == null) imdb = extractImdbFlexible(m);
      if (imdb == null) continue;
      String title = firstNonBlank(Json.str(src, "title"), Json.str(m, "title"), imdb);
      int year = parseYear(src.get("year"), src.get("release_year"), m.get("year"));
      long at = parseInstant(firstNonBlank(Json.str(m, "last_watched_at"), Json.str(m, "watched_at"), ""));
      int epCount = 0;
      Long season = Json.num(m, "season");
      Long episode = Json.num(m, "episode");
      if (season != null && episode != null && episode > 0) {
        watched.add(imdb + ":" + season + ":" + episode);
        epCount = 1;
        series = true;
      } else {
        List<Object> seasons = Json.arr(m.get("seasons"));
        if (seasons != null) {
          for (Object so : seasons) {
            Map<String, Object> sm = Json.obj(so);
            Long sn = Json.num(sm, "number");
            List<Object> eps = sm == null ? null : Json.arr(sm.get("episodes"));
            if (sn == null || eps == null) continue;
            for (Object eo : eps) {
              Long en = Json.num(Json.obj(eo), "number");
              if (en != null) {
                watched.add(imdb + ":" + sn + ":" + en);
                epCount++;
              }
            }
          }
        }
      }
      if (!series) watched.add(imdb);
      else if (epCount == 0) watched.add(imdb);
      mergeHistory(history, new Trakt.HistoryEntry(imdb, series, title, year, at, series ? epCount : 1));
    }
  }

  private void mdblistPushHistory(Collection<Trakt.Ref> refs, boolean add) {
    if (!mdblistConnected() || !add || !bool("mdblist.history", true)) return;
    deliver(rawOp("mdblist", "POST", "/sync/watched", Trakt.itemsBody(refs)), true);
  }

  private void mdblistPushWatchlist(Trakt.Ref ref, boolean add) {
    if (!mdblistConnected() || !bool("mdblist.watchlist", true)) return;
    String path = add ? "/watchlist/items/add" : "/watchlist/items/remove";
    String key = "show".equals(ref.type()) ? "shows" : "movies";
    deliver(rawOp("mdblist", "POST", path, Map.of(key, List.of(Map.of("imdb", ref.imdbId())))), true);
  }

  // =====================================================================================================
  // 3. MediaTracker (FOSS · Self-Hosted · MIT)
  // =====================================================================================================

  String connectMediaTracker(String rawUrl, String token) throws IOException {
    String base = normalizeBaseUrl(rawUrl);
    String tok = token == null ? "" : token.trim();
    if (tok.isEmpty()) throw new IOException("Enter a MediaTracker Application Token");
    Resp r = send("GET", base + "/api/user?token=" + enc(tok), null, null);
    if (r.status() == 404) r = send("GET", base + "/api/configuration?token=" + enc(tok), null, null);
    if (r.status() / 100 != 2) throw new IOException("MediaTracker returned HTTP " + r.status());
    String name = "Connected";
    try {
      Map<String, Object> o = Json.obj(r.json());
      String n = Json.str(o, "name");
      if (n != null && !n.isBlank()) name = n;
    } catch (IOException ignored) {}
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("mediatracker.url", base);
    vals.put("mediatracker.token", tok);
    vals.put("mediatracker.user", name);
    setMany(vals);
    return name;
  }

  void disconnectMediaTracker() throws IOException {
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("mediatracker.url", "");
    vals.put("mediatracker.token", "");
    vals.put("mediatracker.user", "");
    setMany(vals);
  }

  private void syncMediaTracker(Set<String> watched, Map<String, Trakt.HistoryEntry> history, Set<String> watchlist) throws IOException {
    String base = get("mediatracker.url");
    String tok = get("mediatracker.token");
    for (String mediaType : List.of("movie", "tv")) {
      boolean series = "tv".equals(mediaType);
      Resp r = send("GET", base + "/api/items?mediaType=" + mediaType + "&token=" + enc(tok), null, null);
      if (r.status() / 100 != 2) throw new IOException("MediaTracker HTTP " + r.status());
      List<Object> arr = Json.arr(r.json());
      if (arr == null) continue;
      for (Object o : arr) {
        Map<String, Object> item = Json.obj(o);
        if (item == null) continue;
        String imdb = extractImdbFlexible(item);
        if (imdb == null) continue;
        Long internalId = Json.num(item, "id");
        if (internalId != null) synchronized (this) { s().mediaTrackerIds.put(imdb, internalId); }
        if (Boolean.TRUE.equals(item.get("onWatchlist"))) watchlist.add(imdb);
        boolean seen = Boolean.TRUE.equals(item.get("seen"));
        Long seenEps = Json.num(item, "seenEpisodesCount");
        Long lastSeen = Json.num(item, "lastSeenAt");
        int epCount = seenEps == null ? 0 : seenEps.intValue();
        long at = lastSeen == null ? 0L : lastSeen;
        if (seen || epCount > 0 || at > 0) {
          if (!series || seen) watched.add(imdb);
          String title = firstNonBlank(Json.str(item, "title"), imdb);
          int year = parseYear(item.get("releaseDate"), item.get("year"));
          mergeHistory(history, new Trakt.HistoryEntry(imdb, series, title, year, at, series ? epCount : 1));
        }
      }
    }
  }

  private void mediaTrackerPushHistory(Collection<Trakt.Ref> refs, boolean add) {
    if (!mediaTrackerConnected() || !add || !bool("mediatracker.history", true)) return;
    for (Trakt.Ref ref : refs) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("mediaType", "movie".equals(ref.type()) ? "movie" : "tv");
      body.put("id", Map.of("imdbId", ref.imdbId()));
      if ("episode".equals(ref.type())) {
        body.put("seasonNumber", (long) ref.season());
        body.put("episodeNumber", (long) ref.episode());
      } else if ("show".equals(ref.type())) {
        continue; // MediaTracker's by-external-id seen call needs an episode for a show
      }
      deliver(rawOp("mediatracker", "PUT", "/api/seen/by-external-id", body), true);
    }
  }

  private void mediaTrackerPushWatchlist(Trakt.Ref ref, boolean add) {
    if (!mediaTrackerConnected() || !bool("mediatracker.watchlist", true)) return;
    Map<String, Object> op = actionOp("mediatracker", "mt.watchlist", ref.imdbId(), !"movie".equals(ref.type()));
    op.put("add", add);
    deliver(op, true);
  }

  /**
   * PUT / DELETE /api/watchlist?mediaItemId=… MediaTracker has no watchlist call by external id, so a title that
   * wasn't in the last pull is looked up with /api/search (by its Cinemeta title) and matched on imdbId / tmdbId.
   */
  private void mediaTrackerWatchlistNow(String imdb, boolean series, boolean add) throws IOException {
    Long id = mediaTrackerResolveId(imdb, series);
    if (id == null) {
      if (!add) return; // not in MediaTracker at all: nothing to remove
      throw new PushException("MediaTracker has no item for " + imdb, 404, false);
    }
    push("mediatracker", add ? "PUT" : "DELETE", "/api/watchlist?mediaItemId=" + id, null);
  }

  private Long mediaTrackerResolveId(String imdb, boolean series) throws IOException {
    synchronized (this) {
      Long cached = s().mediaTrackerIds.get(imdb);
      if (cached != null) return cached;
    }
    MetaIds meta = cinemetaIds(imdb, series);
    if (meta == null || meta.name().isBlank()) return null;
    Resp r = push("mediatracker", "GET", "/api/search?q=" + enc(meta.name()) + "&mediaType=" + (series ? "tv" : "movie"), null);
    List<Object> arr = Json.arr(r.json());
    if (arr == null) return null;
    for (Object o : arr) {
      Map<String, Object> item = Json.obj(o);
      Long id = Json.num(item, "id");
      if (id == null) continue;
      Long tmdb = Json.num(item, "tmdbId");
      if (imdb.equals(Json.str(item, "imdbId")) || (meta.tmdb() > 0 && tmdb != null && tmdb == meta.tmdb())) {
        synchronized (this) { s().mediaTrackerIds.put(imdb, id); }
        return id;
      }
    }
    return null;
  }

  // =====================================================================================================
  // 4. Ryot (FOSS · Self-Hosted · GPL-3.0) — Jellyfin Sink Webhook + optional GraphQL History Pull
  // =====================================================================================================

  String connectRyot(String rawWebhookUrl, String rawServerUrl, String token) throws IOException {
    String wh = rawWebhookUrl == null ? "" : rawWebhookUrl.trim();
    String srv = rawServerUrl == null ? "" : rawServerUrl.trim();
    String tok = token == null ? "" : token.trim();
    if (wh.isEmpty() && (srv.isEmpty() || tok.isEmpty())) {
      throw new IOException("Provide a Ryot Sink Webhook URL, or a Ryot Server URL + API Token");
    }
    if (!wh.isEmpty()) wh = normalizeBaseUrl(wh);
    if (!srv.isEmpty()) srv = normalizeBaseUrl(srv);
    if (!srv.isEmpty() && !tok.isEmpty()) {
      // Quick connectivity check against Ryot's GraphQL endpoint
      Resp r = send("POST", srv + "/backend/graphql",
          Map.of("Authorization", "Bearer " + tok),
          Map.of("query", "{ __typename }"));
      if (r.status() == 401 || r.status() == 403) throw new IOException("Ryot rejected the API token (HTTP " + r.status() + ")");
      if (r.status() / 100 != 2) throw new IOException("Ryot GraphQL returned HTTP " + r.status());
    }
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("ryot.webhookUrl", wh);
    vals.put("ryot.url", srv);
    vals.put("ryot.token", tok);
    setMany(vals);
    return !wh.isEmpty() && !srv.isEmpty() ? "Webhook + GraphQL" : !wh.isEmpty() ? "Sink webhook" : "GraphQL";
  }

  void disconnectRyot() throws IOException {
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("ryot.webhookUrl", "");
    vals.put("ryot.url", "");
    vals.put("ryot.token", "");
    setMany(vals);
  }

  /**
   * Pulls Ryot's "Completed" collection (movies and shows). userMetadataList only returns Ryot metadata ids, so each
   * new id is looked up with metadataDetails (identifier + source, e.g. a TMDB id) and mapped to IMDb through
   * Cinemeta; the mapping is cached. GraphQL errors fail the sync instead of being skipped.
   */
  private void syncRyot(Set<String> watched, Map<String, Trakt.HistoryEntry> history) throws IOException {
    String srv = get("ryot.url");
    String tok = get("ryot.token");
    if (srv.isEmpty() || tok.isEmpty()) return;
    Map<String, String> headers = Map.of("Authorization", "Bearer " + tok);
    Map<String, Object> cols = ryotQuery(srv, headers, "query { userCollectionsList { response { id name } } }", Map.of());
    String completedId = null;
    List<Object> colList = Json.arr(Json.obj(cols.get("userCollectionsList")) == null ? null
        : Json.obj(cols.get("userCollectionsList")).get("response"));
    if (colList != null) {
      for (Object o : colList) {
        Map<String, Object> c = Json.obj(o);
        if ("Completed".equalsIgnoreCase(Json.str(c, "name"))) completedId = Json.str(c, "id");
      }
    }
    if (completedId == null) throw new IOException("Ryot has no \"Completed\" collection");
    String listQ = "query($input: UserMetadataListInput!) { userMetadataList(input: $input) "
        + "{ response { details { nextPage } items } } }";
    String detailsQ = "query($id: String!) { metadataDetails(metadataId: $id) "
        + "{ response { identifier source title publishYear } } }";
    int lookups = 0;
    boolean skipped = false;
    for (String lot : List.of("MOVIE", "SHOW")) {
      boolean series = "SHOW".equals(lot);
      Long page = 1L;
      for (int pages = 0; page != null && pages < 50; pages++) {
        Map<String, Object> filter = Map.of("collections", List.of(Map.of(
            "collectionId", completedId, "presence", "PRESENT_IN", "strategy", "AND")));
        Map<String, Object> input = Map.of("lot", lot, "filter", filter, "search", Map.of("page", page));
        Map<String, Object> data = ryotQuery(srv, headers, listQ, Map.of("input", input));
        Map<String, Object> uml = Json.obj(data.get("userMetadataList"));
        Map<String, Object> resp = uml == null ? null : Json.obj(uml.get("response"));
        if (resp == null) throw new IOException("Ryot returned no userMetadataList");
        Map<String, Object> details = Json.obj(resp.get("details"));
        Long next = Json.num(details, "nextPage");
        page = next != null && next > page ? next : null;
        List<Object> items = Json.arr(resp.get("items"));
        if (items == null) continue;
        for (Object o : items) {
          if (!(o instanceof String metaId)) continue;
          Map<String, Object> hit;
          synchronized (this) { hit = s().ryotCache.get(metaId); }
          if (hit == null) {
            if (lookups >= RYOT_LOOKUPS_PER_SYNC) { skipped = true; continue; }
            lookups++;
            hit = ryotResolve(srv, headers, detailsQ, metaId, series);
            if (hit == null) continue; // Cinemeta unreachable: try again next sync
            synchronized (this) { s().ryotCache.put(metaId, hit); }
          }
          String imdb = Json.str(hit, "imdb");
          if (imdb == null || !imdb.matches("tt\\d+")) continue;
          watched.add(imdb);
          Long yr = Json.num(hit, "year");
          mergeHistory(history, new Trakt.HistoryEntry(imdb, series, firstNonBlank(Json.str(hit, "title"), imdb),
              yr == null ? 0 : yr.intValue(), 0L, 1));
        }
      }
    }
    if (skipped) System.err.println("Trackers (Ryot): more titles to map, continuing on the next sync");
  }

  /** One Ryot GraphQL call; non-2xx and GraphQL "errors" are failures. Returns the "data" object. */
  private Map<String, Object> ryotQuery(String srv, Map<String, String> headers, String query,
                                        Map<String, Object> variables) throws IOException {
    Map<String, Object> req = new LinkedHashMap<>();
    req.put("query", query);
    req.put("variables", variables);
    Resp r = send("POST", srv + "/backend/graphql", headers, req);
    if (r.status() == 401 || r.status() == 403) throw new IOException("Ryot rejected the API token (HTTP " + r.status() + ")");
    if (r.status() / 100 != 2) throw new IOException("Ryot HTTP " + r.status());
    Map<String, Object> root = Json.obj(r.json());
    List<Object> errors = root == null ? null : Json.arr(root.get("errors"));
    if (errors != null && !errors.isEmpty()) {
      String msg = firstNonBlank(Json.str(Json.obj(errors.get(0)), "message"), "GraphQL error");
      throw new IOException("Ryot: " + (msg.length() > 120 ? msg.substring(0, 120) + "…" : msg));
    }
    Map<String, Object> data = root == null ? null : Json.obj(root.get("data"));
    if (data == null) throw new IOException("Ryot returned no data");
    return data;
  }

  /** metadataDetails -> {imdb, title, year}; imdb is "" when the source id has no IMDb match, null on a network miss. */
  private Map<String, Object> ryotResolve(String srv, Map<String, String> headers, String detailsQ,
                                          String metaId, boolean series) throws IOException {
    Map<String, Object> data;
    try {
      data = ryotQuery(srv, headers, detailsQ, Map.of("id", metaId));
    } catch (IOException ex) {
      if (String.valueOf(ex.getMessage()).startsWith("Ryot: ")) return Map.of("imdb", ""); // GraphQL error for this item
      throw ex;
    }
    Map<String, Object> md = Json.obj(data.get("metadataDetails"));
    Map<String, Object> d = md == null ? null : Json.obj(md.get("response"));
    if (d == null) return Map.of("imdb", "");
    String identifier = strOrEmpty(Json.str(d, "identifier")).trim();
    String source = strOrEmpty(Json.str(d, "source")).toUpperCase(Locale.ROOT);
    String title = strOrEmpty(Json.str(d, "title"));
    Long yr = Json.num(d, "publishYear");
    int year = yr == null ? 0 : yr.intValue();
    String imdb = "";
    if (identifier.matches("tt\\d+")) {
      imdb = identifier;
    } else if (("TMDB".equals(source) || "TVDB".equals(source)) && identifier.matches("\\d+") && !title.isBlank()) {
      try {
        imdb = imdbFromCinemeta(title, year, series, "TMDB".equals(source), Long.parseLong(identifier));
      } catch (IOException ex) {
        return null;
      }
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("imdb", imdb);
    out.put("title", title);
    out.put("year", (long) year);
    return out;
  }

  // =====================================================================================================
  // 5. Yamtrack (FOSS · Self-Hosted · AGPL-3.0) — Jellyfin Webhook Scrobbling
  // =====================================================================================================

  void connectYamtrack(String rawWebhookUrl) throws IOException {
    String url = normalizeBaseUrl(rawWebhookUrl);
    set("yamtrack.webhookUrl", url);
  }

  void disconnectYamtrack() throws IOException {
    set("yamtrack.webhookUrl", "");
  }

  // =====================================================================================================
  // 6. Watcharr (FOSS · Self-Hosted · MIT) — JWT Auth + /api/watched Pull
  // =====================================================================================================

  String loginWatcharr(String rawUrl, String username, String password) throws IOException {
    String base = normalizeBaseUrl(rawUrl);
    String u = username == null ? "" : username.trim();
    String p = password == null ? "" : password;
    if (u.isEmpty() || p.isEmpty()) throw new IOException("Username and password are required");
    Resp r = send("POST", base + "/api/auth/", null, Map.of("username", u, "password", p));
    if (r.status() == 404 || r.status() == 405) {
      r = send("POST", base + "/api/auth/login", null, Map.of("username", u, "password", p));
    }
    if (r.status() / 100 != 2) throw new IOException("Watcharr sign-in failed (HTTP " + r.status() + ")");
    Map<String, Object> o = Json.obj(r.json());
    String token = Json.str(o, "token");
    if (token == null || token.isBlank()) throw new IOException("Watcharr did not return a token");
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("watcharr.url", base);
    vals.put("watcharr.token", token);
    vals.put("watcharr.user", u);
    setMany(vals);
    return u;
  }

  void saveWatcharrToken(String rawUrl, String token) throws IOException {
    String base = normalizeBaseUrl(rawUrl);
    String tok = token == null ? "" : token.trim();
    if (tok.isEmpty()) throw new IOException("Token is required");
    Resp r = send("GET", base + "/api/watched", Map.of("Authorization", "Bearer " + tok), null);
    if (r.status() == 401 || r.status() == 403) throw new IOException("Watcharr rejected the token (HTTP " + r.status() + ")");
    if (r.status() / 100 != 2) throw new IOException("Watcharr returned HTTP " + r.status());
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("watcharr.url", base);
    vals.put("watcharr.token", tok);
    vals.put("watcharr.user", "Token");
    setMany(vals);
  }

  void disconnectWatcharr() throws IOException {
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("watcharr.url", "");
    vals.put("watcharr.token", "");
    vals.put("watcharr.user", "");
    setMany(vals);
  }

  private void syncWatcharr(Set<String> watched, Map<String, Trakt.HistoryEntry> history, Set<String> watchlist) throws IOException {
    String base = get("watcharr.url");
    String tok = get("watcharr.token");
    Resp r = send("GET", base + "/api/watched", Map.of("Authorization", "Bearer " + tok), null);
    if (r.status() / 100 != 2) throw new IOException("Watcharr HTTP " + r.status());
    List<Object> arr = Json.arr(r.json());
    if (arr == null) return;
    rememberWatcharr(arr);
    for (Object o : arr) {
      Map<String, Object> item = Json.obj(o);
      if (item == null) continue;
      String status = strOrEmpty(Json.str(item, "status")).toUpperCase(Locale.ROOT);
      Map<String, Object> content = Json.obj(item.get("content"));
      String imdb = extractImdbFlexible(content);
      if (imdb == null) imdb = extractImdbFlexible(item);
      if (imdb == null) continue;
      String ctype = strOrEmpty(Json.str(content, "type")).toLowerCase(Locale.ROOT);
      boolean series = "tv".equals(ctype) || "show".equals(ctype) || "series".equals(ctype);
      if ("PLANNED".equals(status)) {
        watchlist.add(imdb);
      } else if ("FINISHED".equals(status) || "WATCHING".equals(status)) {
        if ("FINISHED".equals(status)) watched.add(imdb);
        int epCount = 0;
        List<Object> weps = Json.arr(item.get("watchedEpisodes"));
        if (weps != null) {
          for (Object eo : weps) {
            Map<String, Object> em = Json.obj(eo);
            Long sn = Json.num(em, "seasonNumber");
            Long en = Json.num(em, "episodeNumber");
            if (sn != null && en != null && en > 0) {
              watched.add(imdb + ":" + sn + ":" + en);
              epCount++;
            }
          }
        }
        String title = firstNonBlank(Json.str(content, "title"), imdb);
        int year = parseYear(content == null ? null : content.get("release_date"),
            content == null ? null : content.get("releaseDate"),
            content == null ? null : content.get("year"));
        long at = parseInstant(firstNonBlank(Json.str(item, "updatedAt"), Json.str(item, "createdAt"), ""));
        mergeHistory(history, new Trakt.HistoryEntry(imdb, series, title, year, at, series ? epCount : 1));
      }
    }
  }

  /** Rebuilds the IMDb -> Watcharr watched-entry map from a GET /api/watched list. */
  private void rememberWatcharr(List<Object> arr) {
    Map<String, WatcharrEntry> fresh = new LinkedHashMap<>();
    for (Object o : arr) {
      Map<String, Object> item = Json.obj(o);
      Long id = Json.num(item, "id");
      if (id == null) continue;
      String imdb = extractImdbFlexible(Json.obj(item.get("content")));
      if (imdb == null) imdb = extractImdbFlexible(item);
      if (imdb != null) fresh.put(imdb, new WatcharrEntry(id, strOrEmpty(Json.str(item, "status")).toUpperCase(Locale.ROOT)));
    }
    synchronized (this) {
      s().watcharrEntries.clear();
      s().watcharrEntries.putAll(fresh);
    }
  }

  private WatcharrEntry watcharrEntry(String imdb) throws IOException {
    synchronized (this) {
      WatcharrEntry e = s().watcharrEntries.get(imdb);
      if (e != null) return e;
    }
    List<Object> arr = Json.arr(push("watcharr", "GET", "/api/watched", null).json());
    if (arr != null) rememberWatcharr(arr);
    synchronized (this) { return s().watcharrEntries.get(imdb); }
  }

  /** POST /api/watched {contentType, tmdbId, status}: Watcharr keys content by TMDB id, resolved via Cinemeta. */
  private WatcharrEntry watcharrCreate(String imdb, boolean series, String status) throws IOException {
    long tmdb = tmdbFor(imdb, series);
    if (tmdb <= 0) tmdb = watcharrSearchTmdb(imdb, series);
    if (tmdb <= 0) throw new PushException("Watcharr: no TMDB id for " + imdb, 404, false);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("contentType", series ? "tv" : "movie");
    body.put("tmdbId", tmdb);
    body.put("contentId", tmdb); // pre-"tmdbId" Watcharr releases
    body.put("status", status);
    body.put("rating", 0L);
    Map<String, Object> created = Json.obj(push("watcharr", "POST", "/api/watched", body).json());
    Long id = Json.num(created, "id");
    if (id == null) return null;
    WatcharrEntry e = new WatcharrEntry(id, status);
    synchronized (this) { s().watcharrEntries.put(imdb, e); }
    return e;
  }

  /** Fallback TMDB lookup through Watcharr's own search ("imdb:tt…" goes to TMDB's find-by-external-id). */
  private long watcharrSearchTmdb(String imdb, boolean series) throws IOException {
    try {
      Map<String, Object> root = Json.obj(push("watcharr", "GET", "/api/search?query=" + enc("imdb:" + imdb), null).json());
      List<Object> results = root == null ? null : Json.arr(root.get("results"));
      if (results == null) return 0;
      for (Object o : results) {
        Map<String, Object> m = Json.obj(o);
        String type = strOrEmpty(Json.str(m, "type")).toLowerCase(Locale.ROOT);
        if (series != ("tv".equals(type) || "show".equals(type))) continue;
        Long tmdb = Json.num(Json.obj(m == null ? null : m.get("ids")), "tmdb");
        if (tmdb != null && tmdb > 0) return tmdb;
      }
    } catch (PushException ex) {
      if (ex.auth || ex.retryable) throw ex; // otherwise: an older Watcharr without this search
    }
    return 0;
  }

  /** Watched / planned status for a title. Never downgrades a watched or in-progress entry to PLANNED. */
  private void watcharrSetStatus(String imdb, boolean series, String status) throws IOException {
    WatcharrEntry e = watcharrEntry(imdb);
    if (e == null) {
      watcharrCreate(imdb, series, status);
      return;
    }
    if (status.equals(e.status()) || "PLANNED".equals(status)) return;
    push("watcharr", "PUT", "/api/watched/" + e.id(), Map.of("status", status));
    synchronized (this) { s().watcharrEntries.put(imdb, new WatcharrEntry(e.id(), status)); }
  }

  /** POST /api/watched/episode; creates the show as WATCHING first when it isn't on the list. */
  private void watcharrEpisode(String imdb, int season, int episode) throws IOException {
    WatcharrEntry e = watcharrEntry(imdb);
    if (e == null) e = watcharrCreate(imdb, true, "WATCHING");
    if (e == null) throw new PushException("Watcharr didn't return the new entry", 502, false);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("watchedId", e.id());
    body.put("seasonNumber", (long) season);
    body.put("episodeNumber", (long) episode);
    body.put("status", "FINISHED");
    push("watcharr", "POST", "/api/watched/episode", body);
  }

  /** Library removal: deletes the Watcharr entry only while it is still PLANNED (keeps watched history/ratings). */
  private void watcharrUnplan(String imdb) throws IOException {
    WatcharrEntry e = watcharrEntry(imdb);
    if (e == null || !"PLANNED".equals(e.status())) return;
    push("watcharr", "DELETE", "/api/watched/" + e.id(), null);
    synchronized (this) { s().watcharrEntries.remove(imdb); }
  }

  private void watcharrPushHistory(Collection<Trakt.Ref> refs, boolean add) {
    if (!watcharrConnected() || !add || !bool("watcharr.history", true)) return;
    for (Trakt.Ref ref : refs) {
      boolean ep = "episode".equals(ref.type());
      Map<String, Object> op = actionOp("watcharr", ep ? "wa.episode" : "wa.status", ref.imdbId(), !"movie".equals(ref.type()));
      if (ep) {
        op.put("s", (long) ref.season());
        op.put("e", (long) ref.episode());
      } else {
        op.put("status", "FINISHED");
      }
      deliver(op, true);
    }
  }

  private void watcharrPushWatchlist(Trakt.Ref ref, boolean add) {
    if (!watcharrConnected() || !bool("watcharr.watchlist", true)) return;
    Map<String, Object> op = actionOp("watcharr", add ? "wa.status" : "wa.unplan", ref.imdbId(), !"movie".equals(ref.type()));
    if (add) op.put("status", "PLANNED");
    deliver(op, true);
  }

  // =====================================================================================================
  // 7. Letterboxd (Public RSS diary sync + CSV watched/watchlist import)
  // =====================================================================================================

  String connectLetterboxd(String rawUsername) throws IOException {
    String user = rawUsername == null ? "" : rawUsername.trim()
        .replaceFirst("^https?://(www\\.)?letterboxd\\.com/", "")
        .replaceAll("/.*$", "")
        .replaceFirst("^@", "");
    if (!user.matches("[A-Za-z0-9_.-]{1,64}")) throw new IOException("Enter a valid Letterboxd username");
    Resp r = send("GET", "https://letterboxd.com/" + enc(user) + "/rss/", Map.of("Accept", "application/rss+xml, application/xml, text/xml"), null);
    if (r.status() == 404) throw new IOException("Letterboxd user \"" + user + "\" not found (or profile is private)");
    if (r.status() / 100 != 2) throw new IOException("Letterboxd returned HTTP " + r.status());
    set("letterboxd.username", user);
    return user;
  }

  void disconnectLetterboxd() throws IOException {
    set("letterboxd.username", "");
  }

  private void syncLetterboxd(Set<String> watched, Map<String, Trakt.HistoryEntry> history) throws IOException {
    String user = get("letterboxd.username");
    if (user.isEmpty()) return;
    Resp r = send("GET", "https://letterboxd.com/" + enc(user) + "/rss/",
        Map.of("Accept", "application/rss+xml, application/xml, text/xml"), null);
    if (r.status() / 100 != 2) throw new IOException("Letterboxd HTTP " + r.status());
    String xml = r.body() == null ? "" : r.body();
    Matcher itemM = XML_ITEM_RE.matcher(xml);
    int lookups = 0;
    while (itemM.find()) {
      String block = itemM.group(1);
      Matcher tm = LB_TITLE_RE.matcher(block);
      if (!tm.find()) continue;
      String title = unescapeXml(tm.group(1)).trim();
      if (title.isEmpty()) continue;
      Matcher ym = LB_YEAR_RE.matcher(block);
      int year = ym.find() ? Integer.parseInt(ym.group(1)) : 0;
      Matcher dm = LB_DATE_RE.matcher(block);
      long at = dm.find() ? parseDateYmd(dm.group(1)) : 0L;
      String imdb = resolveMovieImdb(title, year, lookups < 40);
      if (imdb == null) continue;
      synchronized (this) { // a CSV import may be filling the cache on another thread
        if (!s().letterboxdImdbCache.containsKey(cacheKey(title, year))) lookups++;
      }
      watched.add(imdb);
      mergeHistory(history, new Trakt.HistoryEntry(imdb, false, title, year, at, 1));
    }
  }

  /**
   * Imports a Letterboxd CSV export ({@code watched.csv}, {@code diary.csv}, or {@code watchlist.csv}).
   * Returns matched watched IMDb ids and history entries (or watchlist ids when {@code isWatchlist} is true).
   */
  int importLetterboxdCsv(Path csvFile, boolean isWatchlist, Set<String> outWatched,
                          List<Trakt.HistoryEntry> outHistory, Set<String> outWatchlist) throws IOException {
    List<String> lines = Files.readAllLines(csvFile, StandardCharsets.UTF_8);
    if (lines.size() < 2) return 0;
    List<String> header = parseCsvRow(lines.get(0));
    int nameIdx = -1, yearIdx = -1, dateIdx = -1;
    for (int i = 0; i < header.size(); i++) {
      String h = header.get(i).trim().toLowerCase(Locale.ROOT);
      if (h.equals("name") || h.equals("title")) nameIdx = i;
      else if (h.equals("year")) yearIdx = i;
      else if (h.equals("watched date") || h.equals("date")) if (dateIdx < 0 || h.equals("watched date")) dateIdx = i;
    }
    if (nameIdx < 0) throw new IOException("CSV does not look like a Letterboxd export (missing Name column)");
    int imported = 0;
    for (int i = 1; i < lines.size(); i++) {
      String line = lines.get(i).trim();
      if (line.isEmpty()) continue;
      List<String> cols = parseCsvRow(line);
      if (nameIdx >= cols.size()) continue;
      String title = cols.get(nameIdx).trim();
      if (title.isEmpty()) continue;
      int year = (yearIdx >= 0 && yearIdx < cols.size()) ? parseYear(cols.get(yearIdx)) : 0;
      long at = (dateIdx >= 0 && dateIdx < cols.size()) ? parseDateYmd(cols.get(dateIdx).trim()) : 0L;
      String imdb = resolveMovieImdb(title, year, true);
      if (imdb == null) continue;
      imported++;
      if (isWatchlist) {
        outWatchlist.add(imdb);
      } else {
        outWatched.add(imdb);
        Trakt.HistoryEntry entry = new Trakt.HistoryEntry(imdb, false, title, year, at, 1);
        outHistory.add(entry);
        synchronized (this) {
          s().historyItems.removeIf(h -> h.imdbId().equals(imdb));
          s().historyItems.add(entry);
        }
      }
    }
    synchronized (this) {
      s().historyItems.sort((a, b) -> Long.compare(b.lastWatchedAt(), a.lastWatchedAt()));
      saveState();
    }
    return imported;
  }

  private String resolveMovieImdb(String title, int year, boolean allowNetwork) {
    String key = cacheKey(title, year);
    synchronized (this) {
      String cached = s().letterboxdImdbCache.get(key);
      if (cached != null) return cached.isEmpty() ? null : cached;
    }
    // Check MediaCatalog.KNOWN first (free & instant)
    for (MediaCatalog.MediaCard c : MediaCatalog.KNOWN.values()) {
      if ("Movie".equalsIgnoreCase(c.type()) && c.title().equalsIgnoreCase(title)
          && (year == 0 || c.year() == 0 || Math.abs(c.year() - year) <= 1)) {
        synchronized (this) { s().letterboxdImdbCache.put(key, c.id()); }
        return c.id();
      }
    }
    if (!allowNetwork) return null;
    try {
      List<MediaCatalog.MediaCard> hits = Cinemeta.catalog("movie", title);
      MediaCatalog.MediaCard best = null;
      for (MediaCatalog.MediaCard c : hits) {
        boolean titleExact = c.title().equalsIgnoreCase(title);
        boolean yearMatch = year == 0 || c.year() == 0 || Math.abs(c.year() - year) <= 1;
        if (titleExact && yearMatch) { best = c; break; }
        if (best == null && yearMatch) best = c;
      }
      String id = best != null ? best.id() : "";
      synchronized (this) { s().letterboxdImdbCache.put(key, id); }
      return id.isEmpty() ? null : id;
    } catch (IOException ex) {
      return null;
    }
  }

  private static String cacheKey(String title, int year) {
    return title.toLowerCase(Locale.ROOT).trim() + "|" + year;
  }

  private static long parseDateYmd(String ymd) {
    if (ymd == null || !ymd.matches("\\d{4}-\\d{2}-\\d{2}")) return 0L;
    try {
      return Instant.parse(ymd + "T12:00:00Z").toEpochMilli();
    } catch (Exception ex) {
      return 0L;
    }
  }

  private static String unescapeXml(String s) {
    return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'");
  }

  private static List<String> parseCsvRow(String line) {
    List<String> out = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    boolean inQuotes = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (inQuotes) {
        if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
        else if (c == '"') inQuotes = false;
        else cur.append(c);
      } else {
        if (c == '"') inQuotes = true;
        else if (c == ',') { out.add(cur.toString()); cur.setLength(0); }
        else cur.append(c);
      }
    }
    out.add(cur.toString());
    return out;
  }

  // =====================================================================================================
  // 8. Custom Scrobble Webhook (FOSS / Self-Hosted — Jellyfin Webhook or CosmiStream JSON)
  // =====================================================================================================

  void connectWebhook(String rawUrl, String bearerToken, String format) throws IOException {
    String url = normalizeBaseUrl(rawUrl);
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("webhook.url", url);
    vals.put("webhook.token", bearerToken == null ? "" : bearerToken.trim());
    vals.put("webhook.format", "json".equalsIgnoreCase(format) ? "json" : "jellyfin");
    setMany(vals);
  }

  void disconnectWebhook() throws IOException {
    Map<String, String> vals = new LinkedHashMap<>();
    vals.put("webhook.url", "");
    vals.put("webhook.token", "");
    setMany(vals);
  }

  // =====================================================================================================
  // Unified Jellyfin-format & JSON webhook sender (used by Ryot, Yamtrack, Custom Webhook)
  // =====================================================================================================

  static Map<String, Object> jellyfinWebhookPayload(String action, String imdbId, boolean series, String title,
                                                    Integer season, Integer episode, double progress) {
    String notif = switch (action) {
      case "start" -> "PlaybackStart";
      case "pause" -> "PlaybackProgress";
      default -> "PlaybackStop";
    };
    boolean completed = "stop".equals(action) && progress >= 80.0;
    long totalTicks = 3600L * 10_000_000L; // synthetic 1h scale for progress ratio
    long posTicks = Math.round(totalTicks * (Math.max(0, Math.min(100, progress)) / 100.0));
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("NotificationType", notif);
    m.put("ItemType", series ? "Episode" : "Movie");
    m.put("Name", title == null ? imdbId : title);
    if (series) {
      m.put("SeriesName", title == null ? imdbId : title);
      if (season != null) m.put("SeasonNumber", (long) season);
      if (episode != null) m.put("EpisodeNumber", (long) episode);
    }
    m.put("Provider_imdb", imdbId);
    m.put("PlayedToCompletion", completed);
    m.put("PlaybackPositionTicks", posTicks);
    m.put("RunTimeTicks", totalTicks);
    m.put("ClientName", "CosmiStream");
    m.put("DeviceName", "CosmiStream Desktop");
    return m;
  }

  static Map<String, Object> genericJsonPayload(String action, String imdbId, boolean series, String title,
                                                Integer season, Integer episode, double progress) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("event", action);
    m.put("mediaType", series ? "episode" : "movie");
    m.put("imdbId", imdbId);
    m.put("title", title == null ? imdbId : title);
    if (series && season != null) m.put("season", (long) season);
    if (series && episode != null) m.put("episode", (long) episode);
    m.put("progress", Math.round(Math.max(0, Math.min(100, progress)) * 100.0) / 100.0);
    m.put("watched", "stop".equals(action) && progress >= 80.0);
    m.put("timestamp", Instant.now().toString());
    m.put("client", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION);
    return m;
  }

  /**
   * Jellyfin-format / JSON webhook (Ryot sink, Yamtrack, custom webhook). The webhook URL is re-read from the config
   * at send time, so a queued stop never stores it; a failed "stop" is queued, start / pause are not.
   */
  private void sendWebhook(String tracker, String action, String imdbId, boolean episode, String title,
                           Integer season, Integer episodeNo, double progress) {
    if (imdbId == null || !imdbId.matches("tt\\d+")) return;
    Map<String, Object> op = actionOp(tracker, "hook", imdbId, episode);
    op.put("action", action);
    op.put("title", title == null ? imdbId : title);
    if (season != null) op.put("s", (long) season);
    if (episodeNo != null) op.put("e", (long) episodeNo);
    op.put("progress", progress);
    deliver(op, "stop".equals(action));
  }

  private void runHook(String tracker, Map<String, Object> op) throws IOException {
    String imdb = Json.str(op, "imdb");
    boolean episode = Boolean.TRUE.equals(op.get("series"));
    String title = Json.str(op, "title");
    Long s = Json.num(op, "s");
    Long e = Json.num(op, "e");
    Integer season = s == null ? null : s.intValue();
    Integer ep = e == null ? null : e.intValue();
    double progress = op.get("progress") instanceof Number n ? n.doubleValue() : 100.0;
    String action = firstNonBlank(Json.str(op, "action"), "stop");
    boolean json = "webhook".equals(tracker) && "json".equalsIgnoreCase(get("webhook.format"));
    Map<String, Object> payload = json
        ? genericJsonPayload(action, imdb, episode, title, season, ep, progress)
        : jellyfinWebhookPayload(action, imdb, episode, title, season, ep, progress);
    if ("ryot".equals(tracker)) {
      // Ryot's Jellyfin sink needs a TMDb id (IMDb-only payloads fail). For an episode it reads the show's id from
      // SeriesProvider_tmdb; Provider_* would be the episode's own ids.
      long tmdb = tmdbFor(imdb, episode);
      if (tmdb > 0) {
        if (episode) {
          payload.put("SeriesProvider_tmdb", String.valueOf(tmdb));
          payload.put("SeriesProvider_imdb", imdb);
        } else {
          payload.put("Provider_tmdb", String.valueOf(tmdb));
        }
      }
    }
    push(tracker, "POST", "", payload);
  }

  // =====================================================================================================
  // Tracker writes: send, classify, retry queue
  // =====================================================================================================

  /** A tracker write that didn't get a 2xx. {@code retryable}: 429 / 5xx; {@code auth}: credentials rejected. */
  private static final class PushException extends IOException {
    final int status;
    final boolean retryable;
    final boolean auth;

    PushException(String msg, int status, boolean auth) {
      super(msg);
      this.status = status;
      this.auth = auth;
      this.retryable = !auth && (status == 429 || status >= 500);
    }
  }

  static String trackerName(String id) {
    return switch (id == null ? "" : id) {
      case "simkl" -> "Simkl";
      case "mdblist" -> "MDBList";
      case "mediatracker" -> "MediaTracker";
      case "watcharr" -> "Watcharr";
      case "ryot" -> "Ryot";
      case "yamtrack" -> "Yamtrack";
      case "webhook" -> "Webhook";
      default -> String.valueOf(id);
    };
  }

  private boolean pushConnected(String tracker) {
    return switch (tracker == null ? "" : tracker) {
      case "simkl" -> simklConnected();
      case "mdblist" -> mdblistConnected();
      case "mediatracker" -> mediaTrackerConnected();
      case "watcharr" -> watcharrConnected();
      case "ryot" -> !get("ryot.webhookUrl").isEmpty();
      case "yamtrack" -> yamtrackConnected();
      case "webhook" -> webhookConnected();
      default -> false;
    };
  }

  /**
   * Sends one request to a tracker, adding its base URL and credentials from the current config. Returns on 2xx;
   * otherwise throws {@link PushException} (401/403 also flag the tracker as needing a reconnect — Watcharr uses
   * 403 for rejected content, so only its 401 counts).
   */
  private Resp push(String tracker, String method, String path, Object body) throws IOException {
    if (!pushConnected(tracker)) throw new PushException(trackerName(tracker) + " is not connected", 400, false);
    String p = path == null ? "" : path;
    String sep = p.contains("?") ? "&" : "?";
    Map<String, String> headers = new LinkedHashMap<>();
    String url;
    switch (tracker) {
      case "simkl" -> {
        url = SIMKL_API + p;
        headers.put("simkl-api-key", get("simkl.clientId"));
        headers.put("Authorization", "Bearer " + get("simkl.accessToken"));
      }
      case "mdblist" -> url = MDBLIST_API + p + sep + "apikey=" + enc(get("mdblist.apiKey"));
      case "mediatracker" -> url = get("mediatracker.url") + p + sep + "token=" + enc(get("mediatracker.token"));
      case "watcharr" -> {
        url = get("watcharr.url") + p;
        headers.put("Authorization", "Bearer " + get("watcharr.token"));
      }
      case "ryot" -> url = get("ryot.webhookUrl");
      case "yamtrack" -> url = get("yamtrack.webhookUrl");
      default -> {
        url = get("webhook.url");
        String bearer = get("webhook.token");
        if (!bearer.isEmpty()) headers.put("Authorization", "Bearer " + bearer);
      }
    }
    Resp r = send(method, url, headers, body);
    int st = r.status();
    if (st / 100 == 2) {
      boolean cleared;
      synchronized (this) {
        cleared = s().authFailed.remove(tracker);
        if (cleared) saveState();
      }
      return r;
    }
    boolean auth = st == 401 || (st == 403 && !"watcharr".equals(tracker));
    if (auth) {
      synchronized (this) {
        if (s().authFailed.add(tracker)) saveState();
      }
    }
    throw new PushException(trackerName(tracker) + " HTTP " + st, st, auth);
  }

  private static Map<String, Object> rawOp(String tracker, String method, String path, Object body) {
    Map<String, Object> op = new LinkedHashMap<>();
    op.put("t", tracker);
    op.put("m", method);
    op.put("p", path);
    if (body != null) op.put("b", body);
    return op;
  }

  private static Map<String, Object> actionOp(String tracker, String action, String imdb, boolean series) {
    Map<String, Object> op = new LinkedHashMap<>();
    op.put("t", tracker);
    op.put("a", action);
    op.put("imdb", imdb);
    op.put("series", series);
    return op;
  }

  private void runOp(Map<String, Object> op) throws IOException {
    String t = Json.str(op, "t");
    String a = Json.str(op, "a");
    if (a == null) {
      push(t, firstNonBlank(Json.str(op, "m"), "POST"), Json.str(op, "p"), op.get("b"));
      return;
    }
    String imdb = Json.str(op, "imdb");
    if (imdb == null || !imdb.matches("tt\\d+")) return;
    boolean series = Boolean.TRUE.equals(op.get("series"));
    switch (a) {
      case "hook" -> runHook(t, op);
      case "mt.watchlist" -> mediaTrackerWatchlistNow(imdb, series, Boolean.TRUE.equals(op.get("add")));
      case "wa.status" -> watcharrSetStatus(imdb, series, firstNonBlank(Json.str(op, "status"), "FINISHED"));
      case "wa.unplan" -> watcharrUnplan(imdb);
      case "wa.episode" -> {
        Long s = Json.num(op, "s");
        Long e = Json.num(op, "e");
        if (s != null && e != null) watcharrEpisode(imdb, s.intValue(), e.intValue());
      }
      default -> System.err.println("Trackers: dropping unknown queued action " + a);
    }
  }

  /**
   * Sends a write now. Network errors, 429 / 5xx and rejected credentials queue it (when {@code queue}) for a later
   * retry; other 4xx are logged and dropped. Writes for a tracker that already has queued ones wait behind them.
   */
  private void deliver(Map<String, Object> op, boolean queue) {
    String t = Json.str(op, "t");
    if (queue && hasQueued(t)) {
      enqueuePush(op);
      flushPushQueue();
      return;
    }
    try {
      runOp(op);
    } catch (PushException ex) {
      if (queue && (ex.retryable || ex.auth)) enqueuePush(op);
      else System.err.println("Trackers (" + trackerName(t) + "): write failed (" + ex.getMessage() + ")");
    } catch (IOException ex) {
      System.err.println("Trackers (" + trackerName(t) + "): write failed (" + brief(ex) + ")");
      if (queue) enqueuePush(op);
    } catch (RuntimeException ex) {
      System.err.println("Trackers (" + trackerName(t) + "): write failed (" + brief(ex) + ")");
    }
  }

  private synchronized boolean hasQueued(String tracker) {
    for (Map<String, Object> op : s().pushQueue) if (tracker != null && tracker.equals(Json.str(op, "t"))) return true;
    return false;
  }

  synchronized int pendingPushes() { return s().pushQueue.size(); }

  /** Tracker names whose credentials were rejected by a write and need reconnecting. */
  synchronized List<String> needsReconnect() {
    List<String> out = new ArrayList<>();
    for (String id : s().authFailed) if (pushConnected(id)) out.add(trackerName(id));
    return out;
  }

  private void enqueuePush(Map<String, Object> op) {
    synchronized (this) {
      op.putIfAbsent("at", System.currentTimeMillis());
      s().pushQueue.add(op);
      while (s().pushQueue.size() > PUSH_QUEUE_MAX) s().pushQueue.remove(0);
      saveState();
    }
    scheduleRetry();
  }

  private void scheduleRetry() {
    Session session = s();
    if (!session.retryScheduled.compareAndSet(false, true)) return;
    Runnable retry = pin(session, () -> {
      session.retryScheduled.set(false);
      flushPushQueue();
    });
    RETRY.schedule(() -> IO.execute(retry), PUSH_RETRY_DELAY_MS, TimeUnit.MILLISECONDS);
  }

  /**
   * Replays queued writes in order per tracker: a tracker whose write still fails transiently waits for the next
   * retry (after {@link #PUSH_MAX_ATTEMPTS} it is dropped), one with rejected credentials waits for a reconnect,
   * and writes for disconnected trackers, older than 30 days or refused with another 4xx are dropped.
   */
  void flushPushQueue() {
    if (!s().flushing.compareAndSet(false, true)) return;
    boolean retryLater = false;
    try {
      List<Map<String, Object>> snapshot;
      synchronized (this) { snapshot = new ArrayList<>(s().pushQueue); }
      Set<String> blocked = new java.util.HashSet<>();
      long now = System.currentTimeMillis();
      for (Map<String, Object> op : snapshot) {
        String t = Json.str(op, "t");
        Long at = Json.num(op, "at");
        boolean drop;
        if (t == null || !pushConnected(t) || at == null || now - at > PUSH_QUEUE_MAX_AGE_MS) {
          drop = true;
        } else if (blocked.contains(t)) {
          continue;
        } else {
          synchronized (this) {
            if (s().authFailed.contains(t)) { blocked.add(t); continue; }
          }
          try {
            runOp(op);
            drop = true;
          } catch (PushException ex) {
            if (ex.auth) { blocked.add(t); continue; }
            drop = !ex.retryable || bumpAttempts(op) >= PUSH_MAX_ATTEMPTS;
            if (!drop) { blocked.add(t); retryLater = true; }
            if (!ex.retryable) System.err.println("Trackers (" + trackerName(t) + "): dropping queued write (" + ex.getMessage() + ")");
          } catch (IOException ex) {
            drop = bumpAttempts(op) >= PUSH_MAX_ATTEMPTS;
            if (!drop) { blocked.add(t); retryLater = true; }
          } catch (RuntimeException ex) {
            drop = true;
          }
        }
        if (drop) synchronized (this) { s().pushQueue.removeIf(o -> o == op); }
      }
      synchronized (this) { saveState(); }
    } finally {
      s().flushing.set(false);
    }
    if (retryLater) scheduleRetry();
  }

  private synchronized long bumpAttempts(Map<String, Object> op) {
    Long n = Json.num(op, "n");
    long next = (n == null ? 0 : n) + 1;
    op.put("n", next);
    return next;
  }

  // =====================================================================================================
  // Cinemeta id lookups (IMDb <-> TMDB / TVDB), free and keyless
  // =====================================================================================================

  private record MetaIds(String imdb, String name, int year, long tmdb, long tvdb) {}

  private static long longOf(Object v) {
    if (v instanceof Number n) return n.longValue();
    if (v instanceof String s && s.trim().matches("\\d{1,12}")) return Long.parseLong(s.trim());
    return 0;
  }

  /** GET Cinemeta /meta/{movie|series}/{imdb}.json; null when Cinemeta has no such title. */
  private MetaIds cinemetaIds(String imdb, boolean series) throws IOException {
    Resp r = send("GET", CINEMETA + "/meta/" + (series ? "series" : "movie") + "/" + imdb + ".json", null, null);
    if (r.status() == 404) return null;
    if (r.status() / 100 != 2) throw new IOException("Cinemeta HTTP " + r.status());
    Map<String, Object> root = Json.obj(r.json());
    Map<String, Object> meta = root == null ? null : Json.obj(root.get("meta"));
    if (meta == null) return null;
    MetaIds ids = new MetaIds(imdb, strOrEmpty(Json.str(meta, "name")),
        parseYear(meta.get("releaseInfo"), meta.get("year")), longOf(meta.get("moviedb_id")), longOf(meta.get("tvdb_id")));
    synchronized (this) {
      s().tmdbCache.put((series ? "tv:" : "movie:") + imdb, ids.tmdb());
      while (s().tmdbCache.size() > TMDB_CACHE_MAX) s().tmdbCache.remove(s().tmdbCache.keySet().iterator().next());
    }
    return ids;
  }

  /** TMDB id for an IMDb title (cached); 0 when unknown or Cinemeta is unreachable. */
  private long tmdbFor(String imdb, boolean series) {
    synchronized (this) {
      Long c = s().tmdbCache.get((series ? "tv:" : "movie:") + imdb);
      if (c != null) return c;
    }
    try {
      MetaIds ids = cinemetaIds(imdb, series);
      return ids == null ? 0 : ids.tmdb();
    } catch (IOException ex) {
      return 0;
    }
  }

  /** Finds the IMDb id of a TMDB / TVDB title: Cinemeta title search, then the candidates' ids are compared. */
  private String imdbFromCinemeta(String title, int year, boolean series, boolean tmdb, long id) throws IOException {
    String type = series ? "series" : "movie";
    Resp r = send("GET", CINEMETA + "/catalog/" + type + "/top/search=" + enc(title).replace("+", "%20") + ".json", null, null);
    if (r.status() / 100 != 2) throw new IOException("Cinemeta HTTP " + r.status());
    Map<String, Object> root = Json.obj(r.json());
    List<Object> metas = root == null ? null : Json.arr(root.get("metas"));
    if (metas == null) return "";
    int checked = 0;
    for (Object o : metas) {
      if (checked >= 4) break;
      Map<String, Object> m = Json.obj(o);
      String imdb = firstNonBlank(Json.str(m, "imdb_id"), Json.str(m, "id"));
      if (!imdb.matches("tt\\d+")) continue;
      int y = parseYear(m == null ? null : m.get("releaseInfo"));
      if (year > 0 && y > 0 && Math.abs(y - year) > 1) continue;
      checked++;
      MetaIds ids = cinemetaIds(imdb, series);
      if (ids != null && (tmdb ? ids.tmdb() : ids.tvdb()) == id) return imdb;
    }
    return "";
  }

  // =====================================================================================================
  // Unified orchestration: syncAll, scrobbleAll, historyAll, watchlistAll
  // =====================================================================================================

  SyncResult syncAll() {
    Set<String> watched = new LinkedHashSet<>();
    Map<String, Trakt.HistoryEntry> history = new LinkedHashMap<>();
    Set<String> watchlist = new LinkedHashSet<>();
    List<String> ok = new ArrayList<>();
    List<String> problems = new ArrayList<>();
    // Replay queued writes first so the pull below doesn't bring back something the user already changed here.
    flushPushQueue();

    if (simklConnected()) {
      try {
        syncSimkl(watched, history, watchlist);
        ok.add("Simkl");
      } catch (IOException | RuntimeException ex) {
        problems.add("Simkl (" + brief(ex) + ")");
      }
    }
    if (mdblistConnected()) {
      try {
        syncMdblist(watched, history, watchlist);
        ok.add("MDBList");
      } catch (IOException | RuntimeException ex) {
        problems.add("MDBList (" + brief(ex) + ")");
      }
    }
    if (mediaTrackerConnected()) {
      try {
        syncMediaTracker(watched, history, watchlist);
        ok.add("MediaTracker");
      } catch (IOException | RuntimeException ex) {
        problems.add("MediaTracker (" + brief(ex) + ")");
      }
    }
    if (ryotConnected() && !get("ryot.url").isEmpty() && !get("ryot.token").isEmpty()) {
      try {
        syncRyot(watched, history);
        ok.add("Ryot");
      } catch (IOException | RuntimeException ex) {
        problems.add("Ryot (" + brief(ex) + ")");
      }
    }
    if (watcharrConnected()) {
      try {
        syncWatcharr(watched, history, watchlist);
        ok.add("Watcharr");
      } catch (IOException | RuntimeException ex) {
        problems.add("Watcharr (" + brief(ex) + ")");
      }
    }
    if (letterboxdConnected()) {
      try {
        syncLetterboxd(watched, history);
        ok.add("Letterboxd");
      } catch (IOException | RuntimeException ex) {
        problems.add("Letterboxd (" + brief(ex) + ")");
      }
    }

    synchronized (this) {
      // A pull that worked proves the credentials; any other rejected write still needs a reconnect.
      for (String name : ok) s().authFailed.remove(name.toLowerCase(Locale.ROOT));
    }
    for (String name : needsReconnect()) problems.add("reconnect " + name + " (credentials rejected)");
    int pending = pendingPushes();
    if (pending > 0) problems.add(pending + " tracker change" + (pending == 1 ? "" : "s") + " waiting to retry");

    List<Trakt.HistoryEntry> list = new ArrayList<>(history.values());
    list.sort((a, b) -> Long.compare(b.lastWatchedAt(), a.lastWatchedAt()));
    synchronized (this) {
      if (!ok.isEmpty() || !anyConnected()) {
        s().historyItems.clear();
        s().historyItems.addAll(list);
      }
      s().lastSync = System.currentTimeMillis();
      saveState();
    }
    String warn = problems.isEmpty() ? null : "Tracker sync issues: " + String.join(", ", problems);
    return new SyncResult(watched, list, watchlist, ok, warn, profile());
  }

  void scrobbleAll(String action, PlayerOverlay.Media m, double progress) {
    if (m == null || m.imdbId() == null || !m.imdbId().matches("tt\\d+")) return;
    String title = m.title() != null ? m.title() : m.imdbId();
    Trakt.Ref ref = null;
    if ("stop".equals(action) && progress >= 80.0) {
      ref = m.isEpisode() && m.season() != null && m.episode() != null
          ? Trakt.Ref.episode(m.imdbId(), m.season(), m.episode())
          : m.isEpisode() ? null : Trakt.Ref.movie(m.imdbId());
    }
    simklScrobble(action, m, progress, ref);
    if (ref != null) {
      mdblistPushHistory(List.of(ref), true);
      mediaTrackerPushHistory(List.of(ref), true);
      watcharrPushHistory(List.of(ref), true);
    }
    if (ryotConnected() && !get("ryot.webhookUrl").isEmpty()) {
      sendWebhook("ryot", action, m.imdbId(), m.isEpisode(), title, m.season(), m.episode(), progress);
    }
    if (yamtrackConnected()) {
      sendWebhook("yamtrack", action, m.imdbId(), m.isEpisode(), title, m.season(), m.episode(), progress);
    }
    if (webhookConnected()) {
      sendWebhook("webhook", action, m.imdbId(), m.isEpisode(), title, m.season(), m.episode(), progress);
    }
  }

  void historyAll(Collection<Trakt.Ref> refs, boolean add, String titleHint) {
    if (refs == null || refs.isEmpty()) return;
    simklPushHistory(refs, add);
    mdblistPushHistory(refs, add);
    mediaTrackerPushHistory(refs, add);
    watcharrPushHistory(refs, add);
    if (add) {
      for (Trakt.Ref ref : refs) {
        if ("show".equals(ref.type())) continue; // a Jellyfin-style play is a movie or an episode
        boolean isEp = "episode".equals(ref.type());
        String t = titleHint != null && !titleHint.isBlank() ? titleHint : ref.imdbId();
        Integer s = isEp ? ref.season() : null;
        Integer e = isEp ? ref.episode() : null;
        if (ryotConnected() && !get("ryot.webhookUrl").isEmpty()) {
          sendWebhook("ryot", "stop", ref.imdbId(), isEp, t, s, e, 100.0);
        }
        if (yamtrackConnected()) sendWebhook("yamtrack", "stop", ref.imdbId(), isEp, t, s, e, 100.0);
        if (webhookConnected()) sendWebhook("webhook", "stop", ref.imdbId(), isEp, t, s, e, 100.0);
      }
    }
  }

  void watchlistAll(Trakt.Ref ref, boolean add) {
    if (ref == null || ref.imdbId() == null || !ref.imdbId().matches("tt\\d+")) return;
    simklPushWatchlist(ref, add);
    mdblistPushWatchlist(ref, add);
    mediaTrackerPushWatchlist(ref, add);
    watcharrPushWatchlist(ref, add);
  }

  // =====================================================================================================
  // Helpers & persistence
  // =====================================================================================================

  private static void mergeHistory(Map<String, Trakt.HistoryEntry> map, Trakt.HistoryEntry entry) {
    Trakt.HistoryEntry prev = map.get(entry.imdbId());
    if (prev == null) {
      map.put(entry.imdbId(), entry);
      return;
    }
    long at = Math.max(prev.lastWatchedAt(), entry.lastWatchedAt());
    String title = !prev.title().equals(prev.imdbId()) ? prev.title() : entry.title();
    int year = prev.year() > 0 ? prev.year() : entry.year();
    int eps = Math.max(prev.watchedEpisodes(), entry.watchedEpisodes());
    map.put(entry.imdbId(), new Trakt.HistoryEntry(entry.imdbId(), prev.series() || entry.series(), title, year, at, eps));
  }

  private static String imdbOf(Map<String, Object> media) {
    Map<String, Object> ids = media == null ? null : Json.obj(media.get("ids"));
    String id = Json.str(ids, "imdb");
    return id != null && id.matches("tt\\d+") ? id : null;
  }

  private static String extractImdbFlexible(Map<String, Object> m) {
    if (m == null) return null;
    for (String k : List.of("imdb", "imdbId", "imdb_id")) {
      String v = Json.str(m, k);
      if (v != null && v.matches("tt\\d+")) return v;
    }
    for (String nested : List.of("ids", "externalIds", "external_ids")) {
      Map<String, Object> sub = Json.obj(m.get(nested));
      if (sub != null) {
        for (String k : List.of("imdb", "imdbId", "imdb_id")) {
          String v = Json.str(sub, k);
          if (v != null && v.matches("tt\\d+")) return v;
        }
      }
    }
    return null;
  }

  private static int parseYear(Object... vals) {
    for (Object v : vals) {
      if (v instanceof Number n && n.intValue() >= 1880 && n.intValue() <= 2100) return n.intValue();
      if (v instanceof String s) {
        Matcher m = YEAR_RE.matcher(s);
        if (m.find()) {
          int y = Integer.parseInt(m.group(1));
          if (y >= 1880 && y <= 2100) return y;
        }
      }
    }
    return 0;
  }

  private static long parseInstant(String s) {
    if (s == null || s.isBlank()) return 0;
    try {
      return Instant.parse(s).toEpochMilli();
    } catch (Exception ex) {
      try {
        return Long.parseLong(s.trim());
      } catch (NumberFormatException ignored) {
        return 0;
      }
    }
  }

  private static String firstNonBlank(String... vals) {
    for (String v : vals) if (v != null && !v.isBlank()) return v.trim();
    return "";
  }

  private static String strOrEmpty(String s) { return s == null ? "" : s; }

  private static String brief(Throwable ex) {
    return ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
  }

  private synchronized void loadConfig() {
    if (!Files.exists(s().configFile)) return;
    try {
      SecretStore.load(s().configFile, s().cfg);
    } catch (IOException ex) {
      System.err.println("Trackers: couldn't read config (" + ex.getClass().getSimpleName() + ")");
    }
  }

  private synchronized void saveConfig() throws IOException {
    SecretStore.store(s().configFile, s().cfg, "CosmiStream watch trackers (contains API keys/tokens; keep private)");
  }

  private synchronized void loadState() {
    if (!Files.exists(s().stateFile)) return;
    try {
      Map<String, Object> m = Json.obj(Json.parse(Files.readString(s().stateFile, StandardCharsets.UTF_8)));
      if (m == null) return;
      List<Object> hi = Json.arr(m.get("history"));
      if (hi != null) {
        for (Object o : hi) {
          Map<String, Object> h = Json.obj(o);
          String id = Json.str(h, "id");
          if (id == null || !id.matches("tt\\d+")) continue;
          Long yr = Json.num(h, "year");
          Long at = Json.num(h, "at");
          Long eps = Json.num(h, "eps");
          String title = Json.str(h, "title");
          s().historyItems.add(new Trakt.HistoryEntry(id, Boolean.TRUE.equals(h.get("series")),
              title == null || title.isBlank() ? id : title,
              yr == null ? 0 : yr.intValue(), at == null ? 0 : at, eps == null ? 0 : eps.intValue()));
        }
      }
      Map<String, Object> lb = Json.obj(m.get("lbCache"));
      if (lb != null) {
        for (Map.Entry<String, Object> e : lb.entrySet()) {
          if (e.getValue() instanceof String s) s().letterboxdImdbCache.put(e.getKey(), s);
        }
      }
      List<Object> pq = Json.arr(m.get("pushQueue"));
      if (pq != null) {
        for (Object o : pq) {
          Map<String, Object> op = Json.obj(o);
          if (op != null && Json.str(op, "t") != null) s().pushQueue.add(op);
        }
      }
      List<Object> af = Json.arr(m.get("authFailed"));
      if (af != null) for (Object o : af) if (o instanceof String id) s().authFailed.add(id);
      Map<String, Object> tc = Json.obj(m.get("tmdbCache"));
      if (tc != null) {
        for (Map.Entry<String, Object> e : tc.entrySet()) {
          if (e.getValue() instanceof Number n) s().tmdbCache.put(e.getKey(), n.longValue());
        }
      }
      Map<String, Object> rc = Json.obj(m.get("ryotCache"));
      if (rc != null) {
        for (Map.Entry<String, Object> e : rc.entrySet()) {
          Map<String, Object> v = Json.obj(e.getValue());
          if (v != null) s().ryotCache.put(e.getKey(), v);
        }
      }
      Long ls = Json.num(m, "lastSync");
      s().lastSync = ls == null ? 0 : ls;
    } catch (IOException | Json.ParseException ex) {
      System.err.println("Trackers: couldn't read state (" + ex.getMessage() + ")");
    }
  }

  private synchronized void saveState() {
    Map<String, Object> m = new LinkedHashMap<>();
    List<Object> hi = new ArrayList<>();
    for (Trakt.HistoryEntry h : s().historyItems) {
      Map<String, Object> o = new LinkedHashMap<>();
      o.put("id", h.imdbId());
      o.put("series", h.series());
      o.put("title", h.title());
      o.put("year", (long) h.year());
      o.put("at", h.lastWatchedAt());
      o.put("eps", (long) h.watchedEpisodes());
      hi.add(o);
    }
    m.put("history", hi);
    if (!s().letterboxdImdbCache.isEmpty()) m.put("lbCache", new LinkedHashMap<String, Object>(s().letterboxdImdbCache));
    m.put("lastSync", s().lastSync);
    // No credentials or webhook URLs in here: queued writes name the tracker and are re-signed at send time.
    if (!s().pushQueue.isEmpty()) m.put("pushQueue", new ArrayList<Object>(s().pushQueue));
    if (!s().authFailed.isEmpty()) m.put("authFailed", new ArrayList<Object>(s().authFailed));
    if (!s().tmdbCache.isEmpty()) m.put("tmdbCache", new LinkedHashMap<String, Object>(s().tmdbCache));
    if (!s().ryotCache.isEmpty()) m.put("ryotCache", new LinkedHashMap<String, Object>(s().ryotCache));
    try {
      Files.createDirectories(s().stateFile.toAbsolutePath().getParent());
      Path tmp = s().stateFile.resolveSibling(s().stateFile.getFileName() + ".tmp");
      Files.writeString(tmp, Json.write(m), StandardCharsets.UTF_8);
      Files.move(tmp, s().stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException ex) {
      System.err.println("Trackers: couldn't save state (" + ex.getClass().getSimpleName() + ")");
    }
  }
}
