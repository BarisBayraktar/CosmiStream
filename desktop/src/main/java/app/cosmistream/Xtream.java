package app.cosmistream;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Xtream Codes IPTV logins (server + username + password). A login is kept as the panel's own M3U link
 * ({@code get.php?username=…&password=…}), so it works like any playlist URL. When loaded, the channels come from the
 * panel's JSON API ({@code player_api.php}): live channels only, which keeps the list small on panels whose M3U also
 * holds thousands of films and series. The guide is the panel's {@code xmltv.php}, named in the playlist's url-tvg.
 */
final class Xtream {
  private Xtream() {}

  /** A big panel's live list (10 000+ channels) runs to several MB of JSON. */
  static final int MAX_JSON_CHARS = 48 * 1024 * 1024;

  /** The panel refused the username / password, or the account has expired. */
  static final class LoginFailed extends IOException {
    LoginFailed(String msg) { super(msg); }
  }

  record Login(String base, String user, String pass, boolean hls) {
    String playlistUrl() {
      return base + "/get.php?username=" + enc(user) + "&password=" + enc(pass) + "&type=m3u_plus&output=" + (hls ? "m3u8" : "ts");
    }

    String epgUrl() { return base + "/xmltv.php?username=" + enc(user) + "&password=" + enc(pass); }

    String api(String action) {
      return base + "/player_api.php?username=" + enc(user) + "&password=" + enc(pass) + (action == null ? "" : "&action=" + action);
    }

    String streamUrl(String id) {
      return base + "/live/" + seg(user) + "/" + seg(pass) + "/" + id + (hls ? ".m3u8" : ".ts");
    }
  }

  /**
   * The panel address as typed ("example.com:8080", "http://example.com:8080/", or a pasted get.php / player_api.php
   * link) as {@code http(s)://host[:port][/path]}, or null when it isn't one.
   */
  static String normalizeServer(String server) {
    String s = server == null ? "" : server.trim();
    if (s.isEmpty()) return null;
    if (!s.matches("(?i)https?://.*")) s = "http://" + s;
    int q = s.indexOf('?');
    if (q >= 0) s = s.substring(0, q);
    s = s.replaceAll("(?i)/(get|player_api|xmltv|panel_api)\\.php$", "");
    while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
    try {
      java.net.URI u = new java.net.URI(s);
      if (u.getHost() == null || u.getHost().isBlank()) return null;
    } catch (java.net.URISyntaxException e) {
      return null;
    }
    return s;
  }

  static Login login(String server, String user, String pass) {
    String base = normalizeServer(server);
    if (base == null || user == null || user.isBlank() || pass == null || pass.isEmpty()) return null;
    return new Login(base, user.trim(), pass, false);
  }

  /** An Xtream panel's M3U link ({@code …/get.php?username=…&password=…}) as a login, else null. */
  static Login parse(String url) {
    if (url == null) return null;
    int q = url.indexOf('?');
    if (q < 0 || !url.substring(0, q).toLowerCase(Locale.ROOT).endsWith("/get.php")) return null;
    Map<String, String> p = new HashMap<>();
    for (String kv : url.substring(q + 1).split("&")) {
      int eq = kv.indexOf('=');
      if (eq <= 0) continue;
      p.put(kv.substring(0, eq).toLowerCase(Locale.ROOT), URLDecoder.decode(kv.substring(eq + 1), StandardCharsets.UTF_8));
    }
    String base = normalizeServer(url.substring(0, q));
    String user = p.get("username");
    String pass = p.get("password");
    if (base == null || user == null || user.isEmpty() || pass == null || pass.isEmpty()) return null;
    String out = p.getOrDefault("output", "ts").toLowerCase(Locale.ROOT);
    return new Login(base, user, pass, out.equals("m3u8") || out.equals("hls"));
  }

  /** GETs a URL as text (the panel API's JSON). */
  interface Fetcher {
    String get(String url) throws IOException;
  }

  /**
   * The panel's live channels as M3U text (tvg-id, logo, category as group, url-tvg = the panel's guide), for the
   * ordinary playlist parser. Throws {@link LoginFailed} for a refused login; other IOExceptions when the API isn't
   * there (the caller can then fall back to the M3U link).
   */
  static String liveM3u(Login l, Fetcher http) throws IOException {
    Map<String, Object> info = Json.obj(json(http.get(l.api(null))));
    Map<String, Object> user = info == null ? null : Json.obj(info.get("user_info"));
    if (user == null) throw new IOException("Not an Xtream Codes panel");
    String auth = String.valueOf(user.get("auth"));
    if (!auth.equals("1") && !auth.equals("1.0") && !auth.equals("true")) throw new LoginFailed("Wrong username or password");
    String status = user.get("status") == null ? "" : String.valueOf(user.get("status"));
    if (!status.isEmpty() && !status.equalsIgnoreCase("Active")) throw new LoginFailed("Account " + status.toLowerCase(Locale.ROOT));

    // Catch-up: the server's time zone, for its timeshift addresses.
    Map<String, Object> server = info == null ? null : Json.obj(info.get("server_info"));
    String tz = server == null ? "" : str(server, "timezone");
    Map<String, String> groups = new HashMap<>();
    List<Object> cats = Json.arr(json(http.get(l.api("get_live_categories"))));
    if (cats != null) {
      for (Object o : cats) {
        Map<String, Object> c = Json.obj(o);
        if (c != null && c.get("category_id") != null) groups.put(idOf(c.get("category_id")), str(c, "category_name"));
      }
    }
    List<Object> streams = Json.arr(json(http.get(l.api("get_live_streams"))));
    if (streams == null) throw new IOException("The panel sent no channel list");
    StringBuilder sb = new StringBuilder("#EXTM3U url-tvg=\"").append(l.epgUrl()).append("\"\n");
    for (Object o : streams) {
      Map<String, Object> s = Json.obj(o);
      if (s == null || s.get("stream_id") == null) continue;
      String name = str(s, "name").replace('\n', ' ').replace('\r', ' ').trim();
      if (name.isEmpty()) continue;
      sb.append("#EXTINF:-1 tvg-id=\"").append(attr(str(s, "epg_channel_id")))
          .append("\" tvg-name=\"").append(attr(name))
          .append("\" tvg-logo=\"").append(attr(str(s, "stream_icon")))
          .append("\" group-title=\"").append(attr(groups.getOrDefault(idOf(s.get("category_id")), ""))).append("\"")
          .append(archive(s, tz)).append(",")
          .append(name).append('\n')
          .append(l.streamUrl(idOf(s.get("stream_id")))).append('\n');
    }
    return sb.toString();
  }

  /** Catch-up attributes of an archived channel (tv_archive = 1): Xtream timeshift, its days and time zone. */
  private static String archive(Map<String, Object> s, String tz) {
    String on = idOf(s.get("tv_archive"));
    if (!on.equals("1")) return "";
    String days = idOf(s.get("tv_archive_duration"));
    return " catchup=\"xc\" catchup-days=\"" + (days.isEmpty() ? "3" : attr(days)) + "\""
        + (tz.isBlank() ? "" : " catchup-tz=\"" + attr(tz) + "\"");
  }

  private static Object json(String text) throws IOException {
    try {
      return Json.parse(text, MAX_JSON_CHARS);
    } catch (Exception e) {
      throw new IOException("Not an Xtream Codes panel");
    }
  }

  private static String str(Map<String, Object> m, String k) {
    Object v = m.get(k);
    return v == null ? "" : String.valueOf(v);
  }

  /** Ids come as numbers or strings ("42", 42, 42.0). */
  private static String idOf(Object v) {
    if (v instanceof Number n) return Long.toString(n.longValue());
    String s = v == null ? "" : String.valueOf(v).trim();
    return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
  }

  private static String attr(String s) { return s.replace('"', '\'').replace('\n', ' '); }

  private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

  private static String seg(String s) { return enc(s).replace("+", "%20"); }
}
