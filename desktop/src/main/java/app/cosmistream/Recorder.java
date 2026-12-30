package app.cosmistream;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Live TV recording: a channel (or a catch-up programme) saved to a file, from a start time to a stop time. Plain
 * streams (MPEG-TS over HTTP) are copied as they come; HLS is followed playlist by playlist (the best variant of a
 * master playlist, AES-128 segments decrypted, fMP4 with its init section), so the file plays in any player. A
 * scheduled recording waits for its start; recordings live while the app runs.
 */
final class Recorder {
  private Recorder() {}

  enum State { WAITING, RECORDING, DONE, FAILED, CANCELLED }

  /** Makes the address to record when the recording starts (Stalker addresses are short-lived). */
  interface Source { String url() throws IOException; }

  static final class Job {
    final String title;
    final long startAtMs, stopAtMs;
    final Path folder;
    volatile State state = State.WAITING;
    volatile long bytes;
    volatile Path file;
    volatile String error;
    volatile Thread thread;
    volatile boolean mp4;

    Job(String title, Path folder, long startAtMs, long stopAtMs) {
      this.title = title;
      this.folder = folder;
      this.startAtMs = startAtMs;
      this.stopAtMs = stopAtMs;
    }

    boolean active() { return state == State.WAITING || state == State.RECORDING; }

    void cancel() {
      if (!active()) return;
      state = State.CANCELLED;
      Thread t = thread;
      if (t != null) t.interrupt();
    }
  }

  static final List<Job> JOBS = new CopyOnWriteArrayList<>();

  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
      .followRedirects(HttpClient.Redirect.NORMAL).build();

  /** Starts (or schedules) a recording; {@code done} runs on the recording's thread when it ends. */
  static Job start(String title, Source source, Map<String, String> headers, Path folder, long startAtMs, long stopAtMs,
                   Consumer<Job> done) {
    Job job = new Job(title, folder, startAtMs, stopAtMs);
    JOBS.add(job);
    Thread t = new Thread(() -> {
      try {
        long wait = startAtMs - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(wait);
        if (job.state == State.CANCELLED) return;
        job.state = State.RECORDING;
        record(job, source.url(), headers);
        if (job.state == State.RECORDING) job.state = job.bytes > 0 ? State.DONE : State.FAILED;
        if (job.state == State.FAILED && job.error == null) job.error = "Nothing was received";
      } catch (InterruptedException e) {
        if (job.state != State.CANCELLED) job.state = State.FAILED;
      } catch (IOException | RuntimeException e) {
        if (job.state != State.CANCELLED) {
          job.error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
          job.state = State.FAILED; // cut short: what was received is still kept
        }
      } finally {
        finish(job);
        if (done != null) done.accept(job);
      }
    }, "cosmistream-record");
    t.setDaemon(true);
    job.thread = t;
    t.start();
    return job;
  }

  /** A file name from the title and start time, without characters file systems refuse. */
  static String fileName(String title, long startMs) {
    String safe = title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim();
    if (safe.length() > 90) safe = safe.substring(0, 90).trim();
    String when = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm")
        .format(java.time.Instant.ofEpochMilli(startMs).atZone(java.time.ZoneId.systemDefault()));
    return (safe.isEmpty() ? "Recording" : safe) + " " + when;
  }

  /** Creates an empty .part file of its own: another recording's (or a leftover) is never overwritten. */
  static Path partFile(Job job) throws IOException {
    Files.createDirectories(job.folder);
    String name = fileName(job.title, Math.max(job.startAtMs, System.currentTimeMillis()));
    for (int i = 1; ; i++) {
      Path p = job.folder.resolve(name + (i == 1 ? "" : " (" + i + ")") + ".part");
      try {
        Files.createFile(p);
        job.file = p;
        return p;
      } catch (java.nio.file.FileAlreadyExistsException taken) {
        // try the next number
      }
    }
  }

  /** Renames the .part file: .mp4 for fMP4 HLS, else .ts; removes it when nothing was written. */
  private static void finish(Job job) {
    Path p = job.file;
    if (p == null || !p.toString().endsWith(".part")) return;
    try {
      if (job.bytes == 0) {
        Files.deleteIfExists(p);
        job.file = null;
        return;
      }
      String base = p.getFileName().toString();
      base = base.substring(0, base.length() - ".part".length());
      String ext = job.mp4 ? ".mp4" : ".ts";
      Path out = p.resolveSibling(base + ext);
      for (int i = 2; Files.exists(out); i++) out = p.resolveSibling(base + " (" + i + ")" + ext);
      Files.move(p, out, StandardCopyOption.ATOMIC_MOVE);
      job.file = out;
    } catch (IOException ignored) {
      // Keep the .part file; it still plays.
    }
  }

  private static HttpRequest.Builder req(String url, Map<String, String> headers) {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET();
    if (headers != null) headers.forEach((k, v) -> {
      if (v != null && !v.isBlank()) b.header(k, v);
    });
    if (headers == null || headers.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("User-Agent"))) {
      b.header("User-Agent", "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION);
    }
    return b;
  }

  /** Failures in a row (about five minutes of them) before a recording is given up. */
  private static final int MAX_FAILURES = 30;
  /** How long a stream may stay silent before the connection is taken for dead. */
  static long stallMs = 30_000;
  private static final int MAX_PLAYLIST_BYTES = 16 * 1024 * 1024;
  private static final int MAX_SEGMENT_BYTES = 256 * 1024 * 1024;

  private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
    Thread t = new Thread(r, "cosmistream-record-watchdog");
    t.setDaemon(true);
    return t;
  });

  /** Closes itself when the stream goes quiet or the recording is over, which wakes the thread blocked reading it. */
  private static final class Watched extends FilterInputStream {
    private volatile long lastData = System.currentTimeMillis();
    private final ScheduledFuture<?> check;

    Watched(InputStream in, long stopAtMs) {
      super(in);
      long every = Math.max(50, Math.min(1000, stallMs / 4));
      check = WATCHDOG.scheduleWithFixedDelay(() -> {
        long now = System.currentTimeMillis();
        if (now < stopAtMs && now - lastData < stallMs) return;
        try {
          close();
        } catch (IOException ignored) {
          // already gone
        }
      }, every, every, TimeUnit.MILLISECONDS);
    }

    @Override public int read(byte[] b, int off, int len) throws IOException {
      int n = super.read(b, off, len);
      lastData = System.currentTimeMillis();
      return n;
    }

    @Override public void close() throws IOException {
      check.cancel(false);
      super.close();
    }
  }

  /** The file couldn't be written: unlike a network failure, trying again doesn't help. */
  private static final class WriteFailed extends IOException {
    WriteFailed(IOException cause) { super(cause.getMessage(), cause); }
  }

  /** The server says this file isn't there (any more): after a few tries the recording goes on without it. */
  private static final class Refused extends IOException {
    Refused(String message) { super(message); }
  }

  private static void write(Job job, OutputStream out, byte[] b, int len) throws WriteFailed {
    try {
      out.write(b, 0, len);
    } catch (IOException e) {
      throw new WriteFailed(e);
    }
    job.bytes += len;
  }

  private static boolean running(Job job) {
    return job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs;
  }

  private static HttpResponse<InputStream> open(String url, Map<String, String> headers)
      throws IOException, InterruptedException {
    return HTTP.send(req(url, headers).build(), HttpResponse.BodyHandlers.ofInputStream());
  }

  private static void record(Job job, String url, Map<String, String> headers) throws IOException, InterruptedException {
    // Peek: an HLS playlist, or the stream itself?
    boolean hls = url.toLowerCase(Locale.ROOT).contains(".m3u8");
    if (!hls) {
      HttpResponse<InputStream> r = open(url, headers);
      if (r.statusCode() / 100 != 2) {
        r.body().close();
        throw new IOException("The stream answered HTTP " + r.statusCode());
      }
      String type = r.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
      InputStream in = new Watched(r.body(), job.stopAtMs);
      byte[] head = in.readNBytes(7);
      if (type.contains("mpegurl") || new String(head, StandardCharsets.ISO_8859_1).startsWith("#EXTM3U")) {
        in.close();
      } else {
        recordStream(job, url, headers, in, head);
        return;
      }
    }
    recordHls(job, url, headers);
  }

  /** Copies a plain stream, reconnecting (and appending) until the stop time. */
  private static void recordStream(Job job, String url, Map<String, String> headers, InputStream in, byte[] head)
      throws IOException, InterruptedException {
    try (OutputStream out = Files.newOutputStream(partFile(job))) {
      write(job, out, head, head.length);
      int failures = 0;
      String problem = null;
      while (true) {
        long before = job.bytes;
        if (in != null) {
          try (InputStream stream = in) {
            copyUntilStop(job, stream, out);
          } catch (WriteFailed e) {
            throw e;
          } catch (IOException e) {
            problem = e.getMessage();
          }
          in = null;
        }
        if (!running(job)) return;
        failures = job.bytes > before ? 0 : failures + 1;
        if (failures >= MAX_FAILURES) throw new IOException(problem != null ? problem : "Nothing was received");
        Thread.sleep(Math.max(2000, Math.min(10_000, 2000L * failures)));
        if (!running(job)) return;
        try {
          HttpResponse<InputStream> again = open(url, headers);
          if (again.statusCode() / 100 == 2) {
            in = new Watched(again.body(), job.stopAtMs);
          } else {
            again.body().close();
            problem = "The stream answered HTTP " + again.statusCode();
          }
        } catch (IOException e) {
          problem = e.getMessage();
        }
      }
    }
  }

  private static void copyUntilStop(Job job, InputStream in, OutputStream out) throws IOException {
    byte[] buf = new byte[64 * 1024];
    int n;
    while (running(job) && (n = in.read(buf)) > 0) write(job, out, buf, n);
  }

  private static String text(String url, Map<String, String> headers) throws IOException, InterruptedException {
    HttpResponse<byte[]> r = HttpBodies.bytes(HTTP, req(url, headers).build(), MAX_PLAYLIST_BYTES, Duration.ofSeconds(45));
    if (r.statusCode() / 100 != 2) throw new IOException("The playlist answered HTTP " + r.statusCode());
    return new String(r.body(), StandardCharsets.UTF_8);
  }

  private static byte[] bytes(String url, Map<String, String> headers) throws IOException, InterruptedException {
    return bytes(url, headers, null);
  }

  /** A segment, or with {@code range} only those bytes of the file. */
  private static byte[] bytes(String url, Map<String, String> headers, Range range) throws IOException, InterruptedException {
    HttpRequest.Builder b = req(url, headers);
    if (range != null) b.header("Range", "bytes=" + range.from() + "-" + (range.from() + range.length() - 1));
    HttpResponse<byte[]> r = HttpBodies.bytes(HTTP, b.build(), MAX_SEGMENT_BYTES, Duration.ofSeconds(120));
    if (r.statusCode() / 100 == 4 && r.statusCode() != 429) throw new Refused("A segment answered HTTP " + r.statusCode());
    if (r.statusCode() / 100 != 2) throw new IOException("A segment answered HTTP " + r.statusCode());
    byte[] body = r.body();
    if (range == null) return body;
    // A server that ignores Range sends the whole file: cut the part out.
    long from = r.statusCode() == 206 ? 0 : range.from();
    if (from + range.length() > body.length) throw new IOException("A segment answered HTTP " + r.statusCode());
    return Arrays.copyOfRange(body, (int) from, (int) (from + range.length()));
  }

  private static final Pattern BANDWIDTH = Pattern.compile("BANDWIDTH=(\\d+)");
  private static final Pattern ATTR_URI = Pattern.compile("URI=\"([^\"]+)\"");
  private static final Pattern ATTR_IV = Pattern.compile("IV=0[xX]([0-9a-fA-F]+)");
  private static final Pattern METHOD = Pattern.compile("METHOD=([A-Z0-9-]+)");

  /** A part of a file (#EXT-X-BYTERANGE). */
  record Range(long length, long from) {}

  /** One media segment of a playlist, with what it needs to be decoded. */
  record Segment(long seq, String url, String keyUrl, byte[] iv, String mapUrl, Range range, Range mapRange) {}

  private static final Pattern AUDIO_GROUP = Pattern.compile("[:,]AUDIO=\"([^\"]*)\"");
  private static final Pattern GROUP_ID = Pattern.compile("GROUP-ID=\"([^\"]*)\"");
  private static final Pattern BYTERANGE = Pattern.compile("(\\d+)(?:@(\\d+))?");

  /**
   * The variant with the highest bandwidth of a master playlist, or null for a media playlist. Variants whose sound is
   * a playlist of its own are passed over (it would be recorded silent); if there is no other, it is refused.
   */
  static String bestVariant(String base, String playlist) {
    String[] lines = playlist.split("\r?\n");
    Set<String> apart = new HashSet<>(), muxed = new HashSet<>();
    for (String line : lines) {
      if (!line.startsWith("#EXT-X-MEDIA:") || !line.contains("TYPE=AUDIO")) continue;
      Matcher g = GROUP_ID.matcher(line);
      if (g.find()) (ATTR_URI.matcher(line).find() ? apart : muxed).add(g.group(1));
    }
    apart.removeAll(muxed);
    String best = null;
    long bestBw = -1;
    boolean bestPicture = false, silentPicture = false;
    for (int i = 0; i < lines.length; i++) {
      if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue;
      Matcher m = BANDWIDTH.matcher(lines[i]);
      long bw = m.find() ? Long.parseLong(m.group(1)) : 0;
      Matcher a = AUDIO_GROUP.matcher(lines[i]);
      boolean silent = a.find() && apart.contains(a.group(1));
      boolean picture = lines[i].contains("RESOLUTION=");
      for (int j = i + 1; j < lines.length; j++) {
        String u = lines[j].trim();
        if (u.isEmpty() || u.startsWith("#")) continue;
        if (silent) silentPicture |= picture;
        else if (bw > bestBw) { bestBw = bw; best = resolve(base, u); bestPicture = picture; }
        break;
      }
    }
    // Falling back to an audio-only variant would lose the picture instead of the sound.
    if (!apart.isEmpty() && (best == null || silentPicture && !bestPicture)
        && playlist.contains("#EXT-X-STREAM-INF")) {
      throw new IllegalStateException("This channel's stream can't be recorded");
    }
    return best;
  }

  private static Range range(String value, long next) {
    Matcher m = BYTERANGE.matcher(value);
    if (!m.find()) return null;
    return new Range(Long.parseLong(m.group(1)), m.group(2) == null ? next : Long.parseLong(m.group(2)));
  }

  /** The segments of a media playlist, numbered by media sequence. */
  static List<Segment> segments(String base, String playlist) {
    List<Segment> out = new ArrayList<>();
    long seq = 0;
    String keyUrl = null, map = null;
    byte[] iv = null;
    Range mapRange = null;
    String byteRange = null;
    long nextByte = 0; // where a range without "@" starts: after the previous one
    for (String raw : playlist.split("\r?\n")) {
      String line = raw.trim();
      if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
        try { seq = Long.parseLong(line.substring(22).trim()); } catch (NumberFormatException ignored) {}
      } else if (line.startsWith("#EXT-X-KEY:")) {
        Matcher mm = METHOD.matcher(line);
        String method = mm.find() ? mm.group(1) : "NONE";
        if (method.equals("NONE")) { keyUrl = null; iv = null; }
        else if (method.equals("AES-128")) {
          Matcher u = ATTR_URI.matcher(line);
          keyUrl = u.find() ? resolve(base, u.group(1)) : null;
          Matcher v = ATTR_IV.matcher(line);
          iv = v.find() ? hex(v.group(1)) : null;
        } else {
          throw new IllegalStateException("This channel's stream is DRM-protected (" + method + ") and can't be recorded");
        }
      } else if (line.startsWith("#EXT-X-MAP:")) {
        Matcher u = ATTR_URI.matcher(line);
        map = u.find() ? resolve(base, u.group(1)) : null;
        int at = line.indexOf("BYTERANGE=\"");
        mapRange = at < 0 ? null : range(line.substring(at + 11), 0);
      } else if (line.startsWith("#EXT-X-BYTERANGE:")) {
        byteRange = line.substring(17);
      } else if (!line.isEmpty() && !line.startsWith("#")) {
        Range range = byteRange == null ? null : range(byteRange, nextByte);
        nextByte = range == null ? 0 : range.from() + range.length();
        byteRange = null;
        out.add(new Segment(seq++, resolve(base, line), keyUrl, iv, map, range, mapRange));
      }
    }
    return out;
  }

  private static void recordHls(Job job, String url, Map<String, String> headers) throws IOException, InterruptedException {
    String media = url;
    String first = text(url, headers);
    String variant = bestVariant(url, first);
    if (variant != null) media = variant;
    Set<Long> seen = new HashSet<>();
    Map<String, byte[]> keys = new java.util.HashMap<>();
    String writtenMap = null;
    int failures = 0, refused = 0;
    try (OutputStream out = Files.newOutputStream(partFile(job))) {
      String playlist = variant == null ? first : null;
      while (running(job)) {
        try {
          if (playlist == null) playlist = text(media, headers);
          List<Segment> segs = segments(media, playlist);
          for (Segment s : segs) {
            if (!running(job)) break;
            if (seen.contains(s.seq())) continue;
            String map = s.mapUrl() == null ? null : s.mapUrl() + "|" + s.mapRange();
            if (map != null && !map.equals(writtenMap)) {
              byte[] init = bytes(s.mapUrl(), headers, s.mapRange());
              write(job, out, init, init.length);
              writtenMap = map;
              job.mp4 = true;
            }
            byte[] data;
            try {
              data = bytes(s.url(), headers, s.range());
            } catch (Refused e) {
              if (++refused >= 3) {
                seen.add(s.seq());
                refused = 0;
              }
              throw e;
            }
            if (s.keyUrl() != null) {
              byte[] key = keys.get(s.keyUrl());
              if (key == null) { key = bytes(s.keyUrl(), headers); keys.put(s.keyUrl(), key); }
              data = decrypt(data, key, s.iv() != null ? s.iv() : seqIv(s.seq()));
            }
            write(job, out, data, data.length);
            seen.add(s.seq()); // only now: a segment that failed is fetched again
            failures = 0;
            refused = 0;
          }
          failures = 0;
          if (playlist.contains("#EXT-X-ENDLIST")) return;
          Thread.sleep(Math.max(1000, targetDuration(playlist) * 500L));
        } catch (WriteFailed e) {
          throw e;
        } catch (IOException e) {
          if (++failures >= MAX_FAILURES) throw e;
          Thread.sleep(Math.min(10_000, 2000L * failures));
        }
        playlist = null;
      }
    }
  }

  private static int targetDuration(String playlist) {
    Matcher m = Pattern.compile("#EXT-X-TARGETDURATION:(\\d+)").matcher(playlist);
    return m.find() ? Math.max(1, Integer.parseInt(m.group(1))) : 6;
  }

  static byte[] decrypt(byte[] data, byte[] key, byte[] iv) throws IOException {
    try {
      Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
      c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
      return c.doFinal(data);
    } catch (java.security.GeneralSecurityException e) {
      throw new IOException("A segment couldn't be decrypted");
    }
  }

  private static byte[] seqIv(long seq) {
    byte[] iv = new byte[16];
    for (int i = 15; i >= 8; i--) { iv[i] = (byte) seq; seq >>>= 8; }
    return iv;
  }

  private static byte[] hex(String h) {
    if (h.length() % 2 == 1) h = "0" + h;
    byte[] out = new byte[16];
    byte[] raw = new byte[h.length() / 2];
    for (int i = 0; i < raw.length; i++) raw[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
    System.arraycopy(raw, Math.max(0, raw.length - 16), out, Math.max(0, 16 - raw.length), Math.min(16, raw.length));
    return out;
  }

  static String resolve(String base, String ref) {
    try {
      return URI.create(base).resolve(ref.replace(" ", "%20")).toString();
    } catch (IllegalArgumentException e) {
      return ref;
    }
  }
}
