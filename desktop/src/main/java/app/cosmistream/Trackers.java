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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
  static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "cosmistream-trackers");
    t.setDaemon(true);
    return t;
  });

  record SimklPin(String userCode, String verificationUrl, int expiresIn, int interval) {}

  record SyncResult(
      Set<String> watched,
      List<Trakt.HistoryEntry> history,
      Set<String> watchlistAdd,
      List<String> syncedProviders,
      String warning
  ) {}

  private final Path configFile;
  private final Path stateFile;
  private final HttpClient http = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NORMAL)
      .connectTimeout(Duration.ofSeconds(12))
      .build();
  private final Properties cfg = new Properties();
  private final List<Trakt.HistoryEntry> historyItems = new ArrayList<>();
  /** MediaTracker IMDb id -> internal MediaTracker item id (for watchlist/seen updates). */
  private final Map<String, Long> mediaTrackerIds = new LinkedHashMap<>();
  /** Cache of "title|year" -> IMDb id for Letterboxd RSS / CSV resolution. */
  private final Map<String, String> letterboxdImdbCache = new LinkedHashMap<>();
  private volatile long lastSync;

  Trackers(Path configDir) {
    this.configFile = configDir.resolve("trackers.properties");
    this.stateFile = configDir.resolve("trackers_state.json");
    loadConfig();
    loadState();
  }

  // =====================================================================================================
  // Config accessors
  // =====================================================================================================

  synchronized String get(String key) { return cfg.getProperty(key, "").trim(); }

  synchronized boolean bool(String key, boolean fallback) {
    String v = cfg.getProperty(key);
    return v == null ? fallback : "true".equalsIgnoreCase(v.trim());
  }

  synchronized void set(String key, String value) throws IOException {
    String v = value == null ? "" : value.trim();
    if (v.isEmpty()) cfg.remove(key); else cfg.setProperty(key, v);
    saveConfig();
  }

  synchronized void setMany(Map<String, String> values) throws IOException {
    for (Map.Entry<String, String> e : values.entrySet()) {
      String v = e.getValue() == null ? "" : e.getValue().trim();
      if (v.isEmpty()) cfg.remove(e.getKey()); else cfg.setProperty(e.getKey(), v);
    }
    saveConfig();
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

  long lastSync() { return lastSync; }

  synchronized List<Trakt.HistoryEntry> historyItems() { return new ArrayList<>(historyItems); }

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
      resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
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
    try {
      Map<String, String> headers = Map.of("simkl-api-key", get("simkl.clientId"), "Authorization", "Bearer " + get("simkl.accessToken"));
      send("POST", SIMKL_API + (add ? "/sync/history" : "/sync/history/remove"), headers, Trakt.itemsBody(refs));
    } catch (IOException ex) {
      System.err.println("Trackers (Simkl): history push failed (" + ex.getMessage() + ")");
    }
  }

  private void simklPushWatchlist(Trakt.Ref ref, boolean add) {
    if (!simklConnected() || !bool("simkl.watchlist", true)) return;
    try {
      Map<String, String> headers = Map.of("simkl-api-key", get("simkl.clientId"), "Authorization", "Bearer " + get("simkl.accessToken"));
      if (add) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("to", "plantowatch");
        entry.put("ids", Map.of("imdb", ref.imdbId()));
        String key = "show".equals(ref.type()) ? "shows" : "movies";
        send("POST", SIMKL_API + "/sync/add-to-list", headers, Map.of(key, List.of(entry)));
      } else {
        send("POST", SIMKL_API + "/sync/history/remove", headers, Trakt.itemsBody(List.of(ref)));
      }
    } catch (IOException ex) {
      System.err.println("Trackers (Simkl): watchlist push failed (" + ex.getMessage() + ")");
    }
  }

  private void simklScrobble(String action, PlayerOverlay.Media m, double progress) {
    if (!simklConnected() || !bool("simkl.scrobble", true)) return;
    Map<String, Object> body = Trakt.scrobbleBody(m, progress);
    if (body == null) return;
    try {
      Map<String, String> headers = Map.of("simkl-api-key", get("simkl.clientId"), "Authorization", "Bearer " + get("simkl.accessToken"));
      send("POST", SIMKL_API + "/scrobble/" + action, headers, body);
    } catch (IOException ex) {
      System.err.println("Trackers (Simkl): scrobble failed (" + ex.getMessage() + ")");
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
    try {
      send("POST", MDBLIST_API + "/sync/watched?apikey=" + enc(get("mdblist.apiKey")), null, Trakt.itemsBody(refs));
    } catch (IOException ex) {
      System.err.println("Trackers (MDBList): watched push failed (" + ex.getMessage() + ")");
    }
  }

  private void mdblistPushWatchlist(Trakt.Ref ref, boolean add) {
    if (!mdblistConnected() || !bool("mdblist.watchlist", true)) return;
    try {
      String path = add ? "/watchlist/items/add" : "/watchlist/items/remove";
      String key = "show".equals(ref.type()) ? "shows" : "movies";
      send("POST", MDBLIST_API + path + "?apikey=" + enc(get("mdblist.apiKey")), null,
          Map.of(key, List.of(Map.of("imdb", ref.imdbId()))));
    } catch (IOException ex) {
      System.err.println("Trackers (MDBList): watchlist push failed (" + ex.getMessage() + ")");
    }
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
        if (internalId != null) synchronized (this) { mediaTrackerIds.put(imdb, internalId); }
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
    String base = get("mediatracker.url");
    String tok = get("mediatracker.token");
    for (Trakt.Ref ref : refs) {
      try {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mediaType", "movie".equals(ref.type()) ? "movie" : "tv");
        body.put("id", Map.of("imdbId", ref.imdbId()));
        if ("episode".equals(ref.type())) {
          body.put("seasonNumber", (long) ref.season());
          body.put("episodeNumber", (long) ref.episode());
        }
        send("PUT", base + "/api/seen/by-external-id?token=" + enc(tok), null, body);
      } catch (IOException ex) {
        System.err.println("Trackers (MediaTracker): seen push failed (" + ex.getMessage() + ")");
      }
    }
  }

  private void mediaTrackerPushWatchlist(Trakt.Ref ref, boolean add) {
    if (!mediaTrackerConnected() || !bool("mediatracker.watchlist", true)) return;
    Long internalId;
    synchronized (this) { internalId = mediaTrackerIds.get(ref.imdbId()); }
    if (internalId == null) return;
    try {
      String base = get("mediatracker.url");
      String tok = get("mediatracker.token");
      String url = base + "/api/watchlist?mediaItemId=" + internalId + "&token=" + enc(tok);
      send(add ? "PUT" : "DELETE", url, null, add ? Map.of("mediaItemId", internalId) : null);
    } catch (IOException ex) {
      System.err.println("Trackers (MediaTracker): watchlist push failed (" + ex.getMessage() + ")");
    }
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

  private void syncRyot(Set<String> watched, Map<String, Trakt.HistoryEntry> history) throws IOException {
    String srv = get("ryot.url");
    String tok = get("ryot.token");
    if (srv.isEmpty() || tok.isEmpty()) return;
    Map<String, String> headers = Map.of("Authorization", "Bearer " + tok);
    String query = "query($lot: MediaLot!) { userMetadataList(input: { lot: $lot, filter: { general: COMPLETED } }) { response { items } } }";
    for (String lot : List.of("MOVIE", "SHOW")) {
      Resp r = send("POST", srv + "/backend/graphql", headers,
          Map.of("query", query, "variables", Map.of("lot", lot)));
      if (r.status() / 100 != 2) continue;
      Map<String, Object> root = Json.obj(r.json());
      Map<String, Object> data = root == null ? null : Json.obj(root.get("data"));
      Map<String, Object> uml = data == null ? null : Json.obj(data.get("userMetadataList"));
      Map<String, Object> resp = uml == null ? null : Json.obj(uml.get("response"));
      List<Object> items = resp == null ? null : Json.arr(resp.get("items"));
      if (items == null) continue;
      boolean series = "SHOW".equals(lot);
      for (Object o : items) {
        if (o instanceof String id && id.matches("tt\\d+")) {
          watched.add(id);
          mergeHistory(history, new Trakt.HistoryEntry(id, series, id, 0, 0L, 1));
        } else if (o instanceof Map<?, ?>) {
          Map<String, Object> m = Json.obj(o);
          String id = extractImdbFlexible(m);
          if (id != null) {
            watched.add(id);
            String title = firstNonBlank(Json.str(m, "title"), id);
            int year = parseYear(m.get("publishYear"), m.get("year"));
            mergeHistory(history, new Trakt.HistoryEntry(id, series, title, year, 0L, 1));
          }
        }
      }
    }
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
      if (!letterboxdImdbCache.containsKey(cacheKey(title, year))) lookups++;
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
          historyItems.removeIf(h -> h.imdbId().equals(imdb));
          historyItems.add(entry);
        }
      }
    }
    synchronized (this) {
      historyItems.sort((a, b) -> Long.compare(b.lastWatchedAt(), a.lastWatchedAt()));
      saveState();
    }
    return imported;
  }

  private String resolveMovieImdb(String title, int year, boolean allowNetwork) {
    String key = cacheKey(title, year);
    synchronized (this) {
      String cached = letterboxdImdbCache.get(key);
      if (cached != null) return cached.isEmpty() ? null : cached;
    }
    // Check MediaCatalog.KNOWN first (free & instant)
    for (MediaCatalog.MediaCard c : MediaCatalog.KNOWN.values()) {
      if ("Movie".equalsIgnoreCase(c.type()) && c.title().equalsIgnoreCase(title)
          && (year == 0 || c.year() == 0 || Math.abs(c.year() - year) <= 1)) {
        synchronized (this) { letterboxdImdbCache.put(key, c.id()); }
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
      synchronized (this) { letterboxdImdbCache.put(key, id); }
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

  private void sendWebhook(String label, String url, String bearer, boolean jsonFormat,
                           String action, String imdbId, boolean series, String title,
                           Integer season, Integer episode, double progress) {
    if (url == null || url.isBlank() || imdbId == null || !imdbId.matches("tt\\d+")) return;
    Map<String, Object> payload = jsonFormat
        ? genericJsonPayload(action, imdbId, series, title, season, episode, progress)
        : jellyfinWebhookPayload(action, imdbId, series, title, season, episode, progress);
    Map<String, String> headers = bearer != null && !bearer.isBlank()
        ? Map.of("Authorization", "Bearer " + bearer) : Map.of();
    try {
      Resp r = send("POST", url, headers, payload);
      if (r.status() / 100 != 2) {
        System.err.println("Trackers (" + label + "): webhook returned HTTP " + r.status());
      }
    } catch (IOException ex) {
      System.err.println("Trackers (" + label + "): webhook failed (" + ex.getMessage() + ")");
    }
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

    List<Trakt.HistoryEntry> list = new ArrayList<>(history.values());
    list.sort((a, b) -> Long.compare(b.lastWatchedAt(), a.lastWatchedAt()));
    synchronized (this) {
      if (!ok.isEmpty() || !anyConnected()) {
        historyItems.clear();
        historyItems.addAll(list);
      }
      lastSync = System.currentTimeMillis();
      saveState();
    }
    String warn = problems.isEmpty() ? null : "Tracker sync issues: " + String.join(", ", problems);
    return new SyncResult(watched, list, watchlist, ok, warn);
  }

  void scrobbleAll(String action, PlayerOverlay.Media m, double progress) {
    if (m == null || m.imdbId() == null || !m.imdbId().matches("tt\\d+")) return;
    simklScrobble(action, m, progress);
    String title = m.title() != null ? m.title() : m.imdbId();
    if ("stop".equals(action) && progress >= 80.0) {
      Trakt.Ref ref = m.isEpisode() && m.season() != null && m.episode() != null
          ? Trakt.Ref.episode(m.imdbId(), m.season(), m.episode())
          : m.isEpisode() ? null : Trakt.Ref.movie(m.imdbId());
      if (ref != null) {
        mdblistPushHistory(List.of(ref), true);
        mediaTrackerPushHistory(List.of(ref), true);
      }
    }
    if (ryotConnected() && !get("ryot.webhookUrl").isEmpty()) {
      sendWebhook("Ryot", get("ryot.webhookUrl"), null, false, action,
          m.imdbId(), m.isEpisode(), title, m.season(), m.episode(), progress);
    }
    if (yamtrackConnected()) {
      sendWebhook("Yamtrack", get("yamtrack.webhookUrl"), null, false, action,
          m.imdbId(), m.isEpisode(), title, m.season(), m.episode(), progress);
    }
    if (webhookConnected()) {
      sendWebhook("Webhook", get("webhook.url"), get("webhook.token"),
          "json".equalsIgnoreCase(get("webhook.format")), action,
          m.imdbId(), m.isEpisode(), title, m.season(), m.episode(), progress);
    }
  }

  void historyAll(Collection<Trakt.Ref> refs, boolean add, String titleHint) {
    if (refs == null || refs.isEmpty()) return;
    simklPushHistory(refs, add);
    mdblistPushHistory(refs, add);
    mediaTrackerPushHistory(refs, add);
    if (add) {
      for (Trakt.Ref ref : refs) {
        boolean isEp = "episode".equals(ref.type());
        String t = titleHint != null && !titleHint.isBlank() ? titleHint : ref.imdbId();
        Integer s = isEp ? ref.season() : null;
        Integer e = isEp ? ref.episode() : null;
        if (ryotConnected() && !get("ryot.webhookUrl").isEmpty()) {
          sendWebhook("Ryot", get("ryot.webhookUrl"), null, false, "stop", ref.imdbId(), isEp, t, s, e, 100.0);
        }
        if (yamtrackConnected()) {
          sendWebhook("Yamtrack", get("yamtrack.webhookUrl"), null, false, "stop", ref.imdbId(), isEp, t, s, e, 100.0);
        }
        if (webhookConnected()) {
          sendWebhook("Webhook", get("webhook.url"), get("webhook.token"),
              "json".equalsIgnoreCase(get("webhook.format")), "stop", ref.imdbId(), isEp, t, s, e, 100.0);
        }
      }
    }
  }

  void watchlistAll(Trakt.Ref ref, boolean add) {
    if (ref == null || ref.imdbId() == null || !ref.imdbId().matches("tt\\d+")) return;
    simklPushWatchlist(ref, add);
    mdblistPushWatchlist(ref, add);
    mediaTrackerPushWatchlist(ref, add);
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
    if (!Files.exists(configFile)) return;
    try (InputStream in = Files.newInputStream(configFile)) {
      cfg.load(in);
    } catch (IOException ex) {
      System.err.println("Trackers: couldn't read config (" + ex.getClass().getSimpleName() + ")");
    }
  }

  private synchronized void saveConfig() throws IOException {
    Path dir = configFile.toAbsolutePath().getParent();
    Files.createDirectories(dir);
    Path tmp;
    try {
      tmp = Files.createTempFile(dir, ".trackers-", ".tmp",
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    } catch (UnsupportedOperationException e) {
      tmp = Files.createTempFile(dir, ".trackers-", ".tmp");
    }
    try {
      try (OutputStream out = Files.newOutputStream(tmp)) {
        cfg.store(out, "CosmiStream watch trackers (contains API keys/tokens; keep private)");
      }
      Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      try {
        Files.setPosixFilePermissions(configFile, PosixFilePermissions.fromString("rw-------"));
      } catch (UnsupportedOperationException ignored) {}
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  private synchronized void loadState() {
    if (!Files.exists(stateFile)) return;
    try {
      Map<String, Object> m = Json.obj(Json.parse(Files.readString(stateFile, StandardCharsets.UTF_8)));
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
          historyItems.add(new Trakt.HistoryEntry(id, Boolean.TRUE.equals(h.get("series")),
              title == null || title.isBlank() ? id : title,
              yr == null ? 0 : yr.intValue(), at == null ? 0 : at, eps == null ? 0 : eps.intValue()));
        }
      }
      Map<String, Object> lb = Json.obj(m.get("lbCache"));
      if (lb != null) {
        for (Map.Entry<String, Object> e : lb.entrySet()) {
          if (e.getValue() instanceof String s) letterboxdImdbCache.put(e.getKey(), s);
        }
      }
      Long ls = Json.num(m, "lastSync");
      lastSync = ls == null ? 0 : ls;
    } catch (IOException | Json.ParseException ex) {
      System.err.println("Trackers: couldn't read state (" + ex.getMessage() + ")");
    }
  }

  private synchronized void saveState() {
    Map<String, Object> m = new LinkedHashMap<>();
    List<Object> hi = new ArrayList<>();
    for (Trakt.HistoryEntry h : historyItems) {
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
    if (!letterboxdImdbCache.isEmpty()) m.put("lbCache", new LinkedHashMap<String, Object>(letterboxdImdbCache));
    m.put("lastSync", lastSync);
    try {
      Files.createDirectories(stateFile.toAbsolutePath().getParent());
      Path tmp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
      Files.writeString(tmp, Json.write(m), StandardCharsets.UTF_8);
      Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException ex) {
      System.err.println("Trackers: couldn't save state (" + ex.getClass().getSimpleName() + ")");
    }
  }
}
