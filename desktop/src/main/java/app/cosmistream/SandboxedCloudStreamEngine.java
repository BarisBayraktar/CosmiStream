package app.cosmistream;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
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
 *
 * <p>Converted plugin code is made by a second, short-lived sandboxed JVM that loads no plugin, into a folder the
 * worker can only read: a plugin can't replace another's classes, or leave changed ones behind when uninstalled.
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
  private static final long IDLE_STOP_MS = 120_000;
  private static final java.util.concurrent.ScheduledExecutorService IDLE =
      java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cs-worker-idle");
        t.setDaemon(true);
        return t;
      });
  private volatile long lastCallNs;

  // Each worker is a JVM of its own (about 100 MB): a user with many sources must not get one for each at once. More on
  // a computer with room for them: with 4, the fifth source waited for one of the first to finish.
  static final int MAX_WORKERS = roomy() ? 6 : 4;

  private static boolean roomy() { return Runtime.getRuntime().availableProcessors() >= 8 && physicalMemoryGb() >= 15; }

  private static long physicalMemoryGb() {
    try {
      return ((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean())
          .getTotalMemorySize() >> 30;
    } catch (RuntimeException | LinkageError e) { // not this JVM's
      return 0;
    }
  }

  private static final Set<SandboxedCloudStreamEngine> slots = new java.util.HashSet<>(); // may have a worker
  private int users; // calls holding the slot; guarded by slots

  private final Object procLock = new Object();
  private volatile Worker worker;
  private boolean startedWithSni;
  private final Deque<Long> crashTimes = new ArrayDeque<>(); // unexpected exits only
  private final Deque<String> stderrTail = new ArrayDeque<>();

  private final AtomicLong ids = new AtomicLong();
  private final Map<Long, Call> calls = new ConcurrentHashMap<>();
  // Shared by all workers, so more sources don't mean more browser windows.
  private static final Deque<Long> cfSolves = new ArrayDeque<>();
  // Bounded: a worker chooses how many Cloudflare requests it sends.
  private static final ThreadPoolExecutor cfPool = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(8), r -> {
        Thread t = new Thread(r, "cs-worker-cloudflare");
        t.setDaemon(true);
        return t;
      });

  private static final Map<Path, Object> conversionLocks = new ConcurrentHashMap<>();
  // Each is a JVM on one core for about 10 s (dex2jar works through the plugin's large methods): with two at a time, 69
  // plugins took minutes, in which a search found nothing. Not more than this: ten filled a 32 GB computer's memory.
  private static final int CONVERTERS = roomy() ? 4 : 2;
  private static final Semaphore converterSlots = new Semaphore(CONVERTERS);
  /** Part of a converted plugin's folder name. Raise it when CloudStreamBridge.convert or AndroidStubs writes something else. */
  private static final String CONVERSION = "1";
  private final Set<Process> converters = ConcurrentHashMap.newKeySet();

  /**
   * A running worker process. Only its writer thread touches stdin: a worker that stops reading would otherwise
   * block whoever writes, and with procLock held also the timeout, the idle stop and the app's exit.
   */
  private static final class Worker {
    final Process p;
    final BlockingQueue<byte[]> out = new LinkedBlockingQueue<>(64);
    final Thread writer;
    volatile boolean killed; // on purpose, so not a crash
    volatile boolean gone;

    Worker(Process p) {
      this.p = p;
      writer = new Thread(this::write, "cs-worker-in");
      writer.setDaemon(true);
      writer.start();
    }

    private void write() {
      try (OutputStream in = p.getOutputStream()) {
        while (true) {
          in.write(out.take());
          in.flush();
        }
      } catch (IOException e) {
        PluginSandbox.kill(p); // the reader then fails the pending calls
      } catch (InterruptedException ignored) {
        // the worker was stopped
      }
    }

    void kill() {
      if (p.isAlive()) killed = true;
      PluginSandbox.kill(p);
      writer.interrupt();
    }
  }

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
    Path classes = converted(file, sha, log);
    restartIfSettingsChanged();
    Map<String, Object> req = new LinkedHashMap<>();
    req.put("op", "findLinks");
    req.put("cs3", file.toString());
    req.put("sha256", sha);
    req.put("name", pluginName);
    req.put("cache", classes.toString());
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

  // ---------- Conversion ----------

  /** Converts the plugin now, so the first search needn't wait for it. Blocking. */
  void prepare(Path cs3) throws Exception {
    Path file = cs3.toAbsolutePath().normalize();
    if (!file.startsWith(pluginsDir)) throw new IOException("Plugin is outside the plugins folder");
    converted(file, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))), null);
  }

  /** The jars whose code decides what a conversion looks like: dex2jar and ASM. */
  private static final Pattern CONVERTER_JAR = Pattern.compile("(?i)(^|-)(dex|d2j|asm)[-.]");

  /** The folder with this plugin file's JVM classes, converting it first if this runtime hasn't yet. */
  private Path converted(Path cs3, String sha, Consumer<String> log) throws Exception {
    String base = cs3.getFileName().toString().replaceFirst("\\.cs3$", "").replaceAll("[^A-Za-z0-9._-]", "_");
    // Named after the converter too, so a new one converts again; not after the other jars: every update of the app
    // converted all plugins anew.
    StringBuilder jars = new StringBuilder(CONVERSION).append('\n');
    for (Path p : classpath) {
      if (CONVERTER_JAR.matcher(p.getFileName().toString()).find()) jars.append(p.getFileName()).append('\n');
    }
    String runtime = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
        .digest(jars.toString().getBytes(StandardCharsets.UTF_8))).substring(0, 12);
    Path dir = jvmCacheDir.resolve(base + "-" + sha.substring(0, 16) + "-" + runtime);
    Path done = dir.resolve(".done"); // written by the app, after the converter succeeded
    synchronized (conversionLocks.computeIfAbsent(dir, d -> new Object())) {
      if (Files.isRegularFile(done, LinkOption.NOFOLLOW_LINKS)) return dir;
      if (log != null) log.accept("Converting " + base + " for desktop");
      Files.createDirectories(jvmCacheDir);
      deleteFolder(dir); // left by a conversion that was interrupted
      converterSlots.acquire();
      boolean converted = false;
      try {
        runConverter(cs3, sha, dir);
        try (var list = Files.list(dir)) { // a bridge jar without the converter exits 0 too
          if (list.noneMatch(p -> p.toString().endsWith(".jar"))) {
            throw new IOException("the CloudStream adapter in this build is out of date (desktop/cloudstream-bridge/build.sh)");
          }
        }
        converted = true;
      } finally {
        converterSlots.release();
        if (!converted) deleteFolder(dir);
      }
      Files.createFile(done);
      // Drop conversions of older versions of this plugin.
      Pattern older = Pattern.compile(Pattern.quote(base) + "-[0-9a-f]{16}-[0-9a-f]{12}");
      try (var list = Files.list(jvmCacheDir)) {
        list.filter(p -> !p.equals(dir) && older.matcher(p.getFileName().toString()).matches())
            .forEach(SandboxedCloudStreamEngine::deleteFolder);
      }
      return dir;
    }
  }

  /** Runs dex2jar in its own sandbox, which may write only {@code dir}. */
  private void runConverter(Path cs3, String sha, Path dir) throws IOException, InterruptedException {
    Path home = sandboxHome.resolveSibling(sandboxHome.getFileName() + "-convert");
    PluginSandbox.Spec spec = new PluginSandbox.Spec().ro(runtimeDir).ro(pluginsDir).rw(dir);
    spec.home = home;
    Map<String, Object> req = new LinkedHashMap<>();
    req.put("op", "convert");
    req.put("cs3", cs3.toString());
    req.put("sha256", sha);
    req.put("cache", dir.toString());
    Process p = PluginSandbox.builder(spec, workerCommand(home, false, true))
        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    converters.add(p);
    try {
      String[] reason = {"worker failed"};
      Thread err = new Thread(() -> {
        try (InputStream in = new BufferedInputStream(p.getErrorStream())) {
          String line;
          while ((line = readLine(in)) != null) {
            if (line.startsWith("cs-convert: ")) reason[0] = line.substring(12);
            else if (line.contains("OutOfMemoryError")) reason[0] = "not enough memory to convert this plugin";
          }
        } catch (IOException ignored) {}
      }, "cs-converter-err");
      err.setDaemon(true);
      err.start();
      try (OutputStream in = p.getOutputStream()) {
        in.write((Json.write(req) + "\n").getBytes(StandardCharsets.UTF_8)); // fits the pipe's buffer
      }
      if (!p.waitFor(START_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
        throw new IOException("CloudStream plugin did not answer in time");
      }
      err.join(1000);
      if (p.exitValue() != 0) throw new IOException(clean(reason[0], 600));
    } finally {
      PluginSandbox.kill(p);
      converters.remove(p);
    }
  }

  /** Removes a conversion folder (files only inside; links are removed, not followed). */
  private static void deleteFolder(Path dir) {
    try {
      if (Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
        try (var list = Files.list(dir)) {
          for (Path p : list.toList()) Files.deleteIfExists(p);
        }
      }
      Files.deleteIfExists(dir);
    } catch (IOException ignored) {}
  }

  // ---------- Calls ----------

  private Map<String, Object> call(Map<String, Object> req, Consumer<String> log, long timeoutMs) throws IOException {
    long id = ids.incrementAndGet();
    req.put("id", id);
    Call c = new Call(log);
    boolean slot = false;
    try {
      takeSlot();
      slot = true;
      calls.put(id, c); // only now: a queued search must not count as running
      byte[] line = (Json.write(req) + "\n").getBytes(StandardCharsets.UTF_8);
      synchronized (procLock) {
        Worker w = ensureRunning();
        c.sentTo = w.p;
        if (!w.out.offer(line)) {
          killLocked();
          throw new IOException("CloudStream plugin did not answer in time");
        }
        // The reader may have failed the pending calls before this one was marked as sent.
        if (w.gone) c.done.completeExceptionally(new IOException("CloudStream plugin worker exited"));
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
      if (slot) {
        synchronized (slots) {
          users--;
          slots.notifyAll();
        }
      }
      IDLE.schedule(this::stopIfIdle, IDLE_STOP_MS + 100, TimeUnit.MILLISECONDS);
    }
  }

  /**
   * Waits until this engine may have a worker. When all places are taken, the worker idle the longest is stopped;
   * when all are busy, the search queues. Lock order: slots, then an engine's procLock.
   */
  private void takeSlot() throws IOException {
    synchronized (slots) {
      while (!slots.contains(this) && slots.size() >= MAX_WORKERS) {
        SandboxedCloudStreamEngine oldest = null;
        for (SandboxedCloudStreamEngine e : slots) {
          if (e.users == 0 && (oldest == null || e.lastCallNs - oldest.lastCallNs < 0)) oldest = e;
        }
        if (oldest != null) {
          oldest.stop(); // waits for the process to end
          continue;
        }
        try {
          slots.wait();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IOException("Interrupted");
        }
      }
      slots.add(this);
      users++;
    }
  }

  /** Stops the idle worker and frees its place. Caller holds {@code slots}. */
  private void stop() {
    synchronized (procLock) {
      killLocked();
      worker = null;
    }
    slots.remove(this);
    slots.notifyAll();
  }

  /**
   * Ends the worker once no search has run for a while. A plugin that timed out is only asked to stop: one stuck in a
   * calculation kept its CPU core busy, and the worker its memory, until the app closed. The next search starts anew.
   */
  private void stopIfIdle() {
    synchronized (slots) {
      if (users == 0 && slots.contains(this) && System.nanoTime() - lastCallNs >= IDLE_STOP_MS * 1_000_000) stop();
    }
  }

  private void restartIfSettingsChanged() {
    synchronized (procLock) {
      if (worker != null && worker.p.isAlive() && startedWithSni != SniBypass.enabled() && calls.isEmpty()) killLocked();
    }
  }

  private Worker ensureRunning() throws IOException {
    Worker have = worker;
    if (have != null && !have.killed && !have.gone && have.p.isAlive()) return have;
    synchronized (crashTimes) {
      long now = System.currentTimeMillis();
      while (!crashTimes.isEmpty() && now - crashTimes.peekFirst() > 120_000) crashTimes.removeFirst();
      if (crashTimes.size() >= 4) {
        throw new IOException("CloudStream plugin worker keeps crashing: " + tail());
      }
    }
    Files.createDirectories(jvmCacheDir);
    Files.createDirectories(pluginsDir);
    PluginSandbox.Spec spec = new PluginSandbox.Spec().ro(runtimeDir).ro(pluginsDir).ro(jvmCacheDir);
    spec.home = sandboxHome;
    boolean sni = SniBypass.enabled();
    List<String> cmd = workerCommand(sandboxHome, sni, false);
    ProcessBuilder pb = PluginSandbox.builder(spec, cmd);
    Process p = PluginSandbox.start(pb);
    Worker w = new Worker(p);
    worker = w;
    startedWithSni = sni;
    synchronized (stderrTail) { stderrTail.clear(); }
    Thread out = new Thread(() -> readReplies(w), "cs-worker-out");
    out.setDaemon(true);
    out.start();
    Thread err = new Thread(() -> drainStderr(p), "cs-worker-err");
    err.setDaemon(true);
    err.start();
    System.err.println("[cloudstream] plugin worker started (sandbox: " + PluginSandbox.status() + ")");
    return w;
  }

  /** [converter]: a short run on one core, where the full compiler and a second collector thread only cost more. */
  private List<String> workerCommand(Path home, boolean sni, boolean converter) {
    List<Path> jars = new ArrayList<>(classpath);
    // The bridge, last in the list, has faster versions of two dex2jar classes that need a third of the memory.
    if (converter) java.util.Collections.rotate(jars, 1);
    StringBuilder cp = new StringBuilder();
    for (Path p : jars) {
      if (cp.length() > 0) cp.append(java.io.File.pathSeparatorChar);
      cp.append(p.toAbsolutePath().normalize());
    }
    String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
    // A worker whose plugins fill its memory ends itself (the next search starts a new one). With the serial collector
    // it went on collecting garbage without end, a CPU core at 100%; the parallel one gives up when that is futile.
    // -Xms: Java would start with 1/64 of the computer's memory, and fill that before it first collects garbage.
    return List.of(java,
        "-Xmx1g", converter ? "-Xms64m" : "-Xms24m", converter ? "-XX:+UseSerialGC" : "-XX:+UseParallelGC",
        converter ? "-XX:TieredStopAtLevel=1" : "-XX:ParallelGCThreads=2", "-XX:+ExitOnOutOfMemoryError",
        "-XX:-UsePerfData", "-Xshare:auto",
        "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8",
        "-Duser.home=" + home, "-Djava.io.tmpdir=" + PluginSandbox.tempDir(home),
        "-Dcosmistream.sniBypass=" + sni,
        "-cp", cp.toString(), WORKER_CLASS);
  }

  private void killLocked() {
    Worker w = worker;
    if (w != null) w.kill();
  }

  /** At exit; takes no lock, so nothing can keep the app from closing. */
  private void shutdown() {
    Worker w = worker;
    if (w != null) w.kill();
    converters.forEach(PluginSandbox::kill);
  }

  private void readReplies(Worker w) {
    Process p = w.p;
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
          handleCloudflare(w, m);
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
    if (!w.killed) {
      synchronized (crashTimes) { crashTimes.addLast(System.currentTimeMillis()); }
    }
    w.gone = true;
    w.kill(); // if it only closed its output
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
  private void handleCloudflare(Worker w, Map<String, Object> m) {
    Long k = Json.num(m, "cf");
    String url = Json.str(m, "url");
    if (k == null) return;
    try {
      cfPool.execute(() -> {
        boolean open = url != null && !calls.isEmpty() && publicHttps(url) && allowSolve();
        sendClearance(w, k, open ? CloudflareSolver.solve(url) : null);
      });
    } catch (RejectedExecutionException e) {
      sendClearance(w, k, null);
    }
  }

  private static void sendClearance(Worker w, long k, CloudflareSolver.Clearance c) {
    Map<String, Object> reply = new LinkedHashMap<>();
    reply.put("op", "cf");
    reply.put("cf", k);
    if (c != null) {
      Map<String, Object> cm = new LinkedHashMap<>();
      cm.put("ua", c.userAgent());
      cm.put("cookies", new LinkedHashMap<String, Object>(cloudflareCookies(c.cookies())));
      cm.put("expires", c.expiresAtMs());
      reply.put("clearance", cm);
    } else {
      reply.put("clearance", null);
    }
    w.out.offer((Json.write(reply) + "\n").getBytes(StandardCharsets.UTF_8)); // dropped when it isn't reading
  }

  /**
   * Only Cloudflare's own cookies, which any visitor passing the check gets. The app's browser profile and cache are
   * shared, and a plugin may name any site: that site's other cookies (another source's session) stay here.
   */
  static Map<String, String> cloudflareCookies(Map<String, String> all) {
    Map<String, String> out = new LinkedHashMap<>();
    all.forEach((k, v) -> {
      if (k.startsWith("cf_") || k.startsWith("__cf") || k.startsWith("_cf")) out.put(k, v);
    });
    return out;
  }

  /**
   * The plugin picks the page, and the browser runs outside the sandbox: only https sites on the internet, never
   * this PC or the home network.
   */
  private static boolean publicHttps(String url) {
    if (!safeUrl(url, false) || !url.regionMatches(true, 0, "https://", 0, 8)) return false;
    try {
      URI u = URI.create(url);
      if (u.getRawUserInfo() != null) return false;
      for (InetAddress a : InetAddress.getAllByName(u.getHost())) {
        if (!CastRelay.isPublicAddress(a)) return false;
      }
      return true;
    } catch (UnknownHostException | IllegalArgumentException e) {
      return false;
    }
  }

  /** Limits how often a plugin can make the app open a browser window. */
  private static boolean allowSolve() {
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
