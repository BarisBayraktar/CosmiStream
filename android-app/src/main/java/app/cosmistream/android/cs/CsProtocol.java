package app.cosmistream.android.cs;

import app.cosmistream.net.NetworkAddressPolicy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.IDN;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The messages between the app and the isolated plugin process ({@link CsPluginService}). Plugin code runs on
 * the other side, so the app's decoders treat every field as untrusted: sizes and counts are capped, links must
 * be http(s) (or magnet:) and must not name this device or the local network, and headers must be well formed.
 */
final class CsProtocol {
  /** 300 links with headers and subtitle lists stay well under this; the sender drops links past it. */
  static final int MAX_RESULT_BYTES = 4 * 1024 * 1024;
  /** Brackets and separators in an answer: the fullest honest one (300 links, 60 subtitles each) has about 70,000. */
  static final int MAX_RESULT_ITEMS = 150_000;
  static final int MAX_PLUGIN_BYTES = 32 * 1024 * 1024;
  static final int MAX_LINKS = 300;
  static final int MAX_SUBS = 60;
  static final int MAX_HEADERS = 32;
  static final int MAX_URL = 16 * 1024;
  private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}");
  private static final Set<String> TYPES =
      new HashSet<>(Arrays.asList("VIDEO", "M3U8", "DASH", "TORRENT", "MAGNET"));
  private static final Set<String> TRACKER_SCHEMES = new HashSet<>(Arrays.asList("udp", "http", "https", "ws", "wss"));
  private static final Pattern NUMERIC_HOST = Pattern.compile("(0x[0-9a-f]*|[0-9]+)(\\.(0x[0-9a-f]*|[0-9]+))*");
  private static final Pattern DOTTED_QUAD = Pattern.compile("((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.|$)){4}");

  private CsProtocol() {}

  /** What the plugin process is asked to search for. */
  static final class Request {
    final String sha256, name, year;
    final List<String> titles;
    final boolean isSeries;
    final Integer season, episode;

    Request(String sha256, String name, List<String> titles, String year, boolean isSeries, Integer season,
            Integer episode) {
      this.sha256 = sha256;
      this.name = name;
      this.titles = titles;
      this.year = year;
      this.isSeries = isSeries;
      this.season = season;
      this.episode = episode;
    }

    String encode() throws IOException {
      try {
        return new JSONObject().put("sha256", sha256).put("name", name).put("titles", new JSONArray(titles))
            .put("year", year).put("series", isSeries).put("season", season).put("episode", episode).toString();
      } catch (JSONException e) {
        throw new IOException(e);
      }
    }

    static Request decode(String json) throws IOException {
      try {
        JSONObject m = new JSONObject(json);
        List<String> titles = new ArrayList<>();
        JSONArray t = m.getJSONArray("titles");
        for (int i = 0; i < t.length(); i++) titles.add(t.getString(i));
        return new Request(m.getString("sha256"), m.getString("name"), titles, m.optString("year", ""),
            m.getBoolean("series"), m.has("season") ? m.getInt("season") : null,
            m.has("episode") ? m.getInt("episode") : null);
      } catch (JSONException e) {
        throw new IOException(e);
      }
    }
  }

  // ---------- Results ----------

  /** The plugin process's answer: its links, or why there are none. */
  static byte[] encodeResult(List<CsEngine.Link> links, String error) {
    try {
      JSONObject r = new JSONObject();
      if (error != null) r.put("error", cut(error, 600));
      JSONArray out = new JSONArray();
      int size = 0;
      for (CsEngine.Link l : links == null ? Collections.<CsEngine.Link>emptyList() : links) {
        if (out.length() >= MAX_LINKS) break;
        JSONArray subs = new JSONArray();
        for (CsEngine.Sub s : l.subtitles) {
          if (subs.length() >= MAX_SUBS) break;
          subs.put(new JSONObject().put("lang", s.lang).put("url", s.url));
        }
        JSONObject m = new JSONObject().put("name", l.name).put("source", l.source).put("url", l.url)
            .put("referer", l.referer).put("type", l.type).put("quality", l.quality)
            .put("headers", new JSONObject(l.headers)).put("subtitles", subs).put("matchedTitle", l.matchedTitle);
        size += m.toString().getBytes(StandardCharsets.UTF_8).length + 1;
        if (size > MAX_RESULT_BYTES - 4096) break;
        out.put(m);
      }
      r.put("links", out);
      return r.toString().getBytes(StandardCharsets.UTF_8);
    } catch (JSONException e) {
      return "{\"error\":\"the plugin's result could not be sent\"}".getBytes(StandardCharsets.UTF_8);
    }
  }

  /** The validated links, sorted as sent. Throws with the plugin's error when there are none. */
  static List<CsEngine.Link> decodeResult(String json) throws IOException {
    JSONObject r;
    try {
      if (tooManyItems(json)) throw new IOException("the plugin process sent an unreadable answer");
      r = new JSONObject(json);
    } catch (JSONException | StackOverflowError | OutOfMemoryError e) {
      throw new IOException("the plugin process sent an unreadable answer");
    }
    List<CsEngine.Link> out = new ArrayList<>();
    JSONArray raw = r.optJSONArray("links");
    for (int i = 0; raw != null && i < raw.length() && out.size() < MAX_LINKS; i++) {
      JSONObject m = raw.optJSONObject(i);
      if (m == null) continue;
      String url = str(m, "url");
      if (url == null || !safeUrl(url, true)) continue;
      String referer = str(m, "referer");
      if (referer == null || !safeUrl(referer, false)) referer = "";
      String type = str(m, "type");
      type = type == null ? "VIDEO" : type.toUpperCase(Locale.ROOT);
      if (!TYPES.contains(type)) type = "VIDEO";
      int quality = Math.max(-10, Math.min(10_000, m.optInt("quality", 0)));
      List<CsEngine.Sub> subs = new ArrayList<>();
      JSONArray rawSubs = m.optJSONArray("subtitles");
      for (int j = 0; rawSubs != null && j < rawSubs.length() && subs.size() < MAX_SUBS; j++) {
        JSONObject s = rawSubs.optJSONObject(j);
        String su = s == null ? null : str(s, "url");
        if (su == null || !safeUrl(su, false)) continue;
        String lang = str(s, "lang");
        subs.add(new CsEngine.Sub(lang == null ? null : clean(lang, 64), su));
      }
      String name = clean(str(m, "name"), 200);
      String source = clean(str(m, "source"), 200);
      out.add(new CsEngine.Link(name.isEmpty() ? source : name, source, url, referer,
          headers(m.optJSONObject("headers")), quality, type, subs, clean(str(m, "matchedTitle"), 300)));
    }
    String error = str(r, "error");
    if (out.isEmpty() && error != null) throw new IOException(clean(error, 600));
    return out;
  }

  /**
   * Bounds how many objects parsing can build, before building any. Strings are not skipped on purpose: the
   * lenient parser's comments and unquoted words would let a sender hide brackets from a smarter scan.
   */
  private static boolean tooManyItems(String json) {
    int items = 0;
    for (int i = 0; i < json.length(); i++) {
      char c = json.charAt(i);
      if ((c == '{' || c == '[' || c == ',' || c == ';') && ++items > MAX_RESULT_ITEMS) return true;
    }
    return false;
  }

  private static String str(JSONObject m, String key) {
    Object v = m.opt(key);
    return v instanceof String ? (String) v : null;
  }

  private static Map<String, String> headers(JSONObject raw) {
    Map<String, String> out = new LinkedHashMap<>();
    if (raw == null) return out;
    for (java.util.Iterator<String> keys = raw.keys(); keys.hasNext() && out.size() < MAX_HEADERS; ) {
      String k = keys.next();
      String v = str(raw, k);
      if (k == null || v == null || !HEADER_NAME.matcher(k).matches() || v.length() > 4096 || hasControl(v)) continue;
      out.put(k, v);
    }
    return out;
  }

  // ---------- Connections ----------

  /**
   * The app's connect failure ("ClassName: message", all Binder carries) as the same type again, so that
   * timeouts, unknown hosts and refusals are not retried like a reset.
   */
  static IOException remoteFailure(String message) {
    int colon = message == null ? -1 : message.indexOf(": ");
    String type = colon < 0 ? "" : message.substring(0, colon);
    String detail = colon < 0 ? message : message.substring(colon + 2);
    switch (type) {
      case "SocketTimeoutException": return new SocketTimeoutException(detail);
      case "UnknownHostException": return new UnknownHostException(detail);
      case "ConnectException": return new ConnectException(detail);
      case "IOException": return new IOException(detail);
      default: return new SocketException(message);
    }
  }

  // ---------- Cloudflare ----------

  static String encodeClearance(String userAgent, Map<String, String> cookies, long expiresAt) {
    try {
      return new JSONObject().put("ua", userAgent).put("cookies", new JSONObject(cookies))
          .put("expires", expiresAt).toString();
    } catch (JSONException e) {
      return null;
    }
  }

  static CfWebSolver.Clearance decodeClearance(String json) {
    if (json == null) return null;
    try {
      JSONObject m = new JSONObject(json);
      Map<String, String> cookies = new LinkedHashMap<>();
      JSONObject c = m.getJSONObject("cookies");
      for (java.util.Iterator<String> keys = c.keys(); keys.hasNext(); ) {
        String k = keys.next();
        cookies.put(k, c.getString(k));
      }
      return new CfWebSolver.Clearance(m.getString("ua"), cookies, m.getLong("expires"));
    } catch (JSONException e) {
      return null;
    }
  }

  // ---------- Checks ----------

  /**
   * An http(s) URL (or, for a playable link, magnet:) without control characters whose host is not this device
   * or a literal local-network address. Host names are not resolved here.
   */
  static boolean safeUrl(String url, boolean allowMagnet) {
    if (url == null || url.isEmpty() || url.length() > MAX_URL || hasControl(url)) return false;
    String l = url.toLowerCase(Locale.ROOT);
    if (allowMagnet && l.startsWith("magnet:?")) return true;
    if (!l.startsWith("http://") && !l.startsWith("https://")) return false;
    // Players and URL parsers disagree about backslashes and blanks before the path: refused.
    int from = l.indexOf("//") + 2, end = from;
    while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) {
      char c = url.charAt(end++);
      if (c == '\\' || c == ' ') return false;
    }
    try {
      return publicHostName(new URL(url).getHost());
    } catch (java.net.MalformedURLException e) {
      return false;
    }
  }

  /** A tracker address libtorrent may be given: the same host rules as for links. */
  static boolean safeTracker(String url) {
    int at = url == null ? -1 : url.indexOf("://");
    if (at < 0 || !TRACKER_SCHEMES.contains(url.substring(0, at).toLowerCase(Locale.ROOT))) return false;
    return safeUrl("http" + url.substring(at), false);
  }

  /** False for an empty, local or oddly written host, and for a literal address that is not public. */
  static boolean publicHostName(String host) {
    if (host == null || host.isEmpty() || host.length() > 260 || hasControl(host) || host.indexOf('%') >= 0) {
      return false;
    }
    String h;
    if (host.indexOf(':') >= 0) {
      h = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
      return publicLiteral(h);
    }
    try {
      h = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
    } catch (IllegalArgumentException e) {
      return false;
    }
    while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
    if (h.isEmpty() || h.equals("localhost") || h.endsWith(".localhost") || h.endsWith(".local")
        || h.endsWith(".internal") || h.endsWith(".home.arpa")) return false;
    // "2130706433", "0x7f.1" and "127.1" are all 127.0.0.1 to a resolver: only plain dotted quads pass.
    if (NUMERIC_HOST.matcher(h).matches()) return DOTTED_QUAD.matcher(h).matches() && publicLiteral(h);
    return true;
  }

  /** {@code literal} must be an IP address, so that no DNS lookup happens. */
  private static boolean publicLiteral(String literal) {
    try {
      return !NetworkAddressPolicy.INSTANCE.isNonPublic(InetAddress.getByName(literal));
    } catch (UnknownHostException e) {
      return false;
    }
  }

  static boolean hasControl(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < 0x20 || c == 0x7f) return true;
    }
    return false;
  }

  /** Drops control characters (incl. CR/LF/NUL and bidi overrides) and caps the length. */
  static String clean(String s, int max) {
    if (s == null) return "";
    StringBuilder b = new StringBuilder(Math.min(s.length(), max));
    for (int i = 0; i < s.length() && b.length() < max; i++) {
      char c = s.charAt(i);
      if (c < 0x20 || c == 0x7f || (c >= 0x202a && c <= 0x202e) || (c >= 0x2066 && c <= 0x2069)) {
        if (c == '\t') b.append(' ');
        continue;
      }
      b.append(c);
    }
    return b.toString().trim();
  }

  private static String cut(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max);
  }

  /** Reads all of {@code in}; throws past {@code max} bytes. */
  static byte[] readCapped(InputStream in, int max) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    byte[] chunk = new byte[16384];
    int n, total = 0;
    while ((n = in.read(chunk)) >= 0) {
      total += n;
      if (total > max) throw new IOException("Too large");
      buf.write(chunk, 0, n);
    }
    return buf.toByteArray();
  }
}
