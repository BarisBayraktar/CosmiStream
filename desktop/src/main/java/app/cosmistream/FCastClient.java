package app.cosmistream;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * FCast sender (FUTO's open casting protocol, https://fcast.org). Plain TCP; each packet is a 4-byte little-endian
 * length (opcode + body), a 1-byte opcode and an optional UTF-8 JSON body.
 */
final class FCastClient implements CastSession {
  // Opcodes per the FCast spec: 7 VolumeUpdate, 8 SetVolume, 9 PlaybackError, 10 SetSpeed, 11 Version, 12 Ping, 13 Pong.
  private static final int PLAY = 1, PAUSE = 2, RESUME = 3, STOP = 4, SEEK = 5, PLAYBACK_UPDATE = 6,
      PLAYBACK_ERROR = 9, VERSION = 11, PING = 12, PONG = 13;
  /** PlaybackUpdate state values. */
  private static final int STATE_IDLE = 0, STATE_PLAYING = 1;

  private final Socket socket;
  private final OutputStream out;
  private final CastSession.EndSignal ended = new CastSession.EndSignal();
  private volatile double lastTime = Double.NaN;
  private volatile long lastTimeAt;
  private volatile double speed = 1;
  private volatile int state = STATE_PLAYING;
  private volatile boolean everPlayed;
  private volatile long receiverVersion = -1;
  private volatile boolean closed;

  private FCastClient(Socket socket) throws IOException {
    this.socket = socket;
    this.out = socket.getOutputStream();
  }

  static FCastClient start(String host, int port, String url, String mime, double startSeconds,
                           Map<String, String> headers) throws IOException {
    Socket s = new Socket();
    s.connect(new InetSocketAddress(host, port), 6000);
    s.setTcpNoDelay(true);
    FCastClient c = new FCastClient(s);
    Thread reader = new Thread(c::readLoop, "cosmistream-fcast");
    reader.setDaemon(true);
    reader.start();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("container", mime);
    body.put("url", url);
    if (startSeconds > 0) body.put("time", startSeconds);
    if (headers != null && !headers.isEmpty()) body.put("headers", new LinkedHashMap<String, Object>(headers));
    c.lastTime = Math.max(0, startSeconds);
    c.lastTimeAt = System.currentTimeMillis();
    try {
      c.send(PLAY, Json.write(body));
    } catch (IOException e) {
      c.stop();
      throw e;
    }
    return c;
  }

  private synchronized void send(int opcode, String json) throws IOException {
    byte[] b = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
    int len = b.length + 1;
    out.write(new byte[]{(byte) len, (byte) (len >>> 8), (byte) (len >>> 16), (byte) (len >>> 24), (byte) opcode});
    out.write(b);
    out.flush();
  }

  private void readLoop() {
    try {
      InputStream raw = socket.getInputStream();
      DataInputStream in = new DataInputStream(raw);
      byte[] hdr = new byte[4];
      while (!closed) {
        in.readFully(hdr);
        int len = (hdr[0] & 255) | (hdr[1] & 255) << 8 | (hdr[2] & 255) << 16 | (hdr[3] & 255) << 24;
        if (len < 1 || len > 1 << 20) return;
        int op = in.readUnsignedByte();
        byte[] body = new byte[len - 1];
        in.readFully(body);
        handle(op, body);
      }
    } catch (IOException | RuntimeException ignored) {
      // Receiver closed the connection, or sent something unreadable.
    } finally {
      closed = true;
      try { socket.close(); } catch (IOException ignored) {}
      ended.fire("Connection to the FCast receiver was lost");
    }
  }

  private void handle(int op, byte[] body) throws IOException {
    switch (op) {
      case PING -> send(PONG, null);
      case VERSION -> {
        Map<String, Object> m = parse(body);
        Long v = m == null ? null : Json.num(m, "version");
        if (v != null) receiverVersion = v;
      }
      case PLAYBACK_UPDATE -> {
        Map<String, Object> m = parse(body);
        if (m == null) return;
        if (m.get("time") instanceof Number n) {
          lastTime = n.doubleValue();
          lastTimeAt = System.currentTimeMillis();
        }
        if (m.get("speed") instanceof Number n && n.doubleValue() > 0) speed = n.doubleValue();
        if (m.get("state") instanceof Number n) {
          int st = n.intValue();
          state = st;
          if (st != STATE_IDLE) everPlayed = true;
          else if (everPlayed) ended.fire(null); // the receiver finished (or was stopped on the TV)
        }
      }
      case PLAYBACK_ERROR -> {
        Map<String, Object> m = parse(body);
        String msg = m == null ? null : Json.str(m, "message");
        ended.fire(msg == null || msg.isBlank() ? "The FCast receiver couldn't play this stream" : msg);
      }
      default -> { } // volume updates etc.
    }
  }

  private static Map<String, Object> parse(byte[] body) {
    if (body.length == 0) return null;
    try {
      return Json.obj(Json.parse(new String(body, StandardCharsets.UTF_8)));
    } catch (Json.ParseException e) {
      return null;
    }
  }

  @Override public void pause() throws IOException {
    lastTime = position();
    lastTimeAt = System.currentTimeMillis();
    state = 2;
    send(PAUSE, null);
  }

  @Override public void resume() throws IOException {
    lastTimeAt = System.currentTimeMillis();
    state = STATE_PLAYING;
    send(RESUME, null);
  }

  @Override public void seek(double seconds) throws IOException {
    double t = Math.max(0, seconds);
    send(SEEK, Json.write(Map.of("time", t)));
    lastTime = t;
    lastTimeAt = System.currentTimeMillis();
  }

  @Override public double position() {
    double t = lastTime;
    if (Double.isNaN(t) || state != STATE_PLAYING) return t;
    return t + Math.max(0, System.currentTimeMillis() - lastTimeAt) / 1000.0 * speed;
  }

  @Override public boolean paused() { return state != STATE_PLAYING; }

  @Override public void setOnEnded(java.util.function.Consumer<String> onEnded) { ended.listen(onEnded); }

  @Override public void stop() {
    ended.suppress();
    if (closed) return;
    try { send(STOP, null); } catch (IOException ignored) {}
    closed = true;
    try { socket.close(); } catch (IOException ignored) {}
  }
}
