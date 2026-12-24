package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local YouTube data (no Google account): subscriptions, watch history with resume positions and Watch later, in
 * {@code youtube.json} in the config dir. Methods are synchronized; writes happen on the caller's thread (small file).
 */
final class YouTubeStore {
  static final int HISTORY_MAX = 300;

  record Sub(String channelId, String name) {}

  record HistoryEntry(YouTube.VideoItem video, double position, double duration, long at) {
    double progress() { return duration > 0 ? Math.max(0, Math.min(1, position / duration)) : 0; }
  }

  private final Path file;
  private final List<Sub> subs = new ArrayList<>();
  private final List<HistoryEntry> history = new ArrayList<>();
  private final List<YouTube.VideoItem> later = new ArrayList<>();

  YouTubeStore(Path configDir) {
    this.file = configDir.resolve("youtube.json");
    load();
  }

  synchronized List<Sub> subscriptions() { return new ArrayList<>(subs); }

  synchronized boolean isSubscribed(String channelId) {
    for (Sub s : subs) if (s.channelId().equals(channelId)) return true;
    return false;
  }

  synchronized void subscribe(String channelId, String name, boolean on) {
    if (channelId == null || !YouTube.CHANNEL_ID.matcher(channelId).matches()) return;
    subs.removeIf(s -> s.channelId().equals(channelId));
    if (on) subs.add(new Sub(channelId, name == null || name.isBlank() ? channelId : name));
    save();
  }

  /** Adds subscriptions not yet present; returns how many were new. */
  synchronized int addAll(List<Sub> imported) {
    int n = 0;
    for (Sub s : imported) {
      if (!YouTube.CHANNEL_ID.matcher(s.channelId()).matches() || isSubscribed(s.channelId())) continue;
      subs.add(s);
      n++;
    }
    if (n > 0) save();
    return n;
  }

  synchronized List<HistoryEntry> history() { return new ArrayList<>(history); }

  synchronized HistoryEntry historyOf(String videoId) {
    for (HistoryEntry h : history) if (h.video().id().equals(videoId)) return h;
    return null;
  }

  synchronized void watched(YouTube.VideoItem v, double position, double duration) {
    if (v == null) return;
    HistoryEntry old = historyOf(v.id());
    history.removeIf(h -> h.video().id().equals(v.id()));
    double dur = duration > 0 ? duration : old != null ? old.duration() : 0;
    history.add(0, new HistoryEntry(v, position, dur, System.currentTimeMillis()));
    while (history.size() > HISTORY_MAX) history.remove(history.size() - 1);
    save();
  }

  synchronized void clearHistory() {
    history.clear();
    save();
  }

  synchronized List<YouTube.VideoItem> watchLater() { return new ArrayList<>(later); }

  synchronized boolean inWatchLater(String id) {
    for (YouTube.VideoItem v : later) if (v.id().equals(id)) return true;
    return false;
  }

  synchronized void setWatchLater(YouTube.VideoItem v, boolean on) {
    later.removeIf(x -> x.id().equals(v.id()));
    if (on) later.add(0, v);
    save();
  }

  // ---- import -----------------------------------------------------------------------------------------------

  private static final Pattern CHANNEL_IN_URL = Pattern.compile("/channel/(UC[A-Za-z0-9_-]{22})");
  private static final Pattern OPML_OUTLINE = Pattern.compile("(?is)<outline\\b[^>]*>");
  private static final Pattern OPML_CHANNEL = Pattern.compile("(?:channel_id=|/channel/)(UC[A-Za-z0-9_-]{22})");
  private static final Pattern OPML_TITLE = Pattern.compile("(?i)\\b(title|text)\\s*=\\s*\"([^\"]*)\"");

  private static String xmlUnescape(String s) {
    return s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&#39;", "'").replace("&amp;", "&");
  }

  /**
   * Reads subscriptions from a NewPipe or LibreTube JSON export (any object with a channel URL / channelId and a
   * name), a Google Takeout {@code subscriptions.csv} (Channel Id, Channel Url, Channel Title) or an OPML file.
   */
  static List<Sub> parseImport(String text) throws IOException {
    String t = text.strip();
    if (t.startsWith("﻿")) t = t.substring(1);
    List<Sub> out = new ArrayList<>();
    if (t.startsWith("{") || t.startsWith("[")) {
      Object root;
      try {
        root = Json.parse(t, 32 * 1024 * 1024);
      } catch (Json.ParseException ex) {
        throw new IOException("Not a valid JSON export: " + ex.getMessage());
      }
      walk(root, out, 0);
    } else if (t.startsWith("<")) {
      // OPML (YouTube / NewPipe / FreeTube "subscription_manager"): <outline text="Name" xmlUrl="...?channel_id=UC...">
      Matcher outline = OPML_OUTLINE.matcher(t);
      while (outline.find()) {
        String tag = outline.group();
        Matcher id = OPML_CHANNEL.matcher(tag);
        if (!id.find()) continue;
        Matcher name = OPML_TITLE.matcher(tag);
        String title = name.find() ? xmlUnescape(name.group(2)) : id.group(1);
        out.add(new Sub(id.group(1), title));
      }
    } else {
      for (String line : t.split("\\R")) {
        String[] cols = line.split(",", 3);
        if (cols.length < 2) continue;
        String id = cols[0].trim();
        if (!YouTube.CHANNEL_ID.matcher(id).matches()) {
          Matcher m = CHANNEL_IN_URL.matcher(cols[1]);
          if (!m.find()) continue;
          id = m.group(1);
        }
        String name = cols.length >= 3 ? cols[2].trim().replaceAll("^\"|\"$", "").replace("\"\"", "\"") : id;
        out.add(new Sub(id, name));
      }
    }
    Map<String, Sub> dedup = new LinkedHashMap<>();
    for (Sub s : out) dedup.putIfAbsent(s.channelId(), s);
    if (dedup.isEmpty()) throw new IOException("No YouTube channels found in that file");
    return new ArrayList<>(dedup.values());
  }

  private static void walk(Object node, List<Sub> out, int depth) {
    if (depth > 8) return;
    Map<String, Object> m = Json.obj(node);
    if (m != null) {
      String id = Json.str(m, "channelId");
      if (id == null) {
        String url = Json.str(m, "url");
        if (url != null) {
          Matcher mm = CHANNEL_IN_URL.matcher(url);
          Long service = Json.num(m, "service_id");
          if (mm.find() && (service == null || service == 0)) id = mm.group(1);
        }
      }
      if (id != null && YouTube.CHANNEL_ID.matcher(id).matches()) {
        String name = YouTube.firstNonBlank(Json.str(m, "name"), Json.str(m, "channelName"), Json.str(m, "author"), id);
        out.add(new Sub(id, name));
        return;
      }
      for (Object v : m.values()) walk(v, out, depth + 1);
      return;
    }
    List<Object> l = Json.arr(node);
    if (l != null) for (Object v : l) walk(v, out, depth + 1);
  }

  // ---- persistence ------------------------------------------------------------------------------------------

  private void load() {
    if (!Files.isRegularFile(file)) return;
    try {
      Map<String, Object> root = Json.obj(Json.parse(Files.readString(file, StandardCharsets.UTF_8), 16 * 1024 * 1024));
      if (root == null) return;
      List<Object> s = Json.arr(root.get("subscriptions"));
      if (s != null) {
        for (Object o : s) {
          Map<String, Object> m = Json.obj(o);
          String id = Json.str(m, "id");
          if (id != null && YouTube.CHANNEL_ID.matcher(id).matches()) subs.add(new Sub(id, YouTube.firstNonBlank(Json.str(m, "name"), id)));
        }
      }
      List<Object> h = Json.arr(root.get("history"));
      if (h != null) {
        for (Object o : h) {
          Map<String, Object> m = Json.obj(o);
          YouTube.VideoItem v = item(Json.obj(m == null ? null : m.get("video")));
          if (v == null) continue;
          history.add(new HistoryEntry(v, num(m, "position"), num(m, "duration"), (long) num(m, "at")));
        }
      }
      List<Object> w = Json.arr(root.get("watchLater"));
      if (w != null) {
        for (Object o : w) {
          YouTube.VideoItem v = item(Json.obj(o));
          if (v != null) later.add(v);
        }
      }
    } catch (IOException | Json.ParseException | RuntimeException ex) {
      System.err.println("Could not read " + file + ": " + ex.getMessage());
    }
  }

  private static double num(Map<String, Object> m, String k) {
    Object v = m == null ? null : m.get(k);
    return v instanceof Number n ? n.doubleValue() : 0;
  }

  private static YouTube.VideoItem item(Map<String, Object> m) {
    if (m == null) return null;
    String id = Json.str(m, "id");
    if (id == null || !YouTube.VIDEO_ID.matcher(id).matches()) return null;
    Object ver = m.get("verified");
    return new YouTube.VideoItem(id, YouTube.firstNonBlank(Json.str(m, "title"), "Video"), Json.str(m, "channel"),
        Json.str(m, "channelId"), ver instanceof Boolean b ? b : null, (long) num(m, "duration"), (long) num(m, "views"),
        Json.str(m, "published"), Boolean.TRUE.equals(m.get("live")));
  }

  private static Map<String, Object> itemJson(YouTube.VideoItem v) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", v.id());
    m.put("title", v.title());
    m.put("channel", v.channel());
    m.put("channelId", v.channelId());
    m.put("verified", v.verified());
    m.put("duration", v.durationSec());
    m.put("views", v.views());
    m.put("published", v.published());
    m.put("live", v.live());
    return m;
  }

  private void save() {
    Map<String, Object> root = new LinkedHashMap<>();
    root.put("version", 1);
    List<Object> s = new ArrayList<>();
    for (Sub x : subs) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", x.channelId());
      m.put("name", x.name());
      s.add(m);
    }
    root.put("subscriptions", s);
    List<Object> h = new ArrayList<>();
    for (HistoryEntry e : history) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("video", itemJson(e.video()));
      m.put("position", e.position());
      m.put("duration", e.duration());
      m.put("at", e.at());
      h.add(m);
    }
    root.put("history", h);
    List<Object> w = new ArrayList<>();
    for (YouTube.VideoItem v : later) w.add(itemJson(v));
    root.put("watchLater", w);
    LocalMedia.writeAtomically(file, Json.write(root));
  }
}
