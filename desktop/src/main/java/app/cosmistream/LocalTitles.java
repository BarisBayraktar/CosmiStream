package app.cosmistream;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Titles as shown on screen, in the metadata language ("Arka Sokaklar" for Cinemeta's "Back Streets"), by IMDb id; as
 * the Android app's LocalTitles.kt. Only for display: stream searches, trackers, downloads and saved records keep the
 * English title. The titles painted within a moment go to Wikidata in one request; found ones are kept on disk,
 * "nothing found" only until the app restarts.
 */
final class LocalTitles {
  private static final int BATCH = 80;
  private static final int MAX_STORED = 6000;
  /** After a failed request, how long painting doesn't ask again. */
  private static final long RETRY_MS = 60_000;

  /** "id|lang" -> Wikidata's title; "" when it has none. */
  private static final Map<String, String> TITLES = new ConcurrentHashMap<>();
  /** "id|lang" -> TMDB's title, for those. */
  private static final Map<String, String> FALLBACK = new ConcurrentHashMap<>();
  /** The English title of films Cinemeta names by their original one, by {@link MultiLangTitles#englishKey}. */
  static final Map<String, String> ENGLISH = new ConcurrentHashMap<>();
  private static final Set<String> WAITING = new LinkedHashSet<>(); // guarded by itself
  private static final Set<String> LOADED = new HashSet<>(); // worker thread only
  private static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor(r -> {
    Thread t = new Thread(r, "cosmistream-titles");
    t.setDaemon(true);
    return t;
  });
  private static volatile long retryAt;

  private static volatile Path dir;
  private static volatile Supplier<String> lang = () -> "";
  private static volatile Runnable onFound = () -> {};

  private LocalTitles() {}

  /** {@code language} gives the ISO 639-1 code titles are shown in; {@code found} runs on the worker thread. */
  static void init(Path cacheDir, Supplier<String> language, Runnable found) {
    dir = cacheDir;
    lang = language;
    onFound = found;
  }

  static String of(MediaCatalog.MediaCard item) { return of(item.id(), item.title()); }

  /** The title to show: the localized one when it is known, else {@code title} (and it is looked up). */
  static String of(String id, String title) {
    String l = lang.get();
    if (!applies(id, l)) return title;
    String key = id + "|" + l;
    String known = TITLES.get(key);
    if (known == null) request(key);
    if (known == null || known.isEmpty()) known = FALLBACK.get(key);
    if (known == null && title != null && !ENGLISH.isEmpty()) known = ENGLISH.get(MultiLangTitles.englishKey(id, title));
    return known == null ? title : known;
  }

  /** {@code text} ("Back Streets S01E02") with the title it begins with shown as {@link #of(String, String)}. */
  static String in(String text, String id, String title) {
    if (text == null || title == null || title.isBlank() || !text.startsWith(title)) return text;
    return of(id, title) + text.substring(title.length());
  }

  /** The title's logo, or null without one. Logos spell the English title: none when the shown title is another. */
  static String logo(String id, String title) {
    String url = id == null ? null : MediaCatalog.LOGOS.get(id);
    return url == null || title == null || of(id, title).equalsIgnoreCase(title) ? url : null;
  }

  /** A title from TMDB, used when Wikidata has none. */
  static void offer(String id, String language, String title) {
    if (title == null || title.isBlank() || !applies(id, language)) return;
    if (!title.equals(FALLBACK.put(id + "|" + language, title))) onFound.run();
  }

  /** A title from TVmaze, used when neither has one and kept on disk as Wikidata's are. */
  static void keep(String id, String language, String title) {
    if (title == null || title.isBlank() || !applies(id, language) || dir == null) return;
    WORKER.execute(() -> {
      if (LOADED.add(language)) load(language); // before saving: the file is written whole
      if (title.equals(TITLES.put(id + "|" + language, title))) return;
      save(language);
      onFound.run();
    });
  }

  static boolean applies(String id, String language) {
    if (id == null || language == null || language.isEmpty() || language.equals("en")) return false;
    if (id.length() < 3 || !id.startsWith("tt")) return false;
    for (int i = 2; i < id.length(); i++) if (id.charAt(i) < '0' || id.charAt(i) > '9') return false;
    return true;
  }

  private static void request(String key) {
    if (dir == null || System.currentTimeMillis() < retryAt) return;
    synchronized (WAITING) {
      boolean first = WAITING.isEmpty();
      if (!WAITING.add(key) || !first) return;
    }
    WORKER.schedule(LocalTitles::drain, 120, TimeUnit.MILLISECONDS);
  }

  private static void drain() {
    List<String> asked;
    synchronized (WAITING) {
      asked = new ArrayList<>(WAITING);
      WAITING.clear();
    }
    try {
      Map<String, List<String>> byLang = new LinkedHashMap<>();
      for (String k : asked) byLang.computeIfAbsent(k.substring(k.indexOf('|') + 1), x -> new ArrayList<>()).add(k);
      for (Map.Entry<String, List<String>> e : byLang.entrySet()) {
        String l = e.getKey();
        if (LOADED.add(l)) {
          load(l);
          onFound.run();
        }
        List<String> open = e.getValue().stream().filter(k -> !TITLES.containsKey(k)).toList();
        boolean changed = false;
        for (int i = 0; i < open.size(); i += BATCH) {
          List<String> chunk = open.subList(i, Math.min(open.size(), i + BATCH));
          List<String> ids = chunk.stream().map(k -> k.substring(0, k.indexOf('|'))).toList();
          int englishBefore = ENGLISH.size();
          Map<String, String> found = MultiLangTitles.labels(ids, l, ENGLISH);
          if (found == null) { // unreachable: asked again later, when the titles are painted
            retryAt = System.currentTimeMillis() + RETRY_MS;
            break;
          }
          for (String id : ids) TITLES.put(id + "|" + l, found.getOrDefault(id, ""));
          changed |= !found.isEmpty();
          if (!found.isEmpty() || ENGLISH.size() > englishBefore) onFound.run();
        }
        if (changed) save(l);
      }
    } catch (RuntimeException ex) {
      System.err.println("Localized titles: " + ex);
    }
  }

  private static Path file(String l) { return dir.resolve("titles-" + l + ".json"); }

  private static void load(String l) {
    try {
      if (!Files.isRegularFile(file(l))) return;
      Map<String, Object> m = Json.obj(Json.parse(Files.readString(file(l), StandardCharsets.UTF_8)));
      if (m != null) m.forEach((id, t) -> { if (t instanceof String s && !s.isBlank()) TITLES.putIfAbsent(id + "|" + l, s); });
    } catch (Exception ex) {
      System.err.println("Couldn't read the saved titles: " + ex.getMessage());
    }
  }

  private static void save(String l) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map.Entry<String, String> e : TITLES.entrySet()) {
      if (out.size() >= MAX_STORED) break;
      if (!e.getValue().isEmpty() && e.getKey().endsWith("|" + l)) out.put(e.getKey().substring(0, e.getKey().indexOf('|')), e.getValue());
    }
    try {
      Files.createDirectories(dir);
      Path tmp = dir.resolve("titles-" + l + ".json.tmp");
      Files.writeString(tmp, Json.write(out), StandardCharsets.UTF_8);
      Files.move(tmp, file(l), StandardCopyOption.REPLACE_EXISTING);
    } catch (Exception ex) {
      System.err.println("Couldn't save the titles: " + ex.getMessage());
    }
  }
}
