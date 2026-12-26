package app.cosmistream;

import java.awt.*;
import java.awt.geom.*;
import java.util.List;
import java.util.Random;

/**
 * Resolution-independent, theme-aware minimalist geometric line-art backgrounds for the
 * CosmiStream profile / login screen across Astro &amp; Cinema, Sci-Fi, and Comic categories.
 * Every style paints directly using the active {@link Theme} palette (dark, light, or custom).
 */
final class LoginBackdrops {

  record Option(String id, String label, String category) {}

  static final String DEFAULT_ID = "astrolabe";

  static final List<Option> OPTIONS = List.of(
      // Astro & Cinema
      new Option("astrolabe", "Astrolabe", "Astro & Cinema"),
      new Option("black_hole", "Black Hole", "Astro & Cinema"),
      new Option("milky_way", "Milky Way", "Astro & Cinema"),
      new Option("ringed_planet", "Ringed Planet", "Astro & Cinema"),
      new Option("classic", "Classic (Original)", "Astro & Cinema"),
      new Option("solid", "Solid", "Astro & Cinema"),
      // Sci-Fi
      new Option("warp_speed", "Warp Speed", "Sci-Fi"),
      new Option("hyperspace", "Hyperspace", "Sci-Fi"),
      new Option("monolith", "Monolith", "Sci-Fi"),
      new Option("deep_radar", "Deep Space Radar", "Sci-Fi"),
      new Option("desert_planet", "Desert Planet", "Sci-Fi"),
      new Option("cyber_noir", "Neon Rain", "Sci-Fi"),
      new Option("digital_rain", "Digital Rain", "Sci-Fi"),
      // Comic
      new Option("comic_halftone", "Comic Panels", "Comic"),
      new Option("night_signal", "Night Signal", "Comic"),
      new Option("cosmic_web", "Web Grid", "Comic"),
      new Option("multiverse_portal", "Multiverse", "Comic")
  );

  static final String[] CATEGORIES = {"Astro & Cinema", "Sci-Fi", "Comic"};

  private LoginBackdrops() {}

  static String resolveId(String id) {
    if ("stars".equals(id)) return "classic";
    if (id != null) {
      for (Option o : OPTIONS) if (o.id().equals(id)) return id;
    }
    return DEFAULT_ID;
  }

  static void paint(Graphics2D g2, String id, int w, int h) {
    if (w <= 0 || h <= 0) return;
    Theme.enableAA(g2);
    switch (resolveId(id)) {
      case "black_hole" -> paintBlackHole(g2, w, h);
      case "milky_way" -> paintMilkyWay(g2, w, h);
      case "ringed_planet" -> paintRingedPlanet(g2, w, h);
      case "classic" -> paintStarfield(g2, w, h);
      case "solid" -> { g2.setColor(Theme.BG); g2.fillRect(0, 0, w, h); }
      case "warp_speed" -> paintWarpSpeed(g2, w, h);
      case "hyperspace" -> paintHyperspace(g2, w, h);
      case "monolith" -> paintMonolith(g2, w, h);
      case "deep_radar" -> paintDeepRadar(g2, w, h);
      case "desert_planet" -> paintDesertPlanet(g2, w, h);
      case "cyber_noir" -> paintCyberNoir(g2, w, h);
      case "digital_rain" -> paintDigitalRain(g2, w, h);
      case "comic_halftone" -> paintComicHalftone(g2, w, h);
      case "night_signal" -> paintNightSignal(g2, w, h);
      case "cosmic_web" -> paintCosmicWeb(g2, w, h);
      case "multiverse_portal" -> paintMultiverse(g2, w, h);
      default -> paintAstrolabe(g2, w, h);
    }
  }

  // ---- shared helpers -------------------------------------------------------------------------------

  private static int la(double base, boolean light) {
    double boost = light ? 1.35 : 1.22;
    return Math.min(235, Math.max(0, (int) Math.round(base * boost * 255.0)));
  }

  private static void radialGlow(Graphics2D g, double cx, double cy, double r, Color c, double w, double h) {
    if (r <= 1) return;
    g.setPaint(new RadialGradientPaint(
        new Point2D.Double(cx, cy), (float) r,
        new float[]{0f, 1f}, new Color[]{c, Theme.alpha(c, 0)}));
    g.fill(new Rectangle2D.Double(0, 0, w, h));
  }

  private static void drawDiamondStar(Graphics2D g2, double cx, double cy, double sz, Color col) {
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

  private static void drawBrackets(Graphics2D g2, int w, int h, Color acc, boolean light, float lw) {
    boolean portrait = h > w * 1.15;
    double u = Math.min(w, h);
    double bpx = w * (portrait ? 0.07 : 0.055), bpy = h * (portrait ? 0.06 : 0.072);
    double bLen = u * 0.030;
    g2.setStroke(new BasicStroke(lw * 1.15f));
    g2.setColor(Theme.alpha(acc, la(0.24, light)));
    double[][] corners = {
        {bpx, bpy, 1, 1}, {w - bpx, bpy, -1, 1},
        {bpx, h - bpy, 1, -1}, {w - bpx, h - bpy, -1, -1}
    };
    for (double[] c : corners) {
      g2.draw(new Line2D.Double(c[0], c[1] + c[3] * bLen, c[0], c[1]));
      g2.draw(new Line2D.Double(c[0], c[1], c[0] + c[2] * bLen, c[1]));
    }
  }

  // ---- Astro & Cinema -------------------------------------------------------------------------------

  private static void paintAstrolabe(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    boolean portrait = h > w * 1.15;
    double u = Math.min(w, h), scale = Math.max(0.45, u / 1080.0);
    float lw1 = (float) Math.max(0.8, 1.1 * scale);
    double cx = w * 0.5, cy = h * 0.5;
    Stroke orig = g2.getStroke();

    g2.setColor(bg);
    g2.fillRect(0, 0, w, h);
    radialGlow(g2, cx, cy, Math.max(w, h) * 0.62, Theme.alpha(sec, light ? 12 : 16), w, h);

    double rInner = u * (portrait ? 0.50 : 0.43);
    double rMid = u * (portrait ? 0.67 : 0.56);
    double rOuter = u * (portrait ? 0.88 : 0.76);

    g2.setColor(Theme.alpha(txt, la(0.11, light)));
    g2.setStroke(new BasicStroke(lw1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
        new float[]{(float) (4.0 * scale), (float) (9.0 * scale)}, 0f));
    g2.draw(new Ellipse2D.Double(cx - rInner, cy - rInner, rInner * 2, rInner * 2));

    g2.setStroke(new BasicStroke(lw1));
    g2.setColor(Theme.alpha(sec, la(0.20, light)));
    g2.draw(new Ellipse2D.Double(cx - rMid, cy - rMid, rMid * 2, rMid * 2));
    g2.setColor(Theme.alpha(acc, la(0.16, light)));
    g2.draw(new Ellipse2D.Double(cx - rOuter, cy - rOuter, rOuter * 2, rOuter * 2));

    for (int base : new int[]{195, 15}) {
      for (int deg = base; deg < base + 60; deg += 3) {
        double rad = Math.toRadians(deg);
        boolean major = (deg % 15 == 0);
        double tLen = (major ? 10.0 : 5.0) * scale;
        g2.setColor(Theme.alpha(major ? acc : txt, la(major ? 0.36 : 0.15, light)));
        g2.draw(new Line2D.Double(cx + Math.cos(rad) * rMid, cy + Math.sin(rad) * rMid,
            cx + Math.cos(rad) * (rMid + tLen), cy + Math.sin(rad) * (rMid + tLen)));
      }
    }

    Graphics2D og = (Graphics2D) g2.create();
    Theme.enableAA(og);
    og.translate(cx, cy);
    og.rotate(Math.toRadians(-16.0));
    double erx = Math.max(w, h) * (portrait ? 0.72 : 0.56), ery = u * (portrait ? 0.24 : 0.31);
    og.setStroke(new BasicStroke(lw1 * 1.2f));
    og.setColor(Theme.alpha(acc, la(0.30, light)));
    og.draw(new Ellipse2D.Double(-erx, -ery, erx * 2, ery * 2));
    og.setStroke(new BasicStroke(lw1 * 0.85f));
    og.setColor(Theme.alpha(acc, la(0.15, light)));
    og.draw(new Ellipse2D.Double(-erx * 0.955, -ery * 0.955, erx * 1.91, ery * 1.91));
    double tw = 5.5 * scale, th = 2.6 * scale;
    og.setColor(Theme.alpha(acc, la(0.28, light)));
    for (int deg = 0; deg < 360; deg += 5) {
      if ((deg > 65 && deg < 115) || (deg > 245 && deg < 295)) continue;
      double r = Math.toRadians(deg);
      double mx = erx * 0.9775 * Math.cos(r), my = ery * 0.9775 * Math.sin(r);
      double ang = Math.atan2(ery * 0.9775 * Math.cos(r), -erx * 0.9775 * Math.sin(r));
      Graphics2D tg = (Graphics2D) og.create();
      tg.translate(mx, my); tg.rotate(ang);
      tg.fill(new Rectangle2D.Double(-tw * 0.5, -th * 0.5, tw, th));
      tg.dispose();
    }
    og.dispose();

    if (!portrait && w >= 220) {
      double margin = Math.max(4.0, w * 0.022), railW = Math.max(4.0, w * 0.014);
      double yTop = h * 0.14, yBot = h * 0.86;
      for (double sx : new double[]{margin, w - margin - railW}) {
        g2.setStroke(new BasicStroke(lw1 * 0.85f));
        g2.setPaint(new LinearGradientPaint(0f, (float) yTop, 0f, (float) yBot,
            new float[]{0f, 0.22f, 0.78f, 1f},
            new Color[]{Theme.alpha(txt, 0), Theme.alpha(txt, la(0.12, light)),
                Theme.alpha(txt, la(0.12, light)), Theme.alpha(txt, 0)}));
        g2.draw(new Line2D.Double(sx, yTop, sx, yBot));
        g2.draw(new Line2D.Double(sx + railW, yTop, sx + railW, yBot));
        double step = Math.max(6.0, h * 0.032), sw = railW * 0.44, sh = step * 0.36;
        for (double y = h * 0.18; y < h * 0.82; y += step) {
          double ny = (y - h * 0.5) / (h * 0.34);
          double fade = Math.max(0.0, 1.0 - ny * ny);
          g2.setColor(Theme.alpha(acc, la(0.20 * fade, light)));
          g2.draw(new Rectangle2D.Double(sx + (railW - sw) * 0.5, y - sh * 0.5, sw, sh));
        }
      }
    }

    drawBrackets(g2, w, h, acc, light, lw1);

    // Upper-left ringed planet
    double px = w * (portrait ? 0.21 : 0.175), py = h * (portrait ? 0.145 : 0.245), pr = u * (portrait ? 0.072 : 0.044);
    Graphics2D pg = (Graphics2D) g2.create();
    Theme.enableAA(pg); pg.translate(px, py); pg.rotate(Math.toRadians(-22.0));
    pg.setStroke(new BasicStroke(lw1 * 1.25f)); pg.setColor(Theme.alpha(acc, la(0.36, light)));
    pg.draw(new Arc2D.Double(-pr * 2.25, -pr * 0.62, pr * 4.5, pr * 1.24, 0, 180, Arc2D.OPEN));
    pg.dispose();
    Ellipse2D.Double pSphere = new Ellipse2D.Double(px - pr, py - pr, pr * 2, pr * 2);
    g2.setColor(bg); g2.fill(pSphere);
    Graphics2D pc = (Graphics2D) g2.create();
    Theme.enableAA(pc); pc.clip(pSphere);
    pc.setColor(Theme.alpha(sec, la(0.11, light)));
    pc.fill(new Ellipse2D.Double(px - pr * 1.36, py - pr * 1.18, pr * 2.04, pr * 2.04));
    pc.setStroke(new BasicStroke(lw1 * 0.85f)); pc.setColor(Theme.alpha(sec, la(0.18, light)));
    for (double dy : new double[]{-0.34, 0.28}) {
      Path2D.Double lat = new Path2D.Double();
      lat.moveTo(px - pr, py + pr * dy);
      lat.curveTo(px - pr * 0.3, py + pr * (dy + 0.14), px + pr * 0.3, py + pr * (dy + 0.14), px + pr, py + pr * dy);
      pc.draw(lat);
    }
    pc.dispose();
    g2.setStroke(new BasicStroke(lw1 * 1.3f)); g2.setColor(Theme.alpha(acc, la(0.46, light))); g2.draw(pSphere);
    Graphics2D pf = (Graphics2D) g2.create();
    Theme.enableAA(pf); pf.translate(px, py); pf.rotate(Math.toRadians(-22.0));
    pf.setStroke(new BasicStroke(lw1 * 1.35f)); pf.setColor(Theme.alpha(acc, la(0.58, light)));
    pf.draw(new Arc2D.Double(-pr * 2.25, -pr * 0.62, pr * 4.5, pr * 1.24, 180, 180, Arc2D.OPEN));
    pf.setStroke(new BasicStroke(lw1 * 0.85f)); pf.setColor(Theme.alpha(acc, la(0.30, light)));
    pf.draw(new Arc2D.Double(-pr * 1.92, -pr * 0.53, pr * 3.84, pr * 1.06, 180, 180, Arc2D.OPEN));
    pf.dispose();

    // Upper-right crescent moon
    double mx = w * (portrait ? 0.80 : 0.825), my = h * (portrait ? 0.155 : 0.245), mr = u * (portrait ? 0.048 : 0.030);
    g2.setStroke(new BasicStroke(lw1 * 0.9f)); g2.setColor(Theme.alpha(sec, la(0.20, light)));
    g2.draw(new Ellipse2D.Double(mx - mr * 1.65, my - mr * 1.65, mr * 3.3, mr * 3.3));
    double satA = Math.toRadians(-38.0), satR = Math.max(1.5, 2.5 * scale);
    g2.setColor(Theme.alpha(acc, la(0.62, light)));
    g2.fill(new Ellipse2D.Double(mx + Math.cos(satA) * mr * 1.65 - satR, my + Math.sin(satA) * mr * 1.65 - satR, satR * 2, satR * 2));
    Area crescent = new Area(new Ellipse2D.Double(mx - mr, my - mr, mr * 2, mr * 2));
    crescent.subtract(new Area(new Ellipse2D.Double(mx - mr * 0.44 - mr * 0.92, my - mr * 0.18 - mr * 0.92, mr * 1.84, mr * 1.84)));
    g2.setColor(Theme.alpha(acc, la(0.44, light))); g2.fill(crescent);
    g2.setStroke(new BasicStroke(lw1 * 1.35f)); g2.setColor(Theme.alpha(acc, la(0.66, light)));
    g2.draw(new Arc2D.Double(mx - mr, my - mr, mr * 2, mr * 2, -105, 170, Arc2D.OPEN));

    // Lower-right 35mm cinema reel rosette
    double rx = w * (portrait ? 0.79 : 0.820), ry = h * (portrait ? 0.855 : 0.765), rr = u * (portrait ? 0.095 : 0.062);
    g2.setStroke(new BasicStroke(lw1 * 1.25f)); g2.setColor(Theme.alpha(acc, la(0.36, light)));
    g2.draw(new Ellipse2D.Double(rx - rr, ry - rr, rr * 2, rr * 2));
    g2.setStroke(new BasicStroke(lw1 * 0.85f)); g2.setColor(Theme.alpha(sec, la(0.24, light)));
    g2.draw(new Ellipse2D.Double(rx - rr * 0.88, ry - rr * 0.88, rr * 1.76, rr * 1.76));
    g2.setStroke(new BasicStroke(lw1 * 1.05f)); g2.setColor(Theme.alpha(acc, la(0.44, light)));
    g2.draw(new Ellipse2D.Double(rx - rr * 0.19, ry - rr * 0.19, rr * 0.38, rr * 0.38));
    g2.setColor(Theme.alpha(acc, la(0.56, light)));
    g2.fill(new Ellipse2D.Double(rx - rr * 0.07, ry - rr * 0.07, rr * 0.14, rr * 0.14));
    g2.setStroke(new BasicStroke(lw1)); g2.setColor(Theme.alpha(acc, la(0.30, light)));
    for (int k = 0; k < 5; k++) {
      double a = Math.toRadians(k * 72 - 18);
      double hx = rx + Math.cos(a) * rr * 0.53, hy = ry + Math.sin(a) * rr * 0.53, hr = rr * 0.21;
      g2.draw(new Ellipse2D.Double(hx - hr, hy - hr, hr * 2, hr * 2));
    }

    // Lower-left play-triangle constellation
    double[][] cPts = portrait
        ? new double[][]{{w * 0.15, h * 0.82}, {w * 0.25, h * 0.855}, {w * 0.17, h * 0.895}, {w * 0.30, h * 0.91}}
        : new double[][]{{w * 0.135, h * 0.72}, {w * 0.195, h * 0.765}, {w * 0.145, h * 0.825}, {w * 0.235, h * 0.845}};
    g2.setStroke(new BasicStroke(lw1 * 0.95f)); g2.setColor(Theme.alpha(sec, la(0.26, light)));
    for (int i = 0; i < cPts.length - 1; i++) g2.draw(new Line2D.Double(cPts[i][0], cPts[i][1], cPts[i + 1][0], cPts[i + 1][1]));
    g2.setColor(Theme.alpha(sec, la(0.15, light)));
    g2.draw(new Line2D.Double(cPts[0][0], cPts[0][1], cPts[2][0], cPts[2][1]));
    for (int i = 0; i < cPts.length; i++) {
      double dr = (i == 1 ? 2.6 : 2.0) * scale;
      g2.setColor(Theme.alpha(i == 1 ? acc : sec, la(0.64, light)));
      g2.fill(new Ellipse2D.Double(cPts[i][0] - dr, cPts[i][1] - dr, dr * 2, dr * 2));
    }

    double[][] dStars = {
        {0.285, 0.155, 11, 1, 0.68}, {0.715, 0.145, 9, 0, 0.62}, {0.115, 0.435, 8, 0, 0.52},
        {0.885, 0.445, 10, 1, 0.58}, {0.275, 0.845, 9, 1, 0.56}, {0.710, 0.855, 8, 0, 0.52}, {0.495, 0.105, 7, 1, 0.52}
    };
    for (double[] s : dStars) {
      drawDiamondStar(g2, w * s[0], h * s[1], s[2] * scale, Theme.alpha(s[3] > 0.5 ? acc : sec, la(s[4], light)));
    }
    Random rnd = new Random(2026);
    for (int i = 0; i < 95; i++) {
      double sx = rnd.nextDouble() * w, sy = rnd.nextDouble() * h;
      double rPick = rnd.nextDouble(), aPick = rnd.nextDouble(), cPick = rnd.nextDouble();
      if (Math.abs(sx - cx) < w * 0.24 && Math.abs(sy - cy) < h * 0.20) continue;
      double sr = (0.7 + rPick * 1.1) * scale;
      g2.setColor(Theme.alpha(cPick < 0.32 ? acc : (cPick < 0.72 ? sec : txt), la(0.15 + aPick * 0.36, light)));
      g2.fill(new Ellipse2D.Double(sx - sr, sy - sr, sr * 2, sr * 2));
    }
    g2.setStroke(orig);
  }

  private static void paintBlackHole(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), scale = Math.max(0.45, u / 1080.0);
    float lw1 = (float) Math.max(0.8, 1.1 * scale);
    double cx = w * 0.5, cy = h * 0.5;
    Stroke orig = g2.getStroke();

    g2.setColor(bg); g2.fillRect(0, 0, w, h);
    radialGlow(g2, cx, cy, u * 0.65, Theme.alpha(acc, light ? 12 : 18), w, h);

    double bhR = u * 0.23;
    Graphics2D bg2 = (Graphics2D) g2.create();
    Theme.enableAA(bg2); bg2.translate(cx, cy); bg2.rotate(Math.toRadians(-12.0));

    for (int i = 0; i < 5; i++) {
      double rr = bhR * (1.14 + i * 0.12), al = 0.36 - i * 0.055;
      bg2.setStroke(new BasicStroke((float) Math.max(0.7, (1.4 - i * 0.16) * scale)));
      bg2.setColor(Theme.alpha(i < 3 ? acc : sec, la(al, light)));
      bg2.draw(new Arc2D.Double(-rr, -rr, rr * 2, rr * 2, 12, 156, Arc2D.OPEN));
      double rr2 = rr * 0.94;
      bg2.setColor(Theme.alpha(i >= 2 ? sec : acc, la(al * 0.72, light)));
      bg2.draw(new Arc2D.Double(-rr2, -rr2, rr2 * 2, rr2 * 2, 196, 148, Arc2D.OPEN));
    }
    for (int i = 0; i < 7; i++) {
      double rx = bhR * (1.95 + i * 0.34), ry = bhR * (0.28 + i * 0.055);
      bg2.setStroke(new BasicStroke((float) Math.max(0.7, (1.35 - i * 0.12) * scale)));
      bg2.setColor(Theme.alpha(i % 2 == 0 ? acc : sec, la(0.38 - i * 0.042, light)));
      bg2.draw(new Arc2D.Double(-rx, -ry, rx * 2, ry * 2, 0, 180, Arc2D.OPEN));
    }
    double er = bhR * 1.02;
    bg2.setColor(bg); bg2.fill(new Ellipse2D.Double(-er, -er, er * 2, er * 2));
    bg2.setStroke(new BasicStroke((float) (1.6 * scale))); bg2.setColor(Theme.alpha(acc, la(0.64, light)));
    bg2.draw(new Ellipse2D.Double(-er, -er, er * 2, er * 2));
    double er2 = bhR * 1.07;
    bg2.setStroke(new BasicStroke((float) (0.85 * scale))); bg2.setColor(Theme.alpha(txt, la(0.24, light)));
    bg2.draw(new Ellipse2D.Double(-er2, -er2, er2 * 2, er2 * 2));
    for (int i = 0; i < 7; i++) {
      double rx = bhR * (1.95 + i * 0.34), ry = bhR * (0.28 + i * 0.055);
      bg2.setStroke(new BasicStroke((float) Math.max(0.7, (1.45 - i * 0.12) * scale)));
      bg2.setColor(Theme.alpha(i < 4 ? acc : sec, la(0.50 - i * 0.052, light)));
      bg2.draw(new Arc2D.Double(-rx, -ry, rx * 2, ry * 2, 180, 180, Arc2D.OPEN));
    }
    double orx = bhR * 3.85, ory = bhR * 0.58, tw = 5.6 * scale, th = 2.4 * scale;
    bg2.setColor(Theme.alpha(acc, la(0.32, light)));
    for (int deg = 10; deg < 170; deg += 8) {
      double rad = Math.toRadians(deg);
      double mx = orx * Math.cos(rad), my = ory * Math.sin(rad);
      double ang = Math.atan2(ory * Math.cos(rad), -orx * Math.sin(rad));
      Graphics2D tg = (Graphics2D) bg2.create();
      tg.translate(mx, my); tg.rotate(ang);
      tg.fill(new Rectangle2D.Double(-tw * 0.5, -th * 0.5, tw, th));
      tg.dispose();
    }
    bg2.dispose();

    drawBrackets(g2, w, h, acc, light, lw1);
    for (double[] s : new double[][]{{0.14, 0.22, 10, 1}, {0.85, 0.20, 9, 0}, {0.16, 0.80, 8, 0}, {0.84, 0.79, 10, 1}}) {
      drawDiamondStar(g2, w * s[0], h * s[1], s[2] * scale, Theme.alpha(s[3] > 0.5 ? acc : sec, la(0.64, light)));
    }
    Random rnd = new Random(101);
    for (int i = 0; i < 100; i++) {
      double sx = rnd.nextDouble() * w, sy = rnd.nextDouble() * h;
      double rPick = rnd.nextDouble(), aPick = rnd.nextDouble(), cPick = rnd.nextDouble();
      if (Math.hypot(sx - cx, sy - cy) < bhR * 1.15) continue;
      double sr = (0.65 + rPick * 1.1) * scale;
      g2.setColor(Theme.alpha(cPick < 0.35 ? acc : (cPick < 0.72 ? sec : txt), la(0.16 + aPick * 0.38, light)));
      g2.fill(new Ellipse2D.Double(sx - sr, sy - sr, sr * 2, sr * 2));
    }
    g2.setStroke(orig);
  }

  private static void paintMilkyWay(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), scale = Math.max(0.45, u / 1080.0);
    float lw1 = (float) Math.max(0.8, 1.1 * scale);
    double cx = w * 0.5, cy = h * 0.5;
    Stroke orig = g2.getStroke();

    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    for (int i = -4; i <= 4; i++) {
      double off = i * u * 0.042, al = Math.max(0.08, 0.28 - Math.abs(i) * 0.04);
      g2.setStroke(new BasicStroke((float) ((i == 0 ? 1.25 : 0.9) * scale)));
      g2.setColor(Theme.alpha(i == 0 ? acc : sec, la(al, light)));
      Path2D.Double p = new Path2D.Double();
      p.moveTo(-w * 0.05, h * 0.88 + off);
      p.curveTo(w * 0.32, h * 0.68 + off * 0.85, w * 0.64, h * 0.34 + off * 0.85, w * 1.05, h * 0.12 + off);
      g2.draw(p);
    }

    Random rnd = new Random(777);
    for (int i = 0; i < 420; i++) {
      double t = rnd.nextDouble(), gx = t * w;
      double gy = h * (0.86 - 0.72 * t) + rnd.nextGaussian() * u * 0.13;
      double rPick = rnd.nextDouble(), cPick = rnd.nextDouble(), aPick = rnd.nextDouble();
      if (gy < 0 || gy > h) continue;
      boolean inCenter = Math.abs(gx - cx) < w * 0.24 && Math.abs(gy - cy) < h * 0.20;
      double sr = (0.6 + rPick * rPick * 1.8) * scale;
      g2.setColor(Theme.alpha(cPick < 0.38 ? acc : (cPick < 0.80 ? sec : txt), la((0.18 + aPick * 0.54) * (inCenter ? 0.38 : 1.0), light)));
      g2.fill(new Ellipse2D.Double(gx - sr, gy - sr, sr * 2, sr * 2));
    }
    for (int i = 0; i < 90; i++) {
      double sx = rnd.nextDouble() * w, sy = rnd.nextDouble() * h, sr = (0.6 + rnd.nextDouble()) * scale;
      g2.setColor(Theme.alpha(txt, la(0.12 + rnd.nextDouble() * 0.24, light)));
      g2.fill(new Ellipse2D.Double(sx - sr, sy - sr, sr * 2, sr * 2));
    }

    double[][][] consts = {
        {{0.11, 0.26}, {0.18, 0.20}, {0.26, 0.23}, {0.21, 0.33}, {0.14, 0.37}},
        {{0.74, 0.73}, {0.81, 0.67}, {0.89, 0.72}, {0.83, 0.82}, {0.76, 0.84}}
    };
    for (double[][] pts : consts) {
      g2.setStroke(new BasicStroke(lw1 * 0.95f)); g2.setColor(Theme.alpha(sec, la(0.32, light)));
      for (int i = 0; i < pts.length - 1; i++) g2.draw(new Line2D.Double(w * pts[i][0], h * pts[i][1], w * pts[i + 1][0], h * pts[i + 1][1]));
      g2.setColor(Theme.alpha(sec, la(0.16, light)));
      g2.draw(new Line2D.Double(w * pts[1][0], h * pts[1][1], w * pts[3][0], h * pts[3][1]));
      for (int i = 0; i < pts.length; i++) {
        if (i == 1) drawDiamondStar(g2, w * pts[i][0], h * pts[i][1], 9.0 * scale, Theme.alpha(acc, la(0.76, light)));
        else {
          double dr = 2.3 * scale;
          g2.setColor(Theme.alpha(i == 3 ? acc : sec, la(0.65, light)));
          g2.fill(new Ellipse2D.Double(w * pts[i][0] - dr, h * pts[i][1] - dr, dr * 2, dr * 2));
        }
      }
    }
    for (double[] s : new double[][]{{0.16, 0.76, 11, 1}, {0.31, 0.64, 8, 0}, {0.69, 0.31, 10, 1}, {0.84, 0.19, 12, 1}, {0.78, 0.26, 7, 0}}) {
      drawDiamondStar(g2, w * s[0], h * s[1], s[2] * scale, Theme.alpha(s[3] > 0.5 ? acc : sec, la(0.76, light)));
    }
    drawBrackets(g2, w, h, acc, light, lw1);
    g2.setStroke(orig);
  }

  private static void paintRingedPlanet(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    boolean portrait = h > w * 1.15;
    double u = Math.min(w, h), scale = Math.max(0.45, u / 1080.0);
    float lw1 = (float) Math.max(0.8, 1.1 * scale);
    Stroke orig = g2.getStroke();

    g2.setColor(bg); g2.fillRect(0, 0, w, h);
    double px = w * (portrait ? 0.72 : 0.76), py = h * (portrait ? 0.78 : 0.68), pr = u * (portrait ? 0.28 : 0.22);
    radialGlow(g2, px, py, pr * 2.5, Theme.alpha(acc, light ? 11 : 16), w, h);

    double tilt = Math.toRadians(-21.0);
    double[] ringRadii = {1.42, 1.56, 1.72, 1.88, 2.12, 2.28, 2.42};

    Graphics2D brg = (Graphics2D) g2.create();
    Theme.enableAA(brg); brg.translate(px, py); brg.rotate(tilt);
    for (int i = 0; i < ringRadii.length; i++) {
      double rx = pr * ringRadii[i], ry = rx * 0.27;
      boolean major = (i == 2 || i == 4);
      brg.setStroke(new BasicStroke((float) ((major ? 1.35 : 0.9) * scale)));
      brg.setColor(Theme.alpha(i < 4 ? acc : sec, la(major ? 0.36 : 0.22, light)));
      brg.draw(new Arc2D.Double(-rx, -ry, rx * 2, ry * 2, 0, 180, Arc2D.OPEN));
    }
    brg.dispose();

    Ellipse2D.Double sphere = new Ellipse2D.Double(px - pr, py - pr, pr * 2, pr * 2);
    g2.setColor(bg); g2.fill(sphere);
    Graphics2D sc = (Graphics2D) g2.create();
    Theme.enableAA(sc); sc.clip(sphere);
    sc.setColor(Theme.alpha(sec, la(0.10, light)));
    sc.fill(new Ellipse2D.Double(px - pr * 0.68, py - pr * 0.78, pr * 2.04, pr * 2.04));
    sc.setStroke(new BasicStroke((float) (0.95 * scale)));
    for (double[] l : new double[][]{{-0.52, 0.14}, {-0.22, 0.20}, {0.06, 0.14}, {0.34, 0.18}}) {
      sc.setColor(Theme.alpha(sec, la(l[1], light)));
      Path2D.Double lp = new Path2D.Double();
      lp.moveTo(px - pr, py + pr * l[0]);
      lp.curveTo(px - pr * 0.3, py + pr * (l[0] + 0.14), px + pr * 0.3, py + pr * (l[0] + 0.14), px + pr, py + pr * l[0]);
      sc.draw(lp);
    }
    sc.dispose();

    g2.setStroke(new BasicStroke((float) (1.35 * scale))); g2.setColor(Theme.alpha(acc, la(0.46, light))); g2.draw(sphere);
    g2.setStroke(new BasicStroke((float) (2.0 * scale))); g2.setColor(Theme.alpha(acc, la(0.74, light)));
    g2.draw(new Arc2D.Double(px - pr, py - pr, pr * 2, pr * 2, 75, 140, Arc2D.OPEN));

    Graphics2D frg = (Graphics2D) g2.create();
    Theme.enableAA(frg); frg.translate(px, py); frg.rotate(tilt);
    for (int i = 0; i < ringRadii.length; i++) {
      double rx = pr * ringRadii[i], ry = rx * 0.27;
      boolean major = (i == 2 || i == 4);
      frg.setStroke(new BasicStroke((float) ((major ? 1.5 : 0.95) * scale)));
      frg.setColor(Theme.alpha(i < 4 ? acc : sec, la(major ? 0.58 : 0.30, light)));
      frg.draw(new Arc2D.Double(-rx, -ry, rx * 2, ry * 2, 180, 180, Arc2D.OPEN));
    }
    double rft = 2.00, tw = 6.0 * scale, th = 2.6 * scale;
    frg.setColor(Theme.alpha(acc, la(0.40, light)));
    for (int deg = 8; deg < 174; deg += 6) {
      double rad = Math.toRadians(deg);
      double mx = pr * rft * Math.cos(rad), my = pr * rft * 0.27 * Math.sin(rad);
      double ang = Math.atan2(pr * rft * 0.27 * Math.cos(rad), -pr * rft * Math.sin(rad));
      Graphics2D tg = (Graphics2D) frg.create();
      tg.translate(mx, my); tg.rotate(ang);
      tg.fill(new Rectangle2D.Double(-tw * 0.5, -th * 0.5, tw, th));
      tg.dispose();
    }
    frg.dispose();

    double mx = w * (portrait ? 0.20 : 0.16), my = h * (portrait ? 0.16 : 0.24), mr = u * (portrait ? 0.042 : 0.026);
    g2.setStroke(new BasicStroke((float) (0.9 * scale))); g2.setColor(Theme.alpha(sec, la(0.22, light)));
    g2.draw(new Ellipse2D.Double(mx - mr * 1.8, my - mr * 1.8, mr * 3.6, mr * 3.6));
    g2.setStroke(new BasicStroke((float) (1.25 * scale))); g2.setColor(Theme.alpha(acc, la(0.48, light)));
    g2.draw(new Ellipse2D.Double(mx - mr, my - mr, mr * 2, mr * 2));

    drawBrackets(g2, w, h, acc, light, lw1);
    for (double[] s : new double[][]{{0.27, 0.17, 10, 1}, {0.12, 0.56, 8, 0}, {0.85, 0.18, 11, 1}, {0.64, 0.16, 7, 0}, {0.22, 0.80, 9, 1}}) {
      drawDiamondStar(g2, w * s[0], h * s[1], s[2] * scale, Theme.alpha(s[3] > 0.5 ? acc : sec, la(0.68, light)));
    }
    Random rnd = new Random(303);
    for (int i = 0; i < 90; i++) {
      double sx = rnd.nextDouble() * w, sy = rnd.nextDouble() * h;
      double rPick = rnd.nextDouble(), aPick = rnd.nextDouble(), cPick = rnd.nextDouble();
      if (Math.hypot(sx - px, sy - py) < pr * 1.05) continue;
      double sr = (0.65 + rPick * 1.05) * scale;
      g2.setColor(Theme.alpha(cPick < 0.34 ? acc : (cPick < 0.68 ? sec : txt), la(0.16 + aPick * 0.36, light)));
      g2.fill(new Ellipse2D.Double(sx - sr, sy - sr, sr * 2, sr * 2));
    }
    g2.setStroke(orig);
  }

  private static void paintStarfield(Graphics2D g2, int w, int h) {
    g2.setColor(Theme.BG);
    g2.fillRect(0, 0, w, h);
    Color glow = Theme.isLight() ? Theme.blend(Theme.BG, Theme.GOLD, 0.10f) : Theme.blend(Theme.BG, Theme.INDIGO, 0.12f);
    radialGlow(g2, w * 0.5, h * 0.45, Math.max(w, h) * 0.6, glow, w, h);
    radialGlow(g2, w * 0.5, h * 1.1, Math.max(w, h) * 0.5, Theme.alpha(Theme.GOLD, Theme.isLight() ? 30 : 40), w, h);
    Random rnd = new Random(7);
    Color star = Theme.isLight() ? Theme.alpha(Theme.TEXT, 60) : Color.WHITE;
    for (int i = 0; i < 180; i++) {
      double sx = rnd.nextDouble() * w, sy = rnd.nextDouble() * h, sz = 0.6 + rnd.nextDouble() * 1.8;
      g2.setColor(Theme.alpha(star, 25 + rnd.nextInt(Theme.isLight() ? 60 : 150)));
      g2.fill(new Ellipse2D.Double(sx, sy, sz, sz));
    }
  }

  // ---- Sci-Fi ---------------------------------------------------------------------------------------

  /** Warp Speed: curved console framing + radial warp streaks + a chevron. */
  private static void paintWarpSpeed(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5, cy = h * 0.5;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    Random rnd = new Random(1701);
    for (int i = 0; i < 110; i++) {
      double ang = rnd.nextDouble() * Math.PI * 2;
      double r0 = u * (0.28 + rnd.nextDouble() * 0.38);
      double len = u * (0.06 + rnd.nextDouble() * 0.24);
      double cPick = rnd.nextDouble(), aPick = rnd.nextDouble(), wPick = rnd.nextDouble();
      Color col = cPick < 0.35 ? acc : (cPick < 0.72 ? sec : txt);
      int al = la(0.18 + aPick * 0.34, light);
      float x0 = (float) (cx + Math.cos(ang) * r0), y0 = (float) (cy + Math.sin(ang) * r0);
      float x1 = (float) (cx + Math.cos(ang) * (r0 + len)), y1 = (float) (cy + Math.sin(ang) * (r0 + len));
      if (Math.hypot(x1 - x0, y1 - y0) < 1f) continue;
      g2.setPaint(new LinearGradientPaint(x0, y0, x1, y1,
          new float[]{0f, 0.35f, 1f}, new Color[]{Theme.alpha(col, 0), Theme.alpha(col, al), Theme.alpha(col, al / 4)}));
      g2.setStroke(new BasicStroke((float) ((0.9 + wPick * 1.1) * s)));
      g2.draw(new Line2D.Float(x0, y0, x1, y1));
    }

    double pad = u * 0.055, cr = u * 0.065;
    g2.setStroke(new BasicStroke((float) (3.0 * s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(Theme.alpha(acc, la(0.40, light)));
    Path2D.Double tl = new Path2D.Double();
    tl.moveTo(pad, h * 0.30); tl.lineTo(pad, pad + cr);
    tl.quadTo(pad, pad, pad + cr, pad); tl.lineTo(w * 0.26, pad);
    g2.draw(tl);
    g2.setStroke(new BasicStroke((float) (4.5 * s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(Theme.alpha(sec, la(0.42, light)));
    g2.draw(new Line2D.Double(w * 0.28, pad, w * 0.33, pad));
    g2.setColor(Theme.alpha(acc, la(0.32, light)));
    g2.draw(new Line2D.Double(w * 0.35, pad, w * 0.38, pad));

    g2.setStroke(new BasicStroke((float) (3.0 * s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(Theme.alpha(sec, la(0.38, light)));
    Path2D.Double br = new Path2D.Double();
    br.moveTo(w - pad, h * 0.70); br.lineTo(w - pad, h - pad - cr);
    br.quadTo(w - pad, h - pad, w - pad - cr, h - pad); br.lineTo(w * 0.74, h - pad);
    g2.draw(br);
    g2.setStroke(new BasicStroke((float) (4.5 * s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setColor(Theme.alpha(acc, la(0.42, light)));
    g2.draw(new Line2D.Double(w * 0.72, h - pad, w * 0.66, h - pad));

    // Sleek delta chevron in lower-left
    double dx = w * 0.14, dy = h * 0.80, ds = u * 0.065;
    Path2D.Double delta = new Path2D.Double();
    delta.moveTo(dx, dy - ds);
    delta.curveTo(dx + ds * 0.35, dy - ds * 0.1, dx + ds * 0.55, dy + ds * 0.45, dx + ds * 0.62, dy + ds * 0.85);
    delta.curveTo(dx + ds * 0.18, dy + ds * 0.42, dx - ds * 0.08, dy + ds * 0.36, dx - ds * 0.58, dy + ds * 0.85);
    delta.curveTo(dx - ds * 0.48, dy + ds * 0.25, dx - ds * 0.25, dy - ds * 0.35, dx, dy - ds);
    g2.setStroke(new BasicStroke((float) (1.45 * s)));
    g2.setColor(Theme.alpha(acc, la(0.42, light)));
    g2.draw(delta);
    drawDiamondStar(g2, dx + ds * 0.04, dy + ds * 0.02, 8.0 * s, Theme.alpha(acc, la(0.65, light)));
    g2.setStroke(orig);
  }

  /** Hyperspace: radial jump streaks + an orbital station wireframe + twin suns. */
  private static void paintHyperspace(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5, cy = h * 0.48;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    Random rnd = new Random(1977);
    for (int i = 0; i < 180; i++) {
      double ang = rnd.nextDouble() * Math.PI * 2;
      double r0 = u * (0.24 + rnd.nextDouble() * 0.45);
      double r1 = r0 + u * (0.09 + rnd.nextDouble() * 0.34);
      double cPick = rnd.nextDouble(), aPick = rnd.nextDouble(), wPick = rnd.nextDouble();
      Color col = cPick < 0.62 ? sec : (cPick < 0.84 ? txt : acc);
      int al = la(0.16 + aPick * 0.38, light);
      float x0 = (float) (cx + Math.cos(ang) * r0), y0 = (float) (cy + Math.sin(ang) * r0);
      float x1 = (float) (cx + Math.cos(ang) * r1), y1 = (float) (cy + Math.sin(ang) * r1);
      if (Math.hypot(x1 - x0, y1 - y0) < 1f) continue;
      g2.setPaint(new LinearGradientPaint(x0, y0, x1, y1,
          new float[]{0f, 0.85f, 1f}, new Color[]{Theme.alpha(col, 0), Theme.alpha(col, al), Theme.alpha(col, 0)}));
      g2.setStroke(new BasicStroke((float) ((0.8 + wPick * 1.5) * s)));
      g2.draw(new Line2D.Float(x0, y0, x1, y1));
    }

    // Orbital station wireframe upper-right
    double sx = w * 0.84, sy = h * 0.22, sr = u * 0.088;
    g2.setColor(bg); g2.fill(new Ellipse2D.Double(sx - sr, sy - sr, sr * 2, sr * 2));
    g2.setStroke(new BasicStroke((float) (1.25 * s))); g2.setColor(Theme.alpha(sec, la(0.38, light)));
    g2.draw(new Ellipse2D.Double(sx - sr, sy - sr, sr * 2, sr * 2));
    g2.setStroke(new BasicStroke((float) (1.0 * s))); g2.setColor(Theme.alpha(acc, la(0.40, light)));
    g2.draw(new Line2D.Double(sx - sr, sy - 2.0 * s, sx + sr, sy - 2.0 * s));
    g2.draw(new Line2D.Double(sx - sr, sy + 2.0 * s, sx + sr, sy + 2.0 * s));
    double dx = sx - sr * 0.32, dy = sy - sr * 0.34, dr = sr * 0.27;
    g2.draw(new Ellipse2D.Double(dx - dr, dy - dr, dr * 2, dr * 2));
    g2.setColor(Theme.alpha(acc, la(0.48, light)));
    g2.draw(new Ellipse2D.Double(dx - dr * 0.32, dy - dr * 0.32, dr * 0.64, dr * 0.64));

    // Twin suns lower-left
    g2.setStroke(new BasicStroke((float) (1.3 * s)));
    double rA = u * 0.036, rB = u * 0.024;
    g2.setColor(Theme.alpha(acc, la(0.48, light)));
    g2.draw(new Ellipse2D.Double(w * 0.13 - rA, h * 0.80 - rA, rA * 2, rA * 2));
    g2.setColor(Theme.alpha(sec, la(0.36, light)));
    g2.draw(new Ellipse2D.Double(w * 0.195 - rB, h * 0.84 - rB, rB * 2, rB * 2));
    g2.setStroke(new BasicStroke((float) (1.0 * s))); g2.setColor(Theme.alpha(acc, la(0.24, light)));
    g2.draw(new Line2D.Double(w * 0.06, h * 0.875, w * 0.28, h * 0.875));
    g2.setStroke(orig);
  }

  /** Monolith: a tall slab + vertical planetary alignment + an optical iris. */
  private static void paintMonolith(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5, cy = h * 0.5;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    double R = w * 1.9;
    g2.setStroke(new BasicStroke((float) (1.6 * s))); g2.setColor(Theme.alpha(sec, la(0.40, light)));
    g2.draw(new Arc2D.Double(cx - R, h * 0.86, R * 2, R * 2, 65, 50, Arc2D.OPEN));

    double sr = u * 0.048;
    g2.setStroke(new BasicStroke((float) (1.25 * s))); g2.setColor(Theme.alpha(acc, la(0.48, light)));
    g2.draw(new Ellipse2D.Double(cx - sr, h * 0.12 - sr, sr * 2, sr * 2));
    g2.setStroke(new BasicStroke((float) (0.85 * s))); g2.setColor(Theme.alpha(txt, la(0.16, light)));
    g2.draw(new Line2D.Double(cx, h * 0.02, cx, h * 0.22));
    g2.draw(new Line2D.Double(cx, h * 0.78, cx, h * 0.96));

    // 1:4:9 monolith slab on left
    double mw = u * 0.075, mh = u * 0.34, mx = w * 0.14 - mw * 0.5, my = cy - mh * 0.5;
    g2.setColor(Theme.alpha(txt, la(0.05, light))); g2.fill(new Rectangle2D.Double(mx, my, mw, mh));
    g2.setStroke(new BasicStroke((float) (1.4 * s))); g2.setColor(Theme.alpha(acc, la(0.50, light)));
    g2.draw(new Rectangle2D.Double(mx, my, mw, mh));
    g2.setStroke(new BasicStroke((float) (0.85 * s))); g2.setColor(Theme.alpha(acc, la(0.24, light)));
    g2.draw(new Line2D.Double(mx, my + mh * 0.25, mx + mw, my + mh * 0.25));

    // HAL optical iris on right
    double hx = w * 0.85, hy = cy, hr = u * 0.078;
    double[][] rings = {{1.0, 1.4, 0, 0.30}, {0.82, 1.1, 1, 0.28}, {0.58, 1.3, 2, 0.48}, {0.30, 1.2, 2, 0.64}};
    for (double[] r : rings) {
      double rr = hr * r[0];
      Color col = r[2] == 0 ? txt : (r[2] == 1 ? sec : acc);
      g2.setStroke(new BasicStroke((float) (r[1] * s))); g2.setColor(Theme.alpha(col, la(r[3], light)));
      g2.draw(new Ellipse2D.Double(hx - rr, hy - rr, rr * 2, rr * 2));
    }
    double core = hr * 0.11;
    g2.setColor(Theme.alpha(acc, la(0.82, light)));
    g2.fill(new Ellipse2D.Double(hx - core, hy - core, core * 2, core * 2));

    Random rnd = new Random(2001);
    for (int i = 0; i < 95; i++) {
      double sx = rnd.nextDouble() * w, sy = rnd.nextDouble() * h * 0.84;
      double rPick = rnd.nextDouble(), cPick = rnd.nextDouble(), aPick = rnd.nextDouble();
      if (Math.abs(sx - cx) < w * 0.24 && Math.abs(sy - cy) < h * 0.22) continue;
      double rad = (0.7 + rPick * 1.1) * s;
      g2.setColor(Theme.alpha(cPick < 0.35 ? acc : txt, la(0.16 + aPick * 0.36, light)));
      g2.fill(new Ellipse2D.Double(sx - rad, sy - rad, rad * 2, rad * 2));
    }
    g2.setStroke(orig);
  }

  /** Deep Space Radar: retro concentric radar + contact pings + telemetry. */
  private static void paintDeepRadar(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5, rx = cx, ry = h * 0.96;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    g2.setStroke(new BasicStroke((float) (0.7 * s))); g2.setColor(Theme.alpha(txt, la(0.035, light)));
    double step = Math.max(8.0, u * 0.014);
    for (double y = 0; y < h; y += step) g2.draw(new Line2D.Double(0, y, w, y));

    for (int i = 1; i <= 6; i++) {
      double rr = u * (0.20 * i);
      g2.setStroke(new BasicStroke((float) ((i % 2 == 0 ? 1.3 : 0.9) * s)));
      g2.setColor(Theme.alpha(i == 4 ? acc : sec, la(i == 4 ? 0.30 : 0.16, light)));
      g2.draw(new Arc2D.Double(rx - rr, ry - rr, rr * 2, rr * 2, 15, 150, Arc2D.OPEN));
    }
    g2.setStroke(new BasicStroke((float) (0.85 * s))); g2.setColor(Theme.alpha(sec, la(0.16, light)));
    for (int deg : new int[]{-150, -130, -110, -70, -50, -30}) {
      double rad = Math.toRadians(deg);
      g2.draw(new Line2D.Double(rx + Math.cos(rad) * u * 0.18, ry + Math.sin(rad) * u * 0.18,
          rx + Math.cos(rad) * u * 1.15, ry + Math.sin(rad) * u * 1.15));
    }
    for (double[] b : new double[][]{{w * 0.22, h * 0.28}, {w * 0.78, h * 0.34}}) {
      double dot = 4.0 * s;
      g2.setColor(Theme.alpha(acc, la(0.80, light)));
      g2.fill(new Ellipse2D.Double(b[0] - dot, b[1] - dot, dot * 2, dot * 2));
      g2.setStroke(new BasicStroke((float) (1.1 * s)));
      for (double[] p : new double[][]{{14.0, 0.46}, {26.0, 0.24}}) {
        double pr = p[0] * s;
        g2.setColor(Theme.alpha(acc, la(p[1], light)));
        g2.draw(new Ellipse2D.Double(b[0] - pr, b[1] - pr, pr * 2, pr * 2));
      }
    }
    double pad = u * 0.055;
    g2.setStroke(new BasicStroke((float) (1.1 * s))); g2.setColor(Theme.alpha(acc, la(0.32, light)));
    for (int i = 0; i < 10; i++) {
      double tx = pad + i * 14.0 * s, tl = (i % 5 == 0 ? 12.0 : 6.0) * s;
      g2.draw(new Line2D.Double(tx, pad, tx, pad + tl));
      g2.draw(new Line2D.Double(w - tx, h - pad, w - tx, h - pad - tl));
    }
    g2.setStroke(orig);
  }

  /** Desert Planet: layered dunes under a giant sun & twin moons + a heat shimmer. */
  private static void paintDesertPlanet(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    double sx = w * 0.78, sy = h * 0.24, sr = u * 0.105;
    for (double[] r : new double[][]{{1.0, 1.5, 0.54}, {1.35, 1.0, 0.26}, {1.75, 0.85, 0.14}}) {
      double rr = sr * r[0];
      g2.setStroke(new BasicStroke((float) (r[1] * s))); g2.setColor(Theme.alpha(acc, la(r[2], light)));
      g2.draw(new Ellipse2D.Double(sx - rr, sy - rr, rr * 2, rr * 2));
    }
    g2.setStroke(new BasicStroke((float) (1.2 * s)));
    double m1 = u * 0.032, m2 = u * 0.015;
    g2.setColor(Theme.alpha(sec, la(0.38, light))); g2.draw(new Ellipse2D.Double(w * 0.18 - m1, h * 0.22 - m1, m1 * 2, m1 * 2));
    g2.setColor(Theme.alpha(acc, la(0.44, light))); g2.draw(new Ellipse2D.Double(w * 0.24 - m2, h * 0.18 - m2, m2 * 2, m2 * 2));

    double[][] dunes = {
        {0.75, 0.67, 0.78, 0.71, 0.24, 0},
        {0.82, 0.74, 0.85, 0.79, 0.38, 1},
        {0.89, 0.84, 0.92, 0.86, 0.54, 1}
    };
    for (double[] d : dunes) {
      Color col = d[5] > 0.5 ? acc : sec;
      Path2D.Double fill = new Path2D.Double();
      fill.moveTo(0, h * d[0]); fill.curveTo(w * 0.30, h * d[1], w * 0.68, h * d[2], w, h * d[3]);
      fill.lineTo(w, h); fill.lineTo(0, h); fill.closePath();
      g2.setColor(Theme.alpha(col, la(d[4] * 0.12, light))); g2.fill(fill);
      Path2D.Double ridge = new Path2D.Double();
      ridge.moveTo(0, h * d[0]); ridge.curveTo(w * 0.30, h * d[1], w * 0.68, h * d[2], w, h * d[3]);
      g2.setStroke(new BasicStroke((float) (1.45 * s))); g2.setColor(Theme.alpha(col, la(d[4], light))); g2.draw(ridge);
    }

    Random rnd = new Random(1965);
    for (int i = 0; i < 110; i++) {
      double px = rnd.nextDouble() * w, py = h * (0.15 + rnd.nextDouble() * 0.75);
      double rPick = rnd.nextDouble(), cPick = rnd.nextDouble(), aPick = rnd.nextDouble();
      if (Math.abs(px - w * 0.5) < w * 0.23 && Math.abs(py - h * 0.48) < h * 0.20) continue;
      double pr = (0.7 + rPick * 1.2) * s;
      g2.setColor(Theme.alpha(cPick < 0.7 ? acc : sec, la(0.18 + aPick * 0.38, light)));
      g2.fill(new Ellipse2D.Double(px - pr, py - pr, pr * 2, pr * 2));
    }
    g2.setStroke(orig);
  }

  /** Neon Rain: a perspective grid + flanking skyline + neon rain. */
  private static void paintCyberNoir(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5, hy = h * 0.78;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    g2.setStroke(new BasicStroke((float) (0.95 * s)));
    g2.setColor(Theme.alpha(sec, la(0.22, light)));
    for (int k = -9; k <= 9; k++) g2.draw(new Line2D.Double(cx + k * w * 0.045, hy, cx + k * w * 0.16, h));
    for (int j = 1; j <= 5; j++) {
      double gy = hy + Math.pow(j / 5.0, 1.7) * (h - hy);
      g2.setColor(Theme.alpha(j == 1 ? acc : sec, la(j == 1 ? 0.38 : 0.20, light)));
      g2.draw(new Line2D.Double(0, gy, w, gy));
    }

    g2.setStroke(new BasicStroke((float) (1.2 * s))); g2.setColor(Theme.alpha(acc, la(0.32, light)));
    double[][] towers = {
        {0.03, 0.05, 0.26}, {0.09, 0.04, 0.19}, {0.14, 0.06, 0.31}, {0.21, 0.035, 0.14},
        {0.76, 0.04, 0.16}, {0.81, 0.055, 0.29}, {0.88, 0.045, 0.21}, {0.93, 0.05, 0.25}
    };
    for (double[] t : towers) g2.draw(new Rectangle2D.Double(w * t[0], hy - h * t[2], w * t[1], h * t[2]));

    Random rnd = new Random(2049);
    g2.setStroke(new BasicStroke((float) (0.95 * s)));
    for (int i = 0; i < 90; i++) {
      double rx = rnd.nextDouble() * w, ry = rnd.nextDouble() * hy * 0.92;
      double lPick = rnd.nextDouble(), cPick = rnd.nextDouble(), aPick = rnd.nextDouble();
      if (Math.abs(rx - cx) < w * 0.25 && Math.abs(ry - h * 0.45) < h * 0.22) continue;
      double rl = u * (0.03 + lPick * 0.07);
      g2.setColor(Theme.alpha(cPick < 0.42 ? acc : sec, la(0.18 + aPick * 0.28, light)));
      g2.draw(new Line2D.Double(rx, ry, rx - rl * 0.25, ry + rl));
    }
    g2.setStroke(orig);
  }

  /** Digital Rain: cascading geometric glyph columns around the outer edge. */
  private static void paintDigitalRain(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    Random rnd = new Random(1999);
    int cols = 42;
    double stepX = (double) w / cols, segH = u * 0.022, gw = 4.2 * s;
    g2.setStroke(new BasicStroke((float) (1.3 * s)));
    for (int c = 0; c < cols; c++) {
      double x = (c + 0.5) * stepX;
      double cd = Math.abs(x - cx) / (w * 0.5);
      double fade = 0.22 + 0.78 * Math.pow(cd, 1.2);
      double yHead = (0.18 + rnd.nextDouble() * 0.76) * h;
      int nSegs = 6 + rnd.nextInt(11);
      Color baseCol = rnd.nextDouble() < 0.70 ? acc : sec;

      double dot = 2.2 * s;
      g2.setColor(Theme.alpha(txt, la(0.58 * fade, light)));
      g2.fill(new Ellipse2D.Double(x - dot, yHead - dot, dot * 2, dot * 2));

      for (int k = 1; k < nSegs; k++) {
        double yk = yHead - k * segH;
        if (yk < 0) break;
        g2.setColor(Theme.alpha(baseCol, la((1.0 - (double) k / nSegs) * 0.44 * fade, light)));
        int kind = (c * 13 + k * 7) & 3;
        if (kind == 0) g2.draw(new Line2D.Double(x - gw, yk, x + gw, yk));
        else if (kind == 1) g2.draw(new Rectangle2D.Double(x - gw * 0.65, yk - gw * 0.65, gw * 1.3, gw * 1.3));
        else if (kind == 2) g2.draw(new Line2D.Double(x, yk - gw, x, yk + gw));
        else {
          Path2D.Double z = new Path2D.Double();
          z.moveTo(x - gw * 0.7, yk - gw * 0.5); z.lineTo(x + gw * 0.7, yk - gw * 0.5); z.lineTo(x - gw * 0.7, yk + gw * 0.5);
          g2.draw(z);
        }
      }
    }
    g2.setStroke(orig);
  }

  // ---- Comic ----------------------------------------------------------------------------------------

  /** Comic Panels: panel gutters + halftone corners + action lines. */
  private static void paintComicHalftone(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO, txt = Theme.TEXT;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5, cy = h * 0.5;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    double dotStep = Math.max(12.0, u * 0.022), maxR = u * 0.46;
    double[][] origins = {{0, 0, 1}, {w, h, 0}};
    for (double[] o : origins) {
      Color col = o[2] > 0.5 ? acc : sec;
      for (double y = 0; y <= h; y += dotStep) {
        for (double x = 0; x <= w; x += dotStep) {
          double d = Math.hypot(x - o[0], y - o[1]);
          if (d < maxR) {
            double t = 1.0 - d / maxR;
            double dr = (0.8 + t * 3.4) * s;
            g2.setColor(Theme.alpha(col, la(0.08 + 0.26 * t, light)));
            g2.fill(new Ellipse2D.Double(x - dr, y - dr, dr * 2, dr * 2));
          }
        }
      }
    }

    double m = u * 0.045;
    g2.setStroke(new BasicStroke((float) (1.6 * s))); g2.setColor(Theme.alpha(txt, la(0.24, light)));
    g2.draw(new Rectangle2D.Double(m, m, w - m * 2, h - m * 2));
    g2.setStroke(new BasicStroke((float) (1.3 * s))); g2.setColor(Theme.alpha(acc, la(0.32, light)));
    g2.draw(new Line2D.Double(w * 0.22, m, w * 0.14, h - m));
    g2.draw(new Line2D.Double(w * 0.86, m, w * 0.78, h - m));

    Random rnd = new Random(1962);
    for (int i = 0; i < 72; i++) {
      double ang = rnd.nextDouble() * Math.PI * 2;
      double r0 = Math.max(w, h) * (0.36 + rnd.nextDouble() * 0.14), r1 = Math.max(w, h) * 0.72;
      g2.setStroke(new BasicStroke((float) ((0.8 + rnd.nextDouble() * 1.1) * s)));
      g2.setColor(Theme.alpha(rnd.nextDouble() < 0.45 ? acc : sec, la(0.18, light)));
      g2.draw(new Line2D.Double(cx + Math.cos(ang) * r0, cy + Math.sin(ang) * r0,
          cx + Math.cos(ang) * r1, cy + Math.sin(ang) * r1));
    }
    g2.setStroke(orig);
  }

  /** Night Signal: an Art Deco skyline + a diagonal searchlight. */
  private static void paintNightSignal(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    double ox = w * 0.16, oy = h * 0.82, tx = w * 0.78, ty = h * 0.22;
    Path2D.Double beam = new Path2D.Double();
    beam.moveTo(ox - u * 0.015, oy);
    beam.lineTo(tx - u * 0.07, ty - u * 0.07);
    beam.lineTo(tx + u * 0.07, ty + u * 0.07);
    beam.lineTo(ox + u * 0.015, oy);
    beam.closePath();
    g2.setPaint(new LinearGradientPaint((float) ox, (float) oy, (float) tx, (float) ty,
        new float[]{0f, 0.85f, 1f},
        new Color[]{Theme.alpha(acc, la(0.18, light)), Theme.alpha(acc, la(0.08, light)), Theme.alpha(acc, 0)}));
    g2.fill(beam);

    g2.setStroke(new BasicStroke((float) (1.15 * s))); g2.setColor(Theme.alpha(acc, la(0.36, light)));
    g2.draw(new Line2D.Double(ox - u * 0.015, oy, tx - u * 0.055, ty - u * 0.055));
    g2.draw(new Line2D.Double(ox + u * 0.015, oy, tx + u * 0.055, ty + u * 0.055));

    Graphics2D sg = (Graphics2D) g2.create();
    Theme.enableAA(sg); sg.translate(tx, ty); sg.rotate(Math.toRadians(-42.0));
    double rx1 = u * 0.095, ry1 = u * 0.068, rx2 = u * 0.076, ry2 = u * 0.052;
    sg.setStroke(new BasicStroke((float) (1.45 * s))); sg.setColor(Theme.alpha(acc, la(0.58, light)));
    sg.draw(new Ellipse2D.Double(-rx1, -ry1, rx1 * 2, ry1 * 2));
    sg.setStroke(new BasicStroke((float) (0.9 * s))); sg.setColor(Theme.alpha(sec, la(0.32, light)));
    sg.draw(new Ellipse2D.Double(-rx2, -ry2, rx2 * 2, ry2 * 2));
    sg.dispose();
    drawDiamondStar(g2, tx, ty, 14.0 * s, Theme.alpha(acc, la(0.68, light)));

    double[][] sky = {
        {0.0, 0.86}, {0.06, 0.86}, {0.06, 0.74}, {0.09, 0.74}, {0.09, 0.68}, {0.11, 0.68},
        {0.11, 0.74}, {0.14, 0.74}, {0.14, 0.82}, {0.20, 0.82}, {0.20, 0.90}, {0.34, 0.90},
        {0.34, 0.87}, {0.42, 0.87}, {0.42, 0.92}, {0.58, 0.92}, {0.58, 0.87}, {0.66, 0.87},
        {0.66, 0.90}, {0.78, 0.90}, {0.78, 0.78}, {0.83, 0.78}, {0.83, 0.66}, {0.86, 0.62},
        {0.89, 0.66}, {0.89, 0.78}, {0.94, 0.78}, {0.94, 0.85}, {1.0, 0.85}
    };
    Path2D.Double fill = new Path2D.Double();
    fill.moveTo(0, h);
    for (double[] p : sky) fill.lineTo(w * p[0], h * p[1]);
    fill.lineTo(w, h); fill.closePath();
    g2.setColor(Theme.alpha(sec, la(0.08, light))); g2.fill(fill);

    Path2D.Double line = new Path2D.Double();
    for (int i = 0; i < sky.length; i++) {
      if (i == 0) line.moveTo(w * sky[i][0], h * sky[i][1]);
      else line.lineTo(w * sky[i][0], h * sky[i][1]);
    }
    g2.setStroke(new BasicStroke((float) (1.3 * s))); g2.setColor(Theme.alpha(sec, la(0.40, light)));
    g2.draw(line);
    g2.setStroke(orig);
  }

  /** Web Grid: geometric web arcs anchored at opposite corners. */
  private static void paintCosmicWeb(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    double[][] webs = {{0, 0, 0, 95, 1}, {w, h, 180, 275, 0}};
    double maxR = u * 0.66;
    int spokes = 8;
    for (double[] wb : webs) {
      Color c1 = wb[4] > 0.5 ? acc : sec, c2 = wb[4] > 0.5 ? sec : acc;
      double[] angles = new double[spokes];
      for (int i = 0; i < spokes; i++) angles[i] = Math.toRadians(wb[2] + (wb[3] - wb[2]) * i / (spokes - 1));
      g2.setStroke(new BasicStroke((float) (1.1 * s))); g2.setColor(Theme.alpha(c1, la(0.30, light)));
      for (double a : angles) g2.draw(new Line2D.Double(wb[0], wb[1], wb[0] + Math.cos(a) * maxR, wb[1] + Math.sin(a) * maxR));
      for (int ring = 1; ring <= 6; ring++) {
        double rr = maxR * Math.pow(ring / 6.0, 1.12);
        g2.setStroke(new BasicStroke((float) ((1.15 - ring * 0.06) * s)));
        g2.setColor(Theme.alpha(ring % 2 == 1 ? c1 : c2, la(0.36 - ring * 0.036, light)));
        for (int i = 0; i < spokes - 1; i++) {
          double a0 = angles[i], a1 = angles[i + 1], am = 0.5 * (a0 + a1);
          Path2D.Double strand = new Path2D.Double();
          strand.moveTo(wb[0] + Math.cos(a0) * rr, wb[1] + Math.sin(a0) * rr);
          strand.quadTo(wb[0] + Math.cos(am) * rr * 0.88, wb[1] + Math.sin(am) * rr * 0.88,
              wb[0] + Math.cos(a1) * rr, wb[1] + Math.sin(a1) * rr);
          g2.draw(strand);
        }
      }
    }
    for (double[] st : new double[][]{{0.82, 0.20, 11, 1}, {0.74, 0.14, 7, 0}, {0.18, 0.80, 10, 1}, {0.26, 0.86, 7, 0}}) {
      drawDiamondStar(g2, w * st[0], h * st[1], st[2] * s, Theme.alpha(st[3] > 0.5 ? acc : sec, la(0.70, light)));
    }
    g2.setStroke(orig);
  }

  /** Multiverse: a portal of mandala rings, sparks & prismatic shards. */
  private static void paintMultiverse(Graphics2D g2, int w, int h) {
    boolean light = Theme.isLight();
    Color bg = Theme.BG, acc = Theme.GOLD, sec = Theme.INDIGO;
    double u = Math.min(w, h), s = Math.max(0.45, u / 1080.0);
    double cx = w * 0.5, cy = h * 0.5;
    Stroke orig = g2.getStroke();
    g2.setColor(bg); g2.fillRect(0, 0, w, h);

    double r0 = u * 0.44, r1 = u * 0.50, r2 = u * 0.58;
    g2.setStroke(new BasicStroke((float) (1.4 * s))); g2.setColor(Theme.alpha(acc, la(0.42, light)));
    g2.draw(new Ellipse2D.Double(cx - r0, cy - r0, r0 * 2, r0 * 2));
    g2.setStroke(new BasicStroke((float) (1.15 * s))); g2.setColor(Theme.alpha(acc, la(0.28, light)));
    g2.draw(new Ellipse2D.Double(cx - r1, cy - r1, r1 * 2, r1 * 2));
    g2.setStroke(new BasicStroke((float) (0.9 * s))); g2.setColor(Theme.alpha(sec, la(0.20, light)));
    g2.draw(new Ellipse2D.Double(cx - r2, cy - r2, r2 * 2, r2 * 2));

    for (double[] sq : new double[][]{{0, 1, 0.24}, {45, 0, 0.22}}) {
      Graphics2D rg = (Graphics2D) g2.create();
      Theme.enableAA(rg); rg.translate(cx, cy); rg.rotate(Math.toRadians(sq[0]));
      rg.setStroke(new BasicStroke((float) (1.0 * s)));
      rg.setColor(Theme.alpha(sq[1] > 0.5 ? acc : sec, la(sq[2], light)));
      rg.draw(new Rectangle2D.Double(-r1, -r1, r1 * 2, r1 * 2));
      rg.dispose();
    }

    Random rnd = new Random(2016);
    for (int k = 0; k < 36; k++) {
      double ang = Math.toRadians(k * 10 + (rnd.nextDouble() * 4 - 2));
      double sx = cx + Math.cos(ang) * r0, sy = cy + Math.sin(ang) * r0;
      double sl = u * (0.025 + rnd.nextDouble() * 0.055);
      g2.setStroke(new BasicStroke((float) ((1.2 + rnd.nextDouble() * 0.8) * s)));
      g2.setColor(Theme.alpha(k % 3 != 0 ? acc : sec, la(0.30 + rnd.nextDouble() * 0.32, light)));
      g2.draw(new Line2D.Double(sx, sy, sx - Math.sin(ang) * sl, sy + Math.cos(ang) * sl));
    }

    double[][][] shards = {
        {{0.06, 0.14}, {0.14, 0.11}, {0.11, 0.22}},
        {{0.86, 0.12}, {0.94, 0.19}, {0.88, 0.25}},
        {{0.07, 0.82}, {0.15, 0.78}, {0.12, 0.90}},
        {{0.85, 0.80}, {0.94, 0.76}, {0.91, 0.89}}
    };
    g2.setStroke(new BasicStroke((float) (1.15 * s)));
    for (int i = 0; i < shards.length; i++) {
      Path2D.Double tri = new Path2D.Double();
      tri.moveTo(w * shards[i][0][0], h * shards[i][0][1]);
      tri.lineTo(w * shards[i][1][0], h * shards[i][1][1]);
      tri.lineTo(w * shards[i][2][0], h * shards[i][2][1]);
      tri.closePath();
      g2.setColor(Theme.alpha(i % 2 == 0 ? sec : acc, la(0.30, light)));
      g2.draw(tri);
    }
    g2.setStroke(orig);
  }
}
