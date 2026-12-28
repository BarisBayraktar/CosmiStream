package app.cosmistream;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A production's (or a franchise's) featurettes: behind-the-scenes pieces, making-ofs, deleted scenes and bloopers.
 * They come from TMDB's video list (its Featurette / Behind the Scenes / Bloopers entries, split off the trailers),
 * a YouTube search, the installed Stremio add-ons' streams that are extras (a film's "Behind the Scenes.mkv",
 * "Extras" releases), and, when torrent search is on (Settings → Streaming), the torrent indexes' extras / bonus
 * releases. The matching rules are pure functions; the searches block (call off the EDT).
 */
final class Featurettes {
  private Featurettes() {}

  /** TMDB video types shown as featurettes rather than trailers. */
  static final Set<String> TMDB_TYPES = Set.of("featurette", "behind the scenes", "bloopers");

  static boolean isFeaturetteType(String tmdbType) {
    return tmdbType != null && TMDB_TYPES.contains(tmdbType.trim().toLowerCase(Locale.ROOT));
  }

  /** Words that make a video a featurette. */
  private static final Pattern KEY = Pattern.compile("\\b(featurettes?|behind the scenes|making of|the making|bts|b roll|"
      + "on set|on the set|set visit|vfx breakdown|production diary|video diary|production featurette|inside look|"
      + "a look inside|special look|bonus features?|special features|deleted scenes?|alternate ending|bloopers?|"
      + "gag reel|outtakes?)\\b");

  /** A video about it rather than from its makers. */
  private static final Pattern NOT = Pattern.compile("\\b(reaction|reacts|review|reviews|explained|theory|theories|"
      + "ranking|ranked|fan made|fanmade|fan film|parody|recap|podcast|honest trailer|everything wrong|pitch meeting|"
      + "analysis|livestream|live stream|watch party|lego|minecraft|roblox|gta|fortnite|video game|game trailer|"
      + "gameplay|oxm|ign|gamespot)\\b");

  /** Right after a film's name: a sequel or another entry ("The Matrix Revolutions", "Alien 3"), not this film. */
  private static final Pattern SEQUEL = Pattern.compile("^(part|chapter|ii|iii|iv|v|vi|[2-9]|reloaded|revolutions|"
      + "resurrections|returns|rises|reborn|origins|resurrection|awakens|again|beyond|covenant|romulus|prometheus)\\b");

  /** Not a video: a book, music, an archive or a program that happens to share the name. */
  private static final Pattern NOT_VIDEO = Pattern.compile("(?i)\\.(pdf|epub|mobi|azw3|cbr|cbz|mp3|flac|m4a|zip|rar|7z|iso|exe)\\b|\\b(ebook|audiobook|soundtrack|ost|flac)\\b");

  private static final Pattern YEAR = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");

  /**
   * A film's (year > 0) own featurette: no other year named, and its name not followed by a sequel word ("The
   * Matrix Revolutions ... Behind the Scenes" is the third film's).
   */
  static boolean ownEntry(String production, int year, String text) {
    if (year <= 0) return true;
    java.util.regex.Matcher y = YEAR.matcher(text);
    while (y.find()) {
      int yy = Integer.parseInt(y.group(1));
      // A trilogy's span ("1999-2003") names its first year: fine; any other year is another production's.
      if (Math.abs(yy - year) > 1 && !text.matches("(?s).*\\b" + year + "\\s*[-–]\\s*" + yy + "\\b.*")) return false;
    }
    String w = words(text), want = words(production);
    int at = w.indexOf(want);
    while (at >= 0) {
      String after = w.substring(at + want.length()).trim();
      if (SEQUEL.matcher(after).find()) return false;
      at = w.indexOf(want, at + 1);
    }
    return true;
  }

  /** A torrent of bonus material. */
  private static final Pattern TORRENT_KEY = Pattern.compile("\\b(extras|featurettes?|bonus|special features|"
      + "behind the scenes|making of|deleted scenes|bloopers|gag reel)\\b");

  private static final Set<String> STOP = Set.of("the", "a", "an", "of", "and");

  static String words(String s) {
    String n = java.text.Normalizer.normalize(s == null ? "" : s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "").replace("'", "").replace("’", "").replace("&", " and ");
    return n.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
  }

  /** Every significant word of the production's name appears in the text. */
  static boolean names(String production, String text) {
    String hay = " " + words(text) + " ";
    int n = 0;
    for (String w : words(production).split(" ")) {
      if (w.isEmpty() || STOP.contains(w)) continue;
      n++;
      if (!hay.contains(" " + w + " ")) return false;
    }
    return n > 0;
  }

  /** A video title that is one of the production's featurettes. */
  static boolean isFeaturette(String production, String videoTitle) {
    String w = words(videoTitle);
    return names(production, videoTitle) && KEY.matcher(w).find() && !NOT.matcher(w).find();
  }

  /** A torrent name that is the production's bonus material. */
  static boolean isExtrasTorrent(String production, String torrentName) {
    String w = words(torrentName);
    return names(production, torrentName) && TORRENT_KEY.matcher(w).find() && !NOT.matcher(w).find();
  }

  /**
   * An add-on stream of the film that is bonus material: its text (name, title, file name) says extras / featurette /
   * behind the scenes. The add-on was asked for this very title, so its name needn't appear.
   */
  static boolean isExtrasStream(StremioAddons.Stream s) {
    String w = words((s.name() == null ? "" : s.name()) + " " + (s.title() == null ? "" : s.title()));
    return TORRENT_KEY.matcher(w).find() && !NOT.matcher(w).find();
  }

  /** The enabled stream add-ons' extras for a film (IMDb id), asked in parallel, 15 s at most. */
  static List<StremioAddons.Stream> addonExtras(List<StremioAddons.Addon> addons, String imdbId) {
    Map<String, StremioAddons.Stream> out = new LinkedHashMap<>();
    if (imdbId == null || !imdbId.matches("tt\\d+")) return List.of();
    List<java.util.concurrent.CompletableFuture<List<StremioAddons.Stream>>> fs = new ArrayList<>();
    for (StremioAddons.Addon a : addons) {
      if (a.supportsStream("movie", imdbId)) fs.add(StremioAddons.fetchStreamsAsync(a, "movie", imdbId));
    }
    long until = System.currentTimeMillis() + 15_000;
    for (java.util.concurrent.CompletableFuture<List<StremioAddons.Stream>> f : fs) {
      try {
        List<StremioAddons.Stream> got = f.get(Math.max(1, until - System.currentTimeMillis()), java.util.concurrent.TimeUnit.MILLISECONDS);
        for (StremioAddons.Stream s : got == null ? List.<StremioAddons.Stream>of() : got) {
          if (!isExtrasStream(s)) continue;
          String key = s.isTorrent() ? s.infoHash() + "/" + s.fileIdx() : s.url();
          if (key != null) out.putIfAbsent(key, s);
        }
      } catch (Exception e) {
        // that add-on contributes nothing
      }
    }
    return new ArrayList<>(out.values()).subList(0, Math.min(12, out.size()));
  }

  /** The TMDB-style category of a featurette title. */
  static String typeOf(String videoTitle) {
    String w = words(videoTitle);
    if (w.matches(".*\\b(bloopers?|gag reel|outtakes?)\\b.*")) return "Bloopers";
    if (w.matches(".*\\b(deleted scenes?|alternate ending)\\b.*")) return "Deleted Scenes";
    if (w.matches(".*\\b(behind the scenes|making of|the making|bts|b roll|on set|on the set|set visit|vfx breakdown|"
        + "production diary|video diary)\\b.*")) return "Behind the Scenes";
    return "Featurette";
  }

  /** YouTube queries for a production: "Title Year featurette", "Title behind the scenes". */
  static List<String> queries(String title, int year) {
    String t = title.trim();
    String ty = year > 0 ? t + " " + year : t;
    return List.of(ty + " featurette", t + " behind the scenes");
  }

  /** YouTube featurettes of {@code title}: verified (or unknown) uploaders, 20 s to 45 min, at most 16. */
  static List<MediaCatalog.TrailerItem> youtube(String title, int year) {
    Map<String, MediaCatalog.TrailerItem> out = new LinkedHashMap<>();
    if (title == null || title.isBlank()) return List.of();
    for (String q : queries(title, year)) {
      try {
        for (YouTube.VideoItem v : YouTube.search(q, YouTube.Kind.VIDEOS, 25).videos()) {
          if (v.live() || Boolean.FALSE.equals(v.verified())) continue;
          if (v.durationSec() > 0 && (v.durationSec() < 20 || v.durationSec() > 45 * 60)) continue;
          if (!isFeaturette(title, v.title()) || !ownEntry(title, year, v.title())) continue;
          // The same featurette re-uploaded (same title): once.
          if (out.values().stream().anyMatch(o -> words(o.title()).equals(words(v.title())))) continue;
          out.putIfAbsent(v.id(), new MediaCatalog.TrailerItem(v.id(), v.title(), typeOf(v.title()), true));
        }
      } catch (Exception e) {
        // that query contributes nothing
      }
      if (out.size() >= 16) break;
    }
    return new ArrayList<>(out.values()).subList(0, Math.min(16, out.size()));
  }

  /** Torrent-index releases of {@code title}'s extras / bonus material (only call when torrent search is on). */
  static List<StremioAddons.Stream> torrents(String title, int year) {
    Map<String, StremioAddons.Stream> out = new LinkedHashMap<>();
    if (title == null || title.isBlank()) return List.of();
    String t = title.replaceAll("[:'’]", "").trim();
    for (String q : List.of(t + " extras", t + " featurettes")) {
      for (StremioAddons.Stream s : TorrentSearch.search(q)) {
        String name = s.title() == null ? s.name() : s.title();
        if (name == null || !isExtrasTorrent(title, name) || NOT_VIDEO.matcher(name).find()) continue;
        if (!ownEntry(title, year, name)) continue; // a remake's or a sequel's extras
        // The same release under several hashes (re-seeds): once.
        String same = words(name);
        if (out.values().stream().anyMatch(o -> words(o.title() == null ? o.name() : o.title()).equals(same))) continue;
        out.putIfAbsent(s.infoHash(), s);
      }
    }
    return new ArrayList<>(out.values()).subList(0, Math.min(12, out.size()));
  }
}
