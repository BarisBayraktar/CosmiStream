package app.cosmistream;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Which films are in cinemas now, for the badge on posters. Cinemeta only knows a film's date, which for many is the
 * day it came to a streaming service; Trakt's public list of releases says which kind each one was. It is asked only
 * about films whose date is near today, and its answers are kept on disk.
 */
final class InCinemas {
  /** How long a film counts as in cinemas after it opened. */
  static final int RUN_DAYS = 45;
  /** Cinemeta's date can be the streaming one, some weeks after the cinemas' or before the film opens elsewhere. */
  private static final int ASK_BEFORE_DAYS = 75, ASK_AHEAD_DAYS = 45;
  private static final int REFRESH_DAYS = 3;

  /** One film: the day its cinema run started (null: it had none) and the day this was asked. */
  record Entry(LocalDate opened, LocalDate asked) {}

  private static final Map<String, LocalDate> RELEASED = new ConcurrentHashMap<>();
  private static final Map<String, Entry> KNOWN = new ConcurrentHashMap<>();
  private static final Set<String> ASKED = ConcurrentHashMap.newKeySet(); // this run
  private static volatile boolean loaded;
  private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS,
      new LinkedBlockingQueue<>(), r -> {
        Thread t = new Thread(r, "cosmistream-in-cinemas");
        t.setDaemon(true);
        return t;
      });
  static { POOL.allowCoreThreadTimeOut(true); }

  private InCinemas() {}

  /** Remembers a film's date from Cinemeta ("2026-12-18T00:00:00.000Z"). */
  static void released(String id, String date) {
    LocalDate d = day(date);
    if (d != null) RELEASED.put(id, d);
  }

  /** True when the film is known to be in cinemas. Never blocks: an unknown one is looked up, and the UI repainted. */
  static boolean showing(String id) {
    LocalDate released = RELEASED.get(id);
    if (released == null) return false;
    LocalDate today = LocalDate.now();
    if (!worthAsking(released, today)) return false;
    Entry e = loaded ? KNOWN.get(id) : null;
    if ((e == null || e.asked().plusDays(REFRESH_DAYS).isBefore(today)) && ASKED.add(id)) POOL.execute(() -> ask(id));
    return e != null && running(e.opened(), today);
  }

  static boolean worthAsking(LocalDate released, LocalDate today) {
    return !released.isBefore(today.minusDays(ASK_BEFORE_DAYS)) && !released.isAfter(today.plusDays(ASK_AHEAD_DAYS));
  }

  static boolean running(LocalDate opened, LocalDate today) {
    return opened != null && !opened.isAfter(today) && opened.isAfter(today.minusDays(RUN_DAYS));
  }

  /**
   * The day a film opened in cinemas, from Trakt's list of releases: in {@code country}, else in the US, else where it
   * was first. Null when it had no cinema release, or could be streamed or bought before one: a few cinemas show a
   * streaming service's film too.
   */
  static LocalDate opened(List<Object> releases, String country) {
    LocalDate home = null, us = null, first = null, atHome = null;
    for (Object o : releases) {
      Map<String, Object> r = Json.obj(o);
      LocalDate d = r == null ? null : day(Json.str(r, "release_date"));
      String type = r == null ? null : Json.str(r, "release_type");
      if (d == null || type == null) continue;
      switch (type) {
        case "theatrical", "limited" -> {
          String c = Json.str(r, "country");
          first = earlier(first, d);
          if ("us".equalsIgnoreCase(c)) us = earlier(us, d);
          if (country.equalsIgnoreCase(c)) home = earlier(home, d);
        }
        case "digital", "physical", "tv" -> atHome = earlier(atHome, d);
        default -> { } // premieres, at festivals
      }
    }
    if (first == null || atHome != null && !first.isBefore(atHome)) return null;
    return home != null ? home : us != null ? us : first;
  }

  private static LocalDate earlier(LocalDate a, LocalDate b) { return a == null || b.isBefore(a) ? b : a; }

  private static LocalDate day(String s) {
    if (s == null || s.length() < 10) return null;
    try {
      return LocalDate.parse(s.substring(0, 10));
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static void ask(String id) {
    load();
    LocalDate today = LocalDate.now();
    Entry have = KNOWN.get(id);
    if (have == null || have.asked().plusDays(REFRESH_DAYS).isBefore(today)) {
      try {
        List<Object> releases = fetch(id);
        KNOWN.put(id, new Entry(opened(releases, Locale.getDefault().getCountry()), today));
      } catch (IOException | Json.ParseException | RuntimeException e) {
        // asked again next run
      }
      if (POOL.getQueue().isEmpty()) save();
    }
    Entry e = KNOWN.get(id);
    Runnable repaint = Artwork.onLoaded;
    if (repaint != null && e != null && running(e.opened(), today)) javax.swing.SwingUtilities.invokeLater(repaint);
  }

  private static final class Http {
    static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  }

  private static List<Object> fetch(String id) throws IOException, Json.ParseException {
    HttpRequest req = HttpRequest.newBuilder(URI.create(Trakt.API + "/movies/" + id + "/releases/"))
        .timeout(Duration.ofSeconds(20)).header("Accept", "application/json")
        .header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION)
        .header("trakt-api-version", "2").header("trakt-api-key", Trakt.DEFAULT_CLIENT_ID).build();
    HttpResponse<String> r;
    try {
      r = HttpBodies.text(Http.CLIENT, req, 1024 * 1024, Duration.ofSeconds(30));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted");
    }
    if (r.statusCode() == 404) return new ArrayList<>(); // not a film Trakt knows
    if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
    List<Object> list = Json.arr(Json.parse(r.body()));
    if (list == null) throw new IOException("Unexpected answer");
    return list;
  }

  // ---- kept on disk: "id<TAB>opened or -<TAB>asked" ----

  private static Path file() { return Platform.cacheBase().resolve("cosmistream").resolve("in-cinemas.tsv"); }

  private static synchronized void load() {
    if (loaded) return;
    LocalDate old = LocalDate.now().minusDays(ASK_BEFORE_DAYS + ASK_AHEAD_DAYS);
    try {
      for (String line : Files.readAllLines(file(), StandardCharsets.UTF_8)) {
        String[] p = line.split("\t");
        LocalDate asked = p.length == 3 ? day(p[2]) : null;
        if (asked != null && asked.isAfter(old)) KNOWN.putIfAbsent(p[0], new Entry(day(p[1]), asked));
      }
    } catch (IOException | RuntimeException ignored) {
      // none yet
    }
    loaded = true;
  }

  private static synchronized void save() {
    StringBuilder sb = new StringBuilder();
    KNOWN.forEach((id, e) -> sb.append(id).append('\t').append(e.opened() == null ? "-" : e.opened()).append('\t')
        .append(e.asked()).append('\n'));
    try {
      Path f = file(), tmp = f.resolveSibling(f.getFileName() + ".tmp");
      Files.createDirectories(f.getParent());
      Files.writeString(tmp, sb, StandardCharsets.UTF_8);
      Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException ignored) {
      // asked again next run
    }
  }
}
