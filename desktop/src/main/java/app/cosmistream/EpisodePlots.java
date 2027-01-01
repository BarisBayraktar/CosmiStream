package app.cosmistream;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Episode plots by episode number, where Cinemeta has none or only English: in the metadata language from the series'
 * tabii page or TMDB (with a key), else TVmaze's English ones; as the Android app's EpisodePlots.kt.
 */
final class EpisodePlots {
  /** {@code local} replace Cinemeta's; {@code english} are for the episodes it has nothing for. */
  record Season(Map<Integer, String> local, Map<Integer, String> english) {
    String of(int episode, String cinemeta) {
      String l = local.get(episode);
      if (l != null) return l;
      return cinemeta != null && !cinemeta.isBlank() ? cinemeta : english.getOrDefault(episode, "");
    }
  }

  private static final Map<String, Season> SEASONS = new ConcurrentHashMap<>();
  private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();

  private EpisodePlots() {}

  /** The plot to paint now; looks the season up the first time, and {@code onFound} runs (off the EDT) when it is there. */
  static String of(String imdbId, int season, int episode, String cinemeta, String lang, String tmdbKey, Runnable onFound) {
    String own = cinemeta == null ? "" : cinemeta;
    String l = MultiLangTitles.normalizeLang(lang);
    boolean english = l.isEmpty() || l.equals("en");
    if (imdbId == null || !imdbId.matches("tt\\d+") || (english && !own.isBlank())) return own;
    String key = imdbId + "|" + season + "|" + lang;
    Season known = SEASONS.get(key);
    if (known != null) return known.of(episode, own);
    if (ASKED.add(key)) Trakt.META_IO.execute(() -> {
      Season found = load(imdbId, season, lang, tmdbKey);
      SEASONS.put(key, found);
      if (!found.local().isEmpty() || !found.english().isEmpty()) onFound.run();
    });
    return own;
  }

  static Season load(String imdbId, int season, String lang, String tmdbKey) {
    String l = MultiLangTitles.normalizeLang(lang);
    Map<Integer, String> local = new TreeMap<>();
    if (!l.isEmpty() && !l.equals("en")) {
      local.putAll(HomeTitles.episodePlots(imdbId, season, l));
      if (local.isEmpty()) local.putAll(TmdbClient.episodePlots(tmdbKey, imdbId, season, lang));
      local.values().removeIf(WikiSummaries::looksEnglish);
    }
    return new Season(local, local.isEmpty() ? HomeTitles.englishEpisodePlots(imdbId, season) : Map.of());
  }
}
