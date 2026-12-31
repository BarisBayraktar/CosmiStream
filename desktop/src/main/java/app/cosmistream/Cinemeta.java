package app.cosmistream;

import java.awt.Color;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client for Stremio's official Cinemeta add-on (public catalog + metadata keyed by IMDb id). Titles from
 * here carry real IMDb ids, so stream add-ons can find streams for them. All calls block; run off the EDT.
 */
final class Cinemeta {
  static final String BASE = "https://v3-cinemeta.strem.io";
  private static final Pattern YEAR = Pattern.compile("(\\d{4})");

  private Cinemeta() {}

  /** Country and original language of titles whose metadata was loaded ({@code {country, language}}, may be null). */
  static final java.util.Map<String, String[]> ORIGIN = new java.util.concurrent.ConcurrentHashMap<>();
  /** Series status ("Ended", "Continuing") and release span ("2008\u20132013") by IMDb id, when Cinemeta has them. */
  static final java.util.Map<String, String> STATUS = new java.util.concurrent.ConcurrentHashMap<>();
  static final java.util.Map<String, String> RELEASE_INFO = new java.util.concurrent.ConcurrentHashMap<>();
  /** Episode IMDb ratings by "tt..:season:episode". */
  static final java.util.Map<String, String> EPISODE_RATING = new java.util.concurrent.ConcurrentHashMap<>();

  /** Full metadata for a title: the enriched card, its cast and (for series) its episodes. */
  record Meta(MediaCatalog.MediaCard card, List<String> cast, List<MediaCatalog.EpisodeItem> episodes,
              List<Release> releases) {}

  /** A series episode with its exact release instant (null when unknown) and still image URL (may be null). */
  record Release(int season, int episode, String title, java.time.Instant released, String thumbnail) {}

  /** "movie" / "series" for a card type. */
  static String apiType(MediaCatalog.MediaCard card) {
    return "Series".equalsIgnoreCase(card.type()) ? "series" : "movie";
  }

  /** Genres Cinemeta's "top" catalogs can be filtered by (its manifest's genre options). */
  static final List<String> GENRE_OPTIONS = List.of("Action", "Adventure", "Animation", "Biography", "Comedy", "Crime",
      "Documentary", "Drama", "Family", "Fantasy", "History", "Horror", "Mystery", "Romance", "Sci-Fi", "Sport",
      "Thriller", "War", "Western");

  /** The most popular titles of one genre (Cinemeta "top" catalog with {@code genre=}). */
  static List<MediaCatalog.MediaCard> genreCatalog(String type, String genre) throws IOException {
    String url = BASE + "/catalog/" + type + "/top/genre="
        + URLEncoder.encode(genre, StandardCharsets.UTF_8).replace("+", "%20") + ".json";
    Map<String, Object> root = parse(MetaDiskCache.fetch(url, StremioAddons::fetchText));
    List<MediaCatalog.MediaCard> out = new ArrayList<>();
    List<Object> metas = root == null ? null : Json.arr(root.get("metas"));
    if (metas == null) return out;
    for (Object o : metas) {
      MediaCatalog.MediaCard c = toCard(Json.obj(o), type);
      if (c != null) out.add(c);
    }
    return out;
  }

  /** Popular titles ("top" catalog), or search results when {@code query} is non-blank. */
  static List<MediaCatalog.MediaCard> catalog(String type, String query) throws IOException {
    String url = BASE + "/catalog/" + type + "/top"
        + (query == null || query.isBlank() ? "" : "/search=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8).replace("+", "%20"))
        + ".json";
    Map<String, Object> root = parse(MetaDiskCache.fetch(url, StremioAddons::fetchText));
    List<MediaCatalog.MediaCard> out = new ArrayList<>();
    List<Object> metas = root == null ? null : Json.arr(root.get("metas"));
    if (metas == null) return out;
    for (Object o : metas) {
      MediaCatalog.MediaCard c = toCard(Json.obj(o), type);
      if (c != null) out.add(c);
    }
    return out;
  }

  /** Fetches {@code /meta/<type>/<id>.json}. */
  static Meta meta(String type, String id) throws IOException {
    Map<String, Object> root = parse(MetaDiskCache.fetch(BASE + "/meta/" + type + "/" + id + ".json", StremioAddons::fetchText));
    Map<String, Object> m = root == null ? null : Json.obj(root.get("meta"));
    if (m != null) m = correctMislinked(id, m);
    MediaCatalog.MediaCard card = toCard(m, type);
    if (card == null) throw new IOException("No metadata for " + id);
    String country = Json.str(m, "country");
    String language = Json.str(m, "language");
    if (country != null || language != null) ORIGIN.put(id, new String[]{country, language});
    String status = Json.str(m, "status");
    if (status != null && !status.isBlank()) STATUS.put(id, status);
    String span = Json.str(m, "releaseInfo");
    if (span != null && !span.isBlank()) RELEASE_INFO.put(id, span);
    List<String> cast = new ArrayList<>();
    List<Object> castArr = Json.arr(m.get("cast"));
    if (castArr != null) for (Object c : castArr) if (c instanceof String s && cast.size() < 12) cast.add(s);
    List<MediaCatalog.EpisodeItem> eps = new ArrayList<>();
    List<Release> releases = new ArrayList<>();
    List<Object> videos = Json.arr(m.get("videos"));
    if (("series".equals(type) || "series".equalsIgnoreCase(Json.str(m, "type"))) && videos != null) {
      for (Object vo : videos) {
        Map<String, Object> v = Json.obj(vo);
        if (v == null) continue;
        Long season = Json.num(v, "season");
        Long episode = Json.num(v, "episode");
        if (season == null || episode == null) continue;
        String title = firstNonBlank(Json.str(v, "name"), Json.str(v, "title"), "Episode " + episode);
        String released = Json.str(v, "released");
        String air = released != null && released.length() >= 10 ? shortDate(released.substring(0, 10)) : "";
        String overview = firstNonBlank(Json.str(v, "overview"), Json.str(v, "description"), "");
        eps.add(new MediaCatalog.EpisodeItem(season.intValue(), episode.intValue(), title, card.duration(), air, overview, false));
        java.time.Instant at = null;
        if (released != null) {
          try {
            at = java.time.Instant.parse(released);
          } catch (java.time.format.DateTimeParseException ignored) {
            // unknown release date
          }
        }
        Object er = v.get("rating");
        if (er != null && !String.valueOf(er).isBlank() && !"0".equals(String.valueOf(er))) {
          EPISODE_RATING.put(id + ":" + season + ":" + episode, String.valueOf(er));
        }
        String thumb = Json.str(v, "thumbnail");
        releases.add(new Release(season.intValue(), episode.intValue(), title, at,
            thumb != null && thumb.startsWith("https://") ? thumb : null));
      }
      // Specials (season 0) only when there is nothing else.
      if (eps.stream().anyMatch(e -> e.season() > 0)) eps.removeIf(e -> e.season() == 0);
      eps.sort(Comparator.comparingInt(MediaCatalog.EpisodeItem::season).thenComparingInt(MediaCatalog.EpisodeItem::episode));
      releases.sort(Comparator.comparingInt(Release::season).thenComparingInt(Release::episode));
    }
    return new Meta(card, cast, eps, releases);
  }

  /** IMDb's own name, year, poster and stars per id ({@code {name, year, image, stars}}); empty when IMDb didn't answer. */
  private static final Map<String, String[]> IMDB_BASICS = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * Cinemeta takes most of a title's metadata from TMDB, and a few IMDb ids are linked to the wrong TMDB entry:
   * tt0079499, the 1979 RSC "Macbeth", comes back as the 2010 short "Salesman Pete and the Amazing Stone from
   * Outer Space!" with its plot, genres (so it lands in Cartoons), runtime and artwork. When IMDb's record for the
   * id has a different name and a different year, the id's IMDb name, year and poster are used instead, and
   * Cinemeta's TMDB-side fields (plot, genres, runtime, background, logo, trailers) are dropped. The rating and
   * IMDb-side details stay.
   */
  static Map<String, Object> correctMislinked(String id, Map<String, Object> m) {
    String[] imdb = IMDB_BASICS.computeIfAbsent(id, Cinemeta::imdbBasics);
    if (imdb.length == 0) return m;
    String name = Json.str(m, "name");
    Matcher ym = YEAR.matcher(firstNonBlank(Json.str(m, "releaseInfo"), Json.str(m, "year"), ""));
    int year = ym.find() ? Integer.parseInt(ym.group(1)) : 0;
    int imdbYear = imdb[1].isEmpty() ? 0 : Integer.parseInt(imdb[1]);
    if (!isMislinked(name, year, imdb[0], imdbYear)) return m;
    Map<String, Object> fixed = new java.util.LinkedHashMap<>(m);
    fixed.put("name", imdb[0]);
    if (imdbYear > 0) fixed.put("releaseInfo", String.valueOf(imdbYear));
    else fixed.remove("releaseInfo");
    for (String k : new String[]{"year", "description", "genres", "genre", "runtime", "background", "logo",
        "trailers", "trailerStreams", "moviedb_id", "slug"}) {
      fixed.remove(k);
    }
    if (!imdb[2].isEmpty()) fixed.put("poster", imdb[2]);
    MediaCatalog.BACKGROUNDS.remove(id);
    MediaCatalog.LOGOS.remove(id);
    MediaCatalog.GENRES.remove(id);
    MediaCatalog.TRAILERS.remove(id);
    MediaCatalog.TRAILER_LIST.remove(id);
    MediaCatalog.KNOWN.remove(id);
    return fixed;
  }

  /** IMDb's lead actors for an id ("Ian McKellen, Judi Dench"), at most four; empty when unknown. */
  static List<String> imdbStars(String id) {
    if (id == null || !id.matches("tt\\d+")) return List.of();
    String[] imdb = IMDB_BASICS.computeIfAbsent(id, Cinemeta::imdbBasics);
    if (imdb.length < 4 || imdb[3].isEmpty()) return List.of();
    List<String> out = new ArrayList<>();
    for (String n : imdb[3].split("\\s*,\\s*")) if (!n.isBlank() && out.size() < 4) out.add(n.trim());
    return out;
  }

  /** IMDb's lead actors, then Cinemeta's billed cast (the title's details must have been loaded), no repeats. */
  static List<String> castFor(String id) {
    java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>(imdbStars(id));
    Meta meta = MediaCatalog.META.get(id);
    if (meta != null) for (String c : meta.cast()) if (all.size() < 12) all.add(c);
    return List.copyOf(all);
  }

  /** True when the names share nothing (neither contains the other) and the years are more than a year apart. */
  static boolean isMislinked(String name, int year, String imdbName, int imdbYear) {
    String a = normTitle(name), b = normTitle(imdbName);
    if (a.isEmpty() || b.isEmpty() || a.contains(b) || b.contains(a)) return false;
    return year > 0 && imdbYear > 0 && Math.abs(year - imdbYear) > 1;
  }

  private static String normTitle(String s) {
    if (s == null) return "";
    return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
  }

  /** {name, year, image, stars, kind} from IMDb's suggestion API for one id; empty array on any failure. */
  private static String[] imdbBasics(String id) {
    try {
      Map<String, Object> root = Json.obj(Json.parse(
          StremioAddons.fetchText("https://v3.sg.media-imdb.com/suggestion/x/" + id + ".json"), 256 * 1024));
      List<Object> d = root == null ? null : Json.arr(root.get("d"));
      if (d == null) return new String[0];
      for (Object o : d) {
        Map<String, Object> e = Json.obj(o);
        if (e == null || !id.equals(Json.str(e, "id"))) continue;
        String l = Json.str(e, "l");
        if (l == null || l.isBlank()) return new String[0];
        Long y = Json.num(e, "y");
        Map<String, Object> img = Json.obj(e.get("i"));
        String url = img == null ? null : Json.str(img, "imageUrl");
        String stars = Json.str(e, "s");
        return new String[]{l.trim(), y == null ? "" : String.valueOf(y),
            url != null && url.startsWith("https://") ? url : "", stars == null ? "" : stars.trim(),
            firstNonBlank(Json.str(e, "qid"), "")};
      }
    } catch (Exception ignored) {
      // IMDb unreachable: keep Cinemeta's data
    }
    return new String[0];
  }

  /**
   * Looks a title up by id when its type is unknown (e.g. a library entry): IMDb says which it is, else series, then movie.
   * (Cinemeta answers for the wrong type too, with another title's data: the series of tt0137523, Fight Club, is a
   * cartoon, and the movie of tt0903747, Breaking Bad, is "Mirror".)
   */
  static Meta metaAnyType(String id) throws IOException {
    String[] imdb = IMDB_BASICS.computeIfAbsent(id, Cinemeta::imdbBasics);
    boolean series = seriesFirst(imdb.length < 5 ? "" : imdb[4]);
    try {
      return meta(series ? "series" : "movie", id);
    } catch (IOException ex) {
      return meta(series ? "movie" : "series", id);
    }
  }

  /** From IMDb's kind of a title ("movie", "tvMovie", "tvSeries", "tvMiniSeries"...); "" when it isn't known. */
  static boolean seriesFirst(String kind) {
    return kind.isEmpty() || kind.equals("tvSeries") || kind.equals("tvMiniSeries");
  }

  private static Map<String, Object> parse(String body) throws IOException {
    try {
      return Json.obj(Json.parse(body, StremioAddons.MAX_BYTES));
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid Cinemeta response: " + ex.getMessage());
    }
  }

  /** Maps a Cinemeta meta object to a card and records its artwork URLs. Returns null without an IMDb id. */
  static MediaCatalog.MediaCard toCard(Map<String, Object> m, String fallbackType) {
    if (m == null) return null;
    String id = Json.str(m, "imdb_id");
    if (id == null || !id.startsWith("tt")) id = Json.str(m, "id");
    String name = Json.str(m, "name");
    if (id == null || !id.matches("tt\\d+") || name == null || name.isBlank()) return null;
    String type = firstNonBlank(Json.str(m, "type"), fallbackType, "movie");
    boolean series = "series".equalsIgnoreCase(type);
    String releaseInfo = firstNonBlank(Json.str(m, "releaseInfo"), Json.str(m, "year"), "");
    Matcher ym = YEAR.matcher(releaseInfo);
    int year = ym.find() ? Integer.parseInt(ym.group(1)) : 0;
    Object ratingObj = m.get("imdbRating");
    String rating = ratingObj == null ? "" : String.valueOf(ratingObj);
    if (rating.equals("0") || rating.equals("0.0") || rating.equals("null")) rating = "";
    List<Object> genres = Json.arr(m.get("genres"));
    if (genres == null) genres = Json.arr(m.get("genre"));
    String genre = "";
    if (genres != null) for (Object g : genres) if (g instanceof String s && !s.isBlank()) { genre = s; break; }
    String runtime = normalizeRuntime(Json.str(m, "runtime"));
    String synopsis = firstNonBlank(Json.str(m, "description"), "");
    String poster = Json.str(m, "poster");
    String background = Json.str(m, "background");
    if (poster != null && poster.startsWith("https://")) MediaCatalog.POSTERS.put(id, poster);
    if (background != null && background.startsWith("https://")) MediaCatalog.BACKGROUNDS.put(id, background);
    String logo = Json.str(m, "logo");
    if (logo != null && logo.startsWith("https://")) MediaCatalog.LOGOS.put(id, logo);
    List<MediaCatalog.TrailerItem> allTrailers = trailerList(m);
    if (!allTrailers.isEmpty()) {
      MediaCatalog.TRAILERS.put(id, allTrailers.get(0).ytId());
      MediaCatalog.TRAILER_LIST.merge(id, allTrailers, (oldList, newList) -> newList.size() >= oldList.size() ? newList : oldList);
    }
    if (genres != null) {
      List<String> all = new ArrayList<>();
      for (Object g : genres) if (g instanceof String s && !s.isBlank() && all.size() < 4) all.add(s);
      if (!all.isEmpty()) MediaCatalog.GENRES.put(id, List.copyOf(all));
    }
    int h = id.hashCode();
    Color top = Color.getHSBColor(((h >>> 8) & 0xFF) / 255f, 0.55f, 0.42f);
    Color bottom = Color.getHSBColor(((h >>> 16) & 0xFF) / 255f, 0.45f, 0.14f);
    MediaCatalog.MediaCard card = new MediaCatalog.MediaCard(id, name.trim(), series ? "Series" : "Movie", year, rating,
        "HD", genre, runtime, synopsis, null, null, null, 0.0, top, bottom, null);
    MediaCatalog.KNOWN.merge(id, card, Cinemeta::richer);
    if (!series) InCinemas.released(id, Json.str(m, "released"));
    return card;
  }

  /** All YouTube videos from {@code trailerStreams[]} and {@code trailers[]}, deduplicated by id. */
  private static List<MediaCatalog.TrailerItem> trailerList(Map<String, Object> m) {
    List<MediaCatalog.TrailerItem> out = new ArrayList<>();
    java.util.Set<String> seen = new java.util.LinkedHashSet<>();
    List<Object> ts = Json.arr(m.get("trailerStreams"));
    if (ts != null) {
      for (Object o : ts) {
        Map<String, Object> t = Json.obj(o);
        String yt = MediaCatalog.extractYouTubeId(Json.str(t, "ytId"));
        if (yt == null || !seen.add(yt)) continue;
        String title = Json.str(t, "title");
        String type = inferVideoType(title, null);
        out.add(new MediaCatalog.TrailerItem(yt, title == null || title.isBlank() ? type : title.trim(), type, true));
      }
    }
    List<Object> tr = Json.arr(m.get("trailers"));
    if (tr != null) {
      for (Object o : tr) {
        Map<String, Object> t = Json.obj(o);
        String src = MediaCatalog.extractYouTubeId(Json.str(t, "source"));
        if (src == null || !seen.add(src)) continue;
        String type = MediaCatalog.normalizeVideoType(Json.str(t, "type"));
        out.add(new MediaCatalog.TrailerItem(src, type, type, true));
      }
    }
    return List.copyOf(out);
  }

  private static String inferVideoType(String title, String rawType) {
    if (rawType != null && !rawType.isBlank()) return MediaCatalog.normalizeVideoType(rawType);
    if (title != null) {
      String low = title.toLowerCase(Locale.ROOT);
      if (low.contains("teaser")) return "Teaser";
      if (low.contains("behind the scenes") || low.contains("making of")) return "Behind the Scenes";
      if (low.contains("featurette")) return "Featurette";
      if (low.contains("blooper") || low.contains("gag reel")) return "Bloopers";
      if (low.contains("clip")) return "Clip";
      if (low.contains("recap")) return "Recap";
    }
    return "Trailer";
  }

  /** Keeps whichever card carries more information (meta responses are richer than catalog entries). */
  private static MediaCatalog.MediaCard richer(MediaCatalog.MediaCard a, MediaCatalog.MediaCard b) {
    int sa = a.synopsis().length() + a.genre().length() + a.duration().length() + a.rating().length();
    int sb = b.synopsis().length() + b.genre().length() + b.duration().length() + b.rating().length();
    return sb >= sa ? b : a;
  }

  /** "148 min" -> "2h 28m"; already formatted values pass through. */
  static String normalizeRuntime(String raw) {
    if (raw == null || raw.isBlank()) return "";
    Matcher mm = Pattern.compile("^(\\d+)\\s*min").matcher(raw.trim().toLowerCase(Locale.ROOT));
    if (mm.find()) {
      int min = Integer.parseInt(mm.group(1));
      return min >= 60 ? (min / 60) + "h " + (min % 60) + "m" : min + "m";
    }
    return raw.trim();
  }

  private static String shortDate(String iso) {
    try {
      java.time.LocalDate d = java.time.LocalDate.parse(iso);
      return d.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + d.getDayOfMonth() + ", " + d.getYear();
    } catch (java.time.format.DateTimeParseException ex) {
      return iso;
    }
  }

  private static String firstNonBlank(String... values) {
    for (String v : values) if (v != null && !v.isBlank()) return v;
    return "";
  }
}
