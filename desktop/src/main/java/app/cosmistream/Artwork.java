package app.cosmistream;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asynchronous poster/backdrop loader with a bounded in-memory cache. {@link #get} never blocks: it returns
 * the image when cached, otherwise starts a download and returns null; {@link #onLoaded} runs on the EDT
 * once an image arrives so the UI can repaint.
 */
final class Artwork {
  private static final int MAX_CACHED = 160;
  private static final int MAX_BYTES = 6 * 1024 * 1024;
  private static final int MAX_WIDTH = 1280;

  /** Called on the EDT after any image finishes loading (typically a frame repaint). */
  static volatile Runnable onLoaded;

  private static final Map<String, BufferedImage> CACHE = Collections.synchronizedMap(
      new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) { return size() > MAX_CACHED; }
      });
  private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
  private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
  private static final ExecutorService POOL = Executors.newFixedThreadPool(4, r -> {
    Thread t = new Thread(r, "cosmistream-artwork");
    t.setDaemon(true);
    return t;
  });

  private Artwork() {}

  /**
   * An extra origin (e.g. a LAN Jellyfin server, "http://192.168.1.10:8096/") whose plain-http images may be
   * loaded; everything else must be https. Ends with "/" so "http://host:8096evil" doesn't match.
   */
  static volatile String trustedHttpOrigin;

  static BufferedImage get(String url) {
    if (url == null) return null;
    String origin = trustedHttpOrigin;
    if (!url.startsWith("https://") && !(origin != null && url.startsWith(origin))) return null;
    BufferedImage img = CACHE.get(url);
    if (img != null || FAILED.contains(url) || !IN_FLIGHT.add(url)) return img;
    POOL.execute(() -> {
      try {
        BufferedImage loaded = decode(url);
        // metahub serves WebP posters (no ImageIO decoder); the same image is available as JPEG via ".jpg".
        if (loaded == null && url.contains("metahub.space/") && url.endsWith("/img")) loaded = decode(url + ".jpg");
        if (loaded == null) {
          FAILED.add(url); // unsupported format (e.g. WebP without a plugin)
          return;
        }
        CACHE.put(url, downscale(loaded));
        Runnable r = onLoaded;
        if (r != null) SwingUtilities.invokeLater(r);
      } catch (IOException | RuntimeException ex) {
        FAILED.add(url);
      } finally {
        IN_FLIGHT.remove(url);
      }
    });
    return null;
  }

  private static BufferedImage decode(String url) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(StremioAddons.fetchBytes(url, "image/jpeg,image/png;q=0.9,image/*;q=0.5", MAX_BYTES)));
  }

  private static BufferedImage downscale(BufferedImage src) {
    if (src.getWidth() <= MAX_WIDTH) return src;
    int h = (int) Math.round(src.getHeight() * (MAX_WIDTH / (double) src.getWidth()));
    BufferedImage out = new BufferedImage(MAX_WIDTH, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(src, 0, 0, MAX_WIDTH, h, null);
    g.dispose();
    return out;
  }
}
