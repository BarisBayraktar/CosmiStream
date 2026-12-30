package app.cosmistream.android.cs;

import app.cosmistream.net.NetworkAddressPolicy;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Enumeration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.net.SocketFactory;

/**
 * The app's side of plugin networking. The isolated plugin process has no network of its own: the app connects
 * for it and copies bytes. Only public addresses are reached; the check is made on the very address the socket
 * connects to, so a name cannot resolve to one thing for the check and another for the connection.
 */
final class CsRelay implements Closeable {
  static final int MAX_CONNECTIONS = 96;
  private static final int MAX_CONNECT_MS = 20_000;
  /** Each connect blocks one of the app's few Binder threads. The plugin process queues at the same number. */
  static final int MAX_CONNECTING = 10;
  private static final Semaphore CONNECTING = new Semaphore(MAX_CONNECTING);

  interface Resolver {
    InetAddress[] resolve(String host) throws UnknownHostException;
  }

  private final Resolver resolver;
  private final Predicate<InetAddress> allowed;
  private final Supplier<SocketFactory> sockets;
  private final Set<Closeable> open = ConcurrentHashMap.newKeySet();
  private int connections;
  private volatile boolean closed;

  CsRelay(Supplier<SocketFactory> sockets) {
    this(InetAddress::getAllByName, CsRelay::isPublic, sockets);
  }

  CsRelay(Resolver resolver, Predicate<InetAddress> allowed, Supplier<SocketFactory> sockets) {
    this.resolver = resolver;
    this.allowed = allowed;
    this.sockets = sockets;
  }

  /** Globally routable, and not one of this device's own addresses (a global IPv6 one is both). */
  static boolean isPublic(InetAddress a) {
    if (NetworkAddressPolicy.INSTANCE.isNonPublic(a)) return false;
    try {
      return NetworkInterface.getByInetAddress(a) == null && !(a instanceof Inet6Address && onOwnNetwork(a));
    } catch (SocketException e) {
      return false;
    }
  }

  /** With global IPv6, the router and other LAN devices share a prefix with this device. */
  private static boolean onOwnNetwork(InetAddress a) throws SocketException {
    Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
    while (all != null && all.hasMoreElements()) {
      try {
        for (InterfaceAddress own : all.nextElement().getInterfaceAddresses()) {
          if (own.getAddress() instanceof Inet6Address
              && samePrefix(a.getAddress(), own.getAddress().getAddress(), own.getNetworkPrefixLength())) {
            return true;
          }
        }
      } catch (NullPointerException ignored) {
        // Some Android versions throw this for an interface that is going away.
      }
    }
    return false;
  }

  /** Prefixes shorter than /48 are not a local network: ignored, or they would block much of the internet. */
  static boolean samePrefix(byte[] a, byte[] b, int bits) {
    if (a.length != b.length || bits < 48 || bits > a.length * 8) return false;
    for (int i = 0; i < bits; i++) {
      if (((a[i / 8] ^ b[i / 8]) & (0x80 >> (i % 8))) != 0) return false;
    }
    return true;
  }

  /** A connected socket to {@code host}, or an exception; never to an address {@code allowed} refuses. */
  Socket connect(String host, int port, int timeoutMs) throws IOException {
    if (host == null || host.isEmpty() || host.length() > 260 || CsProtocol.hasControl(host)) {
      throw new IOException("Bad host name");
    }
    if (port < 1 || port > 65535) throw new IOException("Bad port");
    if (!CONNECTING.tryAcquire()) throw new IOException("Too many plugin connections");
    try {
      return open(host, port, timeoutMs);
    } finally {
      CONNECTING.release();
    }
  }

  private Socket open(String host, int port, int timeoutMs) throws IOException {
    int timeout = timeoutMs <= 0 || timeoutMs > MAX_CONNECT_MS ? MAX_CONNECT_MS : timeoutMs;
    String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    IOException last = new IOException("Blocked connection to a local or reserved address: " + host);
    int tries = 0;
    for (InetAddress a : resolver.resolve(bare)) {
      if (!allowed.test(a)) continue;
      if (closed || tries++ >= 4) break;
      Socket s = sockets.get().createSocket();
      try {
        s.connect(new InetSocketAddress(a, port), timeout);
        return s;
      } catch (IOException e) {
        last = e;
        closeQuietly(s);
      }
    }
    throw last;
  }

  /**
   * Copies between {@code remote} and the plugin's end until either side closes. {@code pluginSide} must make
   * blocked reads of {@code fromPlugin} return.
   */
  void pump(Socket remote, InputStream fromPlugin, OutputStream toPlugin, Closeable pluginSide) throws IOException {
    Closeable both = () -> {
      closeQuietly(pluginSide);
      closeQuietly(remote);
    };
    synchronized (this) {
      if (closed || connections >= MAX_CONNECTIONS) {
        closeQuietly(both);
        throw new IOException("Too many plugin connections");
      }
      connections++;
      open.add(both);
    }
    Runnable end = () -> {
      synchronized (this) {
        if (!open.remove(both)) return;
        connections--;
      }
      closeQuietly(both);
    };
    start(() -> copy(fromPlugin, remote::getOutputStream), end);
    start(() -> copy(remote.getInputStream(), () -> toPlugin), end);
  }

  private interface Copy {
    void run() throws IOException;
  }

  private interface Out {
    OutputStream get() throws IOException;
  }

  private static void copy(InputStream in, Out to) throws IOException {
    OutputStream out = to.get();
    byte[] chunk = new byte[16 * 1024];
    int n;
    while ((n = in.read(chunk)) >= 0) {
      out.write(chunk, 0, n);
      out.flush();
    }
  }

  private static void start(Copy copy, Runnable end) {
    Thread t = new Thread(() -> {
      try {
        copy.run();
      } catch (IOException ignored) {
        // Either side went away.
      } finally {
        end.run();
      }
    }, "cs-relay");
    t.setDaemon(true);
    t.start();
  }

  @Override
  public void close() {
    Object[] all;
    synchronized (this) {
      closed = true;
      all = open.toArray();
      open.clear();
      connections = 0;
    }
    for (Object c : all) closeQuietly((Closeable) c);
  }

  static void closeQuietly(Closeable c) {
    try {
      c.close();
    } catch (IOException ignored) {}
  }
}
