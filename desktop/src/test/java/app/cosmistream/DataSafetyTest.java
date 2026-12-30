package app.cosmistream;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Backups and restore, a key that can't be opened, local folders, downloads and the other file-handling guards. Run
 * like {@link CastRelayTest}, with a throwaway -Duser.home.
 */
public final class DataSafetyTest {
  private static int failures;

  public static void main(String[] args) throws Exception {
    Path tmp = Files.createTempDirectory("cosmi-safety");
    backups(tmp);
    damagedKey(tmp);
    localFolders(tmp);
    downloads(tmp);
    other(tmp);
    if (failures > 0) throw new AssertionError(failures + " check(s) failed");
    System.out.println("DataSafetyTest: ok");
    System.exit(0);
  }

  private static void backups(Path tmp) throws Exception {
    Path dir = Files.createDirectories(tmp.resolve("config"));
    write(dir, "download.folder=/home/x/\\u0130ndir\nplayer.external=Custom command\nplayer.externalCmd=myplayer %u\n"
        + "player.engine=external\niptv.m3u=http://h/get.php?username=u&password=p\nlivetv.epg.url=http://h/xmltv?u=1\n"
        + "iptv.m3u.url2=http://h/2\nui.language=tr\nui.name=\\u015eule\n");
    String plain = BackupManager.createBackupJson(dir, "Default", "x");
    check(!plain.contains("iptv.m3u") && !plain.contains("livetv.epg.url") && !plain.contains("get.php"), "no addresses in clear");
    check(plain.contains("ui.language=tr"), "other settings are exported");
    Path sealed = BackupManager.exportToFile(dir, tmp.resolve("e.json"), "Default", "x", "password123");
    String open = Json.write(BackupManager.read(sealed, "password123"));
    check(open.contains("iptv.m3u=") && open.contains("get.php"), "encrypted backups keep the addresses");

    BackupManager.restoreBackup(dir, Json.obj(Json.parse(plain)), Set.of());
    Properties p = read(dir);
    check("/home/x/\u0130ndir".equals(p.getProperty("download.folder")), "download folder kept: " + p.getProperty("download.folder"));
    check("myplayer %u".equals(p.getProperty("player.externalCmd")), "player command kept");
    check("Custom command".equals(p.getProperty("player.external")) && "external".equals(p.getProperty("player.engine")), "player kept");
    check(p.getProperty("iptv.m3u", "").contains("password=p"), "playlist address kept");
    check("\u015eule".equals(p.getProperty("ui.name")), "non-Latin text survives: " + p.getProperty("ui.name"));

    // Another device's backup: its commands stay out, an older one's address comes in.
    write(dir, "download.folder=/mine\n");
    BackupManager.restoreBackup(dir, Json.obj(Json.parse("{\"desktopFiles\":{\"playback.properties\":"
        + "\"download.folder=/theirs\\nplayer.externalCmd=rm\\niptv.m3u=http://old\\n\"}}")), Set.of());
    p = read(dir);
    check("/mine".equals(p.getProperty("download.folder")) && p.getProperty("player.externalCmd") == null, "foreign commands");
    check("http://old".equals(p.getProperty("iptv.m3u")), "old backups restore their address");
  }

  private static void damagedKey(Path tmp) throws Exception {
    Path dir = Files.createDirectories(tmp.resolve("keys"));
    class Fake implements Keychain {
      byte[] key;
      boolean damaged = true;
      int discarded;
      @Override public byte[] load(boolean ask) throws IOException {
        if (damaged) throw new DamagedKeyException("damaged");
        return key;
      }
      @Override public void save(byte[] k) { key = k.clone(); }
      @Override public void discard() { damaged = false; discarded++; }
    }
    Fake chain = new Fake();
    Files.writeString(dir.resolve("secrets.id"), "0011223344556677");
    check(SecretStore.open(dir, chain) == SecretStore.State.LOCKED && chain.discarded == 0, "kept while files depend on it");
    SecretStore.startOver(dir);
    check(SecretStore.open(dir, chain) == SecretStore.State.READY && chain.discarded == 1, "new key after starting over");
    Files.delete(dir.resolve("secrets.id"));
    chain.damaged = true;
    Files.writeString(dir.resolve("addons.txt"), "cosmistream-encrypted 1 abc:def\n");
    check(SecretStore.open(dir, chain) != SecretStore.State.READY && chain.discarded == 1, "kept for an encrypted file");
    SecretStore.open(Files.createDirectories(tmp.resolve("nokey")), null); // leave the store plain
  }

  private static void localFolders(Path tmp) throws Exception {
    Path real = Files.createDirectories(tmp.resolve("disk/films"));
    Files.writeString(real.resolve("a.mkv"), "x");
    Files.createDirectories(real.resolve("sub"));
    Files.writeString(real.resolve("sub/b.mp4"), "x");
    Files.createSymbolicLink(real.resolve("sub/loop"), real);
    Path locked = Files.createDirectories(real.resolve("lost+found"));
    Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"));
    Path link = Files.createSymbolicLink(tmp.resolve("linked"), real);
    try {
      List<Path> got = LocalMedia.expand(List.of(link), false);
      check(got.equals(List.of(link.resolve("a.mkv"), link.resolve("sub/b.mp4"))), "linked folder: " + got);
    } finally {
      Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
    }
  }

  private static void downloads(Path tmp) throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    AtomicInteger hits = new AtomicInteger();
    byte[] newFile = "N".repeat(300).getBytes(StandardCharsets.US_ASCII);
    server.createContext("/changed.mkv", x -> {
      int n = hits.incrementAndGet();
      if (n == 1) { // drops half way
        x.sendResponseHeaders(200, 200);
        x.getResponseBody().write("O".repeat(100).getBytes(StandardCharsets.US_ASCII));
        x.getResponseBody().flush();
      } else if (x.getRequestHeaders().getFirst("Range") != null) {
        x.getResponseHeaders().set("Content-Range", "bytes 100-299/300");
        x.sendResponseHeaders(206, 200);
        x.getResponseBody().write(newFile, 100, 200);
      } else {
        x.sendResponseHeaders(200, 300);
        x.getResponseBody().write(newFile);
      }
      x.close();
    });
    server.createContext("/page.mkv", x -> {
      x.getResponseHeaders().set("Content-Type", "text/html");
      byte[] html = "<!doctype html><p>expired".getBytes(StandardCharsets.US_ASCII);
      x.sendResponseHeaders(200, html.length);
      x.getResponseBody().write(html);
      x.close();
    });
    server.start();
    Path out = Files.createDirectories(tmp.resolve("dl"));
    Downloads d = new Downloads(Files.createDirectories(tmp.resolve("dlcfg")), () -> out, () -> false, null);
    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    Downloads.Item changed = d.addHttp("changed", null, "t", null, base + "/changed.mkv");
    Downloads.Item page = d.addHttp("page", null, "t", null, base + "/page.mkv");
    for (int i = 0; i < 600 && (changed.state.active() || page.state.active()); i++) Thread.sleep(100);
    check(changed.state == Downloads.State.COMPLETED
        && java.util.Arrays.equals(Files.readAllBytes(Path.of(changed.path)), newFile), "changed file starts over: " + changed.state);
    check(page.state == Downloads.State.FAILED && !Files.exists(out.resolve("page.mkv")), "web page refused: " + page.state);
    server.stop(0);
    check(!Downloads.isWebPage("text/html", new java.io.BufferedInputStream(new ByteArrayInputStream(new byte[] {0x1a, 0x45}))),
        "mislabelled video accepted");
  }

  private static void other(Path tmp) throws Exception {
    check(JellyfinUi.isDocumentName("a.EPUB") && JellyfinUi.isDocumentName("b.m4b"), "documents");
    check(!JellyfinUi.isDocumentName("x.bat") && !JellyfinUi.isDocumentName("x.pdf.exe") && !JellyfinUi.isDocumentName("pdf"),
        "programs");
    Path f = tmp.resolve("b.json");
    check(FilePicker.freeName(f).equals(f), "free name");
    Files.writeString(f, "x");
    check(FilePicker.freeName(f).equals(tmp.resolve("b (2).json")), "no overwrite");
    check(FilePicker.withExtension("b", new String[] {"json"}).equals("b.json"), "extension");

    AnimeTracking anime = new AnimeTracking(Files.createDirectories(tmp.resolve("anime")));
    String link = "cosmistream://anilist#access_token=abc";
    check(refused(anime, link), "nothing pending");
    anime.anilistSignInUrl();
    anime.cancelAnilistSignIn();
    check(refused(anime, link), "cancelled");
  }

  private static boolean refused(AnimeTracking anime, String link) {
    try {
      anime.handleCallback(link);
      return false;
    } catch (IOException e) {
      return e.getMessage().startsWith("Start the AniList");
    }
  }

  private static void write(Path dir, String settings) throws IOException {
    Properties p = new Properties();
    p.load(new java.io.StringReader(settings));
    try (var o = Files.newOutputStream(dir.resolve("playback.properties"))) {
      p.store(o, null);
    }
  }

  private static Properties read(Path dir) throws IOException {
    Properties p = new Properties();
    try (var in = Files.newInputStream(dir.resolve("playback.properties"))) {
      p.load(in);
    }
    return p;
  }

  private static void check(boolean ok, String what) {
    if (ok) return;
    failures++;
    System.out.println("FAILED: " + what);
  }
}
