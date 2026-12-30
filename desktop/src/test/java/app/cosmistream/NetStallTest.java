package app.cosmistream;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Stalled and dropped connections, against loopback sockets. Run like {@link CastRelayTest}. */
public final class NetStallTest {
  private static int failures;

  private interface Handler {
    void answer(int connection, String head, OutputStream out) throws Exception;
  }

  public static void main(String[] args) throws Exception {
    stalledBody();
    recording();
    byteRangesAndAudio();
    partFiles();
    redirects();
    plainPassword();
    if (failures > 0) throw new AssertionError(failures + " check(s) failed");
    System.out.println("NetStallTest: ok");
  }

  private static void stalledBody() throws Exception {
    try (ServerSocket server = serve((n, head, out) -> {
      send(out, "HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\nhalf");
      Thread.sleep(20_000);
    })) {
      long start = System.currentTimeMillis();
      try {
        HttpBodies.bytes(HttpClient.newHttpClient(), HttpRequest.newBuilder(URI.create(url(server))).build(), 1000,
            Duration.ofSeconds(1));
        check(false, "a stalled body must fail");
      } catch (IOException e) {
        check(System.currentTimeMillis() - start < 5000, "in time");
      }
    }
    try (ServerSocket server = serve((n, head, out) -> send(out, "HTTP/1.1 200 OK\r\nContent-Length: 8\r\n\r\n12345678"))) {
      HttpRequest req = HttpRequest.newBuilder(URI.create(url(server))).build();
      try {
        HttpBodies.bytes(HttpClient.newHttpClient(), req, 4, Duration.ofSeconds(5));
        check(false, "over the cap must fail");
      } catch (HttpBodies.TooLarge e) {
        // expected
      }
    }
  }

  /** First connection goes silent, the second is cut mid-body, later ones deliver: all of it ends up in one file. */
  private static void recording() throws Exception {
    Recorder.stallMs = 700;
    try (ServerSocket server = serve((n, head, out) -> {
      String part = "part" + n + "....";
      send(out, "HTTP/1.1 200 OK\r\nContent-Length: " + (n <= 2 ? 1000 : part.length()) + "\r\n\r\n" + part);
      if (n == 1) Thread.sleep(20_000);
    })) {
      Path dir = Files.createTempDirectory("rec");
      long stop = System.currentTimeMillis() + 8000;
      Recorder.Job job = Recorder.start("T", () -> url(server), Map.of(), dir, System.currentTimeMillis(), stop, null);
      job.thread.join(20_000);
      check(job.state == Recorder.State.DONE, "done at the stop time: " + job.state + " " + job.error);
      String got = Files.readString(job.file);
      check(got.startsWith("part1....part2....part3...."), "reconnected and appended: " + got);
    }
  }

  private static void byteRangesAndAudio() {
    List<Recorder.Segment> s = Recorder.segments("http://h/a.m3u8",
        "#EXTM3U\n#EXT-X-MAP:URI=\"m.mp4\",BYTERANGE=\"10@0\"\n#EXT-X-BYTERANGE:100@10\nm.mp4\n#EXT-X-BYTERANGE:50\nm.mp4\n");
    check(s.get(0).range().equals(new Recorder.Range(100, 10)), "first range");
    check(s.get(1).range().equals(new Recorder.Range(50, 110)), "a range without @ follows on");
    check(s.get(1).mapRange().equals(new Recorder.Range(10, 0)), "init range");
    String audio = "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"en\",URI=\"en.m3u8\"\n";
    String separate = "#EXT-X-STREAM-INF:BANDWIDTH=900,RESOLUTION=1x1,AUDIO=\"a\"\nhi.m3u8\n";
    String muxed = "#EXT-X-STREAM-INF:BANDWIDTH=100,RESOLUTION=1x1\nlo.m3u8\n";
    check(Recorder.bestVariant("http://h/m.m3u8", audio + separate + muxed).endsWith("/lo.m3u8"), "the variant with sound");
    try {
      Recorder.bestVariant("http://h/m.m3u8", audio + separate);
      check(false, "separate audio only is refused");
    } catch (IllegalStateException expected) {
      // the existing error path
    }
    check(Recorder.bestVariant("http://h/m.m3u8", audio.replace(",URI=\"en.m3u8\"", "") + separate).endsWith("/hi.m3u8"),
        "a muxed rendition is fine");
  }

  private static void partFiles() throws Exception {
    Path dir = Files.createTempDirectory("part");
    long at = System.currentTimeMillis() + 100_000;
    Path a = Recorder.partFile(new Recorder.Job("T", dir, at, at));
    Files.writeString(a, "kept");
    Path b = Recorder.partFile(new Recorder.Job("T", dir, at, at));
    check(!a.equals(b) && b.toString().endsWith(" (2).part") && Files.readString(a).equals("kept"), "no overwrite");
  }

  private static void redirects() throws Exception {
    String[] seen = {""};
    try (ServerSocket other = serve((n, head, out) -> {
      seen[0] = head;
      send(out, "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n");
    }); ServerSocket first = serve((n, head, out) ->
        send(out, "HTTP/1.1 302 Found\r\nLocation: " + url(other) + "\r\nContent-Length: 0\r\n\r\n"))) {
      SniBypass.fetch(url(first), Map.of("Cookie", "c=1", "Authorization", "x", "Referer", "http://r/", "X-Keep", "1"),
          null, 100, 2000);
      String h = seen[0].toLowerCase(java.util.Locale.ROOT);
      check(h.contains("x-keep") && !h.contains("cookie") && !h.contains("authorization") && !h.contains("referer"), h);
    }
  }

  private static void plainPassword() throws Exception {
    StringBuilder got = new StringBuilder();
    try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
      Thread t = new Thread(() -> {
        try (Socket s = server.accept()) {
          BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
          got.append(in.readLine());
          send(s.getOutputStream(), "{\"TLS\":{\"startTLS\":\"false\"}}\r\n");
          for (String line; (line = in.readLine()) != null; ) got.append(line);
        } catch (IOException ignored) {
          // closed by the client
        }
      });
      t.start();
      java.util.concurrent.CompletableFuture<String> end = new java.util.concurrent.CompletableFuture<>();
      new WatchTogetherClient("127.0.0.1:" + server.getLocalPort(), "r", "u", "secret", null,
          new WatchTogetherClient.Listener() {
            @Override public void onConnected(String room, String username, List<String> members) {}
            @Override public void onMembersChanged(List<String> members) {}
            @Override public void onRemoteState(double p, boolean paused, boolean doSeek, String setBy) {}
            @Override public void onNotice(String message) {}
            @Override public void onDisconnected(String reason) { end.complete(reason); }
          }).connectAsync();
      check(end.get(10, java.util.concurrent.TimeUnit.SECONDS).contains("TLS"), "fails with the TLS message");
      t.join(5000);
      check(!got.toString().contains("Hello") && !got.toString().contains("password"), "nothing sent: " + got);
    }
  }

  // ---- helpers ----

  private static ServerSocket serve(Handler h) throws IOException {
    ServerSocket server = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
    Thread accept = new Thread(() -> {
      for (int n = 1; !server.isClosed(); n++) {
        try {
          Socket s = server.accept();
          int connection = n;
          Thread t = new Thread(() -> {
            try (s) {
              BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
              StringBuilder head = new StringBuilder();
              for (String line; (line = in.readLine()) != null && !line.isEmpty(); ) head.append(line).append('\n');
              h.answer(connection, head.toString(), s.getOutputStream());
            } catch (Exception ignored) {
              // the client went away
            }
          });
          t.setDaemon(true);
          t.start();
        } catch (IOException closed) {
          return;
        }
      }
    });
    accept.setDaemon(true);
    accept.start();
    return server;
  }

  private static void send(OutputStream out, String s) throws IOException {
    out.write(s.getBytes(StandardCharsets.ISO_8859_1));
    out.flush();
  }

  private static String url(ServerSocket s) {
    return "http://127.0.0.1:" + s.getLocalPort() + "/x";
  }

  private static void check(boolean ok, String what) {
    if (ok) return;
    failures++;
    System.out.println("FAILED: " + what);
  }
}
