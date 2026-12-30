package app.cosmistream.android.cs;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CloudStream {@code .cs3} plugins on Android, as the app sees them. Plugin code never runs in the app's process:
 * {@link #findLinks} hands the verified archive to {@link CsPluginService}, an isolated process with its own user
 * id (no access to the app's files, sign-ins or local servers) and no network except what {@link CsRelay} gives it.
 */
public final class CsEngine {
  public static final class Sub {
    public final String lang, url;

    Sub(String lang, String url) {
      this.lang = lang;
      this.url = url;
    }
  }

  public static final class Link {
    public final String name, source, url, referer, type, matchedTitle;
    public final Map<String, String> headers;
    public final int quality;
    public final List<Sub> subtitles;
    /** Shared by the links of one search; see {@link #torrentInfo}. */
    TorrentBudget torrents;

    Link(String name, String source, String url, String referer, Map<String, String> headers, int quality,
         String type, List<Sub> subtitles, String matchedTitle) {
      this.name = name;
      this.source = source;
      this.url = url;
      this.referer = referer;
      this.headers = headers;
      this.quality = quality;
      this.type = type;
      this.subtitles = subtitles;
      this.matchedTitle = matchedTitle;
    }

    public boolean isTorrent() {
      return "TORRENT".equals(type) || "MAGNET".equals(type) || url.regionMatches(true, 0, "magnet:", 0, 7);
    }

    /** "1080p" / "4K" / "" for the plugin's quality value. */
    public String qualityLabel() {
      int q = quality;
      if (q >= 2160) return "4K";
      if (q >= 1440) return "1440p";
      if (q >= 1080) return "1080p";
      if (q >= 720) return "720p";
      if (q >= 480) return "480p";
      if (q >= 360) return "360p";
      return q > 0 ? q + "p" : "";
    }

    /** mpv "Name: value" header lines other than User-Agent / Referer. */
    public List<String> extraHeaderLines() {
      List<String> out = new ArrayList<>();
      for (Map.Entry<String, String> h : headers.entrySet()) {
        String k = h.getKey();
        if (k == null || h.getValue() == null) continue;
        if (k.equalsIgnoreCase("user-agent") || k.equalsIgnoreCase("referer") || k.equalsIgnoreCase("referrer")) continue;
        out.add(k.trim() + ": " + h.getValue().replace("\n", " ").trim());
      }
      return out;
    }

    public String userAgent() {
      for (Map.Entry<String, String> h : headers.entrySet()) {
        if ("user-agent".equalsIgnoreCase(h.getKey())) return h.getValue();
      }
      return null;
    }

    public String effectiveReferer() {
      for (Map.Entry<String, String> h : headers.entrySet()) {
        if ("referer".equalsIgnoreCase(h.getKey()) || "referrer".equalsIgnoreCase(h.getKey())) return h.getValue();
      }
      return referer == null || referer.isEmpty() ? null : referer;
    }
  }

  private CsEngine() {}

  /**
   * The error of a search whose plugin the OS would not load: the app shows which setting it needs. A fixed marker,
   * so it crosses the plugin process's plain-string error unchanged.
   */
  public static final String DCL_MEMORY_BLOCKED = "cs-dcl-memory-blocked";

  /** GrapheneOS with "Dynamic code loading via memory" off: a SecurityException, without a message, on dex load. */
  static boolean refusedByOs(Throwable t) {
    for (int depth = 0; t != null && depth < 16; depth++, t = t.getCause()) {
      if (t instanceof SecurityException) return true;
    }
    return false;
  }

  /** A plugin chooses how many .torrent files get downloaded, one after another, on a search thread. */
  static final class TorrentBudget {
    static final int MAX_FILES = 40;
    static final long MAX_MS = 90_000;
    private static final long FILE_MS = 45_000;
    private int files;
    private long deadline;

    /** The time the next download may take, or 0 when this search gets no more. */
    synchronized long next(long nowMs) {
      if (files == 0) deadline = nowMs + MAX_MS;
      if (files >= MAX_FILES || nowMs >= deadline) return 0;
      files++;
      return Math.min(FILE_MS, deadline - nowMs);
    }
  }

  /** Blocking: the plugin's links for a movie, or for {@code season}/{@code episode} of a series. */
  public static List<Link> findLinks(Context ctx, CsRepos.Plugin p, List<String> titles, String year, boolean isSeries,
                                     Integer season, Integer episode) throws Exception {
    // In-memory DEX loading starts with Android 8; below it the only way was loading into the app's own process.
    File cs3 = new File(p.localPath);
    byte[] archive;
    try (InputStream in = new FileInputStream(cs3)) {
      archive = CsProtocol.readCapped(in, CsProtocol.MAX_PLUGIN_BYTES);
    }
    // Refuse a .cs3 whose bytes differ from what was downloaded at install time.
    String sha = CsRepos.verifyIntegrity(ctx, cs3, archive);
    CsProtocol.Request request = new CsProtocol.Request(sha, p.name, titles, year, isSeries, season, episode);
    List<Link> links = new ArrayList<>(CsSandbox.findLinks(ctx, archive, request));
    Collections.sort(links, (a, b) -> Integer.compare(b.quality, a.quality));
    TorrentBudget torrents = new TorrentBudget();
    for (Link l : links) l.torrents = torrents;
    return links;
  }

  // ---------- Torrents ----------

  private static final Pattern BTIH_RE = Pattern.compile("(?i)xt=urn:btih:([0-9a-f]{40}|[a-z2-7]{32})");

  /**
   * Blocking: {info hash, tracker…} for a magnet or {@code .torrent} link (the file is downloaded to read
   * its info hash), or null.
   */
  public static List<String> torrentInfo(Link l) {
    List<String> out = new ArrayList<>();
    String url = l.url.trim();
    if (url.regionMatches(true, 0, "magnet:", 0, 7)) {
      Matcher m = BTIH_RE.matcher(url);
      if (!m.find()) return null;
      out.add(m.group(1).length() == 32 ? base32ToHex(m.group(1)) : m.group(1).toLowerCase(Locale.ROOT));
      int q = url.indexOf('?');
      for (String part : (q < 0 ? "" : url.substring(q + 1)).split("&")) {
        int eq = part.indexOf('=');
        if (eq > 0 && part.substring(0, eq).equals("tr") && out.size() <= 20) {
          try {
            String tracker = java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8");
            if (CsProtocol.safeTracker(tracker)) out.add(tracker);
          } catch (Exception ignored) {}
        }
      }
      return out;
    }
    long ms = l.torrents == null ? 45_000 : l.torrents.next(System.nanoTime() / 1_000_000);
    if (ms <= 0) return null;
    try {
      byte[] b = CsPublicFetch.get(url, 8 * 1024 * 1024, ms);
      return parseTorrent(b);
    } catch (IOException e) {
      return null;
    }
  }

  static List<String> parseTorrent(byte[] b) {
    try {
      if (b.length < 2 || b[0] != 'd') return null;
      int[] pos = {1};
      String hash = null;
      LinkedHashSet<String> trackers = new LinkedHashSet<>();
      while (pos[0] < b.length && b[pos[0]] != 'e') {
        String key = new String(bencString(b, pos), StandardCharsets.UTF_8);
        int start = pos[0];
        if (key.equals("announce") && b[start] >= '0' && b[start] <= '9') {
          trackers.add(new String(bencString(b, pos), StandardCharsets.UTF_8));
          continue;
        }
        if (key.equals("announce-list") && b[start] == 'l') {
          pos[0]++;
          while (b[pos[0]] != 'e') {
            if (b[pos[0]] == 'l') {
              pos[0]++;
              while (b[pos[0]] != 'e') trackers.add(new String(bencString(b, pos), StandardCharsets.UTF_8));
              pos[0]++;
            } else {
              bencSkip(b, pos);
            }
          }
          pos[0]++;
          continue;
        }
        bencSkip(b, pos);
        if (key.equals("info")) {
          byte[] info = java.util.Arrays.copyOfRange(b, start, pos[0]);
          byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(info);
          StringBuilder hex = new StringBuilder();
          for (byte x : d) hex.append(String.format(Locale.ROOT, "%02x", x));
          hash = hex.toString();
        }
      }
      if (hash == null) return null;
      List<String> out = new ArrayList<>();
      out.add(hash);
      for (String t : trackers) if (out.size() <= 20 && CsProtocol.safeTracker(t)) out.add(t);
      return out;
    } catch (Exception | StackOverflowError e) {
      return null; // The file is whatever the plugin's link served.
    }
  }

  private static byte[] bencString(byte[] b, int[] pos) {
    int p = pos[0], colon = p;
    while (b[colon] != ':') colon++;
    int len = Integer.parseInt(new String(b, p, colon - p, StandardCharsets.US_ASCII));
    if (len < 0 || colon + 1 + len > b.length) throw new IllegalArgumentException("bad bencode string");
    pos[0] = colon + 1 + len;
    return java.util.Arrays.copyOfRange(b, colon + 1, colon + 1 + len);
  }

  private static void bencSkip(byte[] b, int[] pos) {
    byte c = b[pos[0]];
    if (c == 'i') {
      while (b[pos[0]] != 'e') pos[0]++;
      pos[0]++;
    } else if (c == 'l' || c == 'd') {
      pos[0]++;
      while (b[pos[0]] != 'e') bencSkip(b, pos);
      pos[0]++;
    } else if (c >= '0' && c <= '9') {
      bencString(b, pos);
    } else {
      throw new IllegalArgumentException("bad bencode");
    }
  }

  private static String base32ToHex(String b32) {
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    StringBuilder hex = new StringBuilder();
    long buffer = 0;
    int bits = 0;
    for (char c : b32.toUpperCase(Locale.ROOT).toCharArray()) {
      buffer = (buffer << 5) | alphabet.indexOf(c);
      bits += 5;
      while (bits >= 4) {
        bits -= 4;
        hex.append(Character.forDigit((int) ((buffer >> bits) & 0xF), 16));
      }
    }
    return hex.toString();
  }

}
