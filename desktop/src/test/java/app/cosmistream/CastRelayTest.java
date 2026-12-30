package app.cosmistream;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.GZIPOutputStream;

/**
 * Checks for the cast relay's limits, log redaction and the gzip cap. The desktop app has no test runner:
 * <pre>
 * javac -cp 'desktop/lib/*' -d /tmp/t desktop/src/main/java/app/cosmistream/*.java desktop/src/test/java/app/cosmistream/*.java
 * java -ea -cp '/tmp/t:desktop/lib/*' app.cosmistream.CastRelayTest
 * </pre>
 */
public final class CastRelayTest {
  private static int failures;

  public static void main(String[] args) throws Exception {
    signedPlaylistsOnly();
    internetStreamStaysOutOfTheHomeNetwork();
    redaction();
    gzipCap();
    if (failures > 0) throw new AssertionError(failures + " check(s) failed");
    System.out.println("CastRelayTest: ok");
  }

  private static void check(boolean ok, String what) {
    if (!ok) {
      failures++;
      System.out.println("FAILED: " + what);
    }
  }

  private static void signedPlaylistsOnly() throws Exception {
    List<String> otherSaw = new CopyOnWriteArrayList<>();
    try (Server other = new Server(otherSaw, path -> new String[] {"200", "", "seg"});
        Server home = new Server(new CopyOnWriteArrayList<>(), path -> new String[] {"200", "",
            "#EXTM3U\nseg1.ts\nhttp://127.0.0.2:" + other.port() + "/seg2.ts\n"});
        CastRelay r = CastRelay.start("http://127.0.0.1:" + home.port() + "/v.m3u8", Map.of(), "127.0.0.1", "v.m3u8")) {
      String token = URI.create(r.url()).getPath().split("/")[1];
      String playlist = get(r.url());
      List<String> uris = playlist.lines().filter(l -> l.startsWith("http")).toList();
      check(uris.size() == 2, "playlist rewritten: " + playlist);
      // Loopback addresses on another server are refused even when signed (as before).
      String base = r.url().substring(0, r.url().indexOf(token) + token.length() + 1);
      check(get(uris.get(0)).startsWith("#EXTM3U"), "signed entry on the stream's server is served");
      String forged = base + "_u/" + java.util.Base64.getUrlEncoder().withoutPadding()
          .encodeToString("http://192.168.1.1/admin".getBytes(StandardCharsets.UTF_8)) + "/x";
      check(status(forged).contains("404"), "unsigned address refused");
      check(status(forged.replace("/x", ".AAAAAAAAAAAAAAAAAAAAAA/x")).contains("404"), "wrongly signed address refused");
      check(status(base + "http://192.168.1.1/admin").contains("404"), "absolute address in the path refused");
      check(status(base + "//192.168.1.1/admin").contains("404"), "protocol-relative address refused");
    }
    check(otherSaw.isEmpty(), "nothing reached the other server");
  }

  private static void internetStreamStaysOutOfTheHomeNetwork() throws Exception {
    CastRelay.Lookup real = CastRelay.lookup;
    // "localhost" stands for a server on the internet.
    CastRelay.lookup = host -> host.equals("localhost")
        ? new InetAddress[] {InetAddress.getByName("93.184.216.34")} : InetAddress.getAllByName(host);
    List<String> inside = new CopyOnWriteArrayList<>();
    try (Server home = new Server(inside, path -> new String[] {"200", "", "secret"});
        Server internet = new Server(new CopyOnWriteArrayList<>(), path -> new String[] {"302",
            "http://127.0.0.1:" + home.port() + "/admin", ""});
        CastRelay r = CastRelay.start("http://localhost:" + internet.port() + "/v.mp4",
            Map.of("Cookie", "s=1"), "127.0.0.1", "v.mp4")) {
      check(!get(r.url()).contains("secret"), "redirect into the home network refused");
    } finally {
      CastRelay.lookup = real;
    }
    check(inside.isEmpty(), "nothing reached the home server");
  }

  private static void redaction() {
    for (String line : List.of("Cookie: mac=00%3A1A%3A79%3Aab%3Acd%3Aef", "portal refused 00:1A:79:AB:CD:EF",
        "bad answer {\"access_token\": \"s3cr3t\"}", "MediaBrowser Token=\"s3cr3t\"", "sent Bearer s3cr3ts3cr3t")) {
      String t = DebugLog.redact(line);
      check(!t.contains("s3cr3t") && !t.contains("79%3Aab") && !t.contains("79:AB"), "redacted: " + t);
    }
  }

  private static void gzipCap() throws IOException {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    try (GZIPOutputStream gz = new GZIPOutputStream(o)) {
      gz.write(new byte[100_000]);
    }
    check(AddonMarketplace.gunzipCapped(o.toByteArray(), 100_000).length == 100_000, "gzip up to the limit");
    try {
      AddonMarketplace.gunzipCapped(o.toByteArray(), 99_999);
      check(false, "gzip past the limit refused");
    } catch (IOException expected) {
      // refused
    }
  }

  private static String status(String url) throws IOException {
    URI u = URI.create(url);
    try (Socket s = new Socket(u.getHost(), u.getPort())) {
      s.getOutputStream().write(("GET " + u.getRawPath() + " HTTP/1.1\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
      return new String(s.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1).split("\r\n")[0];
    }
  }

  private static String get(String url) throws IOException {
    URI u = URI.create(url);
    try (Socket s = new Socket(u.getHost(), u.getPort())) {
      s.getOutputStream().write(("GET " + u.getRawPath() + " HTTP/1.1\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
      String all = new String(s.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
      int body = all.indexOf("\r\n\r\n");
      return body < 0 ? "" : all.substring(body + 4);
    }
  }

  private interface Answer {
    /** {status, Location, body} */
    String[] to(String path);
  }

  private static final class Server implements AutoCloseable {
    private final HttpServer http;

    Server(List<String> seen, Answer answer) throws IOException {
      http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
      http.createContext("/", x -> {
        seen.add(x.getRequestURI().getPath());
        String[] a = answer.to(x.getRequestURI().getPath());
        if (!a[1].isEmpty()) x.getResponseHeaders().add("Location", a[1]);
        byte[] b = a[2].getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(Integer.parseInt(a[0]), b.length == 0 ? -1 : b.length);
        if (b.length > 0) x.getResponseBody().write(b);
        x.close();
      });
      http.start();
    }

    int port() {
      return http.getAddress().getPort();
    }

    @Override public void close() {
      http.stop(0);
    }
  }
}
