package app.cosmistream;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Native Syncplay 1.x JSON-lines-over-TCP Watch Together client (compatible with syncplay.pl:8999
 * and self-hosted Syncplay servers). Synchronizes play/pause, seek position, room presence and chat
 * across Desktop, Android and Android TV without requiring an external Syncplay install.
 *
 * <p>Like the official client, it asks for opportunistic TLS ({@code {"TLS":{"startTLS":"send"}}}) before the
 * Hello; when the server agrees the socket is upgraded with certificate and hostname verification. Servers without
 * TLS keep working in plain text (the UI is told the connection is unencrypted), but only for rooms without a
 * password: that is never sent unencrypted.
 */
final class WatchTogetherClient implements Closeable {

  interface Listener {
    void onConnected(String room, String username, List<String> members);
    void onMembersChanged(List<String> members);
    void onRemoteState(double positionSec, boolean paused, boolean doSeek, String setBy);
    void onNotice(String message);
    void onDisconnected(String reason);
  }

  interface PlaybackSnapshot {
    double positionSeconds();
    double durationSeconds();
    boolean isPaused();
    String fileName();
  }

  /** A Syncplay server sends State about once a second; silence this long means the connection is gone. */
  private static final int READ_TIMEOUT_MS = 30_000;
  private static final int MAX_LINE_CHARS = 512 * 1024;

  private final String serverHost;
  private final int serverPort;
  private final String room;
  private final String username;
  private final String password;
  private final PlaybackSnapshot snapshot;
  private final Listener listener;

  private final Set<String> members = Collections.synchronizedSet(new LinkedHashSet<>());
  private final AtomicInteger clientIgnoreSeq = new AtomicInteger(0);
  private volatile Socket socket;
  private volatile BufferedWriter writer;
  private volatile boolean closed;
  private volatile boolean connected;
  private volatile String assignedUsername;
  private volatile long suppressLocalUntilMs;
  private volatile double lastSentRtt;
  private volatile boolean encrypted;

  boolean isEncrypted() { return encrypted; }

  WatchTogetherClient(
      String server,
      String room,
      String username,
      String password,
      PlaybackSnapshot snapshot,
      Listener listener
  ) {
    String s = server == null || server.isBlank() ? "syncplay.pl:8999" : server.trim();
    int colon = s.lastIndexOf(':');
    if (colon > 0 && colon < s.length() - 1) {
      this.serverHost = s.substring(0, colon).trim();
      int p = 8999;
      try { p = Integer.parseInt(s.substring(colon + 1).trim()); } catch (NumberFormatException ignored) {}
      this.serverPort = p;
    } else {
      this.serverHost = s;
      this.serverPort = 8999;
    }
    this.room = room == null || room.isBlank() ? "cosmistream" : room.trim();
    this.username = username == null || username.isBlank() ? "CosmiStream" : username.trim();
    this.password = password == null ? "" : password;
    this.assignedUsername = this.username;
    this.snapshot = snapshot;
    this.listener = listener;
  }

  String room() { return room; }
  String server() { return serverHost + ":" + serverPort; }
  boolean isConnected() { return connected && !closed; }
  List<String> members() {
    synchronized (members) { return new ArrayList<>(members); }
  }

  void connectAsync() {
    Thread t = new Thread(this::runLoop, "cosmistream-watch-together");
    t.setDaemon(true);
    t.start();
  }

  private void runLoop() {
    String disconnectReason = null;
    try {
      Socket s = openSocket();
      String tlsReply;
      try {
        tlsReply = negotiateTls(s);
      } catch (IOException ex) {
        // Very old servers drop unknown commands: reconnect without asking for TLS.
        closeQuietly();
        s = openSocket();
        tlsReply = "false";
      }
      s.setSoTimeout(READ_TIMEOUT_MS); // also bounds the TLS handshake
      if ("true".equals(tlsReply)) {
        s = upgradeToTls(s);
        encrypted = true;
      } else {
        String plain = "Watch Together: " + serverHost + " doesn't support TLS \u2014 the connection is not encrypted";
        // Anyone on the path can fake this answer to get the room password, so it never goes out in plain text.
        if (!password.isEmpty()) throw new IOException(plain);
        listener.onNotice(plain);
      }
      this.socket = s;
      this.writer = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
      sendHello();
      try (BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while (!closed && (line = readLine(reader, MAX_LINE_CHARS)) != null) {
          if (line.isBlank()) continue;
          handleLine(line);
        }
      }
      if (!closed) disconnectReason = "Connection closed by server";
    } catch (IOException ex) {
      if (!closed) disconnectReason = ex.getMessage() != null ? ex.getMessage() : "Connection failed";
    } finally {
      connected = false;
      closeQuietly();
      if (!closed) listener.onDisconnected(disconnectReason != null ? disconnectReason : "Disconnected");
    }
  }

  /** {@link BufferedReader#readLine} that gives up on a line longer than {@code max}. */
  static String readLine(java.io.Reader in, int max) throws IOException {
    StringBuilder line = new StringBuilder();
    int c;
    while ((c = in.read()) >= 0) {
      if (c == '\n') return line.toString();
      if (line.length() >= max) throw new IOException("Watch Together: oversized reply");
      if (c != '\r') line.append((char) c);
    }
    return line.length() == 0 ? null : line.toString();
  }

  private Socket openSocket() throws IOException {
    Socket s = new Socket();
    s.connect(new InetSocketAddress(serverHost, serverPort), 10_000);
    s.setTcpNoDelay(true);
    this.socket = s;
    return s;
  }

  /**
   * Sends Syncplay's startTLS request and returns the server's answer ("true" / "false"); a server that answers
   * with anything else, or not within a few seconds, is treated as "false".
   */
  private String negotiateTls(Socket s) throws IOException {
    OutputStreamWriter w = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8);
    w.write(Json.write(Map.of("TLS", Map.of("startTLS", "send"))));
    w.write("\r\n");
    w.flush();
    int prevTimeout = s.getSoTimeout();
    s.setSoTimeout(5_000);
    try {
      // Read exactly one line byte-by-byte so nothing after it (the TLS handshake) is consumed.
      InputStream in = s.getInputStream();
      java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
      int b;
      while ((b = in.read()) >= 0 && b != '\n') {
        if (buf.size() > 64 * 1024) throw new IOException("Watch Together: oversized reply");
        buf.write(b);
      }
      if (b < 0 && buf.size() == 0) throw new IOException("Connection closed during TLS negotiation");
      Map<String, Object> msg = Json.obj(Json.parse(buf.toString(StandardCharsets.UTF_8).trim(), 64 * 1024));
      Map<String, Object> tls = msg == null ? null : Json.obj(msg.get("TLS"));
      String v = tls == null ? null : Json.str(tls, "startTLS");
      if (tls == null && msg != null) handleLine(buf.toString(StandardCharsets.UTF_8)); // e.g. an Error notice
      return "true".equalsIgnoreCase(v) ? "true" : "false";
    } catch (SocketTimeoutException | Json.ParseException ex) {
      return "false";
    } finally {
      s.setSoTimeout(prevTimeout);
    }
  }

  private Socket upgradeToTls(Socket plain) throws IOException {
    SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
        .createSocket(plain, serverHost, serverPort, true);
    SSLParameters params = tls.getSSLParameters();
    params.setEndpointIdentificationAlgorithm("HTTPS"); // verify the certificate matches serverHost
    tls.setSSLParameters(params);
    tls.setUseClientMode(true);
    tls.startHandshake();
    this.socket = tls;
    return tls;
  }

  private void sendHello() {
    Map<String, Object> features = new LinkedHashMap<>();
    features.put("sharedPlaylists", false);
    features.put("chat", true);
    features.put("featureList", true);
    features.put("readiness", true);
    features.put("managedRooms", false);

    Map<String, Object> hello = new LinkedHashMap<>();
    hello.put("username", username);
    if (!password.isEmpty()) hello.put("password", md5Hex(password));
    hello.put("room", Map.of("name", room));
    hello.put("version", "1.7.3");
    hello.put("features", features);
    sendPacket(Map.of("Hello", hello));
  }

  private void handleLine(String line) {
    Map<String, Object> msg;
    try {
      msg = Json.obj(Json.parse(line, 512 * 1024));
    } catch (Json.ParseException ex) {
      return;
    }
    if (msg == null) return;

    Map<String, Object> hello = Json.obj(msg.get("Hello"));
    if (hello != null) {
      String u = Json.str(hello, "username");
      if (u != null && !u.isBlank()) assignedUsername = u;
      connected = true;
      members.add(assignedUsername);
      sendReady(true);
      sendFileInfo();
      sendPacket(Map.of("List", Map.of()));
      listener.onConnected(room, assignedUsername, members());
    }

    Map<String, Object> state = Json.obj(msg.get("State"));
    if (state != null) handleState(state);

    Map<String, Object> set = Json.obj(msg.get("Set"));
    if (set != null) handleSet(set);

    Map<String, Object> list = Json.obj(msg.get("List"));
    if (list != null) handleList(list);

    Map<String, Object> chat = Json.obj(msg.get("Chat"));
    if (chat != null) {
      String from = Json.str(chat, "username");
      String text = Json.str(chat, "message");
      if (text != null && !text.isBlank()) {
        listener.onNotice((from != null && !from.isBlank() ? from + ": " : "") + text);
      }
    }

    Map<String, Object> err = Json.obj(msg.get("Error"));
    if (err != null) {
      String errMsg = Json.str(err, "message");
      if (errMsg != null && !errMsg.isBlank()) listener.onNotice("Watch Together: " + errMsg);
    }
  }

  private void handleState(Map<String, Object> state) {
    Map<String, Object> ping = Json.obj(state.get("ping"));
    Map<String, Object> playstate = Json.obj(state.get("playstate"));
    Map<String, Object> ignore = Json.obj(state.get("ignoringOnTheFly"));
    Long serverIgnore = ignore != null ? Json.num(ignore, "server") : null;

    // Reply promptly to server ping to keep the Syncplay session synchronized.
    if (ping != null || serverIgnore != null) {
      double nowSec = System.currentTimeMillis() / 1000.0;
      Map<String, Object> replyPing = new LinkedHashMap<>();
      Object lc = ping != null ? ping.get("latencyCalculation") : null;
      if (lc instanceof Number n) replyPing.put("latencyCalculation", n.doubleValue());
      replyPing.put("clientLatencyCalculation", nowSec);
      replyPing.put("clientRtt", lastSentRtt);
      Object srvRtt = ping != null ? ping.get("clientRtt") : null;
      if (srvRtt instanceof Number n) lastSentRtt = Math.max(0.0, n.doubleValue());

      Map<String, Object> replyPs = new LinkedHashMap<>();
      double pos = snapshot.positionSeconds();
      replyPs.put("position", Double.isNaN(pos) || pos < 0 ? 0.0 : pos);
      replyPs.put("paused", snapshot.isPaused());

      Map<String, Object> replyState = new LinkedHashMap<>();
      replyState.put("ping", replyPing);
      replyState.put("playstate", replyPs);
      if (serverIgnore != null) {
        replyState.put("ignoringOnTheFly", Map.of("server", serverIgnore));
      }
      sendPacket(Map.of("State", replyState));
    }

    if (playstate != null) {
      String setBy = Json.str(playstate, "setBy");
      Object posObj = playstate.get("position");
      boolean remotePaused = Boolean.TRUE.equals(playstate.get("paused"));
      boolean doSeek = Boolean.TRUE.equals(playstate.get("doSeek"));
      double remotePos = posObj instanceof Number n ? n.doubleValue() : 0.0;
      boolean fromOther = setBy != null && !setBy.isBlank() && !setBy.equals(assignedUsername);
      if (fromOther || serverIgnore != null) {
        double localPos = snapshot.positionSeconds();
        boolean localPaused = snapshot.isPaused();
        boolean drift = !Double.isNaN(localPos) && Math.abs(localPos - remotePos) > 2.5;
        if (doSeek || drift || remotePaused != localPaused) {
          suppressLocalUntilMs = System.currentTimeMillis() + 900L;
          listener.onRemoteState(remotePos, remotePaused, doSeek || drift, setBy);
        }
      }
    }
  }

  private void handleSet(Map<String, Object> set) {
    Map<String, Object> userMap = Json.obj(set.get("user"));
    if (userMap == null) return;
    boolean changed = false;
    for (Map.Entry<String, Object> e : userMap.entrySet()) {
      String user = e.getKey();
      Map<String, Object> info = Json.obj(e.getValue());
      if (info == null) continue;
      Map<String, Object> ev = Json.obj(info.get("event"));
      if (ev != null) {
        if (Boolean.TRUE.equals(ev.get("joined"))) {
          if (members.add(user)) changed = true;
          if (!user.equals(assignedUsername)) listener.onNotice(user + " joined " + room);
        } else if (Boolean.TRUE.equals(ev.get("left"))) {
          if (members.remove(user)) changed = true;
          if (!user.equals(assignedUsername)) listener.onNotice(user + " left " + room);
        }
      }
    }
    if (changed) listener.onMembersChanged(members());
  }

  private void handleList(Map<String, Object> list) {
    Map<String, Object> roomUsers = Json.obj(list.get(room));
    if (roomUsers == null) return;
    synchronized (members) {
      members.clear();
      members.addAll(roomUsers.keySet());
      if (assignedUsername != null) members.add(assignedUsername);
    }
    listener.onMembersChanged(members());
  }

  /** Broadcasts a local play/pause or seek action to everyone in the room. */
  void notifyLocalAction(double positionSec, boolean paused, boolean doSeek) {
    if (!connected || closed) return;
    if (System.currentTimeMillis() < suppressLocalUntilMs) return;
    Map<String, Object> ps = new LinkedHashMap<>();
    ps.put("position", Double.isNaN(positionSec) || positionSec < 0 ? 0.0 : positionSec);
    ps.put("paused", paused);
    ps.put("doSeek", doSeek);
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("playstate", ps);
    state.put("ignoringOnTheFly", Map.of("client", clientIgnoreSeq.incrementAndGet()));
    sendPacket(Map.of("State", state));
  }

  void sendReady(boolean ready) {
    if (!connected || closed) return;
    sendPacket(Map.of("Set", Map.of("ready", Map.of("isReady", ready, "manuallyInitiated", false))));
  }

  void sendFileInfo() {
    if (!connected || closed) return;
    String name = safeFileName(snapshot.fileName());
    double dur = snapshot.durationSeconds();
    Map<String, Object> file = new LinkedHashMap<>();
    file.put("name", name.isBlank() ? "CosmiStream" : name);
    file.put("duration", Double.isNaN(dur) || dur <= 0 ? 0.0 : dur);
    file.put("size", 0);
    sendPacket(Map.of("Set", Map.of("file", file)));
  }

  /**
   * What may be shared as the "file name": never a full URL or local path (they can carry tokens, user names or
   * folder structure) - only the last path segment, without query or fragment.
   */
  static String safeFileName(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    String lower = s.toLowerCase(Locale.ROOT);
    boolean urlLike = lower.matches("^[a-z][a-z0-9+.-]*:.*");
    if (urlLike || s.startsWith("/") || s.startsWith("~") || s.contains("\\") || s.matches("^[A-Za-z]:[\\\\/].*")) {
      int cut = s.length();
      for (char c : new char[]{'?', '#'}) {
        int i = s.indexOf(c);
        if (i >= 0 && i < cut) cut = i;
      }
      s = s.substring(0, cut);
      while (s.endsWith("/") || s.endsWith("\\")) s = s.substring(0, s.length() - 1);
      int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
      s = slash >= 0 ? s.substring(slash + 1) : (urlLike ? "" : s);
      try {
        s = java.net.URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
      } catch (IllegalArgumentException ignored) {}
    }
    s = s.replaceAll("\\p{Cntrl}", " ").trim();
    return s.length() > 200 ? s.substring(0, 200) : s;
  }

  void sendChat(String text) {
    if (!connected || closed || text == null || text.isBlank()) return;
    sendPacket(Map.of("Chat", text.trim()));
  }

  private synchronized void sendPacket(Map<String, Object> packet) {
    BufferedWriter w = writer;
    if (w == null || closed) return;
    try {
      w.write(Json.write(packet));
      w.write("\r\n");
      w.flush();
    } catch (IOException ignored) {}
  }

  @Override
  public void close() {
    if (closed) return;
    closed = true;
    connected = false;
    closeQuietly();
  }

  private void closeQuietly() {
    try { if (socket != null) socket.close(); } catch (IOException ignored) {}
    socket = null;
    writer = null;
  }

  private static String md5Hex(String text) {
    try {
      MessageDigest md = MessageDigest.getInstance("MD5");
      byte[] d = md.digest(text.getBytes(StandardCharsets.UTF_8));
      StringBuilder sb = new StringBuilder(32);
      for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
      return sb.toString();
    } catch (Exception ex) {
      return text;
    }
  }
}
