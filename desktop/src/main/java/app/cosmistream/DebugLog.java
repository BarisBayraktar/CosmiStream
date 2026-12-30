package app.cosmistream;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the last lines the app printed (stdout + stderr) in memory, for bug reports. Nothing is written to disk
 * or sent anywhere; {@link #recent} redacts secrets and personal details before the text leaves the app.
 */
final class DebugLog {
  private static final int MAX_LINES = 400;
  private static final ArrayDeque<String> LINES = new ArrayDeque<>();
  private static volatile boolean installed;

  private DebugLog() {}

  /** Tees System.out / System.err into the ring buffer (both keep printing to the terminal as before). */
  static synchronized void install() {
    if (installed) return;
    installed = true;
    System.setOut(new PrintStream(new Tee(System.out, ""), true, StandardCharsets.UTF_8));
    System.setErr(new PrintStream(new Tee(System.err, "E "), true, StandardCharsets.UTF_8));
  }

  private static void add(String line) {
    if (line.isBlank()) return;
    String stamp = java.time.LocalTime.now().withNano(0).toString();
    synchronized (LINES) {
      LINES.addLast(stamp + " " + line);
      while (LINES.size() > MAX_LINES) LINES.removeFirst();
    }
  }

  /** The last [maxLines] lines, redacted, at most [maxChars] characters (the newest lines are kept). */
  static String recent(int maxLines, int maxChars) {
    List<String> copy;
    synchronized (LINES) { copy = new ArrayList<>(LINES); }
    StringBuilder out = new StringBuilder();
    int used = 0;
    for (int i = copy.size() - 1; i >= 0 && used < maxLines; i--, used++) {
      String l = redact(copy.get(i));
      if (l.length() > 300) l = l.substring(0, 300) + "…";
      if (out.length() + l.length() + 1 > maxChars) break;
      out.insert(0, l + "\n");
    }
    return out.toString().stripTrailing();
  }

  private static final Pattern URL = Pattern.compile(
      "(?i)\\b([a-z][a-z0-9+.\\-]*://)([^\\s/?#@]*@)?([^\\s/?#]*)([^\\s?#]*)(\\?[^\\s#]*)?(#\\S*)?");
  private static final Pattern KV = Pattern.compile(
      "(?i)\\b(api[_-]?key|apikey|access[_-]?token|refresh[_-]?token|token|password|passwd|pass|pwd|secret|auth|key|sig|"
      + "signature|x-emby-token|x-mediabrowser-token|username|user|mac)=([\"']?)([^&\\s\"',;]+)");
  private static final Pattern AUTH = Pattern.compile(
      "(?i)\\b(authorization|x-emby-token|x-mediabrowser-token)(\\s*[:=]\\s*)(bearer\\s+|basic\\s+|mediabrowser\\s+)?([^\\s,;\"']+)");
  /** Secrets in JSON text (a parser's exception message quotes the server's whole answer). */
  private static final Pattern JSON = Pattern.compile(
      "(?i)\"(access_?token|refresh_?token|token|password|passwd|secret|client_secret|device_code|api_?key|mac)\"(\\s*:\\s*)\"[^\"]*(?:\"|$)");
  private static final Pattern BEARER = Pattern.compile("(?i)\\b(bearer)\\s+[A-Za-z0-9._~+/=-]{8,}");
  private static final Pattern MAC = Pattern.compile("(?i)\\b(?:[0-9a-f]{2}(?::|%3a)){5}[0-9a-f]{2}\\b");
  private static final Pattern MAGNET = Pattern.compile("(?i)magnet:\\?\\S+");
  private static final Pattern HASH = Pattern.compile("(?i)\\b[0-9a-f]{40}\\b");
  private static final Pattern IPV4 = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");

  /** URLs keep scheme, host and last path segment; tokens, magnets, info hashes, IPs and the home path are masked. */
  static String redact(String s) {
    Matcher m = URL.matcher(s);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String path = m.group(4) == null ? "" : m.group(4);
      String[] seg = java.util.Arrays.stream(path.split("/")).filter(x -> !x.isEmpty()).toArray(String[]::new);
      String shown = seg.length == 0 ? path : seg.length == 1 ? "/" + cut(seg[0]) : "/…/" + cut(seg[seg.length - 1]);
      String rep = m.group(1) + (m.group(2) != null ? "***@" : "") + m.group(3) + shown + (m.group(5) != null ? "?…" : "");
      m.appendReplacement(sb, Matcher.quoteReplacement(rep));
    }
    m.appendTail(sb);
    s = sb.toString();
    s = AUTH.matcher(s).replaceAll(r -> Matcher.quoteReplacement(r.group(1) + r.group(2)
        + (r.group(3) == null ? "" : r.group(3)) + "***"));
    s = KV.matcher(s).replaceAll(r -> Matcher.quoteReplacement(r.group(1) + "=" + r.group(2) + "***"));
    s = JSON.matcher(s).replaceAll(r -> Matcher.quoteReplacement("\"" + r.group(1) + "\"" + r.group(2) + "\"***\""));
    s = BEARER.matcher(s).replaceAll("$1 ***");
    s = MAC.matcher(s).replaceAll("<mac>");
    s = MAGNET.matcher(s).replaceAll("magnet:?…");
    s = HASH.matcher(s).replaceAll("<hash>");
    s = IPV4.matcher(s).replaceAll("<ip>");
    String home = System.getProperty("user.home");
    if (home != null && home.length() > 1) s = s.replace(home, "~");
    String user = System.getProperty("user.name");
    if (user != null && user.length() > 2) s = s.replace(user, "<user>");
    return s;
  }

  private static String cut(String s) { return s.length() > 48 ? s.substring(0, 48) : s; }

  /** Passes bytes through to [target] and collects complete lines for the ring buffer. */
  private static final class Tee extends OutputStream {
    private final PrintStream target;
    private final String prefix;
    private final java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();

    Tee(PrintStream target, String prefix) { this.target = target; this.prefix = prefix; }

    @Override public synchronized void write(int b) {
      target.write(b);
      if (b == '\n') flushLine(); else if (line.size() < 4000) line.write(b);
    }

    @Override public synchronized void write(byte[] b, int off, int len) {
      target.write(b, off, len);
      for (int i = off; i < off + len; i++) {
        if (b[i] == '\n') flushLine(); else if (line.size() < 4000) line.write(b[i]);
      }
    }

    @Override public void flush() { target.flush(); }

    private void flushLine() {
      String s = line.toString(StandardCharsets.UTF_8).replace("\r", "");
      line.reset();
      add(prefix + s);
    }
  }
}
