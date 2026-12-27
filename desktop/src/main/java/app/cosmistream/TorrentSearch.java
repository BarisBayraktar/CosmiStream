package app.cosmistream;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Optional public torrent-index search (Settings → Streaming): <a href="https://bitsearch.eu">Bitsearch</a> and
 * <a href="https://bt4gprx.com">BT4G</a> (its RSS feed, which isn't behind a browser challenge). Each provider is
 * isolated: a failing or changed site only drops its own results, never other sources. Results become ordinary
 * torrent rows of the source picker. Blocking; call off the EDT.
 */
final class TorrentSearch {
  static final String BITSEARCH = "https://bitsearch.eu/search?q=";
  static final String BT4G_RSS = "https://bt4gprx.com/search?page=rss&q=";
  private static final int MAX_PER_PROVIDER = 30;

  private TorrentSearch() {}

  /** "Title Year" for a movie, "Title S01E02" for an episode. */
  static String queryFor(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep) {
    String t = item.title() == null ? "" : item.title().replaceAll("[:'’]", "").trim();
    if (ep != null) return t + String.format(Locale.ROOT, " S%02dE%02d", ep.season(), ep.episode());
    return item.year() > 0 ? t + " " + item.year() : t;
  }

  /** Both providers' results, de-duplicated by info hash (first provider wins). */
  static List<StremioAddons.Stream> search(String query) {
    Map<String, StremioAddons.Stream> out = new LinkedHashMap<>();
    try {
      for (StremioAddons.Stream s : bitsearch(query)) if (!isProgramBait(s)) out.putIfAbsent(s.infoHash(), s);
    } catch (IOException | RuntimeException ex) {
      System.err.println("Bitsearch: " + ex.getMessage());
    }
    try {
      for (StremioAddons.Stream s : bt4g(query)) if (!isProgramBait(s)) out.putIfAbsent(s.infoHash(), s);
    } catch (IOException | RuntimeException ex) {
      System.err.println("BT4G: " + ex.getMessage());
    }
    return new ArrayList<>(out.values());
  }

  /** A program or installer posing as a film ("…720p-webrip-yts-mx - Downloader.exe", 780 KB): malware bait. */
  private static final Pattern PROGRAM_BAIT = Pattern.compile(
      "\\.(?:exe|scr|msi|bat|cmd|lnk|vbs|ps1|apk|jar|dmg|pkg|appimage)(?:\\s|$|[)\\]\"'])|\\bdownloader\\.",
      Pattern.CASE_INSENSITIVE);

  /** Torrent-search results that are programs, not videos, are dropped (BT4G and Bitsearch index such bait). */
  static boolean isProgramBait(StremioAddons.Stream s) {
    String text = (s.name() == null ? "" : s.name()) + "\n" + (s.title() == null ? "" : s.title());
    return PROGRAM_BAIT.matcher(text).find();
  }

  private static final Pattern BS_LINK = Pattern.compile("href=\"/download/torrent/([0-9A-Fa-f]{40})\\?title=([^\"]*)\"");
  private static final Pattern SIZE = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s?(GB|MB|KB|GiB|MiB|KiB)\\b");

  /** Bitsearch results page: each result has a {@code /download/torrent/<HASH>?title=...} link, seeders before it. */
  static List<StremioAddons.Stream> bitsearch(String query) throws IOException {
    String html = StremioAddons.fetchText(BITSEARCH + URLEncoder.encode(query, StandardCharsets.UTF_8));
    List<StremioAddons.Stream> out = new ArrayList<>();
    Matcher m = BS_LINK.matcher(html);
    int prevEnd = 0;
    while (m.find() && out.size() < MAX_PER_PROVIDER) {
      String block = html.substring(prevEnd, m.start());
      prevEnd = m.end();
      String title = htmlUnescape(m.group(2)).trim();
      // Seeder counts are filled in by the page's script (static HTML always says 0): leave them unknown.
      Integer seeders = null;
      String size = null;
      Matcher zm = SIZE.matcher(block.replaceAll("<[^>]+>", " "));
      while (zm.find()) size = zm.group(1) + " " + zm.group(2);
      out.add(stream("Bitsearch", m.group(1), title, seeders, size, List.of()));
    }
    return out;
  }

  private static final Pattern RSS_ITEM = Pattern.compile("(?s)<item>(.*?)</item>");
  private static final Pattern RSS_TITLE = Pattern.compile("(?s)<title>(.*?)</title>");
  private static final Pattern RSS_LINK = Pattern.compile("(?s)<link>(magnet:[^<]+)</link>");
  private static final Pattern RSS_DESC = Pattern.compile("(?s)<description>(.*?)</description>");
  private static final Pattern BTIH = Pattern.compile("(?i)xt=urn:btih:([0-9a-f]{40})");

  /** BT4G RSS: {@code <item><title>..</title><link>magnet:?...</link><description>size...</description></item>}. */
  static List<StremioAddons.Stream> bt4g(String query) throws IOException {
    String xml = StremioAddons.fetchText(BT4G_RSS + URLEncoder.encode(query, StandardCharsets.UTF_8));
    List<StremioAddons.Stream> out = new ArrayList<>();
    Matcher items = RSS_ITEM.matcher(xml);
    while (items.find() && out.size() < MAX_PER_PROVIDER) {
      String it = items.group(1);
      Matcher link = RSS_LINK.matcher(it);
      if (!link.find()) continue;
      String magnet = htmlUnescape(link.group(1));
      Matcher h = BTIH.matcher(magnet);
      if (!h.find()) continue;
      Matcher t = RSS_TITLE.matcher(it);
      String title = t.find() ? htmlUnescape(t.group(1).replace("<![CDATA[", "").replace("]]>", "")).trim() : h.group(1);
      String size = null;
      Matcher d = RSS_DESC.matcher(it);
      if (d.find()) {
        Matcher zm = SIZE.matcher(htmlUnescape(d.group(1)));
        if (zm.find()) size = zm.group(1) + " " + zm.group(2);
      }
      out.add(stream("BT4G", h.group(1), title, null, size, trackers(magnet)));
    }
    return out;
  }

  /**
   * Trackers of an untrusted magnet: only http(s) / udp announce URLs are kept, so a page can't make the torrent
   * engine fetch arbitrary URLs (web seeds, peer addresses and other parameters are dropped).
   */
  static List<String> trackers(String magnet) {
    List<String> out = new ArrayList<>();
    int q = magnet.indexOf('?');
    if (q < 0) return out;
    for (String p : magnet.substring(q + 1).split("&")) {
      if (!p.regionMatches(true, 0, "tr=", 0, 3)) continue;
      String tr;
      try {
        tr = URLDecoder.decode(p.substring(3), StandardCharsets.UTF_8).trim();
      } catch (IllegalArgumentException ex) {
        continue;
      }
      String low = tr.toLowerCase(Locale.ROOT);
      if (tr.chars().anyMatch(c -> c < 0x20)) continue;
      if (low.startsWith("udp://") || low.startsWith("http://") || low.startsWith("https://")) out.add("tracker:" + tr);
      if (out.size() >= 20) break;
    }
    return out;
  }

  /** A source-picker torrent row: the title line, then "👤 seeders  size" for the row's details. */
  private static StremioAddons.Stream stream(String source, String hash, String title, Integer seeders, String size,
                                             List<String> trackers) {
    StringBuilder t = new StringBuilder(title);
    StringBuilder info = new StringBuilder();
    if (seeders != null) info.append("👤 ").append(seeders);
    if (size != null) info.append(info.length() > 0 ? "  " : "").append(size);
    if (info.length() > 0) t.append('\n').append(info);
    return new StremioAddons.Stream(source, source, t.toString(), null, hash.toLowerCase(Locale.ROOT), null, trackers);
  }

  private static String htmlUnescape(String s) {
    return s.replace("&amp;", "&").replace("&#38;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">");
  }
}
