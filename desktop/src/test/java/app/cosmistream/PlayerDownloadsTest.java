package app.cosmistream;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** The player's HDR, "Download video" and "Download subtitles". Run: java -cp ... app.cosmistream.PlayerDownloadsTest */
public final class PlayerDownloadsTest {
  private static int failed;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "ok   " : "FAIL ") + what);
    if (!ok) failed++;
  }

  private static Map<String, String> hdr(String policy, boolean hinted) {
    Map<String, String> m = new HashMap<>();
    for (String[] p : PlayerOverlay.hdrProperties(policy, hinted, false)) m.put(p[0], p[1]);
    return m;
  }

  public static void main(String[] args) throws Exception {
    // Every choice sets the same properties, so none of the one before is left.
    for (String p : PlayerOverlay.HDR_POLICIES) check(hdr(p, false).keySet().equals(hdr("AUTO", false).keySet()), p + " sets everything");
    check(hdr("AUTO", false).get("target-colorspace-hint").equals("auto"), "Auto asks the display");
    check(hdr("AUTO", true).get("target-colorspace-hint").equals("yes"), "Auto keeps the Wayland hint");
    check(hdr("FORCE_SDR", true).get("target-colorspace-hint").equals("no"), "Off never hints HDR");
    check(hdr("FORCE_SDR", true).get("target-trc").equals("bt.1886"), "Off targets SDR");
    check(hdr("PASSTHROUGH", false).get("target-prim").equals("auto"), "Always on leaves the colours alone");

    check(PlayerOverlay.isPlaylistUrl("https://a.b/x/index.M3U8?t=1"), "HLS is a playlist");
    check(!PlayerOverlay.isPlaylistUrl("https://a.b/x.mkv?next=a.m3u8"), "a file with m3u8 in its query is not");

    check(TorrentStreamer.trackersOf("magnet:?xt=urn:btih:00&dn=a&tr=udp%3A%2F%2Fa%3A1&tr.1=http%3A%2F%2Fb%2Fc")
        .equals(List.of("udp://a:1", "http://b/c")), "trackers of a magnet link");

    check(HdrBadge.kindOf(Map.of("gamma", "bt.1886"), false) == null, "SDR has no badge");
    check(HdrBadge.kindOf(Map.of("gamma", "pq"), false) == HdrBadge.Kind.HDR10, "HDR10");
    check(HdrBadge.kindOf(Map.of("gamma", "pq", "scene-avg", 120.5), false) == HdrBadge.Kind.HDR10_PLUS, "HDR10+");
    check(HdrBadge.kindOf(Map.of("gamma", "hlg"), false) == HdrBadge.Kind.HLG, "HLG");
    check(HdrBadge.kindOf(Map.of("gamma", "pq"), true) == HdrBadge.Kind.DOLBY_VISION, "Dolby Vision");
    check(KodiRuntime.isLocalAddress("http://127.0.0.1:5000/v") && !KodiRuntime.isLocalAddress("http://localhost.evil.com/"), "local addresses");
    check(Downloads.isPlaylist("application/vnd.apple.mpegurl") && !Downloads.isPlaylist("video/mp4"), "playlists by type");

    Path dir = Files.createTempDirectory("cosmistream-player-downloads");
    AtomicReference<String> referer = new AtomicReference<>();
    HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    srv.createContext("/", x -> {
      referer.set(x.getRequestHeaders().getFirst("Referer"));
      String path = x.getRequestURI().getPath();
      byte[] body = switch (path) {
        case "/vtt" -> "WEBVTT\n\n00:01.000 --> 00:02.000\nhi".getBytes(StandardCharsets.UTF_8);
        case "/page" -> "<!DOCTYPE html><p>limit".getBytes(StandardCharsets.UTF_8);
        case "/film.mkv" -> new byte[5000];
        default -> ("1\n00:00:01,000 --> 00:00:02,000\n" + path).getBytes(StandardCharsets.UTF_8);
      };
      x.sendResponseHeaders(200, body.length);
      x.getResponseBody().write(body);
      x.close();
    });
    srv.start();
    try {
      String base = "http://127.0.0.1:" + srv.getAddress().getPort();
      Path a = SubtitleFiles.save(base + "/a", Map.of(), dir, "Film/..: S01E02.tur");
      check(a.getParent().equals(dir) && a.toString().endsWith(".tur.srt"), "saved as .srt inside the folder: " + a.getFileName());
      check(SubtitleFiles.save(base + "/a", Map.of(), dir, "Film/..: S01E02.tur").equals(a), "the same one isn't saved twice");
      Path b = SubtitleFiles.save(base + "/b", Map.of(), dir, "Film/..: S01E02.tur");
      check(!b.equals(a) && Files.readString(a).endsWith("/a"), "another one doesn't replace it: " + b.getFileName());
      check(SubtitleFiles.save(base + "/vtt", Map.of(), dir, "v").toString().endsWith(".vtt"), "WebVTT by its content");
      boolean refused = false;
      try { SubtitleFiles.save(base + "/page", Map.of(), dir, "p"); } catch (java.io.IOException e) { refused = true; }
      check(refused, "a web page is refused");

      // A stream's headers reach the server and survive a restart.
      Path conf = Files.createTempDirectory("cosmistream-player-downloads-conf");
      Downloads d = new Downloads(conf, () -> dir, () -> false, null);
      Downloads.Item it = d.addHttp("Film", null, "Add-on", null, base + "/film.mkv", Map.of("Referer", "https://site.example/"));
      for (int i = 0; i < 100 && it.state != Downloads.State.COMPLETED; i++) Thread.sleep(50);
      check(it.state == Downloads.State.COMPLETED && "https://site.example/".equals(referer.get()), "downloaded with its Referer: " + it.state + " " + it.error);

      // A torrent that is playing waits for the player to close.
      Downloads.Item t = d.addTorrent("Film", null, "Torrent", null, "0123456789abcdef0123456789abcdef01234567", List.of(), 0, false);
      Thread.sleep(300);
      check(t.state == Downloads.State.QUEUED && t.note != null, "the torrent waits");
      Thread.sleep(1500);
      Downloads again = new Downloads(conf, () -> dir, () -> false, null);
      check(again.items().size() == 2 && again.items().stream().anyMatch(i -> i.headers.containsKey("Referer")), "the list is kept, with headers");
    } finally {
      srv.stop(0);
    }
    System.out.println(failed == 0 ? "All passed" : failed + " failed");
    System.exit(failed == 0 ? 0 : 1);
  }
}
