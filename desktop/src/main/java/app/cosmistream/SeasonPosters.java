package app.cosmistream;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.SwingUtilities;

/**
 * Real season posters for the Seasons row of a series' details page (instead of the first episode's 16:9 still
 * cropped to a poster): TMDB's season posters when a TMDB key is set, else TVmaze's (free, no key; looked up by IMDb
 * id). Fetched once per series in the background and kept for the session; images go through {@link Artwork}.
 */
final class SeasonPosters {
  private SeasonPosters() {}

  private static final Map<String, Map<Integer, String>> CACHE = new ConcurrentHashMap<>();
  private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();
  private static final HttpClient HTTP = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(10))
      .followRedirects(HttpClient.Redirect.NORMAL) // /lookup/shows answers with a redirect to the show
      .build();

  /** The season's poster if it has been fetched, else null. */
  static String cached(String imdbId, int season) {
    Map<Integer, String> m = imdbId == null ? null : CACHE.get(imdbId);
    return m == null ? null : m.get(season);
  }

  /** Fetches the series' season posters once (background); {@code onLoaded} runs on the EDT when there are any. */
  static void ensure(String imdbId, String tmdbKey, String lang, Runnable onLoaded) {
    if (imdbId == null || !imdbId.startsWith("tt") || CACHE.containsKey(imdbId) || !LOADING.add(imdbId)) return;
    Thread t = new Thread(() -> {
      Map<Integer, String> posters = new HashMap<>();
      try {
        if (TmdbClient.usable(tmdbKey)) posters.putAll(TmdbClient.seasonPosters(tmdbKey, lang, imdbId));
      } catch (IOException | RuntimeException ignored) {}
      if (posters.isEmpty()) {
        try {
          posters.putAll(tvmaze(imdbId));
        } catch (IOException | RuntimeException ignored) {}
      }
      CACHE.put(imdbId, posters);
      LOADING.remove(imdbId);
      if (!posters.isEmpty() && onLoaded != null) SwingUtilities.invokeLater(onLoaded);
    }, "season-posters");
    t.setDaemon(true);
    t.start();
  }

  /** TVmaze: /lookup/shows?imdb=… → the show, then /shows/{id}/seasons → number + image. */
  private static Map<Integer, String> tvmaze(String imdbId) throws IOException {
    Map<Integer, String> out = new HashMap<>();
    Map<String, Object> show = Json.obj(get("https://api.tvmaze.com/lookup/shows?imdb=" + imdbId));
    Long id = show == null ? null : Json.num(show, "id");
    if (id == null) return out;
    List<Object> seasons = Json.arr(get("https://api.tvmaze.com/shows/" + id + "/seasons"));
    if (seasons == null) return out;
    for (Object o : seasons) {
      Map<String, Object> s = Json.obj(o);
      Long n = Json.num(s, "number");
      Map<String, Object> img = Json.obj(s.get("image"));
      // "original" is the full-size upload: sharp at any zoom (Artwork scales and caches it).
      String url = img == null ? null : Json.str(img, "original");
      if (url == null && img != null) url = Json.str(img, "medium");
      if (n != null && url != null && url.startsWith("https://")) out.put(n.intValue(), url);
    }
    return out;
  }

  private static Object get(String url) throws IOException {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(15))
        .header("Accept", "application/json")
        .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION)
        .GET().build();
    try {
      HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() / 100 != 2) return null;
      return Json.parse(resp.body(), StremioAddons.MAX_BYTES);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted");
    } catch (Json.ParseException e) {
      throw new IOException("invalid JSON: " + e.getMessage());
    }
  }
}
