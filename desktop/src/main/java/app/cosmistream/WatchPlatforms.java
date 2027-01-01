package app.cosmistream;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The streaming services that have a title, for the details page; as the Android app's WatchPlatforms.kt. With a TMDB
 * key: those of the user's country (TMDB has them from JustWatch, which has to be named). Without one: the service a
 * series is made for (TVmaze) and the services whose page for the title Wikidata knows, which may not show it in every
 * country. Blocking, never on the EDT.
 */
final class WatchPlatforms {
  /** {@code logo} is TMDB's, when it named the service. */
  record Platform(String name, String url, String logo) {
    Platform(String name, String url) { this(name, url, ""); }

    /** The service's own icon from its site, else {@code logo}; "" when neither is known. */
    String icon() { return ICONS.getOrDefault(plain(name), logo); }
  }
  /** {@code regional}: for the user's country, from JustWatch. */
  record Found(List<Platform> platforms, boolean regional, boolean note) {}

  /** Wikidata property, service, page. Not Apple TV, Amazon and MUBI: theirs also list what is only sold or described. */
  private static final String[][] SERVICES = {
      {"P1874", "Netflix", "https://www.netflix.com/title/"},
      {"P7595", "Disney+", "https://www.disneyplus.com/movies/wd/"},
      {"P7596", "Disney+", "https://www.disneyplus.com/series/wp/"},
      {"P13902", "Disney+", "https://www.disneyplus.com/browse/"},
      {"P8298", "HBO Max", "https://play.hbomax.com/"},
      {"P6466", "Hulu", "https://www.hulu.com/movie/"},
      {"P6467", "Hulu", "https://www.hulu.com/series/"},
      {"P11330", "Crunchyroll", "https://www.crunchyroll.com/series/"},
      {"P13147", "Paramount+", "https://www.paramountplus.com/shows/video/"},
      {"P11815", "Peacock", "https://www.peacocktv.com/stream-"},
  };
  /** By plain name. Loaded from the services when shown, so none are shipped with the app. */
  private static final Map<String, String> ICONS = Map.ofEntries(
      Map.entry("netflix", "https://assets.nflxext.com/us/ffe/siteui/common/icons/nficon2016.png"),
      Map.entry("disney+", "https://static-assets.bamgrid.com/product/disneyplus/favicons/disPlus-favicon-180x180.7d56f648dc95f591721935193bc827cb.png"),
      Map.entry("hbomax", "https://www.hbomax.com/dotcom/img/hbomax/apple-touch-icon.png"),
      Map.entry("max", "https://www.hbomax.com/dotcom/img/hbomax/apple-touch-icon.png"),
      Map.entry("hulu", "https://assetshuluimcom-a.akamaihd.net/h3o/icons/favicon.ico.png"),
      Map.entry("crunchyroll", "https://www.crunchyroll.com/build/assets/img/favicons/apple-touch-icon-v2-114x114.png"),
      Map.entry("paramount+", "https://www.paramountplus.com/favicon.ico"),
      Map.entry("peacock", "https://www.peacocktv.com/static/toolkit/0.53.0/peacock/favicons/apple-touch-icon_180x180.png"),
      Map.entry("tabii", "https://www.tabii.com/favicon.ico"),
      Map.entry("primevideo", "https://m.media-amazon.com/images/G/01/digital/video/DVUI/favicons/favicon-196x196.png"),
      Map.entry("amazonprimevideo", "https://m.media-amazon.com/images/G/01/digital/video/DVUI/favicons/favicon-196x196.png"),
      Map.entry("appletv", "https://tv.apple.com/assets/favicon/favicon-180.png"),
      Map.entry("appletv+", "https://tv.apple.com/assets/favicon/favicon-180.png"),
      Map.entry("gain", "https://www.gain.tv/apple-touch-icon.png"),
      Map.entry("exxen", "https://www.exxen.com/favicon.png"),
      Map.entry("tod", "https://www.todtv.com.tr/favicon.ico"),
      Map.entry("puhutv", "https://img-puhutv.mncdn.com/assets/android-icon-192x192.png"),
      Map.entry("mubi", "https://mubi.com/apple-touch-icon.png"),
      Map.entry("youtube", "https://www.youtube.com/img/desktop/yt_1200.png"),
      Map.entry("dailymotion", "https://static.neon-ssr.dailymotion.com/neon-user-ssr/static/favicons/android-icon-192x192.12ce02f3a914dc2f3d6d.png"),
      Map.entry("odysee", "https://odysee.com/public/favicon_128.png"),
      Map.entry("broadwayhd", "https://static.diceplatform.com/prod/original/dce.bhd/settings/Web_48x48.XdWQS.png"),
      Map.entry("nationaltheatreathome", "https://dr56wvhu2c8zo.cloudfront.net/na316/assets/5244fe5d-552e-4791-beb6-a7da3121b8a9.png"),
      Map.entry("marqueetv", "https://marquee.tv/images/favicon.ico"),
      Map.entry("globeplayer", "https://player.shakespearesglobe.com/static/favicon/apple-touch-icon.59f504dfebda.png"),
      Map.entry("digitaltheatre", "https://www.digitaltheatre.com/static/favicon/dtheatre/apple-touch-icon.png"),
      Map.entry("metoperaondemand", "https://ondemand.metopera.org/favicon.ico"),
      Map.entry("royalballetandoperastream", "https://static.roh.org.uk/images/favicons_rbo/apple-touch-icon.png"),
      Map.entry("glyndebourneencore", "https://www.glyndebourne.com/wp-content/themes/glyndebourne/images/favicon/apple-touch-icon.png"),
      Map.entry("operavision", "https://operavision.eu/sites/default/files/favicons/apple-touch-icon.png"),
      Map.entry("medicitv", "https://www.medici.tv/favicon.ico"),
      Map.entry("stage+", "https://www.stage-plus.com/apple-touch-icon.png"));
  private static final int MAX = 8;
  private static final Map<String, Found> CACHE = new ConcurrentHashMap<>();

  private WatchPlatforms() {}

  /** {@code region} is the country, ISO 3166-1 ("TR"); {@code lang} that of the page to open. */
  static Found find(String imdbId, boolean series, String tmdbKey, String region, String lang, String title, int year) {
    boolean keyed = TmdbClient.usable(tmdbKey);
    String key = imdbId + "|" + region + "|" + lang + "|" + keyed;
    Found hit = CACHE.get(key);
    if (hit != null) return hit;
    List<Platform> pages = new ArrayList<>();
    Platform home = series ? HomeTitles.platform(imdbId, lang) : null;
    if (home != null) pages.add(home);
    Platform stage = series ? null : StagePlatforms.find(title, year);
    if (stage != null) pages.add(stage);
    List<Platform> known = fromWikidata(imdbId);
    if (known != null) pages.addAll(known);
    List<Platform> local = region.isEmpty() ? null : TmdbClient.watchProviders(tmdbKey, imdbId, series, region);
    Found found;
    if (local != null && !local.isEmpty()) {
      List<Platform> here = new ArrayList<>();
      for (Platform p : local) here.add(pages.stream().filter(x -> same(x.name(), p.name())).findFirst().orElse(p));
      if (stage != null) here.add(stage);
      found = new Found(merge(here), true, true);
    } else {
      found = new Found(merge(pages), false, true);
    }
    if (known != null && (!keyed || local != null)) CACHE.put(key, found); // else something was unreachable
    return found;
  }

  /** "Netflix Standard with Ads" and "Netflix" are one service. */
  static boolean same(String a, String b) { return plain(a).equals(plain(b)); }

  private static String plain(String name) {
    return name.toLowerCase(Locale.ROOT).replaceAll("\\b(standard|basic|premium|essential)?\\s*with ads\\b", "")
        .replace("plus", "+").replaceAll("[^\\p{L}\\p{N}+]", "");
  }

  static List<Platform> merge(List<Platform> all) {
    List<Platform> out = new ArrayList<>();
    for (Platform p : all) {
      if (p.name() == null || p.name().isBlank() || out.size() >= MAX) continue;
      if (out.stream().noneMatch(x -> same(x.name(), p.name()))) out.add(p);
    }
    return out;
  }

  private static List<Platform> fromWikidata(String imdbId) {
    if (!imdbId.matches("tt\\d+")) return List.of();
    StringBuilder q = new StringBuilder("SELECT ?p ?v WHERE { ?item wdt:P345 \"" + imdbId + "\" . VALUES (?p ?d) { ");
    for (String[] s : SERVICES) q.append("(\"").append(s[0]).append("\" wdt:").append(s[0]).append(") ");
    q.append("} ?item ?d ?v . }");
    String body = WikiSummaries.get("https://query.wikidata.org/sparql?format=json&query="
        + URLEncoder.encode(q.toString(), StandardCharsets.UTF_8), "application/sparql-results+json");
    if (body == null) return null;
    try {
      Map<String, Object> results = Json.obj(Json.obj(Json.parse(body)).get("results"));
      List<Platform> out = new ArrayList<>();
      for (String[] s : SERVICES) {
        for (Object row : Json.arr(results.get("bindings"))) {
          Map<String, Object> r = Json.obj(row);
          String v = Json.str(Json.obj(r.get("v")), "value");
          if (!s[0].equals(Json.str(Json.obj(r.get("p")), "value")) || v == null || !v.matches("[A-Za-z0-9:._/-]{1,160}")) continue;
          out.add(new Platform(s[1], s[2] + v));
          break;
        }
      }
      return out;
    } catch (Exception e) {
      return null;
    }
  }
}
