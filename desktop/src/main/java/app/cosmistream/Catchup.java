package app.cosmistream;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IPTV catch-up: watching a programme that already aired, on channels whose provider keeps an archive.
 *
 * Read from the M3U's attributes ({@code catchup} / {@code catchup-type}, {@code catchup-source},
 * {@code catchup-days} / {@code timeshift}), and set by Xtream Codes logins for archived channels
 * ({@code catchup="xc"}). Modes:
 * <ul>
 *   <li>{@code default}: {@code catchup-source} is the whole address (with placeholders);</li>
 *   <li>{@code append}: the live address followed by {@code catchup-source};</li>
 *   <li>{@code shift}: the live address with {@code utc} / {@code lutc} added;</li>
 *   <li>{@code flussonic}: {@code …/index.m3u8} becomes {@code …/archive-<start>-<duration>.m3u8};</li>
 *   <li>{@code xc}: Xtream's {@code /timeshift/<user>/<pass>/<minutes>/<YYYY-MM-DD:HH-MM>/<id>.ts}.</li>
 * </ul>
 * Placeholders: {@code {utc} {start} {timestamp}} (start, Unix seconds), {@code {utcend} {end}}, {@code {lutc} {now}},
 * {@code {duration}} (seconds), {@code {duration:60}} (minutes), {@code {offset}} (seconds ago), and
 * {@code {Y} {m} {d} {H} {M} {S}} of the start; the {@code ${…}} spellings work too.
 */
final class Catchup {
  private Catchup() {}

  record Info(String mode, String source, int days, String timeZone) {}

  /** Catch-up of each channel's live address (parsed playlists fill it). */
  private static final Map<String, Info> BY_URL = new ConcurrentHashMap<>();

  /** Notes the catch-up of the channel at {@code url} from its #EXTINF attributes, if it has any. */
  static void register(String url, Map<String, String> attrs) {
    String mode = attrs.getOrDefault("catchup", attrs.get("catchup-type"));
    String source = attrs.get("catchup-source");
    int days = parseDays(attrs.getOrDefault("catchup-days", attrs.get("timeshift")));
    if ((mode == null || mode.isBlank()) && source != null && !source.isBlank()) mode = "default";
    if (mode == null || mode.isBlank()) return;
    mode = mode.trim().toLowerCase(Locale.ROOT);
    if (mode.equals("fs")) mode = "flussonic";
    if (!mode.matches("default|append|shift|flussonic|xc")) return;
    BY_URL.put(url, new Info(mode, source == null ? "" : source.trim(), days > 0 ? days : 3, attrs.get("catchup-tz")));
  }

  static Info of(String liveUrl) { return liveUrl == null ? null : BY_URL.get(liveUrl); }

  private static int parseDays(String s) {
    if (s == null) return 0;
    try {
      return Math.max(0, Math.min(30, (int) Double.parseDouble(s.trim())));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  /** True when a programme that started at {@code startMs} is inside the channel's archive. */
  static boolean available(Info info, long startMs, long nowMs) {
    return info != null && startMs < nowMs && nowMs - startMs <= info.days() * 86_400_000L;
  }

  /** Xtream live addresses: {@code <base>/live/<user>/<pass>/<id>.ts}, or the short {@code <host>/<user>/<pass>/<id>}. */
  private static final Pattern XC_LIVE = Pattern.compile("^(https?://.+?)/live/([^/]+)/([^/]+)/(\\d+)(?:\\.\\w+)?$");
  private static final Pattern XC_SHORT = Pattern.compile("^(https?://[^/]+)/([^/]+)/([^/]+)/(\\d+)$");

  /** The address that plays the programme from {@code startMs} to {@code stopMs}, or null when it can't be made. */
  static String url(String liveUrl, Info info, long startMs, long stopMs, long nowMs) {
    if (info == null || liveUrl == null) return null;
    long start = startMs / 1000, end = Math.max(stopMs, startMs + 60_000) / 1000, now = nowMs / 1000;
    switch (info.mode()) {
      case "default":
        return info.source().isEmpty() ? fill(liveUrl, start, end, now, info) : fill(info.source(), start, end, now, info);
      case "append":
        return liveUrl + fill(info.source().isEmpty() ? "?utc={utc}&lutc={lutc}" : info.source(), start, end, now, info);
      case "shift":
        return liveUrl + (liveUrl.contains("?") ? "&" : "?") + "utc=" + start + "&lutc=" + now;
      case "flussonic": {
        int slash = liveUrl.lastIndexOf('/');
        if (slash < 0) return null;
        String file = liveUrl.substring(slash + 1);
        String ext = file.contains("mpegts") || file.endsWith(".ts") ? "ts" : "m3u8";
        return liveUrl.substring(0, slash) + "/archive-" + start + "-" + (end - start) + "." + ext;
      }
      case "xc": {
        Matcher m = XC_LIVE.matcher(liveUrl);
        if (!m.matches()) m = XC_SHORT.matcher(liveUrl);
        if (!m.matches()) return null;
        ZoneId zone = zone(info.timeZone());
        String when = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm").format(Instant.ofEpochSecond(start).atZone(zone));
        long minutes = Math.max(1, (end - start + 59) / 60);
        return m.group(1) + "/timeshift/" + m.group(2) + "/" + m.group(3) + "/" + minutes + "/" + when + "/" + m.group(4) + ".ts";
      }
      default:
        return null;
    }
  }

  private static ZoneId zone(String tz) {
    try {
      return tz == null || tz.isBlank() ? ZoneId.of("UTC") : ZoneId.of(tz.trim());
    } catch (RuntimeException e) {
      return ZoneId.of("UTC");
    }
  }

  private static String fill(String template, long start, long end, long now, Info info) {
    ZonedDateTime t = Instant.ofEpochSecond(start).atZone(zone(info.timeZone()));
    String s = template.replace("${", "{");
    s = s.replace("{utc}", Long.toString(start)).replace("{start}", Long.toString(start))
        .replace("{timestamp}", Long.toString(start))
        .replace("{utcend}", Long.toString(end)).replace("{end}", Long.toString(end))
        .replace("{lutc}", Long.toString(now)).replace("{now}", Long.toString(now))
        .replace("{duration:60}", Long.toString(Math.max(1, (end - start) / 60)))
        .replace("{duration}", Long.toString(end - start))
        .replace("{offset}", Long.toString(Math.max(0, now - start)))
        .replace("{Y}", String.format(Locale.ROOT, "%04d", t.getYear()))
        .replace("{m}", String.format(Locale.ROOT, "%02d", t.getMonthValue()))
        .replace("{d}", String.format(Locale.ROOT, "%02d", t.getDayOfMonth()))
        .replace("{H}", String.format(Locale.ROOT, "%02d", t.getHour()))
        .replace("{M}", String.format(Locale.ROOT, "%02d", t.getMinute()))
        .replace("{S}", String.format(Locale.ROOT, "%02d", t.getSecond()));
    return s;
  }
}
