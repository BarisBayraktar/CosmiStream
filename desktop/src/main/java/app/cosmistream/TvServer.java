package app.cosmistream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * The server CosmiStream's Smart TV app (tv-app/, Samsung Tizen / LG webOS) talks to on the home network, so the TV
 * can play what only the PC can: torrents (built-in libtorrent engine), the PC's Stremio add-ons and CloudStream
 * plugins. Off by default; every /api call except /api/info needs the pairing PIN shown in Settings → Streaming.
 *
 * <pre>
 * GET /api/info                                   {"app","version","name","token":true}
 * GET /api/ping                                   204 with the right PIN, else 401
 * GET /api/sources?type=&amp;id=&amp;season=&amp;episode=&amp;title=&amp;year=  {"sources":[{id,provider,title,quality,languages,size,kind}]}
 * GET /api/play/{id}                              {"url","mime","subtitles":[]}
 * GET /api/torrent?infoHash=&amp;fileIdx=              same as /api/play
 * </pre>
 * Playback URLs are per-stream relays ({@link CastRelay}) with an unguessable token in the path, so the TV's
 * {@code <video>} can open them without headers. One stream plays at a time: starting another stops the previous.
 */
final class TvServer {
  static final int PORT = 11475;
  static final String PREF_ENABLED = "tvserver.enabled";
  static final String PREF_PIN = "tvserver.pin";

  private final HttpServer http;
  private final String pin;
  private final Supplier<List<StremioAddons.Addon>> addons;
  private final Map<String, Object> sources = new ConcurrentHashMap<>();
  private final Object playLock = new Object();
  private TorrentStreamer.Stream torrent;
  private CastRelay relay;

  private TvServer(HttpServer http, String pin, Supplier<List<StremioAddons.Addon>> addons) {
    this.http = http;
    this.pin = pin;
    this.addons = addons;
  }

  static String newPin() {
    return String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1_000_000));
  }

  static TvServer start(String pin, Supplier<List<StremioAddons.Addon>> addons) throws IOException {
    return start(PORT, pin, addons);
  }

  static TvServer start(int port, String pin, Supplier<List<StremioAddons.Addon>> addons) throws IOException {
    HttpServer s = HttpServer.create(new InetSocketAddress(port), 16);
    TvServer t = new TvServer(s, pin, addons);
    s.createContext("/api/", t::handle);
    s.setExecutor(Executors.newFixedThreadPool(4, r -> {
      Thread th = new Thread(r, "cosmistream-tv-server");
      th.setDaemon(true);
      return th;
    }));
    s.start();
    return t;
  }

  void stop() {
    http.stop(0);
    stopPlayback();
  }

  private void handle(HttpExchange ex) throws IOException {
    try {
      // The TV app is a web page (file:// or app:// origin): allow it to read our JSON.
      ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
      ex.getResponseHeaders().set("Access-Control-Allow-Headers", "X-CosmiStream-Pin");
      if ("OPTIONS".equals(ex.getRequestMethod())) { send(ex, 204, null); return; }
      String path = ex.getRequestURI().getPath();
      Map<String, String> q = query(ex.getRequestURI().getRawQuery());
      if (path.equals("/api/info")) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("app", "CosmiStream");
        m.put("version", AutoUpdateClient.CURRENT_VERSION);
        m.put("name", deviceName());
        m.put("token", true);
        send(ex, 200, m);
        return;
      }
      String given = ex.getRequestHeaders().getFirst("X-CosmiStream-Pin");
      if (given == null) given = q.get("pin");
      if (given == null || !java.security.MessageDigest.isEqual(given.trim().getBytes(StandardCharsets.UTF_8),
          pin.getBytes(StandardCharsets.UTF_8))) {
        send(ex, 401, Map.of("error", "Wrong or missing PIN (CosmiStream on the PC: Settings → Streaming → TV app)"));
        return;
      }
      if (path.equals("/api/ping")) { send(ex, 204, null); return; } // cheap PIN check for the TV's pairing screen
      java.net.InetAddress peer = ex.getRemoteAddress().getAddress();
      // Relays bind to the address that reaches the TV; a client on this PC (tests, a browser) gets 127.0.0.1.
      String tvHost = peer.isLoopbackAddress() ? "127.0.0.1" : peer.getHostAddress();
      if (path.equals("/api/sources")) {
        send(ex, 200, Map.of("sources", findSources(q)));
      } else if (path.startsWith("/api/play/")) {
        Object src = sources.get(path.substring("/api/play/".length()));
        if (src == null) { send(ex, 404, Map.of("error", "Unknown source; reload the sources")); return; }
        send(ex, 200, play(src, tvHost));
      } else if (path.equals("/api/torrent")) {
        String hash = q.get("infoHash");
        if (hash == null || !hash.matches("(?i)[0-9a-f]{40}")) { send(ex, 400, Map.of("error", "infoHash required")); return; }
        Integer idx = null;
        try { if (q.get("fileIdx") != null) idx = Integer.valueOf(q.get("fileIdx")); } catch (NumberFormatException ignored) {}
        send(ex, 200, playTorrent(TorrentStreamer.magnetFor(hash, List.of()), idx, tvHost));
      } else {
        send(ex, 404, Map.of("error", "not found"));
      }
    } catch (IOException | RuntimeException e) {
      String msg = e.getMessage() == null ? e.toString() : e.getMessage();
      try { send(ex, 502, Map.of("error", msg)); } catch (IOException ignored) {}
    } finally {
      ex.close();
    }
  }

  // ---------- Sources ----------

  private List<Map<String, Object>> findSources(Map<String, String> q) {
    String type = "series".equals(q.get("type")) ? "series" : "movie";
    String id = q.getOrDefault("id", "");
    if (!id.matches("tt\\d+")) throw new IllegalArgumentException("id must be an IMDb id (tt…)");
    Integer season = intOrNull(q.get("season")), episode = intOrNull(q.get("episode"));
    boolean series = "series".equals(type) && season != null && episode != null;
    String videoId = series ? id + ":" + season + ":" + episode : id;
    List<Map<String, Object>> out = java.util.Collections.synchronizedList(new ArrayList<>());
    List<java.util.concurrent.CompletableFuture<?>> jobs = new ArrayList<>();
    for (StremioAddons.Addon a : addons.get()) {
      if (!a.supportsStream(type, videoId)) continue;
      jobs.add(StremioAddons.fetchStreamsAsync(a, type, videoId).thenAccept(list -> {
        for (StremioAddons.Stream st : list) {
          MediaCatalog.StreamSource ss = CosmiStream.toStreamSource(st);
          out.add(row(st, ss.provider(), ss.title() + (ss.details().isBlank() ? "" : " · " + ss.details()), ss.quality(),
              ss.size(), st.isTorrent() ? "torrent" : "http", CosmiStream.languagesOf(ss)));
        }
      }).exceptionally(err -> null));
    }
    String title = q.get("title");
    if (title != null && !title.isBlank()) {
      for (CloudStreamRepos.Plugin p : CloudStreamRepos.loadInstalled(CosmiStream.CONFIG_DIR)) {
        if (!p.isInstalled()) continue;
        jobs.add(java.util.concurrent.CompletableFuture.runAsync(() -> {
          for (CloudStreamStreamer.DiscoveredStream ds : CloudStreamStreamer.searchStreams(p, id, title, q.get("year"), series,
              season, episode)) {
            MediaCatalog.StreamSource ss = new MediaCatalog.StreamSource(ds.pluginName(), "", ds.title(),
                ds.details() == null ? "" : ds.details(), "", 0, ds.url());
            out.add(row(ds, ds.pluginName(), ds.title() + (ds.details() == null || ds.details().isBlank() ? "" : " · " + ds.details()),
                "", "", "plugin", CosmiStream.languagesOf(ss)));
          }
        }, StremioAddons.EXECUTOR).exceptionally(err -> null));
      }
    }
    try {
      java.util.concurrent.CompletableFuture.allOf(jobs.toArray(new java.util.concurrent.CompletableFuture[0]))
          .get(45, java.util.concurrent.TimeUnit.SECONDS);
    } catch (Exception ignored) {
      // slow providers: answer with what has arrived
    }
    synchronized (out) { return new ArrayList<>(out); }
  }

  private Map<String, Object> row(Object src, String provider, String title, String quality, String size, String kind,
                                  java.util.Set<String> languages) {
    byte[] rnd = new byte[9];
    new SecureRandom().nextBytes(rnd);
    String id = java.util.HexFormat.of().formatHex(rnd);
    if (sources.size() > 2000) sources.clear();
    sources.put(id, src);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", id);
    m.put("provider", provider == null ? "" : provider);
    m.put("title", title == null ? "" : title);
    m.put("quality", quality == null ? "" : quality);
    m.put("languages", new ArrayList<>(languages));
    m.put("size", size == null ? "" : size);
    m.put("kind", kind);
    if (src instanceof StremioAddons.Stream st && st.isTorrent()) {
      m.put("infoHash", st.infoHash().toLowerCase(Locale.ROOT));
      if (st.fileIdx() != null) m.put("fileIdx", st.fileIdx());
    }
    return m;
  }

  // ---------- Playback ----------

  private Map<String, Object> play(Object src, String tvHost) throws IOException {
    if (src instanceof StremioAddons.Stream st) {
      if (st.isTorrent()) return playTorrent(TorrentStreamer.magnetFor(st.infoHash(), st.sources()), st.fileIdx(), tvHost);
      return relayed(st.url(), Map.of(), tvHost, "stream");
    }
    if (src instanceof CloudStreamStreamer.DiscoveredStream ds) {
      PlayerOverlay.Source s = CloudStreamStreamer.resolveToPlayable(ds);
      return relayed(s.url(), headersOf(s.props()), tvHost, "stream");
    }
    throw new IOException("unsupported source");
  }

  private Map<String, Object> playTorrent(String magnet, Integer fileIdx, String tvHost) throws IOException {
    if (!TorrentStreamer.isAvailable()) {
      throw new IOException("Torrent streaming isn't available on this PC (" + Platform.displayName() + " " + Platform.arch() + ")");
    }
    synchronized (playLock) {
      stopPlayback();
      TorrentStreamer.installShutdownHook();
      TorrentStreamer.Stream s = TorrentStreamer.open(magnet, fileIdx, false, false, 90, null);
      torrent = s;
      return relayed(s.url(), Map.of(), tvHost, s.fileName());
    }
  }

  private Map<String, Object> relayed(String url, Map<String, String> headers, String tvHost, String name) throws IOException {
    synchronized (playLock) {
      if (relay != null) relay.close();
      relay = CastRelay.start(url, headers, tvHost, name);
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", relay.url());
      m.put("mime", mimeOf(name + " " + url));
      m.put("subtitles", List.of());
      return m;
    }
  }

  private void stopPlayback() {
    synchronized (playLock) {
      if (relay != null) { relay.close(); relay = null; }
      if (torrent != null) { try { torrent.close(); } catch (Exception ignored) {} torrent = null; }
    }
  }

  /** mpv-style props ("user-agent", "referrer", "http-header-fields") → HTTP request headers for the relay. */
  static Map<String, String> headersOf(Map<String, String> props) {
    Map<String, String> h = new LinkedHashMap<>();
    if (props == null) return h;
    if (props.get("user-agent") != null) h.put("User-Agent", props.get("user-agent"));
    if (props.get("referrer") != null) h.put("Referer", props.get("referrer"));
    String fields = props.get("http-header-fields");
    if (fields != null) {
      for (String f : fields.split(",(?=[A-Za-z-]+:)")) {
        int c = f.indexOf(':');
        if (c > 0) h.put(f.substring(0, c).trim(), f.substring(c + 1).trim());
      }
    }
    return h;
  }

  static String mimeOf(String s) {
    String l = s.toLowerCase(Locale.ROOT);
    if (l.contains(".m3u8")) return "application/x-mpegURL";
    if (l.contains(".mkv")) return "video/x-matroska";
    if (l.contains(".webm")) return "video/webm";
    if (l.contains(".avi")) return "video/x-msvideo";
    return "video/mp4";
  }

  // ---------- Helpers ----------

  private static String deviceName() {
    try {
      return java.net.InetAddress.getLocalHost().getHostName();
    } catch (IOException e) {
      return Platform.displayName() + " PC";
    }
  }

  private static Integer intOrNull(String s) {
    try { return s == null ? null : Integer.valueOf(s); } catch (NumberFormatException e) { return null; }
  }

  private static Map<String, String> query(String raw) {
    Map<String, String> m = new LinkedHashMap<>();
    if (raw == null) return m;
    for (String p : raw.split("&")) {
      int e = p.indexOf('=');
      if (e <= 0) continue;
      m.put(URLDecoder.decode(p.substring(0, e), StandardCharsets.UTF_8), URLDecoder.decode(p.substring(e + 1), StandardCharsets.UTF_8));
    }
    return m;
  }

  private static void send(HttpExchange ex, int code, Object body) throws IOException {
    if (body == null) { ex.sendResponseHeaders(code, -1); return; }
    byte[] b = Json.write(body).getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    ex.sendResponseHeaders(code, b.length);
    try (OutputStream o = ex.getResponseBody()) { o.write(b); }
  }
}
