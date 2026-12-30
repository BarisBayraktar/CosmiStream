package app.cosmistream;

import app.cosmistream.LastSource.Candidate;
import app.cosmistream.LastSource.Choice;

import java.util.List;
import java.util.Set;

/** Resuming with the source used last time: what is remembered, and which listed source it picks. */
public final class LastSourceTest {
  private static int failures;

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  private static final String HASH = "a".repeat(40), OTHER = "b".repeat(40);

  private static Candidate torrent(String addon, String hash, int idx, String binge, String res, String... langs) {
    return new Candidate(addon, LastSource.torrentIdentity(hash, idx), LastSource.bingeKey(binge), res, Set.of(langs));
  }

  public static void main(String[] args) {
    // Identity of a link source: the add-on's words, not the address or what changes between fetches.
    String a = LastSource.textIdentity("[RD+] Addon 1080p", "Film.2020.WEB 👤 12 💾 4 GB https://x/y?token=SECRET1");
    String b = LastSource.textIdentity("[RD+]  addon 1080p", "Film.2020.WEB 👤 99 💾 4 GB https://x/y?token=SECRET2");
    check("same release, new link and peers", a.equals(b));
    check("another size is another source", !a.equals(LastSource.textIdentity("[RD+] Addon 1080p", "Film.2020.WEB 💾 9 GB")));

    Candidate used = torrent("Torrentio", HASH, 3, "torrentio|1080p|SECRETKEY", "1080p", "English");
    Choice last = new Choice("tt1", 1, 2, used);
    String stored = LastSource.remember("", last);
    check("round trip", LastSource.decode(stored).equals(List.of(last)));
    check("no add-on text or secrets stored", !stored.contains("SECRET") && !stored.contains("torrentio|")
        && !LastSource.remember("", new Choice("tt1", 0, 0, new Candidate("A", a, "", "1080p", Set.of()))).contains("SECRET"));

    String many = "";
    for (int i = 0; i < 150; i++) many = LastSource.remember(many, new Choice("tt" + i, 0, 0, used));
    many = LastSource.remember(many, new Choice("tt149", 0, 0, used));
    List<Choice> kept = LastSource.decode(many);
    check("bounded, newest first, one per episode", kept.size() == LastSource.MAX_ENTRIES && kept.get(0).id().equals("tt149")
        && !kept.get(1).id().equals("tt149"));
    check("damaged lines skipped", LastSource.decode("x\ny\t1\n\n" + stored).size() == 1 && LastSource.decode(null).isEmpty());

    List<Choice> two = LastSource.decode(LastSource.remember(stored, new Choice("tt1", 1, 1, torrent("X", OTHER, 0, "", "4K"))));
    check("recall: this episode first", LastSource.recall(two, "tt1", 1, 2).equals(last));
    check("recall: else the latest of the title", LastSource.recall(two, "tt1", 1, 9).episode() == 1
        && LastSource.recall(two, "tt2", 1, 1) == null);

    Candidate noise = torrent("Torrentio", OTHER, 0, "torrentio|720p", "720p", "English");
    Candidate elsewhere = torrent("Comet", HASH, 3, "", "1080p", "English");
    check("identity match", LastSource.match(last, true, List.of(noise, used)) == 1);
    check("same torrent from another add-on", LastSource.match(last, true, List.of(noise, elsewhere)) == 1);
    check("the same add-on wins", LastSource.match(last, true, List.of(elsewhere, used)) == 1);

    Candidate pack = torrent("Torrentio", HASH, 4, "torrentio|1080p|SECRETKEY", "1080p", "English");
    Candidate binge = torrent("Torrentio", OTHER, 1, "torrentio|1080p|SECRETKEY", "1080p", "English");
    check("next episode: season pack", LastSource.match(last, false, List.of(binge, pack)) == 1);
    check("next episode: binge group", LastSource.match(last, false, List.of(noise, binge)) == 1);
    check("another add-on's binge group doesn't count", LastSource.match(last, false,
        List.of(torrent("Comet", OTHER, 1, "torrentio|1080p|SECRETKEY", "1080p"))) == -1);
    Candidate alike = torrent("Torrentio", OTHER, 2, "new", "1080p", "English", "Turkish");
    check("same add-on, resolution and language", LastSource.match(last, false, List.of(noise, alike)) == 1);
    check("nothing alike", LastSource.match(last, false, List.of(noise,
        torrent("Torrentio", OTHER, 2, "", "1080p", "French"), torrent("Other", OTHER, 2, "", "1080p", "English"))) == -1);

    check("the source itself plays at once", LastSource.decide(last, true, List.of(noise, used), 0, false) == 1);
    check("waits for the add-on", LastSource.decide(last, true, List.of(noise2()), 5_000, false)
        == LastSource.WAIT);
    check("add-on answered: settles first", LastSource.decide(last, false, List.of(binge), 100, false) == LastSource.WAIT);
    check("...then takes the similar one", LastSource.decide(last, false, List.of(binge), LastSource.SETTLE_MS, false) == 0);
    check("answered without anything alike: the list", LastSource.decide(last, true, List.of(noise), LastSource.SETTLE_MS, false)
        == LastSource.LIST);
    check("add-on never answers: the list", LastSource.decide(last, true, List.of(noise2()), LastSource.GIVE_UP_MS, false)
        == LastSource.LIST);
    plugins();
    pages();
    kinds();
    if (failures > 0) System.exit(1);
  }

  private static Candidate cloud(String plugin, String name, String source, int quality, String res) {
    return new Candidate(plugin, LastSource.cloudIdentity(plugin, name, source, quality, "M3U8"),
        LastSource.kindKey(plugin, name + " " + source, res), res, Set.of());
  }

  private static Candidate kodi(String url, String label, String res) {
    return new Candidate("Seyir", LastSource.kodiIdentity("plugin.video.seyir", url, label),
        LastSource.kindKey("plugin.video.seyir", label, res), res, Set.of());
  }

  private static void plugins() {
    Candidate vid = cloud("Dizi", "Vidmoly", "Dublaj", 1080, "1080p");
    Candidate ok = cloud("Dizi", "OkRu", "Dublaj", 1080, "1080p");
    Candidate low = cloud("Dizi", "Vidmoly", "Dublaj", 720, "720p");
    Choice last = new Choice("tt1", 1, 1, vid);
    check("CloudStream: plugin and link label", LastSource.match(last, true, List.of(ok, low, vid)) == 2);
    check("CloudStream: next episode, same label", LastSource.match(last, false,
        List.of(ok, low, cloud("Dizi", "Vidmoly S01E02", "Dublaj", 1080, "1080p"))) == 2);
    check("CloudStream: another plugin's link of that name doesn't count", LastSource.match(last, true,
        List.of(cloud("Film", "Vidmoly", "Dublaj", 1080, "1080p"))) == -1);

    String a = "plugin://plugin.video.seyir/?mode=play&id=55&token=SECRET1&expires=1&url=https%3A%2F%2Fc%2Fv%3Fsig%3DSECRET1";
    String b = "plugin://plugin.video.seyir/?url=https%3A%2F%2Fc%2Fv%3Fsig%3DSECRET2&id=55&mode=play&token=SECRET2&expires=2";
    check("Kodi: path without expiring parts", LastSource.stablePath(a).equals(LastSource.stablePath(b))
        && !LastSource.stablePath(a).contains("SECRET"));
    check("Kodi: another item is another source", !kodi(a, "Vidmoly 1080p", "1080p").identity()
        .equals(kodi(a.replace("id=55", "id=56"), "Vidmoly 1080p", "1080p").identity()));
    check("Kodi: a signed direct link plays no part", kodi("https://c/1?token=x", "Vidmoly", "1080p")
        .equals(kodi("https://c/2?token=y", "Vidmoly", "1080p")));
    Candidate k1 = kodi(a, "Vidmoly 1080p", "1080p");
    check("Kodi: next episode, same label", LastSource.match(new Choice("tt1", 1, 1, k1), false,
        List.of(kodi(a.replace("55", "56"), "OkRu 1080p", "1080p"), kodi(a.replace("55", "57"), "Vidmoly 1080p", "1080p"))) == 1);

    Candidate picked = k1.withPick("Server 2 (1080p)").withPick("Server 2 (1080p)");
    String stored = LastSource.remember("", new Choice("tt1", 1, 1, picked));
    check("Kodi: dialog choice kept as a hash", LastSource.decode(stored).get(0).source().picks()
        .equals(LastSource.pickKey("server 2 (1080p)")) && !stored.contains("Server"));
    check("records without picks still read", LastSource.decode("tt1\t0\t0\tA\th:1\t\t1080p\t").size() == 1);

    check("waits while the plugin searches", LastSource.decide(last, true, List.of(), LastSource.GIVE_UP_MS, true)
        == LastSource.WAIT);
    check("...but not for ever", LastSource.decide(last, true, List.of(), LastSource.SEARCH_CAP_MS, true) == LastSource.LIST);
    check("uninstalled or nothing found: the list at once", LastSource.decide(last, true, List.of(noise2()), 0, false)
        == LastSource.LIST);
  }

  private static void pages() {
    String doc = "https://ihavenotv.com/the-universe-explained";
    check("a site page is its own id", LastSource.pageIdentity(doc).equals("page:" + doc));
    check("YouTube keeps the video id", LastSource.pageIdentity("https://www.youtube.com/watch?v=abc123&t=5#x")
        .equals("page:https://www.youtube.com/watch?v=abc123"));
    check("expiring parts and sign-ins dropped",
        LastSource.pageIdentity("https://u:pw@site.example/play?id=7&token=SECRET&expires=9&sig=SECRET")
            .equals("page:https://site.example/play?id=7"));

    // Whatever a source was made from, nothing stored is a media address or carries a token.
    String media = "https://cdn.example/v/film.m3u8?token=SECRET&expires=99";
    String stored = "";
    Candidate[] all = {
        new Candidate("A", LastSource.textIdentity("1080p " + media, media), LastSource.bingeKey(media), "1080p", Set.of()),
        new Candidate("B", LastSource.pageIdentity(media), "", "Other", Set.of()),
        new Candidate("C", LastSource.pageIdentity("https://cdn.example/get/file.mp4"), "", "Other", Set.of()),
        cloud("Dizi", media, media, 1080, "1080p").withPick(media),
        kodi("plugin://plugin.video.seyir/?url=" + media + "&token=SECRET", media, "1080p"),
        kodi(media, "Vidmoly", "1080p"),
        new Candidate("IHavenoTV", LastSource.pageIdentity(doc), "", "Other", Set.of()),
    };
    for (int i = 0; i < all.length; i++) stored = LastSource.remember(stored, new Choice("tt" + i, 0, 0, all[i]));
    check("no media address, plugin path or token stored", LastSource.decode(stored).size() == all.length
        && !stored.matches("(?is).*(\\.m3u8|\\.mp4|\\.mkv|cdn\\.example|plugin://|SECRET|token=|expires=).*"));
    String longId = "site:https://ihavenotv.com/" + "a".repeat(200);
    check("a long site id survives", LastSource.decode(LastSource.remember("", new Choice(longId, 0, 0, all[6])))
        .get(0).id().equals(longId));

    List<int[]> codes = java.util.Arrays.asList(new int[]{2, 1}, null, new int[]{1, 3}, new int[]{1, 2}, new int[]{1, 1});
    check("next numbered episode, whatever the order", LastSource.nextByCode(codes, new int[]{1, 1}) == 3
        && LastSource.nextByCode(codes, new int[]{1, 3}) == 0 && LastSource.nextByCode(codes, new int[]{2, 1}) == -1);
  }

  private static void kinds() {
    // Every web-video host: the public page is the identity and is kept; the media link it resolves to never is.
    for (String page : new String[]{"https://ok.ru/video/123456", "https://odysee.com/@c:1/film:2",
        "https://my.mail.ru/mail/a/video/_myvideo/7.html", "https://archive.org/details/SomeFilm",
        "https://www.youtube.com/watch?v=abcdefghij0", "https://www.dailymotion.com/video/x9",
        "https://www.bilibili.com/video/BV1xx", "https://www.bitchute.com/video/abc/",
        "https://tube.example/w/abc", "https://www.supercartoons.net/cartoon/1/x/", "https://ihavenotv.com/a-film"}) {
      Candidate c = new Candidate("P", LastSource.pageIdentity(page), "", "Other", Set.of());
      Choice back = LastSource.decode(LastSource.remember("", new Choice("tt1", 0, 0, c))).get(0);
      check("remembered and matched: " + page, back.source().identity().equals("page:" + page)
          && LastSource.match(back, true, List.of(noise2(), c)) == 1);
    }
    // Plays without a title page: the place is kept under a hash of what was played.
    String link = "https://cdn.example/a.mp4?token=SECRET";
    String at = LastSource.savePosition("", LastSource.pageIdentity(link), 120.7);
    at = LastSource.savePosition(at, LastSource.torrentIdentity(HASH, null), 30);
    check("resume point found again", LastSource.positionOf(at, LastSource.pageIdentity(link)) == 120
        && LastSource.positionOf(at, LastSource.torrentIdentity(HASH, null)) == 30
        && LastSource.positionOf(at, "other") == 0);
    check("nothing but a hash kept", !at.contains("SECRET") && !at.contains("cdn") && !at.contains(HASH));
    check("finished: forgotten", LastSource.positionOf(LastSource.savePosition(at, LastSource.pageIdentity(link), 0),
        LastSource.pageIdentity(link)) == 0);
    for (int i = 0; i < 150; i++) at = LastSource.savePosition(at, "k" + i, 10);
    check("resume points bounded", at.split("\n").length == LastSource.MAX_ENTRIES);
  }

  private static Candidate noise2() {
    return torrent("Other", OTHER, 0, "", "720p");
  }
}
