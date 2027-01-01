package app.cosmistream;

import java.util.List;

/** Which names are one streaming service. No network. */
public final class WatchPlatformsTest {
  private static int failures;

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  public static void main(String[] args) {
    check("with and without ads", WatchPlatforms.same("Netflix", "Netflix Standard with Ads"));
    check("plus and +", WatchPlatforms.same("Disney Plus", "Disney+"));
    check("two services", !WatchPlatforms.same("HBO Max", "Hulu"));
    check("each listed once", WatchPlatforms.merge(List.of(new WatchPlatforms.Platform("Netflix", ""),
        new WatchPlatforms.Platform("netflix basic with Ads", ""), new WatchPlatforms.Platform("tabii", ""))).size() == 2);
    check("the service of a series", "tabii".equals(HomeTitles.parseShow("{\"webChannel\":{\"name\":\"tabii\"}}").webChannel()));
    check("a series made for television", HomeTitles.parseShow("{\"webChannel\":null}").webChannel() == null);
    for (WatchPlatforms.Platform p : StagePlatforms.SERVICES) check("an icon for " + p.name(), p.icon().startsWith("https://"));
    java.nio.ByteBuffer ico = java.nio.ByteBuffer.allocate(22 + 40 + 4 + 4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    ico.putInt(0x00010000).putShort((short) 1).put((byte) 1).put((byte) 1).putShort((short) 0).putShort((short) 1).putShort((short) 32)
        .putInt(48).putInt(22).putInt(40).putInt(1).putInt(2).putShort((short) 1).putShort((short) 32);
    ico.putInt(62, 0xFF00FF99);
    java.awt.image.BufferedImage img = Artwork.decodeIco(ico.array());
    check("an .ico", img != null && img.getWidth() == 1 && img.getRGB(0, 0) == 0xFF00FF99);
    check("not an .ico", Artwork.decodeIco(new byte[64]) == null);
    if (failures > 0) System.exit(1);
  }
}
