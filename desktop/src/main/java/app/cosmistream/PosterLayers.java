package app.cosmistream;

import java.awt.Graphics2D;
import java.awt.Transparency;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The art of poster cards as drawn, at the screen's scale: rounded corners, gradients, chips and icons are smoothed
 * shapes, too slow to draw anew for each card in each step of a scroll. Also the shapes the rows of Live TV share.
 * Used on the event thread only.
 */
final class PosterLayers {
  /** About 150 posters of 160 x 240; more only while a larger screen shows them. */
  private static final long MAX_BYTES = 24L * 1024 * 1024;

  private record Key(List<Object> what, int w, int h) {}

  private static final Map<Key, BufferedImage> LAYERS = new LinkedHashMap<>(64, 0.75f, true);
  private static long bytes;

  private PosterLayers() {}

  /**
   * Draws a {@code w} x {@code h} picture at {@code x}, {@code y}. {@code painter} draws it at 0, 0; the result is kept
   * for the next time with an equal {@code what}.
   */
  static void paint(Graphics2D g, double x, double y, double w, double h, List<Object> what, Consumer<Graphics2D> painter) {
    AffineTransform at = g.getTransform();
    AffineTransform screen = g.getDeviceConfiguration().getDefaultTransform();
    boolean atScreenScale = at.getShearX() == 0 && at.getShearY() == 0
        && at.getScaleX() == screen.getScaleX() && at.getScaleY() == screen.getScaleY();
    if (!atScreenScale || w <= 0 || h <= 0) { // the TV layout's growing cards: another size in each step
      Graphics2D d = (Graphics2D) g.create();
      d.translate(x, y);
      painter.accept(d);
      d.dispose();
      return;
    }
    int pw = (int) Math.ceil(w * at.getScaleX()), ph = (int) Math.ceil(h * at.getScaleY());
    Key key = new Key(what, pw, ph);
    BufferedImage img = LAYERS.get(key);
    if (img == null) {
      img = g.getDeviceConfiguration().createCompatibleImage(pw, ph, Transparency.TRANSLUCENT);
      Graphics2D d = img.createGraphics();
      Theme.enableAA(d);
      d.scale(at.getScaleX(), at.getScaleY());
      painter.accept(d);
      d.dispose();
      LAYERS.put(key, img);
      bytes += 4L * pw * ph;
      var it = LAYERS.values().iterator();
      while (bytes > MAX_BYTES && LAYERS.size() > 1) {
        BufferedImage old = it.next();
        bytes -= 4L * old.getWidth() * old.getHeight();
        it.remove();
      }
    }
    Graphics2D d = (Graphics2D) g.create();
    d.setTransform(AffineTransform.getTranslateInstance(
        Math.round(at.getTranslateX() + x * at.getScaleX()), Math.round(at.getTranslateY() + y * at.getScaleY())));
    d.drawImage(img, 0, 0, null);
    d.dispose();
  }

  /** The picture behind the page that is open: as large as the window, so only the last one is kept. */
  private static BufferedImage backdrop;
  private static Key backdropKey;

  /** Draws a page's {@code w} x {@code h} backdrop at 0, 0, kept while {@code what} is equal: a scroll repaints it at every step. */
  static void paintBackdrop(Graphics2D g, int w, int h, List<Object> what, Consumer<Graphics2D> painter) {
    AffineTransform at = g.getTransform();
    if (w <= 0 || h <= 0 || at.getShearX() != 0 || at.getShearY() != 0) {
      painter.accept(g);
      return;
    }
    int pw = (int) Math.ceil(w * at.getScaleX()), ph = (int) Math.ceil(h * at.getScaleY());
    Key key = new Key(what, pw, ph);
    if (!key.equals(backdropKey)) {
      BufferedImage img = g.getDeviceConfiguration().createCompatibleImage(pw, ph);
      Graphics2D d = img.createGraphics();
      Theme.enableAA(d);
      d.scale(at.getScaleX(), at.getScaleY());
      painter.accept(d);
      d.dispose();
      backdrop = img;
      backdropKey = key;
    }
    Graphics2D d = (Graphics2D) g.create();
    d.setTransform(AffineTransform.getTranslateInstance(Math.round(at.getTranslateX()), Math.round(at.getTranslateY())));
    d.drawImage(backdrop, 0, 0, null);
    d.dispose();
  }

  static void clear() {
    backdrop = null;
    backdropKey = null;
    LAYERS.clear();
    bytes = 0;
  }
}
