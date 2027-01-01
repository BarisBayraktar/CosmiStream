package app.cosmistream;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A series' own title and plot in the language it was made in, for those Wikidata and TMDB don't help with ("Çırak"
 * for Cinemeta's "Çirak"); as the Android app's HomeTitles.kt. TVmaze, asked by IMDb id, knows the title and the
 * official page; where that is tabii's, the page has the plot. Keyless; cached in memory; blocking, never on the EDT.
 */
final class HomeTitles {
  record Show(String title, String language, String officialSite, String webChannel, Long id) {}

  private static final Map<String, Show> SHOWS = new ConcurrentHashMap<>();
  private static final Map<String, String> PLOTS = new ConcurrentHashMap<>();
  private static final Pattern TABII_ID = Pattern.compile(
      "^https?://(?:www\\.)?tabii\\.com/(?:.*[?&]dt=|(?:[a-z]{2}/)?(?:detail|watch)/)(\\d+)");
  private static final Pattern NEXT_DATA = Pattern.compile("<script id=\"__NEXT_DATA__\"[^>]*>");
  private static final Set<String> TABII_LANGUAGES = Set.of("tr", "es", "ar", "ur");

  private HomeTitles() {}

  /** The title when the series was made in {@code lang} (ISO 639-1), or null. */
  static String title(String imdbId, String lang) {
    Show s = show(imdbId, lang);
    if (s == null || s.title() == null || s.title().isBlank()) return null;
    return Locale.forLanguageTag(lang).getDisplayLanguage(Locale.ENGLISH).equalsIgnoreCase(s.language()) ? s.title() : null;
  }

  /** The plot in {@code lang} from the official page, or null. */
  static String plot(String imdbId, String lang) {
    String l = MultiLangTitles.normalizeLang(lang);
    if (!TABII_LANGUAGES.contains(l)) return null;
    Show s = show(imdbId, l);
    String id = s == null ? null : tabiiId(s.officialSite());
    if (id == null) return null;
    String key = id + "|" + l;
    String known = PLOTS.get(key);
    if (known == null) {
      String page = tabiiPage(id, l);
      if (page == null) return null; // not cached: tried again next time
      known = parsePlot(page);
      if (known == null || WikiSummaries.looksEnglish(known)) known = "";
      PLOTS.put(key, known);
    }
    return known.isEmpty() ? null : known;
  }

  /** Episode number -> plot in {@code l} from the series' tabii page; empty when it has none. */
  static Map<Integer, String> episodePlots(String imdbId, int season, String l) {
    Show s = TABII_LANGUAGES.contains(l) ? show(imdbId, l) : null;
    String id = s == null ? null : tabiiId(s.officialSite());
    String page = id == null ? null : tabiiPage(id, l);
    return page == null ? Map.of() : parseEpisodePlots(page, season);
  }

  /** TVmaze's, in English. */
  static Map<Integer, String> englishEpisodePlots(String imdbId, int season) {
    Map<Integer, String> out = new java.util.TreeMap<>();
    Show s = show(imdbId, "");
    String body = s == null || s.id() == null ? null
        : WikiSummaries.get("https://api.tvmaze.com/shows/" + s.id() + "/episodes", "application/json");
    if (body == null) return out;
    try {
      for (Object o : Json.arr(Json.parse(body))) {
        Map<String, Object> e = Json.obj(o);
        Long n = Json.num(e, "season"), number = Json.num(e, "number");
        String plot = Json.str(e, "summary");
        if (n == null || n != season || number == null || plot == null) continue;
        plot = plot.replaceAll("<[^>]*>", "").replace("&amp;", "&").strip();
        if (!plot.isEmpty()) out.put(number.intValue(), plot);
      }
    } catch (Exception ignored) {
    }
    return out;
  }

  /** The last tabii page read (address, page): the plot and the episodes' come from the same one. */
  private static volatile String[] lastPage = {"", ""};

  private static String tabiiPage(String id, String l) {
    String url = "https://www.tabii.com/" + l + "/detail/" + id;
    String[] last = lastPage;
    if (last[0].equals(url)) return last[1];
    String page = WikiSummaries.get(url, "text/html");
    if (page != null) lastPage = new String[]{url, page};
    return page;
  }

  /** tabii numbers episodes through all seasons (season 2 starts with 11): here by their place in the season. */
  static Map<Integer, String> parseEpisodePlots(String html, int season) {
    Map<Integer, String> out = new java.util.TreeMap<>();
    Map<String, Object> data = tabiiData(html);
    java.util.List<Object> seasons = data == null ? null : Json.arr(data.get("seasons"));
    if (seasons == null) return out;
    for (Object o : seasons) {
      Map<String, Object> s = Json.obj(o);
      Long n = Json.num(s, "seasonNumber");
      java.util.List<Object> episodes = s == null ? null : Json.arr(s.get("episodes"));
      if (n == null || n != season || episodes == null) continue;
      for (int i = 0; i < episodes.size(); i++) {
        String plot = Json.str(Json.obj(episodes.get(i)), "description");
        if (plot != null && !plot.isBlank()) out.put(i + 1, plot.strip());
      }
    }
    return out;
  }

  private static Map<String, Object> tabiiData(String html) {
    Matcher m = NEXT_DATA.matcher(html);
    if (!m.find()) return null;
    int end = html.indexOf("</script>", m.end());
    if (end < 0) return null;
    try {
      Map<String, Object> o = Json.obj(Json.parse(html.substring(m.end(), end)));
      for (String k : new String[]{"props", "pageProps", "data"}) o = o == null ? null : Json.obj(o.get(k));
      return o;
    } catch (Exception e) {
      return null;
    }
  }

  /** The streaming service the series is made for, with its page; null for one made for television. */
  static WatchPlatforms.Platform platform(String imdbId, String lang) {
    Show s = show(imdbId, "");
    if (s == null || s.webChannel() == null || s.webChannel().isBlank()) return null;
    String l = MultiLangTitles.normalizeLang(lang);
    String id = tabiiId(s.officialSite());
    String url = id != null ? "https://www.tabii.com/" + (TABII_LANGUAGES.contains(l) ? l : "en") + "/detail/" + id
        : s.officialSite() != null && s.officialSite().startsWith("https://") ? s.officialSite() : "";
    return new WatchPlatforms.Platform(s.webChannel().strip(), url);
  }

  private static Show show(String imdbId, String lang) {
    if (imdbId == null || !imdbId.matches("tt\\d+") || "en".equals(lang)) return null;
    Show known = SHOWS.get(imdbId);
    if (known != null) return known;
    String body = WikiSummaries.get("https://api.tvmaze.com/lookup/shows?imdb=" + imdbId, "application/json");
    Show found = body == null ? null : parseShow(body);
    if (found != null) SHOWS.put(imdbId, found);
    return found;
  }

  static Show parseShow(String json) {
    try {
      Map<String, Object> o = Json.obj(Json.parse(json));
      return o == null ? null : new Show(Json.str(o, "name"), Json.str(o, "language"), Json.str(o, "officialSite"),
          Json.str(Json.obj(o.get("webChannel")), "name"), Json.num(o, "id"));
    } catch (Exception e) {
      return null;
    }
  }

  static String tabiiId(String site) {
    Matcher m = TABII_ID.matcher(site == null ? "" : site);
    return m.find() ? m.group(1) : null;
  }

  /** The description in the data tabii's page is built from. */
  static String parsePlot(String html) {
    String text = Json.str(tabiiData(html), "description");
    return text == null || text.isBlank() ? null : text.strip();
  }
}
