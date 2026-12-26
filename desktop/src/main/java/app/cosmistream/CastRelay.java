package app.cosmistream;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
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
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A short-lived HTTP proxy that lets a cast receiver on the LAN play a stream it could not fetch itself: the
 * loopback-only torrent server, a local file, or a source that needs request headers (auth token, User-Agent,
 * Referer).
 *
 * <p>Binds only to the local address that routes to the receiver (never 0.0.0.0) and answers only under a random
 * token path. A local file (absolute path or {@code file:} URI) is served directly with Range support; an HTTP
 * upstream is forwarded (GET/HEAD with {@code Range}) with the extra headers. Paths after the token resolve relative
 * to the upstream (HLS segments / variant playlists), and HLS playlists are rewritten so every URI they reference
 * also goes through the relay. Close it when the cast ends.
 */
final class CastRelay implements Closeable {
  private static final int MAX_PLAYLIST = 8 << 20;
  /** Prefix for an absolute upstream URL carried in the path (base64url), used by rewritten playlists. */
  private static final String ABS = "_u/";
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
  private volatile boolean closed;

  private CastRelay(ServerSocket server, String upstream, Map<String, String> headers, String fileName) {
    this.server = server;
    this.upstream = upstream;
    this.localFile = localPath(upstream);
    this.headers = headers;
    this.fileName = fileName;
    this.safeName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
    byte[] rnd = new byte[16];
    new SecureRandom().nextBytes(rnd);
    this.token = HexFormat.of().formatHex(rnd);
  }

  /** Starts a relay for {@code upstream} (http(s) URL, absolute file path or file: URI) reachable from {@code receiverHost}. */
  static CastRelay start(String upstream, Map<String, String> headers, String receiverHost, String fileName) throws IOException {
    InetAddress local = localAddressFor(receiverHost);
    ServerSocket ss = new ServerSocket();
    ss.bind(new InetSocketAddress(local, 0), 16);
    String name = fileName == null || fileName.isBlank() ? "stream" : fileName;
    CastRelay r = new CastRelay(ss, upstream, headers == null ? Map.of() : Map.copyOf(headers), name);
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
      c.setSoTimeout(60_000);
      BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.ISO_8859_1));
      String requestLine = in.readLine();
      if (requestLine == null) return;
      String range = null;
      String line;
      while ((line = in.readLine()) != null && !line.isEmpty()) {
        int colon = line.indexOf(':');
        if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("range")) range = line.substring(colon + 1).trim();
      }
      String[] parts = requestLine.split(" ");
      OutputStream out = c.getOutputStream();
      if (parts.length < 2 || !parts[1].startsWith("/" + token + "/")) {
        write(out, "HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n");
        return;
      }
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
      try {
        return new String(Base64.getUrlDecoder().decode(enc), StandardCharsets.UTF_8);
      } catch (IllegalArgumentException e) {
        return null;
      }
    }
    try {
      return URI.create(upstream).resolve(rest).toString();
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
    return base() + ABS + Base64.getUrlEncoder().withoutPadding().encodeToString(url.getBytes(StandardCharsets.UTF_8)) + "/"
        + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private void proxy(OutputStream out, String target, String range, boolean head) throws IOException {
    HttpURLConnection up = (HttpURLConnection) URI.create(target).toURL().openConnection();
    try {
      up.setInstanceFollowRedirects(true);
      up.setConnectTimeout(15_000);
      up.setReadTimeout(180_000); // the torrent server blocks until pieces arrive
      up.setRequestMethod(head ? "HEAD" : "GET");
      for (Map.Entry<String, String> h : headers.entrySet()) up.setRequestProperty(h.getKey(), h.getValue());
      boolean playlistByName = isPlaylistName(target);
      if (range != null && !playlistByName) up.setRequestProperty("Range", range);
      int code = up.getResponseCode();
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
        while (!closed && (n = body.read(buf)) >= 0) out.write(buf, 0, n);
      }
      out.flush();
    } finally {
      up.disconnect();
    }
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
   * Turns mpv per-file properties ({@code http-header-fields} "K: V,K2: V2", {@code user-agent}, {@code referrer})
   * into HTTP request headers.
   */
  static Map<String, String> headersFromMpvProps(Map<String, String> props) {
    Map<String, String> h = new LinkedHashMap<>();
    if (props == null) return h;
    String fields = props.get("http-header-fields");
    if (fields != null) {
      for (String f : fields.split(",(?=\\s*[A-Za-z0-9-]+\\s*:)")) {
        int colon = f.indexOf(':');
        if (colon > 0) h.put(f.substring(0, colon).trim(), f.substring(colon + 1).trim());
      }
    }
    String ua = props.get("user-agent");
    if (ua != null && !ua.isBlank()) h.put("User-Agent", ua);
    String ref = props.get("referrer");
    if (ref != null && !ref.isBlank()) h.put("Referer", ref);
    return h;
  }
}
