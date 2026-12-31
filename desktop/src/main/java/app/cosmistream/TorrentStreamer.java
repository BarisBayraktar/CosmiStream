package app.cosmistream;

import org.libtorrent4j.FileStorage;
import org.libtorrent4j.Priority;
import org.libtorrent4j.SessionHandle;
import org.libtorrent4j.SessionManager;
import org.libtorrent4j.SessionParams;
import org.libtorrent4j.SettingsPack;
import org.libtorrent4j.Sha1Hash;
import org.libtorrent4j.TorrentFlags;
import org.libtorrent4j.TorrentHandle;
import org.libtorrent4j.TorrentInfo;
import org.libtorrent4j.TorrentStatus;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Streams a single file of a torrent over a private loopback HTTP server so mpv can play it while it
 * downloads. Uses libtorrent4j (libtorrent 2.x) with sequential download, piece deadlines for the
 * read-ahead window, and blocking reads that wait until the requested pieces are verified on disk.
 */
final class TorrentStreamer {
  static final String LIBTORRENT4J_VERSION = "2.1.0-35";
  // Public trackers added to every torrent (incl. the list Nuvio ships): more trackers, peers found sooner.
  private static final List<String> FALLBACK_TRACKERS = List.of(
      "udp://tracker.opentrackr.org:1337/announce",
      "udp://open.demonii.com:1337/announce",
      "udp://open.stealth.si:80/announce",
      "udp://exodus.desync.com:6969/announce",
      "udp://explodie.org:6969/announce",
      "udp://tracker.torrent.eu.org:451/announce",
      "udp://zer0day.ch:1337/announce",
      "udp://tracker.publictracker.xyz:6969/announce",
      "http://tracker.renfei.net:8080/announce",
      "udp://udp.tracker.projectk.org:23333/announce",
      "udp://tracker.tryhackx.org:6969/announce",
      "udp://tracker.theoks.net:6969/announce",
      "udp://tracker.startwork.cv:1337/announce",
      "udp://tracker.qu.ax:6969/announce",
      "udp://tracker.plx.im:6969/announce",
      "udp://tracker.nyaa.vc:6969/announce",
      "udp://tracker.iperson.xyz:6969/announce",
      "udp://tracker.gmi.gd:6969/announce",
      "udp://tracker.fnix.net:6969/announce",
      "udp://tracker.flatuslifir.is:6969/announce",
      "udp://tracker.ducks.party:1984/announce",
      "udp://tracker.bluefrog.pw:2710/announce"
  );
  private static final Pattern VIDEO_EXT = Pattern.compile(".*\\.(mkv|mp4|m4v|avi|mov|webm|ts|m2ts|wmv|flv|mpg|mpeg)$", Pattern.CASE_INSENSITIVE);

  private static SessionManager session;
  private static boolean nativeReady;
  /** Streams currently open, keyed by infohash; at most one stream per torrent. Guarded by itself. */
  private static final Map<String, Stream> ACTIVE = new HashMap<>();
  /**
   * Torrents owned by the download manager (infohash -> handle + file), kept apart from streaming: a stream of such a
   * torrent attaches to the download (plays while it downloads) and never removes it or deletes its data. Guarded by
   * {@link #ACTIVE}.
   */
  private static final Map<String, Owned> DOWNLOADS = new HashMap<>();
  /** "Seed while watching" of the last stream / seeding finished downloads: both lift the upload cap. */
  private static boolean streamSeeding;
  private static boolean downloadSeeding;
  private static boolean shutdownHookInstalled;
  private static volatile String torrentProfile = "Default";
  private static volatile int customConnections = 250;
  private static volatile long cacheLimitBytes = 10L * 1024 * 1024 * 1024;

  /** A torrent the download manager added: its handle, metadata, the downloaded file and the save directory. */
  record Owned(TorrentHandle handle, TorrentInfo info, int fileIdx, Path saveDir) {}

  private TorrentStreamer() {}

  /**
   * Live statistics for the buffering / torrent-health UI.
   *
   * @param peers         connected peers (seeds included)
   * @param seeds         connected seeds
   * @param swarmSeeds    seeds in the swarm (tracker scrape, else known peers in the peer list; -1 unknown)
   * @param swarmPeers    leechers in the swarm (same sources; -1 unknown)
   * @param downloadRate  payload download rate, bytes/s
   * @param uploadRate    payload upload rate, bytes/s
   * @param bufferedPercent share of the first pieces of the file that are downloaded (startup buffer)
   * @param progress      0..1 progress of the selected file's torrent (wanted pieces)
   * @param availability  distributed copies of the torrent among connected peers (-1 when unknown)
   * @param state         libtorrent state name
   */
  record Stats(int peers, int seeds, int swarmSeeds, int swarmPeers, int downloadRate, int uploadRate,
               int bufferedPercent, float progress, float availability, String state) {
    static final Stats STOPPED = new Stats(0, 0, -1, -1, 0, 0, 0, 0f, -1f, "stopped");
  }

  static Path cacheRoot() {
    Path base = Platform.cacheBase();
    return base.resolve("cosmistream").resolve("torrents");
  }

  /** True when the libtorrent4j jars and a native library for this CPU are on the classpath. */
  /** Why torrent streaming isn't available here (for the error the user sees), or null when it is. */
  static String unavailableReason() {
    try {
      Class.forName("org.libtorrent4j.SessionManager", false, TorrentStreamer.class.getClassLoader());
    } catch (Throwable t) {
      return "the libtorrent4j library isn't on the class path (" + t.getClass().getSimpleName() + ")";
    }
    if (systemNative() == null && nativeResource() == null) {
      return "no libtorrent4j native library for " + Platform.displayName() + " " + Platform.arch()
          + " (looked for lib/" + Platform.arch() + "/" + Platform.nativeLibName("torrent4j") + ")";
    }
    return null;
  }

  static boolean isAvailable() {
    try {
      Class.forName("org.libtorrent4j.SessionManager", false, TorrentStreamer.class.getClassLoader());
    } catch (Throwable t) {
      return false;
    }
    return systemNative() != null || nativeResource() != null;
  }

  /**
   * A libtorrent4j native library installed by the distribution (GNU Guix builds it from source), given with
   * {@code -Dcosmistream.libtorrent4j=/gnu/store/…/lib/libtorrent4j.so}; null when unset or missing.
   */
  static Path systemNative() {
    String p = System.getProperty("cosmistream.libtorrent4j");
    if (p == null || p.isBlank()) return null;
    Path path = Paths.get(p);
    return Files.isRegularFile(path) ? path : null;
  }

  /**
   * The libtorrent4j native for this OS and CPU. Upstream jars use lib/&lt;arch&gt;/ (one OS per jar: GNU/Linux x86_64
   * and arm, Windows x86_64, macOS arm64), as does CosmiStream's own Intel macOS build (lib/x86_64/, in its own jar);
   * CosmiStream's FreeBSD / GNU/Hurd builds use lib/&lt;os&gt;-&lt;arch&gt;/.
   */
  static String nativeResource() {
    String arch = Platform.arch();
    String file = Platform.nativeLibName("torrent4j");
    List<String> candidates = new ArrayList<>();
    switch (Platform.OS) {
      case LINUX, WINDOWS, MAC -> candidates.add("lib/" + arch + "/" + file);
      case FREEBSD -> candidates.add("lib/freebsd-" + arch + "/" + file);
      case HURD -> candidates.add("lib/hurd-" + arch + "/" + file);
      default -> { }
    }
    ClassLoader cl = TorrentStreamer.class.getClassLoader();
    for (String res : candidates) if (cl.getResource(res) != null) return res;
    return null;
  }

  /** Extracts the bundled native library (verified by SHA-256 against the jar copy) and points libtorrent4j at it. */
  private static synchronized void ensureNative() throws IOException {
    if (nativeReady) return;
    Path sys = systemNative();
    if (sys != null) {
      System.setProperty("libtorrent4j.jni.path", sys.toAbsolutePath().toString());
      nativeReady = true;
      return;
    }
    String res = nativeResource();
    if (res == null) throw new IOException("Torrent streaming isn't available on " + Platform.displayName() + " "
        + Platform.arch() + " (no libtorrent4j native library for it)");
    byte[] lib;
    try (InputStream in = TorrentStreamer.class.getClassLoader().getResourceAsStream(res)) {
      if (in == null) throw new IOException("Missing " + res);
      lib = in.readAllBytes();
    }
    Path dir = cacheRoot().getParent().resolve("native");
    Files.createDirectories(dir);
    String ext = res.substring(res.lastIndexOf('.'));
    Path target = dir.resolve("libtorrent4j-" + LIBTORRENT4J_VERSION + "-" + Platform.OS.name().toLowerCase(Locale.ROOT) + ext);
    if (!Files.exists(target) || !sha256(Files.readAllBytes(target)).equals(sha256(lib))) {
      Path tmp = Files.createTempFile(dir, "lt4j", ext);
      Files.write(tmp, lib);
      Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
    System.setProperty("libtorrent4j.jni.path", target.toAbsolutePath().toString());
    nativeReady = true;
  }

  private static String sha256(byte[] data) {
    try {
      return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static synchronized SessionManager session(boolean seedWhileWatching) throws IOException {
    ensureNative();
    if (session == null) {
      SessionManager sm = new SessionManager(false);
      SettingsPack sp = new SettingsPack();
      tuneForStreaming(sp);
      SessionParams params = new SessionParams(sp);
      // POSIX disk I/O instead of libtorrent 2's mmap storage: the mmap backend installs process-wide
      // SIGSEGV/SIGBUS handlers that replace the JVM's own, which crashes the JVM (seen when stopping
      // the session after the Swing UI is up).
      params.setPosixDiskIO();
      sm.start(params);
      session = sm;
    }
    streamSeeding = seedWhileWatching;
    applyUploadLimit();
    return session;
  }

  /** DHT bootstrap routers: without them a fresh session takes much longer to find its first peers. */
  static final String DHT_BOOTSTRAP = "dht.libtorrent.org:25401,router.bittorrent.com:6881,router.utorrent.com:6881,"
      + "dht.transmissionbt.com:6881,router.bitcomet.com:6881";

  /**
   * Settings that get a stream going sooner: connect to many peers quickly at the start, give up on dead ones
   * fast, announce to every tracker at once instead of tier by tier, and re-request slow pieces sooner.
   */
  /** Router port mapping (UPnP / NAT-PMP); off unless Settings → Streaming → "Open router ports" is on. */
  static volatile boolean openPorts = false;

  static void tuneForStreaming(SettingsPack sp) {
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_upnp.swigValue(), openPorts);
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_natpmp.swigValue(), openPorts);
    String prof = torrentProfile == null ? "Default" : torrentProfile.toLowerCase(Locale.ROOT);
    // Peer timeouts follow Nuvio's streaming engine (3 s connect): dead peers are dropped fast so live ones fill in.
    int conns = 200, speed = 200, boost = 120, timeout = 3;
    switch (prof) {
      case "soft" -> { conns = 80; speed = 60; boost = 35; timeout = 5; }
      case "fast" -> { conns = 350; speed = 350; boost = 200; timeout = 3; }
      case "ultra fast" -> { conns = 500; speed = 500; boost = 200; timeout = 3; }
      case "custom" -> { conns = Math.max(40, Math.min(800, customConnections)); speed = conns; boost = Math.min(200, conns / 2); timeout = 3; }
      default -> {}
    }
    sp.setEnableDht(true);
    // Local peer discovery (LAN multicast only): peers on the same network are the fastest source.
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_lsd.swigValue(), true);
    sp.setDhtBootstrapNodes(DHT_BOOTSTRAP);
    sp.connectionsLimit(conns);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.connection_speed.swigValue(), speed);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.torrent_connect_boost.swigValue(), boost);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.peer_connect_timeout.swigValue(), timeout);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.min_reconnect_time.swigValue(), 4);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.request_timeout.swigValue(), 4);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.handshake_timeout.swigValue(), 20);
    // Short request queues (1 s worth, at most 64 blocks per peer): urgent pieces aren't stuck behind a slow
    // peer's backlog; a 100 ms tick lets deadlines and choking react quickly; TCP only (uTP is slower to ramp up).
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.request_queue_time.swigValue(), 1);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.max_out_request_queue.swigValue(), 64);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.tick_interval.swigValue(), 100);
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_outgoing_utp.swigValue(), false);
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.close_redundant_connections.swigValue(), false);
    // Never let estimated IP overhead of downloading eat into an upload limit (it delays our block requests).
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.rate_limit_ip_overhead.swigValue(), false);
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.smooth_connects.swigValue(), false);
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.announce_to_all_trackers.swigValue(), true);
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.announce_to_all_tiers.swigValue(), true);
    // Urgent pieces: only hand a whole piece to one peer if it can deliver it in ~5 s (default 20 s), so a slow
    // peer can't sit on the piece mpv is blocked on; time out a silent request after 10 s (default 20 s); and
    // allow duplicate block requests before every block is requested (non-strict end game) so the last blocks of
    // a deadline piece don't wait on the slowest peer.
    // 0: never hand a whole piece to one peer; its blocks spread over every peer, so a piece arrives sooner.
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.whole_pieces_threshold.swigValue(), 0);
    sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.piece_timeout.swigValue(), 10);
    sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.strict_end_game_mode.swigValue(), false);
  }

  /** Applies Torrent profile and cache size from Settings (takes effect immediately on an active session). */
  static synchronized void configure(String profile, String cacheSizeLabel, int customMaxConns) {
    torrentProfile = (profile == null || profile.isBlank()) ? "Default" : profile;
    customConnections = customMaxConns > 0 ? customMaxConns : 250;
    cacheLimitBytes = parseCacheBytes(cacheSizeLabel);
    if (session != null) {
      SettingsPack sp = new SettingsPack();
      tuneForStreaming(sp);
      session.applySettings(sp);
    }
    pruneCacheIfNeeded();
  }

  static long parseCacheBytes(String label) {
    if (label == null || label.isBlank()) return 10L * 1024 * 1024 * 1024;
    String l = label.toLowerCase(Locale.ROOT).replace(" ", "");
    if (l.contains("nocach") || l.equals("0")) return 0L;
    if (l.contains("unlimited") || l.contains("inf")) return Long.MAX_VALUE;
    if (l.startsWith("2g")) return 2L * 1024 * 1024 * 1024;
    if (l.startsWith("5g")) return 5L * 1024 * 1024 * 1024;
    if (l.startsWith("10g")) return 10L * 1024 * 1024 * 1024;
    if (l.startsWith("20g")) return 20L * 1024 * 1024 * 1024;
    return 10L * 1024 * 1024 * 1024;
  }

  /** Prunes oldest inactive torrent cache folders when disk usage exceeds the configured cache size. */
  static void pruneCacheIfNeeded() {
    long limit = cacheLimitBytes;
    if (limit == Long.MAX_VALUE) return;
    Path root = cacheRoot();
    if (!Files.isDirectory(root)) return;
    try (var st = Files.list(root)) {
      List<Path> dirs = new ArrayList<>(st.toList());
      long total = 0L;
      Map<Path, Long> sizes = new HashMap<>();
      Map<Path, Long> mtimes = new HashMap<>();
      for (Path d : dirs) {
        long sz = dirSize(d);
        sizes.put(d, sz);
        total += sz;
        try { mtimes.put(d, Files.getLastModifiedTime(d).toMillis()); } catch (IOException e) { mtimes.put(d, 0L); }
      }
      if (total <= limit) return;
      dirs.sort(Comparator.comparingLong(d -> mtimes.getOrDefault(d, 0L)));
      synchronized (ACTIVE) {
        for (Path d : dirs) {
          if (total <= limit) break;
          String name = d.getFileName().toString().toLowerCase(Locale.ROOT);
          if (ACTIVE.containsKey(name) || DOWNLOADS.containsKey(name)) continue;
          deleteTree(d);
          total -= sizes.getOrDefault(d, 0L);
        }
      }
    } catch (IOException ignored) {}
  }

  private static long dirSize(Path p) {
    if (!Files.exists(p)) return 0L;
    if (Files.isRegularFile(p)) {
      try { return Files.size(p); } catch (IOException e) { return 0L; }
    }
    long sum = 0L;
    try (var walk = Files.walk(p)) {
      for (Path f : walk.toList()) {
        if (Files.isRegularFile(f)) {
          try { sum += Files.size(f); } catch (IOException ignored) {}
        }
      }
    } catch (IOException ignored) {}
    return sum;
  }

  /**
   * Starts the session in the background so its DHT is warm by the time a stream is picked (called when a title's
   * page opens; does nothing if it is already running).
   */
  static void warmUp(boolean seedWhileWatching) {
    if (session != null) return;
    Thread t = new Thread(() -> {
      try {
        session(seedWhileWatching);
      } catch (Throwable ignored) {
        // the engine failed to load: playing a torrent reports it
      }
    }, "cosmistream-torrent-warmup");
    t.setDaemon(true);
    t.start();
  }

  /** The info hash (lower-case hex) of a magnet link, or null when it has none in hex form. */
  static String hashOf(String magnet) {
    java.util.regex.Matcher m = Pattern.compile("xt=urn:btih:([0-9a-fA-F]{40})").matcher(magnet);
    return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : null;
  }

  /** The shared session for the download manager (does not change the streaming upload policy). */
  static synchronized SessionManager downloadSession() throws IOException {
    ensureNative();
    if (session == null) session(streamSeeding);
    return session;
  }

  /** Finished downloads that keep seeding lift the upload cap (until the app exits). */
  static synchronized void setDownloadSeeding(boolean seeding) {
    downloadSeeding = seeding;
    if (session != null) applyUploadLimit();
  }

  private static void applyUploadLimit() {
    // No upload cap while streaming (as on Android). A cap throttles the download itself: libtorrent counts the
    // TCP/IP overhead of incoming data and the request messages against the upload limit, so 32 KB/s held a
    // 3-4 MB/s stream to ~0.6 MB/s. "Seed while watching" off still means nothing is shared after playback ends.
    session.uploadRateLimit(0);
  }

  /** Stops the session (and with it any seeding) when the JVM exits; deletes the streaming cache only. */
  static synchronized void installShutdownHook() {
    if (shutdownHookInstalled) return;
    shutdownHookInstalled = true;
    Runtime.getRuntime().addShutdownHook(new Thread(() -> shutdown(false), "cosmistream-torrent-exit"));
  }

  // ---------------------------------------------------------------- metadata cache

  private static Path metaCacheDir() { return cacheRoot().resolve(".meta-cache"); }

  /** Cached .torrent for {@code hash} (checked to have that info hash), or null: replays skip the metadata fetch. */
  static TorrentInfo cachedMetadata(String hash) {
    Path f = metaCacheDir().resolve(hash.toLowerCase(Locale.ROOT) + ".torrent");
    if (!Files.isRegularFile(f)) return null;
    try {
      TorrentInfo ti = new TorrentInfo(Files.readAllBytes(f));
      if (!ti.infoHash().toHex().equalsIgnoreCase(hash)) return null;
      Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
      return ti;
    } catch (IOException | RuntimeException ex) {
      try { Files.deleteIfExists(f); } catch (IOException ignored) {}
      return null;
    }
  }

  /** Remembers a torrent's metadata as a minimal .torrent ("d4:info…e"); trackers come from the magnet. */
  static void saveMetadata(String hash, TorrentInfo ti) {
    try {
      org.libtorrent4j.swig.byte_span span = ti.swig().get_info_section();
      int n = (int) span.size();
      if (n <= 0 || n > 16 * 1024 * 1024) return;
      byte[] info = new byte[n];
      for (int i = 0; i < n; i++) info[i] = span.at(i);
      saveMetadataBytes(hash, info, true);
    } catch (RuntimeException | LinkageError ignored) {
      // the cache is only an optimisation
    }
  }

  /** {@code data} is a whole .torrent, or (wrapInfo) just its info dictionary. Kept only if the hash matches. */
  static void saveMetadataBytes(String hash, byte[] data, boolean wrapInfo) {
    try {
      byte[] torrent = data;
      if (wrapInfo) {
        byte[] head = "d4:info".getBytes(StandardCharsets.US_ASCII);
        torrent = new byte[head.length + data.length + 1];
        System.arraycopy(head, 0, torrent, 0, head.length);
        System.arraycopy(data, 0, torrent, head.length, data.length);
        torrent[torrent.length - 1] = 'e';
      }
      if (!new TorrentInfo(torrent).infoHash().toHex().equalsIgnoreCase(hash)) return;
      Path dir = metaCacheDir();
      Files.createDirectories(dir);
      Path f = dir.resolve(hash.toLowerCase(Locale.ROOT) + ".torrent");
      Path tmp = dir.resolve(f.getFileName() + ".tmp");
      Files.write(tmp, torrent);
      Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
      pruneMetaCache(dir);
    } catch (IOException | RuntimeException ignored) {
      // the cache is only an optimisation
    }
  }

  private static void pruneMetaCache(Path dir) {
    try (var s = Files.list(dir)) {
      List<Path> all = s.filter(p -> p.getFileName().toString().endsWith(".torrent")).sorted(Comparator.comparingLong(p -> {
        try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return 0L; }
      })).toList();
      for (int i = 0; i < all.size() - 500; i++) Files.deleteIfExists(all.get(i)); // keep the 500 newest
    } catch (IOException ignored) {}
  }

  /** Metadata fetches started ahead of time (hovering a torrent row), by info hash. */
  private static final Map<String, java.util.concurrent.CompletableFuture<Void>> PREFETCH = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * Fetches and caches a torrent's metadata in the background (a few KB from its peers), so pressing Play
   * starts downloading video at once instead of first waiting for the torrent info. No-op when cached.
   */
  static void prefetchMetadata(String magnet) {
    String hash = hashOf(magnet);
    if (hash == null || cachedMetadata(hash) != null) return;
    synchronized (ACTIVE) { if (ACTIVE.containsKey(hash)) return; }
    PREFETCH.computeIfAbsent(hash, h -> java.util.concurrent.CompletableFuture.runAsync(() -> {
      try {
        byte[] data = fetchMetadata(magnet, 25);
        saveMetadataBytes(h, data, false);
      } catch (IOException | RuntimeException | LinkageError ignored) {
        // no peers yet: Play fetches it as usual
      } finally {
        PREFETCH.remove(h);
      }
    }));
  }

  /** Lets a running prefetch of {@code hash} finish (it saves the metadata) before the stream adds the torrent. */
  private static void awaitPrefetch(String hash, int maxSeconds) {
    java.util.concurrent.CompletableFuture<Void> f = PREFETCH.get(hash);
    if (f == null) return;
    try {
      f.get(maxSeconds, java.util.concurrent.TimeUnit.SECONDS);
    } catch (Exception ignored) {
      // timed out / failed: continue with the magnet
    }
  }

  /** The tr= trackers of a magnet link. */
  static List<String> magnetTrackers(String magnet) {
    List<String> out = new ArrayList<>();
    int q = magnet.indexOf('?');
    if (q < 0) return out;
    for (String p : magnet.substring(q + 1).split("&")) {
      if (!p.startsWith("tr=")) continue;
      try {
        out.add(java.net.URLDecoder.decode(p.substring(3), StandardCharsets.UTF_8));
      } catch (IllegalArgumentException ignored) {}
    }
    return out;
  }

  /** Fetches a magnet's metadata (the .torrent bytes) with the shared session. Blocking. */
  static byte[] fetchMetadata(String magnet, int timeoutSec) throws IOException {
    SessionManager sm = downloadSession();
    Path tmp = cacheRoot().resolve(".meta");
    Files.createDirectories(tmp);
    byte[] data = sm.fetchMagnet(magnet, timeoutSec, tmp.toFile());
    if (data == null) throw new IOException("Could not fetch torrent metadata within " + timeoutSec + "s (no reachable peers?)");
    return data;
  }

  /**
   * Marks {@code hash} as owned by the download manager. A stream of the same torrent that is playing is closed first
   * (and libtorrent given time to drop it), so its cleanup can't remove the download's torrent or data.
   */
  static void claimForDownload(String hash) {
    Stream previous;
    synchronized (ACTIVE) {
      previous = ACTIVE.get(hash);
      if (previous != null && !previous.owned) previous = null; // already attached to a download
      if (previous != null) ACTIVE.remove(hash);
      DOWNLOADS.put(hash, new Owned(null, null, -1, null));
    }
    if (previous != null) {
      previous.close();
      SessionManager sm = session;
      for (int i = 0; sm != null && i < 50; i++) {
        TorrentHandle old = sm.find(Sha1Hash.parseHex(hash));
        if (old == null || !old.isValid()) break;
        sleep(100);
      }
    }
  }

  static void registerDownload(String hash, TorrentHandle th, TorrentInfo ti, int fileIdx, Path saveDir) {
    synchronized (ACTIVE) { DOWNLOADS.put(hash, new Owned(th, ti, fileIdx, saveDir)); }
  }

  static void unregisterDownload(String hash) {
    Stream attached;
    synchronized (ACTIVE) {
      DOWNLOADS.remove(hash);
      attached = ACTIVE.get(hash);
      if (attached != null && attached.owned) attached = null;
    }
    if (attached != null) attached.close();
  }

  static boolean isOwnedByDownload(String hash) {
    synchronized (ACTIVE) { return DOWNLOADS.containsKey(hash); }
  }

  /**
   * A stream served from a torrent the download manager is downloading (play while downloading): reads wait for the
   * pieces like a normal stream, but closing it leaves the torrent and its data alone. Null when not downloading.
   */
  static Stream attach(String hash) throws IOException {
    Owned o;
    synchronized (ACTIVE) { o = DOWNLOADS.get(hash); }
    if (o == null || o.handle() == null || !o.handle().isValid()) return null;
    SessionManager sm = downloadSession();
    Stream previous;
    synchronized (ACTIVE) { previous = ACTIVE.remove(hash); }
    if (previous != null) previous.close();
    Stream s = new Stream(sm, o.handle(), o.info(), o.fileIdx(), o.saveDir(), hash, true, false);
    synchronized (ACTIVE) { ACTIVE.put(hash, s); }
    s.prioritizeEdges();
    s.startServer();
    return s;
  }

  /** Live stats of a torrent handle (shared with the download manager's progress UI). */
  static Stats statsOf(TorrentHandle th) {
    try {
      TorrentStatus st = th.status();
      int swarmSeeds = st.numComplete() >= 0 ? st.numComplete() : st.listSeeds();
      int swarmPeers = st.numIncomplete() >= 0 ? st.numIncomplete() : Math.max(0, st.listPeers() - st.listSeeds());
      return new Stats(st.numPeers(), st.numSeeds(), swarmSeeds, swarmPeers, st.downloadPayloadRate(),
          st.uploadPayloadRate(), 0, st.progress(), -1f, String.valueOf(st.state()));
    } catch (Throwable t) {
      return Stats.STOPPED;
    }
  }

  /** Stops the session; deletes cached torrent data unless {@code keepCache}. */
  static synchronized void shutdown(boolean keepCache) {
    if (session != null) {
      try { session.stop(); } catch (Throwable ignored) {}
      session = null;
    }
    if (!keepCache) deleteTree(cacheRoot());
  }

  static String magnetFor(String infoHash, List<String> sources) {
    StringBuilder sb = new StringBuilder("magnet:?xt=urn:btih:").append(infoHash.toLowerCase(Locale.ROOT));
    java.util.LinkedHashSet<String> trackers = new java.util.LinkedHashSet<>();
    if (sources != null) {
      for (String s : sources) {
        if (s.startsWith("tracker:") && trackers.size() < 20) trackers.add(s.substring("tracker:".length()));
      }
    }
    trackers.addAll(FALLBACK_TRACKERS);
    for (String t : trackers) sb.append("&tr=").append(URLEncoder.encode(t, StandardCharsets.UTF_8));
    return sb.toString();
  }

  /** The trackers named in a magnet link. */
  static List<String> trackersOf(String magnet) {
    List<String> out = new ArrayList<>();
    int q = magnet.indexOf('?');
    for (String p : magnet.substring(q + 1).split("&")) {
      // libtorrent numbers them when there are several (tr.1=).
      if (p.matches("tr(\\.\\d+)?=.+")) out.add(java.net.URLDecoder.decode(p.substring(p.indexOf('=') + 1), StandardCharsets.UTF_8));
    }
    return out;
  }

  /**
   * Fetches metadata and starts streaming. Blocking (call off the EDT).
   *
   * @param magnet   magnet URI (see {@link #magnetFor})
   * @param fileIdx  file index from the add-on, or null to pick the largest video file
   */
  static Stream open(String magnet, Integer fileIdx, boolean seedWhileWatching, boolean keepCache,
                     int metadataTimeoutSec, Consumer<String> progress) throws IOException {
    return open(magnet, fileIdx, seedWhileWatching, keepCache, metadataTimeoutSec, progress, null);
  }

  /**
   * As above; {@code cancelled} (may be null) is polled between steps so a user who backs out does not
   * end up with a torrent added after the fact. Throws {@link java.io.InterruptedIOException} when cancelled.
   */
  static Stream open(String magnet, Integer fileIdx, boolean seedWhileWatching, boolean keepCache,
                     int metadataTimeoutSec, Consumer<String> progress, BooleanSupplier cancelled) throws IOException {
    SessionManager sm = session(seedWhileWatching);
    String knownHash = hashOf(magnet);
    if (knownHash != null) return openDirect(sm, magnet, knownHash, fileIdx, keepCache, metadataTimeoutSec, progress, cancelled);
    report(progress, "Finding peers and fetching torrent metadata...");
    Path tmp = cacheRoot().resolve(".meta");
    Files.createDirectories(tmp);
    byte[] data = sm.fetchMagnet(magnet, metadataTimeoutSec, tmp.toFile());
    checkCancelled(cancelled);
    if (data == null) throw new IOException("Could not fetch torrent metadata within " + metadataTimeoutSec + "s (no reachable peers?)");
    TorrentInfo ti = new TorrentInfo(data);
    FileStorage fs = ti.files();
    int idx = chooseFile(fs, fileIdx);
    String hash = ti.infoHash().toHex();
    Sha1Hash sha = Sha1Hash.parseHex(hash);
    Path saveDir = cacheRoot().resolve(hash);
    if (isOwnedByDownload(hash)) {
      // Being downloaded: stream from the download instead of adding it again (and later deleting its data).
      Stream attached = attach(hash);
      if (attached != null) {
        checkCancelled(cancelled);
        return attached;
      }
      throw new IOException("This torrent is being prepared for download; try again in a moment, or play it from Downloads.");
    }

    // Same torrent already streaming (e.g. next episode of a season pack): close it and wait until
    // libtorrent has really dropped it, so its removal/cleanup can't race the new download.
    Stream previous;
    synchronized (ACTIVE) { previous = ACTIVE.remove(hash); }
    if (previous != null) {
      previous.close();
      for (int i = 0; i < 50; i++) {
        TorrentHandle old = sm.find(sha);
        if (old == null || !old.isValid()) break;
        sleep(100);
      }
    }
    checkCancelled(cancelled);
    Files.createDirectories(saveDir);
    requireSpace(saveDir, fs, idx);

    Priority[] prios = Priority.array(Priority.IGNORE, ti.numFiles());
    prios[idx] = Priority.DEFAULT;
    report(progress, "Starting download of " + fs.fileName(idx) + "...");
    sm.download(ti, saveDir.toFile(), null, prios, null, TorrentFlags.SEQUENTIAL_DOWNLOAD);
    Stream stream = null;
    try {
      TorrentHandle th = null;
      for (int i = 0; i < 100 && (th == null || !th.isValid()); i++) {
        th = sm.find(sha);
        if (th == null || !th.isValid()) sleep(100);
      }
      if (th == null || !th.isValid()) throw new IOException("Torrent could not be added");
      th.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD);
      th.prioritizeFiles(prios);
      th.resume();

      stream = new Stream(sm, th, ti, idx, saveDir, hash, keepCache, true);
      synchronized (ACTIVE) { ACTIVE.put(hash, stream); }
      stream.prioritizeEdges();
      stream.startServer();
      checkCancelled(cancelled);
      return stream;
    } catch (IOException | RuntimeException ex) {
      // Don't leave a torrent downloading/seeding in the session with nothing able to close it.
      if (stream != null) {
        stream.close();
      } else {
        try {
          TorrentHandle th = sm.find(sha);
          if (th != null && th.isValid()) {
            if (keepCache) sm.remove(th); else sm.remove(th, SessionHandle.DELETE_FILES);
          }
        } catch (Throwable ignored) {}
        if (!keepCache) scheduleCleanup(hash, saveDir);
      }
      throw ex;
    }
  }

  /**
   * Adds the magnet itself and waits for its metadata on that torrent, so the peers found meanwhile keep
   * downloading (fetching the metadata separately and re-adding the torrent dropped them and started over).
   */
  private static Stream openDirect(SessionManager sm, String magnet, String hash, Integer fileIdx, boolean keepCache,
                                   int metadataTimeoutSec, Consumer<String> progress, BooleanSupplier cancelled)
      throws IOException {
    Sha1Hash sha = Sha1Hash.parseHex(hash);
    if (isOwnedByDownload(hash)) {
      Stream attached = attach(hash);
      if (attached != null) {
        checkCancelled(cancelled);
        return attached;
      }
      throw new IOException("This torrent is being prepared for download; try again in a moment, or play it from Downloads.");
    }
    Stream previous;
    synchronized (ACTIVE) { previous = ACTIVE.remove(hash); }
    if (previous != null) {
      previous.close();
      for (int i = 0; i < 50; i++) {
        TorrentHandle old = sm.find(sha);
        if (old == null || !old.isValid()) break;
        sleep(100);
      }
    }
    checkCancelled(cancelled);
    Path saveDir = cacheRoot().resolve(hash);
    Files.createDirectories(saveDir);
    report(progress, "Finding peers...");
    awaitPrefetch(hash, Math.max(5, metadataTimeoutSec)); // a hover prefetch may be about to deliver the metadata
    TorrentInfo cachedInfo = cachedMetadata(hash);
    if (cachedInfo != null) {
      // Seen before: add with the remembered metadata, so peers can be asked for data right away.
      Priority[] start = Priority.array(Priority.IGNORE, cachedInfo.numFiles());
      int first = chooseFile(cachedInfo.files(), fileIdx);
      requireSpace(saveDir, cachedInfo.files(), first);
      start[first] = Priority.DEFAULT;
      sm.download(cachedInfo, saveDir.toFile(), null, start, null, TorrentFlags.SEQUENTIAL_DOWNLOAD);
    } else {
      sm.download(magnet, saveDir.toFile(), TorrentFlags.SEQUENTIAL_DOWNLOAD);
    }
    Stream stream = null;
    try {
      TorrentHandle th = null;
      for (int i = 0; i < 100 && (th == null || !th.isValid()); i++) {
        th = sm.find(sha);
        if (th == null || !th.isValid()) sleep(100);
      }
      if (th == null || !th.isValid()) throw new IOException("Torrent could not be added");
      if (cachedInfo != null) {
        for (String tr : magnetTrackers(magnet)) {
          try { th.addTracker(new org.libtorrent4j.AnnounceEntry(tr)); } catch (RuntimeException ignored) {}
        }
      }
      th.resume();
      long deadline = System.currentTimeMillis() + metadataTimeoutSec * 1000L;
      while (!th.status().hasMetadata()) {
        checkCancelled(cancelled);
        if (System.currentTimeMillis() > deadline) {
          throw new IOException("Could not fetch torrent metadata within " + metadataTimeoutSec + "s (no reachable peers?)");
        }
        int peers = th.status().numPeers();
        report(progress, peers > 0 ? "Fetching torrent info from " + peers + (peers == 1 ? " peer..." : " peers...")
            : "Finding peers...");
        sleep(150);
      }
      TorrentInfo ti = th.torrentFile();
      if (ti == null) throw new IOException("Torrent metadata unavailable");
      if (cachedInfo == null) saveMetadata(hash, ti); // next time: no metadata fetch
      FileStorage fs = ti.files();
      int idx = chooseFile(fs, fileIdx);
      requireSpace(saveDir, fs, idx);
      Priority[] prios = Priority.array(Priority.IGNORE, ti.numFiles());
      prios[idx] = Priority.DEFAULT;
      th.prioritizeFiles(prios);
      th.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD);
      report(progress, "Starting " + fs.fileName(idx) + "...");
      stream = new Stream(sm, th, ti, idx, saveDir, hash, keepCache, true);
      synchronized (ACTIVE) { ACTIVE.put(hash, stream); }
      stream.prioritizeEdges();
      stream.startServer();
      checkCancelled(cancelled);
      return stream;
    } catch (IOException | RuntimeException ex) {
      if (stream != null) {
        stream.close();
      } else {
        try {
          TorrentHandle th = sm.find(sha);
          if (th != null && th.isValid()) {
            if (keepCache) sm.remove(th); else sm.remove(th, SessionHandle.DELETE_FILES);
          }
        } catch (Throwable ignored) {}
        if (!keepCache) scheduleCleanup(hash, saveDir);
      }
      throw ex;
    }
  }

  private static final long DISK_RESERVE = 64L * 1024 * 1024;

  /** Refuses a file the disk can't hold, instead of failing part way through playback. */
  private static void requireSpace(Path saveDir, FileStorage fs, int idx) throws IOException {
    long size = fs.fileSize(idx), have = 0, free;
    try {
      Path file = saveDir.resolve(fs.filePath(idx));
      if (Files.isRegularFile(file)) have = Math.min(size, Files.size(file));
      free = Files.getFileStore(saveDir).getUsableSpace();
      if (free + have >= size + DISK_RESERVE) return;
    } catch (IOException | RuntimeException ex) {
      return; // the free space is unknown: don't block playback on that
    }
    throw new IOException(I18n.t("Not enough disk space: needs %s, %s free").formatted(Downloads.size(size),
        Downloads.size(free)) + "\n" + saveDir);
  }

  private static void checkCancelled(BooleanSupplier cancelled) throws IOException {
    if (cancelled != null && cancelled.getAsBoolean()) throw new java.io.InterruptedIOException("Cancelled");
  }

  /** Deletes a torrent's cache dir shortly after removal, unless the same torrent was reopened meanwhile. */
  private static void scheduleCleanup(String hash, Path saveDir) {
    Thread cleanup = new Thread(() -> {
      sleep(1500);
      synchronized (ACTIVE) {
        if (ACTIVE.containsKey(hash) || DOWNLOADS.containsKey(hash)) return;
        deleteTree(saveDir);
      }
    }, "cosmistream-torrent-cleanup");
    cleanup.setDaemon(true);
    cleanup.start();
  }

  /**
   * Season / episode the opening thread is after (set around {@link #open} by the caller), so a season pack
   * whose add-on gave no file index plays that episode instead of the largest file. Null = no preference.
   */
  static final ThreadLocal<int[]> EPISODE_HINT = new ThreadLocal<>();

  /** True when {@code name} looks like episode {@code s}x{@code e} (S01E02, s1.e2, 1x02, S01 E02...). */
  static boolean matchesEpisode(String name, int s, int e) {
    String n = name == null ? "" : name;
    java.util.regex.Pattern p = java.util.regex.Pattern.compile(
        "(?i)(?:s0*" + s + "[ ._-]*e(?:p)?0*" + e + "|(?<!\\d)0*" + s + "x0*" + e + ")(?!\\d)");
    return p.matcher(n).find();
  }

  static int chooseFile(FileStorage fs, Integer fileIdx) {
    int n = fs.numFiles();
    if (fileIdx != null && fileIdx >= 0 && fileIdx < n && !fs.padFileAt(fileIdx)) return fileIdx;
    int[] ep = EPISODE_HINT.get();
    if (ep != null && ep[0] > 0 && ep[1] > 0) {
      int match = -1;
      long matchSize = -1;
      for (int i = 0; i < n; i++) {
        if (fs.padFileAt(i) || !VIDEO_EXT.matcher(fs.fileName(i)).matches()) continue;
        if (matchesEpisode(fs.filePath(i), ep[0], ep[1]) && fs.fileSize(i) > matchSize) {
          matchSize = fs.fileSize(i);
          match = i;
        }
      }
      if (match >= 0) return match;
    }
    int best = -1;
    long bestSize = -1;
    for (int pass = 0; pass < 2 && best < 0; pass++) {
      for (int i = 0; i < n; i++) {
        if (fs.padFileAt(i)) continue;
        if (pass == 0 && !VIDEO_EXT.matcher(fs.fileName(i)).matches()) continue;
        if (fs.fileSize(i) > bestSize) { bestSize = fs.fileSize(i); best = i; }
      }
    }
    return Math.max(0, best);
  }

  private static void report(Consumer<String> progress, String msg) {
    if (progress != null) progress.accept(msg);
  }

  private static void sleep(long ms) {
    try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
  }

  static void deleteTree(Path root) {
    if (!Files.exists(root)) return;
    try (var walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder()).forEach(p -> {
        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
      });
    } catch (IOException ignored) {}
  }

  /** An active torrent stream served at {@link #url()}. */
  static final class Stream implements Closeable {
    /** Give up on a piece after this long without any download progress. */
    private static final long STALL_TIMEOUT_MS = 180_000;
    private static final int MAX_CONNECTIONS = 8;
    private final SessionManager sm;
    private final TorrentHandle th;
    private final Path saveDir;
    private final String hash;
    private final Semaphore connections = new Semaphore(MAX_CONNECTIONS);
    private final boolean keepCache;
    /** False for streams attached to a download: closing them never removes the torrent. */
    private final boolean owned;
    private final int fileIdx;
    private final long fileOffset;
    private final long fileSize;
    private final int pieceLen;
    private final int firstPiece;
    private final int lastPiece;
    private final Path filePath;
    private final String fileName;
    private final String token;
    private ServerSocket server;
    private volatile boolean closed;

    // ---- Seek-aware piece scheduling (see replan()). Guarded by planLock. ----
    private static final int HEAD_EDGE_PIECES = 6;
    private static final int TAIL_EDGE_PIECES = 2;
    private static final int URGENT_SECONDS = 15;
    private final Object planLock = new Object();
    private final int numPieces;
    /** Pieces from the read position that get staggered deadlines (~URGENT_SECONDS of video). */
    private final int urgentPieces;
    /** Pieces after the urgent window kept wanted for readers behind the playhead (no deadline). */
    private final int readAheadPieces;
    /** Deadline step between consecutive urgent pieces (ms); half a piece's playback time. */
    private final int deadlineStepMs;
    /** Live HTTP readers: id -> piece being served. */
    private final Map<Long, Integer> readers = new HashMap<>();
    /** Reader positions the current plan was computed for. */
    private final Map<Long, Integer> planned = new HashMap<>();
    private long nextReaderId;
    /** Playhead: the piece of the most recent non-index-probe reader; kept when that reader disconnects. */
    private int anchor;
    private long anchorOwner = -1;
    private final java.util.Set<Integer> deadlined = new java.util.HashSet<>();
    private Priority[] lastPrios;

    private Stream(SessionManager sm, TorrentHandle th, TorrentInfo ti, int idx, Path saveDir, String hash, boolean keepCache,
                   boolean owned) {
      this.sm = sm;
      this.owned = owned;
      this.th = th;
      this.saveDir = saveDir;
      this.hash = hash;
      this.keepCache = keepCache;
      FileStorage fs = ti.files();
      this.fileIdx = idx;
      this.fileOffset = fs.fileOffset(idx);
      this.fileSize = fs.fileSize(idx);
      this.pieceLen = ti.pieceLength();
      this.firstPiece = (int) (fileOffset / pieceLen);
      this.lastPiece = (int) ((fileOffset + Math.max(0, fileSize - 1)) / pieceLen);
      this.filePath = Paths.get(fs.filePath(idx, saveDir.toAbsolutePath().toString()));
      this.fileName = fs.fileName(idx);
      this.numPieces = ti.numPieces();
      this.anchor = firstPiece;
      // Bitrate guess without a duration: episodes (< 3 GB) ~45 min, films ~110 min. Only sizes the windows.
      long bps = Math.max(250_000L, fileSize / (fileSize < (3L << 30) ? 2_700 : 6_600));
      long perPieceMs = Math.max(1, (long) pieceLen * 1000 / bps);
      int minUrgent = (int) Math.max(6, ((8L << 20) + pieceLen - 1) / pieceLen); // >= 8 MB ahead is urgent
      this.urgentPieces = (int) Math.max(minUrgent, Math.min(64, (bps * URGENT_SECONDS + pieceLen - 1) / pieceLen));
      this.readAheadPieces = Math.min(96, urgentPieces * 2);
      this.deadlineStepMs = (int) Math.max(40, Math.min(1_500, perPieceMs / 2));
      byte[] rnd = new byte[16];
      new SecureRandom().nextBytes(rnd);
      this.token = HexFormat.of().formatHex(rnd);
    }

    String fileName() { return fileName; }
    long fileSize() { return fileSize; }
    String infoHash() { return hash; }
    /** Which file of the torrent this is. */
    int fileIndex() { return fileIdx; }
    /** This stream reads a torrent that is already in Downloads. */
    boolean fromDownload() { return !owned; }

    /** A shareable magnet link for this torrent (with its trackers when libtorrent can build one). */
    String magnetUri() {
      try {
        String m = th.makeMagnetUri();
        if (m != null && m.startsWith("magnet:")) return m;
      } catch (Throwable ignored) {
        // Older libtorrent builds / a handle being torn down: fall back to the bare info hash.
      }
      return "magnet:?xt=urn:btih:" + hash + "&dn=" + URLEncoder.encode(fileName, StandardCharsets.UTF_8);
    }

    String url() {
      return "http://127.0.0.1:" + server.getLocalPort() + "/" + token + "/"
          + URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** True once the file's first piece (the container header) is on disk: mpv can start probing. */
    boolean headerReady() {
      try {
        return th.havePiece(firstPiece);
      } catch (Throwable t) {
        return false;
      }
    }

    /**
     * Initial plan: first pieces (container header) and last pieces (MP4 moov / MKV cues) first, plus the
     * urgent window from the start of the file.
     *
     * SEQUENTIAL_DOWNLOAD stays on for owned streams: libtorrent's sequential picker takes priority-7 pieces
     * first, then fills in index order from the first missing piece whose priority is not 0. Deadlines
     * (time-critical requests) override both. So replan() sets missing pieces behind the playhead to priority 0,
     * which moves that cursor to the playhead after a seek, instead of the old position soaking up every spare
     * request slot. (Measured with Sintel: dropping sequential and using a priority-7/6 window was slower, since
     * the picker then scatters requests across the whole window rarest-first.) Attached (download-manager)
     * streams keep the download's flags and priorities and only get deadlines.
     */
    void prioritizeEdges() {
      if (owned) {
        // Never let the session queue (active_downloads) pause or delay the torrent being watched.
        try { th.unsetFlags(TorrentFlags.AUTO_MANAGED); th.resume(); } catch (Throwable ignored) {}
      }
      synchronized (planLock) { replan(); }
    }

    /** True for reads in the last ~1% of the file: mpv's index probe (moov / cues), not the playhead. */
    private boolean isIndexProbe(int piece) {
      return piece > lastPiece - Math.max(TAIL_EDGE_PIECES, (lastPiece - firstPiece) / 100);
    }

    /** A new HTTP range request starting at {@code piece}; the newest non-probe request becomes the playhead. */
    private long registerReader(int piece) {
      synchronized (planLock) {
        long id = ++nextReaderId;
        readers.put(id, piece);
        if (!isIndexProbe(piece)) {
          anchorOwner = id;
          anchor = piece;
        }
        return id; // planned has no entry yet: the first advanceReader replans
      }
    }

    /**
     * Reader {@code id} is about to serve {@code piece}. Replans on a new request, when the reader has to wait
     * (it caught up with the download, or seeked), or after it moved a quarter window since the last plan.
     */
    private void advanceReader(long id, int piece, boolean waiting) {
      synchronized (planLock) {
        readers.put(id, piece);
        if (id == anchorOwner) anchor = piece;
        Integer at = planned.get(id);
        if (waiting || at == null || Math.abs(piece - at) >= Math.max(1, urgentPieces / 4)) replan();
      }
    }

    /** The request ended (finished, or mpv dropped it to seek). The playhead stays where it was. */
    private void unregisterReader(long id) {
      synchronized (planLock) {
        readers.remove(id);
        planned.remove(id);
        if (!closed) replan(); // drop that reader's window (e.g. a finished index probe)
      }
    }

    /**
     * Recomputes deadlines (and, for owned streams, piece priorities) from scratch: head/tail edges at priority 7
     * with deadlines until they are on disk; for the playhead and every live reader, staggered deadlines on the next
     * urgentPieces. Deadlines left over from an old position are reset so they stop competing for bandwidth.
     * Missing pieces behind the playhead get priority 0 so the sequential cursor restarts at the playhead (data
     * already on disk is never discarded; seeking back restores them). Concurrent readers each keep their own
     * window, so a second connection (mpv's index probe near the end) adds to the plan instead of replacing it.
     * Caller holds planLock.
     */
    private void replan() {
      try {
        if (closed || !th.isValid()) return;
        Map<Integer, Integer> want = new HashMap<>();
        List<Integer> edges = new ArrayList<>();
        int head = Math.min(HEAD_EDGE_PIECES, lastPiece - firstPiece + 1);
        for (int i = 0; i < head; i++) {
          if (!th.havePiece(firstPiece + i)) { want.merge(firstPiece + i, i * 150, Math::min); edges.add(firstPiece + i); }
        }
        for (int i = 0; i < TAIL_EDGE_PIECES && lastPiece - i >= firstPiece + head; i++) {
          if (!th.havePiece(lastPiece - i)) { want.merge(lastPiece - i, 400 + i * 150, Math::min); edges.add(lastPiece - i); }
        }
        java.util.Set<Integer> positions = new java.util.HashSet<>(readers.values());
        // Before mpv's first request only the edges are urgent (more deadlines would slow the header down).
        if (anchorOwner >= 0) positions.add(anchor);
        for (int pos : positions) {
          for (int k = 0; k < urgentPieces && pos + k <= lastPiece; k++) {
            int p = pos + k;
            if (!th.havePiece(p)) want.merge(p, 100 + k * deadlineStepMs, Math::min);
          }
        }
        for (int p : deadlined) {
          if (!want.containsKey(p)) th.resetPieceDeadline(p);
        }
        for (Map.Entry<Integer, Integer> e : want.entrySet()) th.setPieceDeadline(e.getKey(), e.getValue());
        deadlined.clear();
        deadlined.addAll(want.keySet());
        planned.clear();
        planned.putAll(readers);

        if (!owned) return;
        Priority[] pr = Priority.array(Priority.IGNORE, numPieces);
        // Quantised so the array (and prioritizePieces) only changes every quarter window of playhead movement.
        int q = Math.max(1, urgentPieces / 4);
        int behind = firstPiece + ((anchor - firstPiece) / q) * q;
        for (int p = behind; p <= lastPiece; p++) pr[p] = Priority.DEFAULT;
        for (int pos : positions) {
          for (int k = 0; k < urgentPieces + readAheadPieces && pos + k <= lastPiece; k++) pr[pos + k] = Priority.DEFAULT;
        }
        for (int p : edges) pr[p] = Priority.TOP_PRIORITY;
        if (!java.util.Arrays.equals(pr, lastPrios)) {
          th.prioritizePieces(pr);
          lastPrios = pr;
        }
      } catch (Throwable ignored) {
        // handle being torn down
      }
    }

    Stats stats() {
      try {
        TorrentStatus st = th.status(TorrentHandle.QUERY_DISTRIBUTED_COPIES);
        int want = Math.min(6, lastPiece - firstPiece + 1);
        int have = 0;
        for (int i = 0; i < want; i++) if (th.havePiece(firstPiece + i)) have++;
        // numComplete/numIncomplete come from tracker scrapes (-1 when no tracker reported them);
        // fall back to the peers libtorrent knows about (DHT/PEX/trackers), connected or not.
        int swarmSeeds = st.numComplete() >= 0 ? st.numComplete() : st.listSeeds();
        int swarmPeers = st.numIncomplete() >= 0 ? st.numIncomplete() : Math.max(0, st.listPeers() - st.listSeeds());
        return new Stats(st.numPeers(), st.numSeeds(), swarmSeeds, swarmPeers, st.downloadPayloadRate(),
            st.uploadPayloadRate(), want == 0 ? 100 : have * 100 / want, st.progress(), st.distributedCopies(),
            String.valueOf(st.state()));
      } catch (Throwable t) {
        return Stats.STOPPED;
      }
    }

    private void startServer() throws IOException {
      server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
      Thread t = new Thread(() -> {
        while (!closed) {
          try {
            Socket s = server.accept();
            if (!connections.tryAcquire()) {
              try { s.close(); } catch (IOException ignored) {}
              continue;
            }
            Thread h = new Thread(() -> {
              try { handle(s); } finally { connections.release(); }
            }, "cosmistream-torrent-http");
            h.setDaemon(true);
            h.start();
          } catch (IOException ex) {
            if (closed) return;
            sleep(200); // e.g. EMFILE: back off instead of spinning
          }
        }
      }, "cosmistream-torrent-accept");
      t.setDaemon(true);
      t.start();
    }

    private void handle(Socket s) {
      try (s) {
        s.setSoTimeout(30000);
        BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
        String requestLine = r.readLine();
        if (requestLine == null) return;
        String range = null;
        String line;
        while ((line = r.readLine()) != null && !line.isEmpty()) {
          int c = line.indexOf(':');
          if (c > 0 && line.substring(0, c).trim().equalsIgnoreCase("range")) range = line.substring(c + 1).trim();
        }
        String[] parts = requestLine.split(" ");
        OutputStream out = s.getOutputStream();
        if (parts.length < 2 || !(parts[0].equals("GET") || parts[0].equals("HEAD"))) {
          writeHead(out, "405 Method Not Allowed", "text/plain", 0, null);
          return;
        }
        if (!parts[1].startsWith("/" + token + "/")) {
          writeHead(out, "404 Not Found", "text/plain", 0, null);
          return;
        }
        long start = 0;
        long end = fileSize - 1;
        boolean partial = false;
        if (range != null) {
          Matcher m = RANGE.matcher(range);
          if (m.find()) {
            partial = true;
            try {
              if (!m.group(1).isEmpty()) {
                start = Long.parseLong(m.group(1));
                if (!m.group(2).isEmpty()) end = Math.min(end, Long.parseLong(m.group(2)));
              } else if (!m.group(2).isEmpty()) {
                start = Math.max(0, fileSize - Long.parseLong(m.group(2)));
              }
            } catch (NumberFormatException ex) {
              start = Long.MAX_VALUE; // absurd value -> 416 below
            }
          }
        }
        if (!partial && fileSize == 0) {
          writeHead(out, "200 OK", mimeType(fileName), 0, null);
          return;
        }
        if (start > end || start >= fileSize) {
          out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + fileSize
              + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
          return;
        }
        long len = end - start + 1;
        writeHead(out, partial ? "206 Partial Content" : "200 OK", mimeType(fileName), len,
            partial ? "bytes " + start + "-" + end + "/" + fileSize : null);
        if (parts[0].equals("HEAD")) return;
        streamRange(s, out, start, end);
      } catch (IOException | RuntimeException ignored) {
        // client went away (mpv seeks by reconnecting)
      }
    }

    private static void writeHead(OutputStream out, String status, String type, long len, String contentRange) throws IOException {
      StringBuilder sb = new StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
          .append("Content-Type: ").append(type).append("\r\n")
          .append("Accept-Ranges: bytes\r\n")
          .append("Content-Length: ").append(len).append("\r\n")
          .append("Connection: close\r\n");
      if (contentRange != null) sb.append("Content-Range: ").append(contentRange).append("\r\n");
      sb.append("\r\n");
      out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
      out.flush();
    }

    private static final Pattern RANGE = Pattern.compile("bytes=(\\d*)-(\\d*)");

    private void streamRange(Socket client, OutputStream out, long start, long end) throws IOException {
      byte[] buf = new byte[64 * 1024];
      long pos = start;
      RandomAccessFile raf = null;
      // Each Range request (mpv seeks by reconnecting) re-centres the plan on its offset.
      long reader = registerReader((int) ((fileOffset + start) / pieceLen));
      try {
        while (pos <= end && !closed) {
          int piece = (int) ((fileOffset + pos) / pieceLen);
          advanceReader(reader, piece, !th.havePiece(piece));
          waitForPiece(piece, client);
          if (closed) return;
          long pieceEndInFile = (long) (piece + 1) * pieceLen - fileOffset;
          long chunkEnd = Math.min(end + 1, Math.min(pieceEndInFile, fileSize));
          if (raf == null) raf = openFile();
          raf.seek(pos);
          while (pos < chunkEnd) {
            int n = raf.read(buf, 0, (int) Math.min(buf.length, chunkEnd - pos));
            if (n <= 0) throw new IOException("short read");
            out.write(buf, 0, n);
            pos += n;
          }
        }
        out.flush();
      } finally {
        unregisterReader(reader);
        if (raf != null) raf.close();
      }
    }

    private RandomAccessFile openFile() throws IOException {
      for (int i = 0; i < 100; i++) {
        if (Files.exists(filePath)) return new RandomAccessFile(filePath.toFile(), "r");
        sleep(100);
      }
      throw new IOException("Torrent file not created on disk");
    }

    /**
     * True once the client has closed its side (mpv drops the connection when it seeks). The client sends
     * nothing after its request headers, so a 1 ms read either times out (still connected) or hits EOF.
     */
    private static boolean clientGone(Socket client) {
      try {
        int old = client.getSoTimeout();
        client.setSoTimeout(1);
        try {
          return client.getInputStream().read() < 0;
        } finally {
          client.setSoTimeout(old);
        }
      } catch (java.net.SocketTimeoutException ex) {
        return false;
      } catch (IOException ex) {
        return true;
      }
    }

    /** Blocks until {@code piece} is on disk; deadlines/priorities were set by advanceReader. */
    private void waitForPiece(int piece, Socket client) throws IOException {
      if (th.havePiece(piece)) return;
      long lastDone = -1;
      long lastProgressAt = System.currentTimeMillis();
      int polls = 0;
      while (!closed && !th.havePiece(piece)) {
        if (!th.isValid()) throw new IOException("torrent removed");
        if (++polls % 16 == 0) {
          // Abandoned connection (seek / stop): free the thread instead of waiting on its piece.
          if (clientGone(client)) throw new IOException("client disconnected");
          TorrentStatus st = th.status();
          if (st.errorCode() != null && st.errorCode().isError()) {
            throw new IOException("torrent error: " + st.errorCode().getMessage());
          }
          long done = st.totalDone();
          long now = System.currentTimeMillis();
          if (done != lastDone) {
            lastDone = done;
            lastProgressAt = now;
          } else if (now - lastProgressAt > STALL_TIMEOUT_MS) {
            throw new IOException("download stalled (no peers?)");
          }
        }
        sleep(60);
      }
    }

    private static String mimeType(String name) {
      String n = name.toLowerCase(Locale.ROOT);
      if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
      if (n.endsWith(".mkv")) return "video/x-matroska";
      if (n.endsWith(".webm")) return "video/webm";
      if (n.endsWith(".avi")) return "video/x-msvideo";
      if (n.endsWith(".ts") || n.endsWith(".m2ts")) return "video/mp2t";
      return "application/octet-stream";
    }

    /** Stops serving, removes the torrent (stops any seeding) and deletes its data unless the cache is kept. */
    @Override
    public void close() {
      synchronized (this) {
        if (closed) return;
        closed = true;
      }
      synchronized (ACTIVE) { ACTIVE.remove(hash, this); }
      try { if (server != null) server.close(); } catch (IOException ignored) {}
      if (!owned) {
        // Attached to a download: the download manager owns the torrent and its data; just drop our deadlines.
        synchronized (planLock) {
          try { for (int p : deadlined) th.resetPieceDeadline(p); } catch (Throwable ignored) {}
          deadlined.clear();
        }
        return;
      }
      try {
        if (th.isValid()) {
          if (keepCache) sm.remove(th); else sm.remove(th, SessionHandle.DELETE_FILES);
        }
      } catch (Throwable ignored) {}
      if (!keepCache) scheduleCleanup(hash, saveDir);
    }
  }

  /** Headless self-test: java ... TorrentStreamer '<magnet>' — fetches metadata, starts the server, prints the URL. */
  public static void main(String[] args) throws Exception {
    String magnet = args.length > 0 ? args[0] : null;
    if (magnet == null) {
      System.err.println("usage: TorrentStreamer <magnet-uri>");
      System.exit(2);
    }
    System.out.println("available=" + isAvailable());
    Stream s = open(magnet, null, false, false, 120, System.out::println);
    System.out.println("file=" + s.fileName() + " size=" + s.fileSize());
    System.out.println("URL " + s.url());
    for (int i = 0; i < 600; i++) {
      Stats st = s.stats();
      System.out.println("stats peers=" + st.peers() + " seeds=" + st.seeds() + " swarm=" + st.swarmSeeds() + "/" + st.swarmPeers()
          + " avail=" + st.availability() + " up=" + st.uploadRate() + " rate=" + st.downloadRate() + " buffered=" + st.bufferedPercent() + "% progress=" + st.progress());
      Thread.sleep(2000);
      if (args.length > 1 && i * 2 >= Integer.parseInt(args[1])) break;
    }
    s.close();
    shutdown(false);
    System.exit(0);
  }
}
