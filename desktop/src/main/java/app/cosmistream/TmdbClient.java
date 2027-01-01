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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Optional TMDB API v3 client (used when the user has entered a TMDB API key or v4 Read Access Token in
 * Settings -> Metadata -> Provider API Keys). All calls block; run off the EDT.
 */
final class TmdbClient {
  private static final String BASE = "https://api.themoviedb.org/3";
  private static final String IMG_PROFILE = "https://image.tmdb.org/t/p/w185";
  private static final String IMG_PROFILE_LARGE = "https://image.tmdb.org/t/p/w300";
  private static final String IMG_POSTER = "https://image.tmdb.org/t/p/w342";

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NORMAL)
      .connectTimeout(Duration.ofSeconds(10))
      .build();

  private static final Map<String, Long> IMDB_TO_TMDB = new ConcurrentHashMap<>();
  private static final Map<String, List<MediaCatalog.CastMember>> CAST_CACHE = new ConcurrentHashMap<>();
  private static final Map<String, List<MediaCatalog.TrailerItem>> VIDEOS_CACHE = new ConcurrentHashMap<>();
  private static final Map<String, MediaCatalog.PersonInfo> PERSON_CACHE = new ConcurrentHashMap<>();
  private static final Map<String, String> TMDB_TO_IMDB = new ConcurrentHashMap<>();

  private TmdbClient() {}

  static boolean usable(String apiKey) {
    return apiKey != null && !apiKey.trim().isEmpty();
  }

  static List<MediaCatalog.CastMember> cachedCast(String imdbId) {
    return imdbId == null ? null : CAST_CACHE.get(imdbId);
  }

  static List<MediaCatalog.TrailerItem> cachedVideos(String imdbId) {
    return imdbId == null ? null : VIDEOS_CACHE.get(imdbId);
  }

  /** Full cast (with portrait URLs and character names) for an IMDb title via TMDB. */
  static List<MediaCatalog.CastMember> cast(String apiKey, String lang, String imdbId, boolean show) {
    if (!usable(apiKey) || imdbId == null || !imdbId.matches("tt\\d+")) return List.of();
    List<MediaCatalog.CastMember> hit = CAST_CACHE.get(imdbId);
    if (hit != null) return hit;
    try {
      long tmdbId = resolveTmdbId(apiKey, imdbId, show);
      if (tmdbId <= 0) return List.of();
      String path = show ? ("/tv/" + tmdbId + "/credits") : ("/movie/" + tmdbId + "/credits");
      Map<String, Object> root = getJson(apiKey, path, langParam(lang));
      List<Object> arr = root == null ? null : Json.arr(root.get("cast"));
      if (arr == null || arr.isEmpty()) return List.of();
      List<MediaCatalog.CastMember> out = new ArrayList<>();
      Set<Long> seen = new LinkedHashSet<>();
      for (Object o : arr) {
        if (out.size() >= 30) break;
        Map<String, Object> c = Json.obj(o);
        if (c == null) continue;
        String name = Json.str(c, "name");
        if (name == null || name.isBlank()) continue;
        Long pid = Json.num(c, "id");
        long idVal = pid == null ? 0L : pid;
        if (idVal > 0 && !seen.add(idVal)) continue;
        String character = Json.str(c, "character");
        String profile = Json.str(c, "profile_path");
        String photo = (profile != null && profile.startsWith("/")) ? (IMG_PROFILE + profile) : null;
        out.add(new MediaCatalog.CastMember(name.trim(), character == null ? "" : character.trim(), photo, null, null, idVal));
      }
      List<MediaCatalog.CastMember> fin = List.copyOf(out);
      if (!fin.isEmpty()) CAST_CACHE.put(imdbId, fin);
      return fin;
    } catch (IOException ex) {
      return List.of();
    }
  }

  private static final Map<String, String> OVERVIEW_CACHE = new ConcurrentHashMap<>();

  /**
   * The title's plot summary in {@code lang} (TMDB's translation), or null when TMDB has none in that language
   * (TMDB then sends an empty overview, so the English one from the catalog stays).
   */
  static String overview(String apiKey, String lang, String imdbId, boolean show) {
    if (!usable(apiKey) || imdbId == null || !imdbId.matches("tt\\d+") || lang == null || lang.isBlank()) return null;
    String key = imdbId + "|" + lang;
    String hit = OVERVIEW_CACHE.get(key);
    if (hit != null) return hit.isEmpty() ? null : hit;
    try {
      long tmdbId = resolveTmdbId(apiKey, imdbId, show);
      if (tmdbId <= 0) return null;
      Map<String, Object> root = getJson(apiKey, (show ? "/tv/" : "/movie/") + tmdbId, langParam(lang));
      if (root == null) return null; // a failed request, not "no translation": ask again next time
      offerTitle(root, imdbId, lang, show);
      String o = Json.str(root, "overview");
      o = o == null ? "" : o.trim();
      if (WikiSummaries.looksEnglish(o)) o = ""; // the English text pasted in as the "translation"
      OVERVIEW_CACHE.put(key, o);
      return o.isEmpty() ? null : o;
    } catch (IOException ex) {
      return null;
    }
  }

  /**
   * The name TMDB gave with the plot, for titles Wikidata has none for. Without a translation TMDB sends the original
   * name ("\u9032\u6483\u306e\u5de8\u4eba" to a Turkish reader), so that one only counts when the title was made in {@code lang}.
   */
  private static void offerTitle(Map<String, Object> root, String imdbId, String lang, boolean show) {
    String name = Json.str(root, show ? "name" : "title");
    String original = Json.str(root, show ? "original_name" : "original_title");
    String code = MultiLangTitles.normalizeLang(lang);
    if (name != null && (!name.equals(original) || code.equals(Json.str(root, "original_language")))) {
      LocalTitles.offer(imdbId, code, name);
    }
  }

  /** All YouTube trailers, teasers, clips, featurettes, etc. for an IMDb title via TMDB. */
  static List<MediaCatalog.TrailerItem> videos(String apiKey, String lang, String imdbId, boolean show) {
    if (!usable(apiKey) || imdbId == null || !imdbId.matches("tt\\d+")) return List.of();
    List<MediaCatalog.TrailerItem> hit = VIDEOS_CACHE.get(imdbId);
    if (hit != null) return hit;
    try {
      long tmdbId = resolveTmdbId(apiKey, imdbId, show);
      if (tmdbId <= 0) return List.of();
      String path = show ? ("/tv/" + tmdbId + "/videos") : ("/movie/" + tmdbId + "/videos");
      record Scored(MediaCatalog.TrailerItem item, int score) {}
      List<Scored> scored = new ArrayList<>();
      Set<String> seen = new LinkedHashSet<>();

      String normLang = normLang(lang);
      List<String> langs = new ArrayList<>();
      if (!normLang.isEmpty()) langs.add(normLang);
      if (!"en-US".equalsIgnoreCase(normLang)) langs.add("en-US");

      for (int li = 0; li < langs.size(); li++) {
        Map<String, Object> root = getJson(apiKey, path, "language=" + enc(langs.get(li)));
        List<Object> arr = root == null ? null : Json.arr(root.get("results"));
        if (arr == null) continue;
        for (Object o : arr) {
          Map<String, Object> v = Json.obj(o);
          if (v == null) continue;
          if (!"YouTube".equalsIgnoreCase(Json.str(v, "site"))) continue;
          String key = MediaCatalog.extractYouTubeId(Json.str(v, "key"));
          if (key == null || !seen.add(key)) continue;
          String type = MediaCatalog.normalizeVideoType(Json.str(v, "type"));
          String name = Json.str(v, "name");
          if (name == null || name.isBlank()) name = type;
          boolean official = Boolean.TRUE.equals(v.get("official"));
          int sc = (official ? 100 : 0) + (li == 0 ? 40 : 20) + Trakt.videoTypeRank(type);
          scored.add(new Scored(new MediaCatalog.TrailerItem(key, name.trim(), type, official), sc));
        }
      }
      scored.sort((a, b) -> Integer.compare(b.score(), a.score()));
      List<MediaCatalog.TrailerItem> res = new ArrayList<>(scored.size());
      for (Scored s : scored) res.add(s.item());
      List<MediaCatalog.TrailerItem> fin = List.copyOf(res);
      if (!fin.isEmpty()) VIDEOS_CACHE.put(imdbId, fin);
      return fin;
    } catch (IOException ex) {
      return List.of();
    }
  }

  /** Full person info (bio, birthday, birthplace, portrait, filmography) via TMDB. */
  static MediaCatalog.PersonInfo personInfo(String apiKey, String lang, MediaCatalog.CastMember member) {
    if (!usable(apiKey) || member == null || member.name() == null || member.name().isBlank()) return null;
    String key = member.tmdbId() > 0 ? ("tmdb:" + member.tmdbId())
        : (member.imdbId() != null && !member.imdbId().isBlank() ? "imdb:" + member.imdbId()
            : "name:" + member.name().trim().toLowerCase(Locale.ROOT));
    MediaCatalog.PersonInfo hit = PERSON_CACHE.get(key);
    if (hit != null) return hit;
    try {
      long pid = member.tmdbId();
      if (pid <= 0 && member.imdbId() != null && member.imdbId().startsWith("nm")) {
        pid = findPersonByImdb(apiKey, member.imdbId());
      }
      if (pid <= 0) {
        pid = searchPersonId(apiKey, member.name());
      }
      if (pid <= 0) return null;

      String normLang = normLang(lang);
      Map<String, Object> p = getJson(apiKey, "/person/" + pid,
          "append_to_response=combined_credits,external_ids" + (normLang.isEmpty() ? "" : "&language=" + enc(normLang)));
      if (p == null) return null;
      String bio = Json.str(p, "biography");
      // Fall back to English biography if localized biography is empty.
      if ((bio == null || bio.isBlank()) && !"en-US".equalsIgnoreCase(normLang)) {
        Map<String, Object> en = getJson(apiKey, "/person/" + pid, "language=en-US");
        if (en != null) {
          String enBio = Json.str(en, "biography");
          if (enBio != null && !enBio.isBlank()) bio = enBio;
        }
      }
      String name = Json.str(p, "name");
      if (name == null || name.isBlank()) name = member.name();
      String birthday = Json.str(p, "birthday");
      String deathday = Json.str(p, "deathday");
      String birthplace = Json.str(p, "place_of_birth");
      String knownFor = Json.str(p, "known_for_department");
      String homepage = Json.str(p, "homepage");
      String profile = Json.str(p, "profile_path");
      String photo = (profile != null && profile.startsWith("/")) ? (IMG_PROFILE_LARGE + profile) : member.photoUrl();
      String imdbId = Json.str(p, "imdb_id");
      if (imdbId == null || imdbId.isBlank()) {
        imdbId = Json.str(Json.obj(p.get("external_ids")), "imdb_id");
      }
      if (imdbId == null || imdbId.isBlank()) imdbId = member.imdbId();

      List<MediaCatalog.PersonCredit> credits = parseCombinedCredits(Json.obj(p.get("combined_credits")), knownFor);
      MediaCatalog.PersonInfo info = new MediaCatalog.PersonInfo(
          name.trim(),
          bio == null ? "" : bio.trim(),
          birthday == null ? "" : birthday.trim(),
          deathday == null ? "" : deathday.trim(),
          birthplace == null ? "" : birthplace.trim(),
          knownFor == null ? "" : knownFor.trim(),
          photo,
          imdbId,
          pid,
          member.traktSlug(),
          homepage == null ? "" : homepage.trim(),
          credits
      );
      PERSON_CACHE.put(key, info);
      PERSON_CACHE.put("tmdb:" + pid, info);
      return info;
    } catch (IOException ex) {
      return null;
    }
  }

  /** Resolves a TMDB movie/TV id to an IMDb id (used when clicking a TMDB-sourced filmography credit). */
  static String resolveImdbId(String apiKey, long tmdbId, boolean show) {
    if (!usable(apiKey) || tmdbId <= 0) return null;
    String ck = (show ? "tv:" : "movie:") + tmdbId;
    String hit = TMDB_TO_IMDB.get(ck);
    if (hit != null) return hit.isEmpty() ? null : hit;
    try {
      String path = (show ? "/tv/" : "/movie/") + tmdbId + "/external_ids";
      Map<String, Object> root = getJson(apiKey, path, "");
      String id = Json.str(root, "imdb_id");
      String val = (id != null && id.matches("tt\\d+")) ? id : "";
      TMDB_TO_IMDB.put(ck, val);
      return val.isEmpty() ? null : val;
    } catch (IOException ex) {
      return null;
    }
  }

  private record RankedCredit(MediaCatalog.PersonCredit credit, double score) {}

  private static List<MediaCatalog.PersonCredit> parseCombinedCredits(Map<String, Object> cc, String knownFor) {
    if (cc == null) return List.of();
    Map<String, RankedCredit> byKey = new LinkedHashMap<>();
    boolean preferCrew = knownFor != null && !knownFor.isBlank() && !"acting".equalsIgnoreCase(knownFor);
    if (!preferCrew) addCredits(Json.arr(cc.get("cast")), false, byKey);
    if (preferCrew || byKey.size() < 6) addCredits(Json.arr(cc.get("crew")), true, byKey);
    if (preferCrew) addCredits(Json.arr(cc.get("cast")), false, byKey);

    List<RankedCredit> list = new ArrayList<>(byKey.values());
    list.sort((a, b) -> Double.compare(b.score(), a.score()));
    List<MediaCatalog.PersonCredit> out = new ArrayList<>();
    for (int i = 0; i < Math.min(list.size(), 36); i++) out.add(list.get(i).credit());
    return List.copyOf(out);
  }

  private static void addCredits(List<Object> arr, boolean crew, Map<String, RankedCredit> out) {
    if (arr == null) return;
    for (Object o : arr) {
      Map<String, Object> c = Json.obj(o);
      if (c == null) continue;
      String mt = Json.str(c, "media_type");
      boolean series = "tv".equalsIgnoreCase(mt);
      if (!series && !"movie".equalsIgnoreCase(mt)) continue;
      Long id = Json.num(c, "id");
      if (id == null || id <= 0) continue;
      String title = series ? Json.str(c, "name") : Json.str(c, "title");
      if (title == null || title.isBlank()) continue;
      String key = (series ? "tv:" : "movie:") + id;
      if (out.containsKey(key)) continue;
      String date = series ? Json.str(c, "first_air_date") : Json.str(c, "release_date");
      int year = 0;
      if (date != null && date.length() >= 4) {
        try { year = Integer.parseInt(date.substring(0, 4)); } catch (NumberFormatException ignored) {}
      }
      String role = crew ? Json.str(c, "job") : Json.str(c, "character");
      String posterPath = Json.str(c, "poster_path");
      String poster = (posterPath != null && posterPath.startsWith("/")) ? (IMG_POSTER + posterPath) : null;
      double pop = c.get("popularity") instanceof Number n ? n.doubleValue() : 0.0;
      double votes = c.get("vote_count") instanceof Number n ? n.doubleValue() : 0.0;
      double score = pop + Math.min(votes, 5000.0) * 0.04 + (poster != null ? 15.0 : 0.0);
      out.put(key, new RankedCredit(
          new MediaCatalog.PersonCredit(null, id, title.trim(), series, year, role == null ? "" : role.trim(), poster),
          score));
    }
  }

  private static final Map<Long, List<MediaCatalog.PersonCredit>> KNOWN_FOR_CACHE = new ConcurrentHashMap<>();

  /**
   * The person's best-known titles by TMDB vote count, without talk / news / reality shows (genres 10767, 10763,
   * 10764) and appearances as themselves. Cached; empty without a key or an answer.
   */
  static List<MediaCatalog.PersonCredit> knownFor(String apiKey, String lang, long personId, int max) {
    if (!usable(apiKey) || personId <= 0) return List.of();
    List<MediaCatalog.PersonCredit> hit = KNOWN_FOR_CACHE.get(personId);
    if (hit != null) return hit;
    try {
      String nl = normLang(lang);
      Map<String, Object> root = getJson(apiKey, "/person/" + personId + "/combined_credits", nl.isEmpty() ? "" : "language=" + enc(nl));
      List<Object> cast = root == null ? null : Json.arr(root.get("cast"));
      if (cast == null) return List.of();
      record Voted(MediaCatalog.PersonCredit credit, double votes) {}
      List<Voted> all = new ArrayList<>();
      Set<String> seen = new LinkedHashSet<>();
      for (Object o : cast) {
        Map<String, Object> c = Json.obj(o);
        if (c == null) continue;
        boolean series = "tv".equalsIgnoreCase(Json.str(c, "media_type"));
        Long id = Json.num(c, "id");
        if (id == null || !seen.add((series ? "tv:" : "movie:") + id)) continue;
        String role = Json.str(c, "character");
        if (role != null && role.matches("(?i).*\\b(self|himself|herself|themselves|host|narrator)\\b.*")) continue;
        List<Object> genres = Json.arr(c.get("genre_ids"));
        boolean skip = false;
        if (genres != null) for (Object g : genres) if (g instanceof Number n && (n.intValue() == 10767 || n.intValue() == 10763 || n.intValue() == 10764)) skip = true;
        if (skip) continue;
        String title = series ? Json.str(c, "name") : Json.str(c, "title");
        if (title == null || title.isBlank()) continue;
        String date = series ? Json.str(c, "first_air_date") : Json.str(c, "release_date");
        int year = 0;
        if (date != null && date.length() >= 4) {
          try { year = Integer.parseInt(date.substring(0, 4)); } catch (NumberFormatException ignored) {}
        }
        String posterPath = Json.str(c, "poster_path");
        String poster = posterPath != null && posterPath.startsWith("/") ? IMG_POSTER + posterPath : null;
        double votes = c.get("vote_count") instanceof Number n ? n.doubleValue() : 0.0;
        all.add(new Voted(new MediaCatalog.PersonCredit(null, id, title.trim(), series, year, role == null ? "" : role.trim(), poster), votes));
      }
      all.sort((a, b) -> Double.compare(b.votes(), a.votes()));
      List<MediaCatalog.PersonCredit> out = new ArrayList<>();
      for (Voted v : all) {
        if (out.size() >= max || v.votes() <= 0) break;
        out.add(v.credit());
      }
      List<MediaCatalog.PersonCredit> fin = List.copyOf(out);
      if (!fin.isEmpty()) KNOWN_FOR_CACHE.put(personId, fin);
      return fin;
    } catch (IOException ex) {
      return List.of();
    }
  }

  /** Season number → poster URL for a series ({@code /tv/{id}}'s seasons); empty when TMDB has none. */
  static Map<Integer, String> seasonPosters(String apiKey, String lang, String imdbId) throws IOException {
    Map<Integer, String> out = new java.util.HashMap<>();
    long id = resolveTmdbId(apiKey, imdbId, true);
    if (id <= 0) return out;
    Map<String, Object> root = getJson(apiKey, "/tv/" + id, langParam(lang));
    List<Object> seasons = root == null ? null : Json.arr(root.get("seasons"));
    if (seasons == null) return out;
    for (Object o : seasons) {
      Map<String, Object> sm = Json.obj(o);
      Long n = Json.num(sm, "season_number");
      String path = Json.str(sm, "poster_path");
      if (n != null && path != null && !path.isBlank()) out.put(n.intValue(), IMG_POSTER + path);
    }
    return out;
  }

  /** TMDB's episode plots of a season in {@code lang}, by episode number. */
  static Map<Integer, String> episodePlots(String apiKey, String imdbId, int season, String lang) {
    Map<Integer, String> out = new java.util.TreeMap<>();
    if (!usable(apiKey)) return out;
    try {
      long id = resolveTmdbId(apiKey, imdbId, true);
      Map<String, Object> root = id <= 0 ? null : getJson(apiKey, "/tv/" + id + "/season/" + season, langParam(lang));
      List<Object> list = root == null ? null : Json.arr(root.get("episodes"));
      if (list != null) for (Object o : list) {
        Long n = Json.num(Json.obj(o), "episode_number");
        String plot = Json.str(Json.obj(o), "overview");
        if (n != null && plot != null && !plot.isBlank()) out.put(n.intValue(), plot.strip());
      }
    } catch (IOException ignored) {
    }
    return out;
  }

  /** The services that stream a title in {@code region} (not those that only rent or sell it); null without an answer. */
  static List<WatchPlatforms.Platform> watchProviders(String apiKey, String imdbId, boolean show, String region) {
    if (!usable(apiKey)) return null;
    try {
      long id = resolveTmdbId(apiKey, imdbId, show);
      if (id <= 0) return null;
      Map<String, Object> root = getJson(apiKey, (show ? "/tv/" : "/movie/") + id + "/watch/providers", "");
      Map<String, Object> all = root == null ? null : Json.obj(root.get("results"));
      if (all == null) return null;
      List<WatchPlatforms.Platform> out = new ArrayList<>();
      Map<String, Object> here = Json.obj(all.get(region));
      if (here == null) return out;
      String link = Json.str(here, "link");
      for (String kind : new String[]{"flatrate", "free", "ads"}) {
        List<Object> list = Json.arr(here.get(kind));
        if (list != null) for (Object o : list) {
          String name = Json.str(Json.obj(o), "provider_name");
          String logo = Json.str(Json.obj(o), "logo_path");
          if (name != null) out.add(new WatchPlatforms.Platform(name, link == null ? "" : link,
              logo != null && logo.startsWith("/") ? "https://image.tmdb.org/t/p/w92" + logo : ""));
        }
      }
      return out;
    } catch (IOException ex) {
      return null;
    }
  }

  private static long resolveTmdbId(String apiKey, String imdbId, boolean show) throws IOException {
    String ck = (show ? "tv:" : "movie:") + imdbId;
    Long hit = IMDB_TO_TMDB.get(ck);
    if (hit != null) return hit;
    Map<String, Object> root = getJson(apiKey, "/find/" + enc(imdbId), "external_source=imdb_id");
    if (root == null) return 0L;
    // Only the requested type: a movie id used with /tv/{id} (or the reverse) is some unrelated title.
    List<Object> primary = Json.arr(root.get(show ? "tv_results" : "movie_results"));
    Long id = firstId(primary);
    long val = id == null ? 0L : id;
    if (val > 0) IMDB_TO_TMDB.put(ck, val);
    return val;
  }

  private static long findPersonByImdb(String apiKey, String nmId) throws IOException {
    Map<String, Object> root = getJson(apiKey, "/find/" + enc(nmId), "external_source=imdb_id");
    Long id = root == null ? null : firstId(Json.arr(root.get("person_results")));
    return id == null ? 0L : id;
  }

  private static long searchPersonId(String apiKey, String name) throws IOException {
    Map<String, Object> root = getJson(apiKey, "/search/person", "query=" + enc(name.trim()));
    List<Object> arr = root == null ? null : Json.arr(root.get("results"));
    if (arr == null || arr.isEmpty()) return 0L;
    Long first = null;
    for (Object o : arr) {
      Map<String, Object> p = Json.obj(o);
      Long id = Json.num(p, "id");
      if (id == null) continue;
      if (first == null) first = id;
      String pn = Json.str(p, "name");
      if (pn != null && pn.equalsIgnoreCase(name.trim())) return id;
    }
    return first == null ? 0L : first;
  }

  private static Long firstId(List<Object> arr) {
    if (arr == null || arr.isEmpty()) return null;
    return Json.num(Json.obj(arr.get(0)), "id");
  }

  private static Map<String, Object> getJson(String apiKey, String path, String query) throws IOException {
    String key = apiKey.trim();
    boolean bearer = key.length() > 40 || key.startsWith("eyJ");
    StringBuilder url = new StringBuilder(BASE).append(path);
    boolean hasQ = false;
    if (!bearer) {
      url.append("?api_key=").append(enc(key));
      hasQ = true;
    }
    if (query != null && !query.isBlank()) {
      url.append(hasQ ? '&' : '?').append(query);
    }
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url.toString()))
        .timeout(Duration.ofSeconds(15))
        .header("Accept", "application/json")
        .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION);
    if (bearer) b.header("Authorization", "Bearer " + key);
    try {
      HttpResponse<String> resp = HttpBodies.text(HTTP, b.GET().build(), 8 * 1024 * 1024, Duration.ofSeconds(30));
      if (resp.statusCode() / 100 != 2) return null;
      return Json.obj(Json.parse(resp.body(), StremioAddons.MAX_BYTES));
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid TMDB JSON: " + ex.getMessage());
    }
  }

  private static String normLang(String lang) {
    return (lang == null || lang.isBlank()) ? "en-US" : lang.trim();
  }

  private static String langParam(String lang) {
    String n = normLang(lang);
    return n.isEmpty() ? "" : "language=" + enc(n);
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }
}
