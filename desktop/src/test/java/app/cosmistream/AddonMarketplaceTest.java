package app.cosmistream;

import java.util.List;

/** CloudStream plugins in the marketplace: merging, search and type filters. Run like {@link CastRelayTest}. */
public final class AddonMarketplaceTest {
  private static int failures;

  public static void main(String[] args) {
    CloudStreamRepos.Plugin mine = plugin("Alpha", "Alpha TV", 3, "https://a.example/Alpha.cs3", "tr", "My repo", "TvSeries");
    CloudStreamRepos.Plugin older = plugin("ALPHA", "Alpha TV", 2, "https://o.example/Alpha.cs3", "en", "CloudStream", "TvSeries");
    CloudStreamRepos.Plugin archive = plugin("ArchiveProvider", "Internet Archive", 1, "https://o.example/Archive.cs3", "en",
        "CloudStream", "Movie");
    List<AddonMarketplace.Entry> all = AddonMarketplace.cloudStreamEntries(List.of(mine), List.of(older, archive));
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
    if (failures > 0) throw new AssertionError(failures + " check(s) failed");
    System.out.println("AddonMarketplaceTest: ok");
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
