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

    check("the source itself plays at once", LastSource.decide(last, true, List.of(noise, used), 0) == 1);
    check("waits for the add-on", LastSource.decide(last, true, List.of(noise2()), 5_000)
        == LastSource.WAIT);
    check("add-on answered: settles first", LastSource.decide(last, false, List.of(binge), 100) == LastSource.WAIT);
    check("...then takes the similar one", LastSource.decide(last, false, List.of(binge), LastSource.SETTLE_MS) == 0);
    check("answered without anything alike: the list", LastSource.decide(last, true, List.of(noise), LastSource.SETTLE_MS)
        == LastSource.LIST);
    check("add-on never answers: the list", LastSource.decide(last, true, List.of(noise2()), LastSource.GIVE_UP_MS)
        == LastSource.LIST);
    if (failures > 0) System.exit(1);
  }

  private static Candidate noise2() {
    return torrent("Other", OTHER, 0, "", "720p");
  }
}
