package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * YouTube channels that post full stage productions: theaters, opera houses and labels publishing their own
 * recordings, and Shakespeare Network's restored classic productions. Their upload lists feed the Theater tab
 * ("Theater channels") and the Details page, where a film's sources include a channel's upload of that very
 * production. The lists come from yt-dlp and are cached on disk for a day.
 */
final class TheaterChannels {
  private TheaterChannels() {}

  /**
   * @param stageOnly the channel posts much else too (talks, concerts, news): only uploads whose title says they
   *                  are a stage performance count
   * @param namesCast the channel names the actors in every title: an upload matches a film only when it names
   *                  one of the film's cast (the year alone would pair Olivier's Hamlet with Gielgud's)
   */
  record Channel(String name, String id, boolean stageOnly, boolean namesCast) {
    Channel(String name, String id) { this(name, id, false, false); }
    Channel(String name, String id, boolean stageOnly) { this(name, id, stageOnly, false); }
  }

  static final List<Channel> CHANNELS = List.of(
      new Channel("Shakespeare Network", "UCBD1uffdDBLhkapQvl3EBmg", false, true),
      new Channel("National Theatre", "UCUDq1XzCY0NIOYVJvEMQjqw"),
      new Channel("OperaVision", "UCBTlXPAfOx300RZfWNw8-qg"),
      new Channel("Stratford Festival", "UC_1Ricuv8kk5oUwJn4K4r7Q", true),
      new Channel("EuroArts", "UCt7SG8q4GUDMLfbkViwkWLQ"),
      new Channel("Ortaoyuncular", "UC98ZlICe6VW4k1I9PFyzUjw"),
      new Channel("Nejat Uygur", "UCxKhNbgsM_DF_j2FFBozkag"),
      new Channel("İKSV", "UCifL1IuTFbjEoCFRTs-Zeyw", true),
      new Channel("T.C. Kültür ve Turizm Bakanlığı", "UCt2bu0B4TuBcnoK8AcQQNBw", true));

  /** Shortest upload that counts as a production (talks, scenes and trailers are shorter). */
  static final long MIN_SECONDS = 45 * 60;
  private static final long REFRESH_MS = 24 * 60 * 60 * 1000L;
  /** How far back a channel's uploads are read. */
  private static final int MAX_UPLOADS = 800;

  /** Long uploads that aren't performances: readings, talks, lessons, ambience, livestream chats. */
  private static final Pattern NOT_PRODUCTION = Pattern.compile(
      "(?iu)\\b(audiobooks?|audio ?books?|sesli kitap|podcast|interviews?|in conversation|conversation|masterclass|"
          + "lecture|talks?|panel|q ?& ?a|ambience|ambient|sleep|söyleşi|soylesi|röportaj|roportaj|panel|"
          + "documentary|belgesel|behind the scenes|making of|rehearsal|prova|social history|forum|webinar|seminar|"
          + "symposium|sempozyum|buluşma|buluşması|bulusma|toplantı|ödül töreni|award|awards|concert|konser|konseri|"
          + "symphony|senfoni|recital|resital|mass in|requiem|oratorio|cantata|festival opening|açılış|audio description|road trip|reflects|documentaire|full concert|meet the festival|sohbet|sohbetleri|sohbeti|bakanımız|bakan|bütçe|butce|komisyon|programında|konuğu|"
          + "canlı yayın|basın toplantısı|tören|töreni|anlamak|çevirmek|drag race|queen prepares|biennial|bienal|bienali)\\b");

  private static final Map<String, List<WebVideos.Hit>> MEMORY = new ConcurrentHashMap<>();

  /** A channel's full-length productions, newest first. Blocking; empty when yt-dlp is missing and nothing is cached. */
  static List<WebVideos.Hit> uploads(Channel c) {
    List<WebVideos.Hit> mem = MEMORY.get(c.id());
    if (mem != null) return mem;
    Path file = cacheFile(c);
    boolean fresh = false;
    try {
      fresh = Files.isRegularFile(file)
          && System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < REFRESH_MS;
    } catch (IOException ignored) {
    }
    List<String[]> rows = fresh ? readCache(file) : null;
    if (rows == null && YtDlp.available()) {
      try {
        rows = fetch(c);
        writeCache(file, rows);
      } catch (IOException ex) {
        rows = null;
      }
    }
    if (rows == null) rows = readCache(file); // stale is better than nothing
    if (rows == null) return List.of();
    List<WebVideos.Hit> out = new ArrayList<>();
    for (String[] r : rows) {
      long sec;
      try {
        sec = Long.parseLong(r[1]);
      } catch (NumberFormatException e) {
        continue;
      }
      if (sec < MIN_SECONDS || NOT_PRODUCTION.matcher(r[2]).find()) continue;
      if (c.stageOnly() && !TheaterUi.looksLikeStageUpload(r[2])) continue;
      out.add(new WebVideos.Hit("YouTube", "https://www.youtube.com/watch?v=" + r[0], r[2], c.name(),
          "https://i.ytimg.com/vi/" + r[0] + "/hqdefault.jpg", YouTube.duration(sec)));
    }
    List<WebVideos.Hit> list = List.copyOf(out);
    MEMORY.put(c.id(), list);
    return list;
  }

  /** Every channel's productions, interleaved channel by channel. Blocking. */
  static List<WebVideos.Hit> all() {
    Map<Channel, List<WebVideos.Hit>> by = loadAll();
    List<WebVideos.Hit> out = new ArrayList<>();
    for (int i = 0; ; i++) {
      boolean any = false;
      for (List<WebVideos.Hit> l : by.values()) {
        if (i < l.size()) {
          out.add(l.get(i));
          any = true;
        }
      }
      if (!any) break;
    }
    return out;
  }

  /** Productions whose title has every word of a search. Blocking. */
  static List<WebVideos.Hit> search(String query) {
    List<WebVideos.Hit> out = new ArrayList<>();
    if (query == null || query.isBlank()) return out;
    for (WebVideos.Hit h : all()) if (WebVideos.relevant(query, h.title())) out.add(h);
    return out;
  }

  /**
   * A film's own production on these channels: the upload's title starts with the film's name, names no other
   * year (recent "Restored 2026" years aside), and names the film's people: one of its top-billed stars, two of
   * its cast, or one of its cast and its exact year (Flora Robson alone doesn't make the 1955 BBC Romeo and Juliet
   * the 1954 film). On channels whose titles don't
   * list actors (National Theatre, OperaVision…), the film's exact year also counts, unless the upload is an
   * opera / ballet / musical and the film isn't. So the 1979 McKellen / Dench Macbeth gets its upload, while the
   * 2009 RSC Hamlet doesn't get the Met's Hamlet opera, nor Olivier's 1948 Hamlet Gielgud's. Blocking.
   *
   * @param stars the film's top-billed actors (IMDb)
   * @param cast  its billed cast (may include the stars)
   */
  static List<WebVideos.Hit> forTitle(String title, int year, List<String> stars, List<String> cast) {
    List<WebVideos.Hit> out = new ArrayList<>();
    String want = YouTube.fold(title);
    if (want.length() < 3) return out;
    boolean filmOther = YouTube.OTHER_FORM.matcher(want).find();
    Map<Channel, List<WebVideos.Hit>> by = loadAll();
    for (Map.Entry<Channel, List<WebVideos.Hit>> e : by.entrySet()) {
      for (WebVideos.Hit h : e.getValue()) {
        String t = YouTube.fold(h.title()).replaceFirst("^(\\d+\\.? )+", "");
        if (!(t.equals(want) || t.startsWith(want + " "))) continue;
        // the first part of the title is the film's name ("Henry IV, Part I - …" isn't Henry IV)
        if (!YouTube.titlePartIs(h.title().replaceFirst("^\\s*\\d+\\.?\\s+", ""), title, true)) continue;
        if (YouTube.namesOtherYear(t, year)) continue;
        boolean exactYear = year > 0 && Pattern.compile("\\b" + year + "\\b").matcher(t).find();
        int castNamed = YouTube.namedCount(t, cast);
        if (YouTube.namesLeadActor(t, stars) || castNamed >= 2 || (castNamed == 1 && exactYear)) {
          out.add(h);
          continue;
        }
        if (e.getKey().namesCast()) continue;
        if (exactYear && (filmOther || !YouTube.OTHER_FORM.matcher(t).find())) out.add(h);
      }
    }
    return out;
  }

  private static Map<Channel, List<WebVideos.Hit>> loadAll() {
    ExecutorService pool = Executors.newFixedThreadPool(CHANNELS.size(), r -> {
      Thread t = new Thread(r, "theater-channels");
      t.setDaemon(true);
      return t;
    });
    Map<Channel, Future<List<WebVideos.Hit>>> fs = new LinkedHashMap<>();
    for (Channel c : CHANNELS) fs.put(c, pool.submit(() -> uploads(c)));
    Map<Channel, List<WebVideos.Hit>> by = new LinkedHashMap<>();
    for (Map.Entry<Channel, Future<List<WebVideos.Hit>>> e : fs.entrySet()) {
      try {
        by.put(e.getKey(), e.getValue().get(150, TimeUnit.SECONDS));
      } catch (Exception ignored) {
        by.put(e.getKey(), List.of());
      }
    }
    pool.shutdownNow();
    return by;
  }

  /** {videoId, seconds, title} for a channel's uploads (yt-dlp, flat). */
  private static List<String[]> fetch(Channel c) throws IOException {
    String text = YtDlp.run(List.of("--flat-playlist", "--dump-json", "--playlist-end", String.valueOf(MAX_UPLOADS),
        "https://www.youtube.com/channel/" + c.id() + "/videos"), 140, 64 * 1024 * 1024);
    List<String[]> rows = new ArrayList<>();
    for (Map<String, Object> e : YtDlp.jsonLines(text)) {
      YouTube.VideoItem v = YouTube.videoItem(e);
      if (v.id() == null || !v.id().matches("[A-Za-z0-9_-]{11}") || v.title() == null) continue;
      rows.add(new String[]{v.id(), String.valueOf(Math.max(0, v.durationSec())), v.title().replaceAll("[\\t\\r\\n]+", " ").trim()});
    }
    if (rows.isEmpty()) throw new IOException("No uploads listed for " + c.name());
    return rows;
  }

  private static Path cacheFile(Channel c) {
    return Platform.cacheBase().resolve("cosmistream").resolve("theater-channels").resolve(c.id() + ".tsv");
  }

  private static List<String[]> readCache(Path file) {
    try {
      if (!Files.isRegularFile(file)) return null;
      List<String[]> rows = new ArrayList<>();
      for (String l : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        String[] p = l.split("\t", 3);
        if (p.length == 3 && p[0].matches("[A-Za-z0-9_-]{11}")) rows.add(p);
      }
      return rows.isEmpty() ? null : rows;
    } catch (IOException e) {
      return null;
    }
  }

  private static void writeCache(Path file, List<String[]> rows) {
    try {
      Files.createDirectories(file.getParent());
      StringBuilder sb = new StringBuilder();
      for (String[] r : rows) sb.append(r[0]).append('\t').append(r[1]).append('\t').append(r[2]).append('\n');
      Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
      Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
      Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException ignored) {
      // the list is fetched again next time
    }
  }
}
