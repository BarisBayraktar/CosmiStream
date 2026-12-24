package app.cosmistream;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal Google Cast (CASTV2) sender for the Default Media Receiver, without the proprietary Cast SDK.
 *
 * <p>Wire format: TLS to port 8009; each message is a 4-byte big-endian length and a protobuf {@code CastMessage}
 * (1 protocol_version, 2 source_id, 3 destination_id, 4 namespace, 5 payload_type, 6 payload_utf8), hand-encoded
 * here. Receivers use self-signed certificates, so this one socket trusts any certificate; it only ever carries the
 * public stream URL we hand the receiver.
 */
final class ChromecastClient implements CastSession {
  private static final String NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection";
  private static final String NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat";
  private static final String NS_RECEIVER = "urn:x-cast:com.google.cast.receiver";
  private static final String NS_MEDIA = "urn:x-cast:com.google.cast.media";
  private static final String DEFAULT_MEDIA_RECEIVER = "CC1AD845";
  private static final String SENDER = "sender-cosmistream";

  private final SSLSocket socket;
  private final OutputStream out;
  private final AtomicInteger requestId = new AtomicInteger(1);
  private final Object lock = new Object();
  private volatile String transportId;
  private volatile String appSessionId;
  private volatile long mediaSessionId = -1;
  private volatile double lastTime = Double.NaN;
  private volatile long lastTimeAt;
  private volatile double rate = 1;
  private volatile String playerState = "IDLE";
  /** The receiver accepted the LOAD (PLAYING / BUFFERING / PAUSED with a media session). */
  private volatile boolean loaded;
  /** start() returned: later IDLE / errors / disconnects end the session via {@link #ended}. */
  private volatile boolean started;
  private volatile boolean closed;
  private volatile String lastError;
  private final CastSession.EndSignal ended = new CastSession.EndSignal();

  private ChromecastClient(SSLSocket socket) throws IOException {
    this.socket = socket;
    this.out = socket.getOutputStream();
  }

  static ChromecastClient start(String host, int port, String url, String mime, String title, double startSeconds)
      throws IOException {
    SSLSocket s = open(host, port);
    ChromecastClient c = new ChromecastClient(s);
    Thread reader = new Thread(c::readLoop, "cosmistream-chromecast");
    reader.setDaemon(true);
    reader.start();
    Thread beat = new Thread(c::heartbeatLoop, "cosmistream-chromecast-ping");
    beat.setDaemon(true);
    beat.start();
    try {
      c.send("receiver-0", NS_CONNECTION, "{\"type\":\"CONNECT\"}");
      c.send("receiver-0", NS_RECEIVER, Json.write(Map.of("type", "LAUNCH", "appId", DEFAULT_MEDIA_RECEIVER,
          "requestId", c.requestId.getAndIncrement())));
      c.await(() -> c.transportId != null, 20_000, "The Chromecast did not start its media player");
      c.send(c.transportId, NS_CONNECTION, "{\"type\":\"CONNECT\"}");

      Map<String, Object> metadata = new LinkedHashMap<>();
      metadata.put("metadataType", 0);
      metadata.put("title", title == null ? "CosmiStream" : title);
      Map<String, Object> media = new LinkedHashMap<>();
      media.put("contentId", url);
      media.put("contentType", mime);
      media.put("streamType", "BUFFERED");
      media.put("metadata", metadata);
      Map<String, Object> load = new LinkedHashMap<>();
      load.put("type", "LOAD");
      load.put("requestId", c.requestId.getAndIncrement());
      load.put("media", media);
      load.put("autoplay", Boolean.TRUE);
      load.put("currentTime", Math.max(0, startSeconds));
      c.send(c.transportId, NS_MEDIA, Json.write(load));
      c.await(() -> c.loaded || c.lastError != null, 30_000, "The Chromecast did not accept the stream");
      if (!c.loaded) throw new IOException(c.lastError != null ? c.lastError : "The Chromecast did not accept the stream");
      c.started = true;
      return c;
    } catch (IOException e) {
      c.stop();
      throw e;
    }
  }

  private static SSLSocket open(String host, int port) throws IOException {
    try {
      SSLContext ctx = SSLContext.getInstance("TLS");
      ctx.init(null, new TrustManager[]{new X509TrustManager() {
        @Override public void checkClientTrusted(X509Certificate[] c, String a) {}
        @Override public void checkServerTrusted(X509Certificate[] c, String a) {}
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
      }}, null);
      Socket plain = new Socket();
      plain.connect(new InetSocketAddress(host, port), 6000);
      SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(plain, host, port, true);
      s.startHandshake();
      return s;
    } catch (GeneralSecurityException e) {
      throw new IOException("TLS unavailable: " + e.getMessage(), e);
    }
  }

  private interface Cond { boolean ok(); }

  private void await(Cond cond, long timeoutMs, String failMessage) throws IOException {
    long deadline = System.currentTimeMillis() + timeoutMs;
    synchronized (lock) {
      while (!cond.ok()) {
        long left = deadline - System.currentTimeMillis();
        if (left <= 0 || closed) throw new IOException(lastError != null ? lastError : failMessage);
        try {
          lock.wait(left);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IOException("Interrupted");
        }
      }
    }
  }

  // ------------------------------------------------------------------ wire

  private void send(String dest, String namespace, String payload) throws IOException {
    ByteArrayOutputStream msg = new ByteArrayOutputStream();
    varintField(msg, 1, 0);           // CASTV2_1_0
    stringField(msg, 2, SENDER);
    stringField(msg, 3, dest);
    stringField(msg, 4, namespace);
    varintField(msg, 5, 0);           // STRING payload
    stringField(msg, 6, payload);
    byte[] b = msg.toByteArray();
    synchronized (out) {
      out.write(new byte[]{(byte) (b.length >>> 24), (byte) (b.length >>> 16), (byte) (b.length >>> 8), (byte) b.length});
      out.write(b);
      out.flush();
    }
  }

  private static void varintField(ByteArrayOutputStream o, int field, long v) {
    varint(o, (long) field << 3);
    varint(o, v);
  }

  private static void stringField(ByteArrayOutputStream o, int field, String s) {
    byte[] b = s.getBytes(StandardCharsets.UTF_8);
    varint(o, ((long) field << 3) | 2);
    varint(o, b.length);
    o.writeBytes(b);
  }

  private static void varint(ByteArrayOutputStream o, long v) {
    while ((v & ~0x7FL) != 0) {
      o.write((int) ((v & 0x7F) | 0x80));
      v >>>= 7;
    }
    o.write((int) v);
  }

  private void readLoop() {
    try {
      DataInputStream in = new DataInputStream(socket.getInputStream());
      while (!closed) {
        int len = in.readInt();
        if (len < 0 || len > 1 << 20) break;
        byte[] b = new byte[len];
        in.readFully(b);
        handle(b);
      }
    } catch (IOException ignored) {
      // Connection closed.
    } catch (RuntimeException ignored) {
      // Malformed frame: treat as a lost connection.
    } finally {
      closed = true;
      synchronized (lock) { lock.notifyAll(); }
      try { socket.close(); } catch (IOException ignored) {}
      if (started) ended.fire(lastError != null ? lastError : "Connection to the Chromecast was lost");
    }
  }

  private void handle(byte[] b) throws IOException {
    String namespace = null, payload = null;
    int p = 0;
    while (p < b.length) {
      long[] r = readVarint(b, p);
      int field = (int) (r[0] >>> 3), wire = (int) (r[0] & 7);
      p = (int) r[1];
      if (wire == 0) {
        p = (int) readVarint(b, p)[1];
      } else if (wire == 2) {
        long[] l = readVarint(b, p);
        int start = (int) l[1], n = (int) l[0];
        if (start + n > b.length) return;
        String s = new String(b, start, n, StandardCharsets.UTF_8);
        if (field == 4) namespace = s;
        else if (field == 6) payload = s;
        p = start + n;
      } else {
        return; // not a field type CastMessage uses
      }
    }
    if (namespace == null || payload == null) return;
    Map<String, Object> m;
    try {
      m = Json.obj(Json.parse(payload));
    } catch (Json.ParseException e) {
      return;
    }
    if (m == null) return;
    String type = Json.str(m, "type");
    if (NS_HEARTBEAT.equals(namespace) && "PING".equals(type)) {
      send("receiver-0", NS_HEARTBEAT, "{\"type\":\"PONG\"}");
      return;
    }
    String endReason = null;
    boolean end = false;
    synchronized (lock) {
      if ("RECEIVER_STATUS".equals(type)) {
        Map<String, Object> status = Json.obj(m.get("status"));
        List<Object> apps = status == null ? null : Json.arr(status.get("applications"));
        boolean ours = false;
        if (apps != null) {
          for (Object o : apps) {
            Map<String, Object> app = Json.obj(o);
            if (app != null && DEFAULT_MEDIA_RECEIVER.equals(Json.str(app, "appId"))) {
              String sid = Json.str(app, "sessionId");
              if (!started) {
                transportId = Json.str(app, "transportId");
                appSessionId = sid;
                ours = true;
              } else if (sid != null && sid.equals(appSessionId)) {
                ours = true;
              }
            }
          }
        }
        // The media app was closed on the TV or another sender took over.
        if (started && status != null && !ours) end = true;
      } else if ("MEDIA_STATUS".equals(type)) {
        List<Object> st = Json.arr(m.get("status"));
        if (st != null && !st.isEmpty()) {
          Map<String, Object> s0 = Json.obj(st.get(0));
          if (s0 != null) {
            Long id = Json.num(s0, "mediaSessionId");
            if (id != null) mediaSessionId = id;
            Object t = s0.get("currentTime");
            if (t instanceof Number n) {
              lastTime = n.doubleValue();
              lastTimeAt = System.currentTimeMillis();
            }
            Object r = s0.get("playbackRate");
            if (r instanceof Number n && n.doubleValue() > 0) rate = n.doubleValue();
            String ps = Json.str(s0, "playerState");
            if (ps != null) playerState = ps;
            if (mediaSessionId >= 0 && ("PLAYING".equals(ps) || "BUFFERING".equals(ps) || "PAUSED".equals(ps))) loaded = true;
            if ("IDLE".equals(ps)) {
              String why = Json.str(s0, "idleReason");
              if ("ERROR".equals(why)) {
                lastError = "The Chromecast could not play this stream (unsupported format or unreachable URL)";
                end = true;
                endReason = lastError;
              } else if ("FINISHED".equals(why) || "CANCELLED".equals(why) || "INTERRUPTED".equals(why)) {
                end = true;
              }
            }
          }
        }
      } else if ("LOAD_FAILED".equals(type) || "LOAD_CANCELLED".equals(type) || "LAUNCH_ERROR".equals(type)
          || "INVALID_REQUEST".equals(type)) {
        lastError = "The Chromecast refused the stream (" + type + ")";
        if (loaded) lastError = null; // a later failed command (e.g. a seek) doesn't end a playing cast
      }
      lock.notifyAll();
    }
    if (end && started) ended.fire(endReason);
  }

  private static long[] readVarint(byte[] b, int p) {
    long v = 0;
    int shift = 0;
    while (p < b.length) {
      int x = b[p++] & 255;
      v |= (long) (x & 0x7F) << shift;
      if ((x & 0x80) == 0) break;
      shift += 7;
    }
    return new long[]{v, p};
  }

  private void heartbeatLoop() {
    while (!closed) {
      try {
        Thread.sleep(5000);
        send("receiver-0", NS_HEARTBEAT, "{\"type\":\"PING\"}");
        if (transportId != null && mediaSessionId >= 0) {
          media("GET_STATUS", null);
        }
      } catch (InterruptedException e) {
        return;
      } catch (IOException e) {
        return;
      }
    }
  }

  private void media(String type, Map<String, Object> extra) throws IOException {
    if (transportId == null || mediaSessionId < 0) throw new IOException("Not casting");
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("type", type);
    m.put("requestId", requestId.getAndIncrement());
    m.put("mediaSessionId", mediaSessionId);
    if (extra != null) m.putAll(extra);
    send(transportId, NS_MEDIA, Json.write(m));
  }

  @Override public void pause() throws IOException {
    lastTime = position();
    lastTimeAt = System.currentTimeMillis();
    playerState = "PAUSED";
    media("PAUSE", null);
  }

  @Override public void resume() throws IOException {
    lastTimeAt = System.currentTimeMillis();
    playerState = "PLAYING";
    media("PLAY", null);
  }

  @Override public void seek(double seconds) throws IOException {
    double t = Math.max(0, seconds);
    media("SEEK", Map.of("currentTime", t));
    lastTime = t;
    lastTimeAt = System.currentTimeMillis();
  }

  @Override public double position() {
    double t = lastTime;
    if (Double.isNaN(t) || !"PLAYING".equals(playerState)) return t;
    return t + Math.max(0, System.currentTimeMillis() - lastTimeAt) / 1000.0 * rate;
  }

  @Override public boolean paused() { return !"PLAYING".equals(playerState) && !"BUFFERING".equals(playerState); }

  @Override public void setOnEnded(java.util.function.Consumer<String> onEnded) { ended.listen(onEnded); }

  @Override public void stop() {
    ended.suppress();
    if (closed) {
      try { socket.close(); } catch (IOException ignored) {}
      return;
    }
    try {
      if (appSessionId != null) {
        send("receiver-0", NS_RECEIVER, Json.write(Map.of("type", "STOP", "sessionId", appSessionId,
            "requestId", requestId.getAndIncrement())));
      }
      send("receiver-0", NS_CONNECTION, "{\"type\":\"CLOSE\"}");
    } catch (IOException ignored) {
      // Already gone.
    }
    closed = true;
    try { socket.close(); } catch (IOException ignored) {}
  }
}
