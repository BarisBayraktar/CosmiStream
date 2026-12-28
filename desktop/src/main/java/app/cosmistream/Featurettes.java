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

  /** Not about the production at all: music loops, ads, spots, promos, unboxings (TMDB lists some as featurettes). */
  private static final Pattern JUNK = Pattern.compile("\\b(lofi|lo fi|\\d+ hours?|hour|music video|theme|soundtrack|ost|"
      + "ad|ads|advert|advertisement|commercial|tv spot|spot|promo|sweepstakes|giveaway|unboxing|now available|"
      + "available now|own it|on digital|pre order|preorder|asmr|ambience|ambient|sleep|relax|facts|never knew|"
      + "didnt know|things you|secrets|top \\d+|\\d+ (?:things|facts|secrets|reasons|moments)|"
      // clickbait compilations
      + "hilarious|insane|shocking|wont believe|crazy|funniest|compilation|tried to|broke|hidden|exposed)\\b");

  /** Not about the production: a music loop, an ad, a spot, a promo. */
  static boolean isJunk(String videoTitle) { return JUNK.matcher(words(videoTitle)).find(); }

  /** Words that may follow a production's name in its own featurette's title. */
  private static final Set<String> NEXT_OK = Set.of("featurette", "featurettes", "behind", "making", "bts", "b", "on",
      "set", "vfx", "production", "video", "inside", "a", "special", "bonus", "deleted", "alternate", "bloopers",
      "blooper", "gag", "outtakes", "outtake", "official", "exclusive", "hd", "4k", "uhd", "imax", "blu", "bluray",
      "dvd", "digital", "movie", "film", "series", "season", "episode", "cast", "crew", "extras", "extra",
      "remastered", "edition", "collection", "trilogy", "quadrilogy", "saga", "complete", "the");

  /**
   * The production's name stands alone in the title: it doesn't run on into another title's ("Star Trek: The Next
   * Generation", "Star Trek Nemesis" are not "Star Trek"). After the name comes the end, a separator ("|", "-", "(",
   * quotes), a year, or a featurette / format word; after a colon only a featurette word.
   */
  static boolean standsAlone(String production, String title) {
    String want = words(production);
    if (want.isEmpty() || title == null) return false;
    String raw = deaccent(title.toLowerCase(Locale.ROOT)).replace("'", "").replace("’", "").replace("&", " and ");
    StringBuilder re = new StringBuilder("(?<![\\p{L}\\p{N}])");
    String[] ws = want.split(" ");
    for (int i = 0; i < ws.length; i++) re.append(i == 0 ? "" : "[^\\p{L}\\p{N}]+").append(Pattern.quote(ws[i]));
    re.append("(?![\\p{L}\\p{N}])");
    java.util.regex.Matcher m = Pattern.compile(re.toString()).matcher(raw);
    while (m.find()) {
      String after = raw.substring(m.end());
      String gap = after.replaceFirst("^[\\s]*", "");
      if (gap.isEmpty()) return true;
      char c = gap.charAt(0);
      boolean colon = c == ':';
      if (!colon && !Character.isLetterOrDigit(c)) return true; // "|", "-", "(", quotes: the name ends here
      String rest = words(colon ? gap.substring(1) : gap);
      String next = rest.isEmpty() ? "" : rest.split(" ")[0];
      if (next.isEmpty()) return true;
      if (next.matches("(19|20)\\d{2}")) return true;
      if (colon ? KEY.matcher(rest).lookingAt() : NEXT_OK.contains(next) && (!next.equals("the") || rest.startsWith("the making"))) return true;
    }
    return false;
  }

  private static String deaccent(String s) {
    return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
  }

  /** Right after a film's name: a sequel or another entry ("The Matrix Revolutions", "Alien 3"), not this film. */
  private static final Pattern SEQUEL = Pattern.compile("^(part|chapter|ii|iii|iv|v|vi|[2-9]|reloaded|revolutions|"
      + "resurrections|returns|rises|reborn|origins|resurrection|awakens|again|beyond|covenant|romulus|prometheus)\\b");

  /** Not a video: a book, music, an archive or a program that happens to share the name. */
  private static final Pattern NOT_VIDEO = Pattern.compile("(?i)\\.(pdf|epub|mobi|azw3|cbr|cbz|mp3|flac|m4a|zip|rar|7z|iso|exe)\\b|"
      + "\\b(ebook|audiobook|soundtrack|ost|flac|comics?|tpbs?|graphic novels?|issues|magazines?|games?|pc|ps[2-5]|xbox)\\b|"
      // a release under a site's name ("www.UIndex.org - …"): re-posted spam
      + "^\\W*www\\.|^\\W*[a-z0-9-]+\\.(?:org|com|net|to|cc|io|me|info)\\b|"
      // comic issues: "(001-017+Extras)", "(01 - 06 + Extras)", "(digital) (Minutemen-…)"
      + "\\(\\s*\\d{1,3}\\s*[-–]\\s*\\d{1,3}\\b|\\(digital\\)|\\b(minutemen|zone-empire|empire-zone|dcp|son of ultron)\\b");

  private static final Pattern SIZE = Pattern.compile("(?i)(\\d+(?:[.,]\\d+)?)\\s?(KB|KiB|MB|MiB|GB|GiB|TB)\\b");

  /** A release's size in MB from its text ("2.55 GB", "149.94 KB"), or -1 when it names none. */
  static double sizeMb(String text) {
    if (text == null) return -1;
    java.util.regex.Matcher m = SIZE.matcher(text);
    double mb = -1;
    while (m.find()) { // the last size named (the release's, after any in its name)
      double v = Double.parseDouble(m.group(1).replace(',', '.'));
      String u = m.group(2).toUpperCase(Locale.ROOT);
      mb = u.startsWith("K") ? v / 1024 : u.startsWith("M") ? v : u.startsWith("G") ? v * 1024 : v * 1024 * 1024;
    }
    return mb;
  }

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
  private static final Pattern TORRENT_KEY = Pattern.compile("\\b(extras|featurettes?|special features|"
      + "bonus (?:features?|disc|discs|dvd|br|bluray|blu ray|content|material)|"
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
    return TORRENT_KEY.matcher(w).find() && !NOT.matcher(w).find() && !NOT_VIDEO.matcher(w).find();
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

  /** Answers of this session (each costs two YouTube searches), the 48 latest titles. */
  private static final Map<String, List<MediaCatalog.TrailerItem>> YT_CACHE = java.util.Collections.synchronizedMap(
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, List<MediaCatalog.TrailerItem>> e) { return size() > 48; }
      });
  private static final Map<String, List<StremioAddons.Stream>> TORRENT_CACHE = java.util.Collections.synchronizedMap(
      new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, List<StremioAddons.Stream>> e) { return size() > 48; }
      });

  /** YouTube featurettes of {@code title}: verified (or unknown) uploaders, 20 s to 45 min, at most 16 (cached). */
  static List<MediaCatalog.TrailerItem> youtube(String title, int year) { return youtube(title, year, true); }

  /**
   * {@code strict} (a production's page): the name must stand alone ({@link #standsAlone}); a franchise's page
   * takes every title naming it.
   */
  static List<MediaCatalog.TrailerItem> youtube(String title, int year, boolean strict) {
    if (title == null || title.isBlank()) return List.of();
    String key = words(title) + "|" + year + "|" + strict;
    List<MediaCatalog.TrailerItem> hit = YT_CACHE.get(key);
    if (hit != null) return hit;
    List<MediaCatalog.TrailerItem> found = searchYouTube(title, year, strict);
    YT_CACHE.put(key, found);
    return found;
  }

  private static List<MediaCatalog.TrailerItem> searchYouTube(String title, int year, boolean strict) {
    Map<String, MediaCatalog.TrailerItem> out = new LinkedHashMap<>();
    for (String q : queries(title, year)) {
      try {
        for (YouTube.VideoItem v : YouTube.search(q, YouTube.Kind.VIDEOS, 25).videos()) {
          if (v.live() || Boolean.FALSE.equals(v.verified())) continue;
          if (v.durationSec() > 0 && (v.durationSec() < 20 || v.durationSec() > 45 * 60)) continue;
          if (!isFeaturette(title, v.title()) || !ownEntry(title, year, v.title()) || isJunk(v.title())) continue;
          if (strict && !standsAlone(title, v.title())) continue;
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

  /** Torrent-index releases of {@code title}'s extras / bonus material (only call when torrent search is on; cached). */
  static List<StremioAddons.Stream> torrents(String title, int year) {
    if (title == null || title.isBlank()) return List.of();
    String key = words(title) + "|" + year;
    List<StremioAddons.Stream> hit = TORRENT_CACHE.get(key);
    if (hit != null) return hit;
    List<StremioAddons.Stream> found = searchTorrents(title, year);
    TORRENT_CACHE.put(key, found);
    return found;
  }

  private static List<StremioAddons.Stream> searchTorrents(String title, int year) {
    Map<String, StremioAddons.Stream> out = new LinkedHashMap<>();
    String t = title.replaceAll("[:'’]", "").trim();
    for (String q : List.of(t + " extras", t + " featurettes")) {
      for (StremioAddons.Stream s : TorrentSearch.search(q)) {
        String name = s.title() == null ? s.name() : s.title();
        if (name == null || !isExtrasTorrent(title, name) || NOT_VIDEO.matcher(name).find()) continue;
        double mb = sizeMb(name);
        if (mb >= 0 && mb < 10) continue; // a few KB / MB: a text file or pictures, not video extras
        if (!ownEntry(title, year, name)) continue; // a remake's or a sequel's extras
        // A film's extras name its year (a pack's span starting there counts), and its name stands alone.
        if (year > 0 && !java.util.regex.Pattern.compile("\\b" + year + "\\b").matcher(name).find()) continue;
        if (!standsAlone(title, name)) continue;
        // The same release under several hashes (re-seeds): once.
        String same = words(name);
        if (out.values().stream().anyMatch(o -> words(o.title() == null ? o.name() : o.title()).equals(same))) continue;
        out.putIfAbsent(s.infoHash(), s);
      }
    }
    return new ArrayList<>(out.values()).subList(0, Math.min(12, out.size()));
  }
}
