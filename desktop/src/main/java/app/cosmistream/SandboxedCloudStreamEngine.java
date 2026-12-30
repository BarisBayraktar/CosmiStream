package app.cosmistream;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * {@link CloudStreamEngine} that runs the CloudStream bridge in a separate JVM ({@code CloudStreamWorker})
 * inside {@link PluginSandbox}, so plugin code cannot read CosmiStream's config (tokens, debrid keys) or the
 * user's files, nor use the app's D-Bus access. Calls are forwarded as JSON lines; everything that comes back is
 * treated as untrusted and validated. The worker is started on demand, restarted after a crash, and killed when
 * the app exits. Cloudflare challenges are solved here (the browser must run outside the sandbox) on the worker's
 * request.
 */
final class SandboxedCloudStreamEngine implements CloudStreamEngine {
  static final String WORKER_CLASS = "app.cosmistream.CloudStreamWorker";

  private static final int MAX_LINE_CHARS = 8 * 1024 * 1024;
  private static final int MAX_LINKS = 300;
  private static final int MAX_SUBS = 60;
  private static final int MAX_HEADERS = 32;
  private static final int MAX_URL = 16 * 1024;
  private static final int MAX_CF_SOLVES_PER_MINUTE = 4;
  private static final long START_TIMEOUT_MS = 90_000;
  private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}");
  private static final Set<String> TYPES = Set.of("VIDEO", "M3U8", "DASH", "TORRENT", "MAGNET");

  private final List<Path> classpath;
  private final Path runtimeDir;
  private final Path pluginsDir;
  private final Path jvmCacheDir;
  private final Path sandboxHome;

  /** How long the worker stays after the last answer, for the next search (another episode or title). */
  private static final long IDLE_STOP_MS = 30_000;
  private static final java.util.concurrent.ScheduledExecutorService IDLE =
      java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cs-worker-idle");
        t.setDaemon(true);
        return t;
      });
  private volatile long lastCallNs;

  private final Object procLock = new Object();
  private Process proc;
  private OutputStream stdin;
  private boolean startedWithSni;
  private final Deque<Long> crashTimes = new ArrayDeque<>();
  private final Deque<String> stderrTail = new ArrayDeque<>();

  private final AtomicLong ids = new AtomicLong();
  private final Map<Long, Call> calls = new ConcurrentHashMap<>();
  private final Deque<Long> cfSolves = new ArrayDeque<>();

  private static final class Call {
    final CompletableFuture<Map<String, Object>> done = new CompletableFuture<>();
    final Consumer<String> log;
    final AtomicInteger logLines = new AtomicInteger();
    volatile Process sentTo;

    Call(Consumer<String> log) { this.log = log; }
  }

  SandboxedCloudStreamEngine(List<Path> classpath, Path runtimeDir, Path pluginsDir, Path jvmCacheDir, Path sandboxHome) {
    this.classpath = List.copyOf(classpath);
    this.runtimeDir = runtimeDir.toAbsolutePath().normalize();
    this.pluginsDir = pluginsDir.toAbsolutePath().normalize();
    this.jvmCacheDir = jvmCacheDir.toAbsolutePath().normalize();
    this.sandboxHome = sandboxHome.toAbsolutePath().normalize();
    Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "cs-worker-shutdown"));
  }

  /** Starts the worker and checks it answers (throws with the worker's own error output if not). */
  void start() throws IOException {
    Map<String, Object> req = new LinkedHashMap<>();
    req.put("op", "ping");
    call(req, null, START_TIMEOUT_MS);
  }

  @Override
  public List<Link> findLinks(Path cs3, String pluginName, Path jvmCacheDir, List<String> titles, String year,
                              boolean isSeries, Integer season, Integer episode, long timeoutMs,
                              Consumer<String> log) throws Exception {
    Path file = cs3.toAbsolutePath().normalize();
    if (!file.startsWith(pluginsDir)) throw new IOException("Plugin is outside the plugins folder");
    String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    restartIfSettingsChanged();
    Map<String, Object> req = new LinkedHashMap<>();
    req.put("op", "findLinks");
    req.put("cs3", file.toString());
    req.put("sha256", sha);
    req.put("name", pluginName);
    req.put("cache", this.jvmCacheDir.toString());
    req.put("titles", new ArrayList<Object>(titles == null ? List.of() : titles));
    req.put("year", year);
    req.put("series", isSeries);
    req.put("season", season);
    req.put("episode", episode);
    req.put("timeoutMs", timeoutMs);
    // The bridge enforces timeoutMs itself; the extra margin covers a Cloudflare check and JVM start.
    Map<String, Object> res = call(req, log, timeoutMs + 60_000);
    return parseLinks(Json.arr(res.get("links")));
  }

  /** Runs the worker's self-test (runtime load, HTTPS fetch, path reads) and returns its raw answer. */
  Map<String, Object> selftest(String url, List<String> paths) throws IOException {
    Map<String, Object> req = new LinkedHashMap<>();
    req.put("op", "selftest");
    req.put("url", url);
    req.put("paths", new ArrayList<Object>(paths));
    return call(req, null, 120_000);
  }

  // ---------- Calls ----------

  private Map<String, Object> call(Map<String, Object> req, Consumer<String> log, long timeoutMs) throws IOException {
    long id = ids.incrementAndGet();
    req.put("id", id);
    Call c = new Call(log);
    calls.put(id, c);
    try {
      byte[] line = (Json.write(req) + "\n").getBytes(StandardCharsets.UTF_8);
      synchronized (procLock) {
        ensureRunning();
        c.sentTo = proc;
        try {
          stdin.write(line);
          stdin.flush();
        } catch (IOException e) {
          killLocked();
          throw new IOException("CloudStream plugin worker stopped: " + e.getMessage());
        }
      }
      Map<String, Object> res;
      try {
        res = c.done.get(timeoutMs, TimeUnit.MILLISECONDS);
      } catch (TimeoutException e) {
        // A hung worker would block every later call: start fresh next time.
        synchronized (procLock) { killLocked(); }
        throw new IOException("CloudStream plugin did not answer in time");
      } catch (ExecutionException e) {
        throw new IOException(e.getCause() == null ? "worker failed" : e.getCause().getMessage());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException("Interrupted");
      }
      String err = Json.str(res, "error");
      if (err != null) throw new IOException(clean(err, 600));
      return res;
    } finally {
      calls.remove(id);
      lastCallNs = System.nanoTime();
      IDLE.schedule(this::stopIfIdle, IDLE_STOP_MS + 100, TimeUnit.MILLISECONDS);
    }
  }

  /**
   * Ends the worker once no search has run for a while. A plugin that timed out is only asked to stop: one stuck in a
   * calculation kept its CPU core busy, and the worker its memory, until the app closed. The next search starts anew.
   */
  private void stopIfIdle() {
    synchronized (procLock) {
      if (proc == null || !calls.isEmpty() || System.nanoTime() - lastCallNs < IDLE_STOP_MS * 1_000_000) return;
      killLocked();
      proc = null; // a normal end, not a crash
    }
  }

  private void restartIfSettingsChanged() {
    synchronized (procLock) {
      if (proc != null && proc.isAlive() && startedWithSni != SniBypass.enabled() && calls.isEmpty()) killLocked();
    }
  }

  private void ensureRunning() throws IOException {
    if (proc != null && proc.isAlive()) return;
    long now = System.currentTimeMillis();
    if (proc != null) {
      crashTimes.addLast(now);
      while (!crashTimes.isEmpty() && now - crashTimes.peekFirst() > 120_000) crashTimes.removeFirst();
      if (crashTimes.size() >= 4) {
        throw new IOException("CloudStream plugin worker keeps crashing: " + tail());
      }
    }
    Files.createDirectories(jvmCacheDir);
    Files.createDirectories(pluginsDir);
    PluginSandbox.Spec spec = new PluginSandbox.Spec().ro(runtimeDir).ro(pluginsDir).rw(jvmCacheDir);
    spec.home = sandboxHome;
    StringBuilder cp = new StringBuilder();
    for (Path p : classpath) {
      if (cp.length() > 0) cp.append(java.io.File.pathSeparatorChar);
      cp.append(p.toAbsolutePath().normalize());
    }
    boolean sni = SniBypass.enabled();
    String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
    // A worker whose plugins fill its memory ends itself (the next search starts a new one). With the serial collector
    // it went on collecting garbage without end, a CPU core at 100%; the parallel one gives up when that is futile.
    List<String> cmd = new ArrayList<>(List.of(java,
        "-Xmx1g", "-XX:+UseParallelGC", "-XX:ParallelGCThreads=2", "-XX:+ExitOnOutOfMemoryError",
        "-XX:-UsePerfData", "-Xshare:auto",
        "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8",
        "-Duser.home=" + sandboxHome, "-Djava.io.tmpdir=" + PluginSandbox.tempDir(sandboxHome),
        "-Dcosmistream.sniBypass=" + sni,
        "-cp", cp.toString(), WORKER_CLASS));
    ProcessBuilder pb = PluginSandbox.builder(spec, cmd);
    Process p = pb.start();
    proc = p;
    stdin = p.getOutputStream();
    startedWithSni = sni;
    synchronized (stderrTail) { stderrTail.clear(); }
    Thread out = new Thread(() -> readReplies(p), "cs-worker-out");
    out.setDaemon(true);
    out.start();
    Thread err = new Thread(() -> drainStderr(p), "cs-worker-err");
    err.setDaemon(true);
    err.start();
    PluginSandbox.noticeIfUnsandboxed();
    System.err.println("[cloudstream] plugin worker started (sandbox: " + PluginSandbox.status() + ")");
  }

  private void killLocked() {
    Process p = proc;
    if (p == null) return;
    try { stdin.close(); } catch (IOException ignored) {}
    PluginSandbox.kill(p);
  }

  private void shutdown() {
    synchronized (procLock) {
      killLocked();
      proc = null;
    }
  }

  private void readReplies(Process p) {
    try (InputStream in = new BufferedInputStream(p.getInputStream())) {
      String line;
      while ((line = readLine(in)) != null) {
        if (line.isBlank()) continue;
        Map<String, Object> m;
        try {
          m = Json.obj(Json.parse(line, MAX_LINE_CHARS));
        } catch (Json.ParseException e) {
          continue;
        }
        if (m == null) continue;
        if (m.containsKey("cf")) {
          handleCloudflare(m);
          continue;
        }
        Long id = Json.num(m, "id");
        Call c = id == null ? null : calls.get(id);
        if (c == null) continue;
        if (m.containsKey("log") && !m.containsKey("ok") && !m.containsKey("error")) {
          String s = Json.str(m, "log");
          if (s != null && c.log != null && c.logLines.incrementAndGet() <= 400) c.log.accept(clean(s, 400));
          continue;
        }
        c.done.complete(m);
      }
    } catch (IOException ignored) {
      // fall through: the worker is gone
    }
    String why = "CloudStream plugin worker exited" + (tail().isBlank() ? "" : ": " + tail());
    for (Call c : calls.values()) if (c.sentTo == p) c.done.completeExceptionally(new IOException(why));
  }

  private void drainStderr(Process p) {
    int lines = 0;
    try (InputStream in = new BufferedInputStream(p.getErrorStream())) {
      String line;
      while ((line = readLine(in)) != null) {
        String l = clean(line, 400);
        synchronized (stderrTail) {
          stderrTail.addLast(l);
          while (stderrTail.size() > 12) stderrTail.removeFirst();
        }
        if (++lines <= 300) System.err.println("[cs-worker] " + l);
      }
    } catch (IOException ignored) {}
  }

  private String tail() {
    synchronized (stderrTail) {
      List<String> useful = new ArrayList<>();
      for (String s : stderrTail) if (!s.isBlank()) useful.add(s);
      String t = String.join(" | ", useful.subList(Math.max(0, useful.size() - 3), useful.size()));
      return t.length() > 500 ? t.substring(t.length() - 500) : t;
    }
  }

  /** The worker hit a Cloudflare challenge: solve it with the real browser here and send the clearance back. */
  private void handleCloudflare(Map<String, Object> m) {
    Long k = Json.num(m, "cf");
    String url = Json.str(m, "url");
    if (k == null) return;
    Thread t = new Thread(() -> {
      CloudflareSolver.Clearance c = null;
      if (url != null && safeUrl(url, false) && !calls.isEmpty() && allowSolve()) c = CloudflareSolver.solve(url);
      Map<String, Object> reply = new LinkedHashMap<>();
      reply.put("op", "cf");
      reply.put("cf", k);
      if (c != null) {
        Map<String, Object> cm = new LinkedHashMap<>();
        cm.put("ua", c.userAgent());
        cm.put("cookies", new LinkedHashMap<String, Object>(c.cookies()));
        cm.put("expires", c.expiresAtMs());
        reply.put("clearance", cm);
      } else {
        reply.put("clearance", null);
      }
      byte[] line = (Json.write(reply) + "\n").getBytes(StandardCharsets.UTF_8);
      synchronized (procLock) {
        try {
          if (proc != null && proc.isAlive()) {
            stdin.write(line);
            stdin.flush();
          }
        } catch (IOException ignored) {}
      }
    }, "cs-worker-cloudflare");
    t.setDaemon(true);
    t.start();
  }

  /** Limits how often a plugin can make the app open a browser window. */
  private boolean allowSolve() {
    synchronized (cfSolves) {
      long now = System.currentTimeMillis();
      while (!cfSolves.isEmpty() && now - cfSolves.peekFirst() > 60_000) cfSolves.removeFirst();
      if (cfSolves.size() >= MAX_CF_SOLVES_PER_MINUTE) return false;
      cfSolves.addLast(now);
      return true;
    }
  }

  // ---------- Validation of untrusted results ----------

  private static List<Link> parseLinks(List<Object> raw) {
    List<Link> out = new ArrayList<>();
    if (raw == null) return out;
    for (Object o : raw) {
      if (out.size() >= MAX_LINKS) break;
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      String url = Json.str(m, "url");
      if (url == null || !safeUrl(url, true)) continue;
      String referer = Json.str(m, "referer");
      if (referer == null || !safeUrl(referer, false)) referer = "";
      String type = Json.str(m, "type");
      type = type == null ? "VIDEO" : type.toUpperCase(Locale.ROOT);
      if (!TYPES.contains(type)) type = "VIDEO";
      Long q = Json.num(m, "quality");
      int quality = q == null ? 0 : (int) Math.max(-10, Math.min(10_000, q));
      List<Subtitle> subs = new ArrayList<>();
      List<Object> rawSubs = Json.arr(m.get("subtitles"));
      if (rawSubs != null) {
        for (Object so : rawSubs) {
          if (subs.size() >= MAX_SUBS) break;
          Map<String, Object> sm = Json.obj(so);
          String su = sm == null ? null : Json.str(sm, "url");
          if (su == null || !safeUrl(su, false)) continue;
          subs.add(new Subtitle(clean(Json.str(sm, "lang"), 64), su, headers(Json.obj(sm.get("headers")))));
        }
      }
      String name = clean(Json.str(m, "name"), 200);
      String source = clean(Json.str(m, "source"), 200);
      out.add(new Link(name.isEmpty() ? source : name, source, url, referer, headers(Json.obj(m.get("headers"))),
          quality, type, List.copyOf(subs), clean(Json.str(m, "matchedTitle"), 300)));
    }
    return out;
  }

  private static Map<String, String> headers(Map<String, Object> raw) {
    Map<String, String> out = new LinkedHashMap<>();
    if (raw == null) return out;
    for (Map.Entry<String, Object> e : raw.entrySet()) {
      if (out.size() >= MAX_HEADERS) break;
      String k = e.getKey();
      if (k == null || !HEADER_NAME.matcher(k).matches() || !(e.getValue() instanceof String v)) continue;
      if (v.length() > 4096 || hasControl(v)) continue;
      out.put(k, v);
    }
    return Map.copyOf(out);
  }

  /** http(s) (and magnet: for playable links) without CR/LF/NUL or other control characters. */
  static boolean safeUrl(String url, boolean allowMagnet) {
    if (url == null || url.isEmpty() || url.length() > MAX_URL || hasControl(url) || url.indexOf(' ') >= 0) return false;
    String l = url.toLowerCase(Locale.ROOT);
    if (allowMagnet && l.startsWith("magnet:?")) return true;
    if (!l.startsWith("http://") && !l.startsWith("https://")) return false;
    try {
      URI u = URI.create(url);
      return u.getHost() != null && !u.getHost().isBlank();
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static boolean hasControl(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < 0x20 || c == 0x7f) return true;
    }
    return false;
  }

  /** Drops control characters (incl. CR/LF/NUL and bidi overrides) and caps the length. */
  static String clean(String s, int max) {
    if (s == null) return "";
    StringBuilder b = new StringBuilder(Math.min(s.length(), max));
    for (int i = 0; i < s.length() && b.length() < max; i++) {
      char c = s.charAt(i);
      if (c < 0x20 || c == 0x7f || (c >= 0x202a && c <= 0x202e) || (c >= 0x2066 && c <= 0x2069)) {
        if (c == '\t') b.append(' ');
        continue;
      }
      b.append(c);
    }
    return b.toString().trim();
  }

  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    boolean overflow = false;
    int c;
    while ((c = in.read()) >= 0) {
      if (c == '\n') {
        if (overflow) {
          buf.reset();
          overflow = false;
          continue; // drop oversized messages entirely
        }
        return buf.toString(StandardCharsets.UTF_8);
      }
      if (buf.size() < MAX_LINE_CHARS) buf.write(c);
      else overflow = true;
    }
    return buf.size() > 0 && !overflow ? buf.toString(StandardCharsets.UTF_8) : null;
  }
}
