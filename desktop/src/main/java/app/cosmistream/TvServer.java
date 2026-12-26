package app.cosmistream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.nio.file.Files;
import java.nio.file.Path;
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

  /**
   * A stream being started for the TV (a torrent can take minutes to find peers): the TV polls the same request
   * every few seconds and gets {pending, status} until the result is ready, instead of one request that times out.
   */
  private static final class Job {
    volatile String status = "Starting…";
    volatile Map<String, Object> result;
    volatile String error;
    final long started = System.currentTimeMillis();
  }
  private final Map<String, Job> jobs = new ConcurrentHashMap<>();

  private interface StartFn { Map<String, Object> start(java.util.function.Consumer<String> progress) throws IOException; }

  private Map<String, Object> pollJob(String key, StartFn fn) throws IOException {
    jobs.values().removeIf(j -> System.currentTimeMillis() - j.started > 15 * 60_000L); // abandoned
    Job job = jobs.get(key);
    if (job == null) {
      Job fresh = new Job();
      job = jobs.putIfAbsent(key, fresh);
      if (job == null) {
        job = fresh;
        Job j = fresh;
        Thread t = new Thread(() -> {
          try {
            j.result = fn.start(msg -> { if (msg != null && !msg.isBlank()) j.status = msg; });
          } catch (Throwable e) {
            j.error = e.getMessage() == null ? e.toString() : e.getMessage();
          }
        }, "cosmistream-tv-start");
        t.setDaemon(true);
        t.start();
      }
    }
    // Answer at once when it is quick (direct links), else report progress.
    long until = System.currentTimeMillis() + 2500;
    while (job.result == null && job.error == null && System.currentTimeMillis() < until) {
      try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
    }
    if (job.error != null) { jobs.remove(key, job); throw new IOException(job.error); }
    if (job.result != null) { jobs.remove(key, job); return job.result; }
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("pending", true);
    m.put("status", job.status);
    return m;
  }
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
    s.createContext("/hls/", t::serveHls);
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
        java.util.Set<String> audioOk = audioList(q.get("audio"));
        String pcBase = "http://" + ex.getRequestHeaders().getFirst("Host");
        send(ex, 200, pollJob(path, progress -> play(src, tvHost, progress, audioOk, pcBase)));
      } else if (path.equals("/api/relay")) {
        // A live channel for a player without built-in HLS (the TV app in a PC browser): hls.js needs CORS, which
        // most channel servers don't send, so the stream comes through this PC's relay (playlists rewritten).
        String url = q.getOrDefault("url", "");
        if (!url.startsWith("http://") && !url.startsWith("https://")) { send(ex, 400, Map.of("error", "url must be http(s)")); return; }
        Map<String, String> headers = new LinkedHashMap<>();
        if (q.get("ua") != null && !q.get("ua").isBlank()) headers.put("User-Agent", q.get("ua"));
        if (q.get("ref") != null && !q.get("ref").isBlank()) headers.put("Referer", q.get("ref"));
        send(ex, 200, relayed(url, headers, tvHost, "live.m3u8"));
      } else if (path.startsWith("/api/web/")) {
        // Theater and the free documentary / cartoon sites: the TV app can't scrape them itself (browser CORS,
        // YouTube), so the PC does it and hands back lists and playable streams.
        send(ex, 200, web(path.substring("/api/web/".length()), q, tvHost));
      } else if (path.equals("/api/torrent")) {
        String hash = q.get("infoHash");
        if (hash == null || !hash.matches("(?i)[0-9a-f]{40}")) { send(ex, 400, Map.of("error", "infoHash required")); return; }
        Integer idx = null;
        try { if (q.get("fileIdx") != null) idx = Integer.valueOf(q.get("fileIdx")); } catch (NumberFormatException ignored) {}
        Integer fidx = idx;
        java.util.Set<String> audioOk = audioList(q.get("audio"));
        String pcBase = "http://" + ex.getRequestHeaders().getFirst("Host");
        send(ex, 200, pollJob("torrent:" + hash.toLowerCase(java.util.Locale.ROOT) + ":" + fidx,
            progress -> playTorrent(TorrentStreamer.magnetFor(hash, List.of()), fidx, tvHost, progress, audioOk, pcBase)));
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

  // ---------- Theater and free sites (/api/web/...) ----------

  private static final java.util.regex.Pattern YT_ID = java.util.regex.Pattern.compile("(?:v=|youtu\\.be/|/embed/)([A-Za-z0-9_-]{11})");

  private Map<String, Object> web(String action, Map<String, String> q, String tvHost) throws IOException {
    String kind = q.getOrDefault("kind", "");
    if (!kind.equals("docs") && !kind.equals("cartoons") && !kind.equals("theater")) {
      throw new IllegalArgumentException("kind must be docs, cartoons or theater");
    }
    String url = q.getOrDefault("url", "");
    switch (action) {
      case "sections" -> {
        List<Map<String, Object>> out = new ArrayList<>();
        if (kind.equals("theater")) {
          for (TheaterChannels.Channel c : TheaterChannels.CHANNELS) out.add(section(c.name(), "yt-channel:" + c.id()));
        } else if (kind.equals("docs")) {
          for (FreeSites.Section sec : FreeSites.documentaryTopics()) out.add(section(sec.label(), sec.url()));
        } else {
          out.add(section("Newest", FreeSites.CARTOONS_BASE + "/"));
          for (FreeSites.Section sec : FreeSites.cartoonSeries()) out.add(section(sec.label(), sec.url()));
        }
        return Map.of("sections", out);
      }
      case "list" -> {
        if (kind.equals("theater")) {
          String id = url.startsWith("yt-channel:") ? url.substring("yt-channel:".length()) : "";
          List<WebVideos.Hit> hits = new ArrayList<>();
          for (TheaterChannels.Channel c : TheaterChannels.CHANNELS) {
            if (id.isEmpty() || c.id().equals(id)) hits.addAll(id.isEmpty() ? List.of() : TheaterChannels.uploads(c));
          }
          if (id.isEmpty()) hits = TheaterChannels.all();
          return Map.of("items", hitsToItems(hits), "next", "");
        }
        if (url.isEmpty()) url = kind.equals("docs") ? FreeSites.DOCS_BASE + "/latest" : FreeSites.CARTOONS_BASE + "/";
        if (!url.startsWith(kind.equals("docs") ? FreeSites.DOCS_BASE : FreeSites.CARTOONS_BASE)) {
          throw new IllegalArgumentException("not a " + kind + " page");
        }
        FreeSites.Page page = kind.equals("docs") ? FreeSites.documentaries(url) : FreeSites.cartoons(url);
        return Map.of("items", itemsOf(page.items()), "next", page.nextUrl() == null ? "" : page.nextUrl());
      }
      case "search" -> {
        String query = q.getOrDefault("q", "").trim();
        if (query.isEmpty()) return Map.of("items", List.of(), "next", "");
        if (kind.equals("theater")) return Map.of("items", hitsToItems(TheaterChannels.search(query)), "next", "");
        FreeSites.Page page = kind.equals("docs") ? FreeSites.searchDocumentaries(query) : FreeSites.searchCartoons(query);
        return Map.of("items", itemsOf(page.items()), "next", page.nextUrl() == null ? "" : page.nextUrl());
      }
      case "play" -> {
        String ytId = null;
        if (kind.equals("theater")) {
          java.util.regex.Matcher m = YT_ID.matcher(url);
          if (m.find()) ytId = m.group(1);
          if (ytId == null) throw new IllegalArgumentException("not a YouTube video");
        } else {
          FreeSites.Playable pl = kind.equals("docs") ? FreeSites.resolveDocumentary(url) : FreeSites.resolveCartoon(url);
          if (pl.youTubeId() != null) ytId = pl.youTubeId();
          else return relayed(pl.source().url(), headersOf(pl.source().props()), tvHost, pl.title() + " stream");
        }
        return playYouTube(ytId, tvHost);
      }
      default -> throw new IllegalArgumentException("unknown request");
    }
  }

  private static Map<String, Object> section(String label, String url) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("label", label);
    m.put("url", url);
    return m;
  }

  private static List<Map<String, Object>> itemsOf(List<FreeSites.Item> items) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (FreeSites.Item it : items) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", it.url());
      m.put("title", it.title() == null ? "" : it.title());
      m.put("subtitle", it.subtitle() == null ? "" : it.subtitle());
      m.put("thumb", it.thumb() == null ? "" : it.thumb());
      m.put("duration", it.duration() == null ? "" : it.duration());
      m.put("synopsis", it.synopsis() == null ? "" : it.synopsis());
      m.put("folder", it.folder());
      out.add(m);
    }
    return out;
  }

  private static List<Map<String, Object>> hitsToItems(List<WebVideos.Hit> hits) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (WebVideos.Hit h : hits) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", h.url());
      m.put("title", h.title() == null ? "" : h.title());
      m.put("subtitle", h.channel() == null ? "" : h.channel());
      m.put("thumb", h.thumb() == null ? "" : h.thumb());
      m.put("duration", h.duration() == null ? "" : h.duration());
      m.put("synopsis", "");
      m.put("folder", false);
      out.add(m);
    }
    return out;
  }

  /**
   * A YouTube video as one stream the TV's browser player can open: YouTube's own HLS (video and audio together)
   * when it offers one, else the best progressive MP4 with sound, relayed through this PC. mpv's usual pick is
   * separate video and audio tracks, which a TV's player can't combine.
   */
  private Map<String, Object> playYouTube(String id, String tvHost) throws IOException {
    YouTube.Video v = YouTube.video(id);
    v.awaitAvailable();
    YouTube.Format hls = null, mp4 = null;
    for (YouTube.Format f : v.formats()) {
      if (!f.hasVideo() || !f.hasAudio() || f.url() == null || f.height() > 1080) continue;
      String proto = f.protocol() == null ? "" : f.protocol();
      if (proto.startsWith("m3u8")) {
        if (hls == null || f.height() > hls.height() || f.height() == hls.height() && f.tbr() > hls.tbr()) hls = f;
      } else if (proto.startsWith("http")) {
        if (mp4 == null || f.height() > mp4.height()) mp4 = f;
      }
    }
    if (hls != null && (mp4 == null || hls.height() > mp4.height())) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", hls.url());
      m.put("mime", "application/x-mpegURL");
      m.put("subtitles", List.of());
      m.put("title", v.title());
      return m;
    }
    if (mp4 == null) throw new IOException("This YouTube video has no stream the TV can play");
    Map<String, Object> m = relayed(mp4.url(), Map.of(), tvHost, v.title() + ".mp4");
    m.put("title", v.title());
    return m;
  }

  // ---------- Audio the TV can't decode (DTS, TrueHD, often EAC3 in browsers) -> AAC, video untouched ----------

  /** "aac,ac3,eac3" from the TV app -> ffmpeg codec names; null = the TV didn't say (older app: no conversion). */
  private static java.util.Set<String> audioList(String raw) {
    if (raw == null || raw.isBlank()) return null;
    java.util.Set<String> out = new java.util.HashSet<>();
    for (String c : raw.toLowerCase(java.util.Locale.ROOT).split(",")) if (!c.isBlank()) out.add(c.trim());
    out.add("aac");
    return out;
  }

  private static String ffmpegBinary() {
    String p = YtDlp.onPath("ffmpeg");
    if (p != null) return p;
    Path dir = YtDlp.installedFfmpegDir();
    if (dir == null) return null;
    Path f = dir.resolve(Platform.isWindows() ? "ffmpeg.exe" : "ffmpeg");
    return Files.isRegularFile(f) ? f.toString() : null;
  }

  private static final java.util.regex.Pattern AUDIO_STREAM =
      java.util.regex.Pattern.compile("Stream #\\d+:\\d+[^:]*: Audio: ([a-z0-9_]+)");

  /** The first audio track's codec (ffmpeg name: "eac3", "dts", "truehd"...), or null when unknown. */
  private static String probeAudio(String ffmpeg, String url) {
    try {
      Process p = new ProcessBuilder(ffmpeg, "-hide_banner", "-nostdin", "-i", url).redirectErrorStream(true).start();
      String out;
      try (var in = p.getInputStream()) {
        out = new String(in.readNBytes(256 * 1024), StandardCharsets.UTF_8);
      }
      if (!p.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
      java.util.regex.Matcher m = AUDIO_STREAM.matcher(out);
      return m.find() ? m.group(1) : null;
    } catch (IOException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  private Process conversion;
  private Path conversionDir;
  private String conversionToken;

  private void stopConversion() {
    synchronized (playLock) {
      if (conversion != null) { conversion.destroy(); conversion = null; }
      if (conversionDir != null) {
        Path dir = conversionDir;
        conversionDir = null;
        conversionToken = null;
        try (var files = Files.list(dir)) { files.forEach(f -> { try { Files.deleteIfExists(f); } catch (IOException ignored) {} }); }
        catch (IOException ignored) {}
        try { Files.deleteIfExists(dir); } catch (IOException ignored) {}
      }
    }
  }

  /**
   * When the TV can't decode the file's audio, ffmpeg repackages it as HLS on this PC: the video stream is copied
   * as it is, the first audio track becomes stereo AAC. Returns the playlist for the TV, or null to stream the file
   * unchanged (the audio is fine, ffmpeg is missing, or the TV didn't say what it decodes).
   */
  private Map<String, Object> convertAudioIfNeeded(String input, java.util.Set<String> audioOk, String pcBase,
                                                   java.util.function.Consumer<String> progress) throws IOException {
    if (audioOk == null || pcBase == null) return null;
    String ffmpeg = ffmpegBinary();
    if (ffmpeg == null) return null;
    if (progress != null) progress.accept("Checking the audio…");
    String codec = probeAudio(ffmpeg, input);
    if (codec == null || audioOk.contains(codec)) return null;
    if (progress != null) progress.accept("Converting " + codec.toUpperCase(java.util.Locale.ROOT) + " audio for the TV…");
    stopConversion();
    Path dir = Files.createTempDirectory("cosmistream-tv-hls");
    String token = java.util.UUID.randomUUID().toString().replace("-", "");
    Process p = new ProcessBuilder(ffmpeg, "-hide_banner", "-nostdin", "-loglevel", "error", "-i", input,
        "-map", "0:v:0", "-map", "0:a:0", "-c:v", "copy", "-c:a", "aac", "-ac", "2", "-b:a", "192k",
        "-f", "hls", "-hls_time", "6", "-hls_list_size", "0", "-hls_playlist_type", "event",
        "-hls_segment_type", "fmp4", "-hls_flags", "independent_segments",
        "-hls_segment_filename", dir.resolve("seg%05d.m4s").toString(), dir.resolve("index.m3u8").toString())
        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    synchronized (playLock) {
      conversion = p;
      conversionDir = dir;
      conversionToken = token;
    }
    // Ready once the playlist lists a first segment.
    long until = System.currentTimeMillis() + 120_000;
    Path list = dir.resolve("index.m3u8");
    while (System.currentTimeMillis() < until) {
      boolean alive = p.isAlive();
      try {
        // A short file can be converted completely before this looks: a finished playlist is fine too.
        if (Files.exists(list) && Files.readString(list).contains("#EXTINF")) {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("url", pcBase + "/hls/" + token + "/index.m3u8");
          m.put("mime", "application/x-mpegURL");
          m.put("subtitles", List.of());
          m.put("converted", codec);
          return m;
        }
      } catch (IOException ignored) {
      }
      if (!alive) {
        stopConversion();
        throw new IOException("Converting the audio failed (ffmpeg exit " + p.exitValue() + ")");
      }
      try { Thread.sleep(300); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
    }
    stopConversion();
    throw new IOException("Converting the audio took too long");
  }

  /** /hls/<token>/<file>: the converted stream. The random token is the access check (it is only given out with the PIN). */
  private void serveHls(HttpExchange ex) throws IOException {
    try {
      ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
      ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Range");
      if ("OPTIONS".equals(ex.getRequestMethod())) { ex.sendResponseHeaders(204, -1); return; }
      String[] parts = ex.getRequestURI().getPath().split("/");
      Path dir;
      String token;
      synchronized (playLock) { dir = conversionDir; token = conversionToken; }
      if (parts.length != 4 || token == null || !token.equals(parts[2]) || !parts[3].matches("[A-Za-z0-9_.-]+")) {
        ex.sendResponseHeaders(404, -1);
        return;
      }
      Path f = dir.resolve(parts[3]);
      if (!Files.isRegularFile(f)) { ex.sendResponseHeaders(404, -1); return; }
      byte[] body = Files.readAllBytes(f);
      ex.getResponseHeaders().set("Content-Type", parts[3].endsWith(".m3u8") ? "application/vnd.apple.mpegurl"
          : parts[3].endsWith(".mp4") ? "video/mp4" : "video/iso.segment");
      ex.getResponseHeaders().set("Cache-Control", "no-cache");
      ex.sendResponseHeaders(200, body.length);
      try (var out = ex.getResponseBody()) { out.write(body); }
    } finally {
      ex.close();
    }
  }

  // ---------- Playback ----------

  private Map<String, Object> play(Object src, String tvHost, java.util.function.Consumer<String> progress,
                                   java.util.Set<String> audioOk, String pcBase) throws IOException {
    if (src instanceof StremioAddons.Stream st) {
      if (st.isTorrent()) return playTorrent(TorrentStreamer.magnetFor(st.infoHash(), st.sources()), st.fileIdx(), tvHost, progress, audioOk, pcBase);
      return relayed(st.url(), Map.of(), tvHost, "stream");
    }
    if (src instanceof CloudStreamStreamer.DiscoveredStream ds) {
      PlayerOverlay.Source s = CloudStreamStreamer.resolveToPlayable(ds);
      return relayed(s.url(), headersOf(s.props()), tvHost, "stream");
    }
    throw new IOException("unsupported source");
  }

  private Map<String, Object> playTorrent(String magnet, Integer fileIdx, String tvHost,
                                          java.util.function.Consumer<String> progress) throws IOException {
    return playTorrent(magnet, fileIdx, tvHost, progress, null, null);
  }

  private Map<String, Object> playTorrent(String magnet, Integer fileIdx, String tvHost,
                                          java.util.function.Consumer<String> progress,
                                          java.util.Set<String> audioOk, String pcBase) throws IOException {
    if (!TorrentStreamer.isAvailable()) {
      throw new IOException("Torrent streaming isn't available on this PC (" + Platform.displayName() + " " + Platform.arch() + ")");
    }
    synchronized (playLock) {
      stopPlayback();
      TorrentStreamer.installShutdownHook();
      TorrentStreamer.Stream s = TorrentStreamer.open(magnet, fileIdx, false, false, 90, progress);
      torrent = s;
      Map<String, Object> converted = convertAudioIfNeeded(s.url(), audioOk, pcBase, progress);
      if (converted != null) return converted;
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
    stopConversion();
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
