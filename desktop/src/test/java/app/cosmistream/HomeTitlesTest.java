package app.cosmistream;

/** What is read from TVmaze's answer and tabii's page. No network. */
public final class HomeTitlesTest {
  private static int failures;

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  public static void main(String[] args) {
    HomeTitles.Show s = HomeTitles.parseShow("{\"name\":\"Çırak\",\"language\":\"Turkish\",\"officialSite\":null}");
    check("the title and language", s != null && s.title().equals("Çırak") && s.language().equals("Turkish"));
    check("no official page", s != null && HomeTitles.tabiiId(s.officialSite()) == null);
    check("tabii's browse link", "433523".equals(HomeTitles.tabiiId("https://www.tabii.com/tr/browse/154830_134666?dt=433523")));
    check("tabii's page link", "433523".equals(HomeTitles.tabiiId("https://www.tabii.com/tr/detail/433523/cirak")));
    check("another site", HomeTitles.tabiiId("https://example.com/?u=https://www.tabii.com/tr/detail/1") == null);
    check("the plot", "Bir \"çırak\".".equals(HomeTitles.parsePlot("<script id=\"__NEXT_DATA__\" type=\"application/json\">"
        + "{\"props\":{\"pageProps\":{\"data\":{\"description\":\"Bir \\\"çırak\\\".\"}}}}</script>")));
    check("a page without it", HomeTitles.parsePlot("<html></html>") == null);
    String page = "<script id=\"__NEXT_DATA__\">{\"props\":{\"pageProps\":{\"data\":{\"seasons\":["
        + "{\"seasonNumber\":1,\"episodes\":[{\"episodeNumber\":1,\"description\":\"Bir\"}]},"
        + "{\"seasonNumber\":2,\"episodes\":[{\"episodeNumber\":11,\"description\":\"On bir\"},{\"episodeNumber\":12}]}]}}}}</script>";
    check("episodes are counted within their season", HomeTitles.parseEpisodePlots(page, 2).equals(java.util.Map.of(1, "On bir")));
    EpisodePlots.Season s2 = new EpisodePlots.Season(java.util.Map.of(1, "Yerel"), java.util.Map.of(2, "English"));
    check("the best plot is shown", s2.of(1, "Cinemeta").equals("Yerel") && s2.of(2, "Cinemeta").equals("Cinemeta")
        && s2.of(2, "").equals("English") && s2.of(3, null).isEmpty());
    if (failures > 0) System.exit(1);
  }
}
