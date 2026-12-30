package app.cosmistream;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** CloudStream plugins in the marketplace: merging, search and type filters. Run like {@link CastRelayTest}. */
public final class AddonMarketplaceTest {
  private static int failures;

  public static void main(String[] args) throws Exception {
    CloudStreamRepos.Plugin mine = plugin("Alpha", "Alpha TV", 3, "https://a.example/Alpha.cs3", "tr", "My repo", "TvSeries");
    CloudStreamRepos.Plugin older = plugin("ALPHA", "Alpha TV", 2, "https://o.example/Alpha.cs3", "en", "CloudStream", "TvSeries");
    CloudStreamRepos.Plugin archive = plugin("ArchiveProvider", "Internet Archive", 1, "https://o.example/Archive.cs3", "en",
        "CloudStream", "Movie");
    List<AddonMarketplace.Entry> all = AddonMarketplace.cloudStreamEntries(List.of(mine), List.of(older, archive), List.of());
    check(all.size() == 2, "merged by internal name, whatever its case");
    check(all.get(0).cloudStream() == mine && !all.get(0).official(), "the user's repository comes first");
    AddonMarketplace.Entry ia = all.get(1);
    check(ia.official() && ia.logo().equals("https://i.example/128.png"), "official, icon size filled in");
    check(AddonMarketplace.matches(ia, "All", "internet ARCH"), "found by name");
    check(AddonMarketplace.matches(ia, "CloudStream", "archiveprovider"), "found by internal name");
    check(AddonMarketplace.matches(all.get(0), "All", "alpha my repo"), "found by repository");
    check(AddonMarketplace.matches(all.get(0), "Series", "tr cloudstream"), "found by language and kind");
    check(!AddonMarketplace.matches(ia, "Series", "") && AddonMarketplace.matches(ia, "Movies", ""), "type filter");
    check(!AddonMarketplace.matches(ia, "Kodi", "") && !AddonMarketplace.matches(ia, "All", "nothing"), "no false hits");
    AddonMarketplace.Entry stremio = new AddonMarketplace.Entry("https://s.example/manifest.json", "s", "Some add-on", "1", "",
        null, List.of("movie"), List.of("stream"), false, false, false, false);
    check(!AddonMarketplace.matches(stremio, "CloudStream", "") && AddonMarketplace.matches(stremio, "Movies", "some"), "Stremio");
    CloudStreamRepos.Plugin newer = plugin("Alpha", "Alpha TV", 9, "https://a.example/Alpha.cs3", "tr", "My repo", "TvSeries");
    CloudStreamRepos.Plugin other = plugin("Alpha", "Alpha TV", 9, "https://o.example/Alpha.cs3", "en", "CloudStream", "TvSeries");
    check(AddonMarketplace.updateAvailable(newer, mine) && !AddonMarketplace.updateAvailable(mine, mine), "update");
    check(!AddonMarketplace.updateAvailable(other, mine), "no update from another repository");
    sameSource(mine);
    installedPlugins();
    kodiInstallsAtOnce();
    downloadHash();
    if (failures > 0) throw new AssertionError(failures + " check(s) failed");
    System.out.println("AddonMarketplaceTest: ok");
  }

  private static void sameSource(CloudStreamRepos.Plugin mine) {
    for (String url : List.of("https://evil.example", "https://evil.example?x", "https://evil.example/Alpha.cs3",
        "http://a.example/Alpha.cs3", "https://a.example/sub/Alpha.cs3", "https://a.example.evil.example/Alpha.cs3",
        "https://a.example@evil.example/Alpha.cs3", "https://a.example/..%2Fevil/Alpha.cs3", "https://a.example/Other.cs3", "https://a.example/", "https://a.example", "")) {
      // The same repository name as the installed one must not help.
      check(!AddonMarketplace.updateAvailable(plugin("Alpha", "A", 9, url, "tr", "My repo", "Movie"), mine), "other source: " + url);
    }
    check(AddonMarketplace.updateAvailable(plugin("Alpha", "A", 9, "https://A.example:443/Alpha.cs3?v=9", "tr", "Renamed", "Movie"),
        mine), "same file, whatever the repository calls itself");
  }

  /** The lists go through the real {@link CloudStreamRepos#fetchCatalog}, which also appends installed plugins. */
  private static void installedPlugins() throws Exception {
    Path dir = Files.createTempDirectory("market");
    HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    http.createContext("/", x -> {
      // /first lists Beta from another folder, /second from the folder the installed copy came from.
      String path = x.getRequestURI().getPath();
      String folder = path.equals("/first") ? "https://one.example/b/" : "https://two.example/b/";
      byte[] b = ("[{\"internalName\":\"Beta\",\"version\":" + (path.equals("/first") ? 7 : 5) + ",\"url\":\"" + folder
          + "Beta.cs3\"}]").getBytes(StandardCharsets.UTF_8);
      x.sendResponseHeaders(200, b.length);
      x.getResponseBody().write(b);
      x.close();
    });
    http.start();
    try {
      String base = "http://127.0.0.1:" + http.getAddress().getPort();
      CloudStreamRepos.saveRepos(dir, List.of(
          new CloudStreamRepos.Repo(base + "/first", "First", "", 1, List.of(base + "/first"), true),
          new CloudStreamRepos.Repo(base + "/second", "Second", "", 1, List.of(base + "/second"), true)));
      String file = Files.writeString(dir.resolve("x.cs3"), "PK").toString();
      CloudStreamRepos.saveInstalled(dir, List.of(
          plugin("Alpha", "Alpha", 1, "https://o.example/Alpha.cs3", "en", "CloudStream", "Movie").withLocalPath(file),
          plugin("Beta", "Beta", 2, "https://two.example/b/Beta.cs3", "en", "Second", "Movie").withLocalPath(file)));
      List<CloudStreamRepos.Plugin> own = CloudStreamRepos.fetchCatalog(dir);
      check(own.size() == 2 && own.get(0).version() == 5 && own.get(1).internalName().equals("Alpha"), "catalog shape: " + own);
      List<AddonMarketplace.Entry> all = AddonMarketplace.cloudStreamEntries(own,
          List.of(plugin("Alpha", "Alpha", 4, "https://o.example/Alpha.cs3", "en", "CloudStream", "Movie")),
          CloudStreamRepos.loadInstalled(dir));
      check(all.size() == 2, "one entry per name");
      for (AddonMarketplace.Entry e : all) {
        CloudStreamRepos.Plugin installed = CloudStreamRepos.loadInstalled(dir).stream()
            .filter(p -> p.internalName().equals(e.id())).findFirst().orElseThrow();
        check(AddonMarketplace.updateAvailable(e.cloudStream(), installed), "update offered for " + e.id());
      }
    } finally {
      http.stop(0);
    }
  }

  private static void kodiInstallsAtOnce() throws Exception {
    Path dir = Files.createTempDirectory("kodi");
    List<Thread> threads = new ArrayList<>();
    for (int i = 0; i < 12; i++) {
      String id = "plugin.video.t" + i;
      Path zip = dir.resolve(id + "-src.zip");
      try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(zip))) {
        z.putNextEntry(new ZipEntry(id + "/addon.xml"));
        z.write(("<addon id=\"" + id + "\" name=\"T\" version=\"1\"></addon>").getBytes(StandardCharsets.UTF_8));
      }
      threads.add(new Thread(() -> {
        try {
          KodiZipAddons.importZip(dir, zip);
        } catch (Exception e) {
          check(false, "install at once: " + e);
        }
      }));
    }
    threads.forEach(Thread::start);
    for (Thread t : threads) t.join();
    check(KodiZipAddons.loadInstalled(dir).size() == 12, "no add-on lost");
    KodiZipAddons.update(dir, all -> all.stream().map(a -> a.withEnabled(false)).toList());
    check(KodiZipAddons.loadInstalled(dir).stream().noneMatch(KodiZipAddons.KodiZipAddon::enabled), "update");
  }

  private static void downloadHash() throws Exception {
    byte[] cs3 = "PK\003\004 plugin".getBytes(StandardCharsets.UTF_8);
    Path dir = Files.createTempDirectory("hash");
    HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    http.createContext("/", x -> {
      x.sendResponseHeaders(200, cs3.length);
      x.getResponseBody().write(cs3);
      x.close();
    });
    http.start();
    try {
      String url = "http://127.0.0.1:" + http.getAddress().getPort() + "/A.cs3";
      String good = CloudStreamRepos.sha256Hex(cs3);
      for (String hash : new String[] {"", "md5-abc", "sha256-" + good, "sha256-" + good.toUpperCase()}) {
        CloudStreamRepos.downloadPlugin(dir, listed(url, hash));
      }
      for (String hash : new String[] {"sha256-" + "0".repeat(64), "sha256-", "SHA256-" + good.substring(1)}) {
        Path other = Files.createTempDirectory("hash");
        try {
          CloudStreamRepos.downloadPlugin(other, listed(url, hash));
          check(false, "wrong hash refused: " + hash);
        } catch (java.io.IOException expected) {
          check(CloudStreamRepos.loadInstalled(other).isEmpty() && !Files.exists(CloudStreamRepos.pluginsDir(other)),
              "nothing written for " + hash);
        }
      }
    } finally {
      http.stop(0);
    }
  }

  private static CloudStreamRepos.Plugin listed(String url, String hash) {
    return CloudStreamRepos.parsePluginsJson("[{\"internalName\":\"A\",\"url\":\"" + url + "\",\"fileHash\":\"" + hash
        + "\"}]", "r").get(0);
  }

  private static CloudStreamRepos.Plugin plugin(String id, String name, int version, String url, String lang, String repo, String type) {
    return new CloudStreamRepos.Plugin(id, name, "", version, 1, url, "https://i.example/%size%.png", lang, List.of(),
        List.of(type), 1, repo, "");
  }

  private static void check(boolean ok, String what) {
    if (ok) return;
    failures++;
    System.out.println("FAILED: " + what);
  }
}
