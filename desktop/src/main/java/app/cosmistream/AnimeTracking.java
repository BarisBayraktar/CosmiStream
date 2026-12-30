package app.cosmistream;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AniList and MyAnimeList tracking: when an anime episode (or film) has been watched, its progress on the user's
 * list goes up (never down); the last episode marks it completed.
 *
 * <ul>
 *   <li>Sign-in: AniList's implicit grant (client ID only, no secret) and MyAnimeList's OAuth with PKCE (client ID
 *       only); both come back as {@code cosmistream://anilist} / {@code cosmistream://mal} links.</li>
 *   <li>Which entry: the IMDb id is looked up in ARM (arm.haglund.dev, an open IMDb ↔ AniList / MAL mapping); no
 *       entry means it isn't anime and nothing is sent. The AniList entries are put in airing order (TV, TV short,
 *       ONA; or films) and season N is the Nth, with episodes running on into the next entries when a season is
 *       numbered past its entry's length.</li>
 * </ul>
 * Tokens are kept owner-only in {@code anime-tracking.properties}.
 */
final class AnimeTracking {
  static final String ANILIST_CLIENT_ID = "61902";
  static final String MAL_CLIENT_ID = "fe6a0f0ed4c93bd68a4ef4699d441b7c";
  static final String ANILIST_REDIRECT = "cosmistream://anilist";
  static final String MAL_REDIRECT = "cosmistream://mal";

  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
      .followRedirects(HttpClient.Redirect.NORMAL).build();

  private final Path file;
  private final Properties p = new Properties();

  AnimeTracking(Path configDir) {
    this.file = configDir.resolve("anime-tracking.properties");
    try {
      SecretStore.load(file, p);
    } catch (IOException ignored) {
      // Not signed in yet.
    }
  }

  private synchronized void save() {
    try {
      SecretStore.store(file, p, "CosmiStream AniList / MyAnimeList sign-in (keep private)");
    } catch (IOException e) {
      System.err.println("AnimeTracking: couldn't save: " + e.getMessage());
    }
  }

  synchronized String get(String k) { return p.getProperty(k, ""); }

  synchronized boolean anilistConnected() {
    return !get("anilist.token").isEmpty() && parseLong(get("anilist.expires")) > System.currentTimeMillis() / 1000;
  }

  synchronized boolean malConnected() { return !get("mal.refresh").isEmpty(); }

  boolean anyConnected() { return anilistConnected() || malConnected(); }

  synchronized void disconnectAnilist() {
    p.remove("anilist.token");
    p.remove("anilist.expires");
    p.remove("anilist.user");
    save();
  }

  synchronized void disconnectMal() {
    for (String k : List.of("mal.access", "mal.refresh", "mal.expires", "mal.user", "mal.verifier", "mal.state")) p.remove(k);
    save();
  }

  // =========================================================================================================
  // Sign-in
  // =========================================================================================================

  private static final long ANILIST_PENDING_SECONDS = 600;

  /**
   * AniList sends a bare token without anything to match it by, so only a sign-in started here counts: once, and only
   * for a few minutes.
   */
  synchronized String anilistSignInUrl() {
    p.setProperty("anilist.pending", Long.toString(System.currentTimeMillis() / 1000 + ANILIST_PENDING_SECONDS));
    save();
    return "https://anilist.co/api/v2/oauth/authorize?client_id=" + ANILIST_CLIENT_ID + "&response_type=token";
  }

  /** The sign-in dialog was cancelled: a link arriving later no longer connects anything. */
  synchronized void cancelAnilistSignIn() {
    if (p.remove("anilist.pending") != null) save();
  }

  /** MAL's sign-in address; remembers the PKCE verifier (MAL only takes the "plain" method) and state. */
  synchronized String malSignInUrl() {
    String verifier = random(64);
    String state = random(16);
    p.setProperty("mal.verifier", verifier);
    p.setProperty("mal.state", state);
    save();
    return "https://myanimelist.net/v1/oauth2/authorize?response_type=code&client_id=" + MAL_CLIENT_ID
        + "&code_challenge=" + verifier + "&code_challenge_method=plain&state=" + state
        + "&redirect_uri=" + enc(MAL_REDIRECT);
  }

  static boolean isCallback(String uri) {
    if (uri == null) return false;
    String l = uri.toLowerCase(java.util.Locale.ROOT);
    return l.startsWith(ANILIST_REDIRECT) || l.startsWith(MAL_REDIRECT);
  }

  /**
   * Finishes a sign-in from its {@code cosmistream://} link (or the address pasted from the browser). Blocking;
   * returns what to show the user.
   */
  String handleCallback(String uri) throws IOException {
    Map<String, String> q = params(uri);
    if (q.containsKey("error")) throw new IOException("Sign-in was cancelled: " + q.getOrDefault("error_description", q.get("error")));
    if (uri.toLowerCase(java.util.Locale.ROOT).startsWith(ANILIST_REDIRECT)) {
      String token = q.get("access_token");
      if (token == null || token.isBlank()) throw new IOException("AniList sent no token");
      String pending;
      synchronized (this) {
        pending = get("anilist.pending");
        long left = parseLong(pending) - System.currentTimeMillis() / 1000;
        if (left <= 0 || left > ANILIST_PENDING_SECONDS) throw new IOException("Start the AniList sign-in from CosmiStream first");
        p.remove("anilist.pending"); // taken now, so a second link can't use it meanwhile
      }
      long expires = System.currentTimeMillis() / 1000 + Math.max(3600, parseLong(q.getOrDefault("expires_in", "31536000")));
      Map<String, Object> viewer;
      try {
        viewer = Json.obj(Json.obj(anilist("query { Viewer { name } }", Map.of(), token).get("data")).get("Viewer"));
      } catch (IOException e) {
        synchronized (this) {
          p.setProperty("anilist.pending", pending); // offline or a bad paste: the same sign-in can be finished
        }
        throw e;
      }
      String name = viewer == null ? "" : Json.str(viewer, "name");
      synchronized (this) {
        p.setProperty("anilist.token", token);
        p.setProperty("anilist.expires", Long.toString(expires));
        p.setProperty("anilist.user", name == null ? "" : name);
        save();
      }
      return "AniList connected" + (name == null || name.isEmpty() ? "" : " as " + name);
    }
    String code = q.get("code");
    String verifier;
    synchronized (this) {
      if (code == null || code.isBlank()) throw new IOException("MyAnimeList sent no code");
      if (get("mal.state").isEmpty()) throw new IOException("Start the MyAnimeList sign-in from CosmiStream first");
      if (!get("mal.state").equals(q.get("state"))) {
        throw new IOException("This MyAnimeList sign-in link is out of date; start again");
      }
      verifier = get("mal.verifier");
    }
    if (verifier.isEmpty()) throw new IOException("Start the MyAnimeList sign-in from CosmiStream first");
    malToken(Map.of("grant_type", "authorization_code", "code", code, "code_verifier", verifier,
        "redirect_uri", MAL_REDIRECT));
    Map<String, Object> me = Json.obj(parse(send(HttpRequest.newBuilder(URI.create("https://api.myanimelist.net/v2/users/@me"))
        .header("Authorization", "Bearer " + malAccess()).GET())));
    String name = me == null ? "" : Json.str(me, "name");
    synchronized (this) {
      p.remove("mal.verifier");
      p.remove("mal.state");
      p.setProperty("mal.user", name == null ? "" : name);
      save();
    }
    return "MyAnimeList connected" + (name == null || name.isEmpty() ? "" : " as " + name);
  }

  private void malToken(Map<String, String> form) throws IOException {
    Map<String, String> all = new LinkedHashMap<>();
    all.put("client_id", MAL_CLIENT_ID);
    all.putAll(form);
    Map<String, Object> t = Json.obj(parse(send(HttpRequest.newBuilder(URI.create("https://myanimelist.net/v1/oauth2/token"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(formBody(all))))));
    if (t == null || Json.str(t, "access_token") == null) throw new IOException("MyAnimeList refused the sign-in");
    Long exp = Json.num(t, "expires_in");
    synchronized (this) {
      p.setProperty("mal.access", Json.str(t, "access_token"));
      String refresh = Json.str(t, "refresh_token");
      if (refresh != null) p.setProperty("mal.refresh", refresh);
      p.setProperty("mal.expires", Long.toString(System.currentTimeMillis() / 1000 + (exp == null ? 2_600_000 : exp)));
      save();
    }
  }

  /** A MAL access token, refreshed when it is about to run out. */
  private String malAccess() throws IOException {
    if (parseLong(get("mal.expires")) - 3600 < System.currentTimeMillis() / 1000) {
      malToken(Map.of("grant_type", "refresh_token", "refresh_token", get("mal.refresh")));
    }
    return get("mal.access");
  }

  // =========================================================================================================
  // Tracking
  // =========================================================================================================

  /** An AniList entry in a show's airing order. */
  record Entry(int anilistId, Integer malId, String format, Integer episodes, int startKey) {}

  /** Where an episode lands: the entry and the episode number within it. */
  record Target(Entry entry, int episode) {}

  private final Map<String, List<Entry>> entriesByImdb = new ConcurrentHashMap<>();

  /** Called when playback stops: at 80 % or more of an anime episode / film, its list progress goes up. */
  void onStop(PlayerOverlay.Media m, double progress) {
    if (m == null || progress < 80 || !anyConnected()) return;
    String imdb = m.imdbId();
    if (imdb == null || !imdb.matches("tt\\d+")) return;
    boolean episode = m.isEpisode();
    if (episode && (m.season() == null || m.episode() == null || m.season() < 1)) return;
    try {
      List<Entry> entries = entries(imdb);
      if (entries.isEmpty()) return;
      Target t = target(entries, episode, episode ? m.season() : 1, episode ? m.episode() : 1);
      if (t == null) return;
      if (anilistConnected()) {
        try {
          updateAnilist(t);
        } catch (IOException e) {
          System.err.println("AniList update failed: " + e.getMessage());
        }
      }
      if (malConnected() && t.entry().malId() != null) {
        try {
          updateMal(t);
        } catch (IOException e) {
          System.err.println("MyAnimeList update failed: " + e.getMessage());
        }
      }
    } catch (IOException e) {
      System.err.println("Anime tracking: " + e.getMessage());
    }
  }

  /** The AniList entries of an IMDb title (empty when it isn't anime), in airing order. */
  List<Entry> entries(String imdb) throws IOException {
    List<Entry> cached = entriesByImdb.get(imdb);
    if (cached != null) return cached;
    List<Object> arm = Json.arr(parse(send(HttpRequest.newBuilder(URI.create(
        "https://arm.haglund.dev/api/v2/imdb?id=" + enc(imdb) + "&include=anilist,myanimelist")).GET())));
    List<Integer> ids = new ArrayList<>();
    if (arm != null) for (Object o : arm) {
      Map<String, Object> e = Json.obj(o);
      Long id = e == null ? null : Json.num(e, "anilist");
      if (id != null && !ids.contains(id.intValue())) ids.add(id.intValue());
    }
    List<Entry> out = new ArrayList<>();
    if (!ids.isEmpty()) {
      Map<String, Object> data = Json.obj(anilist(
          "query ($ids: [Int]) { Page(perPage: 50) { media(id_in: $ids, type: ANIME) { id idMal format episodes "
              + "startDate { year month day } } } }", Map.of("ids", ids), null).get("data"));
      Map<String, Object> page = data == null ? null : Json.obj(data.get("Page"));
      List<Object> media = page == null ? null : Json.arr(page.get("media"));
      if (media != null) for (Object o : media) {
        Map<String, Object> md = Json.obj(o);
        if (md == null) continue;
        Map<String, Object> sd = Json.obj(md.get("startDate"));
        int key = sd == null ? Integer.MAX_VALUE : dateKey(Json.num(sd, "year"), Json.num(sd, "month"), Json.num(sd, "day"));
        Long id = Json.num(md, "id");
        Long mal = Json.num(md, "idMal");
        Long eps = Json.num(md, "episodes");
        if (id == null) continue;
        out.add(new Entry(id.intValue(), mal == null ? null : mal.intValue(), String.valueOf(md.get("format")),
            eps == null ? null : eps.intValue(), key));
      }
      out.sort(Comparator.comparingInt(Entry::startKey).thenComparingInt(Entry::anilistId));
    }
    entriesByImdb.put(imdb, List.copyOf(out));
    return out;
  }

  private static int dateKey(Long y, Long m, Long d) {
    if (y == null) return Integer.MAX_VALUE;
    return (int) (y * 10_000 + (m == null ? 12 : m) * 100 + (d == null ? 31 : d));
  }

  /**
   * Season {@code season} of a show is its {@code season}-th series entry (TV, TV short, ONA) in airing order; an
   * episode past that entry's length runs on into the next ones. A film is the first MOVIE entry (or the only
   * entry). Null when it can't be placed.
   */
  static Target target(List<Entry> entries, boolean episode, int season, int ep) {
    if (!episode) {
      for (Entry e : entries) if ("MOVIE".equals(e.format())) return new Target(e, 1);
      return entries.size() == 1 ? new Target(entries.get(0), 1) : null;
    }
    List<Entry> series = new ArrayList<>();
    for (Entry e : entries) {
      if (List.of("TV", "TV_SHORT", "ONA").contains(e.format())) series.add(e);
    }
    if (series.isEmpty() || ep < 1) return null;
    int i = season - 1;
    if (i >= series.size()) return null;
    int left = ep;
    while (series.get(i).episodes() != null && left > series.get(i).episodes() && i + 1 < series.size()) {
      left -= series.get(i).episodes();
      i++;
    }
    Entry e = series.get(i);
    if (e.episodes() != null && left > e.episodes()) return null;
    return new Target(e, left);
  }

  private void updateAnilist(Target t) throws IOException {
    String token = get("anilist.token");
    Map<String, Object> data = Json.obj(anilist(
        "query ($id: Int) { Media(id: $id) { episodes mediaListEntry { progress status } } }",
        Map.of("id", t.entry().anilistId()), token).get("data"));
    Map<String, Object> media = data == null ? null : Json.obj(data.get("Media"));
    Map<String, Object> entry = media == null ? null : Json.obj(media.get("mediaListEntry"));
    Long done = entry == null ? null : Json.num(entry, "progress");
    String status = entry == null ? null : Json.str(entry, "status");
    if ((done != null && done >= t.episode()) || "COMPLETED".equals(status)) return;
    Long eps = media == null ? null : Json.num(media, "episodes");
    String newStatus = eps != null && t.episode() >= eps ? "COMPLETED" : "REPEATING".equals(status) ? "REPEATING" : "CURRENT";
    anilist("mutation ($id: Int, $p: Int, $s: MediaListStatus) { SaveMediaListEntry(mediaId: $id, progress: $p, status: $s) { id } }",
        Map.of("id", t.entry().anilistId(), "p", t.episode(), "s", newStatus), token);
  }

  private void updateMal(Target t) throws IOException {
    String access = malAccess();
    int id = t.entry().malId();
    Map<String, Object> a = Json.obj(parse(send(HttpRequest.newBuilder(URI.create(
        "https://api.myanimelist.net/v2/anime/" + id + "?fields=num_episodes,my_list_status"))
        .header("Authorization", "Bearer " + access).GET())));
    Map<String, Object> mine = a == null ? null : Json.obj(a.get("my_list_status"));
    Long done = mine == null ? null : Json.num(mine, "num_episodes_watched");
    String status = mine == null ? null : Json.str(mine, "status");
    if ("completed".equals(status) || (done != null && done >= t.episode())) return;
    Long eps = a == null ? null : Json.num(a, "num_episodes");
    String newStatus = eps != null && eps > 0 && t.episode() >= eps ? "completed" : "watching";
    send(HttpRequest.newBuilder(URI.create("https://api.myanimelist.net/v2/anime/" + id + "/my_list_status"))
        .header("Authorization", "Bearer " + access)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .method("PATCH", HttpRequest.BodyPublishers.ofString(formBody(Map.of(
            "status", newStatus, "num_watched_episodes", Integer.toString(t.episode()))))));
  }

  // =========================================================================================================
  // HTTP
  // =========================================================================================================

  private static Map<String, Object> anilist(String query, Map<String, Object> vars, String token) throws IOException {
    Map<String, Object> body = new HashMap<>();
    body.put("query", query);
    body.put("variables", vars);
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("https://graphql.anilist.co"))
        .header("Content-Type", "application/json").header("Accept", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(Json.write(body)));
    if (token != null) b.header("Authorization", "Bearer " + token);
    Map<String, Object> r = Json.obj(parse(send(b)));
    if (r == null) throw new IOException("AniList sent nothing");
    List<Object> errors = Json.arr(r.get("errors"));
    if (errors != null && !errors.isEmpty()) {
      Map<String, Object> e0 = Json.obj(errors.get(0));
      throw new IOException("AniList: " + (e0 == null ? "error" : Json.str(e0, "message")));
    }
    return r;
  }

  private static String send(HttpRequest.Builder b) throws IOException {
    b.timeout(Duration.ofSeconds(20)).header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION);
    try {
      HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
      if (r.statusCode() == 401) throw new IOException("Signed out (the sign-in has expired)");
      if (r.statusCode() / 100 != 2 && r.statusCode() != 400) throw new IOException("HTTP " + r.statusCode());
      return r.body();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
  }

  private static Object parse(String s) throws IOException {
    try {
      return Json.parse(s);
    } catch (Json.ParseException e) {
      throw new IOException("Unexpected answer");
    }
  }

  /** The query and fragment parameters of a callback link. */
  static Map<String, String> params(String uri) {
    Map<String, String> out = new HashMap<>();
    int q = uri.indexOf('?');
    int h = uri.indexOf('#');
    List<String> parts = new ArrayList<>();
    if (q >= 0) parts.add(uri.substring(q + 1, h > q ? h : uri.length()));
    if (h >= 0) parts.add(uri.substring(h + 1));
    for (String part : parts) for (String kv : part.split("&")) {
      int eq = kv.indexOf('=');
      if (eq > 0) out.put(kv.substring(0, eq), URLDecoder.decode(kv.substring(eq + 1), StandardCharsets.UTF_8));
    }
    return out;
  }

  private static String formBody(Map<String, String> form) {
    StringBuilder sb = new StringBuilder();
    form.forEach((k, v) -> sb.append(sb.length() == 0 ? "" : "&").append(enc(k)).append('=').append(enc(v)));
    return sb.toString();
  }

  private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

  private static long parseLong(String s) {
    try {
      return Long.parseLong(s.trim());
    } catch (RuntimeException e) {
      return 0;
    }
  }

  private static String random(int n) {
    String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";
    SecureRandom r = new SecureRandom();
    StringBuilder sb = new StringBuilder(n);
    for (int i = 0; i < n; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
    return sb.toString();
  }
}
