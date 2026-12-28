package app.cosmistream;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * YouTube data through yt-dlp (search, channels, playlists, video details with formats / captions / chapters) and the
 * official per-channel RSS feeds (subscriptions). No Google account, no cookies; nothing is played or downloaded that
 * YouTube doesn't serve publicly. All calls block; run them off the EDT.
 */
final class YouTube {
  static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
  static final Pattern CHANNEL_ID = Pattern.compile("UC[A-Za-z0-9_-]{22}");
  static final Pattern PLAYLIST_ID = Pattern.compile("[A-Za-z0-9_-]{10,64}");
  private static final Pattern WATCH = Pattern.compile(
      "^https?://(?:www\\.|m\\.)?(?:youtube(?:-nocookie)?\\.com/(?:watch\\?(?:.*&)?v=|shorts/|live/|embed/|v/)|youtu\\.be/)"
          + "([A-Za-z0-9_-]{11})(?:[?&#/].*)?$");

  private YouTube() {}

  // ---- models ---------------------------------------------------------------------------------------------

  /** A video in a list (search, channel, playlist, feed). Unknown numbers are -1; {@code published} may be null. */
  record VideoItem(String id, String title, String channel, String channelId, Boolean verified, long durationSec,
                   long views, String published, boolean live) {
    String thumbnail() { return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg"; }
    String url() { return watchUrl(id); }
  }

  record ChannelItem(String id, String name, Boolean verified, String avatar, String note) {}

  record PlaylistItem(String id, String title, String channel, long count, String thumbnail) {}

  /** Search / channel / playlist page. */
  record Results(String title, List<VideoItem> videos, List<ChannelItem> channels, List<PlaylistItem> playlists,
                 String note, ChannelItem channel, String description) {
    static Results videos(String title, List<VideoItem> v, String note) {
      return new Results(title, v, List.of(), List.of(), note, null, null);
    }
  }

  /** A stream format from yt-dlp. {@code height} 0 = audio only; {@code url} is short-lived. */
  record Format(String id, String ext, String vcodec, String acodec, int height, double tbr, double abr,
                String protocol, String url, String note, String language) {
    boolean hasVideo() { return vcodec != null && !"none".equals(vcodec) && height > 0; }
    boolean hasAudio() { return acodec != null && !"none".equals(acodec); }
  }

  record Caption(String lang, String name, String url, boolean auto) {}

  record Chapter(double start, double end, String title) {}

  /** Full video details (yt-dlp --dump-json). */
  record Video(String id, String title, String description, String channel, String channelId, Boolean verified,
               long views, long likes, String uploadDate, long durationSec, boolean live, List<Format> formats,
               List<Caption> captions, List<Chapter> chapters, String userAgent, long fetchedAt, long availableAt) {
    String thumbnail() { return "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg"; }
    VideoItem item() { return new VideoItem(id, title, channel, channelId, verified, durationSec, views, uploadDate, live); }

    /**
     * YouTube's stream URLs only start working a few seconds after extraction (yt-dlp's {@code available_at});
     * blocks until then (at most 15 s). Call off the EDT.
     */
    void awaitAvailable() {
      long wait = availableAt * 1000 - System.currentTimeMillis() + 300;
      if (wait <= 0) return;
      try {
        Thread.sleep(Math.min(wait, 15_000));
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
  }

  // ---- ids / urls -----------------------------------------------------------------------------------------

  static String watchUrl(String id) {
    if (id == null || !VIDEO_ID.matcher(id).matches()) throw new IllegalArgumentException("bad video id");
    return "https://www.youtube.com/watch?v=" + id;
  }

  /**
   * The video id of a youtube.com / youtu.be watch, shorts, live or embed link (also youtube-nocookie.com, the
   * privacy-mode embed sites like BelgeselX use), else null.
   */
  static String videoIdOf(String url) {
    if (url == null) return null;
    Matcher m = WATCH.matcher(url.trim());
    return m.matches() ? m.group(1) : null;
  }

  static boolean isWatchUrl(String url) { return videoIdOf(url) != null; }

  // ---- search / lists ---------------------------------------------------------------------------------------

  enum Kind { VIDEOS, CHANNELS, PLAYLISTS }

  static Results search(String query, Kind kind, int n) throws IOException {
    String q = query == null ? "" : query.trim().replaceAll("\\s+", " ");
    if (q.isEmpty()) return Results.videos("", List.of(), null);
    if (kind == Kind.VIDEOS) {
      return parseList(flat("ytsearch" + Math.max(1, Math.min(50, n)) + ":" + q, n), q);
    }
    String sp = kind == Kind.CHANNELS ? "EgIQAg%3D%3D" : "EgIQAw%3D%3D";
    return parseList(flat("https://www.youtube.com/results?search_query=" + enc(q) + "&sp=" + sp, n), q);
  }

  /**
   * "Popular this week" for a country: YouTube removed its Trending page (yt-dlp can't read it), so this is a search
   * for the country's name restricted to this week's uploads and sorted by views. Labelled as such in the UI.
   */
  static Results popular(Locale country, int n) throws IOException {
    String name = country.getDisplayCountry(country);
    if (name == null || name.isBlank()) name = country.getDisplayCountry(Locale.ENGLISH);
    if (name == null || name.isBlank()) name = "news";
    Results r = parseList(flat("https://www.youtube.com/results?search_query=" + enc(name) + "&sp=CAMSBAgDEAE%253D", n), name);
    return Results.videos("Popular this week", r.videos(), "Most-viewed uploads of this week mentioning “" + name
        + "” (YouTube no longer offers a Trending feed).");
  }

  static Results channel(String channelId, int n) throws IOException {
    if (!CHANNEL_ID.matcher(channelId).matches()) throw new IOException("Not a channel id");
    Map<String, Object> root = flat("https://www.youtube.com/channel/" + channelId + "/videos", n);
    Results r = parseList(root, Json.str(root, "channel"));
    String name = firstNonBlank(Json.str(root, "channel"), Json.str(root, "uploader"), "Channel");
    Boolean verified = root.get("channel_is_verified") instanceof Boolean b ? b : null;
    String avatar = null;
    List<Object> th = Json.arr(root.get("thumbnails"));
    if (th != null) {
      for (Object o : th) {
        Map<String, Object> t = Json.obj(o);
        if ("avatar_uncropped".equals(Json.str(t, "id"))) avatar = https(Json.str(t, "url"));
      }
    }
    Long subs = Json.num(root, "channel_follower_count");
    ChannelItem ch = new ChannelItem(channelId, name, verified, avatar, subs == null ? null : count(subs) + " subscribers");
    List<VideoItem> vids = new ArrayList<>();
    for (VideoItem v : r.videos()) {
      vids.add(new VideoItem(v.id(), v.title(), name, channelId, verified, v.durationSec(), v.views(), v.published(), v.live()));
    }
    return new Results(name, vids, List.of(), r.playlists(), null, ch, Json.str(root, "description"));
  }

  static Results playlist(String playlistId, int n) throws IOException {
    if (!PLAYLIST_ID.matcher(playlistId).matches()) throw new IOException("Not a playlist id");
    Map<String, Object> root = flat("https://www.youtube.com/playlist?list=" + playlistId, n);
    Results r = parseList(root, null);
    String title = firstNonBlank(Json.str(root, "title"), "Playlist");
    String chName = Json.str(root, "channel");
    String chId = Json.str(root, "channel_id");
    ChannelItem ch = chId != null && CHANNEL_ID.matcher(chId).matches() ? new ChannelItem(chId, chName, null, null, null) : null;
    return new Results(title, r.videos(), List.of(), List.of(), null, ch, Json.str(root, "description"));
  }

  private static Map<String, Object> flat(String target, int n) throws IOException {
    List<String> args = new ArrayList<>(List.of("--flat-playlist", "--dump-single-json", "--playlist-end",
        String.valueOf(Math.max(1, Math.min(200, n)))));
    if (target.startsWith("ytsearch")) {
      args.add(target); // "ytsearchN:<query>" can't be parsed as an option
    } else {
      args.add("--");
      args.add(target);
    }
    return YtDlp.json(YtDlp.run(args, 90, 16 * 1024 * 1024));
  }

  private static Results parseList(Map<String, Object> root, String title) {
    List<VideoItem> videos = new ArrayList<>();
    List<ChannelItem> channels = new ArrayList<>();
    List<PlaylistItem> playlists = new ArrayList<>();
    List<Object> entries = Json.arr(root.get("entries"));
    if (entries != null) {
      for (Object o : entries) {
        Map<String, Object> e = Json.obj(o);
        if (e == null) continue;
        String id = Json.str(e, "id");
        String url = firstNonBlank(Json.str(e, "url"), "");
        String ie = firstNonBlank(Json.str(e, "ie_key"), "");
        if (id == null) continue;
        if (ie.equals("YoutubeTab") || url.contains("/channel/") || url.contains("/playlist?")) {
          if (url.contains("/playlist?") && PLAYLIST_ID.matcher(id).matches()) {
            Long cnt = Json.num(e, "playlist_count");
            playlists.add(new PlaylistItem(id, firstNonBlank(Json.str(e, "title"), "Playlist"), Json.str(e, "channel"),
                cnt == null ? -1 : cnt, lastThumb(e)));
          } else if (CHANNEL_ID.matcher(id).matches()) {
            Long subs = Json.num(e, "channel_follower_count");
            channels.add(new ChannelItem(id, firstNonBlank(Json.str(e, "title"), Json.str(e, "channel"), "Channel"),
                e.get("channel_is_verified") instanceof Boolean b ? b : null, lastThumb(e),
                subs == null ? null : count(subs) + " subscribers"));
          }
          continue;
        }
        if (!VIDEO_ID.matcher(id).matches()) continue;
        videos.add(videoItem(e));
      }
    }
    return new Results(title == null ? firstNonBlank(Json.str(root, "title"), "") : title, videos, channels, playlists,
        null, null, null);
  }

  static VideoItem videoItem(Map<String, Object> e) {
    Long dur = Json.num(e, "duration");
    if (dur == null && e.get("duration") instanceof Double d) dur = Math.round(d);
    Long views = Json.num(e, "view_count");
    Long ts = Json.num(e, "timestamp");
    String published = Json.str(e, "upload_date");
    if (published == null && ts != null) published = Instant.ofEpochSecond(ts).toString().substring(0, 10).replace("-", "");
    String live = Json.str(e, "live_status");
    return new VideoItem(Json.str(e, "id"), firstNonBlank(Json.str(e, "title"), "Video"), Json.str(e, "channel"),
        Json.str(e, "channel_id"), e.get("channel_is_verified") instanceof Boolean b ? b : null,
        dur == null ? -1 : dur, views == null ? -1 : views, published, "is_live".equals(live) || Boolean.TRUE.equals(e.get("is_live")));
  }

  private static String lastThumb(Map<String, Object> e) {
    List<Object> th = Json.arr(e.get("thumbnails"));
    if (th == null || th.isEmpty()) return null;
    return https(Json.str(Json.obj(th.get(th.size() - 1)), "url"));
  }

  private static String https(String u) {
    if (u == null) return null;
    if (u.startsWith("//")) u = "https:" + u;
    return u.startsWith("https://") ? u : null;
  }

  // ---- video details ----------------------------------------------------------------------------------------

  private static final Map<String, Video> VIDEOS = new ConcurrentHashMap<>();
  /** Stream URLs expire after a few hours; refetch well before. */
  private static final long VIDEO_TTL_MS = 45 * 60 * 1000L;

  static Video cached(String id) {
    Video v = VIDEOS.get(id);
    return v != null && System.currentTimeMillis() - v.fetchedAt() < VIDEO_TTL_MS ? v : null;
  }

  static Video video(String id) throws IOException {
    Video c = cached(id);
    if (c != null) return c;
    Map<String, Object> m = YtDlp.json(YtDlp.run(List.of("--dump-json", "--no-playlist", "--", watchUrl(id)), 120,
        32 * 1024 * 1024));
    Video v = parseVideo(m);
    VIDEOS.put(id, v);
    return v;
  }

  static Video parseVideo(Map<String, Object> m) throws IOException {
    String id = Json.str(m, "id");
    if (id == null || !VIDEO_ID.matcher(id).matches()) throw new IOException("Not a YouTube video");
    if (Boolean.TRUE.equals(m.get("_has_drm"))) throw new IOException("This video is DRM-protected and can't be played here");
    List<Format> formats = new ArrayList<>();
    String ua = null;
    long availableAt = 0;
    List<Object> fl = Json.arr(m.get("formats"));
    if (fl != null) {
      for (Object o : fl) {
        Map<String, Object> f = Json.obj(o);
        String url = Json.str(f, "url");
        String proto = firstNonBlank(Json.str(f, "protocol"), "");
        if (url == null || !url.startsWith("https://") || proto.equals("mhtml")) continue;
        if (Boolean.TRUE.equals(f.get("has_drm"))) continue;
        Long h = Json.num(f, "height");
        Long avail = Json.num(f, "available_at");
        if (avail != null) availableAt = Math.max(availableAt, avail);
        if (ua == null) {
          Map<String, Object> hh = Json.obj(f.get("http_headers"));
          ua = Json.str(hh, "User-Agent");
        }
        formats.add(new Format(firstNonBlank(Json.str(f, "format_id"), "?"), Json.str(f, "ext"), Json.str(f, "vcodec"),
            Json.str(f, "acodec"), h == null ? 0 : h.intValue(), dbl(f.get("tbr")), dbl(f.get("abr")), proto, url,
            firstNonBlank(Json.str(f, "format_note"), ""), Json.str(f, "language")));
      }
    }
    List<Caption> caps = new ArrayList<>();
    addCaptions(caps, Json.obj(m.get("subtitles")), false);
    addCaptions(caps, Json.obj(m.get("automatic_captions")), true);
    List<Chapter> chapters = new ArrayList<>();
    List<Object> cl = Json.arr(m.get("chapters"));
    if (cl != null) {
      for (Object o : cl) {
        Map<String, Object> c = Json.obj(o);
        chapters.add(new Chapter(dbl(c.get("start_time")), dbl(c.get("end_time")), firstNonBlank(Json.str(c, "title"), "")));
      }
    }
    Long dur = Json.num(m, "duration");
    if (dur == null && m.get("duration") instanceof Double d) dur = Math.round(d);
    Long views = Json.num(m, "view_count");
    Long likes = Json.num(m, "like_count");
    String live = Json.str(m, "live_status");
    return new Video(id, firstNonBlank(Json.str(m, "title"), "Video"), firstNonBlank(Json.str(m, "description"), ""),
        firstNonBlank(Json.str(m, "channel"), Json.str(m, "uploader"), ""), Json.str(m, "channel_id"),
        m.get("channel_is_verified") instanceof Boolean b ? b : null, views == null ? -1 : views,
        likes == null ? -1 : likes, Json.str(m, "upload_date"), dur == null ? -1 : dur,
        "is_live".equals(live) || Boolean.TRUE.equals(m.get("is_live")), formats, caps, chapters, ua,
        System.currentTimeMillis(), availableAt);
  }

  private static void addCaptions(List<Caption> out, Map<String, Object> map, boolean auto) {
    if (map == null) return;
    for (Map.Entry<String, Object> e : map.entrySet()) {
      String lang = e.getKey();
      if (lang.equals("live_chat")) continue;
      List<Object> variants = Json.arr(e.getValue());
      if (variants == null) continue;
      String url = null;
      String name = null;
      for (Object o : variants) {
        Map<String, Object> v = Json.obj(o);
        if ("vtt".equals(Json.str(v, "ext")) && Json.str(v, "url") != null && Json.str(v, "url").startsWith("https://")) {
          url = Json.str(v, "url");
          name = Json.str(v, "name");
        }
      }
      if (url != null) out.add(new Caption(lang, name == null ? lang : name, url, auto));
    }
  }

  // ---- choosing formats ---------------------------------------------------------------------------------------

  static final List<String> QUALITIES = List.of("Auto", "2160p", "1440p", "1080p", "720p", "480p", "360p", "Audio only");

  /** Max height for a quality label ("Auto" = the default from Settings, else 1080). */
  static int heightFor(String quality, String autoDefault) {
    String q = "Auto".equals(quality) ? autoDefault : quality;
    if (q == null) q = "1080p";
    try {
      return Integer.parseInt(q.replace("p", ""));
    } catch (NumberFormatException ex) {
      return 1080;
    }
  }

  /** Picked formats: {@code video} null for audio only / single-file; {@code audio} null when muxed. */
  record Pick(Format video, Format audio, Format muxed) {
    String mainUrl() { return muxed != null ? muxed.url() : video != null ? video.url() : audio.url(); }
    String audioUrl() { return muxed == null && video != null && audio != null ? audio.url() : null; }
    String label() {
      if (muxed != null) return (muxed.height() > 0 ? muxed.height() + "p" : "") + " " + muxed.ext();
      if (video == null) return "Audio only";
      return video.height() + "p " + codecName(video.vcodec());
    }
  }

  private static int codecRank(String vcodec, int height) {
    String c = vcodec == null ? "" : vcodec;
    // avc1 decodes in hardware almost everywhere; above 1080p only VP9 / AV1 exist
    if (c.startsWith("avc1")) return height <= 1080 ? 0 : 2;
    if (c.startsWith("vp09") || c.startsWith("vp9")) return 1;
    if (c.startsWith("av01")) return 3;
    return 4;
  }

  static String codecName(String vcodec) {
    if (vcodec == null) return "";
    if (vcodec.startsWith("avc1")) return "H.264";
    if (vcodec.startsWith("vp09") || vcodec.startsWith("vp9")) return "VP9";
    if (vcodec.startsWith("av01")) return "AV1";
    return vcodec;
  }

  /** Like {@code -f "bv*[height<=H]+ba/b"}, preferring hardware-friendly codecs and the original audio track. */
  static Pick pick(Video v, int maxHeight, boolean audioOnly) throws IOException {
    Format bestAudio = null;
    for (Format f : v.formats()) {
      if (f.hasVideo() || !f.hasAudio() || !f.protocol().startsWith("http")) continue;
      if (bestAudio == null || audioScore(f) > audioScore(bestAudio)) bestAudio = f;
    }
    if (v.live()) {
      // live: HLS variants carry audio and video together
      Format best = null;
      for (Format f : v.formats()) {
        if (!f.protocol().startsWith("m3u8") || !f.hasAudio()) continue;
        if (audioOnly && f.hasVideo() && best != null && best.height() <= f.height()) continue;
        if (!audioOnly && f.height() > maxHeight) continue;
        if (best == null || (audioOnly ? f.height() < best.height() : f.height() > best.height()
            || f.height() == best.height() && f.tbr() > best.tbr())) best = f;
      }
      if (best == null) throw new IOException("No playable live stream");
      return new Pick(null, null, best);
    }
    if (audioOnly) {
      if (bestAudio == null) throw new IOException("No audio stream");
      return new Pick(null, bestAudio, null);
    }
    Format bestVideo = null;
    for (Format f : v.formats()) {
      if (!f.hasVideo() || f.hasAudio() || f.height() > maxHeight || !f.protocol().startsWith("http")
          || f.protocol().startsWith("m3u8")) continue;
      if (bestVideo == null || f.height() > bestVideo.height()
          || f.height() == bestVideo.height() && codecRank(f.vcodec(), f.height()) < codecRank(bestVideo.vcodec(), bestVideo.height())) {
        bestVideo = f;
      }
    }
    if (bestVideo != null && bestAudio != null) return new Pick(bestVideo, bestAudio, null);
    Format muxed = null;
    for (Format f : v.formats()) {
      if (!f.hasVideo() || !f.hasAudio() || f.height() > maxHeight) continue;
      if (muxed == null || f.height() > muxed.height()) muxed = f;
    }
    if (muxed == null) throw new IOException("No playable stream for this video");
    return new Pick(null, null, muxed);
  }

  private static double audioScore(Format f) {
    double s = f.abr() > 0 ? f.abr() : f.tbr();
    String note = f.note().toLowerCase(Locale.ROOT);
    if (note.contains("original")) s += 10_000;
    if (note.contains("dubbed") || note.contains("descriptive")) s -= 10_000;
    if (note.contains("drc") || f.id().endsWith("-drc")) s -= 1_000; // dynamic-range-compressed variant
    return s;
  }

  /** Heights actually available (for the quality menu). */
  static List<String> qualitiesFor(Video v) {
    List<String> out = new ArrayList<>();
    out.add("Auto");
    for (String q : QUALITIES) {
      if (q.equals("Auto") || q.equals("Audio only")) continue;
      int h = heightFor(q, null);
      for (Format f : v.formats()) {
        if (f.hasVideo() && f.height() == h) {
          out.add(q);
          break;
        }
      }
    }
    out.add("Audio only");
    return out;
  }

  /** Captions to add for the preferred languages: manual ones first, then auto-generated where no manual exists. */
  static List<Caption> captionsFor(Video v, List<String> preferred, int max) {
    List<Caption> out = new ArrayList<>();
    for (String p : preferred) {
      Caption manual = null;
      Caption auto = null;
      for (Caption c : v.captions()) {
        if (!OnlineSubtitles.sameLanguage(c.lang(), p)) continue;
        if (!c.auto() && manual == null) manual = c;
        // auto-captions: the original-language track ("xx-orig" or plain "xx")
        if (c.auto() && (auto == null || c.lang().endsWith("-orig"))) auto = c;
      }
      if (manual != null) out.add(manual);
      else if (auto != null) out.add(auto);
      if (out.size() >= max) break;
    }
    return out;
  }

  // ---- RSS (subscriptions) ---------------------------------------------------------------------------------------

  private static final Pattern ENTRY = Pattern.compile("<entry>(.*?)</entry>", Pattern.DOTALL);

  /** The channel's latest uploads from its official RSS feed (no API key). */
  static List<VideoItem> feed(String channelId) throws IOException {
    if (!CHANNEL_ID.matcher(channelId).matches()) throw new IOException("Not a channel id");
    String xml = new String(StremioAddons.fetchBytes("https://www.youtube.com/feeds/videos.xml?channel_id=" + channelId,
        "application/atom+xml", 4 * 1024 * 1024), StandardCharsets.UTF_8);
    List<VideoItem> out = new ArrayList<>();
    Matcher m = ENTRY.matcher(xml);
    while (m.find()) {
      String e = m.group(1);
      String id = tag(e, "yt:videoId");
      if (id == null || !VIDEO_ID.matcher(id).matches()) continue;
      String title = unescape(tag(e, "title"));
      String author = unescape(tag(tag(e, "author") == null ? "" : tag(e, "author"), "name"));
      String published = tag(e, "published");
      long views = -1;
      Matcher vm = Pattern.compile("<media:statistics views=\"(\\d+)\"").matcher(e);
      if (vm.find()) views = Long.parseLong(vm.group(1));
      String pub = published != null && published.length() >= 10 ? published.substring(0, 10).replace("-", "") : null;
      boolean isShort = e.contains("/shorts/");
      if (isShort) continue;
      out.add(new VideoItem(id, title == null ? "Video" : title, author, channelId, null, -1, views, pub, false));
    }
    return out;
  }

  private static String tag(String xml, String name) {
    Matcher m = Pattern.compile("<" + Pattern.quote(name) + "(?:\\s[^>]*)?>(.*?)</" + Pattern.quote(name) + ">", Pattern.DOTALL).matcher(xml);
    return m.find() ? m.group(1).trim() : null;
  }

  static String unescape(String s) {
    if (s == null) return null;
    return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&amp;", "&");
  }

  // ---- official episodes for the Details page -------------------------------------------------------------------

  /** Lowercase, accent-free text for matching ("Kızılcık Şerbeti" → "kizilcik serbeti"). */
  static String fold(String s) {
    if (s == null) return "";
    String t = s.replace('ı', 'i').replace('İ', 'I');
    t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    return t.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}.]+", " ").trim();
  }

  /** Another art form than a film / play: an upload of an opera, ballet or musical of the same title. */
  static final Pattern OTHER_FORM = Pattern.compile(
      "\\b(opera|operasi|ballet|bale|balet|musical|muzikal|oratorio|operetta|operet)\\b");

  private static final Pattern EXCLUDE = Pattern.compile(
      "\\b(ozet|ozeti|fragman|fragmani|trailer|teaser|recap|promo|kamera arkasi|behind the scenes|reaction|tepki|"
          + "review|reviews|facts?|react|reacts|breakdown|explained|explanation|analysis|summary|summarized|"
          + "incelemesi|inceleme|elestiri|ending explained|making of)\\b");

  /**
   * Full episodes / movies from verified (official) channels.
   *
   * @param absolute episode number counted across seasons (Turkish broadcasters number episodes this way)
   * @param stars    a film's lead actors and cast: an upload naming the film and one of them counts too
   * @param runtimeSec a film's runtime (0 = unknown): a full upload is about as long
   * @param localTitle the film's title in its own language ("Hababam Sınıfı" for The Chaos Class), or null
   */
  static List<VideoItem> officialEpisodes(String title, boolean movie, int year, int season, int episode, int absolute,
                                          boolean turkish, List<String> stars, long runtimeSec, String localTitle)
      throws IOException {
    List<String> queries = new ArrayList<>();
    // A short film (under an hour) isn't searched as a "full movie", and its upload is checked by its own length.
    boolean shortFilm = movie && runtimeSec > 0 && runtimeSec < 60 * 60;
    if (shortFilm) {
      queries.add(title + (year > 0 ? " " + year : ""));
      queries.add(title + " short film");
    } else if (movie) {
      queries.add(title + (year > 0 ? " " + year : "") + " full movie");
      if (turkish) queries.add(title + " full film");
      if (localTitle != null && !fold(localTitle).equals(fold(title))) {
        queries.add(0, localTitle + (turkish ? " tek parça" : (year > 0 ? " " + year : "") + " full movie"));
      }
      if (!stars.isEmpty()) queries.add(title + (year > 0 ? " " + year : "") + " " + String.join(" ", stars.subList(0, Math.min(2, stars.size()))));
    } else if (turkish) {
      queries.add(title + " " + absolute + ". Bölüm");
    } else {
      queries.add(String.format(Locale.ROOT, "%s S%02dE%02d", title, season, episode));
      queries.add(title + " episode " + (absolute > 0 ? absolute : episode));
    }
    Map<String, VideoItem> found = new LinkedHashMap<>();
    for (String q : queries) {
      List<Map<String, Object>> lines = YtDlp.jsonLines(YtDlp.run(List.of("--flat-playlist", "--dump-json", "ytsearch15:" + q),
          90, 8 * 1024 * 1024));
      for (Map<String, Object> e : lines) {
        VideoItem v = videoItem(e);
        if (v.id() == null || !VIDEO_ID.matcher(v.id()).matches()) continue;
        boolean match = matchesOfficial(v, title, movie, year, season, episode, absolute, turkish, stars, runtimeSec)
            || (localTitle != null && matchesOfficial(v, localTitle, movie, year, season, episode, absolute, turkish,
                stars, runtimeSec));
        if (match) found.putIfAbsent(v.id(), v);
      }
      if (!found.isEmpty()) break;
    }
    List<VideoItem> out = new ArrayList<>(found.values());
    out.sort(Comparator.comparing((VideoItem v) -> !Boolean.TRUE.equals(v.verified())));
    return out;
  }

  static boolean matchesOfficial(VideoItem v, String title, boolean movie, int year, int season, int episode,
                                 int absolute, boolean turkish, List<String> stars, long runtimeSec) {
    String t = fold(v.title());
    String name = fold(title);
    if (name.isEmpty() || !t.contains(name)) return false;
    if (movie && !titlePartIs(v.title(), title, false)) return false; // a sequel / another title around the name
    if (EXCLUDE.matcher(t).find()) return false;
    // A verified channel, or one named after the show (collab uploads report no flag). A full-length film upload
    // from another channel counts when its title also names one of the film's lead actors ("Macbeth - Ian
    // McKellen - Judi Dench"): an anonymous "Macbeth by William Shakespeare" or a re-upload of a different
    // version doesn't.
    if (movie && namesOtherYear(t, year)) return false; // "Macbeth | 1948 | Orson Welles" for the 1979 one
    boolean castNamed = movie && namesLeadActor(t, stars);
    // An opera / ballet / musical of the same story (the Met's "Hamlet" for a Hamlet film), unless it names the cast.
    if (movie && !castNamed && OTHER_FORM.matcher(t).find() && !OTHER_FORM.matcher(name).find()) return false;
    // A short film (fan films, shorts) comes from its makers' small channel: its own title and its running time
    // (within 5%) tell it apart from trailers, reactions and reviews, so the channel needn't be verified.
    boolean shortMatch = movie && runtimeSec > 0 && runtimeSec < 60 * 60
        && Math.abs(v.durationSec() - runtimeSec) <= runtimeSec * 0.05;
    if (Boolean.FALSE.equals(v.verified()) && !castNamed && !shortMatch) return false;
    if (v.verified() == null && !fold(v.channel()).contains(name) && !castNamed && !shortMatch) return false;
    // Films: an hour, or for a short film nearly its own length (the 8% check below then tells which one it is).
    long minSec = movie ? (runtimeSec > 0 && runtimeSec < 60 * 60 ? (long) (runtimeSec * 0.92) : 60 * 60) : 15 * 60;
    if (v.durationSec() < minSec) return false;
    if (movie) {
      // Which film it is: the channel only says who uploaded it. A full upload runs about as long as the film
      // (±8%: a "Julius Caesar" of 1 h 49 min isn't the 1953 one of 2 h 1 min; "facts & review" videos that
      // name the cast are other lengths too), and the cast, the exact year or the running time has to agree.
      if (runtimeSec > 0 && Math.abs(v.durationSec() - runtimeSec) > runtimeSec * 0.08) return false;
      if (castNamed) return true;
      if (year > 0 && Pattern.compile("\\b" + year + "\\b").matcher(t).find()) return true;
      return runtimeSec > 0 || year <= 0; // the running time agreed, or there is nothing to compare with
    }
    if (turkish) {
      return Pattern.compile("(?<![\\d])" + absolute + "\\.?\\s*bolum\\b").matcher(t).find();
    }
    Pattern se = Pattern.compile("\\bs0*" + season + "\\s*e0*" + episode + "(?!\\d)");
    // "Episode 5", "Ep. 5", and the bare "E05" some channels use ("Star Trek Continues E01 \"Pilgrim of Eternity\"").
    Pattern ep = Pattern.compile("\\b(?:episode|ep\\.?|e)\\s*0*(" + episode + (absolute > 0 ? "|" + absolute : "") + ")(?!\\d)");
    return se.matcher(t).find() || ep.matcher(t).find();
  }

  /**
   * True when the title names a year that isn't the film's (±1): another version of the same title. Years from
   * the last two years are ignored ("Restored 2026", "4K 2025": the upload, not the film).
   */
  static boolean namesOtherYear(String foldedTitle, int year) {
    if (year <= 0) return false;
    int now = java.time.Year.now().getValue();
    Matcher y = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b").matcher(foldedTitle);
    while (y.find()) {
      int n = Integer.parseInt(y.group(1));
      if (n >= now - 1 || Math.abs(n - year) <= 1) continue;
      return true;
    }
    return false;
  }

  private static final Pattern TITLE_SEPARATOR = Pattern.compile("\\s+[-–—|｜•·/]\\s+|[|｜]|:\\s+|[\\[\\]()「」【】]");
  /** Words around a film's name in upload titles that don't make it another title ("Full HD", "izle", "4K"). */
  private static final Pattern TITLE_NOISE = Pattern.compile(
      "\\b(full|movie|film|filmi|hd|4k|uhd|1080p|720p|izle|tek|parca|restored|restorasyonlu|remastered|colorized|"
          + "english|subtitles?|altyazili|turkce|dublaj|official|free|new|19\\d{2}|20\\d{2})\\b");

  /**
   * True when one part of an upload's title (between separators: " - ", "|", ": ", brackets) is the film's name,
   * apart from words like "Full HD" or the year: "Hababam Sınıfı | FULL HD" is Hababam Sınıfı, "Hababam Sınıfı
   * Dokuz Doğuruyor" (its sequel) isn't. {@code firstOnly}: only the title's first part counts.
   */
  static boolean titlePartIs(String rawTitle, String name, boolean firstOnly) {
    String want = fold(name);
    if (want.isEmpty() || rawTitle == null) return false;
    // A name with a separator in it ("The Dark Resurgence: A Star Wars Story"): the whole title, without bracketed
    // extras ("(Award-Winning Fan Film)") and with punctuation evened out, is compared too.
    String w2 = want.replaceAll("[:\u2013\u2014|-]", " ").replaceAll("\\s+", " ").trim();
    String whole = TITLE_NOISE.matcher(fold(rawTitle.replaceAll("[\\[(\u3010\u300c].*?[\\])\u3011\u300d]", " ")))
        .replaceAll(" ").replaceAll("[:\u2013\u2014|-]", " ").replaceAll("\\s+", " ").trim();
    if (!firstOnly && (whole.equals(w2) || whole.replaceFirst("^the ", "").equals(w2.replaceFirst("^the ", "")))) return true;
    for (String part : TITLE_SEPARATOR.split(rawTitle)) {
      String p = TITLE_NOISE.matcher(fold(part)).replaceAll(" ").replaceAll("\\s+", " ").trim();
      if (p.isEmpty()) continue; // only noise / a year: look at the next part
      if (p.equals(want) || p.replaceFirst("^the ", "").equals(want.replaceFirst("^the ", ""))) return true;
      if (firstOnly) return false;
    }
    return false;
  }

  /** How many of the names (their surnames, 3+ letters, as whole words) the folded title has. */
  static int namedCount(String foldedTitle, List<String> names) {
    int n = 0;
    if (names == null) return 0;
    for (String s : names) {
      String[] parts = fold(s).split(" ");
      String surname = parts.length == 0 ? "" : parts[parts.length - 1];
      if (surname.length() >= 3 && Pattern.compile("\\b" + Pattern.quote(surname) + "\\b").matcher(foldedTitle).find()) n++;
    }
    return n;
  }

  /** True when the folded title has a lead actor's surname as a whole word (names of 3+ letters only). */
  static boolean namesLeadActor(String foldedTitle, List<String> stars) {
    if (stars == null) return false;
    for (String s : stars) {
      String[] parts = fold(s).split(" ");
      String surname = parts.length == 0 ? "" : parts[parts.length - 1];
      if (surname.length() >= 3 && Pattern.compile("\\b" + Pattern.quote(surname) + "\\b").matcher(foldedTitle).find()) {
        return true;
      }
    }
    return false;
  }

  // ---- formatting -------------------------------------------------------------------------------------------------

  static String count(long n) {
    if (n < 0) return "";
    if (n >= 1_000_000_000) return I18n.num(n / 1e9, 1).replaceAll("[.,]0$", "") + "B";
    if (n >= 1_000_000) return I18n.num(n / 1e6, 1).replaceAll("[.,]0$", "") + "M";
    if (n >= 1_000) return I18n.num(n / 1e3, 1).replaceAll("[.,]0$", "") + "K";
    return String.valueOf(n);
  }

  static String duration(long sec) {
    if (sec < 0) return "";
    long h = sec / 3600;
    long m = sec % 3600 / 60;
    long s = sec % 60;
    return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) : String.format(Locale.ROOT, "%d:%02d", m, s);
  }

  /** "20091025" → "Oct 25, 2009"; relative ("3 days ago") for the last month. */
  static String date(String yyyymmdd) {
    if (yyyymmdd == null || !yyyymmdd.matches("\\d{8}")) return "";
    LocalDate d = LocalDate.parse(yyyymmdd, DateTimeFormatter.BASIC_ISO_DATE);
    long days = java.time.temporal.ChronoUnit.DAYS.between(d, LocalDate.now());
    if (days >= 0 && days < 31) return days == 0 ? "today" : days == 1 ? "yesterday" : days + " days ago";
    return d.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
  }

  static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

  private static double dbl(Object o) { return o instanceof Number n ? n.doubleValue() : 0; }

  static String firstNonBlank(String... values) {
    for (String v : values) if (v != null && !v.isBlank()) return v.trim();
    return values.length == 0 ? null : values[values.length - 1];
  }
}
