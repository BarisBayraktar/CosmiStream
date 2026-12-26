package app.cosmistream;

import java.io.Closeable;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A minimal D-Bus client for the session bus (no library: JDK 16+ Unix sockets, like the mpv IPC), enough to export
 * an object and call a few methods. Used for the desktop's global menu ({@link GlobalMenu}).
 *
 * <p>Values map to Java as: y Byte, b Boolean, n/q Short/Integer, i Integer, u Long, x/t Long, d Double, s/o/g String,
 * v {@link Variant}, a… {@link List}, a{…} {@link Map}, (…) {@code Object[]}. Writing also accepts any Number.
 */
final class DBus implements Closeable {
  static final int METHOD_CALL = 1, METHOD_RETURN = 2, ERROR = 3, SIGNAL = 4;

  /** A variant: its signature and value. */
  record Variant(String sig, Object value) {}

  /** A received message. */
  record Message(int type, int serial, int replySerial, String path, String iface, String member, String error,
                 String destination, String sender, String signature, List<Object> body) {
    Object arg(int i) { return i < body.size() ? body.get(i) : null; }
  }

  /** Answers method calls to one object path: return the reply body (signature, values), or throw {@link Failure}. */
  interface Handler {
    Reply call(Message m) throws Failure;
  }

  record Reply(String sig, Object... values) {}

  static final class Failure extends Exception {
    final String name;
    Failure(String name, String message) { super(message); this.name = name; }
  }

  private final SocketChannel ch;
  private final AtomicInteger serials = new AtomicInteger();
  private final Map<Integer, CompletableFuture<Message>> pending = new ConcurrentHashMap<>();
  private final Map<String, Handler> objects = new ConcurrentHashMap<>();
  private final List<java.util.function.Consumer<Message>> signalListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
  private volatile boolean closed;
  final String uniqueName;

  private DBus(SocketChannel ch) throws IOException {
    this.ch = ch;
    authenticate();
    Thread t = new Thread(this::readLoop, "dbus-reader");
    t.setDaemon(true);
    t.start();
    try {
      Message hello = call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "Hello", "")
          .get(5, TimeUnit.SECONDS);
      uniqueName = (String) hello.arg(0);
    } catch (Exception e) {
      close();
      throw new IOException("D-Bus Hello failed: " + e.getMessage(), e);
    }
  }

  /** Connects to the session bus ({@code DBUS_SESSION_BUS_ADDRESS}, else {@code $XDG_RUNTIME_DIR/bus}). */
  static DBus session() throws IOException {
    Path path = sessionBusPath();
    if (path == null) throw new IOException("no session bus socket");
    SocketChannel ch = SocketChannel.open(StandardProtocolFamily.UNIX);
    try {
      ch.connect(UnixDomainSocketAddress.of(path));
      return new DBus(ch);
    } catch (IOException e) {
      ch.close();
      throw e;
    }
  }

  private static Path sessionBusPath() {
    String addr = System.getenv("DBUS_SESSION_BUS_ADDRESS");
    if (addr != null) {
      for (String a : addr.split(";")) {
        if (!a.startsWith("unix:")) continue;
        for (String kv : a.substring(5).split(",")) {
          if (kv.startsWith("path=")) return Paths.get(unescape(kv.substring(5)));
          // abstract= sockets can't be opened from Java; fall through to the runtime-dir socket
        }
      }
    }
    String rt = System.getenv("XDG_RUNTIME_DIR");
    if (rt != null) {
      Path p = Paths.get(rt, "bus");
      if (Files.exists(p)) return p;
    }
    return null;
  }

  private static String unescape(String s) { // D-Bus addresses %-escape bytes
    if (!s.contains("%")) return s;
    ByteBuffer b = ByteBuffer.allocate(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '%' && i + 2 < s.length()) {
        b.put((byte) Integer.parseInt(s.substring(i + 1, i + 3), 16));
        i += 2;
      } else {
        b.put((byte) c);
      }
    }
    return new String(b.array(), 0, b.position(), StandardCharsets.UTF_8);
  }

  // ---- authentication ------------------------------------------------------------------------------------------

  private void authenticate() throws IOException {
    StringBuilder hex = new StringBuilder();
    for (byte c : Long.toString(uid()).getBytes(StandardCharsets.US_ASCII)) hex.append(String.format("%02x", c));
    writeRaw("\0AUTH EXTERNAL " + hex + "\r\n");
    String line = readLine();
    if (!line.startsWith("OK ")) throw new IOException("D-Bus authentication refused: " + line);
    writeRaw("BEGIN\r\n");
  }

  /** This process's uid, without native code: the owner of a file it creates. */
  private static long uid() throws IOException {
    Path tmp = Files.createTempFile("cosmistream-uid", null);
    try {
      return ((Number) Files.getAttribute(tmp, "unix:uid")).longValue();
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  private void writeRaw(String s) throws IOException {
    ByteBuffer b = ByteBuffer.wrap(s.getBytes(StandardCharsets.US_ASCII));
    while (b.hasRemaining()) ch.write(b);
  }

  private String readLine() throws IOException {
    StringBuilder sb = new StringBuilder();
    ByteBuffer one = ByteBuffer.allocate(1);
    while (true) {
      one.clear();
      if (ch.read(one) < 0) throw new IOException("D-Bus connection closed during authentication");
      char c = (char) one.get(0);
      if (c == '\n') return sb.toString().trim();
      sb.append(c);
    }
  }

  // ---- API -----------------------------------------------------------------------------------------------------

  void export(String path, Handler h) { objects.put(path, h); }

  void onSignal(java.util.function.Consumer<Message> l) { signalListeners.add(l); }

  CompletableFuture<Message> call(String dest, String path, String iface, String member, String sig, Object... args) {
    int serial = serials.incrementAndGet();
    CompletableFuture<Message> f = new CompletableFuture<>();
    pending.put(serial, f);
    try {
      send(METHOD_CALL, serial, 0, path, iface, member, null, dest, sig, args);
    } catch (IOException e) {
      pending.remove(serial);
      f.completeExceptionally(e);
    }
    return f;
  }

  void signal(String path, String iface, String member, String sig, Object... args) throws IOException {
    send(SIGNAL, serials.incrementAndGet(), 0, path, iface, member, null, null, sig, args);
  }

  @Override public void close() {
    closed = true;
    try { ch.close(); } catch (IOException ignored) {}
    for (CompletableFuture<Message> f : pending.values()) f.completeExceptionally(new IOException("closed"));
  }

  boolean isOpen() { return !closed && ch.isOpen(); }

  // ---- sending -------------------------------------------------------------------------------------------------

  private void send(int type, int serial, int replySerial, String path, String iface, String member, String error,
                    String dest, String sig, Object[] args) throws IOException {
    Writer body = new Writer();
    if (sig != null && !sig.isEmpty()) {
      List<String> types = splitSignature(sig);
      if (types.size() != args.length) throw new IllegalArgumentException("signature " + sig + " vs " + args.length + " args");
      for (int i = 0; i < args.length; i++) body.write(types.get(i), args[i]);
    }
    List<Object[]> fields = new ArrayList<>();
    if (path != null) fields.add(new Object[]{(byte) 1, new Variant("o", path)});
    if (iface != null) fields.add(new Object[]{(byte) 2, new Variant("s", iface)});
    if (member != null) fields.add(new Object[]{(byte) 3, new Variant("s", member)});
    if (error != null) fields.add(new Object[]{(byte) 4, new Variant("s", error)});
    if (replySerial != 0) fields.add(new Object[]{(byte) 5, new Variant("u", (long) replySerial)});
    if (dest != null) fields.add(new Object[]{(byte) 6, new Variant("s", dest)});
    if (sig != null && !sig.isEmpty()) fields.add(new Object[]{(byte) 8, new Variant("g", sig)});
    Writer head = new Writer();
    head.write("y", (byte) 'l');
    head.write("y", (byte) type);
    head.write("y", (byte) (type == METHOD_CALL || type == SIGNAL ? 0 : 1)); // replies need no reply
    head.write("y", (byte) 1);
    head.write("u", (long) body.size());
    head.write("u", (long) serial);
    head.write("a(yv)", fields);
    head.pad(8);
    ByteBuffer out = ByteBuffer.allocate(head.size() + body.size());
    out.put(head.bytes()).put(body.bytes()).flip();
    synchronized (ch) {
      while (out.hasRemaining()) ch.write(out);
    }
  }

  // ---- receiving -----------------------------------------------------------------------------------------------

  private void readLoop() {
    try {
      while (!closed) {
        ByteBuffer fixed = readFully(16);
        ByteOrder order = fixed.get(0) == 'B' ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        fixed.order(order);
        int type = fixed.get(1);
        long bodyLen = Integer.toUnsignedLong(fixed.getInt(4));
        int serial = fixed.getInt(8);
        long fieldsLen = Integer.toUnsignedLong(fixed.getInt(12));
        long headRest = fieldsLen + ((8 - ((16 + fieldsLen) % 8)) % 8);
        if (headRest + bodyLen > 128L * 1024 * 1024) throw new IOException("D-Bus message too large");
        ByteBuffer rest = readFully((int) (headRest + bodyLen));
        ByteBuffer all = ByteBuffer.allocate(16 + rest.capacity()).order(order);
        all.put(fixed.array()).put(rest.array()).flip();
        Reader r = new Reader(all);
        r.pos = 12;
        @SuppressWarnings("unchecked")
        List<Object> fields = (List<Object>) r.read("a(yv)");
        String path = null, iface = null, member = null, error = null, dest = null, sender = null, sig = "";
        int replySerial = 0;
        for (Object o : fields) {
          Object[] f = (Object[]) o;
          Object v = ((Variant) f[1]).value();
          switch ((Byte) f[0]) {
            case 1 -> path = (String) v;
            case 2 -> iface = (String) v;
            case 3 -> member = (String) v;
            case 4 -> error = (String) v;
            case 5 -> replySerial = (int) (long) (Long) v;
            case 6 -> dest = (String) v;
            case 7 -> sender = (String) v;
            case 8 -> sig = (String) v;
            default -> { }
          }
        }
        r.align(8);
        List<Object> body = new ArrayList<>();
        for (String t : splitSignature(sig)) body.add(r.read(t));
        dispatch(new Message(type, serial, replySerial, path, iface, member, error, dest, sender, sig, body));
      }
    } catch (Exception e) {
      if (!closed) System.err.println("D-Bus connection lost: " + e.getMessage());
      close();
    }
  }

  private ByteBuffer readFully(int n) throws IOException {
    ByteBuffer b = ByteBuffer.allocate(n);
    while (b.hasRemaining()) {
      if (ch.read(b) < 0) throw new IOException("D-Bus connection closed");
    }
    b.flip();
    return b;
  }

  private void dispatch(Message m) {
    switch (m.type()) {
      case METHOD_RETURN, ERROR -> {
        CompletableFuture<Message> f = pending.remove(m.replySerial());
        if (f == null) return;
        if (m.type() == ERROR) f.completeExceptionally(new IOException(m.error() + ": " + m.arg(0)));
        else f.complete(m);
      }
      case SIGNAL -> {
        for (var l : signalListeners) {
          try { l.accept(m); } catch (RuntimeException e) { System.err.println("D-Bus signal: " + e); }
        }
      }
      case METHOD_CALL -> answer(m);
      default -> { }
    }
  }

  private void answer(Message m) {
    try {
      Handler h = m.path() == null ? null : objects.get(m.path());
      if (h == null) {
        throw new Failure("org.freedesktop.DBus.Error.UnknownObject", "no object at " + m.path());
      }
      Reply r = h.call(m);
      send(METHOD_RETURN, serials.incrementAndGet(), m.serial(), null, null, null, null, m.sender(),
          r == null ? "" : r.sig(), r == null ? new Object[0] : r.values());
    } catch (Failure f) {
      try {
        send(ERROR, serials.incrementAndGet(), m.serial(), null, null, null, f.name, m.sender(), "s",
            new Object[]{String.valueOf(f.getMessage())});
      } catch (IOException ignored) {}
    } catch (IOException | RuntimeException e) {
      try {
        send(ERROR, serials.incrementAndGet(), m.serial(), null, null, null, "org.freedesktop.DBus.Error.Failed",
            m.sender(), "s", new Object[]{String.valueOf(e)});
      } catch (IOException ignored) {}
    }
  }

  // ---- signatures ----------------------------------------------------------------------------------------------

  /** Splits a signature into its single complete types ("ia{sv}av" → i, a{sv}, av). */
  static List<String> splitSignature(String sig) {
    List<String> out = new ArrayList<>();
    int i = 0;
    while (i < sig.length()) {
      int e = typeEnd(sig, i);
      out.add(sig.substring(i, e));
      i = e;
    }
    return out;
  }

  private static int typeEnd(String sig, int i) {
    char c = sig.charAt(i);
    if (c == 'a') return typeEnd(sig, i + 1);
    if (c == '(' || c == '{') {
      char close = c == '(' ? ')' : '}';
      int j = i + 1;
      while (sig.charAt(j) != close) j = typeEnd(sig, j);
      return j + 1;
    }
    return i + 1;
  }

  private static int alignment(char c) {
    return switch (c) {
      case 'y', 'g', 'v' -> 1;
      case 'n', 'q' -> 2;
      case 'x', 't', 'd', '(', '{' -> 8;
      default -> 4; // b i u s o a h
    };
  }

  // ---- marshalling ---------------------------------------------------------------------------------------------

  private static final class Writer {
    private ByteBuffer b = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);

    int size() { return b.position(); }

    byte[] bytes() {
      byte[] a = new byte[b.position()];
      System.arraycopy(b.array(), 0, a, 0, a.length);
      return a;
    }

    private void ensure(int n) {
      if (b.remaining() >= n) return;
      ByteBuffer nb = ByteBuffer.allocate(Math.max(b.capacity() * 2, b.position() + n)).order(ByteOrder.LITTLE_ENDIAN);
      b.flip();
      nb.put(b);
      b = nb;
    }

    void pad(int a) {
      while (b.position() % a != 0) { ensure(1); b.put((byte) 0); }
    }

    void write(String t, Object v) {
      char c = t.charAt(0);
      pad(alignment(c));
      switch (c) {
        case 'y' -> { ensure(1); b.put(((Number) v).byteValue()); }
        case 'b' -> { ensure(4); b.putInt(Boolean.TRUE.equals(v) ? 1 : 0); }
        case 'n', 'q' -> { ensure(2); b.putShort(((Number) v).shortValue()); }
        case 'i', 'u' -> { ensure(4); b.putInt((int) ((Number) v).longValue()); }
        case 'x', 't' -> { ensure(8); b.putLong(((Number) v).longValue()); }
        case 'd' -> { ensure(8); b.putDouble(((Number) v).doubleValue()); }
        case 's', 'o' -> {
          byte[] s = ((String) v).getBytes(StandardCharsets.UTF_8);
          ensure(5 + s.length);
          b.putInt(s.length).put(s).put((byte) 0);
        }
        case 'g' -> {
          byte[] s = ((String) v).getBytes(StandardCharsets.US_ASCII);
          ensure(2 + s.length);
          b.put((byte) s.length).put(s).put((byte) 0);
        }
        case 'v' -> {
          Variant var = (Variant) v;
          write("g", var.sig());
          write(var.sig(), var.value());
        }
        case '(' -> {
          Object[] f = (Object[]) v;
          List<String> types = splitSignature(t.substring(1, t.length() - 1));
          for (int i = 0; i < types.size(); i++) write(types.get(i), f[i]);
        }
        case 'a' -> {
          String elem = t.substring(1);
          ensure(4);
          int lenAt = b.position();
          b.putInt(0);
          pad(alignment(elem.charAt(0))); // padding before the first element isn't counted in the length
          int start = b.position();
          if (elem.charAt(0) == '{') {
            List<String> kv = splitSignature(elem.substring(1, elem.length() - 1));
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
              pad(8);
              write(kv.get(0), e.getKey());
              write(kv.get(1), e.getValue());
            }
          } else {
            for (Object o : (List<?>) v) write(elem, o);
          }
          b.putInt(lenAt, b.position() - start);
        }
        default -> throw new IllegalArgumentException("unsupported D-Bus type " + t);
      }
    }
  }

  private static final class Reader {
    final ByteBuffer b;
    int pos;

    Reader(ByteBuffer b) { this.b = b; }

    void align(int a) { pos = (pos + a - 1) / a * a; }

    Object read(String t) {
      char c = t.charAt(0);
      align(alignment(c));
      switch (c) {
        case 'y': return b.get(pos++);
        case 'b': { int v = b.getInt(pos); pos += 4; return v != 0; }
        case 'n': { short v = b.getShort(pos); pos += 2; return v; }
        case 'q': { int v = Short.toUnsignedInt(b.getShort(pos)); pos += 2; return v; }
        case 'i': { int v = b.getInt(pos); pos += 4; return v; }
        case 'u': { long v = Integer.toUnsignedLong(b.getInt(pos)); pos += 4; return v; }
        case 'x': case 't': { long v = b.getLong(pos); pos += 8; return v; }
        case 'd': { double v = b.getDouble(pos); pos += 8; return v; }
        case 's': case 'o': {
          int n = b.getInt(pos);
          String s = new String(b.array(), pos + 4, n, StandardCharsets.UTF_8);
          pos += 4 + n + 1;
          return s;
        }
        case 'g': {
          int n = Byte.toUnsignedInt(b.get(pos));
          String s = new String(b.array(), pos + 1, n, StandardCharsets.US_ASCII);
          pos += 1 + n + 1;
          return s;
        }
        case 'v': {
          String sig = (String) read("g");
          return new Variant(sig, read(sig));
        }
        case '(': {
          List<String> types = splitSignature(t.substring(1, t.length() - 1));
          Object[] f = new Object[types.size()];
          for (int i = 0; i < f.length; i++) f[i] = read(types.get(i));
          return f;
        }
        case 'a': {
          String elem = t.substring(1);
          int n = b.getInt(pos);
          pos += 4;
          align(alignment(elem.charAt(0)));
          int end = pos + n;
          if (elem.charAt(0) == '{') {
            List<String> kv = splitSignature(elem.substring(1, elem.length() - 1));
            Map<Object, Object> m = new LinkedHashMap<>();
            while (pos < end) {
              align(8);
              Object k = read(kv.get(0));
              m.put(k, read(kv.get(1)));
            }
            return m;
          }
          List<Object> l = new ArrayList<>();
          while (pos < end) l.add(read(elem));
          return l;
        }
        default: throw new IllegalArgumentException("unsupported D-Bus type " + t);
      }
    }
  }
}
