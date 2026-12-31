package app.cosmistream;

/** java -ea app.cosmistream.WebVideosTest */
public final class WebVideosTest {
  public static void main(String[] args) {
    check(!WebVideos.namesTitle("got7 s real thai 1. bolum turkce altyazili ", "got"), "GOT7 isn't GOT");
    check(WebVideos.namesTitle("got 5. sezon 1. bolum", "got"), "GOT itself");
    check(WebVideos.namesTitle("kurtlar vadisinin 2. bolumu", "kurtlar vadisi"), "a longer name with an ending");
    check(WebVideos.namesTitle("full hd game of thrones 5. sezon", "game of thrones"), "in the middle");
    check(!WebVideos.namesTitle("the forgotten", "got"), "inside a word");
    System.out.println("WebVideosTest OK");
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError("FAIL " + what);
  }
}
