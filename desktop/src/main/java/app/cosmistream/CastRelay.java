package app.cosmistream;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A short-lived HTTP proxy that lets a cast receiver on the LAN play a stream it could not fetch itself: the
 * loopback-only torrent server, a local file, or a source that needs request headers (auth token, User-Agent,
 * Referer).
 *
 * <p>Binds only to the local address that routes to the receiver (never 0.0.0.0) and answers only under a random
 * token path. A local file (absolute path or {@code file:} URI) is served directly with Range support; an HTTP
 * upstream is forwarded (GET/HEAD with {@code Range}) with the extra headers. HLS playlists are rewritten so every
 * URI they reference also goes through the relay, signed so that nobody else can name an address; other paths
 * reach only the stream itself (and, for DASH, files below its folder). A stream from the internet can't send the relay into the home network. Close it when the cast ends.
 */
final class CastRelay implements Closeable {
  private static final int MAX_PLAYLIST = 8 << 20;
  /** Prefix for an absolute upstream URL carried in the path (base64url), used by rewritten playlists. */
  private static final String ABS = "_u/";
  private static final Set<String> CREDENTIALS = Set.of("authorization", "cookie", "proxy-authorization",
      "x-emby-authorization", "x-emby-token", "x-mediabrowser-token");
  private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");
  /** Limits for what a client sends before its token is known. */
  private static final int MAX_LINE = 64 << 10, MAX_HEADERS = 100, MAX_CONNECTIONS = 32, HEAD_TIMEOUT = 15_000;
  private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]*)\"");
  private static final String CORS = "Access-Control-Allow-Origin: *\r\n"
      + "Access-Control-Allow-Headers: Range, Content-Type\r\n"
      + "Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n";

  private final ServerSocket server;
  private final String upstream;
  private final Path localFile;
  private final Map<String, String> headers;
  private final String token;
  private final String fileName;
  private final String safeName;
  /** The address was chosen by a client on the network: only fetch from the public internet, never this PC or the LAN. */
  private final boolean publicOnly;
  /** Signs the addresses written into playlists: the only other servers the relay fetches from. */
  private final SecretKeySpec signingKey;
  private volatile Boolean guarded;
  private volatile boolean closed;
  private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
  private volatile long lastUsed = System.currentTimeMillis();
  /** Host name lookup; replaced in tests. */
  static volatile Lookup lookup = InetAddress::getAllByName;

  interface Lookup {
    InetAddress[] all(String host) throws java.net.UnknownHostException;
  }

  private CastRelay(ServerSocket server, String upstream, Map<String, String> headers, String fileName, boolean publicOnly) {
    this.publicOnly = publicOnly;
    this.server = server;
    this.upstream = upstream;
    this.localFile = localPath(upstream);
    this.headers = headers;
    this.fileName = fileName;
    this.safeName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
    byte[] rnd = new byte[16];
    new SecureRandom().nextBytes(rnd);
    this.token = HexFormat.of().formatHex(rnd);
    byte[] key = new byte[32];
    new SecureRandom().nextBytes(key);
    this.signingKey = new SecretKeySpec(key, "HmacSHA256");
  }

  /** Starts a relay for {@code upstream} (http(s) URL, absolute file path or file: URI) reachable from {@code receiverHost}. */
  static CastRelay start(String upstream, Map<String, String> headers, String receiverHost, String fileName) throws IOException {
    return start(upstream, headers, receiverHost, fileName, false);
  }

  /** {@code publicOnly}: refuse (also after redirects and inside playlists) anything that isn't a public internet address. */
  static CastRelay start(String upstream, Map<String, String> headers, String receiverHost, String fileName, boolean publicOnly)
      throws IOException {
    if (publicOnly) requirePublic(upstream);
    InetAddress local = localAddressFor(receiverHost);
    ServerSocket ss = new ServerSocket();
    ss.bind(new InetSocketAddress(local, 0), 16);
    String name = fileName == null || fileName.isBlank() ? "stream" : fileName;
    CastRelay r = new CastRelay(ss, upstream, headers == null ? Map.of() : Map.copyOf(headers), name, publicOnly);
    Thread t = new Thread(r::acceptLoop, "cosmistream-cast-relay");
    t.setDaemon(true);
    t.start();
    return r;
  }

  String url() {
    return base() + safeName;
  }

  private String base() {
    return "http://" + server.getInetAddress().getHostAddress() + ":" + server.getLocalPort() + "/" + token + "/";
  }

  /** When a client holding the address last asked for something or took data (ms since the epoch). */
  long lastUsed() {
    return lastUsed;
  }

  /** The file {@code s} names when it is an absolute filesystem path or a file: URI, else null. */
  static Path localPath(String s) {
    if (s == null || s.isBlank()) return null;
    try {
      if (s.regionMatches(true, 0, "file:", 0, 5)) return Paths.get(URI.create(s));
      if (s.startsWith("/") || s.matches("^[A-Za-z]:[\\\\/].*") || s.startsWith("\\\\")) {
        Path p = Paths.get(s);
        return p.isAbsolute() ? p : null;
      }
    } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException e) { // incl. InvalidPathException
      return null;
    }
    return null;
  }

  /** http or https with a host. */
  static boolean isHttpUrl(String s) {
    if (s == null) return false;
    try {
      URI u = URI.create(s.trim());
      return ("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme())) && u.getRawAuthority() != null;
    } catch (IllegalArgumentException e) {
      // Stream links with characters java.net.URI refuses still start with their scheme.
      return s.trim().regionMatches(true, 0, "http://", 0, 7) || s.trim().regionMatches(true, 0, "https://", 0, 8);
    }
  }

  /** True for an address on the public internet: not this PC, the home network, or a reserved range. */
  static boolean isPublicAddress(InetAddress a) {
    if (a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
    byte[] b = a.getAddress();
    if (b.length == 4) {
      int x = b[0] & 0xff, y = b[1] & 0xff;
      return x != 0 && x < 240 && !(x == 100 && y >= 64 && y < 128) && !(x == 198 && (y == 18 || y == 19)) && !(x == 192 && y == 0 && b[2] == 0);
    }
    if ((b[0] & 0xfe) == 0xfc) return false; // fc00::/7, the LAN addresses of IPv6
    // Addresses that carry an IPv4 address inside: ::a.b.c.d, NAT64 (64:ff9b::/96) and 6to4 (2002::/16).
    boolean zeros = true;
    for (int i = 0; i < 12; i++) zeros &= b[i] == 0;
    boolean nat64 = b[0] == 0 && b[1] == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b;
    try {
      if (zeros || nat64) return isPublicAddress(InetAddress.getByAddress(java.util.Arrays.copyOfRange(b, 12, 16)));
      if (b[0] == 0x20 && b[1] == 0x02) return isPublicAddress(InetAddress.getByAddress(java.util.Arrays.copyOfRange(b, 2, 6)));
    } catch (java.net.UnknownHostException e) {
      return false;
    }
    return true;
  }

  private static void requirePublic(String url) throws IOException {
    String host;
    try {
      host = isHttpUrl(url) ? URI.create(url.trim()).toURL().getHost() : null;
    } catch (IllegalArgumentException e) {
      host = null;
    }
    if (host == null || host.isEmpty()) throw new IOException("Not a web address");
    for (InetAddress a : lookup.all(host)) {
      if (!isPublicAddress(a)) throw new IOException("Only channels on the internet can be played through the PC");
    }
  }

  /** Whether every address fetched has to be on the internet: asked for, or the stream itself is from there. */
  private boolean guarded() {
    Boolean g = guarded;
    if (g == null) {
      boolean onInternet = true;
      if (!publicOnly) {
        try {
          requirePublic(upstream);
        } catch (java.net.UnknownHostException e) {
          return true; // no answer right now: stay strict and ask again next time
        } catch (IOException e) {
          onInternet = false;
        }
      }
      guarded = g = onInternet;
    }
    return g;
  }

  private static boolean sameOrigin(URI a, URI b) {
    return a.getScheme() != null && a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getRawAuthority() != null
        && b.getRawAuthority() != null && authority(a).equalsIgnoreCase(authority(b));
  }

  /** Without the scheme's default port: "host:443" and "host" are one server. */
  private static String authority(URI u) {
    String a = u.getRawAuthority(), port = "https".equalsIgnoreCase(u.getScheme()) ? ":443" : ":80";
    return a.endsWith(port) ? a.substring(0, a.length() - port.length()) : a;
  }

  private String sign(String url) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(signingKey);
      byte[] d = mac.doFinal(url.getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(java.util.Arrays.copyOf(d, 16));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** An address named inside the request path: http(s), and this PC only when the stream itself comes from there. */
  private boolean allowedTarget(String url) {
    if (!isHttpUrl(url)) return false;
    try {
      URI u = URI.create(url), up = URI.create(upstream);
      if (u.getRawAuthority() != null && u.getRawAuthority().equalsIgnoreCase(up.getRawAuthority())) return true;
      for (InetAddress a : InetAddress.getAllByName(u.toURL().getHost())) {
        if (a.isLoopbackAddress() || a.isAnyLocalAddress()) return false;
      }
      return true;
    } catch (IOException | IllegalArgumentException e) {
      return false;
    }
  }

  /** The local interface address the OS would use to reach {@code host} (no packet is sent). */
  static InetAddress localAddressFor(String host) throws IOException {
    // A client on this PC (the TV app opened in a browser here, for testing) reaches the relay over loopback.
    InetAddress target = InetAddress.getByName(host);
    if (target.isLoopbackAddress()) return InetAddress.getLoopbackAddress();
    try (DatagramSocket s = new DatagramSocket()) {
      s.connect(InetAddress.getByName(host), 9);
      InetAddress a = s.getLocalAddress();
      if (a == null || a.isAnyLocalAddress() || a.isLoopbackAddress()) {
        throw new IOException("No local network address routes to " + host);
      }
      return a;
    }
  }

  private void acceptLoop() {
    while (!closed) {
      try {
        Socket c = server.accept();
        if (clients.size() >= MAX_CONNECTIONS) {
          c.close();
          continue;
        }
        clients.add(c);
        if (closed) c.close(); // close() may have run between accept and add
        Thread t = new Thread(() -> serve(c), "cosmistream-cast-relay-conn");
        t.setDaemon(true);
        t.start();
      } catch (IOException | RuntimeException e) {
        if (closed || server.isClosed()) return;
      }
    }
  }

  private void serve(Socket c) {
    try (c) {
      InputStream in = new BufferedInputStream(c.getInputStream());
      long deadline = System.nanoTime() + HEAD_TIMEOUT * 1_000_000L;
      String requestLine = readLine(c, in, deadline);
      if (requestLine == null) return;
      String range = null;
      String line;
      int count = 0;
      while ((line = readLine(c, in, deadline)) != null && !line.isEmpty()) {
        if (++count > MAX_HEADERS) return;
        int colon = line.indexOf(':');
        if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("range")) range = line.substring(colon + 1).trim();
      }
      String[] parts = requestLine.split(" ");
      OutputStream out = c.getOutputStream();
      if (parts.length < 2 || !parts[1].startsWith("/" + token + "/")) {
        write(out, "HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");
        return;
      }
      lastUsed = System.currentTimeMillis();
      String method = parts[0];
      if (method.equals("OPTIONS")) {
        write(out, "HTTP/1.1 204 No Content\r\n" + CORS + "Content-Length: 0\r\nConnection: close\r\n\r\n");
        return;
      }
      if (!(method.equals("GET") || method.equals("HEAD"))) {
        write(out, "HTTP/1.1 405 Method Not Allowed\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");
        return;
      }
      boolean head = method.equals("HEAD");
      String rest = parts[1].substring(token.length() + 2);
      if (localFile != null) {
        serveFile(out, localFile, range, head);
        return;
      }
      String target = resolve(rest);
      if (target == null) {
        write(out, "HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");
        return;
      }
      proxy(out, target, range, head);
    } catch (IOException | RuntimeException ignored) {
      // The receiver dropped the connection (seek), the upstream ended, or a malformed request.
    } finally {
      clients.remove(c);
    }
  }

  /** One line of the request head, or null at the end; bounded in length and by {@code deadline} as a whole. */
  private static String readLine(Socket c, InputStream in, long deadline) throws IOException {
    StringBuilder s = new StringBuilder();
    while (true) {
      if (in.available() == 0) {
        long left = (deadline - System.nanoTime()) / 1_000_000;
        if (left <= 0) throw new IOException("Request took too long");
        c.setSoTimeout((int) left);
      } else if (System.nanoTime() - deadline > 0) {
        throw new IOException("Request took too long");
      }
      int b = in.read();
      if (b < 0) return s.length() == 0 ? null : s.toString();
      if (b == '\n') return s.toString();
      if (b != '\r') s.append((char) b);
      if (s.length() > MAX_LINE) throw new IOException("Request line too long");
    }
  }

  /** Maps the request path after the token to an upstream URL (null when it can't be resolved). */
  private String resolve(String rest) {
    String noQuery = rest.indexOf('?') >= 0 ? rest.substring(0, rest.indexOf('?')) : rest;
    if (noQuery.isEmpty() || noQuery.equals(safeName)
        || URLDecoder.decode(noQuery, StandardCharsets.UTF_8).equals(fileName)) {
      return upstream;
    }
    if (noQuery.startsWith(ABS)) {
      String enc = noQuery.substring(ABS.length());
      int slash = enc.indexOf('/');
      if (slash >= 0) enc = enc.substring(0, slash);
      int dot = enc.indexOf('.');
      if (dot < 0) return null;
      try {
        String abs = new String(Base64.getUrlDecoder().decode(enc.substring(0, dot)), StandardCharsets.UTF_8);
        boolean ours = MessageDigest.isEqual(sign(abs).getBytes(StandardCharsets.US_ASCII),
            enc.substring(dot + 1).getBytes(StandardCharsets.US_ASCII));
        return ours && allowedTarget(abs) ? abs : null;
      } catch (IllegalArgumentException e) {
        return null;
      }
    }
    // Playlists name everything by signed address. Only a DASH manifest still has its segments asked for by relative
    // path, and only below its own folder: the sign-in headers must not open the rest of the server.
    try {
      URI base = URI.create(upstream), abs = base.resolve(rest);
      String own = base.getRawPath(), path = abs.getRawPath();
      if (own == null || path == null || !own.toLowerCase(Locale.ROOT).endsWith(".mpd")) return null;
      String low = path.toLowerCase(Locale.ROOT);
      if (low.contains("%2e") || low.contains("%2f") || low.contains("%5c") || (path + "/").contains("/../")
          || !path.startsWith(own.substring(0, own.lastIndexOf('/') + 1))) return null;
      return sameOrigin(base, abs) && allowedTarget(abs.toString()) ? abs.toString() : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** The relay URL that fetches absolute {@code url} through this relay. */
  private String relayUrlFor(String url) {
    String name = "seg";
    try {
      String p = URI.create(url).getPath();
      if (p != null && p.lastIndexOf('/') >= 0 && p.lastIndexOf('/') < p.length() - 1) name = p.substring(p.lastIndexOf('/') + 1);
    } catch (IllegalArgumentException ignored) {
      // Keep the generic name.
    }
    return base() + ABS + Base64.getUrlEncoder().withoutPadding().encodeToString(url.getBytes(StandardCharsets.UTF_8))
        + "." + sign(url) + "/"
        + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private void proxy(OutputStream out, String target, String range, boolean head) throws IOException {
    boolean playlistByName = isPlaylistName(target);
    HttpURLConnection up = connect(target, playlistByName ? null : range, head);
    try {
      int code = up.getResponseCode();
      // Redirects are followed here: each address has to be checked, and sign-ins left out for other servers.
      for (int hop = 0; hop < 20 && code >= 301 && code <= 308 && code != 304 && up.getHeaderField("Location") != null; hop++) {
        String next = up.getURL().toURI().resolve(up.getHeaderField("Location").trim().replace(" ", "%20")).toString();
        if (!isHttpUrl(next)) break;
        up.disconnect();
        playlistByName |= isPlaylistName(next);
        up = connect(next, playlistByName ? null : range, head);
        code = up.getResponseCode();
      }
      String type = up.getHeaderField("Content-Type");
      boolean playlist = code < 300 && (playlistByName || (type != null && type.toLowerCase(Locale.ROOT).contains("mpegurl")));
      if (playlist) {
        servePlaylist(out, up, head);
        return;
      }
      StringBuilder resp = new StringBuilder("HTTP/1.1 ").append(code).append(' ')
          .append(up.getResponseMessage() == null ? "" : up.getResponseMessage()).append("\r\n");
      for (String h : List.of("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges", "Last-Modified")) {
        String v = up.getHeaderField(h);
        if (v != null) resp.append(h).append(": ").append(v).append("\r\n");
      }
      if (up.getHeaderField("Accept-Ranges") == null) resp.append("Accept-Ranges: bytes\r\n");
      resp.append(CORS).append("Connection: close\r\n\r\n");
      write(out, resp.toString());
      if (head) return;
      InputStream body = code >= 400 ? up.getErrorStream() : up.getInputStream();
      if (body == null) return;
      try (body) {
        byte[] buf = new byte[64 * 1024];
        int n;
        while (!closed && (n = body.read(buf)) >= 0) {
          out.write(buf, 0, n);
          lastUsed = System.currentTimeMillis();
        }
      }
      out.flush();
    } catch (java.net.URISyntaxException e) {
      throw new IOException(e);
    } finally {
      up.disconnect();
    }
  }

  private HttpURLConnection connect(String target, String range, boolean head) throws IOException {
    if (guarded()) requirePublic(target);
    URI to = URI.create(target);
    // Sign-ins only go to the server they were given for, not to whatever a redirect or playlist names.
    boolean credentials = sameOrigin(URI.create(upstream), to);
    HttpURLConnection up = (HttpURLConnection) to.toURL().openConnection();
    up.setInstanceFollowRedirects(false);
    up.setConnectTimeout(15_000);
    up.setReadTimeout(180_000); // the torrent server blocks until pieces arrive
    up.setRequestMethod(head ? "HEAD" : "GET");
    for (Map.Entry<String, String> h : headers.entrySet()) {
      if (credentials || !CREDENTIALS.contains(h.getKey().toLowerCase(Locale.ROOT))) up.setRequestProperty(h.getKey(), h.getValue());
    }
    if (range != null) up.setRequestProperty("Range", range);
    return up;
  }

  private static boolean isPlaylistName(String url) {
    try {
      String p = URI.create(url).getPath();
      return p != null && p.toLowerCase(Locale.ROOT).endsWith(".m3u8");
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  /** Sends an HLS playlist with every referenced URI (segments, variants, keys, maps) pointed back at the relay. */
  private void servePlaylist(OutputStream out, HttpURLConnection up, boolean head) throws IOException {
    String body = "";
    if (!head) {
      try (InputStream in = up.getInputStream()) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) >= 0) {
          b.write(buf, 0, n);
          if (b.size() > MAX_PLAYLIST) throw new IOException("Playlist too large");
        }
        body = rewritePlaylist(b.toString(StandardCharsets.UTF_8), up.getURL().toString());
      }
    }
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    StringBuilder resp = new StringBuilder("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n");
    if (!head) resp.append("Content-Length: ").append(bytes.length).append("\r\n");
    resp.append("Cache-Control: no-cache\r\n").append(CORS).append("Connection: close\r\n\r\n");
    write(out, resp.toString());
    if (!head) out.write(bytes);
    out.flush();
  }

  String rewritePlaylist(String text, String playlistUrl) {
    URI base = URI.create(playlistUrl);
    StringBuilder sb = new StringBuilder(text.length() + 256);
    for (String raw : text.split("\r?\n", -1)) {
      String l = raw.trim();
      if (l.isEmpty()) {
        sb.append(raw);
      } else if (l.startsWith("#")) {
        Matcher m = URI_ATTR.matcher(raw);
        StringBuilder t = new StringBuilder();
        while (m.find()) {
          String abs = absolute(base, m.group(1));
          m.appendReplacement(t, Matcher.quoteReplacement("URI=\"" + (abs == null ? m.group(1) : relayUrlFor(abs)) + "\""));
        }
        m.appendTail(t);
        sb.append(t);
      } else {
        String abs = absolute(base, l);
        sb.append(abs == null ? raw : relayUrlFor(abs));
      }
      sb.append('\n');
    }
    if (sb.length() > 0) sb.setLength(sb.length() - 1);
    return sb.toString();
  }

  private static String absolute(URI base, String ref) {
    if (ref.startsWith("data:") || ref.startsWith("skd:")) return null;
    try {
      URI u = base.resolve(ref.replace(" ", "%20"));
      String s = u.getScheme();
      return s != null && (s.equalsIgnoreCase("http") || s.equalsIgnoreCase("https")) ? u.toString() : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private void serveFile(OutputStream out, Path file, String range, boolean head) throws IOException {
    if (!Files.isRegularFile(file)) {
      write(out, "HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");
      return;
    }
    long size = Files.size(file);
    long[] r = parseRange(range, size);
    if (r == null) {
      write(out, "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + size
          + "\r\nContent-Length: 0\r\n" + CORS + "Connection: close\r\n\r\n");
      return;
    }
    long start = r[0], end = r[1];
    boolean partial = r[2] == 1;
    long length = Math.max(0, end - start + 1);
    StringBuilder resp = new StringBuilder("HTTP/1.1 ").append(partial ? "206 Partial Content" : "200 OK").append("\r\n")
        .append("Content-Type: ").append(CastSession.guessMime(file.getFileName().toString())).append("\r\n")
        .append("Accept-Ranges: bytes\r\n")
        .append("Content-Length: ").append(length).append("\r\n");
    if (partial) resp.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(size).append("\r\n");
    resp.append(CORS).append("Connection: close\r\n\r\n");
    write(out, resp.toString());
    if (head || length == 0) {
      out.flush();
      return;
    }
    try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
      raf.seek(start);
      byte[] buf = new byte[64 * 1024];
      long left = length;
      while (left > 0 && !closed) {
        int n = raf.read(buf, 0, (int) Math.min(buf.length, left));
        if (n <= 0) break;
        out.write(buf, 0, n);
        lastUsed = System.currentTimeMillis();
        left -= n;
      }
    }
    out.flush();
  }

  /** {start, end, partial?1:0} for a {@code Range} header over {@code size} bytes; null when unsatisfiable. */
  static long[] parseRange(String header, long size) {
    if (size <= 0) return header == null ? new long[]{0, -1, 0} : null;
    Matcher m = header == null ? null : Pattern.compile("bytes\\s*=\\s*(\\d*)\\s*-\\s*(\\d*)", Pattern.CASE_INSENSITIVE).matcher(header);
    if (m == null || !m.find()) return new long[]{0, size - 1, 0};
    String a = m.group(1), b = m.group(2);
    long start, end;
    try {
      if (a.isEmpty() && b.isEmpty()) return null;
      if (a.isEmpty()) {
        start = Math.max(0, size - Long.parseLong(b));
        end = size - 1;
      } else {
        start = Long.parseLong(a);
        end = b.isEmpty() ? size - 1 : Math.min(size - 1, Long.parseLong(b));
      }
    } catch (NumberFormatException e) {
      return null;
    }
    if (start > end || start >= size) return null;
    return new long[]{start, end, 1};
  }

  private static void write(OutputStream out, String s) throws IOException {
    out.write(s.getBytes(StandardCharsets.ISO_8859_1));
  }

  @Override public void close() {
    closed = true;
    try { server.close(); } catch (IOException ignored) {}
    for (Socket c : clients) {
      try { c.close(); } catch (IOException ignored) {}
    }
  }

  /** True when a LAN receiver could not fetch {@code url} on its own (loopback, local file, or headers needed). */
  static boolean needsRelay(String url, Map<String, String> headers) {
    if (headers != null && !headers.isEmpty()) return true;
    if (localPath(url) != null) return true;
    try {
      URI u = URI.create(url);
      String host = u.getHost();
      if (host == null) return true;
      String h = host.toLowerCase(Locale.ROOT);
      return h.equals("localhost") || h.startsWith("127.") || h.equals("[::1]") || h.equals("::1");
    } catch (IllegalArgumentException e) {
      return true;
    }
  }

  /**
   * Turns mpv per-file properties ({@code http-header-fields}, {@code user-agent}, {@code referrer}) into HTTP request
   * headers. The fields are one per line, where values may hold commas, or on a single line "K: V,K2: V2".
   */
  static Map<String, String> headersFromMpvProps(Map<String, String> props) {
    Map<String, String> h = new LinkedHashMap<>();
    if (props == null) return h;
    String fields = props.get("http-header-fields");
    if (fields != null) {
      boolean lines = fields.indexOf('\n') >= 0 || fields.indexOf('\r') >= 0;
      for (String f : fields.split(lines ? "[\r\n]+" : ",(?=\\s*[A-Za-z0-9-]+\\s*:)")) {
        int colon = f.indexOf(':');
        if (colon > 0) putHeader(h, f.substring(0, colon).trim(), f.substring(colon + 1));
      }
    }
    putHeader(h, "User-Agent", props.get("user-agent"));
    putHeader(h, "Referer", props.get("referrer"));
    return h;
  }

  /** Leaves out what can't be sent: {@code setRequestProperty} throws on line breaks, and the stream fails. */
  private static void putHeader(Map<String, String> h, String name, String value) {
    if (value == null) return;
    String v = value.trim();
    if (v.isEmpty() || !HEADER_NAME.matcher(name).matches() || v.chars().anyMatch(c -> c < 32 && c != '\t' || c == 127)) return;
    h.put(name, v);
  }
}
