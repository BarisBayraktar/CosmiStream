package app.cosmistream;

/** Which of Cinemeta's two answers is asked for first. Run: java -cp … app.cosmistream.TitleKindTest */
public final class TitleKindTest {
  public static void main(String[] args) throws Exception {
    check("tvSeries", true);
    check("tvMiniSeries", true);
    check("movie", false);
    check("tvMovie", false);
    check("short", false);
    check("", true); // IMDb can't be reached
    // With an argument, the real services are asked too.
    for (String id : args) System.out.println(id + ": " + Cinemeta.metaAnyType(id).card().title() + ", "
        + Cinemeta.metaAnyType(id).card().type());
    System.out.println("TitleKindTest OK");
  }

  private static void check(String kind, boolean series) {
    if (Cinemeta.seriesFirst(kind) != series) {
      System.err.println("FAIL: " + kind);
      System.exit(1);
    }
  }
}
