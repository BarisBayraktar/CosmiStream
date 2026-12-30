package app.cosmistream;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Stalker / Ministra portals (the middleware of MAG set-top boxes) as a Live TV playlist. The portal is addressed
 * like a MAG box: a MAC address in a cookie, MAG headers, a handshake for a session token, then the channel list.
 * Stream addresses are short-lived, so channels are {@code stalker:<cmd>} placeholders that {@link #resolve} turns
 * into a playable address (create_link) when a channel starts. Kept as the playlist link
 * {@code stalker://<portal>?mac=<MAC>} (Settings stores it like any playlist URL).
 */
final class Stalker {
  private Stalker() {}

  /** The portal refused the MAC address (not registered with the provider, or expired). */
  static final class Refused extends IOException {
    Refused(String msg) { super(msg); }
  }

  record Portal(String url, String mac) {
    String pref() {
      return "stalker://" + URLEncoder.encode(url, StandardCharsets.UTF_8) + "?mac=" + URLEncoder.encode(mac, StandardCharsets.UTF_8);
    }
  }

  private static final Pattern MAC = Pattern.compile("^([0-9A-F]{2}:){5}[0-9A-F]{2}$");

  /** A portal from what the user typed (address + MAC), or null when either is unusable. */
  static Portal portal(String address, String mac) {
    String u = address == null ? "" : address.trim();
    if (u.isEmpty()) return null;
    if (!u.matches("(?i)https?://.*")) u = "http://" + u;
    while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
    String m = mac == null ? "" : mac.trim().toUpperCase(Locale.ROOT).replace('-', ':');
    if (!MAC.matcher(m).matches()) return null;
    try {
      if (URI.create(u).getHost() == null) return null;
    } catch (IllegalArgumentException e) {
      return null;
    }
    return new Portal(u, m);
  }

  /** The portal of a {@code stalker://} playlist link, else null. */
  static Portal parse(String pref) {
    if (pref == null || !pref.startsWith("stalker://")) return null;
    String rest = pref.substring("stalker://".length());
    int q = rest.indexOf("?mac=");
    if (q < 0) return null;
    return portal(URLDecoder.decode(rest.substring(0, q), StandardCharsets.UTF_8),
        URLDecoder.decode(rest.substring(q + 5), StandardCharsets.UTF_8));
  }

  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
      .followRedirects(HttpClient.Redirect.NORMAL).build();
  private static final String UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3";

  /** A signed-in session: the API address that answered and its token. */
  private record Session(String api, String token) {}

  private static final Map<Portal, Session> SESSIONS = new ConcurrentHashMap<>();

  /** The API addresses to try for a portal address ("…/c" → "…/portal.php"; "…/stalker_portal/c" → "…/server/load.php"). */
  private static List<String> apis(String url) {
    String root = url.replaceAll("(?i)/c$", "");
    if (root.toLowerCase(Locale.ROOT).endsWith("/stalker_portal")) return List.of(root + "/server/load.php");
    return List.of(root + "/portal.php", root + "/server/load.php", root + "/stalker_portal/server/load.php");
  }

  private static Map<String, Object> call(Portal p, String api, String token, String query) throws IOException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(api + "?" + query + "&JsHttpRequest=1-xml"))
        .timeout(Duration.ofSeconds(20))
        .header("User-Agent", UA)
        .header("X-User-Agent", "Model: MAG250; Link: WiFi")
        .header("Referer", p.url() + "/")
        .header("Cookie", "mac=" + URLEncoder.encode(p.mac(), StandardCharsets.UTF_8) + "; stb_lang=en; timezone=UTC")
        .GET();
    if (token != null) b.header("Authorization", "Bearer " + token);
    try {
      // get_all_channels answers can be tens of MB on a slow portal.
      HttpResponse<String> r = HttpBodies.text(HTTP, b.build(), 48 * 1024 * 1024, Duration.ofSeconds(200));
      if (r.statusCode() == 401 || r.statusCode() == 403) throw new Refused("The portal refused this MAC address");
      if (r.statusCode() / 100 != 2) throw new IOException("Portal answered HTTP " + r.statusCode());
      Object root = Json.parse(r.body(), 48 * 1024 * 1024);
      Map<String, Object> m = Json.obj(root);
      if (m == null) throw new IOException("Not a Stalker portal");
      return m;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    } catch (Json.ParseException e) {
      throw new IOException("Not a Stalker portal");
    }
  }

  private static Session session(Portal p, boolean fresh) throws IOException {
    if (!fresh) {
      Session s = SESSIONS.get(p);
      if (s != null) return s;
    }
    IOException last = new IOException("Not a Stalker portal");
    for (String api : apis(p.url())) {
      try {
        Map<String, Object> hs = call(p, api, null, "type=stb&action=handshake&token=");
        Map<String, Object> js = Json.obj(hs.get("js"));
        String token = js == null ? null : Json.str(js, "token");
        if (token == null || token.isBlank()) continue;
        Map<String, Object> prof = Json.obj(call(p, api, token, "type=stb&action=get_profile&hd=1&stb_type=MAG250&num_banks=2&ver=").get("js"));
        if (prof != null && "1".equals(String.valueOf(prof.get("blocked")))) {
          throw new Refused("The portal has blocked this MAC address");
        }
        Session s = new Session(api, token);
        SESSIONS.put(p, s);
        return s;
      } catch (Refused r) {
        throw r;
      } catch (IOException e) {
        last = e;
      }
    }
    throw last;
  }

  /** The portal's live channels as M3U text (groups from its genres, guide ids, logos), for the playlist parser. */
  static String liveM3u(Portal p) throws IOException {
    Session s = session(p, true);
    Map<String, String> genres = new HashMap<>();
    Object g = call(p, s.api(), s.token(), "type=itv&action=get_genres").get("js");
    List<Object> gl = Json.arr(g);
    if (gl != null) for (Object o : gl) {
      Map<String, Object> m = Json.obj(o);
      if (m != null) genres.put(String.valueOf(m.get("id")), Json.str(m, "title"));
    }
    Map<String, Object> js = Json.obj(call(p, s.api(), s.token(), "type=itv&action=get_all_channels").get("js"));
    List<Object> data = js == null ? null : Json.arr(js.get("data"));
    if (data == null || data.isEmpty()) throw new IOException("The portal sent no channels for this MAC address");
    StringBuilder sb = new StringBuilder("#EXTM3U\n");
    for (Object o : data) {
      Map<String, Object> c = Json.obj(o);
      if (c == null) continue;
      String name = str(c, "name").trim();
      String cmd = str(c, "cmd").trim();
      if (name.isEmpty() || cmd.isEmpty()) continue;
      String logo = str(c, "logo");
      sb.append("#EXTINF:-1 tvg-id=\"").append(attr(str(c, "xmltv_id")))
          .append("\" tvg-name=\"").append(attr(name))
          .append("\" tvg-logo=\"").append(attr(logo.startsWith("http") ? logo : ""))
          .append("\" group-title=\"").append(attr(genres.getOrDefault(String.valueOf(c.get("tv_genre_id")), ""))).append("\",")
          .append(name.replace('\n', ' ')).append('\n')
          .append("http://stalker.invalid/").append(URLEncoder.encode(p.pref(), StandardCharsets.UTF_8))
          .append("/").append(URLEncoder.encode(cmd, StandardCharsets.UTF_8)).append('\n');
    }
    return sb.toString();
  }

  /** True for a channel placeholder made by {@link #liveM3u}. */
  static boolean isPlaceholder(String url) { return url != null && url.startsWith("http://stalker.invalid/"); }

  /** A channel placeholder's playable address (create_link; a new session when the token has expired). */
  static String resolve(String placeholder) throws IOException {
    String rest = placeholder.substring("http://stalker.invalid/".length());
    int slash = rest.indexOf('/');
    if (slash < 0) throw new IOException("Bad Stalker channel");
    Portal p = parse(URLDecoder.decode(rest.substring(0, slash), StandardCharsets.UTF_8));
    String cmd = URLDecoder.decode(rest.substring(slash + 1), StandardCharsets.UTF_8);
    if (p == null) throw new IOException("Bad Stalker channel");
    for (int attempt = 0; attempt < 2; attempt++) {
      Session s = session(p, attempt > 0);
      try {
        Map<String, Object> js = Json.obj(call(p, s.api(), s.token(),
            "type=itv&action=create_link&cmd=" + URLEncoder.encode(cmd, StandardCharsets.UTF_8)).get("js"));
        String link = js == null ? "" : str(js, "cmd").trim();
        link = link.replaceFirst("^(?i)(ffmpeg|ffrt\\d*|auto)\\s+", "");
        if (link.matches("(?i)https?://.+")) return link;
      } catch (Refused r) {
        if (attempt > 0) throw r;
      }
    }
    // Some portals put a direct address in the channel's own cmd.
    String direct = cmd.replaceFirst("^(?i)(ffmpeg|ffrt\\d*|auto)\\s+", "");
    if (direct.matches("(?i)https?://.+") && !direct.contains("localhost")) return direct;
    throw new IOException("The portal gave no address for this channel");
  }

  private static String str(Map<String, Object> m, String k) {
    Object v = m.get(k);
    return v == null ? "" : String.valueOf(v);
  }

  private static String attr(String s) { return s.replace('"', '\'').replace('\n', ' '); }
}
