package app.cosmistream;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Titles, episode names and dates in the app language. No network: the titles are read from a saved file. */
public final class LocalTitlesTest {
  private static int failures;

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    check("an article's note is dropped", MultiLangTitles.withoutNote("Attack on Titan (TV serisi)").equals("Attack on Titan"));
    check("brackets in front stay", MultiLangTitles.withoutNote("(500) Days of Summer").equals("(500) Days of Summer"));
    check("only IMDb titles in another language", LocalTitles.applies("tt0845088", "tr") && !LocalTitles.applies("tt0845088", "en")
        && !LocalTitles.applies("site:x", "tr") && !LocalTitles.applies(null, "tr") && !LocalTitles.applies("tt", "tr"));

    Path dir = Files.createTempDirectory("cosmistream-titles");
    Files.writeString(dir.resolve("titles-tr.json"), "{\"tt0845088\":\"Arka Sokaklar\"}");
    String[] lang = {"tr"};
    CountDownLatch read = new CountDownLatch(1);
    LocalTitles.init(dir, () -> lang[0], read::countDown);
    check("the English title until it is known", LocalTitles.of("tt0845088", "Back Streets").equals("Back Streets"));
    check("the saved titles are read", read.await(10, TimeUnit.SECONDS));
    check("then the localized one", LocalTitles.of("tt0845088", "Back Streets").equals("Arka Sokaklar"));
    check("with the episode after it", LocalTitles.in("Back Streets S01E02", "tt0845088", "Back Streets").equals("Arka Sokaklar S01E02"));
    MediaCatalog.LOGOS.put("tt0845088", "https://example.invalid/logo.png");
    check("no logo that spells the English title", LocalTitles.logo("tt0845088", "Back Streets") == null);
    LocalTitles.ENGLISH.put(MultiLangTitles.englishKey("tt38973703", "En nombre de otro"), "Proxies");
    check("a foreign original gives way to the English title", LocalTitles.of("tt38973703", "En Nombre de Otro").equals("Proxies"));
    check("any other name stays", LocalTitles.of("tt38973703", "On Behalf").equals("On Behalf"));
    LocalTitles.ENGLISH.put(MultiLangTitles.englishKey("tt0845088", "Back Streets"), "Wrong");
    check("a translation comes before the English title", LocalTitles.of("tt0845088", "Back Streets").equals("Arka Sokaklar"));
    lang[0] = "en";
    check("English stays English", LocalTitles.of("tt0845088", "Back Streets").equals("Back Streets"));
    check("and keeps its logo", LocalTitles.logo("tt0845088", "Back Streets") != null);
    Files.delete(dir.resolve("titles-tr.json"));
    Files.delete(dir);

    LocalDate d = LocalDate.of(2006, 7, 31);
    I18n.applyPref("en", Locale.US);
    check("English date", I18n.date(d).equals("Jul 31, 2006"));
    check("English episode", I18n.episodeTitle(3, "").equals("Episode 3"));
    I18n.applyPref("tr", Locale.US);
    check("Turkish date", I18n.date(d).equals("31 Tem 2006"));
    check("Turkish date and time", I18n.dateTime(d.atTime(20, 15)).equals("31 Tem 2006 20:15"));
    check("an episode without a name", I18n.episodeTitle(1, "Episode 1").equals("B\u00f6l\u00fcm 1")
        && I18n.episodeTitle(3, "Episode #1.3").equals("B\u00f6l\u00fcm 3"));
    check("an episode with one", I18n.episodeTitle(1, "Pilot").equals("Pilot"));

    if (failures > 0) System.exit(1);
  }
}
