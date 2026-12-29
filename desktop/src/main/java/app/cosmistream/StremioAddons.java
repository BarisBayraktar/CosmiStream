package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Minimal client for the Stremio add-on protocol (manifest + stream resource).
 * Add-ons are installed by the user from their own manifest URLs; nothing is preinstalled.
 */
final class StremioAddons {
  static final int MAX_BYTES = 4 * 1024 * 1024;
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

  /** A browsable catalog declared by a Stremio add-on manifest. */
  record CatalogDef(String type, String id, String name) {}

  /** A validated add-on manifest. */
  record Addon(String manifestUrl, String id, String name, String version, String description,
               List<String> types, List<String> resources, List<String> streamTypes,
               List<String> streamIdPrefixes, List<CatalogDef> catalogs, String rawJson) {
    String baseUrl() {
      return manifestUrl.substring(0, manifestUrl.length() - "/manifest.json".length());
    }

    boolean providesStreams() { return resources.contains("stream"); }
    boolean providesCatalogs() { return !catalogs.isEmpty() && (resources.contains("catalog") || resources.isEmpty()); }

    boolean supportsStream(String type, String id) {
      if (!providesStreams()) return false;
      if (!streamTypes.isEmpty() && !streamTypes.contains(type)) return false;
      if (streamIdPrefixes.isEmpty()) return true;
      for (String p : streamIdPrefixes) if (id.startsWith(p)) return true;
      return false;
    }
  }

  /** One stream entry returned by an add-on. Either {@code url} or {@code infoHash} is set. */
  record Stream(String addonName, String name, String title, String url, String infoHash, Integer fileIdx,
                List<String> sources) {
    boolean isTorrent() { return infoHash != null; }
  }

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NORMAL)
      .connectTimeout(CONNECT_TIMEOUT)
      .build();

  static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(4, r -> {
    Thread t = new Thread(r, "cosmistream-addons");
    t.setDaemon(true);
    return t;
  });

  private StremioAddons() {}

  /** GET with timeouts (covering the whole body, not just the headers) and a hard byte cap. */
  static String fetchText(String url) throws IOException {
    return new String(fetchBytes(url, "application/json", MAX_BYTES), StandardCharsets.UTF_8);
  }

  /** As {@link #fetchText} but returns raw bytes (e.g. images), capped at {@code maxBytes}. */
  static byte[] fetchBytes(String url, String accept, int maxBytes) throws IOException {
    URI uri;
    try {
      uri = new URI(url);
    } catch (java.net.URISyntaxException ex) {
      throw new IOException("Invalid URL: " + ex.getMessage());
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    if (!scheme.equals("https") && !scheme.equals("http")) throw new IOException("Only http(s) URLs are supported");
    HttpRequest req = HttpRequest.newBuilder(uri)
        .timeout(REQUEST_TIMEOUT)
        .header("Accept", accept)
        .header("User-Agent", "CosmiStream")
        .GET().build();
    CompletableFuture<HttpResponse<byte[]>> f = HTTP.sendAsync(req, info -> new CappedBody(maxBytes));
    try {
      HttpResponse<byte[]> resp = f.get(REQUEST_TIMEOUT.toSeconds() + 10, TimeUnit.SECONDS);
      if (resp.statusCode() / 100 != 2) throw new IOException("HTTP " + resp.statusCode());
      return resp.body();
    } catch (InterruptedException ex) {
      f.cancel(true);
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    } catch (TimeoutException ex) {
      f.cancel(true); // aborts the exchange so a trickling server can't hold the connection
      throw new IOException("Timed out reading response");
    } catch (ExecutionException ex) {
      Throwable c = ex.getCause();
      if (c instanceof IOException io) throw io;
      throw new IOException(c == null ? "Request failed" : c.toString(), c);
    }
  }

  /** Collects the body, failing (and cancelling the transfer) once it exceeds {@code max} bytes. */
  private static final class CappedBody implements HttpResponse.BodySubscriber<byte[]> {
    private final int max;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final CompletableFuture<byte[]> result = new CompletableFuture<>();
    private Flow.Subscription subscription;

    CappedBody(int max) { this.max = max; }

    @Override public CompletionStage<byte[]> getBody() { return result; }

    @Override public void onSubscribe(Flow.Subscription s) {
      subscription = s;
      s.request(Long.MAX_VALUE);
    }

    @Override public void onNext(List<ByteBuffer> items) {
      if (result.isDone()) return;
      for (ByteBuffer b : items) {
        if (out.size() + b.remaining() > max) {
          subscription.cancel();
          result.completeExceptionally(new IOException("Response larger than " + (max / (1024 * 1024)) + " MB"));
          return;
        }
        byte[] chunk = new byte[b.remaining()];
        b.get(chunk);
        out.write(chunk, 0, chunk.length);
      }
    }

    @Override public void onError(Throwable t) { result.completeExceptionally(t); }

    @Override public void onComplete() { result.complete(out.toByteArray()); }
  }

  /** Normalizes user input (accepts stremio:// links and URLs without /manifest.json). */
  static String normalizeManifestUrl(String raw) throws IOException {
    String u = raw == null ? "" : raw.trim();
    if (u.startsWith("stremio://")) u = "https://" + u.substring("stremio://".length());
    if (!u.startsWith("https://") && !u.startsWith("http://")) throw new IOException("Manifest URL must start with https://");
    if (!u.endsWith("/manifest.json")) {
      if (u.endsWith("/")) u = u.substring(0, u.length() - 1);
      u = u + "/manifest.json";
    }
    return u;
  }

  static Addon fetchManifest(String manifestUrl) throws IOException {
    String url = normalizeManifestUrl(manifestUrl);
    String body = fetchText(url);
    return parseManifest(url, body);
  }

  static Addon parseManifest(String url, String body) throws IOException {
    Map<String, Object> m;
    try {
      m = Json.obj(Json.parse(body, MAX_BYTES));
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid manifest JSON: " + ex.getMessage());
    }
    if (m == null) throw new IOException("Manifest is not a JSON object");
    String id = Json.str(m, "id");
    String name = Json.str(m, "name");
    String version = Json.str(m, "version");
    if (id == null || id.isBlank()) throw new IOException("Manifest has no \"id\"");
    if (name == null || name.isBlank()) throw new IOException("Manifest has no \"name\"");
    if (version == null || version.isBlank()) throw new IOException("Manifest has no \"version\"");
    List<String> types = strings(Json.arr(m.get("types")));
    List<Object> resList = Json.arr(m.get("resources"));
    if (resList == null) throw new IOException("Manifest has no \"resources\" list");
    List<String> resources = new ArrayList<>();
    List<String> streamTypes = new ArrayList<>(types);
    List<String> idPrefixes = strings(Json.arr(m.get("idPrefixes")));
    for (Object r : resList) {
      if (r instanceof String rs) {
        resources.add(rs);
      } else if (Json.obj(r) != null) {
        Map<String, Object> ro = Json.obj(r);
        String rn = Json.str(ro, "name");
        if (rn == null) continue;
        resources.add(rn);
        if ("stream".equals(rn)) {
          List<String> rt = strings(Json.arr(ro.get("types")));
          if (!rt.isEmpty()) streamTypes = rt;
          List<String> rp = strings(Json.arr(ro.get("idPrefixes")));
          if (!rp.isEmpty()) idPrefixes = rp;
        }
      }
    }
    List<CatalogDef> catalogs = new ArrayList<>();
    List<Object> catList = Json.arr(m.get("catalogs"));
    if (catList != null) {
      for (Object co : catList) {
        Map<String, Object> c = Json.obj(co);
        if (c == null) continue;
        String ct = Json.str(c, "type");
        String cid = Json.str(c, "id");
        if (ct == null || ct.isBlank() || cid == null || cid.isBlank()) continue;
        // Skip catalogs with a required extra (e.g. search-only catalogs that cannot be fetched directly).
        boolean hasRequiredExtra = false;
        List<Object> extra = Json.arr(c.get("extra"));
        if (extra != null) {
          for (Object eo : extra) {
            Map<String, Object> em = Json.obj(eo);
            if (em != null && Boolean.TRUE.equals(em.get("isRequired"))) { hasRequiredExtra = true; break; }
          }
        }
        List<Object> extraReq = Json.arr(c.get("extraRequired"));
        if (extraReq != null && !extraReq.isEmpty()) hasRequiredExtra = true;
        if (hasRequiredExtra) continue;
        String cname = Json.str(c, "name");
        if (cname == null || cname.isBlank()) cname = cid;
        catalogs.add(new CatalogDef(ct, cid, cname.trim()));
      }
    }
    String desc = Json.str(m, "description");
    return new Addon(url, id, name, version, desc == null ? "" : desc, types, resources, streamTypes, idPrefixes, catalogs, body);
  }

  /** A title an add-on's list entry points at (an IMDb id). */
  record ListEntry(String id, String type, String title, int year, String poster) {}

  /** An add-on's own details for one of its entries that is a list of titles (e.g. Based On's "Books"). */
  record AddonList(String name, String description, List<ListEntry> entries) {}

  private static final java.util.regex.Pattern LIST_TARGET = java.util.regex.Pattern.compile("stremio:///detail/(movie|series)/(tt\\d+)");
  private static final java.util.regex.Pattern ID_TARGET = java.util.regex.Pattern.compile("(movie|series)[:/](tt\\d+)");
  private static final java.util.regex.Pattern ANY_IMDB = java.util.regex.Pattern.compile("tt\\d{5,}");
  private static final java.util.regex.Pattern TITLE_YEAR = java.util.regex.Pattern.compile("\\s*\\((\\d{4})\\)\\s*$");

  /**
   * Asks the installed add-ons whose manifest names {@code id}'s prefix for the {@code meta} resource for their
   * details, and returns them when they are a list of titles: {@code videos} whose entries open another title (an
   * inline stream's {@code stremio:///detail/<type>/<tt…>} link, or an IMDb id inside the entry id). Null otherwise.
   */
  static AddonList fetchAddonList(List<Addon> addons, String type, String id) {
    for (Addon a : addons) {
      if (!servesMeta(a, type, id)) continue;
      String url = a.baseUrl() + "/meta/" + URLEncoder.encode(type, StandardCharsets.UTF_8) + "/"
          + URLEncoder.encode(id, StandardCharsets.UTF_8).replace("+", "%20") + ".json";
      try {
        Map<String, Object> root = Json.obj(Json.parse(fetchText(url), MAX_BYTES));
        AddonList list = root == null ? null : parseAddonList(Json.obj(root.get("meta")));
        if (list != null) return list;
      } catch (IOException | Json.ParseException ignored) {
        // Try the next add-on.
      }
    }
    return null;
  }

  private static boolean servesMeta(Addon a, String type, String id) {
    Map<String, Object> m;
    try {
      m = Json.obj(Json.parse(a.rawJson(), MAX_BYTES));
    } catch (Json.ParseException e) {
      return false;
    }
    List<Object> res = m == null ? null : Json.arr(m.get("resources"));
    if (res == null) return false;
    for (Object r : res) {
      if ("meta".equals(r)) return prefixesMatch(Json.arr(m.get("idPrefixes")), id);
      Map<String, Object> ro = Json.obj(r);
      if (ro == null || !"meta".equals(Json.str(ro, "name"))) continue;
      List<Object> types = Json.arr(ro.get("types"));
      if (types != null && !types.contains(type)) continue;
      List<Object> pre = Json.arr(ro.get("idPrefixes"));
      if (prefixesMatch(pre != null ? pre : Json.arr(m.get("idPrefixes")), id)) return true;
    }
    return false;
  }

  /** Only an add-on that names the id's prefix owns it (one without prefixes would be asked about every id). */
  private static boolean prefixesMatch(List<Object> prefixes, String id) {
    if (prefixes == null) return false;
    for (Object p : prefixes) if (p instanceof String s && !s.isEmpty() && id.startsWith(s)) return true;
    return false;
  }

  static AddonList parseAddonList(Map<String, Object> meta) {
    if (meta == null) return null;
    List<Object> videos = Json.arr(meta.get("videos"));
    if (videos == null) return null;
    List<ListEntry> out = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (Object o : videos) {
      Map<String, Object> v = Json.obj(o);
      if (v == null) continue;
      String type = null, imdb = null;
      List<Object> ss = Json.arr(v.get("streams"));
      if (ss != null) for (Object so : ss) {
        Map<String, Object> s = Json.obj(so);
        String ext = s == null ? null : Json.str(s, "externalUrl");
        java.util.regex.Matcher mt = ext == null ? null : LIST_TARGET.matcher(ext);
        if (mt != null && mt.find()) { type = mt.group(1); imdb = mt.group(2); break; }
      }
      String vid = nz(Json.str(v, "id"));
      if (imdb == null) {
        java.util.regex.Matcher mt = ID_TARGET.matcher(vid);
        if (mt.find()) { type = mt.group(1); imdb = mt.group(2); }
      }
      if (imdb == null) {
        java.util.regex.Matcher mt = ANY_IMDB.matcher(vid);
        if (mt.find()) { type = "movie"; imdb = mt.group(); }
      }
      if (imdb == null || !seen.add(imdb)) continue;
      String title = nz(Json.str(v, "title"));
      if (title.isBlank()) title = nz(Json.str(v, "name"));
      int year = 0;
      java.util.regex.Matcher ym = TITLE_YEAR.matcher(title);
      if (ym.find()) {
        year = Integer.parseInt(ym.group(1));
        title = title.substring(0, ym.start());
      }
      String thumb = Json.str(v, "thumbnail");
      out.add(new ListEntry(imdb, type, title.isBlank() ? imdb : title.trim(), year,
          thumb != null && thumb.startsWith("https://") ? thumb : null));
    }
    if (out.isEmpty()) return null;
    return new AddonList(nz(Json.str(meta, "name")), nz(Json.str(meta, "description")), out);
  }

  /** Fetches a catalog page from an add-on ({@code /catalog/<type>/<id>.json}) and converts metas to cards. */
  static List<MediaCatalog.MediaCard> fetchCatalog(Addon addon, CatalogDef cat) throws IOException {
    String url = addon.baseUrl() + "/catalog/" + URLEncoder.encode(cat.type(), StandardCharsets.UTF_8).replace("+", "%20")
        + "/" + URLEncoder.encode(cat.id(), StandardCharsets.UTF_8).replace("+", "%20") + ".json";
    String body = fetchText(url);
    Map<String, Object> root;
    try {
      root = Json.obj(Json.parse(body, MAX_BYTES));
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid catalog JSON: " + ex.getMessage());
    }
    List<Object> metas = root == null ? null : Json.arr(root.get("metas"));
    List<MediaCatalog.MediaCard> out = new ArrayList<>();
    if (metas == null) return out;
    for (Object o : metas) {
      Map<String, Object> mo = Json.obj(o);
      if (mo == null) continue;
      MediaCatalog.MediaCard card = Cinemeta.toCard(mo, cat.type());
      if (card == null) {
        // Fallback for non-IMDb add-on catalog items (e.g. Kitsu, TMDB, custom add-on IDs)
        String id = Json.str(mo, "id");
        String name = Json.str(mo, "name");
        if (id == null || id.isBlank() || name == null || name.isBlank()) continue;
        String poster = Json.str(mo, "poster");
        String bg = Json.str(mo, "background");
        if (poster != null && poster.startsWith("https://")) MediaCatalog.POSTERS.putIfAbsent(id, poster);
        if (bg != null && bg.startsWith("https://")) MediaCatalog.BACKGROUNDS.putIfAbsent(id, bg);
        boolean series = "series".equalsIgnoreCase(cat.type()) || "series".equalsIgnoreCase(Json.str(mo, "type"));
        String rel = Json.str(mo, "releaseInfo");
        if (rel == null || rel.isBlank()) rel = Json.str(mo, "year");
        int yr = 0;
        if (rel != null) {
          java.util.regex.Matcher ym = java.util.regex.Pattern.compile("(\\d{4})").matcher(rel);
          if (ym.find()) yr = Integer.parseInt(ym.group(1));
        }
        Object ratObj = mo.get("imdbRating");
        String rat = ratObj == null ? "" : String.valueOf(ratObj);
        if ("0".equals(rat) || "0.0".equals(rat) || "null".equals(rat)) rat = "";
        int h = id.hashCode();
        java.awt.Color top = java.awt.Color.getHSBColor(((h >>> 8) & 0xFF) / 255f, 0.55f, 0.42f);
        java.awt.Color bot = java.awt.Color.getHSBColor(((h >>> 16) & 0xFF) / 255f, 0.45f, 0.14f);
        card = new MediaCatalog.MediaCard(id, name.trim(), series ? "Series" : "Movie", yr, rat, "HD", "", "",
            nz(Json.str(mo, "description")), null, null, null, 0.0, top, bot, null);
        MediaCatalog.KNOWN.putIfAbsent(id, card);
      }
      out.add(card);
      if (out.size() >= 30) break;
    }
    return out;
  }

  private static List<String> strings(List<Object> l) {
    List<String> out = new ArrayList<>();
    if (l != null) for (Object o : l) if (o instanceof String s) out.add(s);
    return out;
  }

  /** Stremio video id: "tt123" for movies, "tt123:season:episode" for series episodes. */
  static String videoId(String imdbId, Integer season, Integer episode) {
    if (season == null || episode == null) return imdbId;
    return imdbId + ":" + season + ":" + episode;
  }

  /** Request headers add-ons asked for (behaviorHints.proxyHeaders.request), by stream URL. */
  static final Map<String, Map<String, String>> REQUEST_HEADERS = new java.util.concurrent.ConcurrentHashMap<>();

  /** The player source for an add-on stream URL, carrying the headers the add-on asked for (as mpv properties). */
  static PlayerOverlay.Source sourceFor(String url) {
    Map<String, String> headers = url == null ? null : REQUEST_HEADERS.get(url);
    if (headers == null || headers.isEmpty()) return PlayerOverlay.Source.of(url);
    Map<String, String> props = new java.util.LinkedHashMap<>();
    StringBuilder extra = new StringBuilder();
    for (Map.Entry<String, String> h : headers.entrySet()) {
      String k = h.getKey().replace("\r", "").replace("\n", "").trim();
      String v = h.getValue().replace("\r", " ").replace("\n", " ").trim();
      if (k.isEmpty() || v.isEmpty()) continue;
      if (k.equalsIgnoreCase("user-agent")) props.put("user-agent", v);
      else if (k.equalsIgnoreCase("referer") || k.equalsIgnoreCase("referrer")) props.put("referrer", v);
      else extra.append(k).append(": ").append(v).append('\n');
    }
    if (extra.length() > 0) props.put("http-header-fields", extra.toString());
    return new PlayerOverlay.Source(url, props, List.of(), 0, null);
  }

  static List<Stream> fetchStreams(Addon addon, String type, String videoId) throws IOException {
    String url = addon.baseUrl() + "/stream/" + type + "/"
        + URLEncoder.encode(videoId, StandardCharsets.UTF_8).replace("+", "%20").replace("%3A", ":") + ".json";
    String body = fetchText(url);
    Map<String, Object> root;
    try {
      root = Json.obj(Json.parse(body, MAX_BYTES));
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid stream response: " + ex.getMessage());
    }
    List<Object> list = root == null ? null : Json.arr(root.get("streams"));
    List<Stream> out = new ArrayList<>();
    if (list == null) return out;
    for (Object o : list) {
      Map<String, Object> so = Json.obj(o);
      if (so == null) continue;
      String surl = Json.str(so, "url");
      String hash = Json.str(so, "infoHash");
      if (surl != null && !(surl.startsWith("https://") || surl.startsWith("http://"))) surl = null;
      if (hash != null && !hash.matches("^[0-9a-fA-F]{40}$")) hash = null;
      if (surl == null && hash == null) continue; // externalUrl / ytId etc. are not playable here
      Long idx = Json.num(so, "fileIdx");
      // behaviorHints.proxyHeaders.request: headers the stream URL needs (User-Agent, Referer...).
      Map<String, Object> hints = Json.obj(so.get("behaviorHints"));
      Map<String, Object> proxy = hints == null ? null : Json.obj(hints.get("proxyHeaders"));
      Map<String, Object> req = proxy == null ? null : Json.obj(proxy.get("request"));
      if (surl != null && req != null && !req.isEmpty()) {
        Map<String, String> h = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> e : req.entrySet()) if (e.getValue() instanceof String v) h.put(e.getKey(), v);
        if (!h.isEmpty()) REQUEST_HEADERS.put(surl, Map.copyOf(h));
      }
      String title = Json.str(so, "title");
      if (title == null) title = Json.str(so, "description");
      out.add(new Stream(addon.name(), nz(Json.str(so, "name")), nz(title), surl,
          hash == null ? null : hash.toLowerCase(Locale.ROOT), idx == null ? null : idx.intValue(),
          strings(Json.arr(so.get("sources")))));
      if (out.size() >= 200) break;
    }
    return out;
  }

  /**
   * Stream lookups get their own pool, large enough to ask every installed add-on at once (it is network wait,
   * not CPU), so they neither queue behind each other nor behind catalog loading on {@link #EXECUTOR}.
   */
  private static final ExecutorService STREAMS = Executors.newFixedThreadPool(24, r -> {
    Thread t = new Thread(r, "cosmistream-addon-streams");
    t.setDaemon(true);
    return t;
  });

  /** Recent stream answers (add-on + title / episode), so reopening a title or flipping episodes is instant. */
  private record CachedStreams(List<Stream> streams, long at) {}
  private static final Map<String, CachedStreams> STREAM_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
  private static final long STREAM_CACHE_MS = 10 * 60 * 1000L;

  static CompletableFuture<List<Stream>> fetchStreamsAsync(Addon addon, String type, String videoId) {
    String key = addon.manifestUrl() + "|" + type + "|" + videoId;
    CachedStreams hit = STREAM_CACHE.get(key);
    if (hit != null && System.currentTimeMillis() - hit.at() < STREAM_CACHE_MS) {
      return CompletableFuture.completedFuture(hit.streams());
    }
    return CompletableFuture.supplyAsync(() -> {
      try {
        List<Stream> found = fetchStreams(addon, type, videoId);
        // Keep non-empty answers only, so an add-on that was briefly down is asked again next time.
        if (!found.isEmpty()) {
          if (STREAM_CACHE.size() > 400) STREAM_CACHE.clear();
          STREAM_CACHE.put(key, new CachedStreams(List.copyOf(found), System.currentTimeMillis()));
        }
        return found;
      } catch (IOException ex) {
        throw new java.util.concurrent.CompletionException(ex);
      }
    }, STREAMS);
  }

  private static String nz(String s) { return s == null ? "" : s; }

  // ---- persistence: one manifest URL per line + cached manifest JSON ----------

  static List<Addon> loadInstalled(Path configDir) {
    List<Addon> out = new ArrayList<>();
    Path list = configDir.resolve("addons.txt");
    if (!Files.exists(list)) return out;
    try {
      for (String line : SecretStore.readLines(list)) {
        String url = line.trim();
        if (url.isEmpty()) continue;
        Path cache = cacheFile(configDir, url);
        try {
          if (Files.exists(cache)) out.add(parseManifest(url, Files.readString(cache, StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException ignored) {
          // skip one bad cached manifest instead of failing add-on loading entirely
        }
      }
    } catch (IOException e) {
      System.err.println("Could not read the installed add-ons: " + e.getMessage());
    }
    return out;
  }

  static void saveInstalled(Path configDir, List<Addon> addons) throws IOException {
    Files.createDirectories(configDir.resolve("addons"));
    List<String> lines = new ArrayList<>();
    for (Addon a : addons) {
      lines.add(a.manifestUrl());
      SecureFiles.writeString(cacheFile(configDir, a.manifestUrl()), a.rawJson());
    }
    // Add-on manifest URLs often embed debrid / API keys: owner-only.
    SecureFiles.restrictDir(configDir.resolve("addons"));
    SecretStore.writeString(configDir.resolve("addons.txt"), lines.isEmpty() ? "" : String.join("\n", lines) + "\n");
  }

  private static Path cacheFile(Path configDir, String url) {
    return configDir.resolve("addons").resolve(Integer.toHexString(url.hashCode()) + ".json");
  }
}
