package app.cosmistream;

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
import java.util.concurrent.ConcurrentHashMap;

/**
 * A person's details from Wikidata, by IMDb id ("nm…"), with labels in the app language: occupations, birth name,
 * citizenship, height, spouses, awards (and how many nominations) and social profiles. Keyless; cached in memory;
 * blocking, never on the EDT. The Android app has the same lookup (PersonFacts.kt).
 */
final class PersonFacts {
  /** Everything Wikidata has, empty fields where it has nothing. */
  record Facts(List<String> occupations, String birthName, List<String> citizenships, String height,
               List<String> spouses, List<String> awards, int awardCount, int nominationCount,
               Map<String, String> socials) {
    boolean isEmpty() {
      return occupations.isEmpty() && birthName.isEmpty() && citizenships.isEmpty() && height.isEmpty()
          && spouses.isEmpty() && awardCount == 0 && nominationCount == 0 && socials.isEmpty();
    }
  }

  private static final Map<String, Facts> CACHE = new ConcurrentHashMap<>();
  private static final String UA = "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION
      + " (https://codefloe.com/BarisBayraktar/CosmiStream)";
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
      .followRedirects(HttpClient.Redirect.NORMAL).build();

  /** The big ones first in the awards line. Matched on the label in any of the app's languages. */
  private static final String[] MAJOR_AWARDS = {"academy award", "oscar", "akademi ödülü", "golden globe", "altın küre",
      "emmy", "bafta", "screen actors guild", "cannes", "palme", "venice", "venedik", "berlin", "grammy", "tony"};

  private PersonFacts() {}

  /** The person's facts with labels in {@code lang} (ISO 639-1), English where Wikidata has no label; null offline. */
  static Facts lookup(String imdbId, String lang) {
    if (imdbId == null || !imdbId.matches("nm\\d+")) return null;
    String l = MultiLangTitles.normalizeLang(lang);
    if (l.isEmpty()) l = "en";
    String key = imdbId + "|" + l;
    Facts hit = CACHE.get(key);
    if (hit != null) return hit;
    String langs = l.equals("en") ? "en" : l + ",en";

    // Two small queries: awards and nominations can run to hundreds, so they are not crossed with the rest.
    String q1 = "SELECT (GROUP_CONCAT(DISTINCT ?occL; separator=\"|\") AS ?occ) "
        + "(GROUP_CONCAT(DISTINCT ?citL; separator=\"|\") AS ?cit) (GROUP_CONCAT(DISTINCT ?spL; separator=\"|\") AS ?sp) "
        + "(SAMPLE(?bn) AS ?birthName) (SAMPLE(?h) AS ?height) (SAMPLE(?hu) AS ?unit) (SAMPLE(?ig) AS ?instagram) "
        + "(SAMPLE(?x) AS ?twitter) (SAMPLE(?fb) AS ?facebook) (SAMPLE(?tk) AS ?tiktok) (SAMPLE(?yt) AS ?youtube) WHERE { "
        + "?item wdt:P345 \"" + imdbId + "\" . "
        + "OPTIONAL { ?item wdt:P106 ?o . } OPTIONAL { ?item wdt:P27 ?c . } OPTIONAL { ?item wdt:P26 ?s . } "
        + "OPTIONAL { ?item wdt:P1477 ?bn . } "
        + "OPTIONAL { ?item p:P2048/psv:P2048 [ wikibase:quantityAmount ?h ; wikibase:quantityUnit ?hu ] . } "
        + "OPTIONAL { ?item wdt:P2003 ?ig . } OPTIONAL { ?item wdt:P2002 ?x . } OPTIONAL { ?item wdt:P2013 ?fb . } "
        + "OPTIONAL { ?item wdt:P7085 ?tk . } OPTIONAL { ?item wdt:P2397 ?yt . } "
        + "SERVICE wikibase:label { bd:serviceParam wikibase:language \"" + langs + "\". "
        + "?o rdfs:label ?occL . ?c rdfs:label ?citL . ?s rdfs:label ?spL . } }";
    String q2 = "SELECT ?awL ?nomN WHERE { { ?item wdt:P345 \"" + imdbId + "\" ; wdt:P166 ?aw . "
        + "SERVICE wikibase:label { bd:serviceParam wikibase:language \"" + langs + "\". ?aw rdfs:label ?awL . } } "
        + "UNION { SELECT (COUNT(DISTINCT ?n) AS ?nomN) WHERE { ?i wdt:P345 \"" + imdbId + "\" ; wdt:P1411 ?n . } } }";
    List<Map<String, Object>> r1 = rows(q1);
    if (r1 == null) return null;
    List<Map<String, Object>> r2 = rows(q2);
    Map<String, Object> f = r1.isEmpty() ? Map.of() : r1.get(0);

    List<String> awards = new ArrayList<>();
    int nominations = 0;
    if (r2 != null) {
      for (Map<String, Object> row : r2) {
        String a = value(row, "awL");
        if (!a.isEmpty() && !a.matches("Q\\d+") && !awards.contains(a)) awards.add(a);
        String n = value(row, "nomN");
        if (!n.isEmpty()) {
          try { nominations = Math.max(nominations, Integer.parseInt(n)); } catch (NumberFormatException ignored) {}
        }
      }
    }
    int awardCount = awards.size();
    awards.sort((a, b) -> Integer.compare(majorRank(a), majorRank(b)));

    Map<String, String> socials = new LinkedHashMap<>();
    putSocial(socials, "Instagram", value(f, "instagram"), "https://www.instagram.com/%s/");
    putSocial(socials, "X", value(f, "twitter"), "https://x.com/%s");
    putSocial(socials, "Facebook", value(f, "facebook"), "https://www.facebook.com/%s");
    putSocial(socials, "TikTok", value(f, "tiktok"), "https://www.tiktok.com/@%s");
    putSocial(socials, "YouTube", value(f, "youtube"), "https://www.youtube.com/channel/%s");

    Locale loc = Locale.forLanguageTag(l);
    Facts facts = new Facts(capitalized(split(value(f, "occ")), loc), value(f, "birthName"), capitalized(split(value(f, "cit")), loc),
        height(value(f, "height"), value(f, "unit")), split(value(f, "sp")), awards, awardCount, nominations, socials);
    CACHE.put(key, facts);
    return facts;
  }

  /**
   * Wikidata writes occupations in lower case ("sinema oyuncusu"): first letters in upper case, by the language's own
   * rules (Turkish "i" -> "İ").
   */
  private static List<String> capitalized(List<String> items, Locale loc) {
    List<String> out = new ArrayList<>(items.size());
    for (String s : items) {
      int first = s.isEmpty() ? 0 : s.codePointAt(0);
      out.add(s.isEmpty() || !Character.isLowerCase(first) ? s
          : new String(Character.toChars(first)).toUpperCase(loc) + s.substring(Character.charCount(first)));
    }
    return out;
  }

  private static int majorRank(String award) {
    String a = award.toLowerCase(Locale.ROOT);
    for (int i = 0; i < MAJOR_AWARDS.length; i++) if (a.contains(MAJOR_AWARDS[i])) return i;
    return MAJOR_AWARDS.length;
  }

  /** Only plain handles: a value with a slash or space could point the link elsewhere. */
  private static void putSocial(Map<String, String> out, String name, String handle, String url) {
    if (handle.isEmpty() || !handle.matches("[A-Za-z0-9._@-]{1,100}")) return;
    out.put(name, String.format(Locale.ROOT, url, handle.replaceFirst("^@", "")));
  }

  /** "190", unit centimetre (Q174728) or metre (Q11573) -> "1.90 m" with the app language's separator. */
  private static String height(String amount, String unit) {
    if (amount.isEmpty()) return "";
    try {
      double v = Double.parseDouble(amount.replace("+", ""));
      if (unit.endsWith("/Q174728")) v /= 100.0;
      else if (!unit.endsWith("/Q11573")) return "";
      return v > 0.5 && v < 2.8 ? I18n.num(v, 2) + " m" : "";
    } catch (NumberFormatException e) {
      return "";
    }
  }

  /** "a|b|Q123" -> [a, b]: entities without a label in either language are left out. */
  private static List<String> split(String joined) {
    List<String> out = new ArrayList<>();
    if (joined.isEmpty()) return out;
    for (String s : joined.split("\\|")) {
      String t = s.trim();
      if (!t.isEmpty() && !t.matches("Q\\d+") && !out.contains(t)) out.add(t);
    }
    return out;
  }

  private static String value(Map<String, Object> row, String name) {
    Map<String, Object> b = row == null ? null : Json.obj(row.get(name));
    String v = b == null ? null : Json.str(b, "value");
    return v == null ? "" : v.trim();
  }

  /** The query's result rows, or null when Wikidata didn't answer. */
  private static List<Map<String, Object>> rows(String sparql) {
    try {
      HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create("https://query.wikidata.org/sparql?format=json&query="
              + URLEncoder.encode(sparql, StandardCharsets.UTF_8))).timeout(Duration.ofSeconds(12))
          .header("User-Agent", UA).header("Accept", "application/sparql-results+json").GET().build(),
          HttpResponse.BodyHandlers.ofByteArray());
      if (r.statusCode() != 200 || r.body().length > 2 * 1024 * 1024) return null;
      Map<String, Object> results = Json.obj(Json.obj(Json.parse(new String(r.body(), StandardCharsets.UTF_8))).get("results"));
      List<Object> bindings = results == null ? null : Json.arr(results.get("bindings"));
      List<Map<String, Object>> out = new ArrayList<>();
      if (bindings != null) for (Object o : bindings) if (Json.obj(o) != null) out.add(Json.obj(o));
      return out;
    } catch (java.io.IOException | Json.ParseException | RuntimeException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }
}
