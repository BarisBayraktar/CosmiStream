package app.cosmistream;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Parses mpv's {@code track-list} / {@code chapter-list} JSON and builds human-readable labels. */
final class MpvTracks {
  private MpvTracks() {}

  /** One entry of mpv's track-list. {@code type} is "video", "audio" or "sub". */
  record Track(long id, String type, String title, String lang, String codec, boolean isDefault, boolean forced,
               boolean external, boolean selected, boolean image, boolean hearingImpaired, int width, int height,
               double fps, int channelCount, String channels, long sampleRate, String externalFile, String profile) {

    /** Main label, e.g. "English \u00B7 Commentary" or "Track 2". */
    String label() {
      String language = languageName(lang);
      String t = title == null ? "" : title.trim();
      // mpv titles external files after the path's last segment (for URLs: query noise)
      if (externalFile != null && (t.isEmpty() || externalFile.endsWith(t)
          || (externalFile.startsWith("http") && t.matches(".*[&=?].*")))) t = fileName(externalFile);
      if (language != null && !t.isEmpty() && !t.equalsIgnoreCase(language) && !t.equalsIgnoreCase(lang)) {
        return language + " \u00B7 " + t;
      }
      if (language != null) return language;
      if (!t.isEmpty()) return t;
      return switch (type) {
        case "video" -> "Video " + id;
        case "audio" -> "Audio " + id;
        default -> "Subtitle " + id;
      };
    }

    /** Detail line, e.g. "E-AC-3 \u00B7 5.1 \u00B7 default \u00B7 forced" or "HEVC \u00B7 2160p \u00B7 23.976 fps". */
    String details() {
      List<String> parts = new ArrayList<>();
      String c = codecName(codec, profile);
      if (c != null) parts.add(c);
      switch (type) {
        case "video" -> {
          if (height > 0) parts.add(resolutionName(width, height));
          if (fps > 0) parts.add(String.format(Locale.ROOT, fps == Math.rint(fps) ? "%.0f fps" : "%.3f fps", fps));
          if (image) parts.add("cover art");
        }
        case "audio" -> {
          String ch = channelName(channelCount, channels);
          if (ch != null) parts.add(ch);
          if (sampleRate > 0) parts.add((I18n.num(sampleRate / 1000.0, 1) + " kHz").replace(".0 ", " ").replace(",0 ", " "));
        }
        default -> {
          if (hearingImpaired) parts.add("SDH");
        }
      }
      if (isDefault) parts.add("default");
      if (forced) parts.add("forced");
      if (external) parts.add("external");
      return String.join(" \u00B7 ", parts);
    }
  }

  /** One chapter: start time (seconds) and title (may be empty). */
  record Chapter(double time, String title) {}

  static List<Track> parseTracks(Object trackList) {
    List<Track> out = new ArrayList<>();
    List<Object> arr = Json.arr(trackList);
    if (arr == null) return out;
    for (Object o : arr) {
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      Long id = Json.num(m, "id");
      String type = Json.str(m, "type");
      if (id == null || type == null) continue;
      out.add(new Track(id, type, Json.str(m, "title"), Json.str(m, "lang"), Json.str(m, "codec"),
          bool(m, "default"), bool(m, "forced"), bool(m, "external"), bool(m, "selected"),
          bool(m, "image") || bool(m, "albumart"), bool(m, "hearing-impaired"),
          (int) longOr(m, "demux-w", 0), (int) longOr(m, "demux-h", 0), dbl(m.get("demux-fps")),
          (int) longOr(m, "demux-channel-count", longOr(m, "audio-channels", 0)), Json.str(m, "demux-channels"),
          longOr(m, "demux-samplerate", 0), Json.str(m, "external-filename"), Json.str(m, "codec-profile")));
    }
    return out;
  }

  /**
   * Dolby Vision {profile, level} of the selected video track from mpv's track-list
   * ({@code dolby-vision-profile} / {@code dolby-vision-level}, mpv 0.38+), or null when it isn't Dolby Vision.
   */
  static int[] dolbyVision(Object trackList) {
    List<Object> arr = Json.arr(trackList);
    if (arr == null) return null;
    int[] fallback = null;
    for (Object o : arr) {
      Map<String, Object> m = Json.obj(o);
      if (m == null || !"video".equals(Json.str(m, "type"))) continue;
      Long profile = Json.num(m, "dolby-vision-profile");
      if (profile == null || profile <= 0) continue;
      int[] dv = {profile.intValue(), (int) longOr(m, "dolby-vision-level", 0)};
      if (bool(m, "selected")) return dv;
      if (fallback == null) fallback = dv;
    }
    return fallback;
  }

  static List<Track> ofType(List<Track> tracks, String type) {
    List<Track> out = new ArrayList<>();
    for (Track t : tracks) if (type.equals(t.type())) out.add(t);
    return out;
  }

  static List<Chapter> parseChapters(Object chapterList) {
    List<Chapter> out = new ArrayList<>();
    List<Object> arr = Json.arr(chapterList);
    if (arr == null) return out;
    for (Object o : arr) {
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      String title = Json.str(m, "title");
      out.add(new Chapter(dbl(m.get("time")), title == null ? "" : title));
    }
    return out;
  }

  private static final Pattern INTRO = Pattern.compile(
      "(?i)(^|[^a-z])(intro|introduction|opening|opening credits|op|title sequence)([^a-z]|$)");

  /** True when a chapter title names an intro / opening (e.g. "Intro", "Opening", "OP", "Opening Credits"). */
  static boolean isIntroTitle(String title) {
    return title != null && INTRO.matcher(title.trim()).find();
  }

  /**
   * The [start, end) range of the intro chapter containing {@code pos}, or null. {@code duration} closes
   * the last chapter (may be NaN/0 when unknown, then a last-chapter intro is ignored).
   */
  static double[] introRangeAt(List<Chapter> chapters, double pos, double duration) {
    for (int i = 0; i < chapters.size(); i++) {
      Chapter c = chapters.get(i);
      double end = i + 1 < chapters.size() ? chapters.get(i + 1).time() : duration;
      if (!(end > c.time())) continue;
      if (pos >= c.time() && pos < end && isIntroTitle(c.title())) return new double[]{c.time(), end};
    }
    return null;
  }

  /** mpv's aid/sid/vid: a track id, or 0 when "no" (false) / unknown. */
  static long trackId(Object v) {
    if (v instanceof Number n) return n.longValue();
    return 0;
  }

  // ---------------------------------------------------------------- labels

  private static final Map<String, String> ISO3 = new HashMap<>();
  static {
    for (String two : Locale.getISOLanguages()) {
      try {
        ISO3.put(Locale.forLanguageTag(two).getISO3Language(), two);
      } catch (RuntimeException ignored) {}
    }
    // ISO 639-2/B (bibliographic) codes used by many Matroska files
    String[][] bib = {{"alb", "sq"}, {"arm", "hy"}, {"baq", "eu"}, {"bur", "my"}, {"chi", "zh"}, {"cze", "cs"},
        {"dut", "nl"}, {"fre", "fr"}, {"geo", "ka"}, {"ger", "de"}, {"gre", "el"}, {"ice", "is"}, {"mac", "mk"},
        {"mao", "mi"}, {"may", "ms"}, {"per", "fa"}, {"rum", "ro"}, {"slo", "sk"}, {"tib", "bo"}, {"wel", "cy"}};
    for (String[] b : bib) ISO3.put(b[0], b[1]);
  }

  /** "eng" / "en" / "pt-BR" -> "English" / "Portuguese (Brazil)"; null for empty or "und". */
  static String languageName(String code) {
    if (code == null) return null;
    String c = code.trim();
    if (c.isEmpty() || c.equalsIgnoreCase("und") || c.equalsIgnoreCase("unknown")) return null;
    String tag = c.replace('_', '-');
    String base = tag.contains("-") ? tag.substring(0, tag.indexOf('-')) : tag;
    String region = tag.contains("-") ? tag.substring(tag.indexOf('-') + 1) : null;
    String lower = base.toLowerCase(Locale.ROOT);
    if (lower.length() == 3 && ISO3.containsKey(lower)) lower = ISO3.get(lower);
    Locale loc = Locale.forLanguageTag(region != null ? lower + "-" + region : lower);
    String name = loc.getDisplayName(Locale.ENGLISH);
    if (name == null || name.isBlank() || name.equalsIgnoreCase(lower)) return code;
    return name;
  }

  /**
   * {@link #codecName(String)}, naming what mpv's {@code codec-profile} adds: Atmos and the DTS variants. The profile
   * strings are FFmpeg's; mpv knows them once the track has been decoded (or, in MP4 / TS, from the start).
   */
  static String codecName(String codec, String profile) {
    String name = codecName(codec);
    if (name == null || profile == null) return name;
    if (profile.contains("Atmos")) return name + " Atmos";
    if (profile.contains("DTS:X")) return profile.endsWith("IMAX") ? "DTS:X IMAX" : "DTS:X";
    return "dts".equalsIgnoreCase(codec) && profile.startsWith("DTS") ? profile : name;
  }

  static String codecName(String codec) {
    if (codec == null || codec.isBlank()) return null;
    return switch (codec.toLowerCase(Locale.ROOT)) {
      case "h264" -> "H.264";
      case "hevc", "h265" -> "HEVC";
      case "av1" -> "AV1";
      case "vp8" -> "VP8";
      case "vp9" -> "VP9";
      case "mpeg2video" -> "MPEG-2";
      case "mpeg4" -> "MPEG-4";
      case "aac" -> "AAC";
      case "ac3" -> "Dolby Digital";
      case "eac3" -> "Dolby Digital+";
      case "truehd" -> "TrueHD";
      case "dts" -> "DTS";
      case "mp3" -> "MP3";
      case "opus" -> "Opus";
      case "vorbis" -> "Vorbis";
      case "flac" -> "FLAC";
      case "subrip", "srt" -> "SRT";
      case "ass", "ssa" -> "ASS";
      case "webvtt" -> "WebVTT";
      case "mov_text" -> "Timed Text";
      case "hdmv_pgs_subtitle", "pgssub" -> "PGS";
      case "dvd_subtitle", "dvdsub" -> "VobSub";
      case "dvb_subtitle" -> "DVB";
      default -> codec.startsWith("pcm") ? "PCM" : codec.toUpperCase(Locale.ROOT);
    };
  }

  static String channelName(int count, String layout) {
    int n = count;
    if (n <= 0 && layout != null) {
      if (layout.matches("\\d+\\.\\d+.*")) return layout.replaceAll("\\(.*\\)", "");
      return layout;
    }
    return switch (n) {
      case 0 -> null;
      case 1 -> "Mono";
      case 2 -> "Stereo";
      case 3 -> "2.1";
      case 6 -> "5.1";
      case 7 -> "6.1";
      case 8 -> "7.1";
      default -> n + " ch";
    };
  }

  static String resolutionName(int w, int h) {
    int p = h;
    // Wide films are letterboxed (e.g. 1920x800): classify by width too.
    if (w >= 3800 || h >= 2100) p = 2160;
    else if (w >= 2500 || h >= 1400) p = 1440;
    else if (w >= 1900 || h >= 1000) p = 1080;
    else if (w >= 1260 || h >= 700) p = 720;
    return p >= 2160 ? "4K" : p + "p";
  }

  private static String fileName(String path) {
    // network streams (e.g. YouTube's separate audio): the URL's last segment is noise
    if (path.startsWith("https://") || path.startsWith("http://")) {
      return path.contains("googlevideo.com/") ? "YouTube" : "Stream";
    }
    int i = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
    return i >= 0 ? path.substring(i + 1) : path;
  }

  private static boolean bool(Map<String, Object> m, String k) {
    return Boolean.TRUE.equals(m.get(k));
  }

  private static long longOr(Map<String, Object> m, String k, long def) {
    Object v = m.get(k);
    return v instanceof Number n ? n.longValue() : def;
  }

  static double dbl(Object v) {
    return v instanceof Number n ? n.doubleValue() : Double.NaN;
  }
}
