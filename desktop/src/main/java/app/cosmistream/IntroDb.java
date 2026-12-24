package app.cosmistream;

import java.awt.Color;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Community intro / recap / credits / preview timestamps for movies and episodes by IMDb id, so streams without
 * chapters can still offer "Skip Intro". Sources, by priority: <a href="https://introdb.app">IntroDB</a>,
 * <a href="https://aniskip.com">AniSkip</a> (anime) and <a href="https://theintrodb.org">TheIntroDB</a>.
 * Each segment honours the Skip Intro / Recap / Credits setting (PROMPT = button, AUTO_SKIP, OFF). Blocking; call
 * off the EDT. An end of {@link Double#POSITIVE_INFINITY} means "until the end of the video".
 */
final class IntroDb {
  static final String THE_INTRO_DB = "https://api.theintrodb.org/v2/media";
  static final String INTRO_DB_SEGMENTS = "https://api.introdb.app/segments";
  static final String ANI_ZIP = "https://api.ani.zip/mappings";
  static final String ANI_SKIP = "https://api.aniskip.com/v2/skip-times/";
  private static final Color INTRO = new Color(0, 200, 230);
  private static final Color RECAP = new Color(0, 143, 214);
  private static final Color CREDITS = new Color(70, 90, 240);
  private static final Color PREVIEW = new Color(150, 110, 240);
  /** Answers per "imdb:season:episode" for this run (segments rarely change). */
  private static final Map<String, List<Seg>> CACHE = new ConcurrentHashMap<>();

  /** A raw segment: {@code type} is intro / recap / credits / preview; times in seconds. */
  record Seg(String type, double start, double end) {}

  private IntroDb() {}

  /** Player segments for {@code imdbId} (season/episode 0 for a movie), filtered and flagged by the skip prefs. */
  static List<PlayerOverlay.SkipSegment> segments(String imdbId, int season, int episode, Properties prefs) {
    if (imdbId == null || !imdbId.matches("tt\\d{5,10}")) return List.of();
    String key = imdbId + ":" + season + ":" + episode;
    List<Seg> raw = CACHE.computeIfAbsent(key, k -> fetch(imdbId, season, episode));
    List<PlayerOverlay.SkipSegment> out = new ArrayList<>();
    for (Seg s : raw) {
      String pref = switch (s.type()) {
        case "intro" -> "skip.intro";
        case "recap" -> "skip.recap";
        case "credits" -> "skip.credits";
        default -> "skip.preview";
      };
      String mode = prefs.getProperty(pref, "preview".equals(s.type()) ? "OFF" : "PROMPT").toUpperCase(Locale.ROOT);
      if ("OFF".equals(mode)) continue;
      String label = switch (s.type()) {
        case "intro" -> "Intro";
        case "recap" -> "Recap";
        case "credits" -> "Credits";
        default -> "Preview";
      };
      Color color = switch (s.type()) {
        case "intro" -> INTRO;
        case "recap" -> RECAP;
        case "credits" -> CREDITS;
        default -> PREVIEW;
      };
      out.add(new PlayerOverlay.SkipSegment(s.start(), s.end(), s.type(), label, color, "AUTO_SKIP".equals(mode)));
    }
    return out;
  }

  /**
   * Merged best-of, as Nuvio does it: each segment type comes from the first source that has it, in order
   * IntroDB (/segments: intro, recap, outro, post-credits), AniSkip (anime, via the ani.zip episode mapping)
   * and TheIntroDB. Later sources are only asked while a type is still missing.
   */
  private static List<Seg> fetch(String imdbId, int season, int episode) {
    Map<String, Seg> chosen = new java.util.LinkedHashMap<>();
    List<java.util.concurrent.Callable<List<Seg>>> sources = List.of(
        () -> introDbSegments(imdbId, season, episode),
        () -> season > 0 ? aniSkip(imdbId, season, episode) : List.of(),
        () -> theIntroDb(imdbId, season, episode));
    String[] names = {"IntroDB", "AniSkip", "TheIntroDB"};
    for (int i = 0; i < sources.size(); i++) {
      if (chosen.keySet().containsAll(List.of("intro", "recap", "credits"))) break;
      try {
        for (Seg sg : sources.get(i).call()) chosen.putIfAbsent(sg.type(), sg);
      } catch (Exception ex) {
        System.err.println(names[i] + ": " + ex.getMessage());
      }
    }
    List<Seg> out = new ArrayList<>(chosen.values());
    out.sort((a, b) -> Double.compare(a.start(), b.start()));
    return List.copyOf(out);
  }

  /**
   * IntroDB {@code /segments}: {"intro":{"start_sec":314.5,"end_sec":331},"recap":null,"outro":{...},
   * "post_credits":{...}}. A movie's credits stop where a post-credits scene starts, so skipping them never
   * skips the scene too.
   */
  static List<Seg> introDbSegments(String imdbId, int season, int episode) throws IOException {
    boolean movie = season <= 0 || episode <= 0;
    String body = get(INTRO_DB_SEGMENTS + query(imdbId, season, episode) + (movie ? "&is_movie=true" : ""));
    if (body == null) return List.of();
    Map<String, Object> o = obj(body);
    List<Seg> out = new ArrayList<>();
    Seg intro = segOf(o.get("intro"), "intro");
    Seg recap = segOf(o.get("recap"), "recap");
    Seg credits = segOf(o.get("outro"), "credits");
    Seg scene = segOf(o.get("post_credits"), "post");
    if (credits != null && scene != null && scene.start() < credits.end() && scene.end() > credits.start()) {
      credits = scene.start() > credits.start() + 1 ? new Seg("credits", credits.start(), scene.start()) : null;
    }
    for (Seg sg : new Seg[]{intro, recap, credits}) if (sg != null) out.add(sg);
    return out;
  }

  private static Seg segOf(Object v, String type) {
    if (!(v instanceof Map<?, ?> m)) return null;
    Double start = m.get("start_sec") instanceof Number n ? n.doubleValue()
        : m.get("start_ms") instanceof Number n2 ? n2.doubleValue() / 1000.0 : null;
    Double end = m.get("end_sec") instanceof Number n ? n.doubleValue()
        : m.get("end_ms") instanceof Number n2 ? n2.doubleValue() / 1000.0 : null;
    if (start == null || end == null || start < 0 || end <= start + 1) return null;
    return new Seg(type, start, end);
  }

  /**
   * AniSkip opening / ending / recap for anime. ani.zip maps the IMDb id to one MyAnimeList entry and lists that
   * entry's episodes with their TVDB season / episode; AniSkip is only asked when the requested episode is one of
   * them (a later season with its own MAL entry is not guessed).
   */
  static List<Seg> aniSkip(String imdbId, int season, int episode) throws IOException {
    String map = get(ANI_ZIP + "?imdb_id=" + URLEncoder.encode(imdbId, StandardCharsets.UTF_8));
    if (map == null) return List.of();
    Map<String, Object> o = obj(map);
    if (!(o.get("mappings") instanceof Map<?, ?> mappings) || !(mappings.get("mal_id") instanceof Number mal)) return List.of();
    String animeEp = null;
    if (o.get("episodes") instanceof Map<?, ?> eps) {
      for (Map.Entry<?, ?> e : eps.entrySet()) {
        if (!(e.getValue() instanceof Map<?, ?> ep) || !String.valueOf(e.getKey()).matches("\\d+")) continue;
        if (ep.get("seasonNumber") instanceof Number sn && ep.get("episodeNumber") instanceof Number en
            && sn.intValue() == season && en.intValue() == episode) {
          animeEp = String.valueOf(e.getKey());
          break;
        }
      }
    }
    if (animeEp == null) return List.of();
    String body = get(ANI_SKIP + mal.longValue() + "/" + animeEp
        + "?types[]=op&types[]=ed&types[]=recap&types[]=mixed-op&types[]=mixed-ed&episodeLength=0");
    if (body == null) return List.of();
    Map<String, Object> r = obj(body);
    List<Seg> out = new ArrayList<>();
    if (!Boolean.TRUE.equals(r.get("found")) || !(r.get("results") instanceof List<?> results)) return out;
    for (Object item : results) {
      if (!(item instanceof Map<?, ?> m) || !(m.get("interval") instanceof Map<?, ?> iv)) continue;
      String type = switch (String.valueOf(m.get("skipType"))) {
        case "op", "mixed-op" -> "intro";
        case "ed", "mixed-ed" -> "credits";
        case "recap" -> "recap";
        default -> null;
      };
      if (type == null || !(iv.get("startTime") instanceof Number st) || !(iv.get("endTime") instanceof Number et)) continue;
      if (et.doubleValue() > st.doubleValue() + 1) out.add(new Seg(type, Math.max(0, st.doubleValue()), et.doubleValue()));
    }
    return out;
  }

  private static String query(String imdbId, int season, int episode) {
    String q = "?imdb_id=" + URLEncoder.encode(imdbId, StandardCharsets.UTF_8);
    if (season > 0 && episode > 0) q += "&season=" + season + "&episode=" + episode;
    return q;
  }

  /** {@code {"intro":[{"start_ms":null,"end_ms":114179}],"credits":[{"start_ms":3082920,"end_ms":null}], ...}} */
  static List<Seg> theIntroDb(String imdbId, int season, int episode) throws IOException {
    String body = get(THE_INTRO_DB + query(imdbId, season, episode));
    if (body == null) return List.of();
    return parseTheIntroDb(body);
  }

  static List<Seg> parseTheIntroDb(String body) throws IOException {
    Map<String, Object> o = obj(body);
    List<Seg> out = new ArrayList<>();
    for (String type : new String[]{"intro", "recap", "credits", "preview"}) {
      if (!(o.get(type) instanceof List<?> list)) continue;
      for (Object item : list) {
        if (!(item instanceof Map<?, ?> m)) continue;
        double start = m.get("start_ms") instanceof Number n ? n.doubleValue() / 1000.0 : 0;
        double end = m.get("end_ms") instanceof Number n ? n.doubleValue() / 1000.0 : Double.POSITIVE_INFINITY;
        if (end > start + 1) out.add(new Seg(type, Math.max(0, start), end));
      }
    }
    return out;
  }

  /** The answer body, or null when the title isn't in the database (HTTP 404). */
  private static String get(String url) throws IOException {
    try {
      return new String(StremioAddons.fetchBytes(url, "application/json", 256 * 1024), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      if (ex.getMessage() != null && ex.getMessage().contains("HTTP 404")) return null;
      throw ex;
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> obj(String json) throws IOException {
    try {
      Object v = Json.parse(json, 256 * 1024);
      return v instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid answer");
    }
  }
}
