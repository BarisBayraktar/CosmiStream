package app.cosmistream;

import java.util.List;

/** Finding a stage production's page in a service's catalog. No network. */
public final class StagePlatformsTest {
  private static int failures;

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  public static void main(String[] args) {
    check("page names", StagePlatforms.pageNames("<loc>https://x.org/fleabag</loc><loc>https://x.org/videos/clip</loc><loc>https://x.org/a-b/</loc>",
        "https://x.org/").equals(List.of("fleabag", "a-b")));
    List<String> nt = List.of("audio-description-fleabag", "fleabag", "frankenstein-with-jonny-lee-miller");
    check("its page", "fleabag".equals(StagePlatforms.match(StagePlatforms.NATIONAL, List.of(), "Fleabag", 2019, nt)));
    check("one of two casts", "frankenstein-with-jonny-lee-miller".equals(StagePlatforms.match(StagePlatforms.NATIONAL, List.of(), "Frankenstein", 2011, nt)));
    check("not there", StagePlatforms.match(StagePlatforms.NATIONAL, List.of(), "Vanya", 2024, nt) == null);
    List<String> globe = List.of("globe-to-globe-julius-caesar-2012", "julius-caesar-2014");
    check("the right staging", "julius-caesar-2014".equals(StagePlatforms.match(StagePlatforms.GLOBE, List.of(), "Julius Caesar", 2015, globe)));
    check("another staging", StagePlatforms.match(StagePlatforms.GLOBE, List.of(), "Julius Caesar", 2024, globe) == null);
    List<String> mq = List.of("new-adventures-matthew-bournes-nutcracker-interview-with-x", "new-adventures-matthew-bournes-nutcracker",
        "royal-ballet-the-nutcracker-2016");
    check("not the interview", "new-adventures-matthew-bournes-nutcracker".equals(
        StagePlatforms.match(StagePlatforms.MARQUEE, List.of("matthew-bournes"), "Nutcracker!", 2022, mq)));
    check("another year's", StagePlatforms.match(StagePlatforms.MARQUEE, List.of("royal-ballet"), "The Nutcracker", 2024, mq) == null);
    if (failures > 0) System.exit(1);
  }
}
