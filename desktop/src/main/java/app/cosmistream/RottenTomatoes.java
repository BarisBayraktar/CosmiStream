package app.cosmistream;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches Rotten Tomatoes scores (Tomatometer / Critics and Popcornmeter / Audience) for a title.
 * Uses the user's MDBList API key when configured (exact IMDb-id lookup) and falls back to public
 * Rotten Tomatoes page metadata when no key is set. All calls block; run off the EDT.
 */
final class RottenTomatoes {

  /** Rotten Tomatoes ratings for a title. {@code critics} and {@code audience} are 0..100, or -1 when unknown. */
  record Score(int critics, boolean certified, int audience, String url) {
    boolean hasAny() { return critics >= 0 || audience >= 0; }
  }

  private static final Score EMPTY = new Score(-1, false, -1, null);
  private static final Map<String, Score> CACHE = new ConcurrentHashMap<>();
  /** When a lookup found nothing: misses (often a timeout or offline) are retried after {@link #RETRY_MS}. */
  private static final Map<String, Long> MISSED_AT = new ConcurrentHashMap<>();
  private static final long RETRY_MS = 10 * 60_000L;

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .followRedirects(HttpClient.Redirect.NORMAL)
      .connectTimeout(Duration.ofSeconds(8))
      .build();

  private static final Pattern SCORECARD_JSON = Pattern.compile(
      "<script[^>]*id=[\"']media-scorecard-json[\"'][^>]*>(.*?)</script>",
      Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
  private static final Pattern SEARCH_ROW = Pattern.compile(
      "<search-page-media-row\\b([^>]*)>(.*?)</search-page-media-row>",
      Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern ATTR_YEAR = Pattern.compile("releaseyear=[\"'](\\d{4})[\"']", Pattern.CASE_INSENSITIVE);
  private static final Pattern ATTR_TOMATO = Pattern.compile("tomatometerscore=[\"'](\\d{1,3})[\"']", Pattern.CASE_INSENSITIVE);
  private static final Pattern ATTR_HREF = Pattern.compile("href=[\"'](https://www\\.rottentomatoes\\.com/(?:m|tv)/[^\"'\\s>]+)[\"']", Pattern.CASE_INSENSITIVE);
  private static final Pattern SLOT_TITLE = Pattern.compile("slot=[\"']title[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern TITLE_TAG = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  private RottenTomatoes() {}

  static Score cached(String imdbId) {
    if (imdbId == null) return null;
    Score s = CACHE.get(imdbId);
    return (s == null || !s.hasAny()) ? null : s;
  }

  /** Looks up Rotten Tomatoes scores (cached per IMDb id). Returns null when unavailable. */
  static Score lookup(String imdbId, String title, int year, boolean show, String mdblistKey) {
    if (imdbId == null || imdbId.isBlank()) return null;
    Score hit = CACHE.get(imdbId);
    if (hit != null && hit.hasAny()) return hit;
    Long missed = MISSED_AT.get(imdbId);
    if (hit != null && missed != null && System.currentTimeMillis() - missed < RETRY_MS) return null;

    Score found = null;
    if (mdblistKey != null && !mdblistKey.isBlank() && imdbId.matches("tt\\d+")) {
      found = fromMdblist(imdbId, show, mdblistKey.trim());
    }
    if (found == null || !found.hasAny()) {
      found = fromPublicRt(title, year, show);
    }
    CACHE.put(imdbId, found != null && found.hasAny() ? found : EMPTY);
    if (found == null || !found.hasAny()) MISSED_AT.put(imdbId, System.currentTimeMillis());
    else MISSED_AT.remove(imdbId);
    return found != null && found.hasAny() ? found : null;
  }

  private static Score fromMdblist(String imdbId, boolean show, String apiKey) {
    try {
      String type = show ? "show" : "movie";
      String url = Trackers.MDBLIST_API + "/imdb/" + type + "/" + enc(imdbId) + "?apikey=" + enc(apiKey);
      String body = get(url, "application/json");
      if (body == null) return null;
      Map<String, Object> root = Json.obj(Json.parse(body, 2 * 1024 * 1024));
      List<Object> ratings = root == null ? null : Json.arr(root.get("ratings"));
      if (ratings == null) return null;
      int critics = -1;
      int audience = -1;
      String rtUrl = null;
      for (Object o : ratings) {
        Map<String, Object> r = Json.obj(o);
        if (r == null) continue;
        String src = Json.str(r, "source");
        if (src == null) continue;
        int val = parseScore(r.get("value"));
        if (val < 0) val = parseScore(r.get("score"));
        if ("tomatoes".equalsIgnoreCase(src)) {
          if (val >= 0) critics = val;
          String u = Json.str(r, "url");
          if (u != null && !u.isBlank()) rtUrl = normalizeRtUrl(u);
        } else if ("tomatoesaudience".equalsIgnoreCase(src) || "popcorn".equalsIgnoreCase(src)) {
          if (val >= 0) audience = val;
          if (rtUrl == null) {
            String u = Json.str(r, "url");
            if (u != null && !u.isBlank()) rtUrl = normalizeRtUrl(u);
          }
        }
      }
      if (critics >= 0 || audience >= 0) {
        return new Score(critics, critics >= 75, audience, rtUrl);
      }
    } catch (Exception ignored) {
    }
    return null;
  }

  private static Score fromPublicRt(String title, int year, boolean show) {
    if (title == null || title.isBlank()) return null;
    String slug = slugify(title);
    String prefix = show ? "https://www.rottentomatoes.com/tv/" : "https://www.rottentomatoes.com/m/";

    // 1) Try direct slug (+ year variant if needed), verifying year & title match.
    if (!slug.isEmpty()) {
      Score s = fetchAndVerifyPage(prefix + slug, title, year, show);
      if (s != null && s.hasAny()) return s;
      if (year > 1900) {
        s = fetchAndVerifyPage(prefix + slug + "_" + year, title, year, show);
        if (s != null && s.hasAny()) return s;
      }
    }

    // 2) Fallback: Rotten Tomatoes search page -> pick best matching row -> fetch its scorecard.
    try {
      String html = get("https://www.rottentomatoes.com/search?search=" + enc(title.trim()), "text/html");
      if (html == null) return null;
      String bestUrl = null;
      int bestTomato = -1;
      int bestRank = -1;
      String wantKind = show ? "/tv/" : "/m/";
      String normWanted = normCompare(title);

      Matcher rm = SEARCH_ROW.matcher(html);
      while (rm.find()) {
        String attrs = rm.group(1);
        String inner = rm.group(2);
        Matcher hm = ATTR_HREF.matcher(inner);
        if (!hm.find()) continue;
        String href = hm.group(1);
        if (!href.contains(wantKind)) continue;

        String rowTitle = "";
        Matcher tm = SLOT_TITLE.matcher(inner);
        if (tm.find()) rowTitle = stripTags(tm.group(1));
        int rowYear = 0;
        Matcher ym = ATTR_YEAR.matcher(attrs);
        if (ym.find()) {
          try { rowYear = Integer.parseInt(ym.group(1)); } catch (NumberFormatException ignored) {}
        }
        int rowTomato = -1;
        Matcher scm = ATTR_TOMATO.matcher(attrs);
        if (scm.find()) {
          try { rowTomato = Integer.parseInt(scm.group(1)); } catch (NumberFormatException ignored) {}
        }

        int rank = matchRank(normWanted, normCompare(rowTitle), year, rowYear);
        if (rank > bestRank) {
          bestRank = rank;
          bestUrl = href;
          bestTomato = rowTomato;
        }
      }
      if (bestUrl != null && bestRank >= 50) {
        Score pageScore = fetchScorecard(bestUrl);
        if (pageScore != null && pageScore.hasAny()) return pageScore;
        if (bestTomato >= 0) return new Score(bestTomato, false, -1, bestUrl);
      }
    } catch (Exception ignored) {
    }
    return null;
  }

  private static Score fetchAndVerifyPage(String url, String title, int year, boolean show) {
    String html = get(url, "text/html");
    if (html == null) return null;
    // Check title matches closely and (when both years are known) release year is within 1 year.
    Matcher tt = TITLE_TAG.matcher(html);
    if (tt.find()) {
      String pageTitle = stripTags(tt.group(1)).replaceAll("(?i)\\s*\\|\\s*Rotten Tomatoes.*$", "").trim();
      String normPage = normCompare(pageTitle);
      String normWant = normCompare(title);
      if (!normPage.isEmpty() && !normWant.isEmpty()
          && !normPage.contains(normWant) && !normWant.contains(normPage)) {
        return null;
      }
    }
    Score sc = parseScorecardHtml(html, url);
    if (sc == null || !sc.hasAny()) return null;
    if (year > 1900 && !show) {
      // Check scorecard metadata or page release year if embedded.
      Matcher m = Pattern.compile("\"releaseYear\"\\s*:\\s*\"?(\\d{4})\"?").matcher(html);
      if (m.find()) {
        int foundYr = Integer.parseInt(m.group(1));
        if (Math.abs(foundYr - year) > 1) return null;
      }
    }
    return sc;
  }

  private static Score fetchScorecard(String url) {
    String html = get(url, "text/html");
    return html == null ? null : parseScorecardHtml(html, url);
  }

  private static Score parseScorecardHtml(String html, String url) {
    Matcher m = SCORECARD_JSON.matcher(html);
    if (!m.find()) return null;
    try {
      Map<String, Object> root = Json.obj(Json.parse(m.group(1).trim(), 512 * 1024));
      if (root == null) return null;
      Map<String, Object> crit = Json.obj(root.get("criticsScore"));
      Map<String, Object> aud = Json.obj(root.get("audienceScore"));
      int cScore = crit == null ? -1 : parseScore(crit.get("scorePercent"));
      if (cScore < 0 && crit != null) cScore = parseScore(crit.get("score"));
      boolean cert = crit != null && Boolean.TRUE.equals(crit.get("certified"));
      int aScore = aud == null ? -1 : parseScore(aud.get("scorePercent"));
      if (aScore < 0 && aud != null) aScore = parseScore(aud.get("score"));
      if (cScore >= 0 || aScore >= 0) return new Score(cScore, cert, aScore, url);
    } catch (Exception ignored) {
    }
    return null;
  }

  private static int matchRank(String normWanted, String normFound, int wantYear, int foundYear) {
    if (normFound.isEmpty()) return -1;
    int score = 0;
    if (normFound.equals(normWanted)) score += 60;
    else if (normFound.contains(normWanted) || normWanted.contains(normFound)) score += 35;
    else return -1;
    if (wantYear > 1900 && foundYear > 1900) {
      int diff = Math.abs(wantYear - foundYear);
      if (diff == 0) score += 40;
      else if (diff == 1) score += 25;
      else return -1;
    } else {
      score += 15;
    }
    return score;
  }

  private static int parseScore(Object raw) {
    if (raw == null) return -1;
    if (raw instanceof Number n) {
      int v = (int) Math.round(n.doubleValue());
      return (v >= 0 && v <= 100) ? v : -1;
    }
    String s = String.valueOf(raw).trim().replace("%", "");
    if (s.isEmpty()) return -1;
    try {
      int v = (int) Math.round(Double.parseDouble(s));
      return (v >= 0 && v <= 100) ? v : -1;
    } catch (NumberFormatException ex) {
      return -1;
    }
  }

  private static String normalizeRtUrl(String u) {
    String s = u.trim();
    if (s.startsWith("https://")) return s;
    if (s.startsWith("/")) return "https://www.rottentomatoes.com" + s;
    return null;
  }

  private static String slugify(String title) {
    String norm = Normalizer.normalize(title, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    return norm.toLowerCase(Locale.ROOT)
        .replace("&", "and")
        .replaceAll("['’]", "")
        .replaceAll("[^a-z0-9]+", "_")
        .replaceAll("^_+|_+$", "");
  }

  private static String normCompare(String s) {
    if (s == null) return "";
    String norm = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    return norm.toLowerCase(Locale.ROOT)
        .replace("&", "and")
        .replaceAll("[^a-z0-9]+", " ")
        .trim();
  }

  private static String stripTags(String s) {
    return s == null ? "" : s.replaceAll("<[^>]+>", " ").replaceAll("&amp;", "&")
        .replaceAll("&#39;|&apos;", "'").replaceAll("&quot;", "\"").replaceAll("\\s+", " ").trim();
  }

  private static String get(String url, String accept) {
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(url))
          .timeout(Duration.ofSeconds(10))
          .header("Accept", accept)
          .header("Accept-Language", "en-US,en;q=0.9")
          .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
          .GET().build();
      HttpResponse<byte[]> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
      if (resp.statusCode() / 100 != 2) return null;
      byte[] body = resp.body();
      if (body == null || body.length == 0 || body.length > 2 * 1024 * 1024) return null;
      return new String(body, StandardCharsets.UTF_8);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return null;
    } catch (Exception ex) {
      return null;
    }
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }
}
