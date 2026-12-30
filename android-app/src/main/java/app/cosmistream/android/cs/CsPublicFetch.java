package app.cosmistream.android.cs;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketAddress;
import java.util.concurrent.TimeUnit;
import javax.net.SocketFactory;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Downloads an https URL that plugin code chose (a {@code .torrent} link) from public addresses only: the check
 * sits on the socket's connect, so it covers literal addresses, DNS answers and every redirect.
 */
final class CsPublicFetch {
  private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
      .socketFactory(new GuardedFactory())
      .proxy(Proxy.NO_PROXY)
      .followSslRedirects(false)
      .build();

  private CsPublicFetch() {}

  static byte[] get(String url, int maxBytes, long timeoutMs) throws IOException {
    if (!url.regionMatches(true, 0, "https://", 0, 8)) throw new IOException("Refusing non-HTTPS URL");
    Request req;
    try {
      req = new Request.Builder().url(url).header("User-Agent", "CosmiStream").build();
    } catch (IllegalArgumentException e) {
      throw new IOException("Bad URL");
    }
    Call call = CLIENT.newCall(req);
    call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS);
    try (Response r = call.execute()) {
      if (!r.isSuccessful() || r.body() == null) throw new IOException("HTTP " + r.code());
      try (InputStream in = r.body().byteStream()) {
        return CsProtocol.readCapped(in, maxBytes);
      }
    }
  }

  private static final class GuardedSocket extends Socket {
    @Override
    public void connect(SocketAddress endpoint, int timeout) throws IOException {
      InetSocketAddress a = endpoint instanceof InetSocketAddress ? (InetSocketAddress) endpoint : null;
      if (a == null || a.getAddress() == null || !CsRelay.isPublic(a.getAddress())) {
        throw new IOException("Blocked connection to a local or reserved address");
      }
      super.connect(endpoint, timeout);
    }

    @Override
    public void connect(SocketAddress endpoint) throws IOException {
      connect(endpoint, 0);
    }
  }

  /** Only the unconnected form, which is what OkHttp uses. */
  private static final class GuardedFactory extends SocketFactory {
    @Override public Socket createSocket() { return new GuardedSocket(); }
    @Override public Socket createSocket(String host, int port) throws IOException { throw new IOException("unused"); }
    @Override public Socket createSocket(String host, int port, java.net.InetAddress l, int lp) throws IOException { throw new IOException("unused"); }
    @Override public Socket createSocket(java.net.InetAddress host, int port) throws IOException { throw new IOException("unused"); }
    @Override public Socket createSocket(java.net.InetAddress a, int port, java.net.InetAddress l, int lp) throws IOException { throw new IOException("unused"); }
  }
}
