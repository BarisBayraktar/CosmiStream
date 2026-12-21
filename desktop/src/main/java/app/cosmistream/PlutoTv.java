package app.cosmistream;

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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Client for Pluto TV's free, ad-supported live channels (the same public endpoints its web player uses).
 * A session from {@code boot.pluto.tv} carries the stitcher host, the stitcher parameters and a JWT; channels,
 * categories and the now/next guide come from {@code service-channels}. Pluto decides the region from the
 * client's IP address and nothing here tries to change that: outside its regions the channel list is empty.
 * All calls block; run them off the EDT.
 */
final class PlutoTv {
  static final String APP_VERSION = "9.10.0";
  private static final String DEVICE_VERSION = "120.0.0";
  private static final String CHANNELS_BASE = "https://service-channels.clusters.pluto.tv";
  private static final Duration TIMEOUT = Duration.ofSeconds(20);
  private static final int MAX_BYTES = 16 * 1024 * 1024;
  private static final HttpClient HTTP = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();

  /** A boot session; {@code expiresAt} follows the server's {@code refreshInSec}. */
  record Session(String token, String stitcher, String stitcherParams, String channelsBase, String countryCode,
                 String activeRegion, Instant expiresAt) {
    boolean expired() { return Instant.now().isAfter(expiresAt); }
  }

  record Channel(String id, String name, int number, String summary, List<String> categoryIds, String logo) {}

  record Category(String id, String name) {}

  /** What is on now and next (titles; empty when unknown). */
  record NowNext(String now, String next) {}

  private final Path clientIdFile;
  private String clientId;
  private volatile Session session;

  PlutoTv(Path configDir) {
    this.clientIdFile = configDir.resolve("pluto_client_id");
  }

  /** A random device id, generated once and kept in the config dir (Pluto's web player does the same). */
  synchronized String clientId() {
    if (clientId != null) return clientId;
    try {
      if (Files.exists(clientIdFile)) {
        String s = Files.readString(clientIdFile, StandardCharsets.UTF_8).trim();
        if (s.matches("[0-9a-fA-F-]{36}")) return clientId = s;
      }
    } catch (IOException ignored) {
      // regenerate
    }
    clientId = UUID.randomUUID().toString();
    try {
      Files.createDirectories(clientIdFile.getParent());
      Files.writeString(clientIdFile, clientId + "\n", StandardCharsets.UTF_8);
    } catch (IOException ignored) {
      // keep it for this run only
    }
    return clientId;
  }

  /** The current session, booting a new one when there is none or it is about to expire. */
  Session session() throws IOException {
    Session s = session;
    if (s != null && !s.expired()) return s;
    synchronized (this) {
      if (session == null || session.expired()) session = boot();
      return session;
    }
  }

  private Session boot() throws IOException {
    String url = "https://boot.pluto.tv/v4/start?appName=web&appVersion=" + APP_VERSION
        + "&deviceVersion=" + DEVICE_VERSION + "&deviceModel=web&deviceMake=chrome&deviceType=web"
        + "&clientID=" + enc(clientId()) + "&clientModelNumber=1.0.0&serverSideAds=false&drmCapabilities=";
    return parseBoot(get(url, null));
  }

  static Session parseBoot(String body) throws IOException {
    Map<String, Object> root = obj(body);
    String token = Json.str(root, "sessionToken");
    String params = Json.str(root, "stitcherParams");
    Map<String, Object> servers = Json.obj(root.get("servers"));
    String stitcher = Json.str(servers, "stitcher");
    String channels = Json.str(servers, "channels");
    Map<String, Object> sess = Json.obj(root.get("session"));
    if (token == null || token.isBlank() || stitcher == null || !stitcher.startsWith("https://")) {
      throw new IOException("Pluto TV returned an incomplete session");
    }
    Long refresh = Json.num(root, "refreshInSec");
    long secs = refresh == null || refresh <= 0 ? 3600 : refresh;
    return new Session(token, stitcher, params == null ? "" : params,
        channels != null && channels.startsWith("https://") ? channels : CHANNELS_BASE,
        nz(Json.str(sess, "countryCode")), nz(Json.str(sess, "activeRegion")),
        Instant.now().plusSeconds(Math.max(60, secs - Math.min(300, secs / 10))));
  }

  List<Channel> channels() throws IOException {
    Session s = session();
    return parseChannels(get(s.channelsBase() + "/v2/guide/channels?channelIds=&offset=0&limit=1000&sort=number%3Aasc", s.token()));
  }

  static List<Channel> parseChannels(String body) throws IOException {
    List<Channel> out = new ArrayList<>();
    List<Object> data = Json.arr(obj(body).get("data"));
    if (data == null) return out;
    for (Object o : data) {
      Map<String, Object> m = Json.obj(o);
      String id = Json.str(m, "id");
      String name = Json.str(m, "name");
      if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}") || name == null || name.isBlank()) continue;
      Long num = Json.num(m, "number");
      List<String> cats = new ArrayList<>();
      List<Object> ca = Json.arr(m.get("categoryIDs"));
      if (ca != null) for (Object c : ca) if (c instanceof String cs) cats.add(cs);
      out.add(new Channel(id, name.trim(), num == null ? 0 : num.intValue(), nz(Json.str(m, "summary")), cats, logoOf(m)));
    }
    return out;
  }

  /** Prefers the colour PNG logo, then any logo-like image. */
  private static String logoOf(Map<String, Object> m) {
    List<Object> imgs = Json.arr(m.get("images"));
    if (imgs == null) return null;
    String fallback = null;
    for (String want : new String[]{"colorLogoPNG", "solidLogoPNG", "logo"}) {
      for (Object o : imgs) {
        Map<String, Object> im = Json.obj(o);
        String url = Json.str(im, "url");
        if (url == null || !url.startsWith("https://")) continue;
        if (want.equals(Json.str(im, "type"))) return url;
        if (fallback == null && nz(Json.str(im, "type")).toLowerCase(java.util.Locale.ROOT).contains("logo")) fallback = url;
      }
    }
    return fallback;
  }

  List<Category> categories() throws IOException {
    Session s = session();
    return parseCategories(get(s.channelsBase() + "/v2/guide/categories", s.token()));
  }

  static List<Category> parseCategories(String body) throws IOException {
    List<Category> out = new ArrayList<>();
    List<Object> data = Json.arr(obj(body).get("data"));
    if (data == null) return out;
    for (Object o : data) {
      Map<String, Object> m = Json.obj(o);
      String id = Json.str(m, "id");
      String name = Json.str(m, "name");
      if (id != null && name != null && !name.isBlank()) out.add(new Category(id, name.trim()));
    }
    return out;
  }

  /** Now / next titles for the given channels over the next four hours (requests of up to 100 ids). */
  Map<String, NowNext> nowNext(List<String> channelIds) throws IOException {
    Session s = session();
    Map<String, NowNext> out = new HashMap<>();
    String start = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    for (int i = 0; i < channelIds.size(); i += 100) {
      List<String> batch = channelIds.subList(i, Math.min(channelIds.size(), i + 100));
      String url = s.channelsBase() + "/v2/guide/timelines?start=" + enc(start) + "&channelIds="
          + enc(String.join(",", batch)) + "&duration=240";
      out.putAll(parseTimelines(get(url, s.token()), Instant.now()));
    }
    return out;
  }

  static Map<String, NowNext> parseTimelines(String body, Instant now) throws IOException {
    Map<String, NowNext> out = new LinkedHashMap<>();
    List<Object> data = Json.arr(obj(body).get("data"));
    if (data == null) return out;
    for (Object o : data) {
      Map<String, Object> m = Json.obj(o);
      String ch = Json.str(m, "channelId");
      List<Object> tl = Json.arr(m == null ? null : m.get("timelines"));
      if (ch == null || tl == null) continue;
      String cur = "";
      String nxt = "";
      for (Object t : tl) {
        Map<String, Object> e = Json.obj(t);
        Instant a = instant(Json.str(e, "start"));
        Instant b = instant(Json.str(e, "stop"));
        String title = titleOf(e);
        if (title.isEmpty() || b == null || !b.isAfter(now)) continue;
        if (cur.isEmpty() && (a == null || !a.isAfter(now))) cur = title;
        else if (nxt.isEmpty()) {
          nxt = title;
          if (!cur.isEmpty()) break;
        }
      }
      out.put(ch, new NowNext(cur, nxt));
    }
    return out;
  }

  private static String titleOf(Map<String, Object> e) {
    String title = nz(Json.str(e, "title")).trim();
    Map<String, Object> ep = Json.obj(e == null ? null : e.get("episode"));
    Map<String, Object> series = Json.obj(ep == null ? null : ep.get("series"));
    String seriesName = nz(Json.str(series, "name")).trim();
    String epName = nz(Json.str(ep, "name")).trim();
    if (title.isEmpty()) title = !seriesName.isEmpty() ? seriesName : epName;
    if (!seriesName.isEmpty() && !epName.isEmpty() && !epName.equals(seriesName) && title.equals(seriesName)) {
      title = seriesName + ": " + epName;
    }
    return title;
  }

  /** The stitched HLS URL of a channel for the current session (contains the session JWT; never log it). */
  String streamUrl(String channelId) throws IOException {
    Session s = session();
    return s.stitcher() + "/v2/stitch/hls/channel/" + enc(channelId) + "/master.m3u8?" + s.stitcherParams()
        + "&jwt=" + enc(s.token()) + "&masterJWTPassthrough=true";
  }

  private static String get(String url, String bearer) throws IOException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT)
        .header("Accept", "application/json").header("User-Agent", "CosmiStream").GET();
    if (bearer != null) b.header("Authorization", "Bearer " + bearer);
    try {
      HttpResponse<byte[]> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
      if (r.statusCode() / 100 != 2) throw new IOException("Pluto TV answered HTTP " + r.statusCode());
      if (r.body().length > MAX_BYTES) throw new IOException("Pluto TV response too large");
      return new String(r.body(), StandardCharsets.UTF_8);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
  }

  private static Map<String, Object> obj(String body) throws IOException {
    try {
      Map<String, Object> m = Json.obj(Json.parse(body, MAX_BYTES));
      if (m == null) throw new IOException("Unexpected Pluto TV response");
      return m;
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid Pluto TV response: " + ex.getMessage());
    }
  }

  private static Instant instant(String s) {
    if (s == null) return null;
    try {
      return Instant.parse(s);
    } catch (java.time.format.DateTimeParseException ex) {
      try {
        return java.time.OffsetDateTime.parse(s).toInstant();
      } catch (java.time.format.DateTimeParseException ex2) {
        return null;
      }
    }
  }

  private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

  private static String nz(String s) { return s == null ? "" : s; }
}
