package app.cosmistream;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Built-in CloudStream-style video host extractors for CosmiStream Desktop.
 * Resolves direct playable HLS ({@code .m3u8}) or MP4 streams + required HTTP headers
 * ({@code Referer}, {@code User-Agent}) from common embed hosters (Vidmoly, OK.ru, Streamtape,
 * Doodstream, Filemoon, Mixdrop, Rapidrame, and generic JWPlayer / P.A.C.K.E.R embeds) so Kodi
 * plugins (like seyirTURK) and pasted web embed links play directly in CosmiStream's mpv player.
 */
final class VideoExtractors {
  static final String BROWSER_UA =
      "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(8))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();

  private static final Pattern PACKER_RE = Pattern.compile(
      "eval\\(function\\(p,a,c,k,e,[dr]\\)\\{.*?\\}\\('((?:\\\\.|[^'\\\\])*)',\\s*(\\d+),\\s*(\\d+),\\s*'((?:\\\\.|[^'\\\\])*)'\\.split\\('\\|'\\)",
      Pattern.DOTALL);
  private static final Pattern HLS_URL_RE = Pattern.compile(
      "(https?:\\\\?/\\\\?/[^\"'\\s<>\\\\]+\\.m3u8(?:[^\"'\\s<>\\\\]*)?)", Pattern.CASE_INSENSITIVE);
  private static final Pattern MP4_URL_RE = Pattern.compile(
      "(https?:\\\\?/\\\\?/[^\"'\\s<>\\\\]+\\.mp4(?:[^\"'\\s<>\\\\]*)?)", Pattern.CASE_INSENSITIVE);
  private static final Pattern FILE_PROP_RE = Pattern.compile(
      "(?:file|src|source)\\s*[:=]\\s*[\"']((?:https?:)?//[^\"'\\s<>]+\\.(?:m3u8|mp4)[^\"'\\s<>]*)[\"']",
      Pattern.CASE_INSENSITIVE);
  private static final Pattern OKRU_OPTS_RE = Pattern.compile(
      "data-options=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
  private static final Pattern STREAMTAPE_ASSIGN_RE = Pattern.compile(
      "getElementById\\('(\\w+)'\\)\\.innerHTML\\s*=\\s*([\"'])([^\"']*)\\2\\s*\\+\\s*(?:''\\s*\\+\\s*)?\\(\\s*([\"'])([^\"']*)\\4\\s*\\)((?:\\.substring\\(\\d+\\))+)");
  private static final Pattern STREAMTAPE_SUBSTRING_RE = Pattern.compile("\\.substring\\((\\d+)\\)");
  private static final Pattern DOOD_PASS_RE = Pattern.compile("(/pass_md5/[^'\"\\s]+)", Pattern.CASE_INSENSITIVE);
  private static final Pattern DOOD_TOKEN_RE = Pattern.compile("token=([a-zA-Z0-9_-]+)", Pattern.CASE_INSENSITIVE);

  /** Host after the scheme and an optional "user@": what the connection really goes to. */
  private static final Pattern HOST_RE = Pattern.compile("^https?://(?:[^/?#@\\\\]*@)?([^/?#:@\\\\]+)", Pattern.CASE_INSENSITIVE);

  record Extracted(String url, String extractorName, Map<String, String> headers, List<String> subtitles) {}

  private VideoExtractors() {}

  /** True when {@code url} looks like an embed/hoster page that our extractors can resolve into a media stream. */
  static boolean canExtract(String url) {
    if (url == null || url.isBlank()) return false;
    String l = url.trim().toLowerCase(Locale.ROOT);
    if (!l.startsWith("http://") && !l.startsWith("https://")) return false;
    // Already a direct media file -> let mpv play it directly without extra HTTP roundtrip
    if (l.matches(".*\\.(m3u8|mp4|mkv|webm|ts|mpd)([?#].*)?$")) return false;
    return isKnownHost(hostOf(l)) || l.contains("/embed") || l.contains("videoembed") || l.contains("/e/");
  }

  /** The host of an address in lower case, or "" (so a site's name in a path or query doesn't count as the site). */
  private static String hostOf(String url) {
    Matcher m = HOST_RE.matcher(url);
    return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "";
  }

  private static boolean isOkRu(String host) {
    return host.equals("ok.ru") || host.endsWith(".ok.ru") || host.equals("odnoklassniki.ru") || host.endsWith(".odnoklassniki.ru");
  }

  private static boolean isKnownHost(String l) {
    return l.contains("vidmoly.") || isOkRu(l)
        || l.contains("streamtape.") || l.contains("strcloud.") || l.contains("shavetape.")
        || l.contains("dood.") || l.contains("d000d.") || l.contains("ds2play.") || l.contains("doodstream.")
        || l.contains("filemoon.") || l.contains("moonmov.") || l.contains("mixdrop.")
        || l.contains("rapidrame.") || l.contains("closeload.") || l.contains("molystream.")
        || l.contains("voe.sx") || l.contains("vidframe.");
  }

  /**
   * Attempts to extract a direct playable stream URL from {@code embedUrl}. Returns {@code null}
   * if the URL is already direct or couldn't be extracted (callers can fall back to the original URL).
   */
  static Extracted tryExtract(String embedUrl, String referer) {
    if (!canExtract(embedUrl)) return null;
    String url = embedUrl.trim();
    try {
      Extracted ex = extract(url, hostOf(url), referer);
      // The page decides this address: anything but a web link (file:, a local path) is not a stream.
      return ex != null && CastRelay.isHttpUrl(ex.url()) ? ex : null;
    } catch (Exception ex) {
      return null;
    }
  }

  private static Extracted extract(String url, String host, String referer) throws IOException, InterruptedException {
    if (isOkRu(host)) return extractOkRu(url);
    if (host.contains("streamtape.") || host.contains("strcloud.") || host.contains("shavetape.")) return extractStreamtape(url, referer);
    if (host.contains("dood.") || host.contains("d000d.") || host.contains("ds2play.") || host.contains("doodstream.")) return extractDood(url, referer);
    if (host.contains("vidmoly.") || host.contains("molystream.")) return extractVidmoly(url, referer);
    return extractGenericEmbed(url, referer, hostLabel(url));
  }

  static Extracted extractVidmoly(String url, String referer) throws IOException, InterruptedException {
    String html = fetchHtml(url, referer != null && !referer.isBlank() ? referer : originOf(url) + "/");
    return extractFromHtml(html, url, "Vidmoly");
  }

  static Extracted extractOkRu(String url) throws IOException, InterruptedException {
    String embed = url.replace("/video/", "/videoembed/");
    String html = fetchHtml(embed, "https://ok.ru/");
    Matcher m = OKRU_OPTS_RE.matcher(html);
    if (m.find()) {
      String opts = htmlUnescape(m.group(1));
      Extracted fromJson = parseOkRuOptions(opts, embed);
      if (fromJson != null) return fromJson;
    }
    return extractFromHtml(html, embed, "OK.ru");
  }

  /** Pure parser for OK.ru {@code data-options} JSON (unit-testable). */
  static Extracted parseOkRuOptions(String optsJson, String referer) {
    try {
      Map<String, Object> outer = Json.obj(Json.parse(optsJson, 4 * 1024 * 1024));
      if (outer == null) return null;
      Map<String, Object> fv = Json.obj(outer.get("flashvars"));
      if (fv == null) return null;
      // OK.ru sends "metadata" as a JSON string (older player) or as a JSON object (current one).
      Object rawMeta = fv.get("metadata");
      Map<String, Object> meta;
      if (rawMeta instanceof String metaStr) {
        if (metaStr.isBlank()) return null;
        meta = Json.obj(Json.parse(metaStr, 4 * 1024 * 1024));
      } else {
        meta = Json.obj(rawMeta);
      }
      if (meta == null) return null;
      String hls = Json.str(meta, "hlsManifestUrl");
      if (hls == null || hls.isBlank()) hls = Json.str(meta, "hlsMasterPlaylistUrl");
      if (hls != null && !hls.isBlank()) {
        return new Extracted(hls, "OK.ru", defaultHeaders(referer), List.of());
      }
      List<Object> vids = Json.arr(meta.get("videos"));
      if (vids != null && !vids.isEmpty()) {
        // Pick highest quality mp4 (full/hd/sd)
        String bestUrl = null;
        int bestRank = -1;
        for (Object o : vids) {
          Map<String, Object> v = Json.obj(o);
          if (v == null) continue;
          String u = Json.str(v, "url");
          String n = Json.str(v, "name");
          int r = qualityRank(n);
          if (u != null && !u.isBlank() && r >= bestRank) { bestRank = r; bestUrl = u; }
        }
        if (bestUrl != null) return new Extracted(bestUrl, "OK.ru", defaultHeaders(referer), List.of());
      }
    } catch (Exception ignored) {}
    return null;
  }

  /**
   * Streamtape writes its link with several {@code getElementById(..).innerHTML = '<left>' + ('<right>').substring(a).substring(b)}
   * statements; the ideoolink / botlink ones are decoys that point at wrong ids or expired tokens, and the
   * substring calls are chained. The player reads {@code robotlink}, so its last assignment wins.
   */
  static Extracted extractStreamtape(String url, String referer) throws IOException, InterruptedException {
    String html = fetchHtml(url, referer != null && !referer.isBlank() ? referer : originOf(url) + "/");
    Matcher m = STREAMTAPE_ASSIGN_RE.matcher(html);
    String robot = null, other = null;
    while (m.find()) {
      String right = m.group(5);
      Matcher sub = STREAMTAPE_SUBSTRING_RE.matcher(m.group(6));
      boolean ok = true;
      while (sub.find()) {
        int n = Integer.parseInt(sub.group(1));
        if (n > right.length()) { ok = false; break; }
        right = right.substring(n);
      }
      if (!ok) continue;
      String full = m.group(3) + right;
      if (full.startsWith("//")) full = "https:" + full;
      else if (!full.startsWith("http")) full = "https://" + full.replaceFirst("^/+", "");
      if (!full.contains("stream=1")) full += (full.contains("?") ? "&" : "?") + "stream=1";
      if ("robotlink".equals(m.group(1))) robot = full;
      else if (other == null && full.contains("get_video?id=")) other = full;
    }
    String pick = robot != null ? robot : other;
    if (pick != null) return new Extracted(pick, "Streamtape", defaultHeaders(url), List.of());
    return extractFromHtml(html, url, "Streamtape");
  }

  static Extracted extractDood(String url, String referer) throws IOException, InterruptedException {
    String origin = originOf(url);
    String html = fetchHtml(url, referer != null && !referer.isBlank() ? referer : origin + "/");
    Matcher pm = DOOD_PASS_RE.matcher(html);
    if (pm.find()) {
      String passUrl = origin + pm.group(1);
      String base = fetchHtml(passUrl, url).trim();
      if (base.startsWith("http://") || base.startsWith("https://")) {
        Matcher tm = DOOD_TOKEN_RE.matcher(html);
        String tok = tm.find() ? tm.group(1) : "";
        String finalUrl = base + "CosmiStream" + (tok.isEmpty() ? "" : "?token=" + tok + "&expiry=" + System.currentTimeMillis());
        return new Extracted(finalUrl, "Doodstream", defaultHeaders(origin + "/"), List.of());
      }
    }
    return extractFromHtml(html, url, "Doodstream");
  }

  static Extracted extractGenericEmbed(String url, String referer, String name) throws IOException, InterruptedException {
    String html = fetchHtml(url, referer != null && !referer.isBlank() ? referer : originOf(url) + "/");
    return extractFromHtml(html, url, name);
  }

  /** Extracts an HLS/MP4 stream URL from embed HTML (unpacking P.A.C.K.E.R obfuscated JS automatically). */
  static Extracted extractFromHtml(String html, String pageUrl, String name) {
    if (html == null || html.isBlank()) return null;
    StringBuilder corpus = new StringBuilder(html);
    Matcher pm = PACKER_RE.matcher(html);
    int unpacked = 0;
    while (pm.find() && unpacked++ < 4) {
      String u = unpackPacker(pm.group(1), Integer.parseInt(pm.group(2)), Integer.parseInt(pm.group(3)), pm.group(4));
      if (!u.isEmpty()) corpus.append('\n').append(u);
    }
    String text = corpus.toString();

    Matcher fm = FILE_PROP_RE.matcher(text);
    while (fm.find()) {
      String cand = cleanExtractedUrl(fm.group(1));
      if (isValidMediaUrl(cand)) return new Extracted(cand, name, defaultHeaders(originOf(pageUrl) + "/"), List.of());
    }
    Matcher hm = HLS_URL_RE.matcher(text);
    while (hm.find()) {
      String cand = cleanExtractedUrl(hm.group(1));
      if (isValidMediaUrl(cand)) return new Extracted(cand, name, defaultHeaders(originOf(pageUrl) + "/"), List.of());
    }
    Matcher mm = MP4_URL_RE.matcher(text);
    while (mm.find()) {
      String cand = cleanExtractedUrl(mm.group(1));
      if (isValidMediaUrl(cand)) return new Extracted(cand, name, defaultHeaders(originOf(pageUrl) + "/"), List.of());
    }
    return null;
  }

  /** Dean Edwards P.A.C.K.E.R unpacker (used by Vidmoly, Filemoon, Mixdrop, Rapidrame, etc.). */
  static String unpackPacker(String p, int a, int c, String kPipe) {
    if (p == null || kPipe == null || a < 2 || a > 62) return "";
    String payload = p.replace("\\'", "'").replace("\\\"", "\"").replace("\\\\", "\\");
    String[] k = kPipe.split("\\|", -1);
    Map<String, String> dict = new LinkedHashMap<>();
    for (int i = 0; i < Math.min(c, k.length); i++) {
      if (!k[i].isEmpty()) dict.put(toBase(i, a), k[i]);
    }
    Matcher wm = Pattern.compile("\\b\\w+\\b").matcher(payload);
    StringBuilder sb = new StringBuilder();
    while (wm.find()) {
      String w = wm.group();
      String rep = dict.getOrDefault(w, w);
      wm.appendReplacement(sb, Matcher.quoteReplacement(rep));
    }
    wm.appendTail(sb);
    return sb.toString();
  }

  private static String toBase(int num, int radix) {
    if (num == 0) return "0";
    final String chars = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    StringBuilder sb = new StringBuilder();
    int n = num;
    while (n > 0) {
      sb.append(chars.charAt(n % radix));
      n /= radix;
    }
    return sb.reverse().toString();
  }

  private static String fetchHtml(String url, String referer) throws IOException, InterruptedException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(10))
        .header("User-Agent", BROWSER_UA)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .GET();
    if (referer != null && !referer.isBlank()) b.header("Referer", referer);
    HttpResponse<java.io.InputStream> resp = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
    try (java.io.InputStream in = resp.body()) {
      if (resp.statusCode() / 100 != 2) throw new IOException("HTTP " + resp.statusCode());
      String ct = resp.headers().firstValue("content-type").orElse("").toLowerCase(Locale.ROOT);
      if (ct.startsWith("video/") || ct.startsWith("audio/") || ct.contains("mpegurl") || ct.contains("octet-stream")) {
        throw new IOException("Already a direct media stream");
      }
      java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
      byte[] chunk = new byte[8192];
      int total = 0, n;
      while ((n = in.read(chunk)) >= 0) {
        total += n;
        if (total > 2 * 1024 * 1024) break;
        buf.write(chunk, 0, n);
      }
      return buf.toString(StandardCharsets.UTF_8);
    }
  }

  private static Map<String, String> defaultHeaders(String referer) {
    Map<String, String> h = new LinkedHashMap<>();
    h.put("user-agent", BROWSER_UA);
    if (referer != null && !referer.isBlank()) h.put("referrer", referer);
    return h;
  }

  private static String cleanExtractedUrl(String u) {
    String s = u.replace("\\/", "/").trim();
    if (s.startsWith("//")) s = "https:" + s;
    return s;
  }

  private static boolean isValidMediaUrl(String u) {
    if (u == null || (!u.startsWith("http://") && !u.startsWith("https://"))) return false;
    String l = u.toLowerCase(Locale.ROOT);
    return !l.contains("preview") && !l.contains("thumbnail") && !l.contains("sprite");
  }

  private static int qualityRank(String q) {
    if (q == null) return 0;
    return switch (q.toLowerCase(Locale.ROOT)) {
      case "ultra", "4k", "2160p" -> 6;
      case "full", "1080p" -> 5;
      case "hd", "720p" -> 4;
      case "sd", "480p" -> 3;
      case "low", "360p" -> 2;
      case "lowest", "mobile", "240p" -> 1;
      default -> 0;
    };
  }

  private static String originOf(String url) {
    try {
      URI u = URI.create(url);
      return u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
    } catch (Exception ex) {
      return "https://example.com";
    }
  }

  private static String hostLabel(String url) {
    try {
      String h = URI.create(url).getHost();
      return h == null ? "Extractor" : h.replaceFirst("^www\\.", "");
    } catch (Exception ex) {
      return "Extractor";
    }
  }

  private static String htmlUnescape(String s) {
    return s.replace("&quot;", "\"").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&#39;", "'");
  }
}
