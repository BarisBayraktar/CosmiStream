package app.cosmistream;

import java.awt.Component;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ByteChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Runs mpv as a child process, embedded into an AWT Canvas via --wid when possible, and controls it
 * over its JSON IPC socket (a private 0700 directory under $XDG_RUNTIME_DIR or the temp dir).
 */
final class EmbeddedMpv implements Closeable {

  /** Properties observed for the player UI; each change arrives through {@link Listener#onProperty}. */
  static final String[] OBSERVED = {"time-pos", "duration", "pause", "volume", "mute", "speed", "chapter-list", "video-params", "video-target-params",
      "chapter", "eof-reached", "paused-for-cache", "cache-buffering-state", "demuxer-cache-duration",
      "cache-speed", "seekable", "seeking", "media-title", "track-list", "aid", "sid", "vid", "sub-delay", "audio-delay",
      // internet radio: the station's "Artist - Song" (ICY metadata)
      "metadata/by-key/icy-title"};

  /** Thrown when the mpv executable is not installed. */
  static final class MpvMissingException extends IOException {
    MpvMissingException(Throwable cause) { super("mpv not found", cause); }
  }

  interface Listener {
    void onProperty(String name, Object value);
    void onEvent(String event, Map<String, Object> message);
    /** mpv exited; {@code requested} is true when we asked it to quit. */
    void onExit(int code, boolean requested, String logTail);
  }

  private final Process process;
  private final Path socketDir;
  private final EmbeddedVlc vlc;
  private final ArrayDeque<String> logTail = new ArrayDeque<>();
  private final Map<Long, CompletableFuture<Object>> replies = new ConcurrentHashMap<>();
  private final AtomicLong nextRequestId = new AtomicLong(1000);
  private ByteChannel channel;
  private volatile boolean closing;
  private volatile boolean startFailed;

  /** mpv's process id (its native Wayland window is found by it), or -1. */
  long pid() {
    try {
      return process == null ? -1 : process.pid();
    } catch (UnsupportedOperationException e) {
      return -1;
    }
  }

  private EmbeddedMpv(Process process, Path socketDir) {
    this.process = process;
    this.socketDir = socketDir;
    this.vlc = null;
  }

  private EmbeddedMpv(EmbeddedVlc vlc) {
    this.process = null;
    this.socketDir = null;
    this.vlc = vlc;
  }

  /** True when this player handle is backed by the VLC / libVLC fallback instead of mpv. */
  boolean isVlc() { return vlc != null; }

  /** Starts the system VLC / libVLC fallback player controlled over its oldrc UNIX socket. */
  static EmbeddedMpv startVlc(String url, String title, Listener listener, boolean audioOnly,
                              Map<String, String> properties) throws IOException {
    return new EmbeddedMpv(EmbeddedVlc.start(url, title, listener, audioOnly, properties));
  }

  /** True when the desktop session advertises a Wayland compositor ({@code WAYLAND_DISPLAY} or {@code XDG_SESSION_TYPE=wayland}). */
  static boolean isWaylandSession() {
    String wd = System.getenv("WAYLAND_DISPLAY");
    if (wd != null && !wd.isBlank()) return true;
    return "wayland".equalsIgnoreCase(System.getenv("XDG_SESSION_TYPE"));
  }

  /** True when {@code WAYLAND_DISPLAY} is set so mpv can connect natively to the Wayland compositor. */
  static boolean isWaylandAvailable() {
    String wd = System.getenv("WAYLAND_DISPLAY");
    return wd != null && !wd.isBlank();
  }

  /**
   * Returns the X11 window id of a displayable heavyweight component, or null when the AWT toolkit is
   * not X11 (or the JDK internals are not accessible; requires --add-exports/--add-opens for sun.awt*).
   */
  static Long x11WindowId(Component c) {
    return windowId(c, new String[]{"getContentWindow", "getWindow", "getHWnd"});
  }

  /**
   * The X11 top-level window of a frame (the one the window manager manages and reads properties from), not its
   * content child window that {@link #x11WindowId} returns for embedding. Used for the global menu.
   */
  static Long x11TopLevelWindowId(Component c) {
    return windowId(c, new String[]{"getWindow"});
  }

  /**
   * Applies {@code cursor} to {@code c}'s X11 window right away. AWT only sends a cursor change to X while it thinks
   * the pointer is in one of its own windows; over the embedded mpv (a foreign child window of the canvas) it isn't,
   * so a cursor set while the mouse rests on the video never took effect, and mpv's window kept showing the
   * pointer it inherits from the canvas. X11 only (XComponentPeer.pSetCursor); a no-op elsewhere.
   */
  static void applyCursorNow(Component c, java.awt.Cursor cursor) {
    if (c == null || !c.isDisplayable() || !Platform.isUnixDesktop()) return;
    try {
      Class<?> accessor = Class.forName("sun.awt.AWTAccessor");
      Object compAccessor = accessor.getMethod("getComponentAccessor").invoke(null);
      Class<?> caIface = Class.forName("sun.awt.AWTAccessor$ComponentAccessor");
      Object peer = caIface.getMethod("getPeer", Component.class).invoke(compAccessor, c);
      if (peer == null) return;
      for (Class<?> k = peer.getClass(); k != null; k = k.getSuperclass()) {
        try {
          Method m = k.getDeclaredMethod("pSetCursor", java.awt.Cursor.class, boolean.class);
          m.setAccessible(true);
          m.invoke(peer, cursor, true);
          return;
        } catch (NoSuchMethodException ignored) {}
      }
    } catch (Throwable ignored) {
      // not XAWT, or module access not granted: the cursor still changes on the next mouse event
    }
  }

  private static Long windowId(Component c, String[] methods) {
    if (c == null || !c.isDisplayable()) return null;
    try {
      Class<?> accessor = Class.forName("sun.awt.AWTAccessor");
      Object compAccessor = accessor.getMethod("getComponentAccessor").invoke(null);
      Class<?> caIface = Class.forName("sun.awt.AWTAccessor$ComponentAccessor");
      Object peer = caIface.getMethod("getPeer", Component.class).invoke(compAccessor, c);
      if (peer == null) return null;
      // X11: XComponentPeer.getContentWindow / getWindow; Windows: WComponentPeer.getHWnd (mpv --wid takes an HWND).
      for (String name : methods) {
        Method m = findMethod(peer.getClass(), name);
        if (m != null) {
          m.setAccessible(true);
          Object v = m.invoke(peer);
          if (v instanceof Long l && l != 0) return l;
        }
      }
    } catch (Throwable ignored) {
      // not X11, or module access not granted
    }
    return null;
  }

  private static Method findMethod(Class<?> k, String name) {
    for (Class<?> c = k; c != null; c = c.getSuperclass()) {
      try {
        return c.getDeclaredMethod(name);
      } catch (NoSuchMethodException ignored) {}
    }
    return null;
  }

  static EmbeddedMpv start(String url, Long wid, String title, Listener listener) throws IOException {
    return start(url, wid, title, listener, List.of());
  }

  /** As above with extra mpv options (e.g. {@code --vo=null --ao=null} for headless tests). */
  static EmbeddedMpv start(String url, Long wid, String title, Listener listener, List<String> extraOptions)
      throws IOException {
    return start(url, wid, title, listener, extraOptions, Map.of());
  }

  /**
   * As above; {@code properties} are set with {@code set_property_string} over the private IPC socket before the
   * first {@code loadfile} (for values that must not appear on the command line, e.g. {@code http-header-fields}
   * carrying an access token, or per-file options such as {@code start}).
   */
  static EmbeddedMpv start(String url, Long wid, String title, Listener listener, List<String> extraOptions,
                           Map<String, String> properties) throws IOException {
    return start(url, wid, false, false, title, listener, extraOptions, properties);
  }

  /**
   * Starts mpv with optional native Wayland backend ({@code preferWayland}) and Wayland HDR colorspace hint
   * ({@code waylandHdr}). When {@code wid != null}, embeds into an X11/XWayland Canvas; when {@code wid == null},
   * uses native Wayland whenever {@code WAYLAND_DISPLAY} is available (with {@code --wayland-app-id} for taskbar grouping).
   */
  static EmbeddedMpv start(String url, Long wid, boolean preferWayland, boolean waylandHdr,
                           String title, Listener listener, List<String> extraOptions,
                           Map<String, String> properties) throws IOException {
    return start("mpv", url, wid, preferWayland, waylandHdr, title, listener, extraOptions, properties);
  }

  /**
   * As above with another mpv-compatible engine ({@code binary}, e.g. {@code umedia}, an mpv fork with Dolby Vision
   * processing): same options, same JSON IPC, embedded the same way, so the in-app player and HUD stay the same.
   */
  static EmbeddedMpv start(String binary, String url, Long wid, boolean preferWayland, boolean waylandHdr,
                           String title, Listener listener, List<String> extraOptions,
                           Map<String, String> properties) throws IOException {
    Path dir = createPrivateDir();
    // mpv's JSON IPC: a Unix socket in the private folder, or a named pipe on Windows (unguessable name).
    String sock = Platform.isWindows()
        ? "\\\\.\\pipe\\cosmistream-mpv-" + java.util.UUID.randomUUID()
        : dir.resolve("mpv.sock").toString();
    List<String> cmd = new ArrayList<>(List.of(Platform.exe(binary == null || binary.isBlank() ? "mpv" : binary),
        "--input-ipc-server=" + sock,
        "--no-osc", "--keep-open=yes", "--idle=once", "--force-window=yes", "--hwdec=auto-safe",
        "--cache=yes", "--demuxer-max-bytes=150MiB", "--demuxer-max-back-bytes=50MiB", "--force-seekable=yes",
        "--msg-level=all=warn", "--osd-bar=no", "--osd-align-x=center", "--osd-align-y=top", "--sub-auto=fuzzy", "--screenshot-format=png",
        "--title=" + title + " - CosmiStream"));
    boolean useWayland = wid == null && isWaylandAvailable();
    if (wid != null) {
      // Embedded: mpv must not take mouse or keyboard input, so the events reach the Java window
      // (X11 propagates events the child window does not select to its parent, the AWT Canvas).
      cmd.add("--wid=" + wid);
      cmd.add("--input-cursor=no");
      cmd.add("--input-vo-keyboard=no");
      cmd.add("--no-input-default-bindings");
      cmd.add("--cursor-autohide=no");
    } else if (useWayland) {
      // Native Wayland mpv window: proper taskbar/dock app-id grouping, fractional scaling, VRR & HDR.
      // Inside Flatpak the compositor can't see mpv's (namespaced) pid, so the player's KWin script finds the window
      // by this app id instead; its own window is off the taskbar then, so nothing groups by it.
      cmd.add("--wayland-app-id=" + (YtDlp.inFlatpak() ? KWinVideoOverlay.SANDBOX_MPV_APP_ID : "app.cosmistream.CosmiStream"));
      if (preferWayland) cmd.add("--gpu-context=wayland");
      if (waylandHdr) {
        cmd.add("--vo=gpu-next");
        cmd.add("--target-colorspace-hint=yes");
      }
    }
    // Without --wid mpv has its own window and keeps its default key bindings there (the in-app
    // controls still work as a remote over IPC).
    cmd.addAll(extraOptions);
    // The URL (which may carry the torrent server's secret token) is sent over the private IPC socket
    // with loadfile, not on the command line where other local users could read it via /proc.
    ProcessBuilder pb = new ProcessBuilder(MpvOptions.filter(cmd));
    pb.redirectErrorStream(true);
    if (wid != null) pb.environment().remove("WAYLAND_DISPLAY"); // --wid needs mpv's X11/XWayland backend
    Process p;
    try {
      p = pb.start();
    } catch (IOException ex) {
      deleteTree(dir);
      throw new MpvMissingException(ex);
    }
    EmbeddedMpv mpv = new EmbeddedMpv(p, dir);
    mpv.pumpLog(listener);
    try {
      mpv.connect(sock, listener);
      for (Map.Entry<String, String> e : properties.entrySet()) mpv.setLoadProperty(e.getKey(), e.getValue());
      mpv.command("loadfile", target(url), "replace");
    } catch (IOException | RuntimeException ex) {
      // Don't leave an uncontrollable mpv running; the caller gets the exception, so suppress onExit.
      mpv.closing = true;
      mpv.startFailed = true;
      mpv.killNow();
      throw ex;
    }
    return mpv;
  }

  /**
   * What to hand mpv's {@code loadfile} for {@code url}: network URLs unchanged, anything else as an absolute,
   * normalised local path. The target always goes over IPC (never the command line), and an absolute path starts with
   * '/', so a file name can neither be parsed as an option (e.g. "-o.mkv") nor as a protocol prefix ("av://...").
   */
  static String target(String url) {
    if (url == null) throw new IllegalArgumentException("nothing to play");
    String l = url.toLowerCase(java.util.Locale.ROOT);
    if (l.startsWith("http://") || l.startsWith("https://")) return url;
    String path = url;
    if (l.startsWith("file://")) {
      try {
        path = Paths.get(java.net.URI.create(url)).toString();
      } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException ex) {
        throw new IllegalArgumentException("not a local file: " + url, ex);
      }
    } else if (l.matches("^[a-z][a-z0-9+.-]*://.*")) {
      throw new IllegalArgumentException("unsupported link type");
    }
    String abs = Paths.get(path).toAbsolutePath().normalize().toString();
    // Unix: starts with '/'; Windows: "C:\\…" or "\\\\server\\…" (never an option or protocol prefix either).
    if (!(abs.startsWith("/") || (Platform.isWindows() && Paths.get(abs).isAbsolute())))
      throw new IllegalArgumentException("not an absolute path: " + abs);
    return abs;
  }

  static Path createPrivateDir() throws IOException {
    String runtime = System.getenv("XDG_RUNTIME_DIR");
    Path base = (runtime != null && !runtime.isBlank() && Files.isDirectory(Paths.get(runtime)))
        ? Paths.get(runtime) : Paths.get(System.getProperty("java.io.tmpdir"));
    try {
      return Platform.privateTempDir(base, "cosmistream-mpv-");
    } catch (IOException ex) {
      // e.g. a read-only runtime dir in a sandbox: fall back to the temp dir (still a private 0700 directory)
      Path tmp = Paths.get(System.getProperty("java.io.tmpdir"));
      if (tmp.equals(base)) throw ex;
      return Platform.privateTempDir(tmp, "cosmistream-mpv-");
    }
  }

  private volatile Runnable onAudioRefused;
  private volatile boolean audioRefused;

  /**
   * Runs {@code r} (on the log thread, possibly more than once) when the sound system won't take mpv's stream. PipeWire
   * accepts a passthrough stream first and refuses it afterwards when the output can't play it (Bluetooth, analog):
   * mpv then retries for ever, without sound, and never decodes instead.
   */
  void onAudioRefused(Runnable r) {
    onAudioRefused = r;
    if (audioRefused) r.run();
  }

  /** Whether {@code line} of mpv's log says so. */
  static boolean outputRefused(String line) {
    return line.contains("[ao/") && (line.contains("no target node available") || line.contains("Stream in error state"));
  }

  private void pumpLog(Listener listener) {
    Thread t = new Thread(() -> {
      try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = r.readLine()) != null) {
          synchronized (logTail) {
            if (logTail.size() >= 15) logTail.removeFirst();
            logTail.addLast(line);
          }
          if (outputRefused(line)) {
            audioRefused = true;
            Runnable refused = onAudioRefused;
            if (refused != null) refused.run();
          }
        }
        int code = process.waitFor();
        String tail;
        synchronized (logTail) { tail = String.join("\n", logTail); }
        cleanup();
        if (!startFailed) listener.onExit(code, closing, tail);
      } catch (Exception ignored) {}
    }, "cosmistream-mpv-log");
    t.setDaemon(true);
    t.start();
  }

  private void connect(String sock, Listener listener) throws IOException {
    if (Platform.isWindows()) {
      this.channel = openPipe(sock);
    } else {
      Path path = Paths.get(sock);
      for (int i = 0; i < 300 && !Files.exists(path); i++) { // up to 15 s (cold start / hwdec probing)
        if (!process.isAlive()) throw new IOException("mpv exited during startup");
        sleep(50);
      }
      if (!Files.exists(path)) throw new IOException("mpv did not open its IPC socket in time");
      SocketChannel ch = SocketChannel.open(StandardProtocolFamily.UNIX);
      ch.connect(UnixDomainSocketAddress.of(path));
      this.channel = ch;
    }
    Thread reader = new Thread(() -> readLoop(listener), "cosmistream-mpv-ipc");
    reader.setDaemon(true);
    reader.start();
    for (int i = 0; i < OBSERVED.length; i++) command("observe_property", i + 1, OBSERVED[i]);
  }

  /**
   * Opens mpv's Windows named pipe once mpv has created it. Overlapped I/O (AsynchronousFileChannel), because the reader
   * thread blocks in read while commands are written: on a plain synchronous pipe handle Windows would queue the write
   * behind the pending read.
   */
  private ByteChannel openPipe(String name) throws IOException {
    Path pipe = Paths.get(name);
    IOException last = null;
    for (int i = 0; i < 300; i++) { // up to 15 s
      if (!process.isAlive()) throw new IOException("mpv exited during startup");
      try {
        java.nio.channels.AsynchronousFileChannel ch = java.nio.channels.AsynchronousFileChannel.open(pipe,
            java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE);
        return new ByteChannel() {
          @Override public int read(ByteBuffer dst) throws IOException { return await(ch.read(dst, 0)); }
          @Override public int write(ByteBuffer src) throws IOException { return await(ch.write(src, 0)); }
          @Override public boolean isOpen() { return ch.isOpen(); }
          @Override public void close() throws IOException { ch.close(); }
        };
      } catch (IOException e) {
        last = e; // not created yet, or busy
        sleep(50);
      }
    }
    throw new IOException("mpv did not open its IPC pipe in time", last);
  }

  private static int await(java.util.concurrent.Future<Integer> f) throws IOException {
    try {
      return f.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("interrupted", e);
    } catch (java.util.concurrent.ExecutionException e) {
      Throwable c = e.getCause();
      if (c instanceof java.nio.channels.AsynchronousCloseException) return -1;
      throw c instanceof IOException io ? io : new IOException(c);
    }
  }

  private void readLoop(Listener listener) {
    ByteBuffer buf = ByteBuffer.allocate(64 * 1024);
    // Split on raw '\n' bytes and decode whole lines, so multi-byte UTF-8 characters that straddle
    // two reads are not corrupted.
    java.io.ByteArrayOutputStream pending = new java.io.ByteArrayOutputStream();
    try {
      while (channel.isOpen()) {
        buf.clear();
        int n = channel.read(buf);
        if (n < 0) break;
        byte[] a = buf.array();
        int from = 0;
        for (int i = 0; i < n; i++) {
          if (a[i] != '\n') continue;
          pending.write(a, from, i - from);
          from = i + 1;
          String line = pending.toString(StandardCharsets.UTF_8);
          pending.reset();
          if (line.isBlank()) continue;
          try {
            Map<String, Object> msg = Json.obj(Json.parse(line, 4 * 1024 * 1024));
            if (msg == null) continue;
            String ev = Json.str(msg, "event");
            Long rid = ev == null ? Json.num(msg, "request_id") : null;
            if (rid != null) {
              CompletableFuture<Object> f = replies.remove(rid);
              if (f != null) {
                String err = Json.str(msg, "error");
                if (err == null || "success".equals(err)) f.complete(msg.get("data"));
                else f.completeExceptionally(new IOException("mpv: " + err));
              }
            } else if ("property-change".equals(ev)) listener.onProperty(Json.str(msg, "name"), msg.get("data"));
            else if (ev != null) listener.onEvent(ev, msg);
          } catch (Json.ParseException ignored) {
          } catch (RuntimeException ex) {
            // a listener bug must not kill the IPC reader (all property updates would stop)
            ex.printStackTrace();
          }
        }
        pending.write(a, from, n - from);
        if (pending.size() > 8 * 1024 * 1024) pending.reset();
      }
    } catch (IOException ignored) {}
    IOException gone = new IOException("mpv connection closed");
    replies.values().forEach(f -> f.completeExceptionally(gone));
    replies.clear();
  }

  /** Sends {"command":[...]} (fire-and-forget). */
  void command(Object... args) {
    if (vlc != null) { vlc.command(args); return; }
    send(Map.of("command", List.of(args)));
  }

  /**
   * Sends a command and returns its reply's {@code data}; the future fails when mpv reports an error
   * or the connection closes.
   */
  CompletableFuture<Object> request(Object... args) {
    if (vlc != null) return vlc.request(args);
    long id = nextRequestId.getAndIncrement();
    CompletableFuture<Object> f = new CompletableFuture<>();
    replies.put(id, f);
    if (!send(Map.of("command", List.of(args), "request_id", id))) {
      replies.remove(id);
      f.completeExceptionally(new IOException("mpv is not running"));
    }
    return f;
  }

  private synchronized boolean send(Map<String, Object> message) {
    if (channel == null || !channel.isOpen()) return false;
    String line = Json.write(message) + "\n";
    try {
      ByteBuffer b = ByteBuffer.wrap(line.getBytes(StandardCharsets.UTF_8));
      while (b.hasRemaining()) channel.write(b);
      return true;
    } catch (IOException ignored) {
      return false;
    }
  }

  void setProperty(String name, Object value) {
    if (vlc != null) { vlc.setProperty(name, value); return; }
    command("set_property", name, value);
  }

  void setPropertyString(String name, String value) {
    if (vlc != null) { vlc.setPropertyString(name, value); return; }
    command("set_property_string", name, value);
  }

  /**
   * Sets a per-load property. Path-list options ({@code audio-files}, {@code sub-files}) are sent as a one-element
   * node array, because their string form splits on ':' and would break URLs; "" clears them.
   */
  void setLoadProperty(String name, String value) {
    if (vlc != null) { vlc.setLoadProperty(name, value); return; }
    if ("http-header-fields".equals(name)) {
      if (value == null || value.isBlank()) {
        command("set_property", name, List.of());
      } else {
        List<String> lines = new ArrayList<>();
        for (String line : value.split("\\R")) {
          if (!line.isBlank()) lines.add(line.trim());
        }
        command("set_property", name, lines);
      }
    } else if (LIST_PROPS.contains(name)) {
      command("set_property", name, value == null || value.isEmpty() ? List.of() : List.of(value));
    } else {
      command("set_property_string", name, value == null ? "" : value);
    }
  }

  private static final java.util.Set<String> LIST_PROPS = java.util.Set.of("audio-files", "sub-files", "external-files");

  /** Shows {@code text} on mpv's OSD (drawn inside the video, so it is visible even when embedded). */
  void showText(String text, int millis) {
    if (vlc != null) { vlc.showText(text, millis); return; }
    command("show-text", text, millis);
  }

  boolean isAlive() { return vlc != null ? vlc.isAlive() : process.isAlive(); }

  @Override
  public void close() {
    if (vlc != null) { vlc.close(); return; }
    if (closing) return;
    closing = true;
    command("quit");
    Thread killer = new Thread(() -> {
      try {
        if (!process.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) process.destroyForcibly();
      } catch (InterruptedException ignored) {
        process.destroyForcibly();
      }
      cleanup();
    }, "cosmistream-mpv-stop");
    killer.setDaemon(true);
    killer.start();
  }

  /** Synchronous variant for JVM shutdown hooks. */
  void killNow() {
    if (vlc != null) { vlc.killNow(); return; }
    closing = true;
    process.destroyForcibly();
    cleanup();
  }

  private void cleanup() {
    try { if (channel != null) channel.close(); } catch (IOException ignored) {}
    deleteTree(socketDir);
  }

  static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) return;
    try (var walk = Files.walk(root)) {
      walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
      });
    } catch (IOException ignored) {}
  }

  private static void sleep(long ms) {
    try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
  }
}
