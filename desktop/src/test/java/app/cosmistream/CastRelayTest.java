package app.cosmistream;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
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
    signInsStayWithTheirServer();
    mpvHeaders();
    requestLimits();
    updateInPlace();
    updateAssetsAndScripts();
    tvServer();
    lanHosts();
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

  private static void signInsStayWithTheirServer() throws Exception {
    Seen other = new Seen(), home = new Seen();
    CastRelay.Lookup real = CastRelay.lookup;
    // 127.0.0.1 and "localhost" are two origins here; both count as being on the internet, so redirects are checked.
    for (boolean guarded : new boolean[] {false, true}) {
      if (guarded) CastRelay.lookup = host -> new InetAddress[] {InetAddress.getByName("93.184.216.34")};
      try (Server cdn = new Server(other, path -> new String[] {"200", "", "seg"});
          Server origin = new Server(home, path -> path.equals("/v.mp4")
              ? new String[] {"302", "http://localhost:" + cdn.port() + "/moved.mp4", ""} : new String[] {"200", "", "own"});
          CastRelay r = CastRelay.start("http://127.0.0.1:" + origin.port() + "/v.mp4", Map.of("Cookie", "s=1",
              "X-Emby-Authorization", "t", "User-Agent", "ua"), "127.0.0.1", "v.mp4")) {
        other.headers.clear();
        check(get(r.url()).equals("seg"), "redirect followed, guarded=" + guarded);
        check(other.headers.equals(List.of("ua")), "no sign-ins on another server: " + other.headers);
        home.headers.clear();
        check(status(r.url().replace("v.mp4", "a.ts")).contains("404") && home.headers.isEmpty(), "no other paths");
        check(get(r.url()).equals("seg"), "the stream itself again");
        home.headers.clear();
        try (CastRelay d = CastRelay.start("http://127.0.0.1:" + origin.port() + "/d/v.mpd", Map.of("Cookie", "s=1",
            "X-Emby-Authorization", "t", "User-Agent", "ua"), "127.0.0.1", "v.mpd")) {
          check(status(d.url().replace("v.mpd", "../secret")).contains("404"), "DASH stays in its folder");
          check(status(d.url().replace("v.mpd", "%2e%2e/secret")).contains("404"), "also when encoded");
          home.headers.clear();
          check(get(d.url().replace("v.mpd", "a.m4s")).equals("own") && home.headers.equals(List.of("s=1", "t", "ua")),
              "sign-ins on the stream's own server: " + home.headers);
        }
      } finally {
        CastRelay.lookup = real;
      }
    }
  }

  private static void mpvHeaders() {
    Map<String, String> h = TvServer.headersOf(Map.of("http-header-fields",
        "Origin: https://a\nCookie: a=1, b: 2\nAccept: x,y\n\nbroken\nBad name: 1\nEmpty:\n", "referrer", "r\r\nX: 1"));
    check(h.equals(Map.of("Origin", "https://a", "Cookie", "a=1, b: 2", "Accept", "x,y")), "one header per line: " + h);
    h = CastRelay.headersFromMpvProps(Map.of("http-header-fields",
        "X-Emby-Token: t,Authorization: MediaBrowser Token=\"t\",Accept: text/html,application/xml"));
    check(h.size() == 3 && h.get("Accept").equals("text/html,application/xml"), "comma list: " + h);
  }

  private static void requestLimits() throws Exception {
    Path file = Files.createTempFile("relay", ".mp4");
    Files.writeString(file, "data");
    CastRelay r = CastRelay.start(file.toString(), Map.of(), "127.0.0.1", "v.mp4");
    URI u = URI.create(r.url());
    try (Socket s = new Socket(u.getHost(), u.getPort())) {
      s.setSoTimeout(10_000);
      s.getOutputStream().write("a".repeat(70_000).getBytes(StandardCharsets.ISO_8859_1));
      check(closedByServer(s), "endless request line refused");
    }
    try (Socket s = new Socket(u.getHost(), u.getPort())) {
      s.setSoTimeout(10_000);
      s.getOutputStream().write(("GET / HTTP/1.1\r\n" + "a: b\r\n".repeat(200)).getBytes(StandardCharsets.ISO_8859_1));
      check(closedByServer(s), "too many headers refused");
    }
    check(get(r.url()).equals("data"), "still serving");
    List<Socket> idle = new ArrayList<>();
    try {
      for (int i = 0; i < 40; i++) idle.add(new Socket(u.getHost(), u.getPort()));
      Socket last = idle.get(39);
      last.setSoTimeout(5_000);
      check(closedByServer(last), "connections are capped");
      r.close();
      Socket first = idle.get(0);
      first.setSoTimeout(5_000);
      check(closedByServer(first), "close() ends open connections");
    } finally {
      for (Socket s : idle) s.close();
      r.close();
      Files.delete(file);
    }
  }

  private static boolean closedByServer(Socket s) {
    try {
      return s.getInputStream().read() < 0;
    } catch (java.net.SocketTimeoutException e) {
      return false;
    } catch (IOException reset) {
      return true;
    }
  }

  private static void updateInPlace() throws Exception {
    Path dir = Files.createTempDirectory("update");
    Path old = Files.writeString(dir.resolve("cosmistream"), "old"); // a renamed AppImage
    Files.setPosixFilePermissions(old, PosixFilePermissions.fromString("rwxr-x---"));
    Path tmp = Files.createTempFile(dir, "new", ".part");
    AutoUpdateClient.keepPermissions(tmp, old, true);
    check(PosixFilePermissions.toString(Files.getPosixFilePermissions(tmp)).equals("rwxr-x---"), "permissions kept");
    AutoUpdateClient.keepPermissions(tmp, dir.resolve("missing"), true);
    check(Files.isExecutable(tmp), "a new AppImage is executable");
    check(AutoUpdateClient.relaunchCommand(AutoUpdateClient.PackageMode.APPIMAGE, old).equals(List.of(old.toString())),
        "renamed AppImage relaunched");

    // The tarball update script: a good update, then one whose copy fails.
    Path target = dir.resolve("app"), pack = dir.resolve("CosmiStream-9/");
    for (Path p : List.of(target.resolve("lib"), target.resolve("bin"), target.resolve("share"), pack.resolve("lib"),
        pack.resolve("bin"), pack.resolve("share"))) Files.createDirectories(p);
    Files.writeString(target.resolve("lib/cosmistream-desktop.jar"), "old");
    Files.writeString(pack.resolve("lib/cosmistream-desktop.jar"), "new");
    Files.writeString(pack.resolve("bin/cosmistream"), "#!/bin/sh\n").toFile().setExecutable(true);
    Path tar = dir.resolve("u.tar.gz");
    check(new ProcessBuilder("tar", "-czf", tar.toString(), "-C", dir.toString(), "CosmiStream-9").start().waitFor() == 0, "tar");
    Path script = dir.resolve("install.sh");
    Files.writeString(script, AutoUpdateClient.unixInstallScript(AutoUpdateClient.PackageMode.UNIX_PORTABLE, tar, target,
        999_999_999L));
    ProcessBuilder sh = new ProcessBuilder("/bin/sh", script.toString());
    sh.environment().put("TMPDIR", dir.toString());
    check(sh.start().waitFor() == 0, "script ran");
    check(Files.exists(dir.resolve("cosmistream-update.log")), "log next to the download");
    check(Files.readString(target.resolve("lib/cosmistream-desktop.jar")).equals("new")
        && !Files.exists(target.resolve("lib.old")), "lib replaced");
  }

  private static void updateAssetsAndScripts() {
    String base = "https://codefloe.com" + AutoUpdateClient.RELEASE_DOWNLOAD_PATH + "v9/";
    Map<String, Object> swapped = Map.of("name", "x.AppImage", "browser_download_url", base + "other.flatpak");
    Map<String, Object> renamed = Map.of("name", "x.AppImage", "browser_download_url", base + "other.AppImage");
    Map<String, Object> real = Map.of("name", "c.AppImage", "browser_download_url", base + "c.AppImage");
    String[] a = AutoUpdateClient.findAssetByExtension(Map.of("assets", List.of(swapped, renamed, real)), ".AppImage");
    check(a != null && a[0].equals("c.AppImage"), "only an asset whose name is its file's");
    check(AutoUpdateClient.psQuote("O\u2019Brien's").equals("'O\u2019\u2019Brien''s'"), "PowerShell quotes");
  }

  private static void tvServer() throws Exception {
    check(TvServer.mayPair(null) && TvServer.mayPair("null") && TvServer.mayPair("file://") && TvServer.mayPair("app://x")
        && TvServer.mayPair("http://127.0.0.1:8081"), "TV apps may pair");
    check(!TvServer.mayPair("http://evil.example") && !TvServer.mayPair("https://127.0.0.1.evil.example")
        && !TvServer.mayPair("HTTP://192.168.1.5:8000"), "web pages may not");

    TvServer.PinGuard guard = new TvServer.PinGuard();
    long now = 1;
    int tries = 0;
    // A patient guesser, a new address every time, for a day.
    for (long end = now + 24 * 3_600_000L; now < end; now += 1000) {
      if (guard.take("a" + tries, now)) tries++;
    }
    check(tries < 150, "tries in a day: " + tries);
    int after = 0;
    now += 3 * 3_600_000L; // a pause earns a few tries, not thirty
    for (int i = 0; i < 100; i++) if (guard.take("b" + i, now + i)) after++;
    check(after <= 2, "tries after a pause: " + after);

    // Repeats of a start never start anything.
    TvServer tv = TvServer.start(0, "123456", new TvServer.Devices(null), List::of);
    try {
      var reserve = TvServer.class.getDeclaredMethod("route", String.class, InetAddress.class, String.class);
      reserve.setAccessible(true);
      Object answer = reserve.invoke(tv, "/api/torrent?infoHash=" + "a".repeat(40) + "&job=0011", InetAddress.getLoopbackAddress(), null);
      check(answer.toString().contains("404") && answer.toString().contains("gone=true"), "unknown job: " + answer);
      answer = reserve.invoke(tv, "/api/stop?stream=1", InetAddress.getLoopbackAddress(), null);
      check(answer.toString().contains("200"), "stop: " + answer);
      repeatsStartNothing(tv);
      // A stream nobody asks for any more is closed.
      CastRelay.Lookup real = CastRelay.lookup;
      CastRelay.lookup = host -> new InetAddress[] {InetAddress.getByName("93.184.216.34")};
      try {
        answer = reserve.invoke(tv, "/api/relay?url=http://localhost:1/v.mp4", InetAddress.getLoopbackAddress(), null);
      } finally {
        CastRelay.lookup = real;
      }
      URI u = URI.create((String) ((Map<?, ?>) ((TvServer.Answer) answer).body()).get("url"));
      tv.watch(System.currentTimeMillis() + TvServer.IDLE_MS / 2);
      new Socket(u.getHost(), u.getPort()).close(); // still there
      tv.watch(System.currentTimeMillis() + TvServer.IDLE_MS * 2);
      try {
        new Socket(u.getHost(), u.getPort()).close();
        check(false, "idle stream stopped");
      } catch (java.net.ConnectException closed) {
        // stopped
      }
    } finally {
      tv.stop();
    }
  }

  private static void repeatsStartNothing(TvServer tv) throws Exception {
    java.util.concurrent.atomic.AtomicInteger starts = new java.util.concurrent.atomic.AtomicInteger();
    TvServer.StartFn slow = (mine, progress) -> {
      starts.incrementAndGet();
      try { Thread.sleep(3500); } catch (InterruptedException e) { throw new IOException(e); }
      return Map.of("url", "a", "stream", mine);
    };
    TvServer.StartFn quick = (mine, progress) -> {
      starts.incrementAndGet();
      return Map.of("url", "b", "stream", mine);
    };
    Map<?, ?> pending = (Map<?, ?>) tv.pollJob("a", null, slow).body();
    check(Boolean.TRUE.equals(pending.get("pending")) && pending.get("job") != null, "pending: " + pending);
    TvServer.Answer b = tv.pollJob("b", null, quick);
    check(tv.pollJob("a", (String) pending.get("job"), slow).status() == 404, "a superseded job is gone");
    check(tv.pollJob("a", null, slow).status() == 404, "nor does an old TV's repeat start it again");
    check(tv.pollJob("b", null, quick).body().equals(b.body()) && starts.get() == 2, "the same stream again: " + starts);
    tv.pollJob("c", null, quick);
    check(tv.pollJob("b", null, quick).status() == 200 && starts.get() == 4, "chosen again later: started again " + starts);
  }

  private static void lanHosts() {
    for (String h : List.of("localhost", "nas", "server.local", "box.lan", "pi.home.arpa", "127.0.0.1", "10.1.2.3",
        "172.20.0.5", "192.168.1.10", "169.254.1.1", "100.64.0.9", "[::1]", "[fe80::1%25eth0]", "fd12::1",
        "[::ffff:192.168.1.1]")) {
      check(JellyfinClient.isLikelyLanHost(h), "on the home network: " + h);
    }
    for (String h : List.of("example.com", "10.example.com", "192.168.1.1.nip.io", "127.attacker.net", "8.8.8.8",
        "172.32.0.1", "100.128.0.1", "[2001:4860:4860::8888]", "2001:4860:4860::8888", "[::ffff:8.8.8.8]",
        "[64:ff9b::808:808]", "134744072", "0x08080808", "")) {
      check(!JellyfinClient.isLikelyLanHost(h), "not on the home network: " + h);
    }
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

  private static final class Seen extends CopyOnWriteArrayList<String> {
    final List<String> headers = new CopyOnWriteArrayList<>();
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
        if (seen instanceof Seen s) {
          for (String h : List.of("Cookie", "X-Emby-Authorization", "User-Agent")) {
            String v = x.getRequestHeaders().getFirst(h);
            if (v != null) s.headers.add(v);
          }
        }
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
