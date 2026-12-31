package app.cosmistream;

import org.libtorrent4j.FileStorage;
import org.libtorrent4j.Priority;
import org.libtorrent4j.SessionHandle;
import org.libtorrent4j.SessionManager;
import org.libtorrent4j.Sha1Hash;
import org.libtorrent4j.TorrentFlags;
import org.libtorrent4j.TorrentHandle;
import org.libtorrent4j.TorrentInfo;
import org.libtorrent4j.TorrentStatus;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Offline downloads: direct HTTP(S) files (add-on streams, Jellyfin items) and single files of torrents.
 *
 * <p>HTTP downloads run on background threads, at most {@link #MAX_HTTP} at a time (the rest queue). They write to a
 * {@code .part} file next to the target, resume with HTTP Range requests (also after a restart), follow redirects
 * (dropping auth headers when the host changes), check the free disk space before they start, and are renamed
 * atomically when complete.
 *
 * <p>Torrent downloads use the shared libtorrent session of {@link TorrentStreamer}, but are registered as owned by
 * the download manager there, so streaming never removes them or deletes their data. The chosen file is downloaded
 * in normal (rarest-first) order into the download folder; the .torrent metadata is kept in the config dir so an
 * unfinished download is re-added after a restart (libtorrent rechecks the data already on disk).
 *
 * <p>The list is persisted as JSON ({@code downloads.json} in the config dir). Listeners are notified on the EDT when
 * items are added, removed or change state; progress fields are read by the UI on a timer.
 */
final class Downloads {
  static final int MAX_HTTP = 2;
  private static final long DISK_RESERVE = 64L * 1024 * 1024;
  private static final int MAX_REDIRECTS = 8;
  private static final String USER_AGENT = "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION + " (downloader)";

  enum Kind { HTTP, JELLYFIN, TORRENT, YTDLP }

  enum State {
    QUEUED("Queued"), CONNECTING("Starting"), DOWNLOADING("Downloading"), PAUSED("Paused"),
    COMPLETED("Finished"), FAILED("Failed");
    final String label;
    State(String label) { this.label = label; }
    boolean active() { return this == QUEUED || this == CONNECTING || this == DOWNLOADING; }
  }

  /** Supplies request headers (e.g. Jellyfin auth) for an item when its download starts; never persisted. */
  interface HeaderSource {
    Map<String, String> headers(Item item) throws IOException;
  }

  /** One download. Fields are written by the manager's threads and read by the UI (volatile, no locking). */
  static final class Item {
    final String id;
    final Kind kind;
    final long addedAt;
    volatile String title;
    /** Episode code ("S1 E2") or other secondary line; may be null. */
    volatile String episode;
    /** Where it came from: add-on name + quality, "Jellyfin", "Magnet link". */
    volatile String source;
    /** IMDb id of the title (artwork, Library), may be null. */
    volatile String mediaId;
    volatile String url;
    /** Headers the add-on's stream needs (e.g. a Referer), sent to the link's own host only. */
    volatile Map<String, String> headers = Map.of();
    volatile String jellyfinId;
    volatile String infoHash;
    volatile List<String> trackers = List.of();
    volatile Integer fileIdx;
    volatile String dir;
    volatile String fileName;
    /** Final absolute path (known once the server / torrent named the file). */
    volatile String path;
    volatile String etag;
    volatile String lastModified;
    /** yt-dlp downloads: "mode=video;height=1080;container=mkv;audio=m4a;subs=tr,en;chapters=1;thumb=1". */
    volatile String ytOptions;
    volatile State state = State.QUEUED;
    volatile String error;
    /** Transient sub-status ("Fetching metadata", "Checking files", "Seeding"). */
    volatile String note;
    volatile long total = -1;
    volatile long done;
    volatile long speed;
    volatile long uploadSpeed;
    volatile int peers;
    volatile int seeds;
    volatile boolean seeding;
    volatile long finishedAt;

    // runtime only
    private volatile boolean stopRequested;
    private volatile HttpURLConnection conn;
    private volatile TorrentHandle handle;
    private volatile boolean running;
    private volatile Process proc;

    Item(String id, Kind kind, long addedAt) {
      this.id = id;
      this.kind = kind;
      this.addedAt = addedAt;
    }

    boolean isTorrent() { return kind == Kind.TORRENT; }

    double progress() { return total > 0 ? Math.max(0, Math.min(1, done / (double) total)) : 0; }

    /** Seconds left, or -1 when unknown. */
    long etaSeconds() {
      long s = speed;
      return total > 0 && s > 0 ? Math.max(0, (total - done) / s) : -1;
    }

    /** A torrent that is downloading can already be streamed from its partial data. */
    boolean canPlayWhileDownloading() {
      return kind == Kind.TORRENT && handle != null && state == State.DOWNLOADING;
    }
  }

  private final Path listFile;
  private final Path metaDir;
  private final Supplier<Path> folder;
  private final BooleanSupplier seedAfter;
  private final HeaderSource headerSource;
  private final List<Item> items = new ArrayList<>(); // guarded by this
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
  private final ExecutorService writer = daemonPool(1, "cosmistream-downloads-save");
  private final ExecutorService torrentOps = daemonPool(3, "cosmistream-downloads-torrent");
  private ScheduledExecutorService poller;
  private long lastSave;

  Downloads(Path configDir, Supplier<Path> folder, BooleanSupplier seedAfter, HeaderSource headerSource) {
    this.listFile = configDir.resolve("downloads.json");
    this.metaDir = configDir.resolve("downloads");
    this.folder = folder;
    this.seedAfter = seedAfter;
    this.headerSource = headerSource;
    load();
  }

  private static ExecutorService daemonPool(int n, String name) {
    return Executors.newFixedThreadPool(n, r -> {
      Thread t = new Thread(r, name);
      t.setDaemon(true);
      return t;
    });
  }

  /** Default download folder: $XDG_VIDEOS_DIR (via xdg-user-dir) or ~/Videos, plus "CosmiStream". Blocking. */
  static Path defaultFolder() {
    Path home = Paths.get(System.getProperty("user.home"));
    Path videos = null;
    try {
      Process p = new ProcessBuilder("xdg-user-dir", "VIDEOS").redirectErrorStream(true).start();
      String out;
      try (InputStream in = p.getInputStream()) {
        out = new String(in.readNBytes(4096), StandardCharsets.UTF_8).trim();
      }
      if (p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0 && out.startsWith("/")) {
        Path v = Paths.get(out).toAbsolutePath().normalize();
        // xdg-user-dir answers $HOME when the directory isn't configured
        if (!v.equals(home.toAbsolutePath().normalize())) videos = v;
      }
    } catch (IOException | InterruptedException | InvalidPathException ignored) {
      // not installed: fall back below
    }
    if (videos == null) videos = home.resolve("Videos");
    return videos.resolve("CosmiStream");
  }

  // ---- listing / listeners ------------------------------------------------------------------------------

  synchronized List<Item> items() { return new ArrayList<>(items); }

  synchronized List<Item> completed() {
    List<Item> out = new ArrayList<>();
    for (Item it : items) if (it.state == State.COMPLETED && it.path != null) out.add(it);
    out.sort((a, b) -> Long.compare(b.finishedAt, a.finishedAt));
    return out;
  }

  synchronized Item byPath(String path) {
    for (Item it : items) if (path != null && path.equals(it.path)) return it;
    return null;
  }

  void addListener(Runnable r) { listeners.add(r); }

  void removeListener(Runnable r) { listeners.remove(r); }

  private void fire() {
    SwingUtilities.invokeLater(() -> { for (Runnable r : listeners) r.run(); });
  }

  // ---- adding -------------------------------------------------------------------------------------------

  /** Adds a direct HTTP(S) download; returns the existing item when the same URL is already in the list. */
  Item addHttp(String title, String episode, String source, String mediaId, String url) {
    return addHttp(title, episode, source, mediaId, url, Map.of());
  }

  /** As above, with the request headers the stream needs. */
  Item addHttp(String title, String episode, String source, String mediaId, String url, Map<String, String> headers) {
    return addUrl(Kind.HTTP, title, episode, source, mediaId, url, null, headers);
  }

  /** Adds a Jellyfin item download ({@code url} is /Items/{id}/Download, auth headers come from the header source). */
  Item addJellyfin(String title, String episode, String jellyfinId, String url) {
    return addUrl(Kind.JELLYFIN, title, episode, "Jellyfin", null, url, jellyfinId, Map.of());
  }

  private Item addUrl(Kind kind, String title, String episode, String source, String mediaId, String url, String jfId,
                      Map<String, String> headers) {
    if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
      throw new IllegalArgumentException("Only http(s) links can be downloaded");
    }
    Item it;
    synchronized (this) {
      for (Item e : items) if (url.equals(e.url) && e.kind == kind) return e;
      it = new Item(newId(), kind, System.currentTimeMillis());
      it.title = title;
      it.episode = episode;
      it.source = source;
      it.mediaId = mediaId;
      it.url = url;
      it.jellyfinId = jfId;
      it.headers = Map.copyOf(headers);
      items.add(0, it);
    }
    saveSoon(true);
    fire();
    pump();
    return it;
  }

  /**
   * Adds a YouTube download done by yt-dlp ({@code url} a youtube.com watch link, {@code options} see
   * {@link Item#ytOptions}); returns the existing item for the same link and options.
   */
  Item addYtDlp(String title, String episode, String source, String mediaId, String url, String options) {
    if (YouTube.videoIdOf(url) == null) throw new IllegalArgumentException("Not a YouTube video link");
    Item it;
    synchronized (this) {
      for (Item e : items) if (e.kind == Kind.YTDLP && url.equals(e.url) && java.util.Objects.equals(options, e.ytOptions)) return e;
      it = new Item(newId(), Kind.YTDLP, System.currentTimeMillis());
      it.title = title;
      it.episode = episode;
      it.source = source;
      it.mediaId = mediaId;
      it.url = url;
      it.ytOptions = options;
      items.add(0, it);
    }
    saveSoon(true);
    fire();
    pump();
    return it;
  }

  /** Adds a torrent file download; returns the existing item for the same torrent file. */
  Item addTorrent(String title, String episode, String source, String mediaId, String infoHash, List<String> trackers,
                  Integer fileIdx) {
    return addTorrent(title, episode, source, mediaId, infoHash, trackers, fileIdx, true);
  }

  /**
   * As above; with {@code startNow} false the download waits in the list until {@link #startWaiting} (or the next
   * start of the app): starting it would close the stream of this torrent that is playing.
   */
  Item addTorrent(String title, String episode, String source, String mediaId, String infoHash, List<String> trackers,
                  Integer fileIdx, boolean startNow) {
    String hash = infoHash.toLowerCase(Locale.ROOT);
    Item it;
    synchronized (this) {
      for (Item e : items) {
        if (e.kind == Kind.TORRENT && hash.equals(e.infoHash)) {
          if (java.util.Objects.equals(e.fileIdx, fileIdx) || fileIdx == null) return e;
          throw new IllegalStateException("Another file of this torrent is already in Downloads. "
              + "Finish or remove it first.");
        }
      }
      it = new Item(newId(), Kind.TORRENT, System.currentTimeMillis());
      it.title = title;
      it.episode = episode;
      it.source = source;
      it.mediaId = mediaId;
      it.infoHash = hash;
      it.trackers = trackers == null ? List.of() : List.copyOf(trackers);
      it.fileIdx = fileIdx;
      if (!startNow) it.note = "Starts when you close the player";
      items.add(0, it);
    }
    saveSoon(true);
    fire();
    if (startNow) startTorrent(it);
    return it;
  }

  /** Starts a torrent added with {@code startNow} false, unless it was paused or removed meanwhile. */
  void startWaiting(Item it) {
    if (it.state != State.QUEUED || !items().contains(it)) return;
    it.note = null;
    startTorrent(it);
  }

  /** Resumes unfinished downloads after a restart (paused ones stay paused). */
  void startUp() {
    for (Item it : items()) {
      if (!it.state.active()) continue;
      if (it.isTorrent()) startTorrent(it);
    }
    pump();
  }

  // ---- control ------------------------------------------------------------------------------------------

  void pause(Item it) {
    if (it.state == State.COMPLETED || it.state == State.PAUSED) return;
    it.stopRequested = true;
    it.state = State.PAUSED;
    it.speed = 0;
    it.note = null;
    if (it.isTorrent()) {
      TorrentHandle th = it.handle;
      if (th != null) {
        try {
          if (th.isValid()) {
            th.unsetFlags(TorrentFlags.AUTO_MANAGED);
            th.pause();
          }
        } catch (Throwable ignored) {}
      }
    } else {
      disconnect(it);
    }
    saveSoon(true);
    fire();
    pump();
  }

  void resume(Item it) {
    if (it.state != State.PAUSED && it.state != State.FAILED) return;
    it.error = null;
    it.stopRequested = false;
    if (it.isTorrent()) {
      TorrentHandle th = it.handle;
      boolean valid;
      try { valid = th != null && th.isValid(); } catch (Throwable t) { valid = false; }
      if (valid) {
        it.state = State.DOWNLOADING;
        th.resume();
      } else {
        it.state = State.QUEUED;
        startTorrent(it);
      }
    } else {
      it.state = State.QUEUED;
    }
    saveSoon(true);
    fire();
    pump();
  }

  /** Stops a download and deletes its partial data; the entry is removed. */
  void cancel(Item it) {
    remove(it, true);
  }

  /** Removes the entry; {@code deleteData} also deletes the file (finished or partial). */
  void remove(Item it, boolean deleteData) {
    synchronized (this) {
      if (!items.remove(it)) return;
    }
    it.stopRequested = true;
    disconnect(it);
    saveSoon(true);
    fire();
    pump();
    Runnable cleanup = () -> {
      if (it.isTorrent()) {
        TorrentHandle th = it.handle;
        it.handle = null;
        TorrentStreamer.unregisterDownload(it.infoHash);
        try {
          SessionManager sm = TorrentStreamer.downloadSession();
          if (th == null) th = sm.find(Sha1Hash.parseHex(it.infoHash));
          if (th != null && th.isValid()) {
            if (deleteData) sm.remove(th, SessionHandle.DELETE_FILES);
            else sm.remove(th);
          }
        } catch (Throwable ignored) {}
        if (deleteData) {
          sleep(800);
          deleteQuietly(it.path);
          deleteEmptyParents(it.path, it.dir);
        }
        deletePartsFile(it);
        try { Files.deleteIfExists(metaDir.resolve(it.infoHash + ".torrent")); } catch (IOException ignored) {}
        updateSeedingFlag();
      } else if (deleteData && it.kind == Kind.YTDLP) {
        for (int i = 0; i < 60 && it.running; i++) sleep(50);
        deleteYtDlpPartials(it);
        deleteQuietly(it.path);
      } else if (deleteData) {
        // give a running worker a moment to close its file
        for (int i = 0; i < 40 && it.running; i++) sleep(50);
        deleteQuietly(partOf(it));
        deleteQuietly(it.path);
      }
    };
    torrentOps.execute(cleanup);
  }

  private static void disconnect(Item it) {
    Process p = it.proc;
    if (p != null) {
      // yt-dlp may be running ffmpeg: stop the whole tree; its .part files stay for --continue
      p.descendants().forEach(ProcessHandle::destroy);
      p.destroy();
    }
    HttpURLConnection c = it.conn;
    if (c != null) {
      try { c.disconnect(); } catch (RuntimeException ignored) {}
    }
  }

  /** Starts queued HTTP downloads while fewer than {@link #MAX_HTTP} run. */
  private void pump() {
    List<Item> toStart = new ArrayList<>();
    synchronized (this) {
      int running = 0;
      for (Item it : items) if (!it.isTorrent() && it.running) running++;
      // oldest first
      for (int i = items.size() - 1; i >= 0 && running < MAX_HTTP; i--) {
        Item it = items.get(i);
        if (it.isTorrent() || it.running || it.state != State.QUEUED && it.state != State.CONNECTING
            && it.state != State.DOWNLOADING) continue;
        it.running = true;
        running++;
        toStart.add(it);
      }
    }
    for (Item it : toStart) {
      it.stopRequested = false;
      Thread t = it.kind == Kind.YTDLP ? new Thread(() -> runYtDlp(it), "cosmistream-download-ytdlp")
          : new Thread(() -> runHttp(it), "cosmistream-download-http");
      t.setDaemon(true);
      t.start();
    }
  }

  // ---- yt-dlp ------------------------------------------------------------------------------------------

  private static final String PROGRESS_PREFIX = "CSPROG ";
  private static final String PATH_PREFIX = "CSPATH ";

  /** Parsed {@link Item#ytOptions}. */
  static Map<String, String> ytOptions(String s) {
    Map<String, String> m = new LinkedHashMap<>();
    if (s != null) {
      for (String part : s.split(";")) {
        int eq = part.indexOf('=');
        if (eq > 0) m.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
      }
    }
    return m;
  }

  /**
   * The yt-dlp arguments for a download (format choice, post-processing). Merging, audio conversion and embedding
   * need ffmpeg; without it a single-file format is chosen and nothing is embedded.
   */
  static List<String> ytDlpArgs(Item it, Path dir, boolean ffmpeg) {
    Map<String, String> o = ytOptions(it.ytOptions);
    List<String> a = new ArrayList<>(List.of("--newline", "--progress", "--no-playlist", "--continue", "--part",
        "--progress-template", "download:" + PROGRESS_PREFIX
            + "%(progress.status)s %(progress.downloaded_bytes)s %(progress.total_bytes)s %(progress.total_bytes_estimate)s "
            + "%(progress.speed)s %(progress.eta)s %(info.format_id)s",
        "--print", "after_move:" + PATH_PREFIX + "%(filepath)s",
        "-P", dir.toString(), "-o", "%(title).150B [%(id)s].%(ext)s", "--windows-filenames"));
    boolean audio = "audio".equals(o.get("mode"));
    String height = o.getOrDefault("height", "best");
    String hf = height.matches("\\d{3,4}") ? "[height<=" + height + "]" : "";
    if (audio) {
      String fmt = o.getOrDefault("audio", "m4a");
      if (ffmpeg) {
        a.addAll(List.of("-f", "ba/b", "-x", "--audio-format", fmt.matches("m4a|opus|mp3") ? fmt : "m4a"));
      } else {
        a.addAll(List.of("-f", "ba[ext=m4a]/ba"));
      }
    } else if (ffmpeg) {
      String container = "mp4".equals(o.get("container")) ? "mp4" : "mkv";
      a.addAll(List.of("-f", "bv" + hf + "+ba/b" + hf + "/b", "--merge-output-format", container,
          // same resolution: prefer H.264 (+ AAC for mp4), which plays (hardware-decoded) almost everywhere
          "-S", "res,vcodec:h264" + ("mp4".equals(container) ? ",acodec:aac" : "")));
    } else {
      a.addAll(List.of("-f", "b" + hf + "/b"));
    }
    if (ffmpeg) {
      String subs = o.getOrDefault("subs", "");
      if (!subs.isBlank() && !audio && subs.matches("[A-Za-z0-9,_-]+")) {
        a.addAll(List.of("--sub-langs", subs, "--embed-subs"));
      }
      if ("1".equals(o.get("chapters"))) a.add("--embed-chapters");
      if ("1".equals(o.get("thumb"))) a.add("--embed-thumbnail");
    }
    a.add("--");
    a.add(it.url);
    return a;
  }

  private void runYtDlp(Item it) {
    try {
      it.state = State.CONNECTING;
      it.note = "Starting yt-dlp";
      fire();
      Path dir = it.dir != null ? Paths.get(it.dir) : folder.get();
      Files.createDirectories(dir);
      it.dir = dir.toString();
      if (YouTube.videoIdOf(it.url) == null) {
        fail(it, "Not a YouTube video link");
        return;
      }
      ProcessBuilder pb = new ProcessBuilder(YtDlp.command(ytDlpArgs(it, dir, YtDlp.ffmpegAvailable())));
      pb.redirectErrorStream(true);
      Process p = pb.start();
      p.getOutputStream().close();
      it.proc = p;
      if (it.stopRequested) disconnect(it);
      String lastError = null;
      String lastFormat = null;
      int stage = 0;
      long earlier = 0;
      long lastSaved = 0;
      try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = r.readLine()) != null) {
          if (line.startsWith(PROGRESS_PREFIX)) {
            String[] f = line.substring(PROGRESS_PREFIX.length()).trim().split("\\s+");
            // subtitles / thumbnails report no format id: they are not the media
            if (f.length < 7 || "NA".equals(f[6])) continue;
            if (lastFormat != null && !lastFormat.equals(f[6])) {
              earlier += Math.max(0, it.total - earlier);
              stage++;
            }
            lastFormat = f[6];
            long done = parseLong(f[1]);
            long total = parseLong(f[2]);
            if (total <= 0) total = parseLong(f[3]);
            it.state = State.DOWNLOADING;
            it.note = "finished".equals(f[0]) ? "Processing\u2026" : stage > 0 ? "Downloading audio (" + (stage + 1) + "/2)" : null;
            if (done >= 0) it.done = earlier + done;
            if (total > 0) it.total = earlier + total;
            long sp = parseLong(f[4]);
            it.speed = sp > 0 ? sp : 0;
            long now = System.currentTimeMillis();
            if (now - lastSaved > 5000) {
              lastSaved = now;
              saveSoon(false);
            }
          } else if (line.startsWith(PATH_PREFIX)) {
            String path = line.substring(PATH_PREFIX.length()).trim();
            if (LocalMedia.isAbsolute(path)) {
              it.path = path;
              it.fileName = Paths.get(path).getFileName().toString();
            }
          } else if (line.startsWith("[Merger]")) {
            it.note = "Merging video and audio";
            it.speed = 0;
            fire();
          } else if (line.startsWith("[ExtractAudio]")) {
            it.note = "Converting audio";
            it.speed = 0;
            fire();
          } else if (line.startsWith("[Embed") || line.startsWith("[FFmpegMetadata]")) {
            it.note = "Embedding subtitles / chapters / thumbnail";
            it.speed = 0;
            fire();
          } else if (line.startsWith("ERROR:")) {
            lastError = YtDlp.errorLine(line, 1);
          }
        }
      }
      int code = p.waitFor();
      if (it.stopRequested) return;
      if (code == 0 && it.path != null && Files.isRegularFile(Paths.get(it.path))) {
        it.total = Files.size(Paths.get(it.path));
        it.done = it.total;
        it.state = State.COMPLETED;
        it.finishedAt = System.currentTimeMillis();
        it.speed = 0;
        it.note = null;
        it.error = null;
        saveSoon(true);
        fire();
      } else {
        fail(it, lastError != null ? lastError : "yt-dlp failed (exit " + code + ")");
      }
    } catch (IOException ex) {
      fail(it, ex.getMessage() != null ? ex.getMessage() : ex.toString());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } finally {
      it.proc = null;
      it.running = false;
      it.speed = 0;
      pump();
    }
  }

  private static long parseLong(String s) {
    try {
      return (long) Double.parseDouble(s);
    } catch (NumberFormatException ex) {
      return -1;
    }
  }

  /** Removes yt-dlp's partial files of {@code it} ("<title> [<id>].f137.mp4.part", ".ytdl", temp fragments). */
  private static void deleteYtDlpPartials(Item it) {
    String id = YouTube.videoIdOf(it.url);
    if (id == null || it.dir == null) return;
    String marker = "[" + id + "]";
    try (var files = Files.list(Paths.get(it.dir))) {
      files.filter(f -> {
        String n = f.getFileName().toString();
        return n.contains(marker) && (n.endsWith(".part") || n.endsWith(".ytdl") || n.contains(".part-Frag")
            || n.matches(".*\\.f\\d+\\.[A-Za-z0-9]+$") || n.endsWith(".temp") || n.contains(".temp."));
      }).forEach(Downloads::deleteQuietly);
    } catch (IOException | InvalidPathException ignored) {
      // folder gone
    }
  }

  // ---- HTTP ---------------------------------------------------------------------------------------------

  private void runHttp(Item it) {
    int attempts = 0;
    try {
      while (!it.stopRequested) {
        long before = it.done;
        try {
          httpOnce(it);
          return;
        } catch (HttpStatusException ex) {
          fail(it, ex.getMessage());
          return;
        } catch (IOException ex) {
          if (it.stopRequested) return;
          if (it.done > before) attempts = 0; // made progress: the connection just dropped
          if (++attempts > 5) {
            fail(it, ex.getMessage() != null ? ex.getMessage() : ex.toString());
            return;
          }
          it.note = "Connection lost, retrying (" + attempts + "/5)";
          it.speed = 0;
          fire();
          sleep(Math.min(30_000, 1500L << attempts));
        } catch (RuntimeException ex) {
          fail(it, ex.toString());
          return;
        }
      }
    } finally {
      it.running = false;
      it.conn = null;
      it.speed = 0;
      pump();
    }
  }

  private static final class HttpStatusException extends IOException {
    HttpStatusException(String msg) { super(msg); }
  }

  private void fail(Item it, String msg) {
    if (it.stopRequested) return;
    it.state = State.FAILED;
    it.error = msg;
    it.note = null;
    it.speed = 0;
    saveSoon(true);
    fire();
  }

  private static Path partOf(Item it) {
    return it.path == null ? null : Paths.get(it.path + ".part");
  }

  private void httpOnce(Item it) throws IOException {
    if (it.state != State.DOWNLOADING) {
      it.state = State.CONNECTING;
      fire();
    }
    Path dir = it.dir != null ? Paths.get(it.dir) : folder.get();
    Files.createDirectories(dir);
    it.dir = dir.toString();
    Map<String, String> extra = it.kind == Kind.JELLYFIN && headerSource != null ? headerSource.headers(it) : it.headers;
    Path part = partOf(it);
    long have = part != null && Files.isRegularFile(part) ? Files.size(part) : 0;

    URL url = new URL(it.url);
    String origin = originOf(url);
    HttpURLConnection conn = null;
    int code = 0;
    for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
      conn = (HttpURLConnection) url.openConnection();
      conn.setInstanceFollowRedirects(false);
      conn.setConnectTimeout(15_000);
      conn.setReadTimeout(30_000);
      conn.setUseCaches(false);
      conn.setRequestProperty("User-Agent", USER_AGENT);
      conn.setRequestProperty("Accept-Encoding", "identity");
      if (originOf(url).equals(origin)) for (Map.Entry<String, String> h : extra.entrySet()) conn.setRequestProperty(h.getKey(), h.getValue());
      if (have > 0) {
        conn.setRequestProperty("Range", "bytes=" + have + "-");
        String validator = it.etag != null && !it.etag.startsWith("W/") ? it.etag : it.lastModified;
        if (validator != null) conn.setRequestProperty("If-Range", validator);
      }
      it.conn = conn;
      if (it.stopRequested) { conn.disconnect(); return; }
      code = conn.getResponseCode();
      if (code >= 300 && code < 400 && code != 304) {
        String loc = conn.getHeaderField("Location");
        conn.disconnect();
        if (loc == null) throw new HttpStatusException("Redirect without a location (HTTP " + code + ")");
        try {
          url = new URL(url, loc);
        } catch (java.net.MalformedURLException ex) {
          throw new HttpStatusException("Invalid redirect");
        }
        if (!url.getProtocol().equals("http") && !url.getProtocol().equals("https")) {
          throw new HttpStatusException("Redirect to an unsupported link");
        }
        continue;
      }
      break;
    }
    if (code >= 300 && code < 400) throw new HttpStatusException("Too many redirects");
    try {
      if (code == 416 && have > 0) {
        long full = totalFromContentRange(conn.getHeaderField("Content-Range"));
        if (full == have && (it.total <= 0 || it.total == full)) {
          it.total = have;
          it.done = have;
          finishHttp(it, part);
          return;
        }
        Files.deleteIfExists(part); // the server's file changed: start over
        it.done = 0;
        throw new IOException("Restarting download");
      }
      if (code == 401 || code == 403) throw new HttpStatusException("Access denied (HTTP " + code + ")");
      if (code == 404 || code == 410) throw new HttpStatusException("The file is no longer available (HTTP " + code + ")");
      if (code >= 400 && code < 500) throw new HttpStatusException("The server refused the download (HTTP " + code + ")");
      if (code >= 500) throw new IOException("Server error (HTTP " + code + ")");
      if (code != 200 && code != 206) throw new HttpStatusException("Unexpected response (HTTP " + code + ")");
      InputStream body = new java.io.BufferedInputStream(conn.getInputStream());
      // An error or sign-in page sent as 200 must not be saved as the video, or replace what is already there.
      if (code == 200 && isWebPage(conn.getContentType(), body)) {
        throw new HttpStatusException("Unexpected response (HTTP " + code + ")");
      }
      if (isPlaylist(conn.getContentType())) {
        throw new HttpStatusException("This stream is a live / adaptive playlist and can't be saved as a file");
      }
      long len = conn.getContentLengthLong();
      boolean append = false;
      if (code == 206) {
        long start = startFromContentRange(conn.getHeaderField("Content-Range"));
        if (start != have) {
          // not the range we asked for: start over
          conn.disconnect();
          if (part != null) Files.deleteIfExists(part);
          it.done = 0;
          throw new IOException("Server sent an unexpected range");
        }
        long full = totalFromContentRange(conn.getHeaderField("Content-Range"));
        if (full > 0 && it.total > 0 && full != it.total) {
          // Another file behind the same link (no ETag / date to tell): appending would corrupt it.
          conn.disconnect();
          if (part != null) Files.deleteIfExists(part);
          it.done = 0;
          it.total = -1;
          it.etag = null;
          it.lastModified = null;
          throw new IOException("Restarting download");
        }
        append = true;
        it.total = full > 0 ? full : (len >= 0 ? have + len : -1);
      } else {
        have = 0; // the server ignored the range (or the file changed): full download
        it.total = len >= 0 ? len : -1;
      }
      if (it.path == null) {
        String name = fileNameFor(it, conn, url);
        Path target = uniqueTarget(dir, name);
        it.fileName = target.getFileName().toString();
        it.path = target.toString();
        part = partOf(it);
      }
      String etag = conn.getHeaderField("ETag");
      String lm = conn.getHeaderField("Last-Modified");
      if (etag != null) it.etag = etag;
      if (lm != null) it.lastModified = lm;
      if (it.total > 0) {
        long need = it.total - have;
        long free = Files.getFileStore(dir).getUsableSpace();
        if (free < need + DISK_RESERVE) {
          throw new HttpStatusException(I18n.t("Not enough disk space: needs %s, %s free").formatted(size(need), size(free)) + "\n" + dir);
        }
      }
      it.state = State.DOWNLOADING;
      it.note = null;
      it.done = have;
      saveSoon(true);
      fire();
      try (InputStream in = body;
           OutputStream out = Files.newOutputStream(part, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
               append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING)) {
        byte[] buf = new byte[128 * 1024];
        long windowStart = System.nanoTime();
        long windowBytes = 0;
        int n;
        while (!it.stopRequested && (n = in.read(buf)) >= 0) {
          out.write(buf, 0, n);
          it.done += n;
          windowBytes += n;
          long now = System.nanoTime();
          long el = now - windowStart;
          if (el >= 1_000_000_000L) {
            long inst = windowBytes * 1_000_000_000L / el;
            long prev = it.speed;
            it.speed = prev == 0 ? inst : (prev * 2 + inst) / 3;
            windowStart = now;
            windowBytes = 0;
            saveSoon(false);
          }
        }
      } catch (IOException ex) {
        if (it.stopRequested) return;
        throw ex;
      }
      if (it.stopRequested) return;
      if (it.total > 0 && it.done < it.total) throw new IOException("Connection closed early");
      if (it.total < 0) it.total = it.done;
      finishHttp(it, part);
    } finally {
      conn.disconnect();
    }
  }

  /** HTML by type and by look: some servers label real video text/html. Leaves {@code body} unread. */
  static boolean isWebPage(String contentType, InputStream body) throws IOException {
    if (contentType == null) return false;
    String t = contentType.toLowerCase(Locale.ROOT);
    if (!t.startsWith("text/html") && !t.startsWith("application/xhtml")) return false;
    body.mark(512);
    String head = new String(body.readNBytes(512), StandardCharsets.ISO_8859_1);
    body.reset();
    if (head.startsWith("\u00ef\u00bb\u00bf")) head = head.substring(3); // UTF-8 byte order mark
    head = head.stripLeading();
    return head.isEmpty() || head.startsWith("<");
  }

  private void finishHttp(Item it, Path part) throws IOException {
    Path target = Paths.get(it.path);
    if (Files.exists(target)) {
      target = uniqueTarget(target.getParent(), target.getFileName().toString());
      it.path = target.toString();
      it.fileName = target.getFileName().toString();
    }
    try {
      Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
    } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
      Files.move(part, target);
    }
    it.state = State.COMPLETED;
    it.finishedAt = System.currentTimeMillis();
    it.speed = 0;
    it.note = null;
    it.error = null;
    saveSoon(true);
    fire();
  }

  private static String originOf(URL u) {
    int port = u.getPort() >= 0 ? u.getPort() : u.getDefaultPort();
    return u.getProtocol() + "://" + u.getHost().toLowerCase(Locale.ROOT) + ":" + port;
  }

  private static final java.util.regex.Pattern CONTENT_RANGE =
      java.util.regex.Pattern.compile("bytes\\s+(\\d+|\\*)(?:-(\\d+))?/(\\d+|\\*)");

  static long startFromContentRange(String cr) {
    if (cr == null) return -1;
    java.util.regex.Matcher m = CONTENT_RANGE.matcher(cr.trim());
    if (!m.find() || m.group(1).equals("*")) return -1;
    return Long.parseLong(m.group(1));
  }

  static long totalFromContentRange(String cr) {
    if (cr == null) return -1;
    java.util.regex.Matcher m = CONTENT_RANGE.matcher(cr.trim());
    if (!m.find() || m.group(3).equals("*")) return -1;
    return Long.parseLong(m.group(3));
  }

  /** File name from Content-Disposition, else the URL's last path segment, else the title; sanitised. */
  static String fileNameFor(Item it, HttpURLConnection conn, URL finalUrl) {
    String name = JellyfinClient.fileNameFrom(conn.getHeaderField("Content-Disposition"));
    if (name == null || name.isBlank()) {
      String p = finalUrl.getPath();
      if (p != null) {
        String seg = p.substring(p.lastIndexOf('/') + 1);
        try {
          seg = java.net.URLDecoder.decode(seg.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {}
        if (!seg.isBlank() && seg.contains(".")) name = seg;
      }
    }
    if (name == null || name.isBlank()) {
      name = (it.title != null ? it.title : "download") + (it.episode != null ? " " + it.episode : "");
    }
    name = sanitizeFileName(name);
    if (!name.contains(".") || name.lastIndexOf('.') < name.length() - 6) {
      String ext = extensionFor(conn.getContentType());
      if (ext != null) name = name + "." + ext;
    }
    return name;
  }

  /** A safe single file name: no separators / control / shell-hostile characters, no leading dots or dashes. */
  static String sanitizeFileName(String raw) {
    String n = JellyfinClient.sanitizeFileName(raw);
    n = n.replaceAll("[\\u0000-\\u001f\\u007f/\\\\]", "_");
    while (n.startsWith("-") || n.startsWith(".") || n.startsWith(" ")) n = n.substring(1);
    if (n.endsWith(".part")) n = n.substring(0, n.length() - 5);
    if (n.isBlank() || n.equals("..")) n = "download";
    return n;
  }

  /** HLS / DASH: a list of pieces, not the video. */
  static boolean isPlaylist(String contentType) {
    String t = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
    return t.contains("mpegurl") || t.contains("dash+xml");
  }

  private static String extensionFor(String contentType) {
    if (contentType == null) return null;
    String t = contentType.toLowerCase(Locale.ROOT);
    if (t.contains("matroska")) return "mkv";
    if (t.contains("mp4")) return "mp4";
    if (t.contains("webm")) return "webm";
    if (t.contains("msvideo") || t.contains("avi")) return "avi";
    if (t.contains("quicktime")) return "mov";
    if (t.contains("mp2t")) return "ts";
    if (t.contains("mpeg")) return "mpg";
    return null;
  }

  /** {@code dir/name}, or "name (2).ext" ... when that file, its .part, or another download already uses it. */
  private Path uniqueTarget(Path dir, String name) {
    int dot = name.lastIndexOf('.');
    String base = dot > 0 ? name.substring(0, dot) : name;
    String ext = dot > 0 ? name.substring(dot) : "";
    for (int i = 1; i < 1000; i++) {
      String candidate = i == 1 ? name : base + " (" + i + ")" + ext;
      Path p = dir.resolve(candidate).toAbsolutePath().normalize();
      if (!p.getParent().equals(dir.toAbsolutePath().normalize())) continue; // never escape the folder
      if (Files.exists(p) || Files.exists(Paths.get(p + ".part"))) continue;
      boolean taken = false;
      synchronized (this) {
        for (Item o : items) if (p.toString().equals(o.path)) taken = true;
      }
      if (!taken) return p;
    }
    return dir.resolve(base + "-" + newId() + ext);
  }

  // ---- torrents -----------------------------------------------------------------------------------------

  private void startTorrent(Item it) {
    if (it.running) return;
    it.running = true;
    it.stopRequested = false;
    TorrentStreamer.installShutdownHook();
    torrentOps.execute(() -> {
      try {
        runTorrent(it);
      } catch (Throwable ex) {
        it.handle = null;
        TorrentStreamer.unregisterDownload(it.infoHash);
        String msg = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        if (ex instanceof LinkageError) msg = "The torrent engine failed to load: " + ex;
        fail(it, msg);
      } finally {
        it.running = false;
      }
    });
  }

  private void runTorrent(Item it) throws IOException {
    if (it.stopRequested) return;
    if (!TorrentStreamer.isAvailable()) {
      throw new IOException("Torrent downloads need the bundled libtorrent4j library (GNU/Linux x86_64 or 32-bit ARM).");
    }
    it.state = State.CONNECTING;
    it.error = null;
    fire();
    SessionManager sm = TorrentStreamer.downloadSession();
    Path metaFile = metaDir.resolve(it.infoHash + ".torrent");
    byte[] data;
    if (Files.isRegularFile(metaFile)) {
      data = Files.readAllBytes(metaFile);
    } else {
      it.note = "Fetching torrent metadata";
      fire();
      data = TorrentStreamer.fetchMetadata(TorrentStreamer.magnetFor(it.infoHash, it.trackers), 90);
      Files.createDirectories(metaDir);
      Path tmp = Files.createTempFile(metaDir, ".meta", ".tmp");
      Files.write(tmp, data);
      Files.move(tmp, metaFile, StandardCopyOption.REPLACE_EXISTING);
    }
    if (it.stopRequested) return;
    TorrentInfo ti = new TorrentInfo(data);
    if (!ti.infoHash().toHex().equalsIgnoreCase(it.infoHash)) throw new IOException("Torrent metadata does not match");
    FileStorage fs = ti.files();
    int idx = TorrentStreamer.chooseFile(fs, it.fileIdx);
    it.fileIdx = idx;
    Path dir = it.dir != null ? Paths.get(it.dir) : folder.get();
    Files.createDirectories(dir);
    it.dir = dir.toString();
    Path file = Paths.get(fs.filePath(idx, dir.toAbsolutePath().toString())).toAbsolutePath().normalize();
    if (!file.startsWith(dir.toAbsolutePath().normalize())) throw new IOException("Unsafe file name in torrent");
    it.path = file.toString();
    it.fileName = fs.fileName(idx);
    it.total = fs.fileSize(idx);
    long have = Files.isRegularFile(file) ? Files.size(file) : 0;
    long free = Files.getFileStore(dir).getUsableSpace();
    // libtorrent's POSIX storage allocates sparse files, so count what still has to be written
    if (free + have < it.total + DISK_RESERVE) {
      throw new IOException(I18n.t("Not enough disk space: needs %s, %s free").formatted(size(it.total), size(free)) + "\n" + dir);
    }
    saveSoon(true);
    if (it.stopRequested) return;

    TorrentStreamer.claimForDownload(it.infoHash);
    Priority[] prios = Priority.array(Priority.IGNORE, ti.numFiles());
    prios[idx] = Priority.DEFAULT;
    it.note = have > 0 ? "Checking existing data" : null;
    sm.download(ti, dir.toFile(), null, prios, null, new org.libtorrent4j.swig.torrent_flags_t());
    Sha1Hash sha = Sha1Hash.parseHex(it.infoHash);
    TorrentHandle th = null;
    for (int i = 0; i < 100 && (th == null || !th.isValid()); i++) {
      th = sm.find(sha);
      if (th == null || !th.isValid()) sleep(100);
    }
    if (th == null || !th.isValid()) throw new IOException("Torrent could not be added");
    th.unsetFlags(TorrentFlags.AUTO_MANAGED);
    th.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD);
    th.prioritizeFiles(prios);
    it.handle = th;
    TorrentStreamer.registerDownload(it.infoHash, th, ti, idx, dir);
    if (it.stopRequested) {
      th.pause();
    } else {
      th.resume();
      it.state = State.DOWNLOADING;
    }
    saveSoon(true);
    fire();
    ensurePoller();
  }

  private synchronized void ensurePoller() {
    if (poller != null) return;
    poller = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "cosmistream-downloads-poll");
      t.setDaemon(true);
      return t;
    });
    poller.scheduleWithFixedDelay(this::pollTorrents, 1, 1, TimeUnit.SECONDS);
  }

  private void pollTorrents() {
    boolean changed = false;
    for (Item it : items()) {
      TorrentHandle th = it.handle;
      if (!it.isTorrent() || th == null) continue;
      try {
        if (!th.isValid()) continue;
        TorrentStatus st = th.status();
        Integer idx = it.fileIdx;
        long[] fp = th.fileProgress();
        if (idx != null && idx >= 0 && idx < fp.length) it.done = fp[idx];
        boolean live = it.state == State.DOWNLOADING || it.seeding;
        it.speed = live && !it.seeding ? st.downloadPayloadRate() : 0;
        it.uploadSpeed = live ? st.uploadPayloadRate() : 0;
        it.peers = live ? st.numPeers() : 0;
        it.seeds = live ? st.numSeeds() : 0;
        TorrentStatus.State s = st.state();
        if (it.state == State.DOWNLOADING) {
          it.note = s == TorrentStatus.State.CHECKING_FILES || s == TorrentStatus.State.CHECKING_RESUME_DATA
              ? "Checking existing data" : null;
        }
        if (it.state != State.COMPLETED && it.total > 0 && it.done >= it.total && !it.stopRequested
            && s != TorrentStatus.State.CHECKING_FILES) {
          completeTorrent(it, th);
          changed = true;
        }
      } catch (Throwable ignored) {}
    }
    if (changed) fire();
    saveSoon(false);
  }

  private void completeTorrent(Item it, TorrentHandle th) {
    it.state = State.COMPLETED;
    it.finishedAt = System.currentTimeMillis();
    it.speed = 0;
    it.error = null;
    if (seedAfter.getAsBoolean()) {
      it.seeding = true;
      it.note = "Seeding";
      updateSeedingFlag();
    } else {
      it.note = null;
      it.handle = null;
      TorrentStreamer.unregisterDownload(it.infoHash);
      torrentOps.execute(() -> {
        try {
          TorrentStreamer.downloadSession().remove(th);
        } catch (Throwable ignored) {}
        sleep(1500);
        deletePartsFile(it);
      });
    }
    saveSoon(true);
  }

  /** libtorrent keeps pieces shared with skipped files in "<dir>/.<infohash>.parts"; useless once the file is done. */
  private static void deletePartsFile(Item it) {
    if (it.dir != null && it.infoHash != null) deleteQuietly(Paths.get(it.dir, "." + it.infoHash + ".parts"));
  }

  /** Stops seeding finished torrents (e.g. the setting was switched off). */
  void stopSeeding() {
    for (Item it : items()) {
      if (it.isTorrent() && it.seeding) {
        TorrentHandle th = it.handle;
        it.seeding = false;
        it.note = null;
        it.handle = null;
        it.uploadSpeed = 0;
        TorrentStreamer.unregisterDownload(it.infoHash);
        torrentOps.execute(() -> {
          try {
            if (th != null && th.isValid()) TorrentStreamer.downloadSession().remove(th);
          } catch (Throwable ignored) {}
        });
      }
    }
    updateSeedingFlag();
    fire();
  }

  private void updateSeedingFlag() {
    boolean any = false;
    for (Item it : items()) any |= it.seeding;
    TorrentStreamer.setDownloadSeeding(any);
  }

  /** Stream for playing a torrent download while it downloads (closing it leaves the download running). */
  TorrentStreamer.Stream streamWhileDownloading(Item it) throws IOException {
    TorrentStreamer.Stream s = TorrentStreamer.attach(it.infoHash);
    if (s == null) throw new IOException("The download hasn't started yet.");
    return s;
  }

  // ---- persistence --------------------------------------------------------------------------------------

  private synchronized void load() {
    if (!Files.isRegularFile(listFile)) return;
    try {
      Map<String, Object> root = Json.obj(Json.parse(Files.readString(listFile, StandardCharsets.UTF_8), 16 * 1024 * 1024));
      List<Object> arr = root == null ? null : Json.arr(root.get("downloads"));
      if (arr == null) return;
      for (Object o : arr) {
        Map<String, Object> m = Json.obj(o);
        if (m == null) continue;
        try {
          Kind kind = Kind.valueOf(Json.str(m, "kind"));
          String id = Json.str(m, "id");
          if (id == null || !id.matches("[0-9a-f]{8,32}")) continue;
          Item it = new Item(id, kind, lng(m, "addedAt"));
          it.title = Json.str(m, "title");
          it.episode = Json.str(m, "episode");
          it.source = Json.str(m, "source");
          it.mediaId = Json.str(m, "mediaId");
          it.url = Json.str(m, "url");
          it.jellyfinId = Json.str(m, "jellyfinId");
          if (m.get("headers") instanceof Map<?, ?> hs) {
            Map<String, String> headers = new LinkedHashMap<>();
            hs.forEach((k, v) -> { if (k != null && v != null) headers.put(k.toString(), v.toString()); });
            it.headers = Map.copyOf(headers);
          }
          it.infoHash = Json.str(m, "infoHash");
          if (it.infoHash != null && !it.infoHash.matches("[0-9a-f]{40}")) continue;
          List<Object> tr = Json.arr(m.get("trackers"));
          List<String> trackers = new ArrayList<>();
          if (tr != null) for (Object t : tr) if (t instanceof String s) trackers.add(s);
          it.trackers = trackers;
          Long fi = Json.num(m, "fileIdx");
          it.fileIdx = fi == null ? null : fi.intValue();
          it.dir = Json.str(m, "dir");
          it.fileName = Json.str(m, "fileName");
          it.path = Json.str(m, "path");
          if (it.path != null && !LocalMedia.isAbsolute(it.path)) it.path = null;
          it.etag = Json.str(m, "etag");
          it.lastModified = Json.str(m, "lastModified");
          it.ytOptions = Json.str(m, "ytOptions");
          State st = State.valueOf(Json.str(m, "state"));
          it.state = st == State.CONNECTING || st == State.DOWNLOADING ? State.QUEUED : st;
          it.error = Json.str(m, "error");
          it.total = m.containsKey("total") ? lng(m, "total") : -1;
          it.done = lng(m, "done");
          it.finishedAt = lng(m, "finishedAt");
          if (kind == Kind.TORRENT ? it.infoHash == null : it.url == null) continue;
          items.add(it);
        } catch (IllegalArgumentException | NullPointerException ignored) {
          // unknown kind/state: skip the entry
        }
      }
    } catch (IOException | Json.ParseException | RuntimeException ex) {
      System.err.println("Could not read " + listFile + ": " + ex.getMessage());
    }
    // HTTP partial data on disk is the truth for resuming
    for (Item it : items) {
      if (!it.isTorrent() && it.state != State.COMPLETED) {
        Path part = partOf(it);
        try {
          it.done = part != null && Files.isRegularFile(part) ? Files.size(part) : 0;
        } catch (IOException ex) {
          it.done = 0;
        }
      }
    }
  }

  private static long lng(Map<String, Object> m, String k) {
    Object v = m.get(k);
    return v instanceof Number n ? n.longValue() : 0;
  }

  /** Writes the list in the background ({@code now}: state change; otherwise at most every 5 s for progress). */
  private void saveSoon(boolean now) {
    long t = System.currentTimeMillis();
    synchronized (this) {
      if (!now && t - lastSave < 5000) return;
      lastSave = t;
    }
    writer.execute(() -> LocalMedia.writeAtomically(listFile, snapshotJson()));
  }

  private String snapshotJson() {
    List<Object> arr = new ArrayList<>();
    for (Item it : items()) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", it.id);
      m.put("kind", it.kind.name());
      m.put("addedAt", it.addedAt);
      m.put("title", it.title);
      m.put("episode", it.episode);
      m.put("source", it.source);
      m.put("mediaId", it.mediaId);
      m.put("url", it.url);
      m.put("jellyfinId", it.jellyfinId);
      if (!it.headers.isEmpty()) m.put("headers", new LinkedHashMap<>(it.headers));
      m.put("infoHash", it.infoHash);
      m.put("trackers", new ArrayList<Object>(it.trackers));
      m.put("fileIdx", it.fileIdx);
      m.put("dir", it.dir);
      m.put("fileName", it.fileName);
      m.put("path", it.path);
      m.put("etag", it.etag);
      m.put("lastModified", it.lastModified);
      m.put("ytOptions", it.ytOptions);
      m.put("state", it.state.name());
      m.put("error", it.error);
      m.put("total", it.total);
      m.put("done", it.done);
      m.put("finishedAt", it.finishedAt);
      arr.add(m);
    }
    Map<String, Object> root = new LinkedHashMap<>();
    root.put("version", 1);
    root.put("downloads", arr);
    return Json.write(root);
  }

  /** Waits for pending list writes (tests / shutdown). */
  void flush() {
    try {
      writer.submit(() -> LocalMedia.writeAtomically(listFile, snapshotJson())).get(5, TimeUnit.SECONDS);
    } catch (Exception ignored) {}
  }

  // ---- helpers ------------------------------------------------------------------------------------------

  private static String newId() {
    byte[] b = new byte[8];
    new SecureRandom().nextBytes(b);
    return HexFormat.of().formatHex(b);
  }

  private static void deleteQuietly(Object path) {
    if (path == null) return;
    try {
      Files.deleteIfExists(path instanceof Path p ? p : Paths.get(path.toString()));
    } catch (IOException | InvalidPathException ignored) {}
  }

  /** Removes now-empty folders between {@code file} and the download folder {@code root} (torrent subfolders). */
  private static void deleteEmptyParents(String file, String root) {
    if (file == null || root == null) return;
    try {
      Path r = Paths.get(root).toAbsolutePath().normalize();
      Path p = Paths.get(file).toAbsolutePath().normalize().getParent();
      while (p != null && p.startsWith(r) && !p.equals(r)) {
        try (var s = Files.list(p)) {
          if (s.findAny().isPresent()) break;
        }
        Files.deleteIfExists(p);
        p = p.getParent();
      }
    } catch (IOException | InvalidPathException ignored) {}
  }

  static String size(long bytes) {
    if (bytes < 0) return "?";
    if (bytes < 1024) return bytes + " B";
    double v = bytes;
    String[] u = {"KB", "MB", "GB", "TB"};
    int i = -1;
    do { v /= 1024; i++; } while (v >= 1024 && i < u.length - 1);
    return String.format(Locale.ROOT, v >= 100 ? "%.0f %s" : v >= 10 ? "%.1f %s" : "%.2f %s", v, u[i]);
  }

  static String rate(long bytesPerSec) {
    return size(Math.max(0, bytesPerSec)) + "/s";
  }

  static String eta(long seconds) {
    if (seconds < 0) return null;
    if (seconds < 60) return seconds + " s";
    if (seconds < 3600) return (seconds / 60) + " min";
    long h = seconds / 3600;
    long m = (seconds % 3600) / 60;
    return h + " h " + m + " min";
  }

  private static void sleep(long ms) {
    try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
  }

  /** Headless self-test: {@code Downloads <configDir> <folder> <url-or-magnet> [seconds]}. */
  public static void main(String[] args) throws Exception {
    Path cfg = Paths.get(args[0]);
    Path dir = Paths.get(args[1]);
    Downloads d = new Downloads(cfg, () -> dir, () -> false, null);
    d.startUp();
    if (args.length > 2 && !args[2].equals("-")) {
      if (args[2].startsWith("magnet:")) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("btih:([0-9a-fA-F]{40})").matcher(args[2]);
        if (!m.find()) throw new IllegalArgumentException("magnet without hex btih");
        d.addTorrent("Test", null, "Magnet", null, m.group(1), List.of("tracker:udp://tracker.opentrackr.org:1337/announce"), null);
      } else {
        d.addHttp("Test", null, "HTTP", null, args[2]);
      }
    }
    int secs = args.length > 3 ? Integer.parseInt(args[3]) : 30;
    for (int i = 0; i < secs; i++) {
      for (Item it : d.items()) {
        System.out.println(it.kind + " " + it.state + (it.note != null ? " (" + it.note + ")" : "") + " " + it.fileName
            + " " + it.done + "/" + it.total + " " + rate(it.speed) + " peers=" + it.peers
            + (it.error != null ? " ERR " + it.error : ""));
      }
      Thread.sleep(1000);
    }
    d.flush();
    System.exit(0);
  }
}
