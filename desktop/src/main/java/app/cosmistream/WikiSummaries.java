package app.cosmistream;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The opening of a title's or person's Wikipedia article in a language, found by IMDb id through Wikidata
 * ({@code wdt:P345} "tt…" / "nm…"): a plot in the app language where Cinemeta only has English and there is no TMDB
 * key (or TMDB has nothing in that language). Keyless; cached in memory; blocking, never on the EDT. The same lookup
 * as the Android app's WikiSummaries.kt.
 */
final class WikiSummaries {
  private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
  private static final String UA = "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION
      + " (https://codefloe.com/BarisBayraktar/CosmiStream)";
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
      .followRedirects(HttpClient.Redirect.NORMAL).build();

  private WikiSummaries() {}

  /** The article's summary in {@code lang} (ISO 639-1, or a tag like "tr-TR"), or null. */
  static String summary(String imdbId, String lang) {
    String l = MultiLangTitles.normalizeLang(lang);
    if (imdbId == null || !imdbId.matches("(tt|nm)\\d+") || l.isEmpty() || l.equals("en")) return null;
    return lookup(imdbId + "|" + l, l, "?item wdt:P345 \"" + imdbId + "\" . ");
  }

  /** The summary of Wikidata item {@code qid}'s article in {@code lang} (English too), or null. */
  static String summaryOfItem(String qid, String lang) {
    String l = MultiLangTitles.normalizeLang(lang);
    if (qid == null || !qid.matches("Q\\d+")) return null;
    if (l.isEmpty()) l = "en";
    return lookup(qid + "|" + l, l, "BIND(wd:" + qid + " AS ?item) ");
  }

  private static String lookup(String key, String l, String itemPattern) {
    String hit = CACHE.get(key);
    if (hit != null) return hit.isEmpty() ? null : hit;
    String sparql = "SELECT ?article WHERE { " + itemPattern + "?article schema:about ?item ; "
        + "schema:isPartOf <https://" + l + ".wikipedia.org/> . } LIMIT 1";
    String body = get("https://query.wikidata.org/sparql?format=json&query="
        + URLEncoder.encode(sparql, StandardCharsets.UTF_8), "application/sparql-results+json");
    if (body == null) return null; // offline: try again next time
    String article = null;
    try {
      Map<String, Object> results = Json.obj(Json.obj(Json.parse(body)).get("results"));
      List<Object> bindings = results == null ? null : Json.arr(results.get("bindings"));
      Map<String, Object> first = bindings == null || bindings.isEmpty() ? null : Json.obj(bindings.get(0));
      Map<String, Object> a = first == null ? null : Json.obj(first.get("article"));
      article = a == null ? null : Json.str(a, "value");
    } catch (Json.ParseException | RuntimeException ignored) {
      // no article
    }
    String prefix = "https://" + l + ".wikipedia.org/wiki/";
    if (article == null || !article.startsWith(prefix)) {
      CACHE.put(key, "");
      return null;
    }
    String title = article.substring(prefix.length()); // already percent-encoded
    String sum = get("https://" + l + ".wikipedia.org/api/rest_v1/page/summary/" + title, "application/json");
    if (sum == null) return null;
    String extract = "";
    try {
      Map<String, Object> o = Json.obj(Json.parse(sum));
      // A disambiguation page isn't about the title; a short real article ("…, Amerikalı oyuncudur.") still is.
      String e = "disambiguation".equals(Json.str(o, "type")) ? null : Json.str(o, "extract");
      extract = e == null ? "" : e.trim();
    } catch (Json.ParseException | RuntimeException ignored) {
      // no summary
    }
    String text = extract.length() >= 30 ? extract : "";
    CACHE.put(key, text);
    return text.isEmpty() ? null : text;
  }

  private static final java.util.Set<String> ENGLISH_WORDS = java.util.Set.of("the", "and", "of", "in", "is", "was",
      "his", "her", "he", "she", "for", "with", "as", "on", "by", "has", "an", "to", "who", "from", "at", "which");

  /**
   * True when {@code text} reads as English: TMDB's "translation" of a biography or plot in another language is
   * often the English text pasted in, which must not count as translated.
   */
  static boolean looksEnglish(String text) {
    if (text == null || text.isBlank()) return false;
    String[] words = text.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}']+");
    int n = 0, hits = 0;
    for (String w : words) {
      if (w.isEmpty()) continue;
      n++;
      if (ENGLISH_WORDS.contains(w)) hits++;
    }
    return n >= 12 && hits * 100 >= n * 12; // English prose: about a fifth of the words are these
  }

  private static String get(String url, String accept) {
    try {
      HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
          .header("User-Agent", UA).header("Accept", accept).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
      if (r.statusCode() != 200 || r.body().length > 1024 * 1024) return null;
      return new String(r.body(), StandardCharsets.UTF_8);
    } catch (java.io.IOException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }
}
