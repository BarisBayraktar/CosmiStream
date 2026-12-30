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
  /** The answer of {@link #decide}: keep waiting, or show the list. */
  static final int WAIT = -1, LIST = -2;

  /** A source in the list. {@code identity} is stable across fetches; {@code binge} is empty when there is none. */
  record Candidate(String provider, String identity, String binge, String resolution, Set<String> languages) {}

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

  /** For a site's own page (YouTube, Dailymotion…), whose address is what stays the same. */
  static String pageIdentity(String pageUrl) {
    return "u:" + hash(pageUrl);
  }

  static String bingeKey(String bingeGroup) {
    return bingeGroup == null || bingeGroup.isBlank() ? "" : hash(bingeGroup);
  }

  private static String hash(String s) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d, 0, 10);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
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
    return String.join("\t", clean(c.id()), Integer.toString(c.season()), Integer.toString(c.episode()),
        clean(s.provider()), s.identity(), s.binge(), clean(s.resolution()), clean(String.join(",", s.languages())));
  }

  private static String clean(String s) {
    String t = s == null ? "" : s.replaceAll("[\\t\\r\\n]+", " ");
    return t.length() > 120 ? t.substring(0, 120) : t;
  }

  /** Newest first; damaged lines are skipped. */
  static List<Choice> decode(String stored) {
    List<Choice> out = new ArrayList<>();
    if (stored == null) return out;
    for (String line : stored.split("\n")) {
      String[] f = line.split("\t", -1);
      if (f.length != 8 || f[0].isBlank()) continue;
      try {
        Set<String> languages = f[7].isEmpty() ? Set.of() : Set.copyOf(java.util.Arrays.asList(f[7].split(",")));
        out.add(new Choice(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]),
            new Candidate(f[3], f[4], f[5], f[6], languages)));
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
   */
  static int decide(Choice last, boolean sameEpisode, List<Candidate> list, long waitedMs) {
    int exact = same(last, list);
    if (exact >= 0 && (sameEpisode || list.get(exact).provider().equals(last.source().provider()))) return exact;
    boolean answered = list.stream().anyMatch(c -> c.provider().equals(last.source().provider()));
    if (answered ? waitedMs < SETTLE_MS : waitedMs < GIVE_UP_MS) return WAIT;
    int i = match(last, sameEpisode, list);
    return i >= 0 ? i : LIST;
  }
}
