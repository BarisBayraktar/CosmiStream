package app.cosmistream;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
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
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Trakt.tv client: OAuth 2.0 authorization code + PKCE (S256, public client: no secret anywhere) with a loopback
 * redirect (or the out-of-band code as fallback), token refresh / revoke, scrobbling, watched history, watchlist sync
 * and resume points. Tokens (and the optional own API app) live in an owner-only file in the config dir; writes that
 * fail offline go to a small persisted queue that is replayed on the next successful sync.
 * <p>
 * Every method that talks to Trakt blocks; callers run them off the EDT ({@link #IO} is a single ordered thread).
 */
final class Trakt {
  /** API base; -DTRAKT_API_URL / env can point at Trakt's staging API (https only, or a loopback mock). */
  static final String API = apiBase();
  /**
   * The registered redirect: a static https bounce page (Trakt production apps only accept https redirects on the
   * owner's domain). For a state starting with "d." it forwards the browser to the loopback listener below, and it
   * always shows the code with a copy button as the paste fallback. Used verbatim (trailing slash) in the authorize
   * request, the code exchange and refreshes.
   */
  static final String REDIRECT_URI = "https://barisbayraktar.codefloe.page/cosmistream/trakt/callback/";
  /** Where the bounce page forwards the browser (fixed port / path). */
  static final int LOOPBACK_PORT = 53682;
  /** CosmiStream's public PKCE client id (public by design: PKCE apps have no secret). */
  static final String DEFAULT_CLIENT_ID = "29ptKY0HRLr8MqeK7j8JAIa1YKGjzVIvrUcIx-SnCmQ";
  static final String AUTHORIZE_URL = "https://trakt.tv/oauth/authorize";
  static final String APPS_URL = "https://trakt.tv/oauth/applications";
  private static final int QUEUE_MAX = 200;
  private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;

  /** One ordered worker for authenticated Trakt sync/scrobble traffic (keeps start / pause / stop order). */
  static final ExecutorService IO = worker("cosmistream-trakt", r -> {
    Trakt t = Trakt.app;
    return t == null ? r : t.pin(r);
  });

  /** Parallel worker pool for public read-only Trakt metadata (cast, videos, comments, related, person info). */
  static final ExecutorService META_IO = Executors.newFixedThreadPool(4, r -> {
    Thread t = new Thread(r, "cosmistream-trakt-meta");
    t.setDaemon(true);
    return t;
  });

  /** Trakt answered with an error (message is user-presentable). */
  static final class TraktException extends IOException {
    final int status;

    TraktException(int status, String msg) {
      super(msg);
      this.status = status;
    }
  }

  /** {@code source}: "own" (Settings), "env" (TRAKT_CLIENT_ID) or "default". */
  record Credentials(String clientId, String source) {
    boolean usable() { return clientId != null && !clientId.isBlank(); }
    boolean own() { return "own".equals(source); }
  }

  /** One authorization attempt: PKCE verifier / S256 challenge, anti-CSRF state and the redirect it uses. */
  record Pkce(String verifier, String challenge, String state, String redirectUri) {}

  /** A title or episode: {@code type} "movie", "show" or "episode" (episode = show id + season + number). */
  record Ref(String type, String imdbId, int season, int episode) {
    static Ref movie(String id) { return new Ref("movie", id, 0, 0); }
    static Ref show(String id) { return new Ref("show", id, 0, 0); }
    static Ref episode(String showId, int s, int e) { return new Ref("episode", showId, s, e); }
    /** The app's watched key: "tt1" for titles, "tt1:2:3" for episodes. */
    String key() { return "episode".equals(type) ? imdbId + ":" + season + ":" + episode : imdbId; }
  }

  /** A resume point or next episode for the Home "Up next (Trakt)" row. */
  record UpNext(String imdbId, boolean series, int season, int episode, String title, double progress, long at) {}

  /** A movie or show from the user's watched history, with title/year/timestamp for instant Library display. */
  record HistoryEntry(String imdbId, boolean series, String title, int year, long lastWatchedAt, int watchedEpisodes) {}

  /** What a full sync found. Watchlist changes are already merged three-way (see {@link #syncWatchlist}). */
  record SyncResult(Set<String> watched, List<HistoryEntry> history, Set<String> libraryAdd, Set<String> libraryRemove,
                    List<UpNext> upNext, String user, String warning, Object profile) {}

  /**
   * One profile's files and state. A task on {@link #IO} keeps the session of the profile it was queued for, so a
   * profile switch can't send its writes with another profile's account or save them into that profile's files.
   */
  private static final class Session {
    final Trakt owner;
    final Path accountFile;
    final Path stateFile;
    final Properties account = new Properties();
    /** Watchlist ids seen both on Trakt and in the Library at the last sync (three-way merge base). */
    final Set<String> watchlistSnapshot = new LinkedHashSet<>();
    /** Ids the last sync asked the app to add; they join the base only once the Library really has them. */
    final Set<String> pendingAdds = new LinkedHashSet<>();
    boolean haveSnapshot;
    final List<Map<String, Object>> queue = new ArrayList<>();
    final List<UpNext> upNext = new ArrayList<>();
    final List<HistoryEntry> historyItems = new ArrayList<>();
    volatile long lastSync;
    final AtomicInteger tasks = new AtomicInteger();

    Session(Trakt owner, Path accountFile, Path stateFile) {
      this.owner = owner;
      this.accountFile = accountFile;
      this.stateFile = stateFile;
    }
  }

  private static final ThreadLocal<Session> PINNED = new ThreadLocal<>();
  private static volatile Trakt app;
  private final Path configDir;
  private String profileKey;
  private volatile Session current;
  private final Map<String, Session> sessions = new HashMap<>();
  private final Map<String, String> types = new java.util.concurrent.ConcurrentHashMap<>();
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

  private Runnable pin(Runnable task) {
    Session session = current;
    session.tasks.incrementAndGet();
    return () -> {
      PINNED.set(session);
      try {
        task.run();
      } finally {
        PINNED.remove();
        session.tasks.decrementAndGet();
      }
    };
  }

  /** A single ordered worker whose tasks are wrapped by {@code wrap} when they are queued. */
  static ExecutorService worker(String name, UnaryOperator<Runnable> wrap) {
    return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), r -> {
      Thread t = new Thread(r, name);
      t.setDaemon(true);
      return t;
    }) {
      @Override public void execute(Runnable r) { super.execute(wrap.apply(r)); }
    };
  }

  Trakt(Path configDir) {
    this.configDir = configDir;
    this.current = new Session(this, configDir.resolve("trakt.properties"), configDir.resolve("trakt_state.json"));
    app = this;
    loadAccount();
    loadState();
  }

  /**
   * Each profile has its own Trakt sign-in, watchlist merge base, offline queue, Up next and history. Switches to
   * {@code key}'s files (the old shared files move to the {@code legacyOwner} profile once) and reloads.
   */
  synchronized void profileMoved(String oldKey, String newKey) {
    sessions.remove(oldKey);
    if (!oldKey.equals(profileKey)) return;
    profileKey = null;
    if (newKey != null) useProfile(newKey, false);
  }

  synchronized void useProfile(String key, boolean legacyOwner) {
    if (key == null || key.equals(profileKey)) return;
    Path acc = configDir.resolve("trakt-" + key + ".properties");
    Path st = configDir.resolve("trakt_state-" + key + ".json");
    adoptLegacyFile(configDir.resolve("trakt.properties"), acc, legacyOwner);
    adoptLegacyFile(configDir.resolve("trakt_state.json"), st, legacyOwner);
    profileKey = key;
    Session known = sessions.get(key);
    if (known != null && known.tasks.get() > 0) { // still in use: keep the one object that owns these files
      current = known;
      return;
    }
    current = new Session(this, acc, st);
    sessions.put(key, current);
    loadAccount();
    loadState();
  }

  /**
   * Moves the pre-profile file {@code legacy} to {@code target} when this profile is its owner and has none yet,
   * so the account that existed before per-profile sign-ins stays with exactly one profile.
   */
  static void adoptLegacyFile(Path legacy, Path target, boolean owner) {
    if (!owner || !Files.exists(legacy) || Files.exists(target)) return;
    try {
      Files.move(legacy, target, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException ex) {
      try {
        Files.move(legacy, target);
      } catch (IOException ignored) {
        // keep using the shared file name next time
      }
    }
  }


  // =====================================================================================================
  // Credentials & account
  // =====================================================================================================

  /** The user's own API app (Settings) if set, else TRAKT_CLIENT_ID / TRAKT_CLIENT_SECRET (env or -D). */
  synchronized Credentials credentials() {
    String id = s().account.getProperty("own.clientId", "");
    if (!id.isBlank()) return new Credentials(id.trim(), "own");
    String env = setting("TRAKT_CLIENT_ID");
    if (!env.isBlank()) return new Credentials(env, "env");
    return new Credentials(DEFAULT_CLIENT_ID, "default");
  }

  private static String apiBase() {
    String v = setting("TRAKT_API_URL");
    if (v.startsWith("https://") || v.matches("http://(127\\.0\\.0\\.1|localhost)(:\\d+)?(/.*)?")) {
      return v.endsWith("/") ? v.substring(0, v.length() - 1) : v;
    }
    return "https://api.trakt.tv";
  }

  private static String setting(String name) {
    String v = System.getProperty(name);
    if (v == null || v.isBlank()) v = System.getenv(name);
    return v == null ? "" : v.trim();
  }

  synchronized boolean hasOwnApp() { return !s().account.getProperty("own.clientId", "").isBlank(); }

  synchronized String ownClientId() { return s().account.getProperty("own.clientId", ""); }

  /** Saves (or with a blank id, clears) the user's own PKCE app. Changing it signs out (tokens belong to the app). */
  synchronized void setOwnApp(String clientId) throws IOException {
    String id = clientId == null ? "" : clientId.trim();
    if (!id.equals(s().account.getProperty("own.clientId", ""))) clearTokens();
    s().account.remove("own.clientSecret"); // older builds stored one; PKCE needs none
    if (id.isEmpty()) s().account.remove("own.clientId"); else s().account.setProperty("own.clientId", id);
    saveAccount();
  }

  synchronized boolean signedIn() { return !s().account.getProperty("access_token", "").isBlank(); }

  synchronized String username() { return s().account.getProperty("user", ""); }

  long lastSync() { return s().lastSync; }

  synchronized List<UpNext> upNext() { return new ArrayList<>(s().upNext); }

  synchronized List<HistoryEntry> historyItems() { return new ArrayList<>(s().historyItems); }

  synchronized int queued() { return s().queue.size(); }

  private void clearTokens() {
    for (String k : List.of("access_token", "refresh_token", "expires_at", "user", "redirect_uri")) s().account.remove(k);
  }

  // =====================================================================================================
  // OAuth authorization code + PKCE
  // =====================================================================================================

  /** A fresh verifier (64 random bytes, base64url), its S256 challenge and a random "d.…" state. */
  static Pkce newPkce() {
    java.security.SecureRandom rnd = new java.security.SecureRandom();
    byte[] v = new byte[64];
    rnd.nextBytes(v);
    byte[] st = new byte[24];
    rnd.nextBytes(st);
    java.util.Base64.Encoder b64 = java.util.Base64.getUrlEncoder().withoutPadding();
    String verifier = b64.encodeToString(v);
    return new Pkce(verifier, challengeOf(verifier), "d." + b64.encodeToString(st), REDIRECT_URI);
  }

  static String challengeOf(String verifier) {
    try {
      byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
      return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(d);
    } catch (java.security.NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  /** The trakt.tv authorize page for {@code p}. */
  String authorizeUrl(Pkce p) {
    return AUTHORIZE_URL + "?response_type=code&client_id=" + enc(credentials().clientId())
        + "&redirect_uri=" + enc(p.redirectUri()) + "&state=" + enc(p.state())
        + "&code_challenge=" + enc(p.challenge()) + "&code_challenge_method=S256";
  }

  private static String enc(String s) { return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8); }

  /** Exchanges an authorization code (with the verifier) for tokens and stores them. */
  void exchangeCode(String code, Pkce p) throws IOException {
    if (code == null || code.isBlank()) throw new TraktException(0, "No authorization code");
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code.trim());
    body.put("client_id", credentials().clientId());
    body.put("redirect_uri", p.redirectUri());
    body.put("code_verifier", p.verifier());
    body.put("grant_type", "authorization_code");
    Resp r = send("POST", "/oauth/token", body, false, true);
    if (r.status() != 200) {
      String msg = "Trakt refused the code (HTTP " + r.status() + ")";
      try {
        String d = Json.str(Json.obj(r.json()), "error_description");
        if (d != null && !d.isBlank()) msg = "Trakt: " + d;
      } catch (IOException ignored) {
        // keep the generic message
      }
      throw new TraktException(r.status(), msg);
    }
    synchronized (this) { s().account.setProperty("redirect_uri", p.redirectUri()); }
    storeTokens(Json.obj(r.json()));
    synchronized (this) { // this may be another account: its watchlist must not be merged against the old base
      forgetSnapshot();
      saveState();
    }
    fetchUser();
  }

  /**
   * One-shot loopback receiver for the redirect on 127.0.0.1:{@value #LOOPBACK_PORT}/callback (plain ServerSocket:
   * the packaged runtime has no jdk.httpserver). {@link #open} fails when the port is busy (use the OOB fallback).
   */
  static final class Loopback implements java.io.Closeable {
    private final java.net.ServerSocket server;
    private volatile boolean closed;

    private Loopback(java.net.ServerSocket server) { this.server = server; }

    static Loopback open() throws IOException {
      java.net.ServerSocket ss = new java.net.ServerSocket();
      try {
        ss.bind(new java.net.InetSocketAddress(java.net.InetAddress.getByName("127.0.0.1"), LOOPBACK_PORT), 4);
        ss.setSoTimeout(1000);
      } catch (IOException ex) {
        ss.close();
        throw ex;
      }
      return new Loopback(ss);
    }

    /**
     * Waits for {@code /callback} with the expected state (other requests get a 404) and returns the code; throws
     * when Trakt reports an error, the state doesn't match, the wait is cancelled or {@code timeoutMs} passes.
     */
    String awaitCode(String expectedState, long timeoutMs) throws IOException {
      long deadline = System.currentTimeMillis() + timeoutMs;
      while (!closed && System.currentTimeMillis() < deadline) {
        java.net.Socket sock;
        try {
          sock = server.accept();
        } catch (java.net.SocketTimeoutException ex) {
          continue;
        } catch (IOException ex) {
          if (closed) break;
          throw ex;
        }
        try (sock) {
          sock.setSoTimeout(5000);
          String target = readRequestTarget(sock.getInputStream());
          if (target == null || !target.startsWith("/callback")) {
            respond(sock, 404, "Not found");
            continue;
          }
          Map<String, String> q = query(target);
          if (q.containsKey("error")) {
            respond(sock, 200, "Sign-in was cancelled. You can close this tab and return to CosmiStream.");
            throw new TraktException(0, "Trakt: " + q.getOrDefault("error_description", q.get("error")));
          }
          if (!expectedState.equals(q.get("state")) || q.get("code") == null) {
            respond(sock, 400, "This sign-in link doesn't match the one CosmiStream opened. Please try again.");
            continue; // keep waiting for the real redirect
          }
          try {
            respond(sock, 200, "Signed in to Trakt. You can close this tab and return to CosmiStream.");
          } catch (IOException ignored) {
            // the code arrived; only the goodbye page didn't
          }
          return q.get("code");
        } catch (TraktException ex) {
          throw ex;
        } catch (IOException ex) {
          // e.g. a browser preconnect that never sends a request: keep waiting for the real callback
        }
      }
      throw new TraktException(0, closed ? "Sign-in cancelled" : "Timed out waiting for the browser");
    }

    private static String readRequestTarget(InputStream in) throws IOException {
      StringBuilder line = new StringBuilder();
      int total = 0;
      String first = null;
      int c;
      while ((c = in.read()) != -1 && total++ < 16_384) {
        if (c == '\n') {
          String l = line.toString().trim();
          if (first == null) first = l;
          else if (l.isEmpty()) break;
          line.setLength(0);
        } else {
          line.append((char) c);
        }
      }
      if (first == null) return null;
      String[] parts = first.split(" ");
      return parts.length >= 2 && "GET".equals(parts[0]) ? parts[1] : null;
    }

    private static Map<String, String> query(String target) {
      Map<String, String> out = new LinkedHashMap<>();
      int qi = target.indexOf('?');
      if (qi < 0) return out;
      for (String kv : target.substring(qi + 1).split("&")) {
        int eq = kv.indexOf('=');
        if (eq <= 0) continue;
        out.put(java.net.URLDecoder.decode(kv.substring(0, eq), StandardCharsets.UTF_8),
            java.net.URLDecoder.decode(kv.substring(eq + 1), StandardCharsets.UTF_8));
      }
      return out;
    }

    private static void respond(java.net.Socket sock, int status, String message) throws IOException {
      String html = "<!doctype html><html><head><meta charset=\"utf-8\"><title>CosmiStream</title></head>"
          + "<body style=\"font-family:sans-serif;background:#0b0d17;color:#f2ead3;display:flex;align-items:center;"
          + "justify-content:center;height:90vh\"><p style=\"font-size:20px\">" + message + "</p></body></html>";
      byte[] b = html.getBytes(StandardCharsets.UTF_8);
      String head = "HTTP/1.1 " + status + (status == 200 ? " OK" : status == 404 ? " Not Found" : " Bad Request")
          + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length
          + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
      OutputStream out = sock.getOutputStream();
      out.write(head.getBytes(StandardCharsets.US_ASCII));
      out.write(b);
      out.flush();
    }

    @Override public void close() {
      closed = true;
      try {
        server.close();
      } catch (IOException ignored) {
        // already closed
      }
    }
  }

  private void fetchUser() {
    try {
      Map<String, Object> s = Json.obj(call("GET", "/users/settings", null).json());
      Map<String, Object> u = s == null ? null : Json.obj(s.get("user"));
      String name = Json.str(u, "username");
      if (name != null) {
        synchronized (this) {
          s().account.setProperty("user", name);
          saveAccountQuietly();
        }
      }
    } catch (IOException ignored) {
      // the name is cosmetic
    }
  }

  private synchronized void storeTokens(Map<String, Object> t) throws IOException {
    String access = Json.str(t, "access_token");
    String refresh = Json.str(t, "refresh_token");
    if (access == null || access.isBlank()) throw new TraktException(0, "Trakt sent no access token");
    Long created = Json.num(t, "created_at");
    Long expires = Json.num(t, "expires_in");
    long start = created != null ? created : Instant.now().getEpochSecond();
    s().account.setProperty("access_token", access);
    if (refresh != null) s().account.setProperty("refresh_token", refresh);
    s().account.setProperty("expires_at", String.valueOf(start + (expires != null ? expires : 86_400)));
    saveAccount();
  }

  /** Refreshes the access token; false when there is nothing to refresh with or Trakt refused (signed out). */
  private boolean refresh() throws IOException {
    Credentials c = credentials();
    String rt;
    synchronized (this) { rt = s().account.getProperty("refresh_token", ""); }
    if (rt.isBlank() || !c.usable()) return false;
    Map<String, Object> body = new LinkedHashMap<>();
    String redirect;
    synchronized (this) { redirect = s().account.getProperty("redirect_uri", REDIRECT_URI); }
    body.put("refresh_token", rt);
    body.put("client_id", c.clientId());
    body.put("redirect_uri", redirect);
    body.put("grant_type", "refresh_token");
    Resp r = send("POST", "/oauth/token", body, false, true);
    if (r.status() == 200) {
      storeTokens(Json.obj(r.json()));
      return true;
    }
    if (retryable(r.status())) throw new TraktException(r.status(), "Trakt answered HTTP " + r.status());
    if (r.status() == 400 || r.status() == 401) {
      synchronized (this) {
        clearTokens();
        saveAccount();
      }
    }
    return false;
  }

  /** Revokes the token on Trakt (best effort) and forgets it locally. */
  void signOut() {
    Credentials c = credentials();
    String token;
    synchronized (this) { token = s().account.getProperty("access_token", ""); }
    if (!token.isBlank() && c.usable()) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("token", token);
      body.put("client_id", c.clientId());
      try {
        send("POST", "/oauth/revoke", body, false, true);
      } catch (IOException ex) {
        System.err.println("Trakt: revoke failed (" + ex.getMessage() + "); forgetting the token anyway");
      }
    }
    synchronized (this) {
      clearTokens();
      s().queue.clear();
      s().upNext.clear();
      s().historyItems.clear();
      forgetSnapshot();
      saveAccountQuietly();
      saveState();
    }
  }

  private synchronized void forgetSnapshot() {
    s().watchlistSnapshot.clear();
    s().pendingAdds.clear();
    s().haveSnapshot = false;
  }

  // =====================================================================================================
  // HTTP
  // =====================================================================================================

  record Resp(int status, String body, Map<String, List<String>> headers) {
    Object json() throws IOException {
      if (body == null || body.isBlank()) return null;
      try {
        return Json.parse(body, StremioAddons.MAX_BYTES);
      } catch (Json.ParseException ex) {
        throw new IOException("Invalid answer from Trakt");
      }
    }
  }

  /** Authenticated API call: refreshes once on 401 (or near expiry), waits out 429 Retry-After once. */
  Resp call(String method, String path, Object body) throws IOException {
    if (!signedIn()) throw new TraktException(401, "Not signed in to Trakt");
    long expiresAt;
    synchronized (this) { expiresAt = parseLong(s().account.getProperty("expires_at", "0")); }
    if (expiresAt > 0 && expiresAt - Instant.now().getEpochSecond() < 3600) {
      try {
        refresh();
      } catch (TraktException ignored) {
        // the current token may still work; a 401 below refreshes again
      }
    }
    Resp r = send(method, path, body, true, true);
    if (r.status() == 401 && refresh()) r = send(method, path, body, true, true);
    if (r.status() == 429) {
      long wait = retryAfter(r);
      if (wait <= 30) {
        sleep(wait * 1000);
        r = send(method, path, body, true, true);
      }
    }
    if (r.status() == 401) throw new TraktException(401, "Trakt sign-in expired; sign in again");
    if (r.status() / 100 != 2) throw new TraktException(r.status(), "Trakt answered HTTP " + r.status());
    return r;
  }

  private static long retryAfter(Resp r) {
    for (Map.Entry<String, List<String>> e : r.headers().entrySet()) {
      if (e.getKey() != null && e.getKey().equalsIgnoreCase("retry-after") && !e.getValue().isEmpty()) {
        return Math.max(1, parseLong(e.getValue().get(0).trim()));
      }
    }
    return 2;
  }

  private static int headerInt(Resp r, String name, int fallback) {
    for (Map.Entry<String, List<String>> e : r.headers().entrySet()) {
      if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
        int v = (int) parseLong(e.getValue().get(0).trim());
        if (v > 0) return v;
      }
    }
    return fallback;
  }

  /** Fetches all pages of a paginated Trakt GET endpoint (using X-Pagination-Page-Count). */
  private List<Object> callPaginated(String path, int limit) throws IOException {
    List<Object> all = new ArrayList<>();
    String sep = path.contains("?") ? "&" : "?";
    int page = 1;
    int pageCount = 1;
    while (page <= pageCount && page <= 100) {
      Resp r = call("GET", path + sep + "page=" + page + "&limit=" + limit, null);
      List<Object> items = Json.arr(r.json());
      if (items == null) throw new IOException("Invalid answer from Trakt"); // not an empty list: a merge would delete
      if (items.isEmpty()) break;
      all.addAll(items);
      pageCount = headerInt(r, "x-pagination-page-count", 1);
      page++;
    }
    return all;
  }

  /** @param lenient return non-2xx answers instead of throwing */
  private Resp send(String method, String path, Object body, boolean auth, boolean lenient) throws IOException {
    Credentials c = credentials();
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(API + path))
        .timeout(Duration.ofSeconds(25))
        .header("Content-Type", "application/json")
        .header("Accept", "application/json")
        .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION)
        .header("trakt-api-version", "2");
    if (!c.clientId().isBlank()) b.header("trakt-api-key", c.clientId());
    if (auth) {
      String token;
      synchronized (this) { token = s().account.getProperty("access_token", ""); }
      b.header("Authorization", "Bearer " + token);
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
      resp = HttpBodies.text(http, b.build(), MAX_RESPONSE_BYTES, Duration.ofSeconds(60));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
    Resp r = new Resp(resp.statusCode(), resp.body(), resp.headers().map());
    if (!lenient && r.status() / 100 != 2) {
      String msg = "Trakt answered HTTP " + r.status();
      try {
        Map<String, Object> err = Json.obj(r.json());
        String d = Json.str(err, "error_description");
        if (d != null && !d.isBlank()) msg = "Trakt: " + d;
      } catch (IOException ignored) {
        // plain-text error
      }
      throw new TraktException(r.status(), msg);
    }
    return r;
  }

  // =====================================================================================================
  // Bodies
  // =====================================================================================================

  private static Map<String, Object> ids(String imdb) {
    Map<String, Object> ids = new LinkedHashMap<>();
    ids.put("imdb", imdb);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("ids", ids);
    return m;
  }

  /** {@code {"movies":[…],"shows":[…]}} for history / watchlist writes (episodes nest under their show). */
  static Map<String, Object> itemsBody(Collection<Ref> refs) {
    List<Object> movies = new ArrayList<>();
    Map<String, Map<String, Object>> shows = new LinkedHashMap<>();
    for (Ref r : refs) {
      switch (r.type()) {
        case "movie" -> movies.add(ids(r.imdbId()));
        case "show" -> shows.computeIfAbsent(r.imdbId(), k -> ids(k));
        case "episode" -> {
          Map<String, Object> show = shows.computeIfAbsent(r.imdbId(), k -> ids(k));
          @SuppressWarnings("unchecked")
          List<Object> seasons = (List<Object>) show.computeIfAbsent("seasons", k -> new ArrayList<>());
          Map<String, Object> season = null;
          for (Object o : seasons) {
            Map<String, Object> so = Json.obj(o);
            if (so != null && Long.valueOf(r.season()).equals(Json.num(so, "number"))) season = so;
          }
          if (season == null) {
            season = new LinkedHashMap<>();
            season.put("number", (long) r.season());
            season.put("episodes", new ArrayList<>());
            seasons.add(season);
          }
          Map<String, Object> ep = new LinkedHashMap<>();
          ep.put("number", (long) r.episode());
          Json.arr(season.get("episodes")).add(ep);
        }
        default -> { }
      }
    }
    Map<String, Object> body = new LinkedHashMap<>();
    if (!movies.isEmpty()) body.put("movies", movies);
    if (!shows.isEmpty()) body.put("shows", new ArrayList<>(shows.values()));
    return body;
  }

  /** Scrobble body for what the player is showing, or null when it has no usable IMDb id. */
  static Map<String, Object> scrobbleBody(PlayerOverlay.Media m, double progress) {
    if (m == null) return null;
    Map<String, Object> body = new LinkedHashMap<>();
    boolean idOk = m.imdbId() != null && m.imdbId().matches("tt\\d+");
    if (m.isEpisode()) {
      if (idOk && m.season() != null && m.episode() != null) {
        body.put("show", ids(m.imdbId()));
        Map<String, Object> ep = new LinkedHashMap<>();
        ep.put("season", (long) m.season());
        ep.put("number", (long) m.episode());
        body.put("episode", ep);
      } else if (m.episodeImdbId() != null && m.episodeImdbId().matches("tt\\d+")) {
        body.put("episode", ids(m.episodeImdbId()));
      } else {
        return null;
      }
    } else if (idOk) {
      body.put("movie", ids(m.imdbId()));
    } else {
      return null;
    }
    body.put("progress", Math.round(Math.max(0, Math.min(100, progress)) * 100) / 100.0);
    body.put("app_version", AutoUpdateClient.CURRENT_VERSION);
    return body;
  }

  // =====================================================================================================
  // Writes (queued when offline)
  // =====================================================================================================

  /**
   * Scrobbles {@code action} ("start" / "pause" / "stop"). A stop at 80 % or more that can't reach Trakt is queued
   * as a history entry instead. Returns true when Trakt recorded a watch (stop ≥ 80 %).
   */
  boolean scrobble(String action, PlayerOverlay.Media m, double progress) {
    Map<String, Object> body = scrobbleBody(m, progress);
    if (body == null || !signedIn()) return false;
    try {
      Resp r = call("POST", "/scrobble/" + action, body);
      Map<String, Object> o = Json.obj(r.json());
      return "stop".equals(action) && o != null && "scrobble".equals(Json.str(o, "action"));
    } catch (IOException ex) {
      int status = ex instanceof TraktException t ? t.status : 0;
      if (status == 409) return "stop".equals(action) && progress >= 80; // already scrobbled recently
      System.err.println("Trakt: scrobble " + action + " failed (" + ex.getMessage() + ")");
      if (retryable(status) && "stop".equals(action) && progress >= 80) {
        Ref ref = m.isEpisode() && m.season() != null && m.episode() != null
            ? Ref.episode(m.imdbId(), m.season(), m.episode()) : m.isEpisode() ? null : Ref.movie(m.imdbId());
        if (ref != null) enqueue("POST", "/sync/history", itemsBody(List.of(ref)));
      }
    }
    return false;
  }

  /** Adds or removes watched history entries; queued on failure. */
  void history(Collection<Ref> refs, boolean add) {
    if (refs.isEmpty() || !signedIn()) return;
    write("POST", add ? "/sync/history" : "/sync/history/remove", itemsBody(refs));
  }

  /**
   * "Stop watching": hides a show from Trakt's watched progress (its Up next) and drops it from the cached Up next
   * list. Queued on failure.
   */
  void hideFromProgress(String imdbId) {
    if (!signedIn() || imdbId == null) return;
    synchronized (this) {
      s().upNext.removeIf(u -> imdbId.equals(u.imdbId()));
      saveState();
    }
    write("POST", "/users/hidden/progress_watched", itemsBody(List.of(Ref.show(imdbId))));
  }

  /** Adds or removes a watchlist entry and keeps the merge base in step (so the next sync doesn't undo it). */
  void watchlist(Ref ref, boolean add) {
    if (!signedIn() || ref == null) return;
    String id = ref.imdbId();
    synchronized (this) {
      // An add counts only once a sync sees it on Trakt: until then "not on the watchlist" must not remove it here.
      if (add) s().watchlistSnapshot.remove(id);
      s().pendingAdds.remove(id);
      forgetQueuedWatchlist(Set.of(id));
      saveState();
    }
    Write sent = write("POST", add ? "/sync/watchlist" : "/sync/watchlist/remove", itemsBody(List.of(ref)));
    if (!add && sent != Write.REFUSED) { // a refused removal stays in the base, so the next sync tries it again
      synchronized (this) {
        s().watchlistSnapshot.remove(id);
        saveState();
      }
    }
  }

  private enum Write { SENT, QUEUED, REFUSED }

  /** Failures that a later try can cure. */
  private static boolean retryable(int status) {
    return status == 0 || status >= 500 || status == 429;
  }

  private Write write(String method, String path, Map<String, Object> body) {
    try {
      call(method, path, body);
      return Write.SENT;
    } catch (IOException ex) {
      if (!(ex instanceof TraktException t) || retryable(t.status)) {
        enqueue(method, path, body);
        return Write.QUEUED;
      }
      System.err.println("Trakt: " + path + " failed (" + ex.getMessage() + ")");
      return Write.REFUSED;
    }
  }

  private synchronized void enqueue(String method, String path, Map<String, Object> body) {
    if ("/sync/history".equals(path)) stampWatchedAt(body, Instant.now().toString());
    Map<String, Object> op = new LinkedHashMap<>();
    op.put("method", method);
    op.put("path", path);
    op.put("body", body);
    s().queue.add(op);
    while (s().queue.size() > QUEUE_MAX) s().queue.remove(0);
    saveState();
  }

  /** So a history entry delivered late keeps the time it was watched. */
  private static void stampWatchedAt(Map<String, Object> body, String at) {
    for (String kind : List.of("movies", "shows")) {
      List<Object> items = Json.arr(body.get(kind));
      if (items == null) continue;
      for (Object o : items) {
        Map<String, Object> item = Json.obj(o);
        List<Object> seasons = Json.arr(item.get("seasons"));
        if (seasons == null) {
          item.putIfAbsent("watched_at", at);
          continue;
        }
        for (Object so : seasons) {
          for (Object e : Json.arr(Json.obj(so).get("episodes"))) Json.obj(e).putIfAbsent("watched_at", at);
        }
      }
    }
  }

  /** Drops queued watchlist changes for {@code ids}: a newer change replaces them and must not be undone later. */
  private synchronized void forgetQueuedWatchlist(Set<String> ids) {
    s().queue.removeIf(op -> {
      String path = Json.str(op, "path");
      Map<String, Object> body = Json.obj(op.get("body"));
      if (path == null || !path.startsWith("/sync/watchlist") || body == null) return false;
      for (String kind : List.of("movies", "shows")) {
        List<Object> items = Json.arr(body.get(kind));
        if (items == null) continue;
        items.removeIf(o -> ids.contains(imdbOf(Json.obj(o))));
        if (items.isEmpty()) body.remove(kind);
      }
      return body.isEmpty();
    });
  }

  /** The watchlist as it will be once the queued changes are delivered. */
  private static void applyQueuedWatchlist(Map<String, String> remote, List<Map<String, Object>> queue) {
    for (Map<String, Object> op : queue) {
      String path = Json.str(op, "path");
      Map<String, Object> body = Json.obj(op.get("body"));
      if (path == null || !path.startsWith("/sync/watchlist") || body == null) continue;
      boolean remove = path.endsWith("/remove");
      for (String kind : List.of("movies", "shows")) {
        List<Object> items = Json.arr(body.get(kind));
        if (items == null) continue;
        for (Object o : items) {
          String id = imdbOf(Json.obj(o));
          if (id == null) continue;
          if (remove) remote.remove(id); else remote.put(id, "movies".equals(kind) ? "movie" : "show");
        }
      }
    }
  }

  /** Replays queued writes in order; stops at the first one that still can't get through. */
  void flushQueue() throws IOException {
    while (true) {
      Map<String, Object> op;
      synchronized (this) {
        if (s().queue.isEmpty()) return;
        op = s().queue.get(0);
      }
      try {
        call(Json.str(op, "method"), Json.str(op, "path"), op.get("body"));
      } catch (TraktException ex) {
        if (ex.status == 0 || ex.status >= 500 || ex.status == 429 || ex.status == 401) throw ex;
        // a 4xx the server will never accept: drop it
      }
      synchronized (this) {
        if (!s().queue.isEmpty() && s().queue.get(0) == op) s().queue.remove(0);
        saveState();
      }
    }
  }

  // =====================================================================================================
  // Sync
  // =====================================================================================================

  /**
   * Full sync: replays the queue, imports watched movies and episodes, merges the watchlist with the Library
   * three-way, and loads resume points plus next episodes for the Home row.
   *
   * @param library the Library's ids now
   * @param typeOf  "movie" / "show" for a Library id when the app knows it (null = unknown; looked up on Trakt)
   */
  SyncResult sync(Set<String> library, Function<String, String> typeOf) throws IOException {
    // Each stage is best effort: a failing queue replay, watchlist merge (e.g. a 420 account limit) or Up next
    // lookup must not throw away the watched history that was already fetched.
    List<String> problems = new ArrayList<>();
    try {
      flushQueue();
    } catch (IOException | RuntimeException ex) {
      problems.add("pending changes (" + brief(ex) + ")");
    }
    Set<String> watched = new LinkedHashSet<>();
    Map<String, HistoryEntry> histMap = new LinkedHashMap<>();
    List<Object> movies = callPaginated("/sync/watched/movies", 100);
    for (Object o : movies) {
      Map<String, Object> mo = Json.obj(o);
      Map<String, Object> mv = mo == null ? null : Json.obj(mo.get("movie"));
      String id = imdbOf(mv);
      if (id == null) continue;
      watched.add(id);
      String title = Json.str(mv, "title");
      Long year = Json.num(mv, "year");
      long at = parseInstant(Json.str(mo, "last_watched_at"));
      HistoryEntry prev = histMap.get(id);
      if (prev == null || at >= prev.lastWatchedAt()) {
        histMap.put(id, new HistoryEntry(id, false, title == null || title.isBlank() ? id : title,
            year == null ? 0 : year.intValue(), at, 1));
      }
    }
    // extended=progress is required by Trakt API v2 (2026+) to include the per-season watched episodes array.
    List<Object> shows = callPaginated("/sync/watched/shows?extended=progress", 100);
    List<Object[]> recentShows = new ArrayList<>(); // {imdb, traktId, lastWatched}
    for (Object o : shows) {
      Map<String, Object> so = Json.obj(o);
      Map<String, Object> show = so == null ? null : Json.obj(so.get("show"));
      String id = imdbOf(show);
      if (id == null) continue;
      int epCount = 0;
      List<Object> seasons = Json.arr(so.get("seasons"));
      if (seasons != null) {
        for (Object s : seasons) {
          Map<String, Object> sm = Json.obj(s);
          Long sn = Json.num(sm, "number");
          List<Object> eps = sm == null ? null : Json.arr(sm.get("episodes"));
          if (sn == null || eps == null) continue;
          for (Object e : eps) {
            Long en = Json.num(Json.obj(e), "number");
            if (en != null) {
              watched.add(id + ":" + sn + ":" + en);
              epCount++;
            }
          }
        }
      }
      Map<String, Object> sids = Json.obj(show.get("ids"));
      Long traktId = Json.num(sids, "trakt");
      String last = Json.str(so, "last_watched_at");
      long at = parseInstant(last);
      String title = Json.str(show, "title");
      Long year = Json.num(show, "year");
      HistoryEntry prev = histMap.get(id);
      int totalEps = prev != null && prev.series() ? Math.max(prev.watchedEpisodes(), epCount) : epCount;
      if (prev == null || at >= prev.lastWatchedAt()) {
        histMap.put(id, new HistoryEntry(id, true, title == null || title.isBlank() ? id : title,
            year == null ? 0 : year.intValue(), at, totalEps));
      }
      if (traktId != null) recentShows.add(new Object[]{id, traktId, at});
    }
    List<HistoryEntry> historyList = new ArrayList<>(histMap.values());
    historyList.sort((a, b) -> Long.compare(b.lastWatchedAt(), a.lastWatchedAt()));

    WatchlistChanges lib = new WatchlistChanges(Set.of(), Set.of());
    if (library != null) {
      try {
        lib = syncWatchlist(library, typeOf);
      } catch (IOException | RuntimeException ex) {
        problems.add("watchlist (" + brief(ex) + ")");
      }
    }

    // Resume points + next episodes.
    List<UpNext> next = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    List<Object> playback = null;
    try {
      playback = Json.arr(call("GET", "/sync/playback?limit=30", null).json());
    } catch (IOException | RuntimeException ex) {
      problems.add("resume points (" + brief(ex) + ")");
    }
    if (playback != null) {
      for (Object o : playback) {
        Map<String, Object> p = Json.obj(o);
        if (p == null) continue;
        double progress = p.get("progress") instanceof Number n ? n.doubleValue() : 0;
        long at = parseInstant(Json.str(p, "paused_at"));
        if ("movie".equals(Json.str(p, "type"))) {
          Map<String, Object> mv = Json.obj(p.get("movie"));
          String id = imdbOf(mv);
          if (id != null && seen.add(id)) next.add(new UpNext(id, false, 0, 0, Json.str(mv, "title"), progress / 100.0, at));
        } else if ("episode".equals(Json.str(p, "type"))) {
          Map<String, Object> ep = Json.obj(p.get("episode"));
          String id = imdbOf(Json.obj(p.get("show")));
          Long s = Json.num(ep, "season");
          Long e = Json.num(ep, "number");
          if (id != null && s != null && e != null && seen.add(id)) {
            next.add(new UpNext(id, true, s.intValue(), e.intValue(), Json.str(ep, "title"), progress / 100.0, at));
          }
        }
      }
    }
    recentShows.sort((a, b) -> Long.compare((Long) b[2], (Long) a[2]));
    int asked = 0;
    for (Object[] rs : recentShows) {
      if (asked >= 10) break;
      String id = (String) rs[0];
      if (seen.contains(id)) continue;
      asked++;
      try {
        Map<String, Object> prog = Json.obj(call("GET", "/shows/" + rs[1] + "/progress/watched?hidden=false&specials=false", null).json());
        Map<String, Object> ne = prog == null ? null : Json.obj(prog.get("next_episode"));
        Long s = Json.num(ne, "season");
        Long e = Json.num(ne, "number");
        if (s != null && e != null && seen.add(id)) {
          next.add(new UpNext(id, true, s.intValue(), e.intValue(), Json.str(ne, "title"), 0, (Long) rs[2]));
        }
      } catch (TraktException ex) {
        if (ex.status == 429) break;
      } catch (IOException | RuntimeException ex) {
        break; // network trouble: keep what we have
      }
    }
    next.sort((a, b) -> Long.compare(b.at(), a.at()));
    synchronized (this) {
      s().upNext.clear();
      s().upNext.addAll(next);
      s().historyItems.clear();
      s().historyItems.addAll(historyList);
      s().lastSync = System.currentTimeMillis();
      saveState();
    }
    String warning = problems.isEmpty() ? null
        : "Watched history synced, but Trakt sync had problems with " + String.join(", ", problems);
    return new SyncResult(watched, historyList, lib.add(), lib.remove(), next, username(), warning, profile());
  }

  private static String brief(Throwable ex) {
    return ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
  }

  /** What a merge changed in the Library. */
  record WatchlistChanges(Set<String> add, Set<String> remove) {}

  /** The merge of one sync: changes for the Library and for Trakt. */
  record WatchlistPlan(Set<String> addLocal, Set<String> removeLocal, Set<String> pushAdd, Set<String> pushRemove) {}

  /**
   * The three-way set arithmetic. {@code base} is what both sides had at the last sync, null when there is no
   * trustworthy one (then nothing is ever removed). Only an id in the base can be removed from either side.
   */
  static WatchlistPlan planWatchlist(Set<String> library, Set<String> remote, Set<String> base) {
    Set<String> addLocal = new LinkedHashSet<>();
    Set<String> removeLocal = new LinkedHashSet<>();
    Set<String> pushAdd = new LinkedHashSet<>();
    Set<String> pushRemove = new LinkedHashSet<>();
    for (String id : remote) {
      if (library.contains(id)) continue;
      if (base == null || !base.contains(id)) addLocal.add(id); // added on Trakt (or first sync)
      else pushRemove.add(id);                                  // removed in the app
    }
    for (String id : library) {
      if (remote.contains(id) || !id.matches("tt\\d+")) continue;
      // Built-in offline samples (Blender open movies) stay local: never push them to the user's Trakt watchlist.
      if (MediaCatalog.SAMPLES.stream().anyMatch(c -> c.id().equals(id))) continue;
      if (base != null && base.contains(id)) removeLocal.add(id); // removed on Trakt
      else pushAdd.add(id);                                       // added in the app
    }
    return new WatchlistPlan(addLocal, removeLocal, pushAdd, pushRemove);
  }

  /**
   * The next merge base: ids really seen on Trakt that the Library has too, plus removals Trakt refused (to be tried
   * again). Never an id that was only pushed: whatever Trakt didn't take would later read as "removed on Trakt".
   */
  static Set<String> nextBase(Set<String> seenOnTrakt, Set<String> library, Set<String> refusedRemovals) {
    Set<String> out = new LinkedHashSet<>();
    for (String id : seenOnTrakt) if (library.contains(id) || refusedRemovals.contains(id)) out.add(id);
    return out;
  }

  private Map<String, String> fetchWatchlist() throws IOException {
    Map<String, String> remote = new LinkedHashMap<>(); // imdb -> movie|show
    for (String kind : List.of("movies", "shows")) {
      List<Object> list = callPaginated("/sync/watchlist/" + kind, 100);
      String single = kind.equals("movies") ? "movie" : "show";
      for (Object o : list) {
        String id = imdbOf(Json.obj(Json.obj(o) == null ? null : Json.obj(o).get(single)));
        if (id != null) remote.put(id, single);
      }
    }
    return remote;
  }

  /**
   * Three-way watchlist ↔ Library merge against {@link #nextBase the last sync's base}. Returns {add to Library,
   * remove from Library}; changes made in the app are pushed to Trakt.
   */
  WatchlistChanges syncWatchlist(Set<String> library, Function<String, String> typeOf) throws IOException {
    Map<String, String> seen = fetchWatchlist();
    Map<String, String> remote = new LinkedHashMap<>(seen);
    Set<String> base = null;
    synchronized (this) {
      applyQueuedWatchlist(remote, s().queue);
      if (s().haveSnapshot) {
        base = new LinkedHashSet<>(s().watchlistSnapshot);
        for (String id : s().pendingAdds) if (library.contains(id)) base.add(id);
      }
    }
    WatchlistPlan plan = planWatchlist(library, remote.keySet(), base);
    List<Ref> pushAdd = new ArrayList<>();
    for (String id : plan.pushAdd()) {
      String type = typeOf.apply(id);
      if (type == null) type = lookupType(id);
      if (type != null) pushAdd.add(new Ref(type, id, 0, 0));
    }
    List<Ref> pushRemove = new ArrayList<>();
    for (String id : plan.pushRemove()) pushRemove.add(new Ref(remote.get(id), id, 0, 0));
    Set<String> changing = new LinkedHashSet<>(plan.pushRemove());
    for (Ref r : pushAdd) changing.add(r.imdbId());
    forgetQueuedWatchlist(changing);
    Write added = pushAdd.isEmpty() ? null : write("POST", "/sync/watchlist", itemsBody(pushAdd));
    Write removed = pushRemove.isEmpty() ? null : write("POST", "/sync/watchlist/remove", itemsBody(pushRemove));
    if (added == Write.SENT || removed == Write.SENT) {
      try {
        seen = fetchWatchlist(); // what Trakt really took (not_found entries come with a 201)
      } catch (IOException ex) {
        if (removed == Write.SENT) seen.keySet().removeAll(plan.pushRemove());
      }
    }
    Set<String> next = nextBase(seen.keySet(), library, removed == Write.REFUSED ? plan.pushRemove() : Set.of());
    synchronized (this) {
      s().watchlistSnapshot.clear();
      s().watchlistSnapshot.addAll(next);
      s().pendingAdds.clear();
      s().pendingAdds.addAll(plan.addLocal());
      s().haveSnapshot = true;
      saveState();
    }
    return new WatchlistChanges(plan.addLocal(), plan.removeLocal());
  }

  private final Map<String, String> certifications = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * The age rating ("TV-MA", "R", ...) of a title from Trakt's public title data (works without signing in), or null.
   * Cached per title; blocking.
   */
  String certification(String imdbId, boolean show) {
    if (imdbId == null || !imdbId.matches("tt\\d+")) return null;
    String hit = certifications.get(imdbId);
    if (hit != null) return hit.isEmpty() ? null : hit;
    try {
      Resp r = send("GET", (show ? "/shows/" : "/movies/") + imdbId + "?extended=full", null, false, true);
      if (r.status() / 100 != 2 && r.status() != 404) return null; // a failure, not "no rating": ask again later
      String c = r.status() / 100 == 2 ? Json.str(Json.obj(r.json()), "certification") : null;
      c = c == null ? "" : c.trim();
      certifications.put(imdbId, c);
      return c.isEmpty() ? null : c;
    } catch (IOException ex) {
      return null;
    }
  }

  /** A public Trakt comment on a title. {@code rating} is the commenter's 1-10 rating (0 = none). */
  record Comment(String user, String text, int likes, int rating, boolean spoiler) {}

  /** A title Trakt lists as related ("more like this"). */
  record Related(String imdbId, String title, int year) {}

  private final Map<String, List<Comment>> comments = new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<String, List<Related>> related = new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<String, List<MediaCatalog.CastMember>> castCache = new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<String, List<MediaCatalog.TrailerItem>> videosCache = new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<String, MediaCatalog.PersonInfo> personCache = new java.util.concurrent.ConcurrentHashMap<>();

  /** Cached cast if already fetched, else null. */
  List<MediaCatalog.CastMember> cachedPeople(String imdbId) {
    return imdbId == null ? null : castCache.get(imdbId);
  }

  /** Cached videos if already fetched, else null. */
  List<MediaCatalog.TrailerItem> cachedVideos(String imdbId) {
    return imdbId == null ? null : videosCache.get(imdbId);
  }

  /** Full cast with character names and headshot URLs from Trakt's public API (no sign-in needed). Cached; blocking. */
  List<MediaCatalog.CastMember> people(String imdbId, boolean show) {
    if (imdbId == null || !imdbId.matches("tt\\d+")) return List.of();
    List<MediaCatalog.CastMember> hit = castCache.get(imdbId);
    if (hit != null) return hit;
    List<MediaCatalog.CastMember> out = new ArrayList<>();
    try {
      Resp r = send("GET", (show ? "/shows/" : "/movies/") + imdbId + "/people?extended=images", null, false, true);
      Map<String, Object> root = r.status() / 100 == 2 ? Json.obj(r.json()) : null;
      List<Object> arr = root == null ? null : Json.arr(root.get("cast"));
      if (arr != null) {
        Set<String> seen = new LinkedHashSet<>();
        for (Object o : arr) {
          if (out.size() >= 30) break;
          Map<String, Object> c = Json.obj(o);
          Map<String, Object> p = c == null ? null : Json.obj(c.get("person"));
          String name = Json.str(p, "name");
          if (name == null || name.isBlank()) continue;
          Map<String, Object> ids = Json.obj(p.get("ids"));
          String slug = Json.str(ids, "slug");
          String nm = Json.str(ids, "imdb");
          Long tmdb = Json.num(ids, "tmdb");
          String dedup = slug != null && !slug.isBlank() ? slug : name.toLowerCase(java.util.Locale.ROOT);
          if (!seen.add(dedup)) continue;
          String role = joinStrings(Json.arr(c.get("characters")), Json.str(c, "character"));
          String photo = headshotOf(p);
          out.add(new MediaCatalog.CastMember(name.trim(), role, photo, slug, nm, tmdb == null ? 0L : tmdb));
        }
      }
    } catch (IOException ex) {
      return List.of(); // not cached so next visit retries
    }
    List<MediaCatalog.CastMember> res = List.copyOf(out);
    if (!res.isEmpty()) castCache.put(imdbId, res);
    return res;
  }

  /** All YouTube videos (trailers, teasers, clips, featurettes...) from Trakt's public API. Cached; blocking. */
  List<MediaCatalog.TrailerItem> videos(String imdbId, boolean show) {
    if (imdbId == null || !imdbId.matches("tt\\d+")) return List.of();
    List<MediaCatalog.TrailerItem> hit = videosCache.get(imdbId);
    if (hit != null) return hit;
    record Scored(MediaCatalog.TrailerItem item, int score) {}
    List<Scored> scored = new ArrayList<>();
    try {
      Resp r = send("GET", (show ? "/shows/" : "/movies/") + imdbId + "/videos", null, false, true);
      List<Object> arr = r.status() / 100 == 2 ? Json.arr(r.json()) : null;
      if (arr != null) {
        Set<String> seen = new LinkedHashSet<>();
        for (Object o : arr) {
          Map<String, Object> v = Json.obj(o);
          if (v == null) continue;
          String site = Json.str(v, "site");
          if (site != null && !site.isBlank() && !"youtube".equalsIgnoreCase(site)) continue;
          String yt = MediaCatalog.extractYouTubeId(Json.str(v, "url"));
          if (yt == null || !seen.add(yt)) continue;
          String type = MediaCatalog.normalizeVideoType(Json.str(v, "type"));
          String title = Json.str(v, "title");
          if (title == null || title.isBlank()) title = type;
          boolean official = Boolean.TRUE.equals(v.get("official"));
          String lang = Json.str(v, "language");
          int sc = (official ? 100 : 0)
              + ("en".equalsIgnoreCase(lang) ? 50 : 0)
              + videoTypeRank(type);
          scored.add(new Scored(new MediaCatalog.TrailerItem(yt, title.trim(), type, official), sc));
        }
      }
    } catch (IOException ex) {
      return List.of();
    }
    scored.sort((a, b) -> Integer.compare(b.score(), a.score()));
    List<MediaCatalog.TrailerItem> res = new ArrayList<>(scored.size());
    for (Scored s : scored) res.add(s.item());
    List<MediaCatalog.TrailerItem> fin = List.copyOf(res);
    if (!fin.isEmpty()) videosCache.put(imdbId, fin);
    return fin;
  }

  /** Full person details (biography, birthday, birthplace, headshot, filmography) via Trakt public API. Cached. */
  MediaCatalog.PersonInfo personInfo(MediaCatalog.CastMember member) {
    if (member == null || member.name() == null || member.name().isBlank()) return null;
    String key = personCacheKey(member);
    MediaCatalog.PersonInfo hit = personCache.get(key);
    if (hit != null) return hit;
    try {
      String id = member.traktSlug();
      if (id == null || id.isBlank()) id = member.imdbId();
      if (id == null || id.isBlank()) id = searchPersonSlug(member.name());
      if (id == null || id.isBlank()) return null;
      Resp r = send("GET", "/people/" + enc(id) + "?extended=full,images", null, false, true);
      if (r.status() / 100 != 2) return null;
      Map<String, Object> p = Json.obj(r.json());
      if (p == null) return null;
      String name = Json.str(p, "name");
      if (name == null || name.isBlank()) name = member.name();
      String bio = Json.str(p, "biography");
      String birthday = Json.str(p, "birthday");
      String death = Json.str(p, "death");
      String birthplace = Json.str(p, "birthplace");
      String knownFor = Json.str(p, "known_for_department");
      String homepage = Json.str(p, "homepage");
      Map<String, Object> ids = Json.obj(p.get("ids"));
      String slug = Json.str(ids, "slug");
      String nm = Json.str(ids, "imdb");
      Long tmdb = Json.num(ids, "tmdb");
      String photo = headshotOf(p);
      if (photo == null) photo = member.photoUrl();

      List<MediaCatalog.PersonCredit> credits = fetchPersonCredits(slug != null && !slug.isBlank() ? slug : id, knownFor);
      MediaCatalog.PersonInfo info = new MediaCatalog.PersonInfo(
          name.trim(),
          bio == null ? "" : bio.trim(),
          birthday == null ? "" : birthday.trim(),
          death == null ? "" : death.trim(),
          birthplace == null ? "" : birthplace.trim(),
          knownFor == null ? "" : knownFor.trim(),
          photo,
          nm != null && !nm.isBlank() ? nm : member.imdbId(),
          tmdb != null ? tmdb : member.tmdbId(),
          slug != null && !slug.isBlank() ? slug : member.traktSlug(),
          homepage == null ? "" : homepage.trim(),
          credits
      );
      personCache.put(key, info);
      if (slug != null && !slug.isBlank()) personCache.put("slug:" + slug, info);
      return info;
    } catch (IOException ex) {
      return null;
    }
  }

  private final Map<String, List<MediaCatalog.PersonCredit>> knownForCache = new java.util.concurrent.ConcurrentHashMap<>();

  /** Genres and roles that aren't what a person is known for (talk shows, award shows, appearances as themselves). */
  private static final java.util.Set<String> NOT_KNOWN_FOR_GENRES = java.util.Set.of("talk-show", "news", "game-show",
      "reality", "awards-show", "special-interest");
  private static final java.util.regex.Pattern SELF_ROLE =
      java.util.regex.Pattern.compile("(?i)\\b(self|himself|herself|themselves|host|narrator|archive footage)\\b");

  /**
   * The person's best-known titles: every credit with its Trakt vote count ({@code extended=full}), most votes first,
   * without talk / award shows and appearances as themselves. Cached; empty when Trakt doesn't answer.
   */
  List<MediaCatalog.PersonCredit> knownFor(String personId, int max) {
    if (personId == null || personId.isBlank()) return List.of();
    List<MediaCatalog.PersonCredit> hit = knownForCache.get(personId);
    if (hit != null) return hit;
    record Voted(MediaCatalog.PersonCredit credit, long votes) {}
    List<Voted> all = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (boolean show : new boolean[]{false, true}) {
      try {
        Resp r = send("GET", "/people/" + enc(personId) + (show ? "/shows" : "/movies") + "?extended=full", null, false, true);
        Map<String, Object> root = r.status() / 100 == 2 ? Json.obj(r.json()) : null;
        List<Object> cast = root == null ? null : Json.arr(root.get("cast"));
        if (cast == null) continue;
        for (Object o : cast) {
          Map<String, Object> entry = Json.obj(o);
          Map<String, Object> m = entry == null ? null : Json.obj(entry.get(show ? "show" : "movie"));
          String imdb = imdbOf(m);
          String title = Json.str(m, "title");
          if (imdb == null || title == null || title.isBlank() || !seen.add(imdb)) continue;
          String role = joinStrings(Json.arr(entry.get("characters")), Json.str(entry, "character"));
          if (role != null && SELF_ROLE.matcher(role).find()) continue;
          // A guest spot in a long-running series (one episode of The Next Generation) isn't what they're known for.
          Long episodes = Json.num(entry, "episode_count");
          if (show && episodes != null && episodes < 3) continue;
          List<Object> genres = Json.arr(m.get("genres"));
          boolean skip = false;
          if (genres != null) for (Object g : genres) if (NOT_KNOWN_FOR_GENRES.contains(String.valueOf(g))) skip = true;
          if (skip) continue;
          Long votes = Json.num(m, "votes");
          Long year = Json.num(m, "year");
          Long tmdb = Json.num(Json.obj(m.get("ids")), "tmdb");
          all.add(new Voted(new MediaCatalog.PersonCredit(imdb, tmdb == null ? 0L : tmdb, title.trim(), show,
              year == null ? 0 : year.intValue(), role, "https://images.metahub.space/poster/medium/" + imdb + "/img"),
              votes == null ? 0 : votes));
        }
      } catch (IOException ignored) {
        // the other list may still answer
      }
    }
    all.sort((a, b) -> Long.compare(b.votes(), a.votes()));
    List<MediaCatalog.PersonCredit> out = new ArrayList<>();
    for (Voted v : all) {
      if (out.size() >= max || v.votes() <= 0) break;
      out.add(v.credit());
    }
    List<MediaCatalog.PersonCredit> fin = List.copyOf(out);
    if (!fin.isEmpty()) knownForCache.put(personId, fin);
    return fin;
  }

  private String searchPersonSlug(String name) throws IOException {
    Resp r = send("GET", "/search/person?query=" + enc(name.trim()) + "&limit=5", null, false, true);
    List<Object> arr = r.status() / 100 == 2 ? Json.arr(r.json()) : null;
    if (arr == null || arr.isEmpty()) return null;
    String firstSlug = null;
    for (Object o : arr) {
      Map<String, Object> p = Json.obj(Json.obj(o) == null ? null : Json.obj(o).get("person"));
      if (p == null) continue;
      String slug = Json.str(Json.obj(p.get("ids")), "slug");
      if (slug == null || slug.isBlank()) continue;
      if (firstSlug == null) firstSlug = slug;
      String pn = Json.str(p, "name");
      if (pn != null && pn.equalsIgnoreCase(name.trim())) return slug;
    }
    return firstSlug;
  }

  private List<MediaCatalog.PersonCredit> fetchPersonCredits(String personId, String knownFor) {
    Map<String, MediaCatalog.PersonCredit> byImdb = new LinkedHashMap<>();
    collectCredits("/people/" + enc(personId) + "/movies", false, byImdb, knownFor);
    collectCredits("/people/" + enc(personId) + "/shows", true, byImdb, knownFor);
    List<MediaCatalog.PersonCredit> list = new ArrayList<>(byImdb.values());
    list.sort((a, b) -> {
      if (a.year() > 0 && b.year() <= 0) return -1;
      if (b.year() > 0 && a.year() <= 0) return 1;
      return Integer.compare(b.year(), a.year());
    });
    return list.size() > 40 ? List.copyOf(list.subList(0, 40)) : List.copyOf(list);
  }

  private void collectCredits(String path, boolean show, Map<String, MediaCatalog.PersonCredit> out, String knownFor) {
    try {
      Resp r = send("GET", path, null, false, true);
      Map<String, Object> root = r.status() / 100 == 2 ? Json.obj(r.json()) : null;
      if (root == null) return;
      String mediaKey = show ? "show" : "movie";
      List<Object> cast = Json.arr(root.get("cast"));
      if (cast != null) {
        for (Object o : cast) {
          Map<String, Object> entry = Json.obj(o);
          Map<String, Object> m = entry == null ? null : Json.obj(entry.get(mediaKey));
          String imdb = imdbOf(m);
          String title = Json.str(m, "title");
          if (imdb == null || title == null || title.isBlank() || out.containsKey(imdb)) continue;
          Long year = Json.num(m, "year");
          Long tmdb = Json.num(Json.obj(m.get("ids")), "tmdb");
          String role = joinStrings(Json.arr(entry.get("characters")), Json.str(entry, "character"));
          String poster = "https://images.metahub.space/poster/medium/" + imdb + "/img";
          out.put(imdb, new MediaCatalog.PersonCredit(imdb, tmdb == null ? 0L : tmdb, title.trim(), show,
              year == null ? 0 : year.intValue(), role, poster));
        }
      }
      // If the person has few acting credits (e.g. a director/writer), also gather crew credits.
      if (out.size() < 6 || (knownFor != null && !knownFor.isBlank() && !"acting".equalsIgnoreCase(knownFor))) {
        Map<String, Object> crew = Json.obj(root.get("crew"));
        if (crew != null) {
          for (Object deptObj : crew.values()) {
            List<Object> dept = Json.arr(deptObj);
            if (dept == null) continue;
            for (Object o : dept) {
              Map<String, Object> entry = Json.obj(o);
              Map<String, Object> m = entry == null ? null : Json.obj(entry.get(mediaKey));
              String imdb = imdbOf(m);
              String title = Json.str(m, "title");
              if (imdb == null || title == null || title.isBlank() || out.containsKey(imdb)) continue;
              Long year = Json.num(m, "year");
              Long tmdb = Json.num(Json.obj(m.get("ids")), "tmdb");
              String job = joinStrings(Json.arr(entry.get("jobs")), Json.str(entry, "job"));
              String poster = "https://images.metahub.space/poster/medium/" + imdb + "/img";
              out.put(imdb, new MediaCatalog.PersonCredit(imdb, tmdb == null ? 0L : tmdb, title.trim(), show,
                  year == null ? 0 : year.intValue(), job, poster));
            }
          }
        }
      }
    } catch (IOException ignored) {
    }
  }

  private static String personCacheKey(MediaCatalog.CastMember m) {
    if (m.traktSlug() != null && !m.traktSlug().isBlank()) return "slug:" + m.traktSlug();
    if (m.imdbId() != null && !m.imdbId().isBlank()) return "imdb:" + m.imdbId();
    return "name:" + m.name().trim().toLowerCase(java.util.Locale.ROOT);
  }

  private static String headshotOf(Map<String, Object> person) {
    Map<String, Object> imgs = person == null ? null : Json.obj(person.get("images"));
    List<Object> hs = imgs == null ? null : Json.arr(imgs.get("headshot"));
    if (hs == null) return null;
    for (Object o : hs) {
      if (o instanceof String s && !s.isBlank()) {
        String u = s.trim();
        if (u.startsWith("https://")) return u;
        if (u.startsWith("http://")) return "https://" + u.substring(7);
        if (u.startsWith("//")) return "https:" + u;
        return "https://" + u;
      }
    }
    return null;
  }

  private static String joinStrings(List<Object> arr, String fallback) {
    if (arr != null && !arr.isEmpty()) {
      List<String> parts = new ArrayList<>();
      for (Object o : arr) {
        if (o instanceof String s && !s.isBlank() && !parts.contains(s.trim())) parts.add(s.trim());
      }
      if (!parts.isEmpty()) return String.join(" / ", parts);
    }
    return fallback == null ? "" : fallback.trim();
  }

  static int videoTypeRank(String type) {
    return switch (type) {
      case "Trailer" -> 30;
      case "Teaser" -> 25;
      case "Clip" -> 20;
      case "Featurette" -> 15;
      case "Behind the Scenes" -> 12;
      case "Opening Credits" -> 10;
      case "Bloopers" -> 8;
      case "Recap" -> 6;
      default -> 2;
    };
  }

  /** The most-liked public comments on a title (no sign-in needed); empty when none or offline. Cached; blocking. */
  List<Comment> comments(String imdbId, boolean show) {
    if (imdbId == null || !imdbId.matches("tt\\d+")) return List.of();
    List<Comment> hit = comments.get(imdbId);
    if (hit != null) return hit;
    List<Comment> out = new ArrayList<>();
    try {
      Resp r = send("GET", (show ? "/shows/" : "/movies/") + imdbId + "/comments/likes?limit=12", null, false, true);
      if (r.status() / 100 != 2 && r.status() != 404) return List.of();
      List<Object> arr = r.status() / 100 == 2 ? Json.arr(r.json()) : null;
      if (arr != null) {
        for (Object o : arr) {
          Map<String, Object> c = Json.obj(o);
          String text = Json.str(c, "comment");
          if (text == null || text.isBlank()) continue;
          Map<String, Object> user = Json.obj(c.get("user"));
          String name = Json.str(user, "name");
          if (name == null || name.isBlank()) name = Json.str(user, "username");
          Long likes = Json.num(c, "likes");
          Long rating = Json.num(Json.obj(c.get("user_stats")), "rating");
          Object sp = c.get("spoiler");
          out.add(new Comment(name == null ? "Trakt user" : name, text.strip(), likes == null ? 0 : likes.intValue(),
              rating == null ? 0 : rating.intValue(), Boolean.TRUE.equals(sp)));
        }
      }
    } catch (IOException ex) {
      return List.of(); // not cached: try again next time
    }
    List<Comment> res = List.copyOf(out);
    comments.put(imdbId, res);
    return res;
  }

  /** Titles Trakt relates to this one (IMDb ids only); empty when none or offline. Cached; blocking. */
  List<Related> related(String imdbId, boolean show) {
    if (imdbId == null || !imdbId.matches("tt\\d+")) return List.of();
    List<Related> hit = related.get(imdbId);
    if (hit != null) return hit;
    List<Related> out = new ArrayList<>();
    try {
      Resp r = send("GET", (show ? "/shows/" : "/movies/") + imdbId + "/related?limit=16", null, false, true);
      if (r.status() / 100 != 2 && r.status() != 404) return List.of();
      List<Object> arr = r.status() / 100 == 2 ? Json.arr(r.json()) : null;
      if (arr != null) {
        for (Object o : arr) {
          Map<String, Object> m = Json.obj(o);
          String id = imdbOf(m);
          String title = Json.str(m, "title");
          Long year = Json.num(m, "year");
          if (id != null && title != null) out.add(new Related(id, title, year == null ? 0 : year.intValue()));
        }
      }
    } catch (IOException ex) {
      return List.of();
    }
    List<Related> res = List.copyOf(out);
    related.put(imdbId, res);
    return res;
  }

  /** "movie" / "show" for an IMDb id via Trakt's id lookup, or null. */
  String lookupType(String imdbId) {
    String known = types.get(imdbId);
    if (known != null) return known;
    try {
      List<Object> hits = Json.arr(call("GET", "/search/imdb/" + imdbId + "?type=movie,show", null).json());
      if (hits != null && !hits.isEmpty()) {
        String t = Json.str(Json.obj(hits.get(0)), "type");
        if ("movie".equals(t) || "show".equals(t)) {
          types.put(imdbId, t);
          return t;
        }
      }
    } catch (IOException ignored) {
      // unknown
    }
    return null;
  }

  private static String imdbOf(Map<String, Object> media) {
    Map<String, Object> ids = media == null ? null : Json.obj(media.get("ids"));
    String id = Json.str(ids, "imdb");
    return id != null && id.matches("tt\\d+") ? id : null;
  }

  private static long parseInstant(String s) {
    if (s == null) return 0;
    try {
      return Instant.parse(s).toEpochMilli();
    } catch (java.time.format.DateTimeParseException ex) {
      return 0;
    }
  }

  private static long parseLong(String s) {
    try {
      return Long.parseLong(s);
    } catch (NumberFormatException ex) {
      return 0;
    }
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  // =====================================================================================================
  // Persistence
  // =====================================================================================================

  private synchronized void loadAccount() {
    if (!Files.exists(s().accountFile)) return;
    try {
      SecretStore.load(s().accountFile, s().account);
    } catch (IOException ex) {
      System.err.println("Trakt: couldn't read the account file (" + ex.getClass().getSimpleName() + ")");
    }
  }

  private void saveAccountQuietly() {
    try {
      saveAccount();
    } catch (IOException ex) {
      System.err.println("Trakt: couldn't save the account (" + ex.getClass().getSimpleName() + ")");
    }
  }

  private synchronized void saveAccount() throws IOException {
    SecretStore.store(s().accountFile, s().account, "CosmiStream Trakt account (contains access tokens; keep private)");
  }

  private synchronized void loadState() {
    if (!Files.exists(s().stateFile)) return;
    try {
      Map<String, Object> m = Json.obj(Json.parse(Files.readString(s().stateFile, StandardCharsets.UTF_8)));
      if (m == null) return;
      List<Object> snap = Json.arr(m.get("watchlist"));
      // Unversioned snapshots also list ids Trakt never accepted: ignoring them makes the next sync add-only.
      Long version = Json.num(m, "watchlistV");
      if (snap != null && version != null && version >= 2) {
        s().haveSnapshot = true;
        for (Object o : snap) if (o instanceof String id) s().watchlistSnapshot.add(id);
        List<Object> pending = Json.arr(m.get("watchlistPending"));
        if (pending != null) for (Object o : pending) if (o instanceof String id) s().pendingAdds.add(id);
      }
      List<Object> q = Json.arr(m.get("queue"));
      if (q != null) for (Object o : q) if (Json.obj(o) != null) s().queue.add(Json.obj(o));
      List<Object> un = Json.arr(m.get("upNext"));
      if (un != null) {
        for (Object o : un) {
          Map<String, Object> u = Json.obj(o);
          String id = Json.str(u, "id");
          if (id == null || !id.matches("tt\\d+")) continue;
          Long s = Json.num(u, "s");
          Long e = Json.num(u, "e");
          Long at = Json.num(u, "at");
          double p = u.get("p") instanceof Number n ? n.doubleValue() : 0;
          s().upNext.add(new UpNext(id, Boolean.TRUE.equals(u.get("series")), s == null ? 0 : s.intValue(),
              e == null ? 0 : e.intValue(), Json.str(u, "title"), p, at == null ? 0 : at));
        }
      }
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
          s().historyItems.add(new HistoryEntry(id, Boolean.TRUE.equals(h.get("series")),
              title == null || title.isBlank() ? id : title,
              yr == null ? 0 : yr.intValue(), at == null ? 0 : at, eps == null ? 0 : eps.intValue()));
        }
      }
      Long ls = Json.num(m, "lastSync");
      s().lastSync = ls == null ? 0 : ls;
    } catch (IOException | Json.ParseException ex) {
      System.err.println("Trakt: couldn't read the sync state (" + ex.getMessage() + ")");
    }
  }

  private synchronized void saveState() {
    Map<String, Object> m = new LinkedHashMap<>();
    if (s().haveSnapshot) {
      m.put("watchlistV", 2L);
      m.put("watchlist", new ArrayList<Object>(s().watchlistSnapshot));
      m.put("watchlistPending", new ArrayList<Object>(s().pendingAdds));
    }
    m.put("queue", new ArrayList<Object>(s().queue));
    List<Object> un = new ArrayList<>();
    for (UpNext u : s().upNext) {
      Map<String, Object> o = new LinkedHashMap<>();
      o.put("id", u.imdbId());
      o.put("series", u.series());
      o.put("s", (long) u.season());
      o.put("e", (long) u.episode());
      o.put("title", u.title());
      o.put("p", u.progress());
      o.put("at", u.at());
      un.add(o);
    }
    m.put("upNext", un);
    List<Object> hi = new ArrayList<>();
    for (HistoryEntry h : s().historyItems) {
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
    m.put("lastSync", s().lastSync);
    try {
      Files.createDirectories(s().stateFile.toAbsolutePath().getParent());
      Path tmp = s().stateFile.resolveSibling(s().stateFile.getFileName() + ".tmp");
      Files.writeString(tmp, Json.write(m), StandardCharsets.UTF_8);
      Files.move(tmp, s().stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException ex) {
      System.err.println("Trakt: couldn't save the sync state (" + ex.getClass().getSimpleName() + ")");
    }
  }

  /** "2 minutes ago"-style age for the Settings status line. */
  static String ago(long millis) {
    if (millis <= 0) return "never";
    long s = Math.max(0, (System.currentTimeMillis() - millis) / 1000);
    if (s < 60) return "just now";
    if (s < 3600) return (s / 60) + " min ago";
    if (s < 86_400) return (s / 3600) + " h ago";
    return (s / 86_400) + " d ago";
  }
}
