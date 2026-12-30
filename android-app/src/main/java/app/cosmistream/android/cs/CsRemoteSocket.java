package app.cosmistream.android.cs;

import java.io.Closeable;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketImpl;
import java.net.UnknownHostException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import javax.net.SocketFactory;

/**
 * Plugin-process side of {@link CsRelay}: a {@link Socket} whose connection the app makes. OkHttp (and TLS on
 * top of it, which then runs inside the plugin process) uses it like any other socket. It has no file descriptor
 * of its own, so TLS goes through its streams.
 */
final class CsRemoteSocket extends Socket {
  /** The plugin's end of one relayed connection. */
  interface Channel extends Closeable {
    /** Like {@link InputStream#read}; throws SocketTimeoutException after {@code timeoutMs} (0 waits forever). */
    int read(byte[] b, int off, int len, int timeoutMs) throws IOException;

    void write(byte[] b, int off, int len) throws IOException;

    void shutdownInput() throws IOException;

    void shutdownOutput() throws IOException;
  }

  interface Connector {
    Channel connect(String host, int port, int timeoutMs) throws IOException;
  }

  private final Connector connector;
  private volatile Channel channel;
  private volatile boolean closed, inputDone, outputDone;
  private volatile int soTimeout;
  private InetSocketAddress remote;

  private CsRemoteSocket(Connector connector) throws SocketException {
    super((SocketImpl) null);
    this.connector = connector;
  }

  /** Android's TLS layer asks for this to bypass the streams; there is none. */
  public FileDescriptor getFileDescriptor$() {
    throw new UnsupportedOperationException();
  }

  /**
   * A stand-in address for {@code host}: the app resolves the name, not the plugin process. Each name gets its
   * own (reserved, class E) address so that OkHttp does not mistake different hosts for the same server.
   */
  static InetAddress placeholder(String host) throws UnknownHostException {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(host.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return InetAddress.getByAddress(host, new byte[]{(byte) (240 | (d[0] & 0x0f)), d[1], d[2], d[3]});
    } catch (NoSuchAlgorithmException e) {
      throw new UnknownHostException(host);
    }
  }

  @Override
  public void connect(SocketAddress endpoint) throws IOException {
    connect(endpoint, 0);
  }

  @Override
  public synchronized void connect(SocketAddress endpoint, int timeout) throws IOException {
    if (closed) throw new SocketException("Socket closed");
    if (channel != null) throw new SocketException("Already connected");
    if (!(endpoint instanceof InetSocketAddress)) throw new SocketException("Unsupported address");
    InetSocketAddress a = (InetSocketAddress) endpoint;
    Channel c = connector.connect(a.getHostString(), a.getPort(), timeout);
    if (closed) {
      c.close();
      throw new SocketException("Socket closed");
    }
    remote = a;
    channel = c;
  }

  private Channel open() throws SocketException {
    Channel c = channel;
    if (closed) throw new SocketException("Socket closed");
    if (c == null) throw new SocketException("Socket is not connected");
    return c;
  }

  @Override
  public InputStream getInputStream() throws IOException {
    open();
    return new InputStream() {
      @Override
      public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
      }

      @Override
      public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) return 0;
        return inputDone ? -1 : open().read(b, off, len, soTimeout);
      }

      @Override
      public void close() throws IOException {
        CsRemoteSocket.this.close();
      }
    };
  }

  @Override
  public OutputStream getOutputStream() throws IOException {
    open();
    return new OutputStream() {
      @Override
      public void write(int b) throws IOException {
        write(new byte[]{(byte) b}, 0, 1);
      }

      @Override
      public void write(byte[] b, int off, int len) throws IOException {
        open().write(b, off, len);
      }

      @Override
      public void close() throws IOException {
        CsRemoteSocket.this.close();
      }
    };
  }

  @Override
  public synchronized void close() throws IOException {
    closed = true;
    Channel c = channel;
    if (c != null) c.close();
  }

  @Override
  public void shutdownInput() throws IOException {
    open().shutdownInput();
    inputDone = true;
  }

  @Override
  public void shutdownOutput() throws IOException {
    open().shutdownOutput();
    outputDone = true;
  }

  @Override public boolean isConnected() { return channel != null; }
  @Override public boolean isClosed() { return closed; }
  @Override public boolean isBound() { return channel != null; }
  @Override public boolean isInputShutdown() { return inputDone; }
  @Override public boolean isOutputShutdown() { return outputDone; }
  @Override public void bind(SocketAddress bindpoint) {}
  @Override public void setSoTimeout(int timeout) { soTimeout = timeout; }
  @Override public int getSoTimeout() { return soTimeout; }
  @Override public InetAddress getInetAddress() { return remote == null ? null : remote.getAddress(); }
  @Override public int getPort() { return remote == null ? 0 : remote.getPort(); }
  @Override public SocketAddress getRemoteSocketAddress() { return remote; }
  @Override public InetAddress getLocalAddress() { return InetAddress.getLoopbackAddress(); }
  @Override public int getLocalPort() { return -1; }
  @Override public SocketAddress getLocalSocketAddress() { return null; }
  @Override public void setTcpNoDelay(boolean on) {}
  @Override public boolean getTcpNoDelay() { return true; }
  @Override public void setKeepAlive(boolean on) {}
  @Override public boolean getKeepAlive() { return false; }
  @Override public void setSoLinger(boolean on, int linger) {}
  @Override public int getSoLinger() { return -1; }
  @Override public void setReuseAddress(boolean on) {}
  @Override public void setSendBufferSize(int size) {}
  @Override public int getSendBufferSize() { return 64 * 1024; }
  @Override public void setReceiveBufferSize(int size) {}
  @Override public int getReceiveBufferSize() { return 64 * 1024; }
  @Override public void setTrafficClass(int tc) {}
  @Override public String toString() { return "CsRemoteSocket[" + remote + "]"; }

  static SocketFactory factory(Connector connector) {
    return new SocketFactory() {
      @Override
      public Socket createSocket() throws IOException {
        return new CsRemoteSocket(connector);
      }

      @Override
      public Socket createSocket(String host, int port) throws IOException {
        Socket s = createSocket();
        s.connect(new InetSocketAddress(placeholder(host), port));
        return s;
      }

      @Override
      public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return createSocket(host, port);
      }

      @Override
      public Socket createSocket(InetAddress host, int port) throws IOException {
        Socket s = createSocket();
        s.connect(new InetSocketAddress(host, port));
        return s;
      }

      @Override
      public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
          throws IOException {
        return createSocket(address, port);
      }
    };
  }
}
