package app.cosmistream;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Local video (and FLAC) files: recognising paths / file URIs, expanding dropped folders into playlists, and the per-profile
 * "Local files" history (recently opened files with their resume position), persisted as JSON in the config dir.
 *
 * <p>The history lives in memory and is written by a single background thread; existence checks of the remembered
 * files also run in the background ({@link #refreshExistence}), so Home never stats files on the EDT.
 */
final class LocalMedia {
  static final List<String> VIDEO_EXTENSIONS = List.of(
      "mkv", "mp4", "m4v", "webm", "avi", "mov", "ts", "m2ts", "wmv", "flv", "mpg", "mpeg");
  /** Audio files the player opens too (mpv shows their cover art). */
  static final List<String> AUDIO_EXTENSIONS = List.of("flac");
  static final List<String> EXTENSIONS = java.util.stream.Stream.concat(
      VIDEO_EXTENSIONS.stream(), AUDIO_EXTENSIONS.stream()).toList();
  static final int RECENT_MAX = 12;

  /** A remembered local file. {@code position}/{@code duration} in seconds (0 when unknown / finished). */
  record Entry(String path, String title, double position, double duration, long openedAt) {
    double progress() { return duration > 0 ? Math.max(0, Math.min(1, position / duration)) : 0; }
    String fileName() {
      int s = path.lastIndexOf('/');
      return s >= 0 ? path.substring(s + 1) : path;
    }
    String folderName() {
      Path p = Paths.get(path).getParent();
      return p == null || p.getFileName() == null ? "/" : p.getFileName().toString();
    }
  }

  private final Path file;
  /** profile -> entries, newest first. Guarded by this. */
  private final Map<String, List<Entry>> recent = new LinkedHashMap<>();
  /** profile -> paths hidden from the Home row (finished downloads the user removed there). Guarded by this. */
  private final Map<String, List<String>> hidden = new LinkedHashMap<>();
  /** Absolute paths found missing by the last background check (skipped in listings). */
  private final Set<String> missing = ConcurrentHashMap.newKeySet();
  private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "cosmistream-local-media");
    t.setDaemon(true);
    return t;
  });

  LocalMedia(Path configDir) {
    this.file = configDir.resolve("local_media.json");
    load();
  }

  // ---- paths --------------------------------------------------------------------------------------------

  static boolean isVideoName(String name) {
    return hasExtension(name, VIDEO_EXTENSIONS);
  }

  private static boolean hasExtension(String name, List<String> extensions) {
    if (name == null) return false;
    int dot = name.lastIndexOf('.');
    return dot > 0 && extensions.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
  }

  /** An absolute path on this system: /home/… or, on Windows, C:\\… (also \\\\server\\share). Never throws. */
  static boolean isAbsolute(String path) {
    if (path == null || path.isBlank()) return false;
    try {
      return Paths.get(path).isAbsolute();
    } catch (java.nio.file.InvalidPathException ex) {
      return false; // e.g. a web address on Windows
    }
  }

  /**
   * True when {@code text} looks like a local file reference (file:// URI, absolute path or ~/path). No IO: the
   * file may still not exist.
   */
  static boolean looksLikeLocal(String text) {
    if (text == null) return false;
    String t = text.trim();
    return t.regionMatches(true, 0, "file://", 0, 7) || t.startsWith("~/") || isAbsolute(t);
  }

  /**
   * Turns a file:// URI, absolute path or ~/path into an absolute, normalised path (null when it is none of those or
   * malformed). Quotes around a pasted path are dropped. No IO.
   */
  static Path toPath(String text) {
    if (text == null) return null;
    String t = text.trim();
    if (t.length() >= 2 && ((t.startsWith("'") && t.endsWith("'")) || (t.startsWith("\"") && t.endsWith("\"")))) {
      t = t.substring(1, t.length() - 1).trim();
    }
    try {
      Path p;
      if (t.regionMatches(true, 0, "file://", 0, 7)) {
        URI u = new URI(t.replace(" ", "%20"));
        if (u.getHost() != null && !u.getHost().isEmpty() && !"localhost".equalsIgnoreCase(u.getHost())) return null;
        p = Paths.get(new URI("file", null, u.getPath(), null));
      } else if (t.startsWith("~/")) {
        p = Paths.get(System.getProperty("user.home"), t.substring(2));
      } else if (isAbsolute(t)) {
        p = Paths.get(t);
      } else {
        return null;
      }
      return p.toAbsolutePath().normalize();
    } catch (java.net.URISyntaxException | IllegalArgumentException ex) {
      return null;
    }
  }

  /**
   * Files to play for dropped / opened {@code items}: files as given (videos and FLAC, or anything the user picked
   * explicitly when {@code keepNonVideo}), folders expanded to their videos (two levels deep), or to their FLAC files
   * when they hold no video (an album; a film's folder keeps its soundtrack out of the playlist), naturally sorted.
   * Does IO: call off the EDT.
   */
  static List<Path> expand(List<Path> items, boolean keepNonVideo) {
    List<Path> out = new ArrayList<>();
    for (Path p : items) {
      if (p == null) continue;
      Path abs = p.toAbsolutePath().normalize();
      if (Files.isDirectory(abs)) {
        List<Path> vids = filesIn(abs, VIDEO_EXTENSIONS);
        if (vids.isEmpty()) vids = filesIn(abs, AUDIO_EXTENSIONS);
        vids.sort(NATURAL);
        out.addAll(vids);
      } else if (Files.isRegularFile(abs) && (keepNonVideo || hasExtension(abs.getFileName().toString(), EXTENSIONS))) {
        out.add(abs);
      }
    }
    return out;
  }

  /**
   * The files of {@code folder} with one of {@code extensions}, two levels deep. A linked folder is followed, links to folders below it aren't
   * (loops); what can't be read is skipped. Paths stay under {@code folder}: the history is keyed on them.
   */
  private static List<Path> filesIn(Path folder, List<String> extensions) {
    List<Path> out = new ArrayList<>();
    try {
      Path real = folder.toRealPath();
      Files.walkFileTree(real, Set.of(), 2, new SimpleFileVisitor<Path>() {
        @Override public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) {
          String name = f.getFileName().toString();
          if (hasExtension(name, extensions) && !name.startsWith(".") && Files.isRegularFile(f)) out.add(folder.resolve(real.relativize(f)));
          return FileVisitResult.CONTINUE;
        }

        @Override public FileVisitResult visitFileFailed(Path f, IOException e) { return FileVisitResult.CONTINUE; }

        @Override public FileVisitResult postVisitDirectory(Path d, IOException e) { return FileVisitResult.CONTINUE; }
      });
    } catch (IOException | RuntimeException ignored) {}
    return out;
  }

  /** Paths from a drag-and-drop text/uri-list ("file:///a%20b.mkv" lines; comments start with '#'). */
  static List<Path> parseUriList(String text) {
    List<Path> out = new ArrayList<>();
    if (text == null) return out;
    for (String line : text.split("\\r?\\n")) {
      String l = line.trim();
      if (l.isEmpty() || l.startsWith("#")) continue;
      Path p = toPath(l);
      if (p != null) out.add(p);
    }
    return out;
  }

  static List<Path> fromFiles(List<File> files) {
    List<Path> out = new ArrayList<>();
    for (File f : files) out.add(f.toPath());
    return out;
  }

  /** "Movie.Name.2019.1080p.mkv" -> "Movie Name 2019 1080p" (display title of a local file). */
  static String displayTitle(Path p) {
    String n = p.getFileName() == null ? p.toString() : p.getFileName().toString();
    int dot = n.lastIndexOf('.');
    if (dot > 0) n = n.substring(0, dot);
    if (!n.contains(" ")) n = n.replace('.', ' ').replace('_', ' ');
    n = n.trim();
    return n.isEmpty() ? "Local file" : n;
  }

  /** Case-insensitive "natural" order: "ep2" before "ep10". */
  static final Comparator<Path> NATURAL = (a, b) -> naturalCompare(a.toString(), b.toString());

  static int naturalCompare(String a, String b) {
    int i = 0, j = 0;
    while (i < a.length() && j < b.length()) {
      char ca = a.charAt(i), cb = b.charAt(j);
      if (Character.isDigit(ca) && Character.isDigit(cb)) {
        int si = i, sj = j;
        while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
        while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
        String na = a.substring(si, i).replaceFirst("^0+(?=.)", "");
        String nb = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
        if (na.length() != nb.length()) return na.length() - nb.length();
        int c = na.compareTo(nb);
        if (c != 0) return c;
      } else {
        int c = Character.compare(Character.toLowerCase(ca), Character.toLowerCase(cb));
        if (c != 0) return c;
        i++;
        j++;
      }
    }
    return (a.length() - i) - (b.length() - j);
  }

  // ---- thumbnails -----------------------------------------------------------------------------------------

  private static final Map<String, java.awt.image.BufferedImage> THUMBS = java.util.Collections.synchronizedMap(
      new java.util.LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, java.awt.image.BufferedImage> e) {
          return size() > 200; // about 0.4 MB each; dropped ones are read back from the disk cache
        }
      });
  private static final Set<String> THUMB_PENDING = ConcurrentHashMap.newKeySet();
  private static final ExecutorService THUMBNAILER = Executors.newFixedThreadPool(2, r -> {
    Thread t = new Thread(r, "cosmistream-thumbnail");
    t.setDaemon(true);
    return t;
  });

  /**
   * A frame of the video at {@code path} (about 15% in) for cards, or null while it is being made / when it can't be.
   * Frames are grabbed with mpv in the background (the path goes after "--" in the argument vector, never through a
   * shell) and cached as JPEG under the cache dir; {@link Artwork#onLoaded} repaints the UI when one is ready.
   */
  static java.awt.image.BufferedImage thumbnail(String path) {
    if (path == null) return null;
    java.awt.image.BufferedImage img = THUMBS.get(path);
    if (img != null || !THUMB_PENDING.add(path)) return img;
    THUMBNAILER.execute(() -> {
      java.awt.image.BufferedImage made = null;
      try {
        made = makeThumbnail(Paths.get(path));
      } catch (Exception ignored) {
        // no mpv, unreadable or not a video: the card keeps its file tile
      }
      if (made != null) {
        THUMBS.put(path, made);
        THUMB_PENDING.remove(path); // may be loaded again once dropped from memory
        Runnable r = Artwork.onLoaded;
        if (r != null) javax.swing.SwingUtilities.invokeLater(r);
      }
    });
    return null;
  }

  private static java.awt.image.BufferedImage makeThumbnail(Path video) throws Exception {
    if (!Files.isRegularFile(video)) return null;
    String key = video + "|" + Files.size(video) + "|" + Files.getLastModifiedTime(video).toMillis();
    String hash = java.util.HexFormat.of().formatHex(
        java.security.MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8))).substring(0, 32);
    Path cache = thumbDir().resolve(hash + ".jpg");
    if (Files.isRegularFile(cache)) return javax.imageio.ImageIO.read(cache.toFile());
    Files.createDirectories(cache.getParent());
    Path tmp = Files.createTempDirectory(cache.getParent(), ".grab");
    try {
      Process p = new ProcessBuilder(MpvOptions.filter(List.of(Platform.exe("mpv"), "--no-config", "--really-quiet", "--no-audio",
          "--ao=null", "--vo=image", "--vo-image-format=jpg", "--vo-image-jpeg-quality=85", "--vo-image-outdir=" + tmp,
          "--frames=1", "--start=15%", "--vf=scale=480:-2", "--hwdec=no", "--no-sub", "--sub-auto=no", "--ytdl=no",
          "--", video.toAbsolutePath().toString())))
          .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
      if (!p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) {
        p.destroyForcibly();
        return null;
      }
      Path frame = tmp.resolve("00000001.jpg");
      if (!Files.isRegularFile(frame)) return null;
      Files.move(frame, cache, StandardCopyOption.REPLACE_EXISTING);
      return javax.imageio.ImageIO.read(cache.toFile());
    } finally {
      EmbeddedMpv.deleteTree(tmp);
    }
  }

  private static Path thumbDir() {
    return Platform.cacheBase().resolve("cosmistream").resolve("thumbnails");
  }

  // ---- history --------------------------------------------------------------------------------------------

  /** Remembered files of {@code profile}, newest first, without the ones found missing. */
  synchronized List<Entry> recent(String profile) {
    List<Entry> out = new ArrayList<>();
    for (Entry e : recent.getOrDefault(profile, List.of())) if (!missing.contains(e.path())) out.add(e);
    return out;
  }

  synchronized Entry entry(String profile, String path) {
    for (Entry e : recent.getOrDefault(profile, List.of())) if (e.path().equals(path)) return e;
    return null;
  }

  synchronized boolean isHidden(String profile, String path) {
    return hidden.getOrDefault(profile, List.of()).contains(path);
  }

  boolean isMissing(String path) { return missing.contains(path); }

  /** Remembers that {@code path} was opened (keeps its position). */
  void touch(String profile, String path, String title) {
    synchronized (this) {
      List<Entry> list = recent.computeIfAbsent(profile, k -> new ArrayList<>());
      Entry old = null;
      for (Entry e : list) if (e.path().equals(path)) old = e;
      list.removeIf(e -> e.path().equals(path));
      list.add(0, new Entry(path, title, old != null ? old.position() : 0, old != null ? old.duration() : 0,
          System.currentTimeMillis()));
      while (list.size() > RECENT_MAX) list.remove(list.size() - 1);
      List<String> h = hidden.get(profile);
      if (h != null) h.remove(path);
    }
    missing.remove(path);
    saveAsync();
  }

  /** Stores the resume position; a finished file ({@code finished}) restarts from the beginning next time. */
  void savePosition(String profile, String path, String title, double position, double duration, boolean finished) {
    synchronized (this) {
      List<Entry> list = recent.computeIfAbsent(profile, k -> new ArrayList<>());
      Entry old = null;
      for (Entry e : list) if (e.path().equals(path)) old = e;
      double pos = finished || !Double.isFinite(position) ? 0 : Math.max(0, position);
      double dur = Double.isFinite(duration) && duration > 0 ? duration : (old != null ? old.duration() : 0);
      Entry e = new Entry(path, title, pos, dur, old != null ? old.openedAt() : System.currentTimeMillis());
      if (old != null) list.set(list.indexOf(old), e);
      else {
        list.add(0, e);
        while (list.size() > RECENT_MAX) list.remove(list.size() - 1);
      }
    }
    saveAsync();
  }

  /** Removes {@code path} from the Home row of {@code profile} (and hides it there if it is a download). */
  void remove(String profile, String path, boolean hideDownload) {
    synchronized (this) {
      List<Entry> list = recent.get(profile);
      if (list != null) list.removeIf(e -> e.path().equals(path));
      if (hideDownload) {
        List<String> h = hidden.computeIfAbsent(profile, k -> new ArrayList<>());
        if (!h.contains(path)) h.add(path);
        while (h.size() > 200) h.remove(0);
      }
    }
    saveAsync();
  }

  /** Stats the remembered files of {@code profile} (and {@code extra} paths) in the background; runs
   * {@code onChange} on the EDT when the set of missing files changed. */
  void refreshExistence(String profile, List<String> extra, Runnable onChange) {
    List<String> paths = new ArrayList<>();
    for (Entry e : recentAll(profile)) paths.add(e.path());
    if (extra != null) paths.addAll(extra);
    writer.execute(() -> {
      boolean changed = false;
      for (String p : paths) {
        boolean exists;
        try {
          exists = Files.isRegularFile(Paths.get(p));
        } catch (InvalidPathException ex) {
          exists = false;
        }
        changed |= exists ? missing.remove(p) : missing.add(p);
      }
      if (changed && onChange != null) javax.swing.SwingUtilities.invokeLater(onChange);
    });
  }

  private synchronized List<Entry> recentAll(String profile) {
    return new ArrayList<>(recent.getOrDefault(profile, List.of()));
  }

  // ---- persistence --------------------------------------------------------------------------------------

  /** Waits for queued writes: before a restore replaces the file, so an old write can't land on the restored one. */
  void flush() {
    try {
      writer.submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {}
  }

  /** Moves a renamed profile's history, or drops a deleted one's ({@code newName} null). */
  void renameProfile(String oldName, String newName) {
    synchronized (this) {
      List<Entry> r = recent.remove(oldName);
      List<String> h = hidden.remove(oldName);
      if (r == null && h == null) return;
      if (newName != null && r != null) recent.put(newName, r);
      if (newName != null && h != null) hidden.put(newName, h);
    }
    saveAsync();
  }

  /** Reads the history again after a restore replaced the file. */
  synchronized void reload() {
    recent.clear();
    hidden.clear();
    missing.clear();
    load();
  }

  private synchronized void load() {
    if (!Files.isRegularFile(file)) return;
    try {
      Map<String, Object> root = Json.obj(Json.parse(Files.readString(file, StandardCharsets.UTF_8)));
      if (root == null) return;
      Map<String, Object> profiles = Json.obj(root.get("profiles"));
      if (profiles != null) {
        for (Map.Entry<String, Object> pe : profiles.entrySet()) {
          List<Entry> list = new ArrayList<>();
          List<Object> arr = Json.arr(pe.getValue());
          if (arr == null) continue;
          for (Object o : arr) {
            Map<String, Object> m = Json.obj(o);
            if (m == null) continue;
            String path = Json.str(m, "path");
            if (!isAbsolute(path)) continue;
            String title = Json.str(m, "title");
            list.add(new Entry(path, title != null ? title : displayTitle(Paths.get(path)),
                dbl(m.get("position")), dbl(m.get("duration")), num(m.get("openedAt"))));
            if (list.size() >= RECENT_MAX) break;
          }
          recent.put(pe.getKey(), list);
        }
      }
      Map<String, Object> hid = Json.obj(root.get("hidden"));
      if (hid != null) {
        for (Map.Entry<String, Object> he : hid.entrySet()) {
          List<String> paths = new ArrayList<>();
          List<Object> arr = Json.arr(he.getValue());
          if (arr != null) for (Object o : arr) if (o instanceof String s) paths.add(s);
          hidden.put(he.getKey(), paths);
        }
      }
    } catch (IOException | Json.ParseException | RuntimeException ex) {
      System.err.println("Could not read " + file + ": " + ex.getMessage());
    }
  }

  private static double dbl(Object o) { return o instanceof Number n ? n.doubleValue() : 0; }

  private static long num(Object o) { return o instanceof Number n ? n.longValue() : 0; }

  private String snapshotJson() {
    Map<String, Object> root = new LinkedHashMap<>();
    Map<String, Object> profiles = new LinkedHashMap<>();
    Map<String, Object> hid = new LinkedHashMap<>();
    synchronized (this) {
      for (Map.Entry<String, List<Entry>> pe : recent.entrySet()) {
        List<Object> arr = new ArrayList<>();
        for (Entry e : pe.getValue()) {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("path", e.path());
          m.put("title", e.title());
          m.put("position", Math.round(e.position() * 10) / 10.0);
          m.put("duration", Math.round(e.duration() * 10) / 10.0);
          m.put("openedAt", e.openedAt());
          arr.add(m);
        }
        profiles.put(pe.getKey(), arr);
      }
      for (Map.Entry<String, List<String>> he : hidden.entrySet()) hid.put(he.getKey(), new ArrayList<Object>(he.getValue()));
    }
    root.put("profiles", profiles);
    root.put("hidden", hid);
    return Json.write(root);
  }

  private void saveAsync() {
    writer.execute(() -> writeAtomically(file, snapshotJson()));
  }

  static void writeAtomically(Path target, String text) {
    try {
      Files.createDirectories(target.getParent());
      Path tmp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
      try {
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        try {
          Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
          Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ex) {
      System.err.println("Could not write " + target + ": " + ex.getMessage());
    }
  }
}
