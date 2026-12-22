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
 */
final class EmbeddedVlc implements Closeable {

  /** Thrown when neither {@code vlc} nor {@code cvlc} is installed. */
  static final class VlcMissingException extends IOException {
    VlcMissingException(Throwable cause) { super("vlc not found in PATH", cause); }
  }

  private static final Pattern STATE_PATTERN = Pattern.compile("\\(\\s*(?:play|stop|pause)\\s+state:\\s*(\\d+)\\s*\\)");
  private static final Pattern TRACK_LINE = Pattern.compile("^\\|\\s*(-?\\d+)\\s*-\\s*(.+?)\\s*$");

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
  private volatile double lastVolume = 100.0;
  private volatile boolean muted = false;
  private volatile double lastSpeed = 1.0;

  private EmbeddedVlc(Process process, Path socketDir, EmbeddedMpv.Listener listener) {
    this.process = process;
    this.socketDir = socketDir;
    this.listener = listener;
  }

  static EmbeddedVlc start(String url, String title, EmbeddedMpv.Listener listener, boolean audioOnly,
                           Map<String, String> properties) throws IOException {
    Path dir = EmbeddedMpv.createPrivateDir();
    Path sock = dir.resolve("vlc.sock");
    List<String> args = new ArrayList<>();
    args.add("--intf");
    args.add("oldrc");
    args.add("--rc-unix");
    args.add(sock.toString());
    args.add("--no-video-title-show");
    args.add("--play-and-pause");
    args.add("--quiet");
    if (audioOnly) args.add("--no-video");
    if (title != null && !title.isBlank()) args.add("--meta-title=" + title);

    String ua = properties.get("user-agent");
    if (ua != null && !ua.isBlank()) args.add("--http-user-agent=" + ua);
    String ref = properties.get("referrer");
    if (ref != null && !ref.isBlank()) args.add("--http-referrer=" + ref);
    String startStr = properties.get("start");
    if (startStr != null && !startStr.isBlank() && !"none".equalsIgnoreCase(startStr)) {
      try {
        double secs = Double.parseDouble(startStr.startsWith("+") ? startStr.substring(1) : startStr);
        if (secs > 0.5) args.add(String.format(Locale.ROOT, "--start-time=%.3f", secs));
      } catch (NumberFormatException ignored) {}
    }
    String audioSlave = properties.get("audio-files");
    if (audioSlave != null && !audioSlave.isBlank()) args.add("--input-slave=" + audioSlave);

    Process p = launchVlc(args, audioOnly, dir);
    EmbeddedVlc vlc = new EmbeddedVlc(p, dir, listener);
    vlc.pumpLog();
    try {
      vlc.connect(sock);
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

  private static Process launchVlc(List<String> args, boolean audioOnly, Path dir) throws IOException {
    String[] binaries = audioOnly ? new String[]{"cvlc", "vlc"} : new String[]{"vlc", "cvlc"};
    IOException lastErr = null;
    for (String bin : binaries) {
      List<String> cmd = new ArrayList<>(args.size() + 1);
      cmd.add(bin);
      cmd.addAll(args);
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

  private static String toMrl(String url) {
    String target = EmbeddedMpv.target(url);
    if (target.startsWith("/")) return Paths.get(target).toUri().toString();
    return target;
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
    // Drain any initial greeting banner.
    sleep(60);
    drainAvailable(100);
  }

  private void startPoller() {
    Thread t = new Thread(() -> {
      int tick = 0;
      boolean tracksRefreshed = false;
      while (!closing && process.isAlive() && channel != null && channel.isOpen()) {
        try {
          String statusOut = query("status", 250);
          int state = parseState(statusOut);
          String timeOut = query("get_time", 200);
          String lenOut = query("get_length", 200);

          double pos = parseFirstDouble(timeOut);
          double len = parseFirstDouble(lenOut);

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
            listener.onProperty("volume", lastVolume);
            listener.onProperty("speed", lastSpeed);
            listener.onProperty("mute", muted);
            listener.onEvent("file-loaded", Map.of());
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
    Matcher m = STATE_PATTERN.matcher(out);
    while (m.find()) {
      try { last = Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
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
          String subPath = String.valueOf(args[1]);
          sendCommand("add_subtitle " + subPath);
          refreshTracks();
        }
      }
      case "quit" -> sendCommand("quit");
      case "show-text" -> { /* VLC oldrc has no arbitrary OSD text command */ }
      default -> { }
    }
  }

  CompletableFuture<Object> request(Object... args) {
    CompletableFuture<Object> f = new CompletableFuture<>();
    if (args != null && args.length > 0) {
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
        if (wantPause != lastPaused) {
          sendCommand(wantPause ? "pause" : "play");
          lastPaused = wantPause;
          listener.onProperty("pause", wantPause);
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
    // Initial load options are applied on process launch; runtime track properties map via setProperty.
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
