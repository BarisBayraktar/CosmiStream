package app.cosmistream;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Streaming XMLTV Electronic Program Guide (EPG) loader and query engine for Live TV.
 * Supports plain {@code .xml} and gzipped {@code .xml.gz} XMLTV feeds from HTTPS/HTTP URLs
 * or local files, with XXE-disabled StAX parsing and bounded decompression.
 */
final class XmltvEpg {
  /** Download cap for a (usually gzipped) guide; the whole download is buffered in memory. */
  static final int MAX_COMPRESSED_BYTES = 64 * 1024 * 1024;
  /** Cap on a local guide file (plain or gzipped). */
  static final long MAX_FILE_BYTES = 512L * 1024 * 1024;
  /**
   * Cap on uncompressed XML streamed through the parser. Guides are parsed as a stream and only programmes in a
   * rolling window are kept, so memory stays bounded; this only stops a gzip bomb from burning CPU forever.
   */
  static final long MAX_XML_BYTES = 2L * 1024 * 1024 * 1024;
  static final int MAX_PROGRAMMES = 250_000;
  private static final int MAX_TEXT_CHARS = 2_000;
  private static final Pattern M3U_TVG_URL_RE =
      Pattern.compile("(?i)(?:url-tvg|x-tvg-url|tvg-url)\\s*=\\s*\"([^\"]+)\"");
  private static final Pattern PREFIX_RE =
      Pattern.compile("(?i)^(?:[a-z]{2,3}\\s*[:|\\-/]\\s*|\\[[^\\]]+\\]\\s*)");
  private static final Pattern SUFFIX_RE =
      Pattern.compile("(?i)(?:\\s*(?:\\([^)]*\\)|\\[[^\\]]*\\]|\\b(?:hd|fhd|uhd|sd|4k|hevc|raw|backup|vip)\\b))+$");
  private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

  record EpgChannel(String id, List<String> displayNames, String iconUrl) {}

  record Programme(
      String channelId,
      long startMs,
      long stopMs,
      String title,
      String subTitle,
      String desc,
      String category
  ) {
    boolean isAiringAt(long nowMs) {
      return startMs <= nowMs && (stopMs > nowMs || (stopMs <= startMs && nowMs - startMs < 4 * 3600_000L));
    }

    int progressPercent(long nowMs) {
      if (stopMs <= startMs) return 0;
      long elapsed = Math.max(0L, Math.min(stopMs - startMs, nowMs - startMs));
      return (int) Math.round((elapsed * 100.0) / (stopMs - startMs));
    }
  }

  record NowNext(Programme now, Programme next, int progressPercent, String channelIcon) {
    boolean hasData() { return now != null || next != null; }
  }

  static final class Guide {
    static final Guide EMPTY = new Guide(Map.of(), Map.of(), Map.of(), 0);

    private final Map<String, EpgChannel> byId;
    private final Map<String, String> nameToId;
    private final Map<String, List<Programme>> programmesByChannel;
    private final int totalProgrammes;

    Guide(Map<String, EpgChannel> byId,
          Map<String, String> nameToId,
          Map<String, List<Programme>> programmesByChannel,
          int totalProgrammes) {
      this.byId = byId;
      this.nameToId = nameToId;
      this.programmesByChannel = programmesByChannel;
      this.totalProgrammes = totalProgrammes;
    }

    boolean isEmpty() { return programmesByChannel.isEmpty(); }
    int channelCount() { return Math.max(byId.size(), programmesByChannel.size()); }
    int programmeCount() { return totalProgrammes; }

    private record Asked(String tvgId, String tvgName, String channelName) {}
    /** The channels asked about and their id here, or "": lists ask again for each row at every repaint. */
    private final Map<Asked, String> resolved = new java.util.concurrent.ConcurrentHashMap<>();

    String resolveChannelId(String tvgId, String tvgName, String channelName) {
      String id = resolved.computeIfAbsent(new Asked(tvgId, tvgName, channelName), a -> {
        String found = findChannelId(tvgId, tvgName, channelName);
        return found == null ? "" : found;
      });
      return id.isEmpty() ? null : id;
    }

    private String findChannelId(String tvgId, String tvgName, String channelName) {
      if (tvgId != null && !tvgId.isBlank()) {
        String k = tvgId.trim().toLowerCase(Locale.ROOT);
        if (programmesByChannel.containsKey(k) || byId.containsKey(k)) return k;
        String normId = normalizeChannelKey(k);
        String hit = nameToId.get(normId);
        if (hit != null) return hit;
      }
      if (tvgName != null && !tvgName.isBlank()) {
        String hit = matchName(tvgName);
        if (hit != null) return hit;
      }
      if (channelName != null && !channelName.isBlank()) {
        return matchName(channelName);
      }
      return null;
    }

    private String matchName(String raw) {
      String exact = normalizeChannelKey(raw);
      if (exact.isEmpty()) return null;
      String hit = nameToId.get(exact);
      if (hit != null) return hit;
      String stripped = normalizeChannelKey(stripDecorators(raw));
      if (!stripped.isEmpty()) {
        hit = nameToId.get(stripped);
        if (hit != null) return hit;
      }
      return null;
    }

    String iconFor(String tvgId, String tvgName, String channelName) {
      String id = resolveChannelId(tvgId, tvgName, channelName);
      if (id == null) return null;
      EpgChannel ch = byId.get(id);
      return ch == null ? null : ch.iconUrl();
    }

    NowNext nowNext(String tvgId, String tvgName, String channelName, long nowMs) {
      String id = resolveChannelId(tvgId, tvgName, channelName);
      if (id == null) return null;
      List<Programme> list = programmesByChannel.get(id);
      EpgChannel ch = byId.get(id);
      String icon = ch == null ? null : ch.iconUrl();
      if (list == null || list.isEmpty()) return null;

      Programme now = null;
      Programme next = null;
      int idx = binarySearchStart(list, nowMs);
      for (int i = Math.max(0, idx - 2); i < list.size(); i++) {
        Programme p = list.get(i);
        if (p.isAiringAt(nowMs)) {
          now = p;
          if (i + 1 < list.size()) next = list.get(i + 1);
          break;
        }
        if (p.startMs() > nowMs) {
          next = p;
          break;
        }
      }
      if (now == null && next == null) return null;
      int pct = now == null ? 0 : now.progressPercent(nowMs);
      return new NowNext(now, next, pct, icon);
    }

    List<Programme> upcoming(String tvgId, String tvgName, String channelName, long nowMs, int limit) {
      String id = resolveChannelId(tvgId, tvgName, channelName);
      if (id == null) return List.of();
      List<Programme> list = programmesByChannel.get(id);
      if (list == null || list.isEmpty()) return List.of();
      List<Programme> out = new ArrayList<>(Math.min(limit, 16));
      int idx = binarySearchStart(list, nowMs);
      for (int i = Math.max(0, idx - 2); i < list.size() && out.size() < limit; i++) {
        Programme p = list.get(i);
        if (p.stopMs() > nowMs || p.isAiringAt(nowMs)) out.add(p);
      }
      return out;
    }

    /** Returns programmes intersecting [windowStartMs, windowEndMs] for the TV Guide timeline. */
    List<Programme> window(String tvgId, String tvgName, String channelName, long windowStartMs, long windowEndMs) {
      String id = resolveChannelId(tvgId, tvgName, channelName);
      if (id == null) return List.of();
      List<Programme> list = programmesByChannel.get(id);
      if (list == null || list.isEmpty()) return List.of();
      List<Programme> out = new ArrayList<>();
      int idx = binarySearchStart(list, windowStartMs);
      for (int i = Math.max(0, idx - 2); i < list.size(); i++) {
        Programme p = list.get(i);
        if (p.startMs() >= windowEndMs) break;
        long effectiveStop = p.stopMs() > p.startMs() ? p.stopMs() : p.startMs() + 30 * 60_000L;
        if (effectiveStop > windowStartMs) out.add(p);
      }
      return out;
    }

    private static int binarySearchStart(List<Programme> list, long targetMs) {
      int lo = 0;
      int hi = list.size() - 1;
      while (lo <= hi) {
        int mid = (lo + hi) >>> 1;
        long s = list.get(mid).startMs();
        if (s < targetMs) lo = mid + 1;
        else if (s > targetMs) hi = mid - 1;
        else return mid;
      }
      return lo;
    }
  }

  private XmltvEpg() {}

  /** Extracts any XMLTV EPG URLs declared in an M3U header's {@code url-tvg} / {@code x-tvg-url} attribute. */
  static List<String> extractM3uEpgUrls(String m3uText) {
    if (m3uText == null || m3uText.isBlank()) return List.of();
    Set<String> out = new LinkedHashSet<>();
    int limit = Math.min(m3uText.length(), 4096);
    String head = m3uText.substring(0, limit);
    Matcher m = M3U_TVG_URL_RE.matcher(head);
    while (m.find()) {
      for (String part : m.group(1).split("[,\\s]+")) {
        String u = part.trim();
        if (u.startsWith("https://") || u.startsWith("http://")) out.add(u);
      }
    }
    return new ArrayList<>(out);
  }

  static Guide fetchUrl(String url) throws IOException {
    if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
      throw new IOException("EPG URL must start with https:// or http://");
    }
    byte[] raw = StremioAddons.fetchBytes(
        url, "application/xml, text/xml, application/gzip, application/x-gzip, */*", MAX_COMPRESSED_BYTES);
    return parseBytes(raw);
  }

  static Guide readFile(Path file) throws IOException {
    if (file == null || !Files.isRegularFile(file)) throw new IOException("EPG file not found");
    if (Files.size(file) > MAX_FILE_BYTES) throw new IOException("EPG file is larger than 512 MB");
    try (InputStream in = new java.io.BufferedInputStream(Files.newInputStream(file))) {
      return parseStream(in);
    }
  }

  static Guide parseBytes(byte[] raw) throws IOException {
    if (raw == null || raw.length < 4) return Guide.EMPTY;
    return parseStream(new ByteArrayInputStream(raw));
  }

  /** Parses a plain or gzipped XMLTV stream without buffering the uncompressed XML. */
  static Guide parseStream(InputStream raw) throws IOException {
    InputStream in = raw.markSupported() ? raw : new java.io.BufferedInputStream(raw);
    in.mark(2);
    int b0 = in.read();
    int b1 = in.read();
    in.reset();
    if (b0 < 0 || b1 < 0) return Guide.EMPTY;
    InputStream xml = (b0 == 0x1F && b1 == 0x8B) ? new GZIPInputStream(in, 64 * 1024) : in;
    try (InputStream capped = new CappedInputStream(xml, MAX_XML_BYTES)) {
      return parseXml(capped);
    }
  }

  /** Fails once more than {@code max} bytes have been read. */
  private static final class CappedInputStream extends java.io.FilterInputStream {
    private final long max;
    private long total;

    CappedInputStream(InputStream in, long max) {
      super(in);
      this.max = max;
    }

    private void count(long n) throws IOException {
      if (n > 0 && (total += n) > max) throw new IOException("Uncompressed XMLTV guide exceeds 2 GB");
    }

    @Override
    public int read() throws IOException {
      int b = super.read();
      if (b >= 0) count(1);
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int n = super.read(b, off, len);
      count(n);
      return n;
    }

    @Override
    public long skip(long n) throws IOException {
      long k = super.skip(n);
      count(k);
      return k;
    }

    @Override
    public boolean markSupported() {
      return false;
    }
  }

  static Guide parseXml(InputStream in) throws IOException {
    XMLInputFactory factory = XMLInputFactory.newFactory();
    safeSetProp(factory, XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
    safeSetProp(factory, XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
    safeSetProp(factory, "javax.xml.stream.isReplacingEntityReferences", Boolean.FALSE);

    Map<String, EpgChannel> byId = new LinkedHashMap<>();
    Map<String, String> nameToId = new HashMap<>();
    Map<String, List<Programme>> programmes = new HashMap<>();
    int totalProgs = 0;

    // Keep programmes within a reasonable rolling window around now (-12h .. +72h) so massive 14-day guides stay fast
    long now = System.currentTimeMillis();
    long minKeepMs = now - 12L * 3600_000L;
    long maxKeepMs = now + 72L * 3600_000L;
    boolean anyInWindow = false;
    List<Programme> fallbackAll = new ArrayList<>();

    try {
      XMLStreamReader r = factory.createXMLStreamReader(in, StandardCharsets.UTF_8.name());
      String curChannelId = null;
      List<String> curNames = null;
      String curIcon = null;

      boolean inProg = false;
      String pChan = null;
      long pStart = 0;
      long pStop = 0;
      String pTitle = "";
      String pSub = "";
      String pDesc = "";
      String pCat = "";

      while (r.hasNext()) {
        int ev = r.next();
        if (ev == XMLStreamConstants.START_ELEMENT) {
          String tag = r.getLocalName();
          if ("channel".equalsIgnoreCase(tag)) {
            String rawId = attr(r, "id");
            if (rawId != null && !rawId.isBlank()) {
              curChannelId = rawId.trim().toLowerCase(Locale.ROOT);
              curNames = new ArrayList<>();
              curIcon = null;
            }
          } else if (curChannelId != null) {
            if ("display-name".equalsIgnoreCase(tag)) {
              String dn = readElementText(r);
              if (!dn.isBlank()) curNames.add(dn.trim());
            } else if ("icon".equalsIgnoreCase(tag) && curIcon == null) {
              String src = attr(r, "src");
              if (src != null && src.startsWith("https://")) curIcon = src.trim();
            }
          } else if ("programme".equalsIgnoreCase(tag) && totalProgs < MAX_PROGRAMMES) {
            String ch = attr(r, "channel");
            long start = parseXmltvTime(attr(r, "start"));
            long stop = parseXmltvTime(attr(r, "stop"));
            if (ch != null && !ch.isBlank() && start > 0) {
              inProg = true;
              pChan = ch.trim().toLowerCase(Locale.ROOT);
              pStart = start;
              pStop = stop > start ? stop : start + 30 * 60_000L;
              pTitle = "";
              pSub = "";
              pDesc = "";
              pCat = "";
            }
          } else if (inProg) {
            if ("title".equalsIgnoreCase(tag) && pTitle.isEmpty()) {
              pTitle = readElementText(r).trim();
            } else if ("sub-title".equalsIgnoreCase(tag) && pSub.isEmpty()) {
              pSub = readElementText(r).trim();
            } else if ("desc".equalsIgnoreCase(tag) && pDesc.isEmpty()) {
              pDesc = readElementText(r).trim();
            } else if ("category".equalsIgnoreCase(tag) && pCat.isEmpty()) {
              pCat = readElementText(r).trim();
            }
          }
        } else if (ev == XMLStreamConstants.END_ELEMENT) {
          String tag = r.getLocalName();
          if ("channel".equalsIgnoreCase(tag) && curChannelId != null) {
            EpgChannel ch = new EpgChannel(curChannelId, List.copyOf(curNames), curIcon);
            byId.putIfAbsent(curChannelId, ch);
            registerAliases(nameToId, curChannelId, curNames);
            curChannelId = null;
            curNames = null;
            curIcon = null;
          } else if ("programme".equalsIgnoreCase(tag) && inProg) {
            if (!pTitle.isEmpty()) {
              Programme p = new Programme(pChan, pStart, pStop, pTitle, pSub, pDesc, pCat);
              if (pStop >= minKeepMs && pStart <= maxKeepMs) {
                programmes.computeIfAbsent(pChan, k -> new ArrayList<>()).add(p);
                anyInWindow = true;
                totalProgs++;
              } else if (!anyInWindow && fallbackAll.size() < 20_000) {
                fallbackAll.add(p);
              }
            }
            inProg = false;
            pChan = null;
          }
        }
      }
      r.close();
    } catch (XMLStreamException ex) {
      throw new IOException("Invalid XMLTV guide: " + ex.getMessage(), ex);
    }

    // If a static/sample XMLTV file has dates outside today's window, keep them so inspection/tests still work.
    if (!anyInWindow && !fallbackAll.isEmpty()) {
      for (Programme p : fallbackAll) {
        programmes.computeIfAbsent(p.channelId(), k -> new ArrayList<>()).add(p);
        totalProgs++;
      }
    }

    for (List<Programme> list : programmes.values()) {
      list.sort(Comparator.comparingLong(Programme::startMs));
      totalProgs -= dropRepeats(list);
    }
    // Ensure channel IDs that only appeared in <programme> are also indexable by normalized key.
    for (String cid : programmes.keySet()) {
      String normId = normalizeChannelKey(cid);
      if (!normId.isEmpty()) nameToId.putIfAbsent(normId, cid);
    }
    return new Guide(Collections.unmodifiableMap(byId), Collections.unmodifiableMap(nameToId),
        Collections.unmodifiableMap(programmes), totalProgs);
  }

  /** Some guides list a programme twice, which made it its own "Next": one per start time stays (list sorted by it). */
  static int dropRepeats(List<Programme> list) {
    int before = list.size();
    long[] last = {Long.MIN_VALUE};
    list.removeIf(p -> {
      boolean again = p.startMs() == last[0];
      last[0] = p.startMs();
      return again;
    });
    return before - list.size();
  }

  private static void registerAliases(Map<String, String> nameToId, String id, List<String> names) {
    String nid = normalizeChannelKey(id);
    if (!nid.isEmpty()) nameToId.putIfAbsent(nid, id);
    String strippedId = normalizeChannelKey(stripDecorators(id.replace('.', ' ')));
    if (!strippedId.isEmpty()) nameToId.putIfAbsent(strippedId, id);
    for (String n : names) {
      String kn = normalizeChannelKey(n);
      if (!kn.isEmpty()) nameToId.putIfAbsent(kn, id);
      String ks = normalizeChannelKey(stripDecorators(n));
      if (!ks.isEmpty()) nameToId.putIfAbsent(ks, id);
    }
  }

  private static String readElementText(XMLStreamReader r) throws XMLStreamException {
    StringBuilder sb = new StringBuilder();
    while (r.hasNext()) {
      int ev = r.next();
      if (ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA) {
        // Cap each text field: one giant <desc> must not exhaust memory.
        int room = MAX_TEXT_CHARS - sb.length();
        if (room > 0) {
          String t = r.getText();
          sb.append(t, 0, Math.min(t.length(), room));
        }
      } else if (ev == XMLStreamConstants.END_ELEMENT) {
        break;
      }
    }
    return sb.toString();
  }

  private static String attr(XMLStreamReader r, String name) {
    for (int i = 0; i < r.getAttributeCount(); i++) {
      if (name.equalsIgnoreCase(r.getAttributeLocalName(i))) return r.getAttributeValue(i);
    }
    return null;
  }

  private static void safeSetProp(XMLInputFactory f, String key, Object val) {
    try { f.setProperty(key, val); } catch (IllegalArgumentException ignored) {}
  }

  /** Parses XMLTV timestamp formats such as {@code 20261223210000 +0300}, {@code 20261223180000 UTC}, or {@code 20261223180000}. */
  static long parseXmltvTime(String raw) {
    if (raw == null) return 0L;
    String s = raw.trim();
    if (s.length() < 12) return 0L;
    try {
      int year = Integer.parseInt(s.substring(0, 4));
      int month = Integer.parseInt(s.substring(4, 6));
      int day = Integer.parseInt(s.substring(6, 8));
      int hour = Integer.parseInt(s.substring(8, 10));
      int min = Integer.parseInt(s.substring(10, 12));
      int sec = s.length() >= 14 && Character.isDigit(s.charAt(12)) ? Integer.parseInt(s.substring(12, 14)) : 0;
      ZoneOffset offset = ZoneOffset.UTC;
      String rest = s.length() > 14 ? s.substring(14).trim() : "";
      if (rest.length() >= 5 && (rest.charAt(0) == '+' || rest.charAt(0) == '-')) {
        int sign = rest.charAt(0) == '-' ? -1 : 1;
        int oh = Integer.parseInt(rest.substring(1, 3));
        int om = Integer.parseInt(rest.substring(3, 5));
        offset = ZoneOffset.ofHoursMinutes(sign * oh, sign * om);
      }
      return ZonedDateTime.of(year, month, day, hour, min, sec, 0, offset).toInstant().toEpochMilli();
    } catch (RuntimeException ex) {
      return 0L;
    }
  }

  static String formatTime(long epochMs) {
    return TIME_FMT.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()));
  }

  static String formatTimeRange(Programme p) {
    if (p == null) return "";
    return formatTime(p.startMs()) + "\u2013" + formatTime(p.stopMs());
  }

  static String stripDecorators(String s) {
    if (s == null) return "";
    String t = PREFIX_RE.matcher(s.trim()).replaceFirst("");
    t = SUFFIX_RE.matcher(t).replaceFirst("");
    return t.trim();
  }

  static String normalizeChannelKey(String s) {
    if (s == null || s.isEmpty()) return "";
    String t = s.toLowerCase(Locale.ROOT)
        .replace('ı', 'i').replace('İ', 'i').replace('ğ', 'g').replace('ü', 'u')
        .replace('ş', 's').replace('ö', 'o').replace('ç', 'c');
    StringBuilder sb = new StringBuilder(t.length());
    for (int i = 0; i < t.length(); i++) {
      char c = t.charAt(i);
      if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) sb.append(c);
    }
    return sb.toString();
  }
}
