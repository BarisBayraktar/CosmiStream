package app.cosmistream;

import java.awt.image.BufferedImage;

/** The picture cache stays within its limit and shrinks for a video. Run: java -cp ... app.cosmistream.ArtworkCacheTest */
public final class ArtworkCacheTest {
  private static final long MB = 1024 * 1024;

  public static void main(String[] args) {
    // 1280 x 720 as JPEG pictures are kept: 2.6 MB each, 527 MB together.
    for (int i = 0; i < 200; i++) Artwork.cache("https://test.example/" + i, new BufferedImage(1280, 720, BufferedImage.TYPE_3BYTE_BGR));
    long full = Artwork.cachedBytes();
    Artwork.playerOpened();
    long playing = Artwork.cachedBytes();
    boolean newestKept = Artwork.get("https://test.example/199") != null;
    System.out.println("full " + full / MB + " MB, while playing " + playing / MB + " MB, newest kept " + newestKept);
    if (full > 128 * MB || full < 100 * MB || playing > 16 * MB || playing == 0 || !newestKept) System.exit(1);
    System.out.println("All passed");
    System.exit(0);
  }
}
