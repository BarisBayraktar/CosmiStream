package app.cosmistream;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fallback desktop player backed by system VLC / libVLC ({@code vlc}/{@code cvlc}) controlled over
 * its {@code oldrc} UNIX domain socket in a private 0700 directory. Translates VLC RC state and
 * commands to {@link EmbeddedMpv}'s property/event contract so {@link PlayerOverlay} and
 * {@link JellyfinMusic} can drive it transparently when {@code mpv} is missing or fails.
 *
 * <p>Inside a Flatpak sandbox the bundled {@code /app/bin/vlc} is used and the 0700 socket lives
 * inside {@code $XDG_CACHE_HOME}.
 */
final class EmbeddedVlc implements Closeable {

  /** Thrown when neither {@code vlc} nor {@code cvlc} is installed (locally or on Flatpak host). */
  static final class VlcMissingException extends IOException {
    VlcMissingException(Throwable cause) { super("vlc not found in PATH", cause); }
  }

  private static final Pattern STATE_NUM_PATTERN =
      Pattern.compile("\\(\\s*(?:play|stop|pause|opening|buffering)\\s+state:\\s*(\\d+)\\s*\\)", Pattern.CASE_INSENSITIVE);
  private static final Pattern STATE_WORD_PATTERN =
      Pattern.compile("\\(\\s*state\\s+(playing|paused|stopped|opening|buffering)\\s*\\)", Pattern.CASE_INSENSITIVE);
  private static final Pattern TRACK_LINE = Pattern.compile("^\\|\\s*(-?\\d+)\\s*-\\s*(.+?)\\s*$");
  private static final long LOAD_FAIL_AFTER_STOP_MS = 4_000L;
  private static final long LOAD_TIMEOUT_MS = 22_000L;

  private final Process process;
  private final Path socketDir;
  private final EmbeddedMpv.Listener listener;
  private final ArrayDeque<String> logTail = new ArrayDeque<>();
  private SocketChannel channel;
  private volatile boolean closing;
  private volatile boolean startFailed;

  private volatile double lastPos = 0.0;
  private volatile double lastDuration = Double.NaN;
  private volatile boolean lastPaused = false;
  private volatile boolean lastEof = false;
  private volatile boolean fileLoadedSent = false;
  private volatile boolean loadErrorSent = false;
  private volatile long loadStartedAtMs = 0L;
  private volatile double lastVolume = 100.0;
  private volatile boolean muted = false;
  private volatile double lastSpeed = 1.0;
  /** Subtitle / audio delay VLC was stepped to (seconds); oldrc can't report them. */
  private double lastSubDelay = 0, lastAudioDelay = 0;

  private EmbeddedVlc(Process process, Path socketDir, EmbeddedMpv.Listener listener) {
    this.process = process;
    this.socketDir = socketDir;
    this.listener = listener;
  }

  static EmbeddedVlc start(String url, String title, EmbeddedMpv.Listener listener, boolean audioOnly,
                           Map<String, String> properties) throws IOException {
    boolean inFlatpak = System.getenv("FLATPAK_ID") != null && !System.getenv("FLATPAK_ID").isBlank();
    Path dir = createVlcSocketDir(inFlatpak);
    Path sock = dir.resolve("vlc.sock");
    List<String> args = new ArrayList<>();
    args.add("--intf");
    args.add("oldrc");
    args.add("--rc-unix");
    args.add(sock.toString());
    args.add("--no-video-title-show");
    args.add("--http-reconnect");
    args.add("--quiet");
    if (audioOnly) args.add("--no-video");
    if (title != null && !title.isBlank()) args.add("--meta-title=" + sanitizeSingleLine(title));

    String ua = properties.get("user-agent");
    if (ua != null && !ua.isBlank()) args.add("--http-user-agent=" + sanitizeSingleLine(ua));
    String ref = properties.get("referrer");
    if (ref != null && !ref.isBlank()) args.add("--http-referrer=" + sanitizeSingleLine(ref));
    String startStr = properties.get("start");
    if (startStr != null && !startStr.isBlank() && !"none".equalsIgnoreCase(startStr)) {
      try {
        double secs = Double.parseDouble(startStr.startsWith("+") ? startStr.substring(1) : startStr);
        if (secs > 0.5) args.add(String.format(Locale.ROOT, "--start-time=%.3f", secs));
      } catch (NumberFormatException ignored) {}
    }
    String audioSlave = properties.get("audio-files");
    if (audioSlave != null && !audioSlave.isBlank()) args.add("--input-slave=" + sanitizeSingleLine(audioSlave));

    Process p = launchVlc(args, audioOnly, inFlatpak, dir);
    EmbeddedVlc vlc = new EmbeddedVlc(p, dir, listener);
    vlc.pumpLog();
    try {
      vlc.connect(sock);
      vlc.loadStartedAtMs = System.currentTimeMillis();
      vlc.loadErrorSent = false;
      vlc.sendCommand("add " + toMrl(url));
      vlc.startPoller();
    } catch (IOException | RuntimeException ex) {
      vlc.closing = true;
      vlc.startFailed = true;
      vlc.killNow();
      throw ex;
    }
    return vlc;
  }

  /**
   * Creates a 0700 directory for VLC's UNIX control socket. Inside Flatpak, places it under
   * {@code $XDG_CACHE_HOME} (which is bind-mounted at the exact same path on the host so
   * {@code flatpak-spawn --host vlc} can bind the socket and CosmiStream can connect to it).
   */
  private static Path createVlcSocketDir(boolean inFlatpak) throws IOException {
    if (!inFlatpak) return EmbeddedMpv.createPrivateDir();
    String cacheEnv = System.getenv("XDG_CACHE_HOME");
    Path parent = (cacheEnv != null && !cacheEnv.isBlank())
        ? Paths.get(cacheEnv)
        : Paths.get(System.getProperty("user.home", "."), ".var", "app", System.getenv("FLATPAK_ID"), "cache");
    Files.createDirectories(parent);
    try {
      return Files.createTempDirectory(parent, "cosmistream-vlc-",
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    } catch (UnsupportedOperationException ex) {
      return Files.createTempDirectory(parent, "cosmistream-vlc-");
    }
  }

  private static Process launchVlc(List<String> args, boolean audioOnly, boolean inFlatpak, Path dir) throws IOException {
    String[] binaries = audioOnly ? new String[]{"cvlc", "vlc"} : new String[]{"vlc", "cvlc"};
    List<List<String>> candidates = new ArrayList<>();
    for (String bin : binaries) {
      List<String> cmd = new ArrayList<>(args.size() + 1);
      cmd.add(Platform.exe(bin));
      cmd.addAll(args);
      candidates.add(cmd);
    }
    // Inside Flatpak, VLC is bundled in /app/bin. There is deliberately no flatpak-spawn --host fallback: the
    // sandbox has no org.freedesktop.Flatpak access (it would allow running any command on the host).
    IOException lastErr = null;
    for (List<String> cmd : candidates) {
      ProcessBuilder pb = new ProcessBuilder(cmd);
      pb.redirectErrorStream(true);
      try {
        return pb.start();
      } catch (IOException ex) {
        lastErr = ex;
      }
    }
    EmbeddedMpv.deleteTree(dir);
    throw new VlcMissingException(lastErr);
  }

  private static String sanitizeSingleLine(String s) {
    return s == null ? "" : s.replace("\r", "").replace("\n", "").trim();
  }

  /**
   * Turns a playable target into a single-token VLC MRL. VLC's RC "add" command splits on whitespace and treats
   * extra tokens as options (e.g. {@code :sout=...}), so every whitespace / control character must be
   * percent-encoded; anything that still contains one is rejected.
   */
  static String toMrl(String url) {
    String target = EmbeddedMpv.target(url);
    String mrl;
    if (target.startsWith("/")) {
      mrl = Paths.get(target).toUri().toASCIIString(); // Path.toUri() percent-encodes spaces etc.
    } else {
      mrl = encodeUnsafeChars(target.trim());
      String lower = mrl.toLowerCase(Locale.ROOT);
      if (!lower.startsWith("http://") && !lower.startsWith("https://") && !lower.startsWith("file:/")) {
        throw new IllegalArgumentException("unsupported link type");
      }
      try {
        mrl = new java.net.URI(mrl).toASCIIString();
      } catch (java.net.URISyntaxException ignored) {
        // Lenient URLs (e.g. '[' in a path) stay as encoded above; the whitespace check below still applies.
      }
    }
    for (int i = 0; i < mrl.length(); i++) {
      char c = mrl.charAt(i);
      if (Character.isWhitespace(c) || Character.isISOControl(c) || Character.isSpaceChar(c)) {
        throw new IllegalArgumentException("stream URL contains whitespace");
      }
    }
    return mrl;
  }

  /** Percent-encodes whitespace, control characters and characters that are never legal in a URI. */
  private static String encodeUnsafeChars(String s) {
    StringBuilder sb = new StringBuilder(s.length() + 16);
    for (int i = 0; i < s.length(); ) {
      int cp = s.codePointAt(i);
      i += Character.charCount(cp);
      boolean unsafe = Character.isWhitespace(cp) || Character.isISOControl(cp) || Character.isSpaceChar(cp)
          || cp == '"' || cp == '<' || cp == '>' || cp == '\\' || cp == '^' || cp == '`'
          || cp == '{' || cp == '|' || cp == '}' || cp > 0x7E;
      if (!unsafe) {
        sb.appendCodePoint(cp);
        continue;
      }
      for (byte b : new String(Character.toChars(cp)).getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
        sb.append('%').append(String.format(Locale.ROOT, "%02X", b & 0xFF));
      }
    }
    return sb.toString();
  }

  private void pumpLog() {
    Thread t = new Thread(() -> {
      try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = r.readLine()) != null) {
          synchronized (logTail) {
            if (logTail.size() >= 15) logTail.removeFirst();
            logTail.addLast(line);
          }
        }
        int code = process.waitFor();
        String tail;
        synchronized (logTail) { tail = String.join("\n", logTail); }
        cleanup();
        if (!startFailed) listener.onExit(code, closing, tail);
      } catch (Exception ignored) {}
    }, "cosmistream-vlc-log");
    t.setDaemon(true);
    t.start();
  }

  private void connect(Path sock) throws IOException {
    for (int i = 0; i < 300 && !Files.exists(sock); i++) {
      if (!process.isAlive()) throw new IOException("vlc exited during startup");
      sleep(50);
    }
    if (!Files.exists(sock)) throw new IOException("vlc did not open its RC socket in time");
    SocketChannel ch = SocketChannel.open(StandardProtocolFamily.UNIX);
    ch.connect(UnixDomainSocketAddress.of(sock));
    ch.configureBlocking(false);
    this.channel = ch;
    sleep(60);
    drainAvailable(100);
  }

  private void startPoller() {
    Thread t = new Thread(() -> {
      int tick = 0;
      boolean tracksRefreshed = false;
      boolean sawOpening = false;
      while (!closing && process.isAlive() && channel != null && channel.isOpen()) {
        try {
          String statusOut = query("status", 250);
          int state = parseState(statusOut);
          String timeOut = query("get_time", 200);
          String lenOut = query("get_length", 200);

          double pos = parseFirstDouble(timeOut);
          double len = parseFirstDouble(lenOut);

          if (state == 1 || state == 2) sawOpening = true;

          if (!Double.isNaN(len) && len > 0) {
            if (Double.isNaN(lastDuration) || Math.abs(len - lastDuration) > 0.5) {
              lastDuration = len;
              listener.onProperty("duration", len);
              listener.onProperty("seekable", Boolean.TRUE);
            }
          }
          if (!Double.isNaN(pos) && pos >= 0) {
            lastPos = pos;
            listener.onProperty("time-pos", pos);
          }

          if (!fileLoadedSent && (state == 3 || (!Double.isNaN(len) && len > 0) || (!Double.isNaN(pos) && pos > 0))) {
            fileLoadedSent = true;
            loadErrorSent = false;
            listener.onProperty("volume", lastVolume);
            listener.onProperty("speed", lastSpeed);
            listener.onProperty("mute", muted);
            listener.onEvent("file-loaded", Map.of());
          }

          // Detect dead/unreachable streams: VLC returns to stopped (5) without exiting oldrc.
          if (!fileLoadedSent && !loadErrorSent && loadStartedAtMs > 0) {
            long elapsed = System.currentTimeMillis() - loadStartedAtMs;
            boolean stoppedAfterTry = (state == 5 && (sawOpening || elapsed >= LOAD_FAIL_AFTER_STOP_MS));
            boolean timedOut = (elapsed >= LOAD_TIMEOUT_MS);
            if (stoppedAfterTry || timedOut) {
              loadErrorSent = true;
              listener.onEvent("end-file", Map.of(
                  "reason", "error",
                  "file_error", timedOut ? "timed out opening stream" : "loading failed"
              ));
            }
          }

          boolean nowPaused = (state == 4);
          if (state == 3 || state == 4) {
            if (nowPaused != lastPaused) {
              lastPaused = nowPaused;
              listener.onProperty("pause", nowPaused);
            }
          }

          boolean nowBuffering = (state == 1 || state == 2);
          listener.onProperty("paused-for-cache", nowBuffering);

          if (fileLoadedSent && state == 5 && !Double.isNaN(lastDuration) && lastDuration > 1.0 && lastPos >= lastDuration - 2.0) {
            if (!lastEof) {
              lastEof = true;
              listener.onProperty("eof-reached", Boolean.TRUE);
            }
          } else if (state == 3 && lastEof) {
            lastEof = false;
            listener.onProperty("eof-reached", Boolean.FALSE);
          }

          if (fileLoadedSent && (!tracksRefreshed || tick % 10 == 0)) {
            tracksRefreshed = true;
            refreshTracks();
          }
          tick++;
        } catch (Exception ignored) {}
        sleep(400);
      }
    }, "cosmistream-vlc-poll");
    t.setDaemon(true);
    t.start();
  }

  private void refreshTracks() {
    List<Map<String, Object>> all = new ArrayList<>();
    long curVid = parseTrackSection(query("vtrack", 200), "video", all);
    long curAud = parseTrackSection(query("atrack", 200), "audio", all);
    long curSub = parseTrackSection(query("strack", 200), "sub", all);
    listener.onProperty("track-list", all);
    listener.onProperty("vid", curVid >= 0 ? curVid : Boolean.FALSE);
    listener.onProperty("aid", curAud >= 0 ? curAud : Boolean.FALSE);
    listener.onProperty("sid", curSub >= 0 ? curSub : Boolean.FALSE);
  }

  private static long parseTrackSection(String out, String type, List<Map<String, Object>> dest) {
    if (out == null || out.isBlank()) return -1;
    long selectedId = -1;
    for (String raw : out.split("\\r?\\n")) {
      Matcher m = TRACK_LINE.matcher(raw.trim());
      if (!m.matches()) continue;
      long id = Long.parseLong(m.group(1));
      String label = m.group(2).trim();
      boolean sel = label.endsWith("*");
      if (sel) label = label.substring(0, label.length() - 1).trim();
      if (id < 0) continue; // -1 = Disable
      if (sel) selectedId = id;
      Map<String, Object> t = new LinkedHashMap<>();
      t.put("type", type);
      t.put("id", id);
      t.put("title", label);
      t.put("selected", sel);
      dest.add(t);
    }
    return selectedId;
  }

  private static int parseState(String out) {
    if (out == null) return -1;
    int last = -1;
    Matcher m = STATE_NUM_PATTERN.matcher(out);
    while (m.find()) {
      try { last = Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
    }
    if (last >= 0) return last;
    Matcher wm = STATE_WORD_PATTERN.matcher(out);
    while (wm.find()) {
      last = switch (wm.group(1).toLowerCase(Locale.ROOT)) {
        case "opening" -> 1;
        case "buffering" -> 2;
        case "playing" -> 3;
        case "paused" -> 4;
        case "stopped" -> 5;
        default -> last;
      };
    }
    return last;
  }

  private static double parseFirstDouble(String out) {
    if (out == null) return Double.NaN;
    for (String line : out.split("\\r?\\n")) {
      String s = line.trim();
      if (s.isEmpty() || s.startsWith(">") || s.contains(":")) continue;
      try {
        return Double.parseDouble(s);
      } catch (NumberFormatException ignored) {}
    }
    return Double.NaN;
  }

  private synchronized String query(String cmd, int waitMs) {
    if (channel == null || !channel.isOpen()) return "";
    try {
      drainAvailable(0);
      byte[] bytes = (cmd + "\n").getBytes(StandardCharsets.UTF_8);
      ByteBuffer wb = ByteBuffer.wrap(bytes);
      while (wb.hasRemaining()) channel.write(wb);
      return drainAvailable(waitMs);
    } catch (IOException ignored) {
      return "";
    }
  }

  private synchronized boolean sendCommand(String cmd) {
    if (channel == null || !channel.isOpen()) return false;
    try {
      byte[] bytes = (cmd + "\n").getBytes(StandardCharsets.UTF_8);
      ByteBuffer wb = ByteBuffer.wrap(bytes);
      while (wb.hasRemaining()) channel.write(wb);
      drainAvailable(40);
      return true;
    } catch (IOException ignored) {
      return false;
    }
  }

  private String drainAvailable(int maxWaitMs) throws IOException {
    if (channel == null || !channel.isOpen()) return "";
    ByteBuffer buf = ByteBuffer.allocate(8192);
    StringBuilder sb = new StringBuilder();
    long deadline = System.currentTimeMillis() + maxWaitMs;
    long quietUntil = 0;
    while (true) {
      buf.clear();
      int n = channel.read(buf);
      if (n > 0) {
        sb.append(new String(buf.array(), 0, n, StandardCharsets.UTF_8));
        quietUntil = System.currentTimeMillis() + 25;
        continue;
      }
      if (n < 0) break;
      long now = System.currentTimeMillis();
      if (sb.length() > 0 && now >= quietUntil) break;
      if (now >= deadline) break;
      sleep(10);
    }
    return sb.toString();
  }

  void command(Object... args) {
    if (args == null || args.length == 0) return;
    String op = String.valueOf(args[0]);
    switch (op) {
      case "loadfile" -> {
        if (args.length >= 2) {
          fileLoadedSent = false;
          loadErrorSent = false;
          loadStartedAtMs = System.currentTimeMillis();
          lastDuration = Double.NaN;
          lastPos = 0.0;
          lastEof = false;
          sendCommand("clear");
          sendCommand("add " + toMrl(String.valueOf(args[1])));
        }
      }
      case "seek" -> {
        if (args.length >= 2 && args[1] instanceof Number n) {
          String mode = args.length >= 3 ? String.valueOf(args[2]) : "absolute";
          double target = "relative".equals(mode) ? Math.max(0.0, lastPos + n.doubleValue()) : Math.max(0.0, n.doubleValue());
          lastPos = target;
          sendCommand("seek " + Math.round(target));
          listener.onProperty("time-pos", target);
        }
      }
      case "sub-add" -> {
        if (args.length >= 2) {
          String subPath = sanitizeSingleLine(String.valueOf(args[1]));
          if (!subPath.isEmpty()) {
            // add_subtitle also splits on whitespace: pass a percent-encoded single token.
            try {
              subPath = subPath.startsWith("/") ? subPath : toMrl(subPath);
            } catch (IllegalArgumentException ex) {
              return;
            }
            if (subPath.startsWith("/") && subPath.chars().anyMatch(ch -> Character.isWhitespace(ch) || Character.isISOControl(ch))) return;
            sendCommand("add_subtitle " + subPath);
            refreshTracks();
          }
        }
      }
      case "quit" -> sendCommand("quit");
      case "show-text" -> { /* VLC oldrc has no arbitrary OSD text command */ }
      default -> { }
    }
  }

  CompletableFuture<Object> request(Object... args) {
    CompletableFuture<Object> f = new CompletableFuture<>();
    if (args != null && args.length > 0 && "screenshot-to-file".equals(String.valueOf(args[0]))) {
      // libVLC has no frame grab here: fail so the player doesn't claim "Screenshot saved".
      f.completeExceptionally(new IOException("Screenshots need the mpv player (Settings \u2192 Player)"));
    } else if (args != null && args.length > 0) {
      command(args);
      f.complete(null);
    } else {
      f.completeExceptionally(new IOException("empty request"));
    }
    return f;
  }

  void setProperty(String name, Object value) {
    if (name == null) return;
    switch (name) {
      case "pause" -> {
        boolean wantPause = Boolean.TRUE.equals(value);
        if (!wantPause) {
          sendCommand("play");
          lastPaused = false;
          listener.onProperty("pause", false);
        } else {
          // oldrc's "pause" is a toggle; only send it if VLC is currently playing (state 3).
          int st = parseState(query("status", 200));
          if (st == 3 || (st < 0 && !lastPaused)) {
            sendCommand("pause");
          }
          lastPaused = true;
          listener.onProperty("pause", true);
        }
      }
      case "volume" -> {
        if (value instanceof Number n) {
          lastVolume = Math.max(0.0, Math.min(130.0, n.doubleValue()));
          if (!muted) sendCommand("volume " + Math.round(lastVolume * 2.56));
          listener.onProperty("volume", lastVolume);
        }
      }
      case "mute" -> {
        muted = Boolean.TRUE.equals(value);
        sendCommand("volume " + (muted ? 0 : Math.round(lastVolume * 2.56)));
        listener.onProperty("mute", muted);
      }
      case "sub-delay", "audio-delay" -> {
        // oldrc has no absolute delay command: step VLC's own hotkeys (50 ms each) from the last known value.
        if (!(value instanceof Number n)) return;
        boolean sub = name.equals("sub-delay");
        double target = Math.max(-600, Math.min(600, n.doubleValue()));
        double current = sub ? lastSubDelay : lastAudioDelay;
        long steps = Math.round((target - current) / 0.05);
        String key = (sub ? "key-subdelay-" : "key-audiodelay-") + (steps > 0 ? "up" : "down");
        for (long i = 0; i < Math.min(Math.abs(steps), 400); i++) sendCommand("key " + key);
        double reached = current + Math.signum(steps) * Math.min(Math.abs(steps), 400) * 0.05;
        if (sub) lastSubDelay = reached;
        else lastAudioDelay = reached;
        listener.onProperty(name, reached);
      }
      case "speed" -> {
        if (value instanceof Number n) {
          lastSpeed = n.doubleValue();
          sendCommand(String.format(Locale.ROOT, "rate %.3f", lastSpeed));
          listener.onProperty("speed", lastSpeed);
        }
      }
      case "aid" -> {
        long id = trackArg(value);
        sendCommand("atrack " + id);
        refreshTracks();
      }
      case "sid" -> {
        long id = trackArg(value);
        sendCommand("strack " + id);
        refreshTracks();
      }
      case "vid" -> {
        long id = trackArg(value);
        sendCommand("vtrack " + id);
        refreshTracks();
      }
      default -> { }
    }
  }

  private static long trackArg(Object value) {
    if (value instanceof Number n) return n.longValue();
    if (value instanceof String s && !"no".equalsIgnoreCase(s)) {
      try { return Long.parseLong(s); } catch (NumberFormatException ignored) {}
    }
    return -1;
  }

  void setPropertyString(String name, String value) {
    setProperty(name, value);
  }

  void setLoadProperty(String name, String value) {
    if ("aid".equals(name) || "sid".equals(name) || "vid".equals(name)) setProperty(name, value);
  }

  void showText(String text, int millis) {
    // VLC oldrc does not expose OSD message text.
  }

  boolean isAlive() { return process.isAlive(); }

  @Override
  public void close() {
    if (closing) return;
    closing = true;
    sendCommand("quit");
    Thread killer = new Thread(() -> {
      try {
        if (!process.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) process.destroyForcibly();
      } catch (InterruptedException ignored) {
        process.destroyForcibly();
      }
      cleanup();
    }, "cosmistream-vlc-stop");
    killer.setDaemon(true);
    killer.start();
  }

  void killNow() {
    closing = true;
    process.destroyForcibly();
    cleanup();
  }

  private void cleanup() {
    try { if (channel != null) channel.close(); } catch (IOException ignored) {}
    EmbeddedMpv.deleteTree(socketDir);
  }

  private static void sleep(long ms) {
    try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
  }
}
