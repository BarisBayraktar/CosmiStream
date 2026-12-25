package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-profile Library entries for the Documentaries / Cartoons pages: titles the user saved with
 * "Add to Library" and the ones they played (newest first). Stored as JSON next to the profile's library file.
 */
final class FreeSitesLibrary {
  private FreeSitesLibrary() {}

  /** At most this many played-but-not-saved titles are remembered per profile. */
  private static final int MAX_HISTORY = 200;

  record Entry(String kind, FreeSites.Item item, boolean saved, long playedAt) {}

  static synchronized List<Entry> load(Path file) {
    List<Entry> out = new ArrayList<>();
    if (file == null || !Files.isRegularFile(file)) return out;
    try {
      Object root = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
      if (!(root instanceof List<?> list)) return out;
      for (Object o : list) {
        if (!(o instanceof Map<?, ?> m)) continue;
        String url = str(m.get("url"));
        String title = str(m.get("title"));
        if (url == null || title == null || !url.startsWith("https://")) continue;
        FreeSites.Item it = new FreeSites.Item(url, title, str(m.get("subtitle")), str(m.get("thumb")), str(m.get("duration")),
            str(m.get("synopsis")), str(m.get("seriesUrl")), str(m.get("seriesName")), Boolean.TRUE.equals(m.get("folder")));
        long at = m.get("playedAt") instanceof Number n ? n.longValue() : 0L;
        out.add(new Entry(str(m.get("kind")), it, Boolean.TRUE.equals(m.get("saved")), at));
      }
    } catch (IOException | RuntimeException | Json.ParseException ignored) {
    }
    return out;
  }

  /** Entries of one page kind: saved titles first (in save order), then played ones, newest first. */
  static List<Entry> of(Path file, FreeSitesUi.Kind kind) { return of(file, kind.name()); }

  /** Kinds: "DOCUMENTARIES", "CARTOONS", "THEATER". */
  static List<Entry> of(Path file, String kind) {
    List<Entry> saved = new ArrayList<>(), played = new ArrayList<>();
    for (Entry e : load(file)) {
      if (!kind.equals(e.kind())) continue;
      (e.saved() ? saved : played).add(e);
    }
    played.sort((a, b) -> Long.compare(b.playedAt(), a.playedAt()));
    saved.addAll(played);
    return saved;
  }

  static boolean isSaved(Path file, String url) {
    for (Entry e : load(file)) if (e.saved() && e.item().url().equals(url)) return true;
    return false;
  }

  static void setSaved(Path file, FreeSitesUi.Kind kind, FreeSites.Item item, boolean saved) {
    setSaved(file, kind.name(), item, saved);
  }

  static synchronized void setSaved(Path file, String kind, FreeSites.Item item, boolean saved) {
    Map<String, Entry> map = byUrl(file);
    Entry prev = map.get(item.url());
    long at = prev == null ? 0L : prev.playedAt();
    if (!saved && at == 0L) map.remove(item.url());
    else map.put(item.url(), new Entry(kind, merge(prev, item), saved, at));
    store(file, map);
  }

  static void recordPlay(Path file, FreeSitesUi.Kind kind, FreeSites.Item item) { recordPlay(file, kind.name(), item); }

  static synchronized void recordPlay(Path file, String kind, FreeSites.Item item) {
    Map<String, Entry> map = byUrl(file);
    Entry prev = map.remove(item.url());
    map.put(item.url(), new Entry(kind, merge(prev, item), prev != null && prev.saved(), System.currentTimeMillis()));
    // Trim the oldest unsaved history.
    List<Entry> unsaved = new ArrayList<>();
    for (Entry e : map.values()) if (!e.saved()) unsaved.add(e);
    if (unsaved.size() > MAX_HISTORY) {
      unsaved.sort((a, b) -> Long.compare(a.playedAt(), b.playedAt()));
      for (int i = 0; i < unsaved.size() - MAX_HISTORY; i++) map.remove(unsaved.get(i).item().url());
    }
    store(file, map);
  }

  static synchronized void forget(Path file, String url) {
    Map<String, Entry> map = byUrl(file);
    if (map.remove(url) != null) store(file, map);
  }

  /** Keeps artwork / synopsis from an earlier copy when the new one lacks them (e.g. from a search result). */
  private static FreeSites.Item merge(Entry prev, FreeSites.Item it) {
    if (prev == null) return it;
    FreeSites.Item p = prev.item();
    return new FreeSites.Item(it.url(), it.title(), or(it.subtitle(), p.subtitle()), or(it.thumb(), p.thumb()),
        or(it.duration(), p.duration()), or(it.synopsis(), p.synopsis()), or(it.seriesUrl(), p.seriesUrl()),
        or(it.seriesName(), p.seriesName()), it.folder());
  }

  private static Map<String, Entry> byUrl(Path file) {
    Map<String, Entry> map = new LinkedHashMap<>();
    for (Entry e : load(file)) map.put(e.item().url(), e);
    return map;
  }

  private static void store(Path file, Map<String, Entry> map) {
    List<Object> list = new ArrayList<>();
    for (Entry e : map.values()) {
      FreeSites.Item it = e.item();
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("kind", e.kind());
      m.put("url", it.url());
      m.put("title", it.title());
      putIf(m, "subtitle", it.subtitle());
      putIf(m, "thumb", it.thumb());
      putIf(m, "duration", it.duration());
      putIf(m, "synopsis", it.synopsis());
      putIf(m, "seriesUrl", it.seriesUrl());
      putIf(m, "seriesName", it.seriesName());
      if (it.folder()) m.put("folder", true);
      if (e.saved()) m.put("saved", true);
      if (e.playedAt() > 0) m.put("playedAt", e.playedAt());
      list.add(m);
    }
    try {
      Files.createDirectories(file.getParent());
      SecureFiles.writeString(file, Json.write(list));
    } catch (IOException ignored) {
    }
  }

  private static void putIf(Map<String, Object> m, String k, String v) { if (v != null && !v.isBlank()) m.put(k, v); }
  private static String or(String a, String b) { return a != null && !a.isBlank() ? a : b; }
  private static String str(Object o) { return o instanceof String s ? s : null; }
}
