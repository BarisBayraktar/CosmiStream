package app.cosmistream;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Random;

/**
 * Full-window backgrounds for the desktop CosmiStream shell: Starry Night (with subtle cosmic sparkle
 * ribbons), Cosmic Nebula, Aurora Borealis, Constellations, Cinema Glow, Theme Default (solid), and
 * user-uploaded Custom Images with adjustable dimming so cards and text remain crisp.
 *
 * <p>Rendered into a size-cached offscreen buffer so scrolling stays fast and flicker-free.
 */
final class AppBackdrops {

  record Option(String id, String label) {}

  static final String PREF_ID = "ui.appBg";
  static final String PREF_DIM = "ui.appBg.dim";
  static final String DEFAULT_ID = "none";

  static final List<Option> OPTIONS = List.of(
      new Option("none", "Theme Default"),
      new Option("starry", "Starry Night"),
      new Option("nebula", "Cosmic Nebula"),
      new Option("aurora", "Aurora Borealis"),
      new Option("constellation", "Constellations"),
      new Option("cinema_glow", "Cinema Glow")
  );

  private static BufferedImage cacheImg;
  private static String cacheKey = "";

  private AppBackdrops() {}

  static String resolveId(String id, boolean hasCustom) {
    if ("custom".equalsIgnoreCase(id) && hasCustom) return "custom";
    if (id != null) {
      for (Option o : OPTIONS) if (o.id().equalsIgnoreCase(id)) return o.id();
    }
    return DEFAULT_ID;
  }

  static void invalidateCache() {
    cacheImg = null;
    cacheKey = "";
  }

  /** Paints the active app background into {@code g2}, using a cached render at the target size. */
  static void paintCached(Graphics2D g2, String id, BufferedImage customImg, long customRev, int dimPct, int w, int h) {
    if (w <= 0 || h <= 0) return;
    String resolved = resolveId(id, customImg != null);
    if ("none".equals(resolved)) {
      g2.setColor(Theme.BG);
      g2.fillRect(0, 0, w, h);
      return;
    }
    int clampedDim = Math.max(0, Math.min(90, dimPct));
    String key = resolved + ":" + w + "x" + h + ":" + Theme.BG.getRGB() + ":" + Theme.GOLD.getRGB()
        + ":" + Theme.INDIGO.getRGB() + ":" + clampedDim + ":" + ("custom".equals(resolved) ? customRev : 0);
    BufferedImage img = cacheImg;
    if (img == null || !key.equals(cacheKey)) {
      img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
      Graphics2D bg = img.createGraphics();
      paintFresh(bg, resolved, customImg, clampedDim, w, h);
      bg.dispose();
      cacheImg = img;
      cacheKey = key;
    }
    g2.drawImage(img, 0, 0, null);
  }

  /** Paints a thumbnail or fresh render directly (used by Settings preview tiles). */
  static void paintFresh(Graphics2D g2, String id, BufferedImage customImg, int dimPct, int w, int h) {
    if (w <= 0 || h <= 0) return;
    Theme.enableAA(g2);
    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    String resolved = resolveId(id, customImg != null);
    switch (resolved) {
      case "starry" -> paintStarryNight(g2, w, h);
      case "nebula" -> paintCosmicNebula(g2, w, h);
      case "aurora" -> paintAurora(g2, w, h);
      case "constellation" -> paintConstellations(g2, w, h);
      case "cinema_glow" -> paintCinemaGlow(g2, w, h);
      case "custom" -> paintCustomImage(g2, customImg, w, h);
      default -> {
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        return;
      }
    }
    // Apply subtle theme-tinted dimming scrim so poster grids and text always keep strong contrast.
    int clampedDim = Math.max(0, Math.min(90, dimPct));
    if (clampedDim > 0) {
      int alpha = (int) Math.round(255.0 * clampedDim / 100.0);
      g2.setColor(Theme.alpha(Theme.BG, alpha));
      g2.fillRect(0, 0, w, h);
    }
  }

  private static void paintStarryNight(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color baseTop = light ? Theme.BG : Theme.blend(Theme.BG, new Color(5, 7, 16), 0.72f);
    Color baseBot = light ? Theme.blend(Theme.BG, Theme.INDIGO, 0.08f) : Theme.blend(Theme.BG, new Color(2, 3, 9), 0.85f);
    g2.setPaint(new GradientPaint(0, 0, baseTop, 0, h, baseBot));
    g2.fillRect(0, 0, w, h);

    // Subtle deep-space glow near top corners + center horizon
    radialGlow(g2, w * 0.18, h * 0.06, Math.max(w, h) * 0.38, Theme.alpha(Theme.GOLD, light ? 22 : 24), w, h);
    radialGlow(g2, w * 0.82, h * 0.06, Math.max(w, h) * 0.38, Theme.alpha(Theme.GOLD, light ? 22 : 24), w, h);
    radialGlow(g2, w * 0.50, h * 0.55, Math.max(w, h) * 0.60, Theme.alpha(Theme.INDIGO, light ? 16 : 22), w, h);

    // Multi-layered deterministic starfield
    Random rnd = new Random(0x57A991EL);
    Color starWhite = light ? Theme.blend(Theme.TEXT, Theme.INDIGO, 0.35f) : Color.WHITE;
    Color starGold = Theme.GOLD_BRIGHT;
    int starCount = Math.max(90, Math.min(340, (w * h) / 4800));
    for (int i = 0; i < starCount; i++) {
      double sx = rnd.nextDouble() * w;
      double sy = rnd.nextDouble() * h;
      double size = 0.6 + Math.pow(rnd.nextDouble(), 2.6) * 2.4;
      int alpha = 38 + rnd.nextInt(155);
      boolean gold = (i % 7 == 0);
      Color sc = Theme.alpha(gold ? starGold : starWhite, light ? alpha / 2 : alpha);
      if (size > 2.2) {
        drawFourPointStar(g2, sx, sy, size * 2.1, sc);
      } else {
        g2.setColor(sc);
        g2.fill(new Ellipse2D.Double(sx - size / 2.0, sy - size / 2.0, size, size));
      }
    }

    // Elegant cosmic golden sparkle ribbons framing the top-left and top-right edges
    paintSparkleRibbon(g2, w * 0.06, h * 0.025, w * 0.25, h * 0.055, false, light);
    paintSparkleRibbon(g2, w * 0.70, h * 0.025, w * 0.24, h * 0.055, true, light);
  }

  private static void paintSparkleRibbon(Graphics2D g2, double x, double y, double rw, double rh, boolean flip, boolean light) {
    if (rw < 40) return;
    double x0 = flip ? x + rw : x;
    double x1 = flip ? x : x + rw;
    double cx1 = flip ? x + rw * 0.68 : x + rw * 0.32;
    double cx2 = flip ? x + rw * 0.32 : x + rw * 0.68;
    double cy1 = y + rh * 0.95;
    double cy2 = y + rh * 0.25;

    Path2D.Double arc = new Path2D.Double();
    arc.moveTo(x0, y + rh * 0.15);
    arc.curveTo(cx1, cy1, cx2, cy2, x1, y + rh * 0.22);

    Color glow = Theme.GOLD_BRIGHT;
    g2.setStroke(new BasicStroke(Math.max(2.2f, (float) (rw * 0.015)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(Theme.alpha(glow, light ? 30 : 42));
    g2.draw(arc);

    g2.setStroke(new BasicStroke(Math.max(1.0f, (float) (rw * 0.0055)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(Theme.alpha(glow, light ? 110 : 155));
    g2.draw(arc);

    // Secondary delicate shimmer arc
    Path2D.Double arc2 = new Path2D.Double();
    arc2.moveTo(x0, y + rh * 0.42);
    arc2.curveTo(cx1, y + rh * 0.10, cx2, y + rh * 0.92, x1, y + rh * 0.35);
    g2.setStroke(new BasicStroke(Math.max(0.8f, (float) (rw * 0.0035)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(Theme.alpha(Color.WHITE, light ? 50 : 95));
    g2.draw(arc2);

    // Hero four-point star flare near the ribbon crest
    double fx = flip ? x + rw * 0.48 : x + rw * 0.52;
    double fy = y + rh * 0.48;
    double fsz = Math.max(5.5, Math.min(13.0, rw * 0.042));
    radialGlow(g2, fx, fy, fsz * 3.2, Theme.alpha(glow, light ? 45 : 75), x + rw + 60, y + rh + 60);
    drawFourPointStar(g2, fx, fy, fsz, Theme.alpha(Color.WHITE, light ? 180 : 235));
    drawFourPointStar(g2, fx + (flip ? -rw * 0.22 : rw * 0.22), fy - rh * 0.12, fsz * 0.55, Theme.alpha(glow, light ? 150 : 200));
    drawFourPointStar(g2, fx + (flip ? rw * 0.20 : -rw * 0.20), fy + rh * 0.18, fsz * 0.45, Theme.alpha(Color.WHITE, light ? 130 : 185));
  }

  private static void paintCosmicNebula(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    g2.setColor(Theme.BG);
    g2.fillRect(0, 0, w, h);

    Color violet = new Color(98, 56, 178);
    Color teal = new Color(28, 132, 168);
    Color gold = Theme.GOLD;
    int a1 = light ? 36 : 64;
    int a2 = light ? 28 : 52;
    int a3 = light ? 24 : 44;

    radialGlow(g2, w * 0.20, h * 0.24, Math.max(w, h) * 0.52, Theme.alpha(violet, a1), w, h);
    radialGlow(g2, w * 0.80, h * 0.22, Math.max(w, h) * 0.48, Theme.alpha(teal, a2), w, h);
    radialGlow(g2, w * 0.55, h * 0.82, Math.max(w, h) * 0.55, Theme.alpha(gold, a3), w, h);
    radialGlow(g2, w * 0.42, h * 0.48, Math.max(w, h) * 0.42, Theme.alpha(Theme.INDIGO, a2), w, h);

    Random rnd = new Random(0xC05A1CL);
    Color star = light ? Theme.TEXT : Color.WHITE;
    int count = Math.max(70, Math.min(260, (w * h) / 6000));
    for (int i = 0; i < count; i++) {
      double sx = rnd.nextDouble() * w;
      double sy = rnd.nextDouble() * h;
      double sz = 0.6 + Math.pow(rnd.nextDouble(), 2.4) * 2.1;
      int alpha = 35 + rnd.nextInt(140);
      g2.setColor(Theme.alpha(i % 9 == 0 ? Theme.GOLD_BRIGHT : star, light ? alpha / 2 : alpha));
      g2.fill(new Ellipse2D.Double(sx, sy, sz, sz));
    }
  }

  private static void paintAurora(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color top = light ? Theme.BG : Theme.blend(Theme.BG, new Color(4, 14, 22), 0.72f);
    Color bot = light ? Theme.BG : Theme.blend(Theme.BG, new Color(6, 9, 18), 0.80f);
    g2.setPaint(new GradientPaint(0, 0, top, 0, h, bot));
    g2.fillRect(0, 0, w, h);

    // Sweeping northern lights curtains
    Color emerald = new Color(36, 214, 162);
    Color cyan = new Color(56, 178, 226);
    Color violet = new Color(132, 84, 220);
    radialGlow(g2, w * 0.28, h * 0.14, Math.max(w, h) * 0.50, Theme.alpha(emerald, light ? 30 : 58), w, h);
    radialGlow(g2, w * 0.68, h * 0.18, Math.max(w, h) * 0.46, Theme.alpha(cyan, light ? 26 : 48), w, h);
    radialGlow(g2, w * 0.86, h * 0.34, Math.max(w, h) * 0.42, Theme.alpha(violet, light ? 26 : 46), w, h);

    // Soft glowing ribbon waves
    for (int i = 0; i < 3; i++) {
      double yBase = h * (0.14 + i * 0.08);
      Path2D.Double wave = new Path2D.Double();
      wave.moveTo(-20, yBase);
      wave.curveTo(w * 0.28, yBase - h * 0.10, w * 0.62, yBase + h * 0.12, w + 20, yBase - h * 0.04);
      Color c = i == 0 ? emerald : i == 1 ? cyan : violet;
      g2.setStroke(new BasicStroke(Math.max(12f, h * 0.055f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g2.setColor(Theme.alpha(c, light ? 14 : 22));
      g2.draw(wave);
    }

    Random rnd = new Random(0xA0909AL);
    int count = Math.max(60, Math.min(200, (w * h) / 7200));
    for (int i = 0; i < count; i++) {
      double sx = rnd.nextDouble() * w;
      double sy = rnd.nextDouble() * h * 0.85;
      double sz = 0.7 + rnd.nextDouble() * 1.4;
      g2.setColor(Theme.alpha(light ? Theme.TEXT : Color.WHITE, light ? 40 : (40 + rnd.nextInt(125))));
      g2.fill(new Ellipse2D.Double(sx, sy, sz, sz));
    }
  }

  private static void paintConstellations(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    g2.setColor(Theme.BG);
    g2.fillRect(0, 0, w, h);
    radialGlow(g2, w * 0.5, h * 0.35, Math.max(w, h) * 0.62, Theme.alpha(Theme.INDIGO, light ? 18 : 28), w, h);

    Random rnd = new Random(0xC0457EL);
    int nodes = Math.max(28, Math.min(64, (w * h) / 28000));
    double[] nx = new double[nodes];
    double[] ny = new double[nodes];
    for (int i = 0; i < nodes; i++) {
      nx[i] = w * (0.04 + rnd.nextDouble() * 0.92);
      ny[i] = h * (0.04 + rnd.nextDouble() * 0.92);
    }
    double maxDist = Math.min(w, h) * 0.24;
    g2.setStroke(new BasicStroke(1.0f));
    for (int i = 0; i < nodes; i++) {
      for (int j = i + 1; j < nodes; j++) {
        double dist = Math.hypot(nx[i] - nx[j], ny[i] - ny[j]);
        if (dist < maxDist) {
          int alpha = (int) Math.round((1.0 - dist / maxDist) * (light ? 42 : 52));
          g2.setColor(Theme.alpha(Theme.GOLD, alpha));
          g2.draw(new Line2D.Double(nx[i], ny[i], nx[j], ny[j]));
        }
      }
    }
    for (int i = 0; i < nodes; i++) {
      double r = 1.6 + (i % 3) * 0.8;
      Color col = i % 4 == 0 ? Theme.GOLD_BRIGHT : (light ? Theme.TEXT : Color.WHITE);
      g2.setColor(Theme.alpha(col, light ? 110 : 175));
      g2.fill(new Ellipse2D.Double(nx[i] - r, ny[i] - r, r * 2, r * 2));
    }
  }

  private static void paintCinemaGlow(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    g2.setColor(Theme.BG);
    g2.fillRect(0, 0, w, h);
    radialGlow(g2, w * 0.50, -h * 0.08, Math.max(w, h) * 0.72, Theme.alpha(Theme.GOLD, light ? 36 : 56), w, h);
    radialGlow(g2, w * 0.12, h * 0.85, Math.max(w, h) * 0.45, Theme.alpha(Theme.INDIGO, light ? 22 : 34), w, h);
    radialGlow(g2, w * 0.88, h * 0.85, Math.max(w, h) * 0.45, Theme.alpha(Theme.GOLD, light ? 18 : 26), w, h);
  }

  private static void paintCustomImage(Graphics2D g2, BufferedImage img, int w, int h) {
    g2.setColor(Theme.BG);
    g2.fillRect(0, 0, w, h);
    if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) return;
    double scale = Math.max((double) w / img.getWidth(), (double) h / img.getHeight());
    int dw = (int) Math.ceil(img.getWidth() * scale);
    int dh = (int) Math.ceil(img.getHeight() * scale);
    int dx = (w - dw) / 2;
    int dy = (h - dh) / 2;
    g2.drawImage(img, dx, dy, dw, dh, null);
  }

  private static void radialGlow(Graphics2D g, double cx, double cy, double r, Color c, double w, double h) {
    if (r <= 1) return;
    g.setPaint(new RadialGradientPaint(
        new Point2D.Double(cx, cy), (float) r,
        new float[]{0f, 1f}, new Color[]{c, Theme.alpha(c, 0)}));
    g.fill(new Rectangle2D.Double(0, 0, w, h));
  }

  private static void drawFourPointStar(Graphics2D g2, double cx, double cy, double sz, Color col) {
    double inner = sz * 0.18;
    Path2D.Double p = new Path2D.Double();
    p.moveTo(cx, cy - sz);
    p.curveTo(cx + inner * 0.35, cy - inner, cx + inner, cy - inner * 0.35, cx + sz, cy);
    p.curveTo(cx + inner, cy + inner * 0.35, cx + inner * 0.35, cy + inner, cx, cy + sz);
    p.curveTo(cx - inner * 0.35, cy + inner, cx - inner, cy + inner * 0.35, cx - sz, cy);
    p.curveTo(cx - inner, cy - inner * 0.35, cx - inner * 0.35, cy - inner, cx, cy - sz);
    p.closePath();
    g2.setColor(col);
    g2.fill(p);
  }
}
