package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.net.SocketFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * Gets past ISP hostname (SNI) filtering, which resets TLS connections to blocked streaming sites
 * (common for Turkish providers such as Dizilla or FilmModu). The first TLS record (the ClientHello)
 * is written in several small TCP segments, split inside the server name, so a middlebox that
 * matches the hostname in a single packet does not see it. Nothing is decrypted or altered: the
 * bytes on the wire are the same, only the segmentation differs. Filtering boxes in the wild drop
 * some of these attempts anyway, so callers retry a few times ({@link #MAX_ATTEMPTS}).
 *
 * <p>Used by the CloudStream plugin runtime (OkHttp, via {@link #socketFactory()}) and by the
 * built-in CloudStream page scraper ({@link #fetch}). Turn it off with
 * {@code -Dcosmistream.sniBypass=false} or {@code COSMISTREAM_SNI_BYPASS=0}.
 */
public final class SniBypass {
  /** Total connection attempts for a request whose TLS handshake keeps getting reset. */
  public static final int MAX_ATTEMPTS = 6;

  private SniBypass() {}

  private static volatile Boolean userEnabled = null;

  public static void setEnabled(boolean on) { userEnabled = on; }

  public static boolean enabled() {
    Boolean u = userEnabled;
    if (u != null) return u;
    String p = System.getProperty("cosmistream.sniBypass");
    if (p != null) return !p.equalsIgnoreCase("false") && !p.equals("0");
    String e = System.getenv("COSMISTREAM_SNI_BYPASS");
    return e == null || !(e.equals("0") || e.equalsIgnoreCase("false"));
  }

  /** Plain socket factory whose sockets split the first TLS ClientHello they send. */
  public static SocketFactory socketFactory() {
    return FragmentingSocketFactory.INSTANCE;
  }

  /** True for the failures a hostname filter causes (a reset or dropped TLS handshake), not for timeouts. */
  public static boolean isRetryable(IOException e) {
    if (e instanceof SocketTimeoutException || e instanceof InterruptedIOException) return false;
    if (e instanceof javax.net.ssl.SSLException) return true;
    String m = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
    return e instanceof java.net.SocketException || e instanceof java.io.EOFException
        || m.contains("reset") || m.contains("closed") || m.contains("unexpected end") || m.contains("broken pipe");
  }

  // ---------- Simple HTTP(S) fetch for code that cannot take an OkHttp client ----------

  public record Response(int status, String finalUrl, byte[] bytes, Map<String, List<String>> headers) {
    public String body() {
      return new String(bytes, StandardCharsets.UTF_8);
    }
  }

  /**
   * GET (or POST when {@code form} is non-null) with fragmented ClientHello and retries.
   * Follows up to 5 redirects. Reads at most {@code maxBytes} of the body.
   */
  public static Response fetch(String url, Map<String, String> headers, String form, int maxBytes, int timeoutMs)
      throws IOException {
    String current = url;
    IOException last = null;
    for (int hop = 0; hop < 6; hop++) {
      Response r = null;
      Map<String, String> send = sameOrigin(url, current) ? headers : withoutCredentials(headers);
      for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
        try {
          r = fetchOnce(current, send, hop == 0 ? form : null, maxBytes, timeoutMs);
          break;
        } catch (IOException e) {
          last = e;
          if (!isRetryable(e)) throw e;
        }
      }
      if (r == null) throw last != null ? last : new IOException("Connection failed: " + current);
      if (r.status() / 100 == 3) {
        List<String> loc = r.headers().get("location");
        if (loc == null || loc.isEmpty()) return r;
        URI next = URI.create(current).resolve(loc.get(0).trim());
        String sc = next.getScheme();
        if (sc == null || (!"http".equalsIgnoreCase(sc) && !"https".equalsIgnoreCase(sc))) {
          throw new IOException("Refusing non-HTTP redirect: " + next);
        }
        if ("http".equalsIgnoreCase(sc) && current.regionMatches(true, 0, "https:", 0, 6)) {
          throw new IOException("Refusing insecure redirect: " + next.getHost());
        }
        current = next.toString();
        continue;
      }
      return r;
    }
    throw new IOException("Too many redirects: " + url);
  }

  private static boolean sameOrigin(String a, String b) {
    URI x = URI.create(a), y = URI.create(b);
    return x.getScheme().equalsIgnoreCase(y.getScheme()) && String.valueOf(x.getHost()).equalsIgnoreCase(String.valueOf(y.getHost()))
        && port(x) == port(y);
  }

  private static int port(URI u) {
    return u.getPort() >= 0 ? u.getPort() : "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
  }

  /** What was meant for the first site is not handed to whichever site it redirects to. */
  private static Map<String, String> withoutCredentials(Map<String, String> headers) {
    if (headers == null) return null;
    Map<String, String> out = new LinkedHashMap<>(headers);
    out.keySet().removeIf(k -> k.equalsIgnoreCase("Cookie") || k.equalsIgnoreCase("Authorization")
        || k.equalsIgnoreCase("Proxy-Authorization") || k.equalsIgnoreCase("Referer"));
    return out;
  }

  private static Response fetchOnce(String url, Map<String, String> headers, String form, int maxBytes, int timeoutMs)
      throws IOException {
    HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
    if (c instanceof HttpsURLConnection https && enabled()) {
      https.setSSLSocketFactory(FragmentingSslFactory.INSTANCE);
    }
    c.setInstanceFollowRedirects(false);
    c.setConnectTimeout(timeoutMs);
    c.setReadTimeout(timeoutMs);
    c.setUseCaches(false);
    if (headers != null) headers.forEach(c::setRequestProperty);
    if (form != null) {
      c.setRequestMethod("POST");
      c.setDoOutput(true);
      if (headers == null || headers.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("content-type"))) {
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
      }
      try (OutputStream o = c.getOutputStream()) {
        o.write(form.getBytes(StandardCharsets.UTF_8));
      }
    }
    int status = c.getResponseCode();
    Map<String, List<String>> hdrs = new LinkedHashMap<>();
    c.getHeaderFields().forEach((k, v) -> { if (k != null) hdrs.put(k.toLowerCase(java.util.Locale.ROOT), v); });
    InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
    byte[] body = new byte[0];
    if (in != null) {
      try (InputStream is = in) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n, total = 0;
        while ((n = is.read(chunk)) >= 0 && total < maxBytes) {
          int take = Math.min(n, maxBytes - total);
          buf.write(chunk, 0, take);
          total += take;
        }
        body = buf.toByteArray();
      }
    }
    return new Response(status, url, body, hdrs);
  }

  // ---------- Sockets ----------

  /** A plain TCP socket whose first TLS record is written in pieces split around the SNI hostname. */
  static final class FragmentingSocket extends Socket {
    private volatile OutputStream wrapped;

    FragmentingSocket() {
      super();
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
      OutputStream w = wrapped;
      if (w == null) {
        synchronized (this) {
          if (wrapped == null) {
            try { setTcpNoDelay(true); } catch (IOException ignored) {}
            wrapped = new SplitFirstRecord(super.getOutputStream());
          }
          w = wrapped;
        }
      }
      return w;
    }
  }

  private static final class SplitFirstRecord extends FilterOutputStream {
    private boolean done;

    SplitFirstRecord(OutputStream out) {
      super(out);
    }

    @Override
    public void write(int b) throws IOException {
      out.write(b);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      if (done || len < 16 || b[off] != 0x16 /* TLS handshake record */) {
        out.write(b, off, len);
        return;
      }
      done = true;
      int[] sni = findSni(b, off, len);
      int[] cuts = sni != null
          ? new int[]{off + 1, sni[0] + 1, sni[0] + Math.max(2, sni[1] / 2)}
          : new int[]{off + 1, off + Math.min(len - 1, 48)};
      int pos = off;
      for (int cut : cuts) {
        if (cut <= pos || cut >= off + len) continue;
        out.write(b, pos, cut - pos);
        out.flush();
        pause();
        pos = cut;
      }
      out.write(b, pos, off + len - pos);
      out.flush();
    }

    private static void pause() {
      try {
        Thread.sleep(2);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }

  /** Returns {offset, length} of the server_name host inside a TLS ClientHello record, or null. */
  static int[] findSni(byte[] b, int off, int len) {
    try {
      int end = off + len;
      int p = off + 5;                   // record header
      if (p + 4 > end || b[p] != 0x01) return null; // ClientHello
      p += 4;                            // handshake type + length
      p += 2 + 32;                       // version + random
      p += 1 + (b[p] & 0xFF);            // session id
      p += 2 + (((b[p] & 0xFF) << 8) | (b[p + 1] & 0xFF)); // cipher suites
      p += 1 + (b[p] & 0xFF);            // compression methods
      int extEnd = p + 2 + (((b[p] & 0xFF) << 8) | (b[p + 1] & 0xFF));
      p += 2;
      while (p + 4 <= Math.min(extEnd, end)) {
        int type = ((b[p] & 0xFF) << 8) | (b[p + 1] & 0xFF);
        int elen = ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
        if (type == 0) {
          int q = p + 4 + 2;             // list length
          if (q + 3 > end || b[q] != 0) return null;
          int nlen = ((b[q + 1] & 0xFF) << 8) | (b[q + 2] & 0xFF);
          int start = q + 3;
          return start + nlen <= end ? new int[]{start, nlen} : null;
        }
        p += 4 + elen;
      }
    } catch (ArrayIndexOutOfBoundsException ignored) {}
    return null;
  }

  static final class FragmentingSocketFactory extends SocketFactory {
    static final FragmentingSocketFactory INSTANCE = new FragmentingSocketFactory();

    @Override
    public Socket createSocket() {
      return new FragmentingSocket();
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
      Socket s = new FragmentingSocket();
      s.connect(new java.net.InetSocketAddress(host, port));
      return s;
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
      Socket s = new FragmentingSocket();
      s.bind(new java.net.InetSocketAddress(localHost, localPort));
      s.connect(new java.net.InetSocketAddress(host, port));
      return s;
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
      Socket s = new FragmentingSocket();
      s.connect(new java.net.InetSocketAddress(host, port));
      return s;
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
      Socket s = new FragmentingSocket();
      s.bind(new java.net.InetSocketAddress(localAddress, localPort));
      s.connect(new java.net.InetSocketAddress(address, port));
      return s;
    }
  }

  /** TLS factory for {@link HttpsURLConnection}: hands out plain fragmenting sockets, then layers TLS on them. */
  static final class FragmentingSslFactory extends SSLSocketFactory {
    static final FragmentingSslFactory INSTANCE = new FragmentingSslFactory();
    private final SSLSocketFactory delegate = (SSLSocketFactory) SSLSocketFactory.getDefault();

    @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
    @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

    /** HttpsURLConnection connects this plain socket itself, then calls the layering overload below. */
    @Override
    public Socket createSocket() {
      return new FragmentingSocket();
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
      return delegate.createSocket(s, host, port, autoClose);
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
      return delegate.createSocket(FragmentingSocketFactory.INSTANCE.createSocket(host, port), host, port, true);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
      return delegate.createSocket(FragmentingSocketFactory.INSTANCE.createSocket(host, port, localHost, localPort), host, port, true);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
      return delegate.createSocket(FragmentingSocketFactory.INSTANCE.createSocket(host, port), host.getHostName(), port, true);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
      return delegate.createSocket(FragmentingSocketFactory.INSTANCE.createSocket(address, port, localAddress, localPort),
          address.getHostName(), port, true);
    }
  }
}
