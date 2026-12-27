package app.cosmistream;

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
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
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
          job.state = job.bytes > 0 ? State.DONE : State.FAILED;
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

  private static Path partFile(Job job) throws IOException {
    Files.createDirectories(job.folder);
    Path p = job.folder.resolve(fileName(job.title, Math.max(job.startAtMs, System.currentTimeMillis())) + ".part");
    job.file = p;
    return p;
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

  private static void record(Job job, String url, Map<String, String> headers) throws IOException, InterruptedException {
    // Peek: an HLS playlist, or the stream itself?
    boolean hls = url.toLowerCase(Locale.ROOT).contains(".m3u8");
    if (!hls) {
      HttpResponse<InputStream> r = HTTP.send(req(url, headers).build(), HttpResponse.BodyHandlers.ofInputStream());
      if (r.statusCode() / 100 != 2) {
        r.body().close();
        throw new IOException("The stream answered HTTP " + r.statusCode());
      }
      String type = r.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
      InputStream in = r.body();
      byte[] head = in.readNBytes(7);
      if (type.contains("mpegurl") || new String(head, StandardCharsets.ISO_8859_1).startsWith("#EXTM3U")) {
        in.close();
        hls = true;
      } else {
        try (OutputStream out = Files.newOutputStream(partFile(job))) {
          out.write(head);
          job.bytes += head.length;
          copyUntilStop(job, in, out);
        }
        // A plain stream that drops before the stop time: reconnect and append.
        while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
          Thread.sleep(2000);
          HttpResponse<InputStream> again = HTTP.send(req(url, headers).build(), HttpResponse.BodyHandlers.ofInputStream());
          if (again.statusCode() / 100 != 2) { again.body().close(); continue; }
          try (InputStream in2 = again.body();
               OutputStream out = Files.newOutputStream(job.file, StandardOpenOption.APPEND)) {
            copyUntilStop(job, in2, out);
          }
        }
        return;
      }
    }
    recordHls(job, url, headers);
  }

  private static void copyUntilStop(Job job, InputStream in, OutputStream out) throws IOException {
    byte[] buf = new byte[64 * 1024];
    try (in) {
      int n;
      while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs && (n = in.read(buf)) > 0) {
        out.write(buf, 0, n);
        job.bytes += n;
      }
    }
  }

  private static String text(String url, Map<String, String> headers) throws IOException, InterruptedException {
    HttpResponse<byte[]> r = HTTP.send(req(url, headers).build(), HttpResponse.BodyHandlers.ofByteArray());
    if (r.statusCode() / 100 != 2) throw new IOException("The playlist answered HTTP " + r.statusCode());
    return new String(r.body(), StandardCharsets.UTF_8);
  }

  private static byte[] bytes(String url, Map<String, String> headers) throws IOException, InterruptedException {
    HttpResponse<byte[]> r = HTTP.send(req(url, headers).build(), HttpResponse.BodyHandlers.ofByteArray());
    if (r.statusCode() / 100 != 2) throw new IOException("A segment answered HTTP " + r.statusCode());
    return r.body();
  }

  private static final Pattern BANDWIDTH = Pattern.compile("BANDWIDTH=(\\d+)");
  private static final Pattern ATTR_URI = Pattern.compile("URI=\"([^\"]+)\"");
  private static final Pattern ATTR_IV = Pattern.compile("IV=0[xX]([0-9a-fA-F]+)");
  private static final Pattern METHOD = Pattern.compile("METHOD=([A-Z0-9-]+)");

  /** One media segment of a playlist, with what it needs to be decoded. */
  record Segment(long seq, String url, String keyUrl, byte[] iv, String mapUrl) {}

  /** The variant with the highest bandwidth of a master playlist, or null for a media playlist. */
  static String bestVariant(String base, String playlist) {
    String best = null;
    long bestBw = -1;
    String[] lines = playlist.split("\r?\n");
    for (int i = 0; i < lines.length; i++) {
      if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue;
      Matcher m = BANDWIDTH.matcher(lines[i]);
      long bw = m.find() ? Long.parseLong(m.group(1)) : 0;
      for (int j = i + 1; j < lines.length; j++) {
        String u = lines[j].trim();
        if (u.isEmpty() || u.startsWith("#")) continue;
        if (bw > bestBw) { bestBw = bw; best = resolve(base, u); }
        break;
      }
    }
    return best;
  }

  /** The segments of a media playlist, numbered by media sequence. */
  static List<Segment> segments(String base, String playlist) {
    List<Segment> out = new ArrayList<>();
    long seq = 0;
    String keyUrl = null, map = null;
    byte[] iv = null;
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
      } else if (!line.isEmpty() && !line.startsWith("#")) {
        out.add(new Segment(seq++, resolve(base, line), keyUrl, iv, map));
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
    int failures = 0;
    try (OutputStream out = Files.newOutputStream(partFile(job))) {
      String playlist = variant == null ? first : null;
      while (job.state == State.RECORDING && System.currentTimeMillis() < job.stopAtMs) {
        try {
          if (playlist == null) playlist = text(media, headers);
          List<Segment> segs = segments(media, playlist);
          for (Segment s : segs) {
            if (job.state != State.RECORDING || System.currentTimeMillis() >= job.stopAtMs) break;
            if (!seen.add(s.seq())) continue;
            if (s.mapUrl() != null && !s.mapUrl().equals(writtenMap)) {
              byte[] init = bytes(s.mapUrl(), headers);
              out.write(init);
              job.bytes += init.length;
              writtenMap = s.mapUrl();
              job.mp4 = true;
            }
            byte[] data = bytes(s.url(), headers);
            if (s.keyUrl() != null) {
              byte[] key = keys.get(s.keyUrl());
              if (key == null) { key = bytes(s.keyUrl(), headers); keys.put(s.keyUrl(), key); }
              data = decrypt(data, key, s.iv() != null ? s.iv() : seqIv(s.seq()));
            }
            out.write(data);
            job.bytes += data.length;
          }
          failures = 0;
          if (playlist.contains("#EXT-X-ENDLIST")) return;
          Thread.sleep(Math.max(1000, targetDuration(playlist) * 500L));
        } catch (IOException e) {
          if (++failures >= 8) throw e;
          Thread.sleep(2000);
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
