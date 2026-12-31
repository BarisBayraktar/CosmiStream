package app.cosmistream;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Video-site search for the Discover page: YouTube (through yt-dlp, like the YouTube page), Dailymotion (its
 * public API), Odysee (its Lighthouse search API), Bilibili (its web search API) and Mail.ru Video (its search
 * page). Each site is isolated: one failing only drops its own hits. Non-YouTube hits are resolved to direct
 * streams with yt-dlp ({@link #resolve}) so they play in the embedded player. Blocking; call off the EDT.
 *
 * OK.ru is searched through its anonymous global search, whose page embeds the results as JSON.
 */
final class WebVideos {
  private WebVideos() {}

  static final List<String> SITES = List.of("YouTube", "Dailymotion", "Odysee", "Bilibili", "Mail.ru", "OK.ru", "Internet Archive", "PeerTube", "BitChute");
  private static final int PER_SITE = 18;
  private static final String UA = FreeSites.UA;
  private static final int MAX_ANSWER_BYTES = 8 * 1024 * 1024;

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NORMAL)
      .connectTimeout(Duration.ofSeconds(12))
      .cookieHandler(new java.net.CookieManager()) // Bilibili's API wants the cookie its home page sets
      .build();

  record Hit(String site, String url, String title, String channel, String thumb, String duration) {}

  /** Every site's hits, in {@link #SITES} order; a site that fails or times out contributes nothing. */
  static Map<String, List<Hit>> searchAll(String query) {
    ExecutorService pool = Executors.newFixedThreadPool(SITES.size(), r -> {
      Thread t = new Thread(r, "webvideos-search");
      t.setDaemon(true);
      return t;
    });
    Map<String, Future<List<Hit>>> fs = new LinkedHashMap<>();
    for (String site : SITES) fs.put(site, pool.submit(() -> search(site, query)));
    Map<String, List<Hit>> out = new LinkedHashMap<>();
    for (Map.Entry<String, Future<List<Hit>>> e : fs.entrySet()) {
      try {
        out.put(e.getKey(), e.getValue().get(45, TimeUnit.SECONDS));
      } catch (Exception ex) {
        out.put(e.getKey(), List.of());
      }
    }
    pool.shutdownNow();
    return out;
  }

  static List<Hit> search(String site, String query) throws IOException {
    String q = query == null ? "" : query.trim();
    if (q.isEmpty()) return List.of();
    return switch (site) {
      case "YouTube" -> youtube(q);
      case "Dailymotion" -> dailymotion(q);
      case "Odysee" -> odysee(q);
      case "Bilibili" -> bilibili(q);
      case "Mail.ru" -> mailru(q);
      case "OK.ru" -> okru(q);
      case "Internet Archive" -> internetArchive(q);
      case "PeerTube" -> peertube(q);
      case "BitChute" -> bitchute(q);
      default -> List.of();
    };
  }

  private static List<Hit> youtube(String q) throws IOException {
    if (!YtDlp.available()) return List.of();
    List<Hit> out = new ArrayList<>();
    for (YouTube.VideoItem v : YouTube.search(q, YouTube.Kind.VIDEOS, PER_SITE).videos()) {
      out.add(new Hit("YouTube", v.url(), v.title(), v.channel(), v.thumbnail(),
          v.durationSec() > 0 ? YouTube.duration(v.durationSec()) : null));
    }
    return out;
  }

  /** No trailers, teasers or behind-the-scenes clips from the Internet Archive (its lengths are mostly unknown). */
  private static final Pattern IA_NOT_FULL = Pattern.compile("(?i)\\b(trailer|teaser|promo|behind the scenes|making of|blooper|clip)\\b");

  /**
   * The Internet Archive's movie collections (its public advanced search, no key): fan productions (Axanar keeps
   * its films there), public-domain films and old TV. Most results carry no running time.
   */
  /** An upload's best video file on the Internet Archive: {download URL, length in seconds or ""}, or null. */
  private static final Map<String, String[]> IA_VIDEO = new java.util.concurrent.ConcurrentHashMap<>();
  private static final String[] IA_NONE = new String[0];

  /**
   * The upload's video file from its file list (archive.org/metadata): an original or derived MP4 / Matroska / WebM /
   * Ogg video, the largest; null for uploads without one (audio, books, image sets).
   */
  static String[] iaVideo(String id) {
    String[] hit = IA_VIDEO.get(id);
    if (hit != null) return hit.length == 0 ? null : hit;
    try {
      Map<String, Object> root = json("https://archive.org/metadata/" + enc(id), null);
      List<Object> files = Json.arr(root.get("files"));
      String best = null, len = "";
      long bestSize = -1;
      if (files != null) for (Object o : files) {
        Map<String, Object> f = Json.obj(o);
        String name = f == null ? null : Json.str(f, "name");
        String fmt = f == null ? "" : String.valueOf(Json.str(f, "format")).toLowerCase(Locale.ROOT);
        if (name == null || !name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mkv|webm|ogv|mov|avi|mpeg|mpg)$")) continue;
        if (fmt.contains("thumb") || fmt.contains("gif")) continue;
        long size;
        try { size = Long.parseLong(String.valueOf(Json.str(f, "size"))); } catch (NumberFormatException e) { size = 0; }
        if (size > bestSize) {
          bestSize = size;
          best = name;
          String l = Json.str(f, "length");
          len = l == null ? "" : l.replaceFirst("\\..*$", "");
        }
      }
      String[] v = best == null ? IA_NONE : new String[]{"https://archive.org/download/" + id + "/"
          + java.net.URLEncoder.encode(best, StandardCharsets.UTF_8).replace("+", "%20").replace("%2F", "/"), len};
      IA_VIDEO.put(id, v);
      return v.length == 0 ? null : v;
    } catch (IOException e) {
      return null;
    }
  }

  private static List<Hit> internetArchive(String q) throws IOException {
    String query = "title:(" + q.replaceAll("[()\":]", " ").trim() + ") AND mediatype:(movies)";
    Map<String, Object> root = json("https://archive.org/advancedsearch.php?q=" + enc(query)
        + "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=runtime&sort%5B%5D=downloads+desc&rows="
        + PER_SITE + "&output=json", null);
    List<Hit> out = new ArrayList<>();
    Map<String, Object> resp = Json.obj(root.get("response"));
    List<Object> docs = resp == null ? null : Json.arr(resp.get("docs"));
    if (docs == null) return out;
    // Only uploads with a video file (the "movies" collections also hold audio and image sets), with its length:
    // the first few uploads' file lists, all at once (one after another they outlast the details page's wait).
    List<Map<String, Object>> picked = new ArrayList<>();
    for (Object o : docs) {
      Map<String, Object> d = Json.obj(o);
      String id = Json.str(d, "identifier");
      String title = Json.str(d, "title");
      if (id == null || !id.matches("[A-Za-z0-9._-]+") || title == null || IA_NOT_FULL.matcher(title).find()) continue;
      picked.add(d);
      if (picked.size() >= 10) break;
    }
    ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, picked.size()), r -> {
      Thread t = new Thread(r, "webvideos-ia");
      t.setDaemon(true);
      return t;
    });
    List<Future<String[]>> files = new ArrayList<>();
    for (Map<String, Object> d : picked) files.add(pool.submit(() -> iaVideo(Json.str(d, "identifier"))));
    for (int i = 0; i < picked.size(); i++) {
      Map<String, Object> d = picked.get(i);
      String id = Json.str(d, "identifier");
      String title = Json.str(d, "title");
      Object creator = d.get("creator");
      String by = creator instanceof String s ? s : creator instanceof List<?> l && !l.isEmpty() ? String.valueOf(l.get(0)) : null;
      String[] video;
      try {
        video = files.get(i).get(12, TimeUnit.SECONDS);
      } catch (Exception e) {
        video = null;
      }
      if (video == null) continue;
      String rt = !video[1].isEmpty() && video[1].matches("\\d+") ? YouTube.duration(Long.parseLong(video[1]))
          : Json.str(d, "runtime");
      out.add(new Hit("Internet Archive", "https://archive.org/details/" + id, title, by,
          "https://archive.org/services/img/" + id, rt != null && rt.matches("[\\d:]+") ? rt : null));
    }
    pool.shutdownNow();
    return out;
  }

  /** A PeerTube video page on any instance ("/videos/watch/<uuid>" or the short "/w/<id>"). */
  static final Pattern PEERTUBE_URL = Pattern.compile("^https://[a-z0-9.-]+/(?:videos/watch|w)/[A-Za-z0-9-]{6,}$");

  /** PeerTube, the federated video network, through SepiaSearch (Framasoft's index of the instances; no key). */
  private static List<Hit> peertube(String q) throws IOException {
    Map<String, Object> root = json("https://sepiasearch.org/api/v1/search/videos?search=" + enc(q) + "&count=" + PER_SITE
        + "&nsfw=false", null);
    List<Hit> out = new ArrayList<>();
    List<Object> data = Json.arr(root.get("data"));
    if (data == null) return out;
    for (Object o : data) {
      Map<String, Object> v = Json.obj(o);
      String url = Json.str(v, "url");
      if (url == null || !PEERTUBE_URL.matcher(url).matches()) continue;
      Long d = Json.num(v, "duration");
      Map<String, Object> acc = Json.obj(v.get("account"));
      out.add(new Hit("PeerTube", url, Json.str(v, "name"), acc == null ? null : Json.str(acc, "displayName"),
          Json.str(v, "thumbnailUrl"), d == null ? null : YouTube.duration(d)));
    }
    return out;
  }

  /** BitChute's own search API (the one its web app uses; no key). */
  private static List<Hit> bitchute(String q) throws IOException {
    String body = "{\"offset\":0,\"limit\":" + PER_SITE + ",\"query\":" + Json.write(q)
        + ",\"sensitivity_id\":\"normal\",\"sort\":\"views\"}"; // "new", "old" or "views" ("relevance" is refused)
    Map<String, Object> root;
    try {
      HttpResponse<String> r = HttpBodies.text(HTTP, HttpRequest.newBuilder(URI.create("https://api.bitchute.com/api/beta/search/videos"))
          .timeout(Duration.ofSeconds(20)).header("User-Agent", UA).header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(body)).build(), MAX_ANSWER_BYTES, Duration.ofSeconds(45));
      if (r.statusCode() >= 400) throw new IOException("BitChute answered HTTP " + r.statusCode());
      root = Json.obj(Json.parse(r.body()));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException(e);
    } catch (Json.ParseException e) {
      throw new IOException(e);
    }
    List<Hit> out = new ArrayList<>();
    List<Object> vids = root == null ? null : Json.arr(root.get("videos"));
    if (vids == null) return out;
    for (Object o : vids) {
      Map<String, Object> v = Json.obj(o);
      String id = Json.str(v, "video_id");
      if (id == null || !id.matches("[A-Za-z0-9_-]+")) continue;
      Map<String, Object> ch = Json.obj(v.get("channel"));
      String dur = Json.str(v, "duration");
      out.add(new Hit("BitChute", "https://www.bitchute.com/video/" + id + "/", Json.str(v, "video_name"),
          ch == null ? null : Json.str(ch, "channel_name"), Json.str(v, "thumbnail_url"),
          dur != null && dur.matches("[\\d:]+") ? dur : null));
    }
    return out;
  }

  private static List<Hit> dailymotion(String q) throws IOException {
    Map<String, Object> root = json("https://api.dailymotion.com/videos?search=" + enc(q)
        + "&fields=id,title,thumbnail_360_url,duration,owner.screenname&limit=" + PER_SITE + "&family_filter=true", null);
    List<Hit> out = new ArrayList<>();
    List<Object> list = Json.arr(root.get("list"));
    if (list == null) return out;
    for (Object o : list) {
      Map<String, Object> v = Json.obj(o);
      String id = Json.str(v, "id");
      if (id == null || !id.matches("[A-Za-z0-9]+")) continue;
      Long d = Json.num(v, "duration");
      out.add(new Hit("Dailymotion", "https://www.dailymotion.com/video/" + id, Json.str(v, "title"),
          Json.str(v, "owner.screenname"), Json.str(v, "thumbnail_360_url"), d == null ? null : YouTube.duration(d)));
    }
    return out;
  }

  private static List<Hit> odysee(String q) throws IOException {
    String body = text("https://lighthouse.odysee.tv/search?s=" + enc(q) + "&size=" + PER_SITE
        + "&from=0&mediaType=video&nsfw=false&resolve=true", null);
    List<Hit> out = new ArrayList<>();
    List<Object> list;
    try {
      list = Json.arr(Json.parse(body));
    } catch (Json.ParseException e) {
      throw new IOException("Odysee: " + e.getMessage());
    }
    if (list == null) return out;
    for (Object o : list) {
      Map<String, Object> v = Json.obj(o);
      String name = Json.str(v, "name"), claim = Json.str(v, "claimId");
      if (name == null || claim == null || !claim.matches("[0-9a-f]+")) continue;
      Long fee = Json.num(v, "fee");
      if (fee != null && fee > 0) continue; // paid content
      Long d = Json.num(v, "duration");
      String channel = Json.str(v, "channel");
      out.add(new Hit("Odysee", "https://odysee.com/" + URLEncoder.encode(name, StandardCharsets.UTF_8) + ":" + claim,
          Json.str(v, "title"), channel == null ? null : channel.replaceFirst("^@", ""), Json.str(v, "thumbnail_url"),
          d == null || d <= 0 ? null : YouTube.duration(d)));
    }
    return out;
  }

  private static volatile boolean biliCookie;

  private static List<Hit> bilibili(String q) throws IOException {
    if (!biliCookie) {
      text("https://www.bilibili.com/", null);
      biliCookie = true;
    }
    Map<String, Object> root = json("https://api.bilibili.com/x/web-interface/search/type?search_type=video&page=1&keyword="
        + enc(q), "https://search.bilibili.com/");
    List<Hit> out = new ArrayList<>();
    Map<String, Object> data = Json.obj(root.get("data"));
    List<Object> list = data == null ? null : Json.arr(data.get("result"));
    if (list == null) return out;
    for (Object o : list) {
      Map<String, Object> v = Json.obj(o);
      String bvid = Json.str(v, "bvid");
      if (bvid == null || !bvid.matches("BV[0-9A-Za-z]+")) continue;
      String pic = Json.str(v, "pic");
      if (pic != null && pic.startsWith("//")) pic = "https:" + pic;
      String title = FreeSites.unescape(FreeSites.stripTags(Json.str(v, "title")));
      out.add(new Hit("Bilibili", "https://www.bilibili.com/video/" + bvid, title, Json.str(v, "author"), pic,
          Json.str(v, "duration")));
      if (out.size() >= PER_SITE) break;
    }
    return out;
  }

  private static final Pattern MAILRU_ITEM = Pattern.compile(
      "(?s)<a\\s+class=\"sp-video__video-list__preview[^\"]*\"[^>]*href=\"(/[a-z]+/[A-Za-z0-9_.-]+/video/[A-Za-z0-9_/]+\\.html)\"[^>]*"
          + "style=\"background-image: url\\('([^']+)'\\);\">(.*?)</a>(.*?)class=\"sp-video__video-list__name__text\"[^>]*>([^<]*)<");
  private static final Pattern MAILRU_DUR = Pattern.compile("class=\"sp-video__video-list__duration\">([^<]+)<");
  private static final Pattern MAILRU_USER = Pattern.compile("class=\"sp-video__video-list__user[^\"]*\"[^>]*>([^<]+)<");

  private static List<Hit> mailru(String q) throws IOException {
    String html = text("https://my.mail.ru/video/search?q=" + enc(q), null);
    List<Hit> out = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    Matcher m = MAILRU_ITEM.matcher(html);
    while (m.find() && out.size() < PER_SITE) {
      String path = m.group(1);
      if (!seen.add(path)) continue;
      String thumb = FreeSites.unescape(m.group(2));
      if (thumb.startsWith("//")) thumb = "https:" + thumb;
      Matcher d = MAILRU_DUR.matcher(m.group(3));
      int end = Math.min(html.length(), m.end() + 600);
      Matcher u = MAILRU_USER.matcher(html.substring(m.end(), end));
      out.add(new Hit("Mail.ru", "https://my.mail.ru" + path, FreeSites.unescape(m.group(5)).trim(),
          u.find() ? FreeSites.unescape(u.group(1)).trim() : null, thumb, d.find() ? d.group(1).trim() : null));
    }
    return out;
  }

  private static final Pattern OKRU_PROPS = Pattern.compile("<video-search-result data-props=\"([^\"]+)\"");

  /**
   * OK.ru: its anonymous global search (the page's own "/dk?st.cmd=anonymGlobalSearch") embeds the results as JSON
   * in a {@code video-search-result} element: name, movie id, thumbnail and duration (ms).
   */
  private static List<Hit> okru(String q) throws IOException {
    String html = text("https://ok.ru/dk?st.cmd=anonymGlobalSearch&st.mode=Movie&st.query=" + enc(q), null);
    List<Hit> out = new ArrayList<>();
    Matcher m = OKRU_PROPS.matcher(html);
    if (!m.find()) return out;
    Map<String, Object> props;
    try {
      props = Json.obj(Json.parse(FreeSites.unescape(m.group(1)), 8 * 1024 * 1024));
    } catch (Json.ParseException e) {
      throw new IOException("OK.ru: " + e.getMessage());
    }
    Map<String, Object> videos = props == null ? null : Json.obj(props.get("videos"));
    List<Object> list = videos == null ? null : Json.arr(videos.get("list"));
    if (list == null) return out;
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (Object o : list) {
      Map<String, Object> v = Json.obj(o);
      Map<String, Object> movie = v == null ? null : Json.obj(v.get("movie"));
      if (movie == null) continue;
      String id = Json.str(movie, "id");
      if (id == null || !id.matches("\\d+") || Boolean.TRUE.equals(movie.get("blocked")) || !seen.add(id)) continue;
      String title = FreeSites.unescape(firstNonNull(Json.str(movie, "title"), Json.str(v, "name")));
      title = title == null ? "OK.ru" : title.replaceAll("\\s*\\R\\s*", " · ").trim();
      Map<String, Object> thumb = Json.obj(movie.get("thumbnail"));
      String img = thumb == null ? Json.str(v, "imageUrl") : firstNonNull(Json.str(thumb, "big"), Json.str(thumb, "small"));
      Long ms = Json.num(movie, "duration");
      out.add(new Hit("OK.ru", "https://ok.ru/video/" + id, title, null, img, ms == null || ms <= 0 ? null : YouTube.duration(ms / 1000)));
      if (out.size() >= PER_SITE) break;
    }
    return out;
  }

  private static String firstNonNull(String a, String b) { return a != null && !a.isBlank() ? a : b; }

  // =========================================================================================================
  // playback
  // =========================================================================================================

  /**
   * A video page → direct stream(s) through yt-dlp: a single format with audio when there is one (≤ 1080p),
   * otherwise the best video ≤ 1080p plus the best audio as an mpv {@code audio-files} track. The format's own
   * request headers (Referer, User-Agent…) go with it.
   */
  static PlayerOverlay.Source resolve(String pageUrl, String label) throws IOException {
    if (pageUrl.startsWith("https://archive.org/details/")) {
      // The Internet Archive: its own file list names the video (yt-dlp finds nothing on some pages).
      String id = pageUrl.substring("https://archive.org/details/".length()).replaceAll("[/?#].*$", "");
      String[] v = iaVideo(id);
      if (v == null) throw new IOException("This Internet Archive upload has no video file.");
      Map<String, String> props = new LinkedHashMap<>();
      props.put("user-agent", UA);
      return new PlayerOverlay.Source(v[0], props, List.of(), 0, label);
    }
    if (pageUrl.startsWith("https://ok.ru/video/")) {
      // OK.ru: the app's own extractor (yt-dlp's breaks whenever OK.ru changes its player).
      VideoExtractors.Extracted ex = VideoExtractors.tryExtract(pageUrl.replace("/video/", "/videoembed/"), "https://ok.ru/");
      if (ex != null && ex.url() != null && !ex.url().isBlank()) {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("user-agent", UA);
        for (Map.Entry<String, String> e : ex.headers().entrySet()) props.putIfAbsent(e.getKey(), e.getValue());
        return new PlayerOverlay.Source(ex.url(), props, List.of(), 0, label);
      }
    }
    Matcher ody = Pattern.compile("^https://odysee\\.com/([^/:#?]+):([0-9a-f]+)").matcher(pageUrl);
    if (ody.find()) {
      // Odysee's API names the file directly (yt-dlp misses some uploads).
      String name = java.net.URLDecoder.decode(ody.group(1), StandardCharsets.UTF_8);
      String body = "{\"jsonrpc\":\"2.0\",\"method\":\"get\",\"params\":{\"uri\":" + Json.write("lbry://" + name + "#" + ody.group(2))
          + ",\"save_file\":false}}";
      try {
        HttpResponse<String> r = HttpBodies.text(HTTP, HttpRequest.newBuilder(URI.create("https://api.na-backend.odysee.com/api/v1/proxy?m=get"))
            .timeout(Duration.ofSeconds(25)).header("User-Agent", UA).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), MAX_ANSWER_BYTES, Duration.ofSeconds(45));
        Map<String, Object> res = Json.obj(Json.obj(Json.parse(r.body())).get("result"));
        String stream = res == null ? null : Json.str(res, "streaming_url");
        if (stream != null && stream.startsWith("https://")) {
          awaitOdyseeStream(stream);
          Map<String, String> props = new LinkedHashMap<>();
          props.put("user-agent", UA);
          props.put("referrer", "https://odysee.com/");
          return new PlayerOverlay.Source(stream, props, List.of(), 0, label);
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException("interrupted");
      } catch (OdyseeRefused refused) {
        throw refused;
      } catch (IOException | RuntimeException | Json.ParseException ignored) {
        // fall back to yt-dlp
      }
    }
    if (!YtDlp.available()) throw new IOException("Playing this needs yt-dlp. " + YtDlp.installHint());
    String out = YtDlp.run(List.of("-J", "--no-playlist", "--no-warnings", "--", pageUrl), 60, 16 * 1024 * 1024);
    Map<String, Object> info = YtDlp.json(out);
    List<Object> formats = Json.arr(info.get("formats"));
    Map<String, Object> best = null, bestVideo = null, bestAudio = null;
    int bestH = -1, bestVH = -1;
    double bestAbr = -1;
    if (formats != null) {
      for (Object o : formats) {
        Map<String, Object> f = Json.obj(o);
        if (f == null || Json.str(f, "url") == null) continue;
        String proto = String.valueOf(f.get("protocol"));
        if (!(proto.startsWith("http") || proto.startsWith("m3u8"))) continue;
        boolean v = !"none".equals(Json.str(f, "vcodec")) && Json.str(f, "vcodec") != null;
        boolean a = !"none".equals(Json.str(f, "acodec")) && Json.str(f, "acodec") != null;
        Long hl = Json.num(f, "height");
        int h = hl == null ? 0 : hl.intValue();
        if (v && a && h <= 1080 && h >= bestH) { best = f; bestH = h; }
        if (v && !a && h <= 1080 && h >= bestVH) { bestVideo = f; bestVH = h; }
        if (a && !v) {
          Object abr = f.get("abr");
          double r = abr instanceof Number n ? n.doubleValue() : 0;
          if (r >= bestAbr) { bestAudio = f; bestAbr = r; }
        }
      }
    }
    Map<String, String> props = new LinkedHashMap<>();
    String url;
    Map<String, Object> headersFrom;
    if (best != null && (bestVideo == null || bestH >= bestVH || bestAudio == null)) {
      url = Json.str(best, "url");
      headersFrom = best;
    } else if (bestVideo != null && bestAudio != null) {
      url = Json.str(bestVideo, "url");
      props.put("audio-files", Json.str(bestAudio, "url"));
      headersFrom = bestVideo;
    } else if (Json.str(info, "url") != null) {
      url = Json.str(info, "url");
      headersFrom = info;
    } else {
      throw new IOException("yt-dlp found no playable stream on " + FreeSites.host(pageUrl) + ".");
    }
    Map<String, Object> hdr = Json.obj(headersFrom.get("http_headers"));
    List<String> extra = new ArrayList<>();
    if (hdr != null) {
      for (Map.Entry<String, Object> e : hdr.entrySet()) {
        String k = e.getKey(), v = String.valueOf(e.getValue());
        if (v.contains("\r") || v.contains("\n")) continue;
        if ("user-agent".equalsIgnoreCase(k)) props.put("user-agent", v);
        else if ("referer".equalsIgnoreCase(k)) props.put("referrer", v);
        else if (!k.toLowerCase(Locale.ROOT).startsWith("sec-") && !"accept-language".equalsIgnoreCase(k)) extra.add(k + ": " + v);
      }
    }
    if (!extra.isEmpty()) props.put("http-header-fields", String.join("\n", extra));
    props.putIfAbsent("user-agent", UA);
    String title = Json.str(info, "title");
    if (pageUrl.contains("bilibili.com/")) {
      // Bilibili's CDN answers only bounded ranges (players ask for "bytes=0-" and get 403): serve both tracks
      // through the loopback proxy, which fetches them piece by piece with the right headers.
      Map<String, String> h = new LinkedHashMap<>();
      h.put("User-Agent", props.get("user-agent"));
      h.put("Referer", props.getOrDefault("referrer", "https://www.bilibili.com/"));
      String local = FreeSites.Proxy.get().register(FreeSites.RemoteFile.open(url, h));
      Map<String, String> lp = new LinkedHashMap<>();
      String audio = props.get("audio-files");
      if (audio != null) lp.put("audio-files", FreeSites.Proxy.get().register(FreeSites.RemoteFile.open(audio, h)));
      return new PlayerOverlay.Source(local, lp, List.of(), 0, label + (title == null ? "" : " · " + title));
    }
    return new PlayerOverlay.Source(url, props, List.of(), 0, label + (title == null ? "" : " · " + title));
  }

  // =========================================================================================================
  // Details-page sources
  // =========================================================================================================

  /** Sites searched for a Details page's sources (YouTube has its own "official uploads" rows there). */
  static final List<String> SOURCE_SITES = List.of("Dailymotion", "Odysee", "Bilibili", "Mail.ru", "OK.ru", "Internet Archive", "PeerTube", "BitChute");
  private static final int PER_SITE_SOURCES = 6;

  /** True for a video page of one of these sites (its Details-page row resolves through {@link #resolve}). */
  /**
   * Odysee's CDN turns requests away for a while now and then (429 "Try again later", 401 "this content cannot
   * be accessed at the moment"), which mpv only reports as exit code 1. Asks for the first bytes, waiting and
   * asking again up to three times; still refused, it says so in words.
   */
  /** Odysee's CDN kept turning the stream away: reported as is (yt-dlp would get the same answer). */
  static final class OdyseeRefused extends IOException {
    OdyseeRefused(String m) { super(m); }
  }

  private static void awaitOdyseeStream(String stream) throws IOException, InterruptedException {
    int status = 0;
    for (int attempt = 0; attempt < 4; attempt++) {
      if (attempt > 0) Thread.sleep(1500L * attempt * attempt); // 1.5 s, 6 s, 13.5 s
      try {
        HttpResponse<java.io.InputStream> r = HTTP.send(HttpRequest.newBuilder(URI.create(stream)).timeout(Duration.ofSeconds(15))
            .header("User-Agent", UA).header("Referer", "https://odysee.com/").header("Range", "bytes=0-1023")
            .GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        r.body().close(); // only the status matters; a server ignoring Range would send the whole video
        status = r.statusCode();
      } catch (IOException ex) {
        status = -1;
      }
      if (status != 429 && status != 401 && status != 503 && status != -1) return; // playable, or another error mpv reports
    }
    throw new OdyseeRefused("Odysee's servers are refusing this video right now (HTTP " + (status < 0 ? "timeout" : status)
        + "). Try again in a minute.");
  }

  static boolean isSiteUrl(String url) {
    if (url == null) return false;
    return url.startsWith("https://www.dailymotion.com/video/") || url.startsWith("https://odysee.com/")
        || url.startsWith("https://www.bilibili.com/video/") || url.startsWith("https://my.mail.ru/")
        || url.startsWith("https://ok.ru/video/") || url.startsWith("https://archive.org/details/")
        || url.startsWith("https://www.bitchute.com/video/") || PEERTUBE_URL.matcher(url).matches();
  }

  static String siteOf(String url) {
    if (url.contains("dailymotion.com")) return "Dailymotion";
    if (url.contains("odysee.com")) return "Odysee";
    if (url.contains("archive.org")) return "Internet Archive";
    if (url.contains("bitchute.com")) return "BitChute";
    if (PEERTUBE_URL.matcher(url).matches()) return "PeerTube";
    if (url.contains("bilibili.com")) return "Bilibili";
    if (url.contains("mail.ru")) return "Mail.ru";
    if (url.contains("ok.ru")) return "OK.ru";
    return "Web";
  }

  /**
   * Search text for a film ("Title") or an episode ("Series Episode title"; null for generic "Episode 3" names,
   * which match too loosely on these sites).
   */
  static String queryFor(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep) {
    String t = item.title() == null ? "" : item.title().trim();
    if (t.isEmpty()) return null;
    if (ep == null) return t;
    String et = ep.title() == null ? "" : ep.title().trim();
    if (et.isEmpty() || et.toLowerCase(Locale.ROOT).matches("(episode|part|chapter|bölüm)\\s*\\d+")) return null;
    return t + " " + et;
  }

  /**
   * Shortest upload worth listing as a source: about 60% of the title's runtime (trailers and clips share its
   * name), or 40 minutes for a film / 5 for an episode when the runtime is unknown.
   */
  static long minSecondsFor(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep) {
    long rt = seconds(ep != null && ep.duration() != null && !ep.duration().isBlank() ? ep.duration() : item.duration());
    if (rt > 0) return (long) (rt * 0.6);
    if (ep != null) return 5 * 60;
    // A film of unknown length: short films and fan productions run 10 to 25 minutes (Axanar's films), so not the
    // 40 minutes a feature would need; the title match and ABOUT_THE_FILM keep clips and reviews out.
    String g = item.genre() == null ? "" : item.genre().toLowerCase(Locale.ROOT);
    return g.contains("short") ? 3 * 60 : 15 * 60;
  }

  /** "1h 30min", "148 min", "7:33", "1:02:03" → seconds (0 when unknown). */
  static long seconds(String d) {
    if (d == null) return 0;
    String t = d.trim().toLowerCase(Locale.ROOT);
    Matcher c = Pattern.compile("^(?:(\\d+):)?(\\d+):(\\d{1,2})$").matcher(t);
    if (c.matches()) {
      long h = c.group(1) == null ? 0 : Long.parseLong(c.group(1));
      return h * 3600 + Long.parseLong(c.group(2)) * 60 + Long.parseLong(c.group(3));
    }
    long total = 0;
    Matcher h = Pattern.compile("(\\d+)\\s*h").matcher(t);
    if (h.find()) total += Long.parseLong(h.group(1)) * 3600;
    Matcher m = Pattern.compile("(\\d+)\\s*m").matcher(t);
    if (m.find()) total += Long.parseLong(m.group(1)) * 60;
    return total;
  }

  /** Hits on {@link #SOURCE_SITES} whose title has every word of {@code query}, a few per site. */
  /** Words of a video about a film (commentary, reviews, trailers) rather than of the film itself. */
  private static final Pattern ABOUT_THE_FILM = Pattern.compile("\\b(scam|review|reviews|reaction|reacts|react|explained|"
      + "analysis|breakdown|trailer|teaser|recap|summary|commentary|podcast|interview|behind the scenes|making of|lawsuit|watch party|watchalong|watch along|livestream|live stream"
      // Not a screen version at all: the book read aloud, a radio play, a game, a lecture, the music.
      + "|audiobook|audiobooks|audio book|audiolibro|audiolivro|horbuch|livre audio|audio drama|radio drama|radio play|horspiel|gameplay|lets play|let s play|walkthrough|playthrough|lecture|explicado|explicada|explicacion|resumen|resumo|riassunto|karaoke|soundtrack|full album)\\b");

  static List<Hit> sourcesFor(String query) { return sourcesFor(query, 0, false, 0); }

  /** A Details page's video-site sources: an episode matches anywhere in the title, a film must lead it. */
  static List<Hit> sourcesFor(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep) {
    String q = queryFor(item, ep);
    if (q == null) return List.of();
    return sourcesFor(q, minSecondsFor(item, ep), ep == null, ep == null ? item.year() : 0);
  }

  /**
   * A film's upload: its title starts with the film's name (after leading numbering such as "1."), and a year
   * named in it is the film's (±1).
   */
  static boolean filmTitleMatches(String film, int year, String title) {
    String want = words(film);
    if (want.isEmpty()) return false;
    String whole = words(title);
    // The film's name leads the whole title or a part of it ("Axanar — Prelude to Axanar": after the producer's /
    // series' name), with or without leading numbering ("1. Title"); a name that is itself a number stays whole
    // ("765874 - Unification (4K)" for "765874: Unification").
    List<String> candidates = new ArrayList<>();
    candidates.add(title);
    candidates.addAll(List.of(title.split("\\s+[\u2014\u2013-]\\s+|:\\s+")));
    String hay = null;
    for (String part : candidates) {
      String p = words(part);
      for (String c : new String[]{p, p.replaceFirst("^(\\d+ )+", "")}) {
        if (c.equals(want) || c.startsWith(want + " ")) {
          int at = whole.indexOf(want);
          hay = at >= 0 ? whole.substring(at) : c;
          break;
        }
      }
      if (hay != null) break;
    }
    if (hay == null) return false;
    if (year > 0) {
      Matcher y = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b").matcher(hay.substring(want.length()));
      if (y.find() && Math.abs(Integer.parseInt(y.group(1)) - year) > 1) return false;
    }
    return true;
  }

  private static final Map<String, Boolean> SHARED = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * Whether other films or series carry the film's exact name (Macbeth: 1948, 1971, 2010, 2015…), by Cinemeta's
   * search; cached. Then an upload has to name the year to count as this one.
   */
  static boolean titleShared(String film, int year) {
    String want = words(film);
    if (want.isEmpty() || year <= 0) return false;
    return SHARED.computeIfAbsent(want + "|" + year, k -> {
      for (String type : new String[]{"movie", "series"}) {
        try {
          Object root = Json.parse(text("https://v3-cinemeta.strem.io/catalog/" + type + "/top/search=" + enc(film) + ".json", null));
          for (Object o : Json.arr(Json.obj(root).get("metas"))) {
            Map<String, Object> m = Json.obj(o);
            String y = Json.str(m, "releaseInfo");
            if (!words(Json.str(m, "name")).equals(want) || y == null || !y.matches("\\d{4}.*")) continue;
            if (Math.abs(Integer.parseInt(y.substring(0, 4)) - year) > 1) return true;
          }
        } catch (Exception ignored) {
          // unknown: not treated as shared
        }
      }
      return false;
    });
  }

  private static final Pattern ANY_YEAR = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");

  /** As above, dropping uploads shorter than {@code minSeconds} (or of unknown length when a minimum is set). */
  static List<Hit> sourcesFor(String query, long minSeconds, boolean film, int year) {
    List<Hit> out = new ArrayList<>();
    if (query == null || query.isBlank()) return out;
    ExecutorService pool = Executors.newFixedThreadPool(SOURCE_SITES.size(), r -> {
      Thread t = new Thread(r, "webvideos-sources");
      t.setDaemon(true);
      return t;
    });
    Map<String, Future<List<Hit>>> fs = new LinkedHashMap<>();
    for (String site : SOURCE_SITES) fs.put(site, pool.submit(() -> search(site, query)));
    // A name other films share: only uploads that name the year are this film.
    Future<Boolean> sharedF = film && year > 0 ? pool.submit(() -> titleShared(query, year)) : null;
    boolean shared = false;
    try { shared = sharedF != null && sharedF.get(15, TimeUnit.SECONDS); } catch (Exception ignored) { }
    for (Future<List<Hit>> f : fs.values()) {
      try {
        int n = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Hit h : f.get(30, TimeUnit.SECONDS)) {
          if (h.title() == null || !relevant(query, h.title())) continue;
          if (film && !filmTitleMatches(query, year, h.title())) continue;
          if (shared && !ANY_YEAR.matcher(h.title()).find()) continue; // filmTitleMatches checked that it's the right one
          // "Star Trek AXANAR is a SCAM", a "watch party" stream: a video about it, not the film / episode itself.
          if (ABOUT_THE_FILM.matcher(words(h.title())).find() && !ABOUT_THE_FILM.matcher(words(query)).find()) continue;
          // The Internet Archive mostly has no running time: its uploads count without one.
          if (minSeconds > 0 && seconds(h.duration()) < minSeconds
              && !(h.duration() == null && "Internet Archive".equals(h.site()))) continue;
          if (!seen.add(words(h.title()) + "|" + h.duration())) continue;
          out.add(h);
          if (++n >= PER_SITE_SOURCES) break;
        }
      } catch (Exception ignored) {
        // that site contributes nothing
      }
    }
    pool.shutdownNow();
    return out;
  }

  // ---- local-language titles ("Küçük Ev - (2. Bölüm)" is Little House on the Prairie S1E2 in Turkish) --------

  /** How an episode is written per language: {code, the word in searches, a regex of its folded forms}. */
  private static final String[][] EPISODE_WORDS = {
      {"tr", "Bölüm", "bolum"}, {"de", "Folge", "folge"}, {"es", "Capítulo", "capitulo|episodio"},
      {"fr", "Épisode", "episode"}, {"it", "Episodio", "episodio|puntata"}, {"pt", "Episódio", "episodio"},
      {"ru", "серия", "серия|серии"}, {"pl", "Odcinek", "odcinek"}, {"nl", "Aflevering", "aflevering"},
  };
  /** What a language calls itself, so languagesOf() files these uploads under it. */
  static final Map<String, String> NATIVE_NAME = Map.of("tr", "Türkçe", "de", "Deutsch", "es", "Español", "fr", "Français",
      "it", "Italiano", "pt", "Português", "ru", "Русский", "pl", "Polski", "nl", "Nederlands");

  /** Lower-cased, accents and Turkish dotless/dotted i folded: "KÜÇÜK EV (5 Bölüm)" → "kucuk ev (5 bolum)". */
  static String fold(String s) {
    if (s == null) return "";
    String t = s.replace('İ', 'i').replace('I', 'i').replace('ı', 'i').toLowerCase(Locale.ROOT);
    return java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
  }

  /**
   * Uploads of a title under its name in another language: a film by that name (and year), or an episode written
   * the local way ("2. Bölüm", "Folge 2", "серия 2": the episode, or its number counted across seasons). OK.ru's
   * search is accent-sensitive, so the name is searched as written and without accents.
   */
  static List<Hit> localizedSourcesFor(String localTitle, String lang, int year, boolean film, int season, int episode,
                                       int absoluteEpisode, long minSeconds) {
    List<Hit> out = new ArrayList<>();
    if (localTitle == null || localTitle.isBlank()) return out;
    String[] ew = null;
    for (String[] w : EPISODE_WORDS) if (w[0].equals(lang)) ew = w;
    if (!film && ew == null) return out;
    java.util.LinkedHashSet<String> queries = new java.util.LinkedHashSet<>();
    if (film) {
      queries.add(localTitle);
    } else {
      queries.add(localTitle + " " + episode + ". " + ew[1]);
      if (absoluteEpisode > 0 && absoluteEpisode != episode) queries.add(localTitle + " " + absoluteEpisode + ". " + ew[1]);
    }
    for (String q : new ArrayList<>(queries)) queries.add(asciiFold(q));
    String wantTitle = fold(localTitle).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    Pattern epRe = film ? null : Pattern.compile("(?<![\\d.])0*(" + episode + (absoluteEpisode > 0 && absoluteEpisode != episode ? "|" + absoluteEpisode : "")
        + ")\\s*\\.?\\s*-?\\s*(?:" + ew[2] + ")\\b|\\b(?:" + ew[2] + ")\\s*[:#.-]?\\s*0*(" + episode
        + (absoluteEpisode > 0 && absoluteEpisode != episode ? "|" + absoluteEpisode : "") + ")(?!\\d)", Pattern.UNICODE_CHARACTER_CLASS);
    Pattern seasonRe = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*\\.?\\s*(?:sezon|season|staffel|temporada|saison|stagione|сезон)"
        + "|(?:sezon|season|staffel|temporada|saison|stagione|сезон)\\s*(\\d{1,2})(?!\\d)", Pattern.UNICODE_CHARACTER_CLASS);
    java.util.Set<String> seen = new java.util.HashSet<>();
    ExecutorService pool = Executors.newFixedThreadPool(6, r -> {
      Thread t = new Thread(r, "webvideos-local");
      t.setDaemon(true);
      return t;
    });
    try {
      List<Future<List<Hit>>> fs = new ArrayList<>();
      for (String q : queries) for (String site : SOURCE_SITES) fs.add(pool.submit(() -> search(site, q)));
      for (Future<List<Hit>> f : fs) {
        List<Hit> hits;
        try {
          hits = f.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
          continue;
        }
        for (Hit h : hits) {
          if (h.title() == null || !seen.add(h.url())) continue;
          String ft = fold(h.title()).replaceAll("[^\\p{L}\\p{N}.]+", " ");
          if (!namesTitle(ft, wantTitle)) continue;
          if (minSeconds > 0 && seconds(h.duration()) < minSeconds) continue;
          if (film) {
            if (!filmTitleMatches(wantTitle, year, ft)) continue;
          } else {
            Matcher em = epRe.matcher(ft);
            if (!em.find()) continue;
            Matcher sm = seasonRe.matcher(ft);
            if (sm.find()) {
              int sn = Integer.parseInt(sm.group(1) != null ? sm.group(1) : sm.group(2));
              if (sn != season) continue;
            } else if (season > 1 && Integer.parseInt(em.group(1) != null ? em.group(1) : em.group(2)) != absoluteEpisode) {
              continue; // "1. Bölüm" alone is the first season's (or another show's), not S5 E1
            }
          }
          out.add(h);
        }
      }
    } finally {
      pool.shutdownNow();
    }
    return out;
  }

  /**
   * [folded] title names [want] in whole words; a longer name may also run on into an ending ("Kurtlar Vadisinin").
   * Short ones may not: "GOT" (Game of Thrones) took "GOT7's Real Thai".
   */
  static boolean namesTitle(String folded, String want) {
    return (" " + folded + " ").contains(" " + want + " ") || (want.length() >= 6 && folded.startsWith(want));
  }

  /** "Küçük Ev 2. Bölüm" → "Kucuk Ev 2. Bolum" (case kept). */
  static String asciiFold(String s) {
    String t = s.replace('ı', 'i').replace('İ', 'I');
    return java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
  }

  /** Every word of the query appears as a whole word of the title (case, accents and apostrophes ignored). */
  static boolean relevant(String query, String title) {
    String hay = " " + words(title) + " ";
    for (String w : words(query).split(" ")) {
      if (w.isEmpty() || w.equals("the") || w.equals("a") || w.equals("of")) continue;
      if (!hay.contains(" " + w + " ")) return false;
    }
    return true;
  }

  private static String words(String s) {
    String n = java.text.Normalizer.normalize(s == null ? "" : s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "").replace("'", "").replace("’", "").replace("&", " and ");
    return n.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
  }

  // =========================================================================================================
  // helpers
  // =========================================================================================================

  private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

  private static Map<String, Object> json(String url, String referer) throws IOException {
    try {
      Map<String, Object> m = Json.obj(Json.parse(text(url, referer)));
      if (m == null) throw new IOException("Unexpected answer from " + FreeSites.host(url));
      return m;
    } catch (Json.ParseException e) {
      throw new IOException(FreeSites.host(url) + ": " + e.getMessage());
    }
  }

  private static String text(String url, String referer) throws IOException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
        .header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.8");
    if (referer != null) b.header("Referer", referer);
    try {
      HttpResponse<String> r = HttpBodies.text(HTTP, b.GET().build(), 2 * MAX_ANSWER_BYTES, Duration.ofSeconds(45));
      if (r.statusCode() >= 400) throw new IOException(FreeSites.host(url) + " answered HTTP " + r.statusCode());
      String body = r.body();
      return body.length() > 6_000_000 ? body.substring(0, 6_000_000) : body;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted");
    }
  }
}
