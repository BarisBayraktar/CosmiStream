package app.cosmistream;

import java.time.LocalDate;
import java.util.List;

/** Which releases make a film count as in cinemas. */
public final class InCinemasTest {
  private static String r(String country, String type, String date) {
    return "{\"country\":\"" + country + "\",\"release_type\":\"" + type + "\",\"release_date\":\"" + date + "\"}";
  }

  private static void check(String what, String expected, String... releases) throws Exception {
    List<Object> list = Json.arr(Json.parse("[" + String.join(",", releases) + "]"));
    LocalDate got = InCinemas.opened(list, "TR");
    if (!String.valueOf(got).equals(expected)) throw new AssertionError(what + ": " + got + ", not " + expected);
  }

  private static void check(String what, boolean ok) {
    if (!ok) throw new AssertionError(what);
  }

  public static void main(String[] args) throws Exception {
    check("own country first", "2026-12-25", r("us", "theatrical", "2026-12-18"), r("tr", "theatrical", "2026-12-25"));
    check("else the US", "2026-12-18", r("ae", "theatrical", "2026-12-16"), r("us", "theatrical", "2026-12-18"));
    check("else the first", "2026-12-02", r("kr", "theatrical", "2026-12-05"), r("it", "limited", "2026-12-02"));
    check("cinemas before streaming", "2026-12-04", r("us", "limited", "2026-12-04"), r("us", "digital", "2026-12-18"));
    check("streaming only", "null", r("us", "digital", "2026-12-02"));
    check("a few cinemas after streaming", "null", r("de", "digital", "2026-11-05"), r("ua", "theatrical", "2026-12-31"));
    check("a festival is no cinema run", "null", r("us", "premiere", "2026-09-12"));
    check("nothing known", "null");

    LocalDate today = LocalDate.of(2027, 1, 1);
    check("opened today", InCinemas.running(today, today));
    check("opens tomorrow", !InCinemas.running(today.plusDays(1), today));
    check("two weeks", InCinemas.running(today.minusDays(14), today));
    check("over", !InCinemas.running(today.minusDays(InCinemas.RUN_DAYS), today));
    check("never opened", !InCinemas.running(null, today));
    check("an old film isn't asked about", !InCinemas.worthAsking(LocalDate.of(2021, 10, 22), today));
    check("a new one is", InCinemas.worthAsking(LocalDate.of(2026, 12, 18), today));
    System.out.println("InCinemasTest passed");
  }
}
