package app.cosmistream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * The server CosmiStream's Smart TV app (tv-app/, Samsung Tizen / LG webOS) talks to on the home network, so the TV
 * can play what only the PC can: torrents (built-in libtorrent engine), the PC's Stremio add-ons and CloudStream
 * plugins. Off by default; a TV pairs once with the PIN shown in Settings → Streaming.
 *
 * <pre>
 * GET  /api/info    {"app","version","name","pairing":1,"epoch"}
 * POST /api/pair    three steps that turn the PIN into a key for this TV without sending it ({@link TvCrypto})
 * POST /api/x       {"device","epoch","salt","data"}: a request sealed with that key; so is the answer
 *
 * Requests inside /api/x:
 * GET /api/sources?type=&amp;id=&amp;season=&amp;episode=&amp;title=&amp;year=  {"sources":[{id,provider,title,quality,languages,size,kind}]}
 * GET /api/play/{id}                              {"url","mime","subtitles":[]}
 * GET /api/torrent?infoHash=&amp;fileIdx=&amp;start=       same as /api/play; start = the second playback resumes at
 * GET /api/stop?stream=                            stops that stream
 * </pre>
 * A start that takes long answers {pending, status, job, stream}; the TV asks again with &amp;job=. Every started
 * stream's answer carries its number, "stream". A stream nobody uses for {@link #IDLE_MS} is stopped.
 * Wrong PINs are slowed down ({@link PinGuard}).
 * Playback URLs are per-stream relays ({@link CastRelay}) with an unguessable token in the path, so the TV's
 * {@code <video>} can open them without headers. One stream plays at a time: starting another stops the previous.
 */
final class TvServer {
  static {
    // Or a few clients that send half a request hold all the workers. Seconds; read when the first HttpServer of the
    // process is made, and this is the only class making one.
    if (System.getProperty("sun.net.httpserver.maxReqTime") == null) System.setProperty("sun.net.httpserver.maxReqTime", "20");
  }
  /** Long enough for a pause; a TV that was switched off can't say so. */
  static final long IDLE_MS = 15 * 60_000L;
  /** Audio conversion writes the whole film: not started below twice this, ended below it. */
  private static final long MIN_FREE = 1L << 30;

  static final int PORT = 11475;
  static final String PREF_ENABLED = "tvserver.enabled";
  static final String PREF_PIN = "tvserver.pin";

  private final HttpServer http;
  private final String pin;
  private final Devices devices;
  private final Supplier<List<StremioAddons.Addon>> addons;
  private java.util.concurrent.ExecutorService workers;
  private final Map<String, Object> sources = new ConcurrentHashMap<>();
  /** One torrent is opened at a time (it can take minutes). Never taken by {@link #stop} or a request thread. */
  private final Object openLock = new Object();
  /** Guards what is playing (the fields below); only held for a moment. */
  private final Object stateLock = new Object();
  /**
   * Goes up with every stream the TV starts and when the server stops: a start that finishes late gives way. Random at
   * first, so a TV's number from before a restart doesn't stop a new stream.
   */
  private long generation = 1 + (long) (new SecureRandom().nextDouble() * (1L << 40));
  private volatile long lastUsed;
  private java.util.concurrent.ScheduledExecutorService watcher;
  private boolean stopped;
  private final PinGuard guard = new PinGuard();

  /**
   * A stream being started for the TV (a torrent can take minutes to find peers): the TV polls the same request
   * every few seconds and gets {pending, status} until the result is ready, instead of one request that times out.
   */
  private static final class Job {
    final String id = java.util.HexFormat.of().formatHex(TvCrypto.random(8));
    /** The number of the stream it starts. */
    long stream;
    volatile String status = "Starting…";
    volatile Map<String, Object> result;
    volatile String error;
    /** When a client was last told to ask again, and whether one has had the outcome. */
    volatile long lastPending;
    volatile boolean delivered;
    final long started = System.currentTimeMillis();
  }
  private final Map<String, Job> jobs = new ConcurrentHashMap<>();

  interface StartFn { Map<String, Object> start(long mine, java.util.function.Consumer<String> progress) throws IOException; }

  private static Answer gone() {
    return new Answer(404, Map.of("error", "Another stream was started", "gone", true));
  }

  /**
   * Starts {@code fn} for a new request and reports on it for the repeats. {@code follow} is the job the TV is asking
   * after (null from TV apps before it): a repeat must never start anything, or a loop left behind on the TV would
   * stop what is playing now.
   */
  Answer pollJob(String key, String follow, StartFn fn) throws IOException {
    Job job;
    synchronized (jobs) {
      long now = System.currentTimeMillis();
      jobs.values().removeIf(j -> now - j.started > 15 * 60_000L); // abandoned
      job = jobs.get(key);
      if (follow != null) {
        if (job == null || !job.id.equals(follow)) return gone();
      } else if (job != null) {
        boolean done = job.result != null || job.error != null;
        boolean live = current(job.stream);
        if (done ? job.result == null || !live : !live) {
          // Without a job id a repeat looks like a new request, except that it comes right after "ask again".
          if (now - job.lastPending > (job.delivered ? 4_000 : 10_000)) job = null;
        }
      }
      if (job == null) {
        Job j = job = new Job();
        List<Runnable> old = new ArrayList<>();
        j.stream = reserve(old);
        jobs.put(key, j);
        Thread t = new Thread(() -> {
          try {
            old.forEach(Runnable::run);
            j.result = fn.start(j.stream, msg -> { if (msg != null && !msg.isBlank()) j.status = msg; });
          } catch (Throwable e) {
            j.error = e.getMessage() == null ? e.toString() : e.getMessage();
          }
        }, "cosmistream-tv-start");
        t.setDaemon(true);
        t.start();
      }
    }
    // Answer at once when it is quick (direct links), else report progress.
    long until = System.currentTimeMillis() + 2500;
    while (job.result == null && job.error == null && System.currentTimeMillis() < until) {
      try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
    }
    if (job.error != null) { job.delivered = true; throw new IOException(job.error); }
    if (job.result != null) {
      job.delivered = true;
      return current(job.stream) ? new Answer(200, job.result) : gone(); // its address is closed by now
    }
    job.lastPending = System.currentTimeMillis();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("pending", true);
    m.put("status", job.status);
    m.put("job", job.id);
    m.put("stream", job.stream);
    return new Answer(200, m);
  }
  private TorrentStreamer.Stream torrent;
  private CastRelay relay;
  private Process probe;
  private Conversion conversion;

  /** Audio being converted for the TV: ffmpeg and the folder its HLS files go to. */
  private record Conversion(Process process, Path dir, String token) {
    void end() {
      process.destroy();
      try {
        if (!process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly().waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        process.destroyForcibly();
        Thread.currentThread().interrupt();
      }
      deleteFolder(dir);
      RUNNING.remove(this);
    }
  }

  /** Conversions of this process, so quitting CosmiStream stops ffmpeg and removes the files. */
  private static final java.util.Set<Conversion> RUNNING = ConcurrentHashMap.newKeySet();
  private static final String HLS_FOLDER = "cosmistream-tv-hls";

  /** On disk: the temp folder is often in memory, and a film's worth of segments would fill it. */
  private static Path hlsRoot() {
    return Platform.cacheBase().resolve("cosmistream").resolve("tv-hls");
  }
  private static boolean cleanupInstalled;

  private static synchronized void installCleanup() {
    if (cleanupInstalled) return;
    cleanupInstalled = true;
    Runtime.getRuntime().addShutdownHook(new Thread(() -> List.copyOf(RUNNING).forEach(Conversion::end), "cosmistream-tv-cleanup"));
    Thread t = new Thread(() -> {
      removeOldFolders(hlsRoot());
      removeOldFolders(Path.of(System.getProperty("java.io.tmpdir"))); // where earlier versions wrote
    }, "cosmistream-tv-sweep");
    t.setDaemon(true);
    t.start();
  }

  /** Folders a crash left behind: not written to for a day, and not of a CosmiStream that still runs. */
  private static void removeOldFolders(Path tmp) {
    try (var dirs = Files.newDirectoryStream(tmp, HLS_FOLDER + "*")) {
      for (Path d : dirs) {
        try {
          if (!Files.isDirectory(d, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
          java.util.regex.Matcher m = java.util.regex.Pattern.compile(HLS_FOLDER + "-(\\d{1,18})-.*").matcher(d.getFileName().toString());
          if (m.matches() && ProcessHandle.of(Long.parseLong(m.group(1))).isPresent()) continue;
          long newest = Files.getLastModifiedTime(d).toMillis();
          try (var files = Files.list(d)) {
            for (Path f : (Iterable<Path>) files::iterator) newest = Math.max(newest, Files.getLastModifiedTime(f).toMillis());
          }
          if (System.currentTimeMillis() - newest > 24 * 3_600_000L) deleteFolder(d);
        } catch (IOException | RuntimeException ignored) {
          // someone else's, or gone already
        }
      }
    } catch (IOException | RuntimeException ignored) {
    }
  }

  private static void deleteFolder(Path dir) {
    try (var files = Files.list(dir)) {
      files.forEach(f -> { try { Files.deleteIfExists(f); } catch (IOException ignored) {} });
    } catch (IOException ignored) {
    }
    try { Files.deleteIfExists(dir); } catch (IOException ignored) {}
  }

  /**
   * Slows down guessing the 6-digit PIN. After five wrong PINs an address has to wait (30 s, doubling up to 15 min);
   * after thirty from anywhere, every address waits; that count only goes down by one an hour, so pausing doesn't earn
   * thirty new tries. Paired TVs don't use the PIN and are never held up.
   */
  static final class PinGuard {
    private static final int FREE_TRIES = 5, FREE_TRIES_ALL = 30;
    private static final long FIRST_WAIT = 30_000, LONGEST_WAIT = 15 * 60_000L, FORGET = 60 * 60_000L;

    private static final class Count { int wrong; long waitUntil, last; }
    private final Map<String, Count> peers = new java.util.HashMap<>();
    private final Count all = new Count();
    private long decayedAt;

    /** How long an address has to wait before it can try a PIN, in ms; 0 = now. */
    synchronized long waitMs(String address, long now) {
      Count p = peers.get(address);
      return Math.max(0, Math.max(p == null ? 0 : p.waitUntil, all.waitUntil) - now);
    }

    /** Takes one try, counted as wrong until {@link #right}: many at the same moment can't slip through. False = wait. */
    synchronized boolean take(String address, long now) {
      if (waitMs(address, now) > 0) return false;
      if (peers.size() > 1024) peers.values().removeIf(p -> now - p.last > FORGET);
      if (peers.size() > 4096) peers.clear(); // the limit for all addresses still holds
      count(peers.computeIfAbsent(address, k -> new Count()), FREE_TRIES, now);
      if (all.wrong == 0) decayedAt = now;
      long hours = (now - decayedAt) / FORGET;
      all.wrong = (int) Math.max(0, all.wrong - hours);
      decayedAt += hours * FORGET;
      add(all, FREE_TRIES_ALL, now);
      return true;
    }

    private static void count(Count c, int free, long now) {
      if (now - c.last > FORGET) c.wrong = 0;
      add(c, free, now);
    }

    private static void add(Count c, int free, long now) {
      c.last = now;
      int over = ++c.wrong - free;
      if (over >= 0) c.waitUntil = now + Math.min(LONGEST_WAIT, FIRST_WAIT << Math.min(over, 10));
    }

    synchronized void right(String address) {
      peers.remove(address);
      if (all.wrong > 0) all.wrong--;
      all.waitUntil = 0;
    }
  }

  /** The TVs that paired, with their keys; kept in a private file between runs. */
  static final class Devices {
    private static final int MAX = 50;
    private final Path file;
    private final Map<String, byte[]> keys = new LinkedHashMap<>();

    /** {@code file} null = only in memory. */
    Devices(Path file) {
      this.file = file;
      if (file == null || !Files.isRegularFile(file)) return;
      try {
        Map<String, Object> root = Json.obj(Json.parse(SecretStore.readString(file)));
        if (root != null) {
          for (Map.Entry<String, Object> e : root.entrySet()) {
            byte[] key = java.util.Base64.getDecoder().decode(String.valueOf(e.getValue()));
            if (key.length == 32) keys.put(e.getKey(), key);
          }
        }
      } catch (IOException | Json.ParseException | RuntimeException e) {
        System.err.println("Could not read the paired TVs: " + e.getMessage());
      }
    }

    synchronized byte[] key(String device) { return keys.get(device); }

    synchronized void add(String device, byte[] key) {
      keys.remove(device);
      keys.put(device, key);
      while (keys.size() > MAX) keys.remove(keys.keySet().iterator().next());
      save();
    }

    /** A new PIN also cuts off the TVs that paired with the old one. */
    synchronized void clear() {
      keys.clear();
      save();
    }

    private void save() {
      if (file == null) return;
      Map<String, Object> root = new LinkedHashMap<>();
      keys.forEach((d, k) -> root.put(d, java.util.Base64.getEncoder().encodeToString(k)));
      try {
        SecretStore.writeString(file, Json.write(root));
      } catch (IOException e) {
        System.err.println("Could not save the paired TVs: " + e.getMessage());
      }
    }
  }

  // ---------- Pairing and sealed messages ----------

  record Answer(int status, Object body) {}

  /** A pairing in progress: one PIN try, used up by step 3. */
  private static final class Pairing {
    final long started = System.nanoTime() / 1_000_000;
    final String device;
    final byte[] sid;
    byte[] key;
    Pairing(String device, byte[] sid) { this.device = device; this.sid = sid; }
  }
  private final Map<String, Pairing> pairings = new LinkedHashMap<>();

  private static String text(Map<String, Object> m, String k) {
    String v = Json.str(m, k);
    if (v == null || v.isEmpty()) throw new IllegalArgumentException(k + " missing");
    return v;
  }

  private static byte[] bytes(Map<String, Object> m, String k, int length) {
    byte[] b = java.util.Base64.getDecoder().decode(text(m, k));
    if (length > 0 && b.length != length) throw new IllegalArgumentException(k + " has a wrong length");
    return b;
  }

  private static String b64(byte[] b) { return java.util.Base64.getEncoder().encodeToString(b); }

  private static String waitText(long ms) {
    return "Too many wrong PINs. Try again in " + (ms > 90_000 ? (ms + 59_999) / 60_000 + " minutes" : (ms + 999) / 1000 + " seconds") + ".";
  }

  private Answer pair(Map<String, Object> in, String client) throws java.security.GeneralSecurityException {
    long now = System.nanoTime() / 1_000_000;
    int step = ((Number) java.util.Objects.requireNonNullElse(in.get("step"), 0)).intValue();
    if (step == 1) {
      long wait = guard.waitMs(client, now);
      if (wait > 0) return new Answer(429, Map.of("error", waitText(wait)));
      String device = text(in, "device");
      if (!device.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("device has a wrong form");
      byte[] mine = TvCrypto.random(16);
      String session = java.util.HexFormat.of().formatHex(TvCrypto.random(16));
      synchronized (pairings) {
        pairings.values().removeIf(p -> now - p.started > 120_000);
        while (pairings.size() >= 64) pairings.remove(pairings.keySet().iterator().next());
        pairings.put(session, new Pairing(device, TvCrypto.cat(bytes(in, "nonce", 16), mine)));
      }
      return new Answer(200, Map.of("session", session, "nonce", b64(mine)));
    }
    if (step != 2 && step != 3) throw new IllegalArgumentException("unknown step");
    Pairing p;
    synchronized (pairings) {
      p = step == 2 ? pairings.get(text(in, "session")) : pairings.remove(text(in, "session"));
      if (p != null && (now - p.started > 120_000 || (step == 2) != (p.key == null))) p = null;
      if (p != null && step == 2) p.key = new byte[0]; // one answer per session
    }
    if (p == null) return new Answer(400, Map.of("error", "This pairing expired. Try again."));
    byte[] device = TvCrypto.ascii(p.device);
    if (step == 2) {
      byte[] theirs = bytes(in, "point", 32);
      byte[] g = TvCrypto.generator(TvCrypto.ascii(pin), TvCrypto.lvCat(TvCrypto.ascii("CosmiStream TV pairing 1"), device), p.sid);
      byte[] y = TvCrypto.random(32), mine = TvCrypto.x25519(y, g);
      byte[] key = TvCrypto.sharedKey(p.sid, TvCrypto.x25519(y, theirs), theirs, device, mine, TvCrypto.ascii("pc"));
      synchronized (pairings) { p.key = key; }
      return new Answer(200, Map.of("point", b64(mine)));
    }
    if (p.key.length == 0) return new Answer(400, Map.of("error", "This pairing expired. Try again."));
    if (!guard.take(client, now)) return new Answer(429, Map.of("error", waitText(guard.waitMs(client, now))));
    if (!java.security.MessageDigest.isEqual(bytes(in, "proof", 64), TvCrypto.hmac(p.key, TvCrypto.ascii("tv proof")))) {
      return new Answer(401, Map.of("error", "Wrong PIN (CosmiStream on the PC: Settings → Streaming → TV app)"));
    }
    synchronized (stateLock) {
      if (stopped) return new Answer(503, Map.of("error", "The TV app server was switched off"));
      devices.add(p.device, java.util.Arrays.copyOf(TvCrypto.hmac(p.key, TvCrypto.ascii("key")), 32));
    }
    guard.right(client);
    return new Answer(200, Map.of("proof", b64(TvCrypto.hmac(p.key, TvCrypto.ascii("pc proof")))));
  }

  /** A stretch of time in which each request may arrive once, so a recorded one can't be sent again. */
  private static final class Epoch {
    final String id = java.util.HexFormat.of().formatHex(TvCrypto.random(16));
    final long started = System.nanoTime() / 1_000_000;
    final java.util.Set<String> seen = new java.util.HashSet<>();
  }
  private Epoch epoch = new Epoch(), lastEpoch = epoch;

  private synchronized Epoch epoch(String id) {
    if (System.nanoTime() / 1_000_000 - epoch.started > 3_600_000 || epoch.seen.size() > 50_000) {
      lastEpoch = epoch;
      epoch = new Epoch();
    }
    return id == null || id.equals(epoch.id) ? epoch : id.equals(lastEpoch.id) ? lastEpoch : null;
  }

  private Answer sealed(Map<String, Object> in, java.net.InetAddress peer, String pcBase)
      throws java.security.GeneralSecurityException, Json.ParseException {
    String device = text(in, "device");
    byte[] key = devices.key(device);
    if (key == null) return new Answer(401, Map.of("error", "Pair this TV with the PIN (CosmiStream on the PC: Settings → Streaming → TV app)"));
    String wanted = String.valueOf(in.get("epoch"));
    Epoch e = epoch(wanted);
    if (e == null) return new Answer(409, Map.of("epoch", epoch(null).id));
    byte[] salt = bytes(in, "salt", TvCrypto.SALT), about = TvCrypto.ascii(device + " " + wanted);
    String path;
    try {
      byte[] plain = TvCrypto.open(key, "request", salt, about, bytes(in, "data", 0));
      path = text(Json.obj(Json.parse(new String(plain, StandardCharsets.UTF_8))), "path");
    } catch (java.security.GeneralSecurityException x) {
      return new Answer(401, Map.of("error", "Pair this TV again (CosmiStream on the PC: Settings → Streaming → TV app)"));
    }
    synchronized (this) {
      if (!e.seen.add(b64(salt))) return new Answer(400, Map.of("error", "repeated request"));
    }
    Answer a;
    try {
      a = route(path, peer, pcBase);
    } catch (IOException | RuntimeException x) {
      a = new Answer(502, Map.of("error", x.getMessage() == null ? x.toString() : x.getMessage()));
    }
    Map<String, Object> reply = new LinkedHashMap<>();
    reply.put("status", a.status());
    reply.put("body", a.body());
    byte[] mine = TvCrypto.random(TvCrypto.SALT);
    byte[] data = TvCrypto.seal(key, "answer", TvCrypto.cat(salt, mine), about, TvCrypto.ascii(Json.write(reply)));
    return new Answer(200, Map.of("salt", b64(mine), "data", b64(data)));
  }

  /** Stops what is playing for a new stream, whose number this returns; late finishers with an older one give way. */
  private long begin() throws IOException {
    List<Runnable> old = new ArrayList<>();
    long mine = reserve(old);
    old.forEach(Runnable::run);
    return mine;
  }

  /** {@link #begin} without the slow part: what has to be closed is put in {@code old}. */
  private long reserve(List<Runnable> old) throws IOException {
    synchronized (stateLock) {
      if (stopped) throw new IOException("The TV app server was switched off");
      old.addAll(takePlaying());
      return ++generation;
    }
  }

  /** Stops stream number {@code stream}, if it still is the wanted one. */
  private void stopStream(long stream) {
    List<Runnable> old;
    synchronized (stateLock) {
      if (generation != stream) return;
      generation++;
      old = takePlaying();
    }
    old.forEach(Runnable::run);
  }

  /** Stops a stream nobody is using any more, or a conversion about to fill the disk. */
  void watch(long now) {
    long stream;
    synchronized (stateLock) {
      if (relay == null && conversion == null && torrent == null) return;
      long used = relay == null ? lastUsed : Math.max(lastUsed, relay.lastUsed());
      boolean full = false;
      if (conversion != null) {
        try {
          full = Files.getFileStore(conversion.dir()).getUsableSpace() < MIN_FREE;
        } catch (IOException ignored) {
          // can't tell
        }
      }
      if (!full && now - used < IDLE_MS) return;
      stream = generation;
    }
    stopStream(stream);
  }

  /** With stateLock held: empties the fields and returns what is left to close (outside the lock, it can be slow). */
  private List<Runnable> takePlaying() {
    List<Runnable> out = new ArrayList<>();
    if (probe != null) out.add(probe::destroyForcibly);
    if (relay != null) out.add(relay::close);
    if (conversion != null) out.add(conversion::end);
    TorrentStreamer.Stream t = torrent;
    if (t != null) out.add(() -> { try { t.close(); } catch (Exception ignored) {} });
    probe = null;
    relay = null;
    conversion = null;
    torrent = null;
    return out;
  }

  /** Runs {@code set} when stream number {@code mine} is still the wanted one; otherwise {@code undo}, and fails. */
  private void publish(long mine, Runnable set, Runnable undo) throws IOException {
    synchronized (stateLock) {
      if (!stopped && generation == mine) { set.run(); lastUsed = System.currentTimeMillis(); return; }
    }
    undo.run();
    throw new IOException("Another stream was started");
  }

  private boolean current(long mine) {
    synchronized (stateLock) { return !stopped && generation == mine; }
  }

  private TvServer(HttpServer http, String pin, Devices devices, Supplier<List<StremioAddons.Addon>> addons) {
    this.http = http;
    this.pin = pin;
    this.devices = devices;
    this.addons = addons;
  }

  static String newPin() {
    return String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1_000_000));
  }

  static TvServer start(String pin, Devices devices, Supplier<List<StremioAddons.Addon>> addons) throws IOException {
    return start(PORT, pin, devices, addons);
  }

  static TvServer start(int port, String pin, Devices devices, Supplier<List<StremioAddons.Addon>> addons) throws IOException {
    HttpServer s = HttpServer.create(new InetSocketAddress(port), 16);
    TvServer t = new TvServer(s, pin, devices, addons);
    s.createContext("/api/", t::handle);
    s.createContext("/hls/", t::serveHls);
    t.workers = Executors.newFixedThreadPool(8, r -> {
      Thread th = new Thread(r, "cosmistream-tv-server");
      th.setDaemon(true);
      return th;
    });
    s.setExecutor(t.workers);
    t.watcher = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread th = new Thread(r, "cosmistream-tv-watch");
      th.setDaemon(true);
      return th;
    });
    t.watcher.scheduleWithFixedDelay(() -> t.watch(System.currentTimeMillis()), 10, 10, java.util.concurrent.TimeUnit.SECONDS);
    installCleanup();
    s.start();
    return t;
  }

  /** Frees the port at once (a new server can start right after); streams and files are cleaned up in the background. */
  void stop() {
    List<Runnable> old;
    synchronized (stateLock) {
      stopped = true;
      generation++;
      old = takePlaying();
    }
    http.stop(0);
    workers.shutdown();
    watcher.shutdown();
    if (old.isEmpty()) return;
    Thread t = new Thread(() -> old.forEach(Runnable::run), "cosmistream-tv-stop");
    t.start(); // not a daemon: quitting right after still finishes it
  }

  private void handle(HttpExchange ex) throws IOException {
    try {
      // The TV app is a web page (file:// or app:// origin): allow it to read our JSON.
      ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
      ex.getResponseHeaders().set("Access-Control-Allow-Headers", "X-CosmiStream-Pin"); // so older TV apps can read why they're refused
      String method = ex.getRequestMethod(), path = ex.getRequestURI().getPath();
      if ("OPTIONS".equals(method)) { send(ex, 204, null); return; }
      if (path.equals("/api/info")) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("app", "CosmiStream");
        m.put("version", AutoUpdateClient.CURRENT_VERSION);
        m.put("name", deviceName());
        m.put("token", true);
        m.put("pairing", 1);
        m.put("epoch", epoch(null).id);
        send(ex, 200, m);
        return;
      }
      boolean pair = path.equals("/api/pair");
      if (!pair && !path.equals("/api/x")) {
        // Before 0.7.3 the TV sent its PIN readable by anyone on the network.
        send(ex, 426, Map.of("error", "Update the CosmiStream app on this TV: the connection to the PC is encrypted now"));
        return;
      }
      if (!"POST".equals(method)) { send(ex, 405, Map.of("error", "POST only")); return; }
      if (pair && !mayPair(ex.getRequestHeaders().getFirst("Origin"))) { send(ex, 403, Map.of("error", "not allowed")); return; }
      byte[] raw = ex.getRequestBody().readNBytes(64 * 1024 + 1);
      if (raw.length > 64 * 1024) { send(ex, 413, Map.of("error", "too large")); return; }
      Answer a;
      try {
        Map<String, Object> in = Json.obj(Json.parse(new String(raw, StandardCharsets.UTF_8)));
        if (in == null) throw new IllegalArgumentException("not a JSON object");
        java.net.InetAddress peer = ex.getRemoteAddress().getAddress();
        a = pair ? pair(in, peer.getHostAddress()) : sealed(in, peer, "http://" + ex.getRequestHeaders().getFirst("Host"));
      } catch (java.security.GeneralSecurityException | Json.ParseException | RuntimeException e) {
        a = new Answer(400, Map.of("error", "bad request"));
      }
      send(ex, a.status(), a.body());
    } catch (IOException | RuntimeException e) {
      String msg = e.getMessage() == null ? e.toString() : e.getMessage();
      try { send(ex, 502, Map.of("error", msg)); } catch (IOException ignored) {}
    } finally {
      ex.close();
    }
  }

  /**
   * Keeps web pages from trying PINs: a browser names the page's site. TV apps are local files (no site, "null",
   * file://, app://) or, in TizenBrew, served by the TV itself (http://127.0.0.1:8081).
   */
  static boolean mayPair(String origin) {
    if (origin == null || !origin.regionMatches(true, 0, "http", 0, 4)) return true;
    return origin.matches("(?i)https?://(127\\.0\\.0\\.1|localhost|\\[::1])(:\\d+)?");
  }

  /** Answers a paired TV's request. */
  private Answer route(String pathAndQuery, java.net.InetAddress peer, String pcBase) throws IOException {
    int qm = pathAndQuery.indexOf('?');
    String path = qm < 0 ? pathAndQuery : pathAndQuery.substring(0, qm);
    Map<String, String> q = query(qm < 0 ? null : pathAndQuery.substring(qm + 1));
    // Relays bind to the address that reaches the TV; a client on this PC (tests, a browser) gets 127.0.0.1.
    String tvHost = peer.isLoopbackAddress() ? "127.0.0.1" : peer.getHostAddress();
    if (path.equals("/api/sources")) return new Answer(200, Map.of("sources", findSources(q)));
    if (path.startsWith("/api/play/")) {
      Object src = sources.get(path.substring("/api/play/".length()));
      if (src == null) return new Answer(404, Map.of("error", "Unknown source; reload the sources", "gone", true));
      java.util.Set<String> audioOk = audioList(q.get("audio"));
      return pollJob(path + " " + tvHost, q.get("job"), (mine, progress) -> play(mine, src, tvHost, progress, audioOk, pcBase, q.get("start")));
    }
    if (path.equals("/api/stop")) {
      String stream = q.get("stream");
      if (stream == null || !stream.matches("\\d{1,18}")) return new Answer(400, Map.of("error", "stream required"));
      long n = Long.parseLong(stream);
      stopStream(n);
      // Its job can only end in an error now: a new start of the same source must not pick it up again.
      synchronized (jobs) { jobs.values().removeIf(j -> j.stream == n); }
      return new Answer(200, Map.of());
    }
    if (path.equals("/api/relay")) {
      // A live channel for a player without built-in HLS (the TV app in a PC browser): hls.js needs CORS, which
      // most channel servers don't send, so the stream comes through this PC's relay (playlists rewritten).
      String url = q.getOrDefault("url", "");
      if (!CastRelay.isHttpUrl(url)) return new Answer(400, Map.of("error", "url must be http(s)"));
      Map<String, String> headers = new LinkedHashMap<>();
      if (q.get("ua") != null && !q.get("ua").isBlank()) headers.put("User-Agent", q.get("ua"));
      if (q.get("ref") != null && !q.get("ref").isBlank()) headers.put("Referer", q.get("ref"));
      return new Answer(200, relayed(begin(), url, headers, tvHost, "live.m3u8", true));
    }
    // Theater and the free documentary / cartoon sites: the TV app can't scrape them itself (browser CORS,
    // YouTube), so the PC does it and hands back lists and playable streams.
    if (path.startsWith("/api/web/")) return new Answer(200, web(path.substring("/api/web/".length()), q, tvHost));
    if (path.equals("/api/torrent")) {
      String hash = q.get("infoHash");
      if (hash == null || !hash.matches("(?i)[0-9a-f]{40}")) return new Answer(400, Map.of("error", "infoHash required"));
      Integer fidx = intOrNull(q.get("fileIdx"));
      java.util.Set<String> audioOk = audioList(q.get("audio"));
      return pollJob("torrent:" + hash.toLowerCase(Locale.ROOT) + ":" + fidx + " " + tvHost, q.get("job"), (mine, progress) ->
          playTorrent(mine, TorrentStreamer.magnetFor(hash, List.of()), fidx, tvHost, progress, audioOk, pcBase, q.get("start")));
    }
    return new Answer(404, Map.of("error", "not found"));
  }

  // ---------- Sources ----------

  private List<Map<String, Object>> findSources(Map<String, String> q) {
    String type = "series".equals(q.get("type")) ? "series" : "movie";
    String id = q.getOrDefault("id", "");
    if (!id.matches("tt\\d+")) throw new IllegalArgumentException("id must be an IMDb id (tt…)");
    Integer season = intOrNull(q.get("season")), episode = intOrNull(q.get("episode"));
    boolean series = "series".equals(type) && season != null && episode != null;
    String videoId = series ? id + ":" + season + ":" + episode : id;
    List<Map<String, Object>> out = java.util.Collections.synchronizedList(new ArrayList<>());
    List<java.util.concurrent.CompletableFuture<?>> jobs = new ArrayList<>();
    for (StremioAddons.Addon a : addons.get()) {
      if (!a.supportsStream(type, videoId)) continue;
      jobs.add(StremioAddons.fetchStreamsAsync(a, type, videoId).thenAccept(list -> {
        for (StremioAddons.Stream st : list) {
          MediaCatalog.StreamSource ss = CosmiStream.toStreamSource(st);
          out.add(row(st, ss.provider(), ss.title() + (ss.details().isBlank() ? "" : " · " + ss.details()), ss.quality(),
              ss.size(), st.isTorrent() ? "torrent" : "http", CosmiStream.languagesOf(ss)));
        }
      }).exceptionally(err -> null));
    }
    String title = q.get("title");
    if (title != null && !title.isBlank()) {
      for (CloudStreamRepos.Plugin p : CloudStreamRepos.loadInstalled(CosmiStream.CONFIG_DIR)) {
        if (!p.isInstalled()) continue;
        jobs.add(java.util.concurrent.CompletableFuture.runAsync(() -> {
          for (CloudStreamStreamer.DiscoveredStream ds : CloudStreamStreamer.searchStreams(p, id, title, q.get("year"), series,
              season, episode)) {
            MediaCatalog.StreamSource ss = new MediaCatalog.StreamSource(ds.pluginName(), "", ds.title(),
                ds.details() == null ? "" : ds.details(), "", 0, ds.url());
            out.add(row(ds, ds.pluginName(), ds.title() + (ds.details() == null || ds.details().isBlank() ? "" : " · " + ds.details()),
                "", "", "plugin", CosmiStream.languagesOf(ss)));
          }
        }, StremioAddons.EXECUTOR).exceptionally(err -> null));
      }
    }
    try {
      java.util.concurrent.CompletableFuture.allOf(jobs.toArray(new java.util.concurrent.CompletableFuture[0]))
          .get(45, java.util.concurrent.TimeUnit.SECONDS);
    } catch (Exception ignored) {
      // slow providers: answer with what has arrived
    }
    synchronized (out) { return new ArrayList<>(out); }
  }

  private Map<String, Object> row(Object src, String provider, String title, String quality, String size, String kind,
                                  java.util.Set<String> languages) {
    byte[] rnd = new byte[9];
    new SecureRandom().nextBytes(rnd);
    String id = java.util.HexFormat.of().formatHex(rnd);
    if (sources.size() > 2000) sources.clear();
    sources.put(id, src);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", id);
    m.put("provider", provider == null ? "" : provider);
    m.put("title", title == null ? "" : title);
    m.put("quality", quality == null ? "" : quality);
    m.put("languages", new ArrayList<>(languages));
    m.put("size", size == null ? "" : size);
    m.put("kind", kind);
    if (src instanceof StremioAddons.Stream st && st.isTorrent()) {
      m.put("infoHash", st.infoHash().toLowerCase(Locale.ROOT));
      if (st.fileIdx() != null) m.put("fileIdx", st.fileIdx());
    }
    return m;
  }

  // ---------- Theater and free sites (/api/web/...) ----------

  private static final java.util.regex.Pattern YT_ID = java.util.regex.Pattern.compile("(?:v=|youtu\\.be/|/embed/)([A-Za-z0-9_-]{11})");

  private Map<String, Object> web(String action, Map<String, String> q, String tvHost) throws IOException {
    String kind = q.getOrDefault("kind", "");
    if (!kind.equals("docs") && !kind.equals("cartoons") && !kind.equals("theater")) {
      throw new IllegalArgumentException("kind must be docs, cartoons or theater");
    }
    String url = q.getOrDefault("url", "");
    switch (action) {
      case "sections" -> {
        List<Map<String, Object>> out = new ArrayList<>();
        if (kind.equals("theater")) {
          for (TheaterChannels.Channel c : TheaterChannels.CHANNELS) out.add(section(c.name(), "yt-channel:" + c.id()));
        } else if (kind.equals("docs")) {
          for (FreeSites.Section sec : FreeSites.documentaryTopics()) out.add(section(sec.label(), sec.url()));
        } else {
          out.add(section("Newest", FreeSites.CARTOONS_BASE + "/"));
          for (FreeSites.Section sec : FreeSites.cartoonSeries()) out.add(section(sec.label(), sec.url()));
        }
        return Map.of("sections", out);
      }
      case "list" -> {
        if (kind.equals("theater")) {
          String id = url.startsWith("yt-channel:") ? url.substring("yt-channel:".length()) : "";
          List<WebVideos.Hit> hits = new ArrayList<>();
          for (TheaterChannels.Channel c : TheaterChannels.CHANNELS) {
            if (id.isEmpty() || c.id().equals(id)) hits.addAll(id.isEmpty() ? List.of() : TheaterChannels.uploads(c));
          }
          if (id.isEmpty()) hits = TheaterChannels.all();
          return Map.of("items", hitsToItems(hits), "next", "");
        }
        if (url.isEmpty()) url = kind.equals("docs") ? FreeSites.DOCS_BASE + "/latest" : FreeSites.CARTOONS_BASE + "/";
        requireSitePage(url, kind);
        FreeSites.Page page = kind.equals("docs") ? FreeSites.documentaries(url) : FreeSites.cartoons(url);
        return Map.of("items", itemsOf(page.items()), "next", page.nextUrl() == null ? "" : page.nextUrl());
      }
      case "search" -> {
        String query = q.getOrDefault("q", "").trim();
        if (query.isEmpty()) return Map.of("items", List.of(), "next", "");
        if (kind.equals("theater")) return Map.of("items", hitsToItems(TheaterChannels.search(query)), "next", "");
        FreeSites.Page page = kind.equals("docs") ? FreeSites.searchDocumentaries(query) : FreeSites.searchCartoons(query);
        return Map.of("items", itemsOf(page.items()), "next", page.nextUrl() == null ? "" : page.nextUrl());
      }
      case "play" -> {
        String ytId = null;
        if (!kind.equals("theater")) requireSitePage(url, kind);
        long mine = begin();
        if (kind.equals("theater")) {
          java.util.regex.Matcher m = YT_ID.matcher(url);
          if (m.find()) ytId = m.group(1);
          if (ytId == null) throw new IllegalArgumentException("not a YouTube video");
        } else {
          FreeSites.Playable pl = kind.equals("docs") ? FreeSites.resolveDocumentary(url) : FreeSites.resolveCartoon(url);
          if (pl.youTubeId() != null) ytId = pl.youTubeId();
          else return relayed(mine, pl.source().url(), headersOf(pl.source().props()), tvHost, pl.title() + " stream", false);
        }
        return playYouTube(mine, ytId, tvHost);
      }
      default -> throw new IllegalArgumentException("unknown request");
    }
  }

  /** The PC only opens pages of the site itself, not whatever address the request names. */
  private static void requireSitePage(String url, String kind) {
    if (!FreeSites.isPageOf(url, kind.equals("docs") ? FreeSites.DOCS_BASE : FreeSites.CARTOONS_BASE)) {
      throw new IllegalArgumentException("not a " + kind + " page");
    }
  }

  private static Map<String, Object> section(String label, String url) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("label", label);
    m.put("url", url);
    return m;
  }

  private static List<Map<String, Object>> itemsOf(List<FreeSites.Item> items) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (FreeSites.Item it : items) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", it.url());
      m.put("title", it.title() == null ? "" : it.title());
      m.put("subtitle", it.subtitle() == null ? "" : it.subtitle());
      m.put("thumb", it.thumb() == null ? "" : it.thumb());
      m.put("duration", it.duration() == null ? "" : it.duration());
      m.put("synopsis", it.synopsis() == null ? "" : it.synopsis());
      m.put("folder", it.folder());
      out.add(m);
    }
    return out;
  }

  private static List<Map<String, Object>> hitsToItems(List<WebVideos.Hit> hits) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (WebVideos.Hit h : hits) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", h.url());
      m.put("title", h.title() == null ? "" : h.title());
      m.put("subtitle", h.channel() == null ? "" : h.channel());
      m.put("thumb", h.thumb() == null ? "" : h.thumb());
      m.put("duration", h.duration() == null ? "" : h.duration());
      m.put("synopsis", "");
      m.put("folder", false);
      out.add(m);
    }
    return out;
  }

  /**
   * A YouTube video as one stream the TV's browser player can open: YouTube's own HLS (video and audio together)
   * when it offers one, else the best progressive MP4 with sound, relayed through this PC. mpv's usual pick is
   * separate video and audio tracks, which a TV's player can't combine.
   */
  private Map<String, Object> playYouTube(long mine, String id, String tvHost) throws IOException {
    YouTube.Video v = YouTube.video(id);
    v.awaitAvailable();
    YouTube.Format hls = null, mp4 = null;
    for (YouTube.Format f : v.formats()) {
      if (!f.hasVideo() || !f.hasAudio() || f.url() == null || f.height() > 1080) continue;
      String proto = f.protocol() == null ? "" : f.protocol();
      if (proto.startsWith("m3u8")) {
        if (hls == null || f.height() > hls.height() || f.height() == hls.height() && f.tbr() > hls.tbr()) hls = f;
      } else if (proto.startsWith("http")) {
        if (mp4 == null || f.height() > mp4.height()) mp4 = f;
      }
    }
    if (hls != null && (mp4 == null || hls.height() > mp4.height())) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", hls.url());
      m.put("mime", "application/x-mpegURL");
      m.put("subtitles", List.of());
      m.put("title", v.title());
      m.put("stream", mine);
      return m;
    }
    if (mp4 == null) throw new IOException("This YouTube video has no stream the TV can play");
    Map<String, Object> m = relayed(mine, mp4.url(), Map.of(), tvHost, v.title() + ".mp4", false);
    m.put("title", v.title());
    return m;
  }

  // ---------- Audio the TV can't decode (DTS, TrueHD, often EAC3 in browsers) -> AAC, video untouched ----------

  /** "aac,ac3,eac3" from the TV app -> ffmpeg codec names; null = the TV didn't say (older app: no conversion). */
  private static java.util.Set<String> audioList(String raw) {
    if (raw == null || raw.isBlank()) return null;
    java.util.Set<String> out = new java.util.HashSet<>();
    for (String c : raw.toLowerCase(java.util.Locale.ROOT).split(",")) if (!c.isBlank()) out.add(c.trim());
    out.add("aac");
    return out;
  }

  private static String ffmpegBinary() {
    String p = YtDlp.onPath("ffmpeg");
    if (p != null) return p;
    Path dir = YtDlp.installedFfmpegDir();
    if (dir == null) return null;
    Path f = dir.resolve(Platform.isWindows() ? "ffmpeg.exe" : "ffmpeg");
    return Files.isRegularFile(f) ? f.toString() : null;
  }

  private static final java.util.regex.Pattern AUDIO_STREAM =
      java.util.regex.Pattern.compile("Stream #\\d+:\\d+[^:]*: Audio: ([a-z0-9_]+)");

  /** The first audio track's codec (ffmpeg name: "eac3", "dts", "truehd"...), or null when unknown. */
  private String probeAudio(long mine, String ffmpeg, String url) throws IOException {
    try {
      Process p = new ProcessBuilder(ffmpeg, "-hide_banner", "-nostdin", "-i", url).redirectErrorStream(true).start();
      publish(mine, () -> probe = p, p::destroyForcibly);
      // ffmpeg waits as long as the torrent does: give up after a while instead of holding up the next stream.
      java.util.concurrent.CompletableFuture.delayedExecutor(90, java.util.concurrent.TimeUnit.SECONDS).execute(p::destroyForcibly);
      String out;
      try (var in = p.getInputStream()) {
        out = new String(in.readNBytes(256 * 1024), StandardCharsets.UTF_8);
      }
      if (!p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
      synchronized (stateLock) { if (probe == p) probe = null; }
      java.util.regex.Matcher m = AUDIO_STREAM.matcher(out);
      return m.find() ? m.group(1) : null;
    } catch (IOException e) {
      if (!current(mine)) throw e;
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  /**
   * When the TV can't decode the file's audio, ffmpeg repackages it as HLS on this PC: the video stream is copied
   * as it is, the first audio track becomes stereo AAC. Returns the playlist for the TV, or null to stream the file
   * unchanged (the audio is fine, ffmpeg is missing, or the TV didn't say what it decodes).
   */
  private Map<String, Object> convertAudioIfNeeded(long mine, String input, java.util.Set<String> audioOk, String pcBase,
                                                   java.util.function.Consumer<String> progress, String start) throws IOException {
    if (audioOk == null || pcBase == null) return null;
    String ffmpeg = ffmpegBinary();
    if (ffmpeg == null) return null;
    if (progress != null) progress.accept("Checking the audio…");
    String codec = probeAudio(mine, ffmpeg, input);
    if (codec == null || audioOk.contains(codec)) return null;
    if (progress != null) progress.accept("Converting " + codec.toUpperCase(java.util.Locale.ROOT) + " audio for the TV…");
    Files.createDirectories(hlsRoot());
    if (Files.getFileStore(hlsRoot()).getUsableSpace() < 2 * MIN_FREE) return null; // no room: the file as it is
    Path dir = Files.createTempDirectory(hlsRoot(), HLS_FOLDER + "-" + ProcessHandle.current().pid() + "-");
    String token = java.util.UUID.randomUUID().toString().replace("-", "");
    Process p;
    try {
      List<String> cmd = new ArrayList<>(List.of(ffmpeg, "-hide_banner", "-nostdin", "-loglevel", "error"));
      cmd.addAll(throttle(ffmpeg, start));
      cmd.addAll(List.of("-i", input, "-map", "0:v:0", "-map", "0:a:0", "-c:v", "copy", "-c:a", "aac", "-ac", "2", "-b:a", "192k",
        "-f", "hls", "-hls_time", "6", "-hls_list_size", "0", "-hls_playlist_type", "event",
        "-hls_segment_type", "fmp4", "-hls_flags", "independent_segments",
        "-hls_segment_filename", dir.resolve("seg%05d.m4s").toString(), dir.resolve("index.m3u8").toString()));
      p = new ProcessBuilder(cmd)
        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    } catch (IOException e) {
      deleteFolder(dir);
      throw e;
    }
    Conversion c = new Conversion(p, dir, token);
    RUNNING.add(c);
    publish(mine, () -> conversion = c, c::end);
    // Ready once the playlist lists a first segment.
    long until = System.currentTimeMillis() + 120_000;
    Path list = dir.resolve("index.m3u8");
    while (System.currentTimeMillis() < until) {
      if (!current(mine)) throw new IOException("Another stream was started"); // whoever started it ended this one
      boolean alive = p.isAlive();
      try {
        // A short file can be converted completely before this looks: a finished playlist is fine too.
        if (Files.exists(list) && Files.readString(list).contains("#EXTINF")) {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("url", pcBase + "/hls/" + token + "/index.m3u8");
          m.put("mime", "application/x-mpegURL");
          m.put("subtitles", List.of());
          m.put("converted", codec);
          m.put("stream", mine);
          return m;
        }
      } catch (IOException ignored) {
      }
      if (!alive) {
        endConversion(c);
        throw new IOException("Converting the audio failed (ffmpeg exit " + p.exitValue() + ")");
      }
      try { Thread.sleep(300); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
    }
    endConversion(c);
    throw new IOException("Converting the audio took too long");
  }

  private static final Map<String, Boolean> CAN_BURST = new ConcurrentHashMap<>();

  /**
   * Input options that hold ffmpeg to little more than playback speed, everything up to where the TV resumes first.
   * None when the TV didn't say where that is (it couldn't resume far in) or ffmpeg is older than 6.1.
   */
  private static List<String> throttle(String ffmpeg, String start) {
    Integer from = intOrNull(start);
    if (from == null || from < 0 || !CAN_BURST.computeIfAbsent(ffmpeg, f -> {
      try {
        Process p = new ProcessBuilder(f, "-hide_banner", "-h", "long").redirectErrorStream(true).start();
        try (var in = p.getInputStream()) {
          return new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8).contains("-readrate_initial_burst");
        } finally {
          p.destroy();
        }
      } catch (IOException e) {
        return false;
      }
    })) return List.of();
    return List.of("-readrate", "1.5", "-readrate_initial_burst", Long.toString(from + 120L));
  }

  private void endConversion(Conversion c) {
    synchronized (stateLock) { if (conversion == c) conversion = null; }
    c.end();
  }

  /** /hls/<token>/<file>: the converted stream. The random token is the access check (it is only given out with the PIN). */
  private void serveHls(HttpExchange ex) throws IOException {
    try {
      ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
      ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Range");
      if ("OPTIONS".equals(ex.getRequestMethod())) { ex.sendResponseHeaders(204, -1); return; }
      String[] parts = ex.getRequestURI().getPath().split("/");
      Conversion c;
      synchronized (stateLock) { c = conversion; }
      if (parts.length != 4 || c == null || !c.token().equals(parts[2]) || !parts[3].matches("[A-Za-z0-9_.-]+")) {
        ex.sendResponseHeaders(404, -1);
        return;
      }
      Path f = c.dir().resolve(parts[3]);
      if (!Files.isRegularFile(f)) { ex.sendResponseHeaders(404, -1); return; }
      lastUsed = System.currentTimeMillis();
      // The playlist is rewritten as ffmpeg goes, so it is read in one piece; listed segments no longer change.
      byte[] playlist = parts[3].endsWith(".m3u8") ? Files.readAllBytes(f) : null;
      ex.getResponseHeaders().set("Content-Type", parts[3].endsWith(".m3u8") ? "application/vnd.apple.mpegurl"
          : parts[3].endsWith(".mp4") ? "video/mp4" : "video/iso.segment");
      ex.getResponseHeaders().set("Cache-Control", "no-cache");
      ex.sendResponseHeaders(200, playlist != null ? playlist.length : Files.size(f));
      try (var out = ex.getResponseBody()) {
        if (playlist != null) out.write(playlist);
        else Files.copy(f, out);
      }
    } finally {
      ex.close();
    }
  }

  // ---------- Playback ----------

  private Map<String, Object> play(long mine, Object src, String tvHost, java.util.function.Consumer<String> progress,
                                   java.util.Set<String> audioOk, String pcBase, String start) throws IOException {
    if (src instanceof StremioAddons.Stream st) {
      if (st.isTorrent()) return playTorrent(mine, TorrentStreamer.magnetFor(st.infoHash(), st.sources()), st.fileIdx(), tvHost, progress, audioOk, pcBase, start);
      return relayed(mine, st.url(), Map.of(), tvHost, "stream", false);
    }
    if (src instanceof CloudStreamStreamer.DiscoveredStream ds) {
      PlayerOverlay.Source s = CloudStreamStreamer.resolveToPlayable(ds);
      return relayed(mine, s.url(), headersOf(s.props()), tvHost, "stream", false);
    }
    throw new IOException("unsupported source");
  }

  private Map<String, Object> playTorrent(long mine, String magnet, Integer fileIdx, String tvHost,
                                          java.util.function.Consumer<String> progress,
                                          java.util.Set<String> audioOk, String pcBase, String start) throws IOException {
    if (!TorrentStreamer.isAvailable()) {
      throw new IOException("Torrent streaming isn't available on this PC (" + Platform.displayName() + " " + Platform.arch() + ")");
    }
    synchronized (openLock) {
      if (!current(mine)) throw new IOException("Another stream was started"); // while this one waited its turn
      TorrentStreamer.installShutdownHook();
      TorrentStreamer.Stream s = TorrentStreamer.open(magnet, fileIdx, false, false, 90, progress,
          () -> !current(mine));
      publish(mine, () -> torrent = s, () -> { try { s.close(); } catch (Exception ignored) {} });
      Map<String, Object> converted = convertAudioIfNeeded(mine, s.url(), audioOk, pcBase, progress, start);
      if (converted != null) return converted;
      return relayed(mine, s.url(), Map.of(), tvHost, s.fileName(), false);
    }
  }

  /** {@code fromClient}: the TV named the address itself, so it must be on the internet, not on this PC or the LAN. */
  private Map<String, Object> relayed(long mine, String url, Map<String, String> headers, String tvHost, String name,
                                      boolean fromClient) throws IOException {
    // The relay can also serve files (casting one from this PC); a stream for the TV app is never one.
    if (!CastRelay.isHttpUrl(url)) throw new IOException("This source has no address the TV can play");
    CastRelay r = CastRelay.start(url, headers, tvHost, name, fromClient);
    publish(mine, () -> relay = r, r::close);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("url", r.url());
    m.put("mime", mimeOf(name + " " + url));
    m.put("subtitles", List.of());
    m.put("stream", mine);
    return m;
  }

  /** mpv-style props ("user-agent", "referrer", "http-header-fields") → HTTP request headers for the relay. */
  static Map<String, String> headersOf(Map<String, String> props) {
    return CastRelay.headersFromMpvProps(props);
  }

  static String mimeOf(String s) {
    String l = s.toLowerCase(Locale.ROOT);
    if (l.contains(".m3u8")) return "application/x-mpegURL";
    if (l.contains(".mkv")) return "video/x-matroska";
    if (l.contains(".webm")) return "video/webm";
    if (l.contains(".avi")) return "video/x-msvideo";
    return "video/mp4";
  }

  // ---------- Helpers ----------

  private static String deviceName() {
    try {
      return java.net.InetAddress.getLocalHost().getHostName();
    } catch (IOException e) {
      return Platform.displayName() + " PC";
    }
  }

  private static Integer intOrNull(String s) {
    try { return s == null ? null : Integer.valueOf(s); } catch (NumberFormatException e) { return null; }
  }

  private static Map<String, String> query(String raw) {
    Map<String, String> m = new LinkedHashMap<>();
    if (raw == null) return m;
    for (String p : raw.split("&")) {
      int e = p.indexOf('=');
      if (e <= 0) continue;
      m.put(URLDecoder.decode(p.substring(0, e), StandardCharsets.UTF_8), URLDecoder.decode(p.substring(e + 1), StandardCharsets.UTF_8));
    }
    return m;
  }

  private static void send(HttpExchange ex, int code, Object body) throws IOException {
    if (body == null) { ex.sendResponseHeaders(code, -1); return; }
    byte[] b = Json.write(body).getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    ex.sendResponseHeaders(code, b.length);
    try (OutputStream o = ex.getResponseBody()) { o.write(b); }
  }
}
