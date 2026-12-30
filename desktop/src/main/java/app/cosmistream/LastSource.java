package app.cosmistream;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which source a title or episode was last played with, so resuming starts it again. Kept per profile as one setting
 * (next to Continue watching). Nothing from an add-on is stored as text except its name: links, release names and
 * binge groups can carry keys or sign-ins, so only their hashes are kept, which is all that matching needs.
 */
final class LastSource {
  private LastSource() {}

  static final int MAX_ENTRIES = 100;
  /** How long a resume lets an add-on's later batches arrive before settling for a similar source. */
  static final long SETTLE_MS = 2_000;
  /** How long a resume waits for the remembered add-on before leaving the choice to the list. */
  static final long GIVE_UP_MS = 30_000;
  /** The same while a plugin is still searching: those run a whole site search per title. */
  static final long SEARCH_CAP_MS = 120_000;
  /** The answer of {@link #decide}: keep waiting, or show the list. */
  static final int WAIT = -1, LIST = -2;

  /**
   * A source in the list. {@code identity} is stable across fetches; {@code binge} is empty when there is none.
   * {@code picks}: what was chosen in a Kodi add-on's own quality / server dialog ({@link #pickKey}, comma-joined).
   */
  record Candidate(String provider, String identity, String binge, String resolution, Set<String> languages, String picks) {
    Candidate(String provider, String identity, String binge, String resolution, Set<String> languages) {
      this(provider, identity, binge, resolution, languages, "");
    }

    Candidate withPick(String label) {
      String key = pickKey(label);
      if (java.util.Arrays.asList(picks.split(",")).contains(key)) return this;
      return new Candidate(provider, identity, binge, resolution, languages, picks.isEmpty() ? key : picks + "," + key);
    }
  }

  /** A remembered choice (season and episode 0 for a film). */
  record Choice(String id, int season, int episode, Candidate source) {}

  private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?|magnet|plugin)://?\\S+");
  /** Peer counts change from one fetch to the next. */
  private static final Pattern PEERS = Pattern.compile(
      "(?i)(?:\\x{1F464}|\\x{1F465}|\\x{1F331}|seeders?:?|seeds?:|peers?:)\\s*\\d+");

  static String torrentIdentity(String infoHash, Integer fileIdx) {
    return "bt:" + infoHash.toLowerCase(Locale.ROOT) + ":" + (fileIdx == null ? -1 : fileIdx);
  }

  /** For a link source: what the add-on calls it (name, release, size), never its address. */
  static String textIdentity(String name, String description) {
    String text = URL.matcher((name == null ? "" : name) + "\n" + (description == null ? "" : description)).replaceAll(" ");
    text = PEERS.matcher(text).replaceAll(" ").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    return "h:" + hash(text);
  }

  private static final Pattern MEDIA = Pattern.compile("(?i)\\.(m3u8|mpd|mp4|m4v|mkv|webm|avi|mov|ts|flv|mp3|m4a)([?#/]|$)");

  /**
   * For a site's own page (IHavenoTV, SuperCartoons, Theater, YouTube, Dailymotion…): the page is the site's id of the
   * title, and is kept (without expiring parameters) so its row can be made again after a restart. An address of a
   * media file is only hashed.
   */
  static String pageIdentity(String pageUrl) {
    if (!pageUrl.regionMatches(true, 0, "http", 0, 4) || MEDIA.matcher(pageUrl).find()) return "u:" + hash(pageUrl);
    int fragment = pageUrl.indexOf('#');
    String url = fragment < 0 ? pageUrl : pageUrl.substring(0, fragment);
    url = url.replaceFirst("(?<=://)[^/?]*@", ""); // no sign-in in the address
    int q = url.indexOf('?');
    if (q >= 0) {
      List<String> kept = new ArrayList<>();
      for (String part : url.substring(q + 1).split("&")) {
        int eq = part.indexOf('=');
        if (!part.isEmpty() && !VOLATILE.matcher(eq < 0 ? part : part.substring(0, eq)).matches()) kept.add(part);
      }
      url = url.substring(0, q) + (kept.isEmpty() ? "" : "?" + String.join("&", kept));
    }
    return "page:" + url;
  }

  /**
   * The episode after {@code now} ({season, episode}) in a site's series list, whatever its order: the index into
   * {@code codes} (null entries have no number), or -1.
   */
  static int nextByCode(List<int[]> codes, int[] now) {
    int best = -1;
    for (int i = 0; i < codes.size(); i++) {
      int[] c = codes.get(i);
      if (c == null || c[0] < now[0] || (c[0] == now[0] && c[1] <= now[1])) continue;
      int[] b = best < 0 ? null : codes.get(best);
      if (b == null || c[0] < b[0] || (c[0] == b[0] && c[1] < b[1])) best = i;
    }
    return best;
  }

  static String bingeKey(String bingeGroup) {
    return bingeGroup == null || bingeGroup.isBlank() ? "" : hash(bingeGroup);
  }

  /** Episode and season numbers, which differ between two links of the same kind. */
  private static final Pattern EPISODE = Pattern.compile("(?iu)\\bs\\d{1,2}\\s*[ex]\\s*\\d{1,3}\\b|\\b\\d{1,2}x\\d{2}\\b"
      + "|\\b(?:episode|ep\\.?|season|sezon|b\u00f6l\u00fcm|folge|episodio)\\s*\\d+|\\b\\d+\\.\\s*(?:sezon|b\u00f6l\u00fcm)");
  /** Query parameters of a plugin path that change from one visit to the next. */
  private static final Pattern VOLATILE = Pattern.compile(
      "(?i)token|.*sig(nature)?|expir(es|y)?|exp|e|hash|md5|auth.*|key|.*session.*|sid|st|ts|t|time|nonce|_|ip|cb|rand(om)?");

  private static String label(String s) {
    String t = URL.matcher(s == null ? "" : s).replaceAll(" ");
    t = EPISODE.matcher(PEERS.matcher(t).replaceAll(" ")).replaceAll(" ");
    return t.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
  }

  static String pickKey(String option) {
    return hash(label(option));
  }

  /**
   * A CloudStream plugin's link: the plugin and what it calls the link. The address is re-made on every visit (and
   * the plugin is asked afresh), so it plays no part.
   */
  static String cloudIdentity(String plugin, String name, String source, int quality, String type) {
    return "cs:" + hash(plugin + "\n" + label(name) + "\n" + label(source) + "\n" + quality + "\n" + type);
  }

  /** A Kodi add-on's item: its plugin:// path without the parts that expire, and its label. */
  static String kodiIdentity(String addonId, String itemUrl, String itemLabel) {
    return "kodi:" + hash(addonId + "\n" + stablePath(itemUrl) + "\n" + label(itemLabel));
  }

  /** What a plugin's link for another episode shares with this one; used like an add-on's binge group. */
  static String kindKey(String plugin, String linkLabel, String resolution) {
    return hash("kind\n" + plugin + "\n" + label(linkLabel) + "\n" + resolution);
  }

  /** A plugin:// path in a fixed order without expiring parameters; nothing for an ordinary (often signed) link. */
  static String stablePath(String url) {
    if (url == null || url.regionMatches(true, 0, "http", 0, 4)) return "";
    int q = url.indexOf('?');
    if (q < 0) return url;
    List<String> kept = new ArrayList<>();
    for (String part : url.substring(q + 1).split("&")) {
      int eq = part.indexOf('=');
      if (VOLATILE.matcher(eq < 0 ? part : part.substring(0, eq)).matches()) continue;
      String value = eq < 0 ? "" : part.substring(eq + 1);
      try {
        value = java.net.URLDecoder.decode(value, StandardCharsets.UTF_8);
      } catch (IllegalArgumentException e) { // a stray %
        // as written
      }
      if (value.contains("://") && value.indexOf('?') >= 0) value = value.substring(0, value.indexOf('?'));
      kept.add((eq < 0 ? part : part.substring(0, eq)) + "=" + value);
    }
    java.util.Collections.sort(kept);
    return url.substring(0, q) + "?" + String.join("&", kept);
  }

  private static String hash(String s) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d, 0, 10);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  // ---- where plays without a title page were left ----------------------------------------------------------------

  /** {@code stored} with the place of {@code identity} first ({@code position <= 0}: forgotten), at most {@link #MAX_ENTRIES}. */
  static String savePosition(String stored, String identity, double position) {
    String key = hash(identity);
    List<String> out = new ArrayList<>();
    if (position > 0) out.add(key + "\t" + (long) position);
    for (String line : (stored == null ? "" : stored).split("\n")) {
      if (out.size() >= MAX_ENTRIES) break;
      if (!line.isBlank() && !line.startsWith(key + "\t")) out.add(line);
    }
    return String.join("\n", out);
  }

  static double positionOf(String stored, String identity) {
    String key = hash(identity) + "\t";
    for (String line : (stored == null ? "" : stored).split("\n")) {
      if (!line.startsWith(key)) continue;
      try {
        return Long.parseLong(line.substring(key.length()));
      } catch (NumberFormatException e) {
        return 0;
      }
    }
    return 0;
  }

  // ---- storage -------------------------------------------------------------------------------------------------

  /** {@code stored} with {@code choice} first and at most {@link #MAX_ENTRIES} entries. */
  static String remember(String stored, Choice choice) {
    StringBuilder out = new StringBuilder(encode(choice));
    int n = 1;
    for (Choice c : decode(stored)) {
      if (c.id().equals(choice.id()) && c.season() == choice.season() && c.episode() == choice.episode()) continue;
      if (n++ >= MAX_ENTRIES) break;
      out.append('\n').append(encode(c));
    }
    return out.toString();
  }

  private static String encode(Choice c) {
    Candidate s = c.source();
    return String.join("\t", clean(c.id(), 600), Integer.toString(c.season()), Integer.toString(c.episode()),
        clean(s.provider()), clean(s.identity(), 600), s.binge(), clean(s.resolution()), clean(String.join(",", s.languages())),
        clean(s.picks()));
  }

  private static String clean(String s) {
    return clean(s, 120);
  }

  private static String clean(String s, int max) {
    String t = s == null ? "" : s.replaceAll("[\\t\\r\\n]+", " ");
    return t.length() > max ? t.substring(0, max) : t;
  }

  /** Newest first; damaged lines are skipped. */
  static List<Choice> decode(String stored) {
    List<Choice> out = new ArrayList<>();
    if (stored == null) return out;
    for (String line : stored.split("\n")) {
      String[] f = line.split("\t", -1);
      if ((f.length != 8 && f.length != 9) || f[0].isBlank()) continue; // 8: written before picks were kept
      try {
        Set<String> languages = f[7].isEmpty() ? Set.of() : Set.copyOf(java.util.Arrays.asList(f[7].split(",")));
        out.add(new Choice(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]),
            new Candidate(f[3], f[4], f[5], f[6], languages, f.length > 8 ? f[8] : "")));
      } catch (IllegalArgumentException e) { // also a repeated language
        // skip
      }
    }
    return out;
  }

  /** The choice for exactly this episode, else null. */
  static Choice exact(List<Choice> choices, String id, int season, int episode) {
    for (Choice c : choices) if (c.id().equals(id) && c.season() == season && c.episode() == episode) return c;
    return null;
  }

  /** What was last used for this episode, else for the title (the episode before). Null: never played. */
  static Choice recall(List<Choice> choices, String id, int season, int episode) {
    Choice same = exact(choices, id, season, episode);
    if (same != null) return same;
    for (Choice c : choices) if (c.id().equals(id)) return c;
    return null;
  }

  // ---- matching ------------------------------------------------------------------------------------------------

  /**
   * The index of the candidate to take for {@code last}, or -1. In order: the very same source; for another episode
   * the same season pack, then the add-on's binge group; then the same add-on with the same resolution and language.
   */
  static int match(Choice last, boolean sameEpisode, List<Candidate> list) {
    if (last == null) return -1;
    Candidate want = last.source();
    int i = same(last, list);
    if (i >= 0) return i;
    if (!sameEpisode && want.identity().startsWith("bt:")) {
      String pack = want.identity().substring(0, want.identity().lastIndexOf(':') + 1);
      for (i = 0; i < list.size(); i++) {
        if (list.get(i).provider().equals(want.provider()) && list.get(i).identity().startsWith(pack)
            && (want.binge().isEmpty() || want.binge().equals(list.get(i).binge()))) return i;
      }
    }
    if (!want.binge().isEmpty()) {
      for (i = 0; i < list.size(); i++) {
        if (list.get(i).provider().equals(want.provider()) && want.binge().equals(list.get(i).binge())) return i;
      }
    }
    for (i = 0; i < list.size(); i++) {
      Candidate c = list.get(i);
      if (c.provider().equals(want.provider()) && c.resolution().equals(want.resolution())
          && (want.languages().isEmpty() ? c.languages().isEmpty()
              : c.languages().stream().anyMatch(want.languages()::contains))) return i;
    }
    return -1;
  }

  /** The very same source: from the same add-on, or the same torrent file from another. */
  private static int same(Choice last, List<Candidate> list) {
    Candidate want = last.source();
    int elsewhere = -1;
    for (int i = 0; i < list.size(); i++) {
      if (!list.get(i).identity().equals(want.identity())) continue;
      if (list.get(i).provider().equals(want.provider())) return i;
      if (elsewhere < 0 && want.identity().startsWith("bt:") && !want.identity().endsWith(":-1")) elsewhere = i;
    }
    return elsewhere;
  }

  /**
   * What a resume does with the sources listed so far, {@code waitedMs} after it began: an index to play,
   * {@link #WAIT} while the answer it needs may still come, or {@link #LIST} to leave the choice to the user.
   * {@code searching}: the remembered plugin hasn't finished looking. A plugin's source that isn't being searched
   * for (uninstalled, sandbox unavailable, or done without it) isn't waited for.
   */
  static int decide(Choice last, boolean sameEpisode, List<Candidate> list, long waitedMs, boolean searching) {
    int exact = same(last, list);
    if (exact >= 0 && (sameEpisode || list.get(exact).provider().equals(last.source().provider()))) return exact;
    boolean answered = list.stream().anyMatch(c -> c.provider().equals(last.source().provider()));
    String id = last.source().identity();
    boolean plugin = id.startsWith("cs:") || id.startsWith("kodi:");
    if (answered ? waitedMs < SETTLE_MS
        : searching ? waitedMs < SEARCH_CAP_MS : !plugin && waitedMs < GIVE_UP_MS) return WAIT;
    int i = match(last, sameEpisode, list);
    return i >= 0 ? i : LIST;
  }
}
