package app.cosmistream;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Free, zero-API-key multilingual title lookup backed by Wikidata (IMDb ID {@code P345} ->
 * localized {@code rdfs:label} & aliases in any ISO-639-1 language such as {@code tr}, {@code de},
 * {@code es}, {@code fr}, {@code ru}, {@code pt}, {@code ar}, {@code ja}, {@code ko}, {@code en})
 * plus reverse multilingual search (non-English query -> IMDb IDs for Discover).
 */
final class MultiLangTitles {
  private static final HttpClient HTTP = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(6))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();

  private static final Map<String, List<String>> BY_IMDB_LANG = new ConcurrentHashMap<>();
  private static final Map<String, List<String>> SEARCH_IMDB_CACHE = new ConcurrentHashMap<>();

  private MultiLangTitles() {}

  /**
   * Returns localized title variants for {@code imdbId} in {@code targetLang} (plus {@code fallbackTitle}),
   * ordered with localized titles first so regional providers (e.g. Turkish sites) match immediately.
   */
  static List<String> titlesFor(String imdbId, String fallbackTitle, String targetLang) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    String lang = normalizeLang(targetLang);
    if (imdbId != null && imdbId.matches("tt\\d+") && !lang.isEmpty() && !"en".equals(lang)) {
      List<String> localized = fetchLocalizedByImdb(imdbId, lang);
      for (String t : localized) if (t != null && !t.isBlank()) out.add(t.trim());
    }
    if (fallbackTitle != null && !fallbackTitle.isBlank()) out.add(fallbackTitle.trim());
    return new ArrayList<>(out);
  }

  /**
   * The one title to show for each of {@code imdbIds} in {@code lang} (ISO 639-1): Wikidata's label, never an alias.
   * Ids without one are left out; null when Wikidata couldn't be reached. Cinemeta names some foreign films by their
   * original title ("En nombre de otro"): {@code english} gets the English title of those, by {@link #englishKey}.
   */
  static Map<String, String> labels(List<String> imdbIds, String lang, Map<String, String> english) {
    List<String> ids = imdbIds.stream().filter(i -> i.matches("tt\\d+")).toList();
    if (ids.isEmpty() || !lang.matches("[a-z]{2}")) return Map.of();
    String sparql = "SELECT ?i ?l ?o ?e WHERE { VALUES ?i { \"" + String.join("\" \"", ids) + "\" } "
        + "?item wdt:P345 ?i . OPTIONAL { ?item rdfs:label ?l . FILTER(LANG(?l) = \"" + lang + "\") } "
        + "OPTIONAL { ?item wdt:P1476 ?o ; rdfs:label ?e . FILTER(LANG(?e) = \"en\" && "
        + "LANG(?o) NOT IN (\"en\", \"mul\", \"zxx\") && LCASE(STR(?o)) != LCASE(STR(?e))) } }";
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create("https://query.wikidata.org/sparql?format=json&query="
              + URLEncoder.encode(sparql, StandardCharsets.UTF_8)))
          .timeout(Duration.ofSeconds(10))
          .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION + " (https://codefloe.com/BarisBayraktar/CosmiStream)")
          .header("Accept", "application/sparql-results+json")
          .GET().build();
      HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() != 200) return null;
      Map<String, Object> root = Json.obj(Json.parse(resp.body(), 2 * 1024 * 1024));
      Map<String, Object> results = root == null ? null : Json.obj(root.get("results"));
      List<Object> bindings = results == null ? null : Json.arr(results.get("bindings"));
      Map<String, String> out = new java.util.HashMap<>();
      if (bindings != null) for (Object b : bindings) {
        Map<String, Object> row = Json.obj(b);
        String id = value(row, "i"), title = value(row, "l"), original = value(row, "o"), en = value(row, "e");
        if (id == null) continue;
        if (title != null) out.putIfAbsent(id, withoutNote(title));
        if (original != null && en != null) english.put(englishKey(id, original), withoutNote(en));
      }
      return out;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return null;
    } catch (Exception ex) {
      return null;
    }
  }

  /** A variable of a SPARQL result row, or null when it is unbound or blank. */
  private static String value(Map<String, Object> row, String name) {
    Map<String, Object> cell = row == null ? null : Json.obj(row.get(name));
    String v = cell == null ? null : Json.str(cell, "value");
    return v == null || v.isBlank() ? null : v;
  }

  static String englishKey(String imdbId, String originalTitle) {
    return imdbId + "|" + originalTitle.trim().toLowerCase(Locale.ROOT);
  }

  /** "Attack on Titan (TV serisi)" -> "Attack on Titan": the note tells articles apart, it isn't in the title. */
  static String withoutNote(String label) {
    String l = label.trim();
    String bare = l.replaceFirst("\\s*\\([^()]*\\)$", "");
    return bare.isEmpty() ? l : bare;
  }

  /** Queries Wikidata SPARQL by IMDb ID ({@code wdt:P345}) for labels in {@code lang}. Cached in memory. */
  static List<String> fetchLocalizedByImdb(String imdbId, String lang) {
    String key = imdbId + "|" + lang;
    List<String> cached = BY_IMDB_LANG.get(key);
    if (cached != null) return cached;
    // Every plugin asks at the same moment: one request, and the others wait for its answer.
    synchronized (ASKING.computeIfAbsent(key, k -> new Object())) {
      try {
        cached = BY_IMDB_LANG.get(key);
        return cached != null ? cached : askLocalized(imdbId, lang, key);
      } finally {
        ASKING.remove(key);
      }
    }
  }

  private static final Map<String, Object> ASKING = new java.util.concurrent.ConcurrentHashMap<>();

  private static List<String> askLocalized(String imdbId, String lang, String key) {
    List<String> found = new ArrayList<>();
    try {
      String sparql = "SELECT DISTINCT ?l WHERE { ?item wdt:P345 \"" + imdbId + "\" . "
          + "{ ?item rdfs:label ?l . } UNION { ?item skos:altLabel ?l . } "
          + "FILTER(LANG(?l) = \"" + lang + "\") } LIMIT 6";
      String url = "https://query.wikidata.org/sparql?format=json&query="
          + URLEncoder.encode(sparql, StandardCharsets.UTF_8);
      HttpRequest req = HttpRequest.newBuilder(URI.create(url))
          .timeout(Duration.ofSeconds(6))
          .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION + " (https://codefloe.com/BarisBayraktar/CosmiStream)")
          .header("Accept", "application/sparql-results+json")
          .GET().build();
      HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() == 200) {
        Map<String, Object> root = Json.obj(Json.parse(resp.body(), 2 * 1024 * 1024));
        Map<String, Object> results = root == null ? null : Json.obj(root.get("results"));
        List<Object> bindings = results == null ? null : Json.arr(results.get("bindings"));
        if (bindings != null) {
          LinkedHashSet<String> uniq = new LinkedHashSet<>();
          for (Object b : bindings) {
            Map<String, Object> bm = Json.obj(b);
            Map<String, Object> lv = bm == null ? null : Json.obj(bm.get("l"));
            String val = lv == null ? null : Json.str(lv, "value");
            if (val != null && !val.isBlank()) uniq.add(val.trim());
          }
          found.addAll(uniq);
        }
      }
    } catch (Exception ignored) {}
    List<String> immutable = List.copyOf(found);
    BY_IMDB_LANG.put(key, immutable);
    return immutable;
  }

  /**
   * Resolves a multilingual user search query (e.g. Turkish "Yüzüklerin Efendisi", German "Der Herr der Ringe",
   * Spanish "La Casa de Papel", etc.) to IMDb IDs via Wikidata so Discover finds movies & series in any language.
   */
  static List<String> searchImdbIds(String query, String preferredLang) {
    if (query == null || query.trim().length() < 3) return List.of();
    String q = query.trim();
    String lang = normalizeLang(preferredLang);
    if (lang.isEmpty()) lang = "en";
    String cacheKey = lang + "|" + q.toLowerCase(Locale.ROOT);
    List<String> cached = SEARCH_IMDB_CACHE.get(cacheKey);
    if (cached != null) return cached;

    LinkedHashSet<String> imdbIds = new LinkedHashSet<>();
    try {
      // 1. Search Wikidata entities in preferred language (and fallback to default/tr/en)
      String searchUrl = "https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json&type=item&limit=8"
          + "&language=" + URLEncoder.encode(lang, StandardCharsets.UTF_8)
          + "&uselang=en&search=" + URLEncoder.encode(q, StandardCharsets.UTF_8);
      HttpRequest req = HttpRequest.newBuilder(URI.create(searchUrl))
          .timeout(Duration.ofSeconds(5))
          .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION)
          .GET().build();
      HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() == 200) {
        Map<String, Object> root = Json.obj(Json.parse(resp.body(), 2 * 1024 * 1024));
        List<Object> arr = root == null ? null : Json.arr(root.get("search"));
        List<String> qids = new ArrayList<>();
        if (arr != null) {
          for (Object o : arr) {
            Map<String, Object> m = Json.obj(o);
            String id = m == null ? null : Json.str(m, "id");
            if (id != null && id.startsWith("Q")) qids.add(id);
          }
        }
        if (!qids.isEmpty()) {
          String entUrl = "https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=claims&ids="
              + String.join("|", qids);
          HttpRequest req2 = HttpRequest.newBuilder(URI.create(entUrl))
              .timeout(Duration.ofSeconds(5))
              .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION)
              .GET().build();
          HttpResponse<String> resp2 = HTTP.send(req2, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
          if (resp2.statusCode() == 200) {
            Map<String, Object> er = Json.obj(Json.parse(resp2.body(), 4 * 1024 * 1024));
            Map<String, Object> entities = er == null ? null : Json.obj(er.get("entities"));
            if (entities != null) {
              for (String qid : qids) {
                Map<String, Object> ent = Json.obj(entities.get(qid));
                Map<String, Object> claims = ent == null ? null : Json.obj(ent.get("claims"));
                List<Object> p345 = claims == null ? null : Json.arr(claims.get("P345"));
                if (p345 != null) {
                  for (Object c : p345) {
                    Map<String, Object> cm = Json.obj(c);
                    Map<String, Object> ms = cm == null ? null : Json.obj(cm.get("mainsnak"));
                    Map<String, Object> dv = ms == null ? null : Json.obj(ms.get("datavalue"));
                    String val = dv == null ? null : Json.str(dv, "value");
                    if (val != null && val.matches("tt\\d+")) imdbIds.add(val);
                  }
                }
              }
            }
          }
        }
      }
    } catch (Exception ignored) {}
    List<String> res = List.copyOf(imdbIds);
    SEARCH_IMDB_CACHE.put(cacheKey, res);
    return res;
  }

  static String normalizeLang(String lang) {
    if (lang == null || lang.isBlank()) return "";
    String l = lang.trim().toLowerCase(Locale.ROOT);
    int dash = l.indexOf('-');
    if (dash > 0) l = l.substring(0, dash);
    int under = l.indexOf('_');
    if (under > 0) l = l.substring(0, under);
    return l.matches("[a-z]{2}") ? l : "";
  }
}
