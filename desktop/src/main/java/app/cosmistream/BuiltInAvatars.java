package app.cosmistream;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * Built-in profile pictures: original space classics (upgraded) plus cinema-inspired artwork drawn with Java2D
 * (no bundled image files). Rendered at 256x256 so each slots straight into the profile photo pipeline.
 */
final class BuiltInAvatars {
  static final String[] NAMES = {
      // 0..11: original Space classics (preserved in their slots and upgraded)
      "Planet", "Moon", "Rocket", "Astronaut", "Comet", "Sun",
      "Alien", "UFO", "Black hole", "Galaxy", "Satellite", "Stars",
      // 12..29: Cinema collection
      "HAL 9000", "Monolith", "Xenomorph", "Ovomorph", "Blade Runner", "Starfleet",
      "Starship", "Twin Suns", "Lightsabers", "Dark Helmet", "Gotham Signal", "Man of Steel",
      "Arc Reactor", "Web-Slinger", "Star Shield", "Arrakis", "Digital Rain", "Time Machine"
  };
  static final int CINEMA_START = 12;
  static final int SIZE = 256;

  private static final BufferedImage[] CACHE = new BufferedImage[NAMES.length];

  private BuiltInAvatars() {}

  static synchronized BufferedImage render(int index) {
    int idx = Math.floorMod(index, NAMES.length);
    if (CACHE[idx] != null) return CACHE[idx];
    BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    switch (idx) {
      case 0 -> planet(g);
      case 1 -> moon(g);
      case 2 -> rocket(g);
      case 3 -> astronaut(g);
      case 4 -> comet(g);
      case 5 -> sun(g);
      case 6 -> alien(g);
      case 7 -> ufo(g);
      case 8 -> blackHole(g);
      case 9 -> galaxy(g);
      case 10 -> satellite(g);
      case 11 -> constellation(g);
      case 12 -> hal9000(g);
      case 13 -> monolith(g);
      case 14 -> xenomorph(g);
      case 15 -> ovomorph(g);
      case 16 -> bladeRunner(g);
      case 17 -> starfleet(g);
      case 18 -> starship(g);
      case 19 -> twinSuns(g);
      case 20 -> lightsabers(g);
      case 21 -> darkHelmet(g);
      case 22 -> gothamSignal(g);
      case 23 -> manOfSteel(g);
      case 24 -> arcReactor(g);
      case 25 -> webSlinger(g);
      case 26 -> starShield(g);
      case 27 -> arrakis(g);
      case 28 -> digitalRain(g);
      default -> timeMachine(g);
    }
    vignette(g);
    g.dispose();
    CACHE[idx] = img;
    return img;
  }

  // ---------------------------------------------------------------- shared helpers

  private static void sky(Graphics2D g, Color inner, Color outer, long seed, int stars) {
    g.setPaint(new RadialGradientPaint(new Point2D.Float(SIZE * 0.35f, SIZE * 0.28f), SIZE * 0.95f,
        new float[]{0f, 1f}, new Color[]{inner, outer}));
    g.fillRect(0, 0, SIZE, SIZE);
    if (stars <= 0) return;
    Random r = new Random(seed);
    for (int i = 0; i < stars; i++) {
      double s = 1.0 + r.nextDouble() * 2.5;
      int alpha = 60 + r.nextInt(175);
      Color tint = i % 7 == 0 ? new Color(185, 220, 255, alpha)
          : (i % 11 == 0 ? new Color(255, 225, 185, alpha) : new Color(255, 255, 255, alpha));
      g.setColor(tint);
      g.fill(new Ellipse2D.Double(r.nextDouble() * SIZE, r.nextDouble() * SIZE, s, s));
    }
  }

  private static void nebulaGlow(Graphics2D g, double cx, double cy, double r, Color c) {
    g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) r,
        new float[]{0f, 1f}, new Color[]{c, new Color(c.getRed(), c.getGreen(), c.getBlue(), 0)}));
    g.fill(circle(cx, cy, r));
  }

  private static void vignette(Graphics2D g) {
    g.setPaint(new RadialGradientPaint(new Point2D.Float(128, 128), 168f,
        new float[]{0.62f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(0, 0, 0, 82)}));
    g.fillRect(0, 0, SIZE, SIZE);
  }

  private static Ellipse2D circle(double cx, double cy, double r) {
    return new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2);
  }

  private static void ball(Graphics2D g, double cx, double cy, double r, Color light, Color mid, Color dark) {
    g.setPaint(new RadialGradientPaint(new Point2D.Double(cx - r * 0.34, cy - r * 0.38), (float) (r * 1.55),
        new float[]{0f, 0.55f, 1f}, new Color[]{light, mid, dark}));
    g.fill(circle(cx, cy, r));
  }

  private static void sparkle(Graphics2D g, double cx, double cy, double r, Color c) {
    GeneralPath p = new GeneralPath();
    p.moveTo(cx, cy - r);
    p.quadTo(cx, cy, cx + r, cy);
    p.quadTo(cx, cy, cx, cy + r);
    p.quadTo(cx, cy, cx - r, cy);
    p.quadTo(cx, cy, cx, cy - r);
    g.setColor(c);
    g.fill(p);
  }

  private static void glowLine(Graphics2D g, double x1, double y1, double x2, double y2, float coreW, Color glow, Color core) {
    for (int i = 3; i >= 1; i--) {
      g.setStroke(new BasicStroke(coreW * (1f + i * 1.35f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.setColor(new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), 40 + (3 - i) * 38));
      g.draw(new Line2D.Double(x1, y1, x2, y2));
    }
    g.setStroke(new BasicStroke(coreW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.setColor(core);
    g.draw(new Line2D.Double(x1, y1, x2, y2));
  }

  private static GeneralPath star5(double cx, double cy, double rOuter, double rInner) {
    GeneralPath p = new GeneralPath();
    for (int i = 0; i < 10; i++) {
      double ang = Math.toRadians(-90 + i * 36);
      double r = (i % 2 == 0) ? rOuter : rInner;
      double x = cx + Math.cos(ang) * r;
      double y = cy + Math.sin(ang) * r;
      if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
    }
    p.closePath();
    return p;
  }

  // ---------------------------------------------------------------- 0..11 Space classics (upgraded)

  private static void planet(Graphics2D g) {
    sky(g, new Color(0x4C248F), new Color(0x0D0624), 1, 34);
    nebulaGlow(g, 190, 74, 110, new Color(244, 114, 182, 55));
    double cx = 128, cy = 132, r = 60;
    AffineTransform tilt = AffineTransform.getRotateInstance(Math.toRadians(-19), cx, cy);
    Area outerRing = new Area(tilt.createTransformedShape(new Ellipse2D.Double(cx - 118, cy - 31, 236, 62)));
    outerRing.subtract(new Area(tilt.createTransformedShape(new Ellipse2D.Double(cx - 84, cy - 17, 168, 34))));
    // Cassini division gap
    Area gap = new Area(tilt.createTransformedShape(new Ellipse2D.Double(cx - 102, cy - 24, 204, 48)));
    gap.subtract(new Area(tilt.createTransformedShape(new Ellipse2D.Double(cx - 97, cy - 22, 194, 44))));
    outerRing.subtract(gap);
    Area back = new Area(outerRing);
    back.intersect(new Area(new java.awt.Rectangle(0, 0, SIZE, (int) cy)));
    Area front = new Area(outerRing);
    front.subtract(back);

    g.setPaint(new GradientPaint(20, 120, new Color(0xC77D44), 236, 140, new Color(0x6E3B2C)));
    g.fill(back);
    nebulaGlow(g, cx, cy, r * 1.45, new Color(255, 178, 92, 65));
    ball(g, cx, cy, r, new Color(0xFFD59A), new Color(0xEA6A2B), new Color(0x5A1A14));
    // Atmospheric cloud bands clipped to planet
    Graphics2D b = (Graphics2D) g.create();
    b.clip(circle(cx, cy, r));
    b.rotate(Math.toRadians(-19), cx, cy);
    b.setColor(new Color(255, 240, 210, 48));
    b.fillRect((int) (cx - r - 10), (int) (cy - 34), (int) (r * 2 + 20), 13);
    b.setColor(new Color(120, 35, 18, 55));
    b.fillRect((int) (cx - r - 10), (int) (cy - 10), (int) (r * 2 + 20), 14);
    b.setColor(new Color(255, 210, 140, 42));
    b.fillRect((int) (cx - r - 10), (int) (cy + 14), (int) (r * 2 + 20), 10);
    // Terminator shadow
    b.setPaint(new RadialGradientPaint(new Point2D.Double(cx - 26, cy - 24), (float) (r * 1.35),
        new float[]{0.55f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(12, 6, 28, 155)}));
    b.fill(circle(cx, cy, r));
    b.dispose();

    g.setPaint(new GradientPaint(18, 140, new Color(0xFFE7B8), 236, 118, new Color(0xD98A46)));
    g.fill(front);
    sparkle(g, 52, 54, 10, new Color(255, 244, 214, 210));
  }

  private static void moon(Graphics2D g) {
    sky(g, new Color(0x1E3A78), new Color(0x060C1E), 2, 46);
    double cx = 128, cy = 128, r = 74;
    nebulaGlow(g, cx - 18, cy - 18, 118, new Color(165, 200, 255, 70));
    ball(g, cx, cy, r, new Color(0xF8FAFF), new Color(0xC2CBDC), new Color(0x46516E));
    Graphics2D m = (Graphics2D) g.create();
    m.clip(circle(cx, cy, r));
    // Lunar maria patches
    m.setColor(new Color(88, 100, 128, 70));
    m.fill(new Ellipse2D.Double(cx - 56, cy - 42, 66, 52));
    m.fill(new Ellipse2D.Double(cx + 4, cy - 18, 54, 48));
    // Craters with sunlit rims
    for (double[] c : new double[][]{{-28, -22, 16}, {22, -34, 11}, {26, 20, 20}, {-22, 34, 12}, {-46, 12, 8}, {4, -2, 7}}) {
      m.setColor(new Color(78, 88, 112, 170));
      m.fill(circle(cx + c[0], cy + c[1], c[2]));
      m.setColor(new Color(210, 218, 232, 175));
      m.fill(circle(cx + c[0] + c[2] * 0.22, cy + c[1] + c[2] * 0.22, c[2] * 0.8));
    }
    // Deep crescent terminator shadow
    m.setPaint(new RadialGradientPaint(new Point2D.Double(cx - 34, cy - 30), (float) (r * 1.48),
        new float[]{0.52f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(8, 14, 34, 175)}));
    m.fill(circle(cx, cy, r));
    // Subtle earthshine rim
    m.setColor(new Color(125, 185, 255, 95));
    m.setStroke(new BasicStroke(2.5f));
    m.draw(new Arc2D.Double(cx - r + 1, cy - r + 1, r * 2 - 2, r * 2 - 2, -65, 115, Arc2D.OPEN));
    m.dispose();
    sparkle(g, 212, 48, 13, new Color(255, 255, 255, 230));
    sparkle(g, 42, 204, 7, new Color(180, 215, 255, 190));
  }

  private static void rocket(Graphics2D g) {
    sky(g, new Color(0x0E6C88), new Color(0x051526), 3, 36);
    nebulaGlow(g, 84, 184, 96, new Color(255, 120, 45, 95));
    Graphics2D r = (Graphics2D) g.create();
    r.rotate(Math.toRadians(36), 128, 128);
    // Exhaust plume glow
    GeneralPath outerFlame = new GeneralPath();
    outerFlame.moveTo(106, 186);
    outerFlame.quadTo(128, 266, 150, 186);
    outerFlame.closePath();
    r.setPaint(new GradientPaint(128, 186, new Color(0xFF9F1C), 128, 258, new Color(230, 57, 70, 0)));
    r.fill(outerFlame);
    GeneralPath innerFlame = new GeneralPath();
    innerFlame.moveTo(116, 186);
    innerFlame.quadTo(128, 236, 140, 186);
    innerFlame.closePath();
    r.setPaint(new GradientPaint(128, 186, Color.WHITE, 128, 232, new Color(0xFFD166)));
    r.fill(innerFlame);
    // Fins with shading
    GeneralPath finL = new GeneralPath();
    finL.moveTo(102, 146); finL.lineTo(72, 198); finL.lineTo(105, 186); finL.closePath();
    r.setPaint(new GradientPaint(72, 150, new Color(0xFF4D5E), 105, 198, new Color(0x9E1B28)));
    r.fill(finL);
    GeneralPath finR = new GeneralPath();
    finR.moveTo(154, 146); finR.lineTo(184, 198); finR.lineTo(151, 186); finR.closePath();
    r.setPaint(new GradientPaint(151, 150, new Color(0xD62839), 184, 198, new Color(0x78121D)));
    r.fill(finR);
    // Nozzle
    r.setColor(new Color(0x3B485C));
    r.fill(new RoundRectangle2D.Double(112, 182, 32, 14, 5, 5));
    // Fuselage
    GeneralPath body = new GeneralPath();
    body.moveTo(128, 30);
    body.curveTo(172, 68, 164, 152, 152, 188);
    body.lineTo(104, 188);
    body.curveTo(92, 152, 84, 68, 128, 30);
    body.closePath();
    r.setPaint(new LinearGradientPaint(92, 0, 164, 0, new float[]{0f, 0.35f, 1f},
        new Color[]{new Color(0xFFFFFF), new Color(0xE2E8F0), new Color(0x7C8BA1)}));
    r.fill(body);
    // Nosecone & stripe
    Area nose = new Area(body);
    nose.intersect(new Area(new java.awt.Rectangle(0, 0, SIZE, 74)));
    r.setPaint(new GradientPaint(98, 30, new Color(0xFF4D5E), 156, 74, new Color(0xA41623)));
    r.fill(nose);
    Area stripe = new Area(body);
    stripe.intersect(new Area(new java.awt.Rectangle(0, 162, SIZE, 12)));
    r.setColor(new Color(0xE63946));
    r.fill(stripe);
    // Porthole with metallic bezel
    r.setPaint(new GradientPaint(110, 96, new Color(0xCBD5E1), 146, 132, new Color(0x1E293B)));
    r.fill(circle(128, 114, 21));
    ball(r, 128, 114, 14, new Color(0xB9F3FC), new Color(0x0096C7), new Color(0x023E8A));
    r.setColor(new Color(255, 255, 255, 210));
    r.fill(new Ellipse2D.Double(120, 105, 8, 5));
    r.dispose();
  }

  private static void astronaut(Graphics2D g) {
    sky(g, new Color(0x3B2DA8), new Color(0x090724), 4, 38);
    nebulaGlow(g, 196, 62, 95, new Color(56, 189, 248, 55));
    // Backpack hints
    g.setColor(new Color(0x7B88A1));
    g.fill(new RoundRectangle2D.Double(52, 164, 152, 62, 26, 26));
    // Suit shoulders & collar ring
    g.setPaint(new LinearGradientPaint(44, 186, 212, 256, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0xFFFFFF), new Color(0xCFD7E6), new Color(0x7E8BA3)}));
    g.fill(new RoundRectangle2D.Double(44, 186, 168, 124, 92, 92));
    g.setColor(new Color(0x334155));
    g.fill(new RoundRectangle2D.Double(86, 180, 84, 16, 8, 8));
    // Chest control unit
    g.setColor(new Color(0x1E293B));
    g.fill(new RoundRectangle2D.Double(98, 206, 60, 32, 10, 10));
    g.setColor(new Color(0xF97316));
    g.fill(new RoundRectangle2D.Double(106, 214, 18, 10, 4, 4));
    g.setColor(new Color(0x38BDF8));
    g.fill(circle(136, 219, 4.5));
    g.setColor(new Color(0x4ADE80));
    g.fill(circle(148, 219, 4.5));
    // Helmet shell
    ball(g, 128, 114, 80, new Color(0xFFFFFF), new Color(0xD8E0EC), new Color(0x76839B));
    // Side ear pods
    g.setColor(new Color(0x94A3B8));
    g.fill(new RoundRectangle2D.Double(42, 98, 12, 34, 6, 6));
    g.fill(new RoundRectangle2D.Double(202, 98, 12, 34, 6, 6));
    // Gold reflective cinema visor
    Shape visor = new RoundRectangle2D.Double(68, 76, 120, 86, 68, 68);
    g.setPaint(new LinearGradientPaint(68, 76, 188, 162, new float[]{0f, 0.45f, 0.78f, 1f},
        new Color[]{new Color(0xFDE68A), new Color(0xD97706), new Color(0x451A03), new Color(0x1C0D06)}));
    g.fill(visor);
    // Curved horizon reflection inside visor
    Graphics2D v = (Graphics2D) g.create();
    v.clip(visor);
    v.setPaint(new GradientPaint(0, 76, new Color(56, 189, 248, 140), 0, 118, new Color(255, 255, 255, 0)));
    v.fillRect(64, 74, 128, 48);
    v.setColor(new Color(255, 255, 255, 195));
    v.fill(new RoundRectangle2D.Double(82, 88, 36, 12, 12, 12));
    sparkle(v, 156, 108, 9, new Color(255, 255, 255, 210));
    v.dispose();
    g.setColor(new Color(0x475569));
    g.setStroke(new BasicStroke(3.2f));
    g.draw(visor);
  }

  private static void comet(Graphics2D g) {
    sky(g, new Color(0x163D73), new Color(0x040B1C), 5, 48);
    nebulaGlow(g, 186, 92, 95, new Color(56, 189, 248, 80));
    // Ion tail (blue-violet)
    GeneralPath ion = new GeneralPath();
    ion.moveTo(182, 82);
    ion.quadTo(98, 128, 12, 206);
    ion.quadTo(106, 152, 194, 104);
    ion.closePath();
    g.setPaint(new GradientPaint(190, 92, new Color(125, 211, 252, 210), 18, 204, new Color(125, 211, 252, 0)));
    g.fill(ion);
    // Dust tail (warm cyan-white)
    GeneralPath dust = new GeneralPath();
    dust.moveTo(176, 94);
    dust.quadTo(104, 154, 34, 240);
    dust.quadTo(120, 178, 196, 114);
    dust.closePath();
    g.setPaint(new GradientPaint(186, 102, new Color(224, 242, 254, 230), 40, 232, new Color(56, 189, 248, 0)));
    g.fill(dust);
    // Bright coma + star flare
    g.setPaint(new RadialGradientPaint(new Point2D.Double(186, 94), 52, new float[]{0f, 0.35f, 0.7f, 1f},
        new Color[]{Color.WHITE, new Color(0xBAE6FD), new Color(56, 189, 248, 90), new Color(56, 189, 248, 0)}));
    g.fill(circle(186, 94, 52));
    sparkle(g, 186, 94, 28, new Color(255, 255, 255, 235));
    sparkle(g, 126, 148, 8, new Color(186, 230, 253, 180));
  }

  private static void sun(Graphics2D g) {
    sky(g, new Color(0xB43606), new Color(0x2B0702), 6, 0);
    nebulaGlow(g, 128, 128, 134, new Color(255, 185, 55, 140));
    // Radiant corona rays
    Graphics2D r = (Graphics2D) g.create();
    for (int i = 0; i < 16; i++) {
      boolean major = (i % 2 == 0);
      r.setPaint(new GradientPaint(128, major ? 18 : 34, new Color(255, 232, 130, major ? 235 : 145),
          128, 62, new Color(255, 130, 20, 0)));
      r.fill(new RoundRectangle2D.Double(128 - (major ? 6 : 3.5), major ? 18 : 34, major ? 12 : 7, major ? 42 : 28, 10, 10));
      r.rotate(Math.toRadians(22.5), 128, 128);
    }
    r.dispose();
    // Photosphere with solar flare rim
    ball(g, 128, 128, 68, new Color(0xFFFBEB), new Color(0xFDB813), new Color(0xD9480F));
    g.setColor(new Color(255, 245, 200, 120));
    g.setStroke(new BasicStroke(3f));
    g.draw(circle(128, 128, 68));
    // Warm stylized face (kept from classic Sun, cleaner shading)
    g.setColor(new Color(0x6C2A00));
    g.fill(circle(108, 120, 7.5));
    g.fill(circle(148, 120, 7.5));
    g.setColor(new Color(255, 255, 255, 210));
    g.fill(circle(105.5, 117.5, 2.5));
    g.fill(circle(145.5, 117.5, 2.5));
    g.setColor(new Color(0x6C2A00));
    g.setStroke(new BasicStroke(5.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new Arc2D.Double(104, 120, 48, 34, 200, 140, Arc2D.OPEN));
    g.setColor(new Color(255, 95, 70, 95));
    g.fill(circle(92, 140, 10));
    g.fill(circle(164, 140, 10));
  }

  private static void alien(Graphics2D g) {
    sky(g, new Color(0x1C6E58), new Color(0x051814), 7, 30);
    nebulaGlow(g, 128, 132, 115, new Color(132, 245, 90, 65));
    // Glowing antennae cleanly connected to head & tips
    g.setColor(new Color(0xA3E635));
    g.setStroke(new BasicStroke(5.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    GeneralPath antL = new GeneralPath();
    antL.moveTo(106, 68); antL.quadTo(96, 48, 86, 36);
    GeneralPath antR = new GeneralPath();
    antR.moveTo(150, 68); antR.quadTo(160, 48, 170, 36);
    g.draw(antL);
    g.draw(antR);
    ball(g, 86, 35, 10, new Color(0xECFCCB), new Color(0xBEF264), new Color(0x4D7C0F));
    ball(g, 170, 35, 10, new Color(0xECFCCB), new Color(0xBEF264), new Color(0x4D7C0F));
    // Sleek sculpted head
    GeneralPath head = new GeneralPath();
    head.moveTo(128, 56);
    head.curveTo(202, 56, 214, 130, 186, 178);
    head.curveTo(164, 218, 92, 218, 70, 178);
    head.curveTo(42, 130, 54, 56, 128, 56);
    head.closePath();
    g.setPaint(new RadialGradientPaint(new Point2D.Double(106, 98), 120f,
        new float[]{0f, 0.55f, 1f}, new Color[]{new Color(0xD9F99D), new Color(0x65A30D), new Color(0x1A4314)}));
    g.fill(head);
    g.setColor(new Color(220, 255, 160, 110));
    g.setStroke(new BasicStroke(2f));
    g.draw(head);
    // Glossy obsidian eyes with cosmic reflections
    for (int s : new int[]{-1, 1}) {
      Graphics2D e = (Graphics2D) g.create();
      e.rotate(Math.toRadians(s * 20), 128 + s * 34, 130);
      Shape eye = new Ellipse2D.Double(128 + s * 34 - 23, 110, 46, 36);
      e.setPaint(new RadialGradientPaint(new Point2D.Double(128 + s * 34 - 6, 120), 28f,
          new float[]{0f, 1f}, new Color[]{new Color(0x1F3A32), new Color(0x050C0A)}));
      e.fill(eye);
      e.setColor(new Color(255, 255, 255, 220));
      e.fill(new Ellipse2D.Double(128 + s * 34 - 14, 116, 14, 8));
      e.setColor(new Color(160, 255, 200, 110));
      e.fill(circle(128 + s * 34 + 10, 136, 3.5));
      e.dispose();
    }
    g.setColor(new Color(0x1B4318));
    g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new Arc2D.Double(112, 162, 32, 18, 200, 140, Arc2D.OPEN));
  }

  private static void ufo(Graphics2D g) {
    sky(g, new Color(0x5B21B6), new Color(0x0E0524), 8, 38);
    // Tractor beam with volumetric light layers
    GeneralPath beam = new GeneralPath();
    beam.moveTo(98, 148); beam.lineTo(158, 148); beam.lineTo(212, 256); beam.lineTo(44, 256); beam.closePath();
    g.setPaint(new GradientPaint(128, 148, new Color(110, 255, 210, 175), 128, 256, new Color(110, 255, 210, 0)));
    g.fill(beam);
    GeneralPath innerBeam = new GeneralPath();
    innerBeam.moveTo(114, 148); innerBeam.lineTo(142, 148); innerBeam.lineTo(166, 256); innerBeam.lineTo(90, 256); innerBeam.closePath();
    g.setPaint(new GradientPaint(128, 148, new Color(255, 255, 220, 160), 128, 256, new Color(255, 255, 220, 0)));
    g.fill(innerBeam);
    // Glass cockpit dome
    g.setPaint(new RadialGradientPaint(new Point2D.Double(114, 88), 54f,
        new float[]{0f, 0.55f, 1f}, new Color[]{new Color(0xE0F2FE), new Color(0x38BDF8), new Color(0x0C4A6E)}));
    g.fill(new Arc2D.Double(86, 64, 84, 88, 0, 180, Arc2D.CHORD));
    g.setColor(new Color(255, 255, 255, 190));
    g.fill(new Ellipse2D.Double(100, 78, 20, 11));
    // Metallic hull
    g.setPaint(new LinearGradientPaint(30, 102, 30, 158, new float[]{0f, 0.45f, 1f},
        new Color[]{new Color(0xF1F5F9), new Color(0x94A3B8), new Color(0x334155)}));
    g.fill(new Ellipse2D.Double(28, 102, 200, 54));
    g.setColor(new Color(0x1E293B));
    g.fill(new Ellipse2D.Double(58, 138, 140, 24));
    // Glowing rim lights
    for (int i = 0; i < 5; i++) {
      double lx = 60 + i * 34;
      double ly = 129 + Math.abs(i - 2) * 1.5;
      nebulaGlow(g, lx, ly, 15, new Color(110, 255, 210, 150));
      g.setColor(new Color(0xFEF08A));
      g.fill(circle(lx, ly, 5.5));
    }
  }

  private static void blackHole(Graphics2D g) {
    // Interstellar Gargantua-inspired gravitational lensing & accretion disk
    sky(g, new Color(0x1A112A), new Color(0x020206), 9, 44);
    Graphics2D r = (Graphics2D) g.create();
    r.rotate(Math.toRadians(-14), 128, 128);
    // Warm atmospheric lensing halo
    nebulaGlow(r, 128, 128, 124, new Color(255, 140, 40, 90));
    // Lensed upper & lower light arches
    r.setPaint(new RadialGradientPaint(new Point2D.Double(128, 128), 88f,
        new float[]{0.48f, 0.64f, 0.85f, 1f},
        new Color[]{Color.WHITE, new Color(0xFDBA74), new Color(0xEA580C), new Color(234, 88, 12, 0)}));
    r.fill(new Ellipse2D.Double(58, 48, 140, 160));
    // Event horizon shadow
    r.setColor(Color.BLACK);
    r.fill(circle(128, 128, 44));
    // Photon ring
    r.setColor(new Color(255, 244, 214, 230));
    r.setStroke(new BasicStroke(2.2f));
    r.draw(circle(128, 128, 45.5));
    // Sweeping front accretion disk
    r.setPaint(new LinearGradientPaint(12, 128, 244, 128,
        new float[]{0f, 0.25f, 0.5f, 0.75f, 1f},
        new Color[]{new Color(234, 88, 12, 0), new Color(0xFF9F1C), new Color(0xFFFBEB), new Color(0xF97316), new Color(234, 88, 12, 0)}));
    r.fill(new Ellipse2D.Double(10, 114, 236, 28));
    r.setColor(new Color(255, 255, 255, 210));
    r.fill(new Ellipse2D.Double(40, 123, 176, 10));
    r.dispose();
  }

  private static void galaxy(Graphics2D g) {
    sky(g, new Color(0x3B0764), new Color(0x070014), 10, 42);
    Graphics2D r = (Graphics2D) g.create();
    r.translate(128, 128);
    r.rotate(Math.toRadians(-20));
    nebulaGlow(r, 0, 0, 118, new Color(168, 85, 247, 85));
    nebulaGlow(r, 0, 0, 74, new Color(56, 189, 248, 70));
    Random rnd = new Random(11);
    for (int arm = 0; arm < 2; arm++) {
      for (int i = 0; i < 340; i++) {
        double t = i / 340.0;
        double a = arm * Math.PI + t * 3.6 * Math.PI;
        double rad = 8 + t * 108;
        double jitter = rnd.nextGaussian() * (3.5 + t * 11);
        double x = Math.cos(a) * rad + jitter;
        double y = Math.sin(a) * rad * 0.62 + jitter * 0.5;
        double s = 1.6 + rnd.nextDouble() * (4.2 - t * 2.2);
        int alpha = Math.max(25, (int) (240 - t * 165));
        Color c = (i % 5 == 0) ? new Color(255, 190, 245, alpha)
            : (i % 3 == 0 ? new Color(150, 225, 255, alpha) : new Color(255, 242, 220, alpha));
        r.setColor(c);
        r.fill(new Ellipse2D.Double(x - s / 2, y - s / 2, s, s));
      }
    }
    r.setPaint(new RadialGradientPaint(new Point2D.Double(0, 0), 42, new float[]{0f, 0.45f, 1f},
        new Color[]{Color.WHITE, new Color(255, 225, 195, 210), new Color(192, 132, 252, 0)}));
    r.fill(circle(0, 0, 42));
    sparkle(r, 0, 0, 18, new Color(255, 255, 255, 220));
    r.dispose();
  }

  private static void satellite(Graphics2D g) {
    sky(g, new Color(0x1E3A5F), new Color(0x060D1A), 12, 38);
    // Earth limb curve at bottom-left
    nebulaGlow(g, 38, 248, 120, new Color(56, 189, 248, 120));
    g.setColor(new Color(0x0B2545));
    g.fill(circle(26, 286, 118));
    g.setColor(new Color(125, 211, 252, 160));
    g.setStroke(new BasicStroke(3f));
    g.draw(circle(26, 286, 118));

    Graphics2D r = (Graphics2D) g.create();
    r.rotate(Math.toRadians(-28), 128, 120);
    // Solar array wings
    for (int s : new int[]{-1, 1}) {
      double x = s < 0 ? 18 : 162;
      r.setPaint(new GradientPaint((float) x, 94, new Color(0x38BDF8), (float) (x + 76), 148, new Color(0x1E3A8A)));
      r.fill(new RoundRectangle2D.Double(x, 96, 76, 48, 6, 6));
      r.setColor(new Color(186, 230, 253, 175));
      r.setStroke(new BasicStroke(1.6f));
      for (int k = 1; k < 4; k++) r.drawLine((int) (x + k * 19), 96, (int) (x + k * 19), 144);
      r.drawLine((int) x, 120, (int) x + 76, 120);
      r.setColor(new Color(0xCBD5E1));
      r.setStroke(new BasicStroke(4.5f));
      r.drawLine(s < 0 ? 94 : 162, 120, s < 0 ? 104 : 152, 120);
    }
    // Gold foil bus
    r.setPaint(new LinearGradientPaint(102, 90, 154, 150, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0xFEF08A), new Color(0xEAB308), new Color(0x854D0E)}));
    r.fill(new RoundRectangle2D.Double(102, 90, 52, 60, 10, 10));
    r.setColor(new Color(0x475569));
    r.fill(circle(128, 120, 10));
    r.setColor(new Color(0x38BDF8));
    r.fill(circle(128, 120, 5));
    // Parabolic antenna dish
    r.setPaint(new GradientPaint(106, 52, Color.WHITE, 150, 82, new Color(0x94A3B8)));
    r.fill(new Arc2D.Double(106, 50, 44, 36, 0, -180, Arc2D.CHORD));
    r.setColor(new Color(0xCBD5E1));
    r.setStroke(new BasicStroke(3.5f));
    r.drawLine(128, 68, 128, 90);
    r.fill(circle(128, 58, 3.5));
    r.dispose();
    sparkle(g, 206, 56, 10, new Color(255, 255, 255, 220));
  }

  private static void constellation(Graphics2D g) {
    sky(g, new Color(0x164E63), new Color(0x040F17), 13, 56);
    nebulaGlow(g, 146, 122, 118, new Color(56, 189, 248, 55));
    double[][] pts = {{48, 174}, {90, 118}, {138, 134}, {178, 82}, {212, 116}, {152, 198}};
    int[][] links = {{0, 1}, {1, 2}, {2, 3}, {3, 4}, {2, 5}};
    for (int[] l : links) {
      glowLine(g, pts[l[0]][0], pts[l[0]][1], pts[l[1]][0], pts[l[1]][1], 2.0f,
          new Color(125, 211, 252, 110), new Color(224, 242, 254, 200));
    }
    for (int i = 0; i < pts.length; i++) {
      double rr = i == 3 ? 20 : 12;
      nebulaGlow(g, pts[i][0], pts[i][1], rr * 2.1, new Color(255, 236, 179, 170));
      sparkle(g, pts[i][0], pts[i][1], rr, i == 3 ? Color.WHITE : new Color(0xFEF3C7));
    }
  }

  // ---------------------------------------------------------------- 12..29 Cinema collection

  /** 2001: A Space Odyssey — HAL 9000 red optical eye in brushed metal bezel. */
  private static void hal9000(Graphics2D g) {
    g.setPaint(new LinearGradientPaint(0, 0, 0, SIZE, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0x181A20), new Color(0x0B0C10), new Color(0x050608)}));
    g.fillRect(0, 0, SIZE, SIZE);
    // Subtle brushed steel faceplate bezel
    g.setColor(new Color(255, 255, 255, 16));
    g.setStroke(new BasicStroke(2f));
    g.draw(new RoundRectangle2D.Double(22, 14, 212, 228, 22, 22));
    // Outer chrome lens housing
    g.setPaint(new LinearGradientPaint(36, 36, 220, 220, new float[]{0f, 0.35f, 0.7f, 1f},
        new Color[]{new Color(0xE2E8F0), new Color(0x64748B), new Color(0x1E293B), new Color(0x94A3B8)}));
    g.fill(circle(128, 128, 94));
    g.setColor(new Color(0x0A0B0E));
    g.fill(circle(128, 128, 82));
    g.setPaint(new LinearGradientPaint(54, 54, 202, 202, new float[]{0f, 1f},
        new Color[]{new Color(0x475569), new Color(0x0F172A)}));
    g.fill(circle(128, 128, 76));
    // Deep optical red lens glow
    g.setPaint(new RadialGradientPaint(new Point2D.Double(128, 128), 70f,
        new float[]{0f, 0.14f, 0.36f, 0.68f, 1f},
        new Color[]{new Color(0xFFFBEB), new Color(0xFDE047), new Color(0xEF4444), new Color(0x7F1D1D), new Color(0x140304)}));
    g.fill(circle(128, 128, 70));
    // Inner aperture ring
    g.setColor(new Color(255, 90, 60, 95));
    g.setStroke(new BasicStroke(2f));
    g.draw(circle(128, 128, 42));
    // Crisp curved glass reflections
    g.setColor(new Color(255, 255, 255, 130));
    g.setStroke(new BasicStroke(5.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new Arc2D.Double(72, 72, 112, 112, 112, 52, Arc2D.OPEN));
    g.setColor(new Color(255, 255, 255, 55));
    g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new Arc2D.Double(80, 80, 96, 96, -50, 38, Arc2D.OPEN));
  }

  /** 2001: A Space Odyssey — Obsidian Monolith under planetary crescent & solar alignment. */
  private static void monolith(Graphics2D g) {
    sky(g, new Color(0x131C3A), new Color(0x03050B), 2001, 46);
    // Giant planetary crescent looming above
    nebulaGlow(g, 128, 66, 92, new Color(255, 210, 125, 105));
    g.setPaint(new RadialGradientPaint(new Point2D.Double(128, 30), 76f,
        new float[]{0f, 0.65f, 1f}, new Color[]{new Color(0xFEF3C7), new Color(0x93C5FD), new Color(0x1E3A8A)}));
    g.fill(circle(128, 68, 66));
    g.setColor(new Color(0x050814));
    g.fill(circle(128, 84, 62));
    // Solar alignment flare right above the monolith crown
    nebulaGlow(g, 128, 52, 42, new Color(255, 245, 200, 210));
    sparkle(g, 128, 52, 24, Color.WHITE);
    // Rocky lunar horizon
    GeneralPath ground = new GeneralPath();
    ground.moveTo(0, 212);
    ground.quadTo(68, 198, 128, 204);
    ground.quadTo(192, 196, 256, 214);
    ground.lineTo(256, 256); ground.lineTo(0, 256); ground.closePath();
    g.setPaint(new GradientPaint(0, 196, new Color(0x334155), 0, 256, new Color(0x0B0F1A)));
    g.fill(ground);
    // Stark 1:4:9 obsidian monolith slab
    g.setColor(new Color(0x040508));
    g.fill(new Rectangle2D.Double(98, 66, 60, 152));
    // Subtle cold specular edge light
    g.setPaint(new GradientPaint(98, 66, new Color(255, 245, 215, 210), 98, 218, new Color(148, 163, 184, 40)));
    g.setStroke(new BasicStroke(2f));
    g.draw(new Rectangle2D.Double(98, 66, 60, 152));
    g.setPaint(new GradientPaint(98, 66, new Color(255, 255, 255, 28), 158, 218, new Color(0, 0, 0, 0)));
    g.fill(new Rectangle2D.Double(99, 67, 22, 150));
  }

  /** Alien — Sleek biomechanical crested silhouette in emerald Nostromo mist. */
  private static void xenomorph(Graphics2D g) {
    sky(g, new Color(0x093829), new Color(0x020A08), 1979, 18);
    nebulaGlow(g, 184, 82, 120, new Color(16, 185, 129, 95));
    nebulaGlow(g, 74, 196, 110, new Color(74, 222, 128, 65));
    // Dorsal bio-tubes
    g.setColor(new Color(0x0B1512));
    g.setStroke(new BasicStroke(11f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new Line2D.Double(92, 162, 54, 192));
    g.draw(new Line2D.Double(104, 182, 72, 214));
    // Iconic elongated curved dome head
    GeneralPath dome = new GeneralPath();
    dome.moveTo(192, 182);
    dome.curveTo(212, 148, 214, 108, 182, 78);
    dome.curveTo(146, 44, 72, 46, 38, 76);
    dome.curveTo(24, 90, 32, 118, 62, 128);
    dome.curveTo(94, 138, 112, 158, 122, 198);
    dome.lineTo(154, 206);
    dome.curveTo(168, 206, 182, 196, 192, 182);
    dome.closePath();
    g.setPaint(new LinearGradientPaint(38, 56, 208, 198, new float[]{0f, 0.45f, 1f},
        new Color[]{new Color(0x1E2926), new Color(0x090E0D), new Color(0x020404)}));
    g.fill(dome);
    // Translucent emerald-lit smooth carapace sheen
    GeneralPath sheen = new GeneralPath();
    sheen.moveTo(52, 76);
    sheen.curveTo(92, 54, 150, 56, 182, 86);
    sheen.curveTo(156, 72, 102, 72, 62, 92);
    sheen.closePath();
    g.setPaint(new GradientPaint(52, 62, new Color(110, 231, 183, 180), 186, 86, new Color(52, 211, 153, 60)));
    g.fill(sheen);
    // Ribbed biomechanical side ridge
    g.setColor(new Color(52, 211, 153, 85));
    g.setStroke(new BasicStroke(2.2f));
    for (int i = 0; i < 4; i++) {
      g.draw(new Arc2D.Double(104 + i * 12, 92 + i * 5, 34, 48, 140, 85, Arc2D.OPEN));
    }
    // Glinting chrome teeth / jaw
    g.setColor(new Color(0xE2E8F0));
    GeneralPath jaw = new GeneralPath();
    jaw.moveTo(154, 168); jaw.lineTo(194, 160); jaw.lineTo(188, 174); jaw.lineTo(156, 178); jaw.closePath();
    g.fill(jaw);
    g.setColor(new Color(0x040706));
    g.setStroke(new BasicStroke(2f));
    for (int i = 0; i < 4; i++) g.drawLine(162 + i * 8, 162, 160 + i * 8, 178);
    // Acid-green rim outline
    g.setColor(new Color(74, 222, 128, 140));
    g.setStroke(new BasicStroke(2f));
    g.draw(dome);
  }

  /** Alien — Misty Ovomorph pod with glowing emerald fissure. */
  private static void ovomorph(Graphics2D g) {
    sky(g, new Color(0x0B3B2B), new Color(0x020907), 1986, 0);
    nebulaGlow(g, 128, 92, 118, new Color(34, 197, 94, 120));
    // Floor mist
    g.setPaint(new GradientPaint(0, 198, new Color(16, 185, 129, 0), 0, 256, new Color(16, 185, 129, 95)));
    g.fillRect(0, 198, SIZE, 58);
    // Glowing green core rising from open crown
    nebulaGlow(g, 128, 84, 58, new Color(134, 239, 172, 225));
    // Pod body
    GeneralPath pod = new GeneralPath();
    pod.moveTo(128, 56);
    pod.curveTo(188, 66, 206, 146, 184, 212);
    pod.curveTo(164, 236, 92, 236, 72, 212);
    pod.curveTo(50, 146, 68, 66, 128, 56);
    pod.closePath();
    g.setPaint(new RadialGradientPaint(new Point2D.Double(128, 96), 130f,
        new float[]{0f, 0.55f, 1f}, new Color[]{new Color(0x2F4F3E), new Color(0x162920), new Color(0x060E0B)}));
    g.fill(pod);
    // Ribbed organic texture
    g.setColor(new Color(16, 185, 129, 65));
    g.setStroke(new BasicStroke(2.2f));
    for (int i = -2; i <= 2; i++) {
      g.draw(new Arc2D.Double(128 + i * 22 - 20, 68, 40, 152, i < 0 ? 110 : -70, 140, Arc2D.OPEN));
    }
    // Four curling leathery crown petals opening around a glowing bio-mist core
    g.setPaint(new RadialGradientPaint(new Point2D.Double(128, 86), 44f,
        new float[]{0f, 0.45f, 1f}, new Color[]{new Color(0xECFDF5), new Color(0x4ADE80), new Color(22, 163, 74, 0)}));
    g.fill(new Ellipse2D.Double(86, 56, 84, 54));
    g.setPaint(new GradientPaint(128, 52, new Color(0x3F6A4E), 128, 118, new Color(0x11241B)));
    GeneralPath petalL = new GeneralPath();
    petalL.moveTo(128, 106); petalL.quadTo(92, 92, 70, 66); petalL.quadTo(94, 56, 118, 82); petalL.closePath();
    GeneralPath petalR = new GeneralPath();
    petalR.moveTo(128, 106); petalR.quadTo(164, 92, 186, 66); petalR.quadTo(162, 56, 138, 82); petalR.closePath();
    g.fill(petalL);
    g.fill(petalR);
    g.setColor(new Color(134, 239, 172, 150));
    g.setStroke(new BasicStroke(1.8f));
    g.draw(petalL);
    g.draw(petalR);
    // Floating acid-green bio-spores rising from the open egg
    for (double[] sp : new double[][]{{128, 44, 3.2}, {114, 54, 2.2}, {142, 52, 2.5}, {124, 66, 2.0}, {136, 38, 1.8}}) {
      nebulaGlow(g, sp[0], sp[1], sp[2] * 3.5, new Color(134, 239, 172, 160));
      g.setColor(new Color(0xECFDF5));
      g.fill(circle(sp[0], sp[1], sp[2]));
    }
  }

  /** Blade Runner — Foil origami unicorn over rain-drenched neon cyberpunk skyline. */
  private static void bladeRunner(Graphics2D g) {
    g.setPaint(new LinearGradientPaint(0, 0, 0, SIZE, new float[]{0f, 0.55f, 1f},
        new Color[]{new Color(0x0B0820), new Color(0x2A0B3B), new Color(0x091A2E)}));
    g.fillRect(0, 0, SIZE, SIZE);
    nebulaGlow(g, 64, 92, 105, new Color(236, 72, 153, 125));
    nebulaGlow(g, 198, 108, 105, new Color(34, 211, 238, 120));
    // Futuristic pyramid megastructures & skyline
    g.setColor(new Color(0x090814));
    GeneralPath pyr = new GeneralPath();
    pyr.moveTo(24, 210); pyr.lineTo(82, 92); pyr.lineTo(132, 92); pyr.lineTo(190, 210); pyr.closePath();
    g.fill(pyr);
    g.fillRect(0, 120, 44, 136);
    g.fillRect(204, 104, 52, 152);
    // Neon building windows
    g.setColor(new Color(244, 114, 182, 170));
    for (int y = 112; y < 190; y += 14) g.fillRect(88, y, 36, 3);
    g.setColor(new Color(34, 211, 238, 170));
    for (int y = 118; y < 196; y += 16) g.fillRect(216, y, 24, 3);
    // Diagonal cyberpunk rain streaks
    Random r = new Random(2049);
    g.setStroke(new BasicStroke(1.2f));
    for (int i = 0; i < 38; i++) {
      int rx = r.nextInt(SIZE);
      int ry = r.nextInt(SIZE);
      g.setColor(i % 2 == 0 ? new Color(34, 211, 238, 65) : new Color(244, 114, 182, 65));
      g.drawLine(rx, ry, rx - 6, ry + 22);
    }
    // Luminous metallic origami unicorn silhouette
    GeneralPath uni = new GeneralPath();
    uni.moveTo(188, 52);  // horn tip
    uni.lineTo(164, 92);  // forehead
    uni.lineTo(198, 110); // muzzle
    uni.lineTo(168, 120); // jaw
    uni.lineTo(156, 154); // chest
    uni.lineTo(176, 214); // front leg
    uni.lineTo(156, 214);
    uni.lineTo(136, 168); // belly
    uni.lineTo(94, 168);
    uni.lineTo(74, 214);  // hind leg
    uni.lineTo(54, 214);
    uni.lineTo(72, 152);  // flank
    uni.lineTo(44, 146);  // tail
    uni.lineTo(76, 126);  // back
    uni.lineTo(126, 122);
    uni.lineTo(146, 86);  // neck
    uni.closePath();
    g.setPaint(new LinearGradientPaint(54, 52, 198, 214, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0xF8FAFC), new Color(0x67E8F9), new Color(0xF472B6)}));
    g.fill(uni);
    // Origami fold crease lines
    g.setColor(new Color(15, 23, 42, 130));
    g.setStroke(new BasicStroke(2f));
    g.draw(new Line2D.Double(146, 86, 156, 154));
    g.draw(new Line2D.Double(126, 122, 136, 168));
    g.draw(new Line2D.Double(76, 126, 94, 168));
    g.draw(new Line2D.Double(164, 92, 168, 120));
    g.setColor(new Color(255, 255, 255, 210));
    g.setStroke(new BasicStroke(1.6f));
    g.draw(uni);
  }

  /** Star Trek — Gleaming brushed-gold Starfleet delta insignia on warp starfield. */
  private static void starfleet(Graphics2D g) {
    sky(g, new Color(0x163A70), new Color(0x040B1C), 1701, 44);
    // Warp streaks
    Random r = new Random(1701);
    for (int i = 0; i < 24; i++) {
      double ang = r.nextDouble() * Math.PI * 2;
      double d1 = 44 + r.nextDouble() * 48;
      double d2 = d1 + 24 + r.nextDouble() * 44;
      g.setColor(new Color(147, 197, 253, 55 + r.nextInt(95)));
      g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(new Line2D.Double(128 + Math.cos(ang) * d1, 128 + Math.sin(ang) * d1,
          128 + Math.cos(ang) * d2, 128 + Math.sin(ang) * d2));
    }
    // Silver oval backing ring
    g.setPaint(new LinearGradientPaint(58, 72, 198, 184, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0xF8FAFC), new Color(0x94A3B8), new Color(0x334155)}));
    g.setStroke(new BasicStroke(12f));
    g.draw(new Ellipse2D.Double(62, 82, 132, 92));
    // Asymmetric gold delta arrowhead
    GeneralPath delta = new GeneralPath();
    delta.moveTo(128, 30);
    delta.quadTo(164, 118, 186, 210);
    delta.quadTo(148, 166, 124, 162);
    delta.quadTo(96, 164, 70, 218);
    delta.quadTo(96, 124, 128, 30);
    delta.closePath();
    g.setPaint(new LinearGradientPaint(74, 30, 186, 218, new float[]{0f, 0.45f, 1f},
        new Color[]{new Color(0xFEF08A), new Color(0xEAB308), new Color(0x92400E)}));
    g.fill(delta);
    // Bevel highlight on left half
    GeneralPath leftBevel = new GeneralPath();
    leftBevel.moveTo(128, 30);
    leftBevel.lineTo(124, 162);
    leftBevel.quadTo(96, 164, 70, 218);
    leftBevel.quadTo(96, 124, 128, 30);
    leftBevel.closePath();
    g.setColor(new Color(255, 255, 255, 65));
    g.fill(leftBevel);
    g.setColor(new Color(254, 249, 195, 210));
    g.setStroke(new BasicStroke(2f));
    g.draw(delta);
    sparkle(g, 128, 42, 18, Color.WHITE);
  }

  /** Star Trek — Iconic saucer + twin glowing warp nacelles streaking through space. */
  private static void starship(Graphics2D g) {
    sky(g, new Color(0x1E2F6B), new Color(0x050919), 1702, 48);
    nebulaGlow(g, 182, 74, 108, new Color(96, 165, 250, 95));
    Graphics2D r = (Graphics2D) g.create();
    r.rotate(Math.toRadians(-32), 128, 128);
    // Twin warp trails
    glowLine(r, 12, 92, 92, 92, 3.5f, new Color(0x38BDF8), new Color(0xE0F2FE));
    glowLine(r, 12, 164, 92, 164, 3.5f, new Color(0x38BDF8), new Color(0xE0F2FE));
    // Pylons
    r.setColor(new Color(0x94A3B8));
    r.setStroke(new BasicStroke(7f));
    r.drawLine(98, 128, 114, 92);
    r.drawLine(98, 128, 114, 164);
    // Nacelles
    for (int ny : new int[]{84, 156}) {
      r.setPaint(new GradientPaint(70, ny, new Color(0xE2E8F0), 152, ny + 16, new Color(0x475569)));
      r.fill(new RoundRectangle2D.Double(68, ny, 86, 16, 12, 12));
      r.setColor(new Color(0x38BDF8));
      r.fill(new RoundRectangle2D.Double(78, ny + 4, 52, 8, 6, 6));
      r.setColor(new Color(0xEF4444));
      r.fill(new Ellipse2D.Double(142, ny + 1, 14, 14));
    }
    // Engineering hull & neck
    r.setPaint(new GradientPaint(86, 116, new Color(0xCBD5E1), 160, 140, new Color(0x475569)));
    r.fill(new RoundRectangle2D.Double(86, 116, 74, 24, 20, 20));
    r.setColor(new Color(0x38BDF8));
    r.fill(circle(154, 128, 7));
    // Primary saucer section
    r.setPaint(new RadialGradientPaint(new Point2D.Double(174, 116), 56f,
        new float[]{0f, 0.7f, 1f}, new Color[]{Color.WHITE, new Color(0xCBD5E1), new Color(0x64748B)}));
    r.fill(circle(182, 128, 46));
    r.setColor(new Color(71, 85, 105, 110));
    r.setStroke(new BasicStroke(1.8f));
    r.draw(circle(182, 128, 30));
    r.fill(circle(182, 128, 10));
    r.dispose();
  }

  /** Star Wars — Twin desert suns setting over Tatooine dunes. */
  private static void twinSuns(Graphics2D g) {
    g.setPaint(new LinearGradientPaint(0, 0, 0, SIZE, new float[]{0f, 0.36f, 0.68f, 1f},
        new Color[]{new Color(0x1E1038), new Color(0x882442), new Color(0xE86A2C), new Color(0xF6B352)}));
    g.fillRect(0, 0, SIZE, SIZE);
    // Upper golden sun
    nebulaGlow(g, 152, 80, 74, new Color(255, 242, 180, 165));
    ball(g, 152, 80, 34, Color.WHITE, new Color(0xFEF08A), new Color(0xF59E0B));
    // Lower crimson-orange sun
    nebulaGlow(g, 102, 134, 68, new Color(255, 120, 60, 155));
    ball(g, 102, 134, 26, new Color(0xFFEDD5), new Color(0xFB923C), new Color(0xDC2626));
    // Layered desert dunes
    GeneralPath duneBack = new GeneralPath();
    duneBack.moveTo(0, 182); duneBack.quadTo(96, 152, 190, 178); duneBack.quadTo(226, 188, 256, 174);
    duneBack.lineTo(256, 256); duneBack.lineTo(0, 256); duneBack.closePath();
    g.setColor(new Color(0x3D1320));
    g.fill(duneBack);
    GeneralPath duneFront = new GeneralPath();
    duneFront.moveTo(0, 198); duneFront.quadTo(72, 184, 146, 206); duneFront.quadTo(208, 222, 256, 194);
    duneFront.lineTo(256, 256); duneFront.lineTo(0, 256); duneFront.closePath();
    g.setColor(new Color(0x14060B));
    g.fill(duneFront);
    // Desert dome hut & vaporator silhouettes
    g.fill(new Arc2D.Double(166, 176, 46, 36, 0, 180, Arc2D.CHORD));
    g.setStroke(new BasicStroke(3f));
    g.drawLine(58, 154, 58, 200);
    g.setStroke(new BasicStroke(2f));
    g.drawLine(50, 166, 66, 166);
    g.drawLine(52, 178, 64, 178);
  }

  /** Star Wars — Crossed glowing cyan & crimson plasma blades with clash flare. */
  private static void lightsabers(Graphics2D g) {
    sky(g, new Color(0x171426), new Color(0x04040A), 1977, 32);
    nebulaGlow(g, 82, 82, 105, new Color(56, 189, 248, 85));
    nebulaGlow(g, 174, 82, 105, new Color(239, 68, 68, 85));
    // Crossed blades
    glowLine(g, 74, 188, 212, 42, 6.5f, new Color(0x38BDF8), Color.WHITE);
    glowLine(g, 182, 188, 44, 42, 6.5f, new Color(0xEF4444), Color.WHITE);
    // Metallic hilts
    drawHilt(g, 74, 188, 44, 220);
    drawHilt(g, 182, 188, 212, 220);
    // Intense clash burst at intersection (128, 131)
    nebulaGlow(g, 128, 131, 46, new Color(255, 255, 255, 225));
    sparkle(g, 128, 131, 30, Color.WHITE);
  }

  private static void drawHilt(Graphics2D g, double x1, double y1, double x2, double y2) {
    g.setStroke(new BasicStroke(12f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
    g.setColor(new Color(0x94A3B8));
    g.draw(new Line2D.Double(x1, y1, x2, y2));
    g.setStroke(new BasicStroke(6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
    g.setColor(new Color(0x1E293B));
    g.draw(new Line2D.Double((x1 + x2) / 2, (y1 + y2) / 2, x2, y2));
  }

  /** Star Wars — Glossy obsidian samurai-style sci-fi helmet with crimson rim lighting. */
  private static void darkHelmet(Graphics2D g) {
    sky(g, new Color(0x3B0810), new Color(0x060408), 1980, 24);
    nebulaGlow(g, 206, 118, 116, new Color(239, 68, 68, 125));
    nebulaGlow(g, 52, 118, 96, new Color(56, 189, 248, 70));
    // Flared helmet silhouette
    GeneralPath h = new GeneralPath();
    h.moveTo(128, 34);
    h.curveTo(182, 34, 198, 86, 204, 134);
    h.lineTo(222, 196);
    h.quadTo(184, 214, 158, 214);
    h.lineTo(128, 224);
    h.lineTo(98, 214);
    h.quadTo(72, 214, 34, 196);
    h.lineTo(52, 134);
    h.curveTo(58, 86, 74, 34, 128, 34);
    h.closePath();
    g.setPaint(new LinearGradientPaint(44, 34, 212, 218, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0x272A34), new Color(0x0B0C10), new Color(0x1B090C)}));
    g.fill(h);
    // Central dome ridge & gloss
    g.setPaint(new GradientPaint(120, 36, new Color(255, 255, 255, 95), 136, 130, new Color(255, 255, 255, 0)));
    g.fill(new RoundRectangle2D.Double(121, 38, 14, 92, 8, 8));
    // Brow bar
    g.setColor(new Color(0x334155));
    g.fill(new RoundRectangle2D.Double(70, 116, 116, 12, 6, 6));
    // Angled dark lenses
    g.setColor(new Color(0x020305));
    GeneralPath eyeL = new GeneralPath();
    eyeL.moveTo(78, 130); eyeL.lineTo(120, 136); eyeL.lineTo(116, 152); eyeL.lineTo(84, 146); eyeL.closePath();
    GeneralPath eyeR = new GeneralPath();
    eyeR.moveTo(178, 130); eyeR.lineTo(136, 136); eyeR.lineTo(140, 152); eyeR.lineTo(172, 146); eyeR.closePath();
    g.fill(eyeL); g.fill(eyeR);
    g.setColor(new Color(239, 68, 68, 150));
    g.setStroke(new BasicStroke(1.6f));
    g.draw(eyeR);
    g.setColor(new Color(125, 211, 252, 110));
    g.draw(eyeL);
    // Triangular breathing grille
    GeneralPath grille = new GeneralPath();
    grille.moveTo(128, 158); grille.lineTo(160, 204); grille.lineTo(96, 204); grille.closePath();
    g.setColor(new Color(0x1E293B));
    g.fill(grille);
    g.setColor(new Color(0x94A3B8));
    g.setStroke(new BasicStroke(2.6f));
    for (int gx : new int[]{110, 120, 128, 136, 146}) {
      int topY = 162 + Math.abs(gx - 128) * 10 / 16;
      g.drawLine(gx, topY, gx, 200);
    }
    // Crimson edge highlight on right cheek
    g.setColor(new Color(248, 113, 113, 155));
    g.setStroke(new BasicStroke(2.2f));
    g.draw(new Line2D.Double(204, 134, 222, 196));
  }

  /** DC — Golden bat-signal spotlight cutting through stormy Gotham night clouds. */
  private static void gothamSignal(Graphics2D g) {
    g.setPaint(new LinearGradientPaint(0, 0, 0, SIZE, new float[]{0f, 0.7f, 1f},
        new Color[]{new Color(0x070B18), new Color(0x1A2238), new Color(0x0B0E17)}));
    g.fillRect(0, 0, SIZE, SIZE);
    // Searchlight beam cone from lower left
    GeneralPath beam = new GeneralPath();
    beam.moveTo(34, 256); beam.lineTo(84, 72); beam.lineTo(208, 138); beam.lineTo(94, 256); beam.closePath();
    g.setPaint(new GradientPaint(132, 108, new Color(254, 240, 138, 135), 48, 256, new Color(254, 240, 138, 20)));
    g.fill(beam);
    // Glowing yellow-gold spotlight oval on clouds
    nebulaGlow(g, 136, 112, 92, new Color(250, 204, 21, 145));
    g.setPaint(new RadialGradientPaint(new Point2D.Double(136, 112), 70f,
        new float[]{0f, 0.78f, 1f}, new Color[]{new Color(0xFEF9C3), new Color(0xFACC15), new Color(234, 179, 8, 210)}));
    g.fill(new Ellipse2D.Double(66, 62, 140, 100));
    // Iconic sleek bat silhouette centered in the light
    GeneralPath bat = new GeneralPath();
    bat.moveTo(136, 94);
    bat.lineTo(142, 84); bat.lineTo(146, 98);  // right ear
    bat.quadTo(166, 98, 192, 86);              // right wing tip
    bat.quadTo(186, 114, 170, 126);
    bat.quadTo(156, 118, 148, 132);
    bat.quadTo(140, 126, 136, 142);            // tail point
    bat.quadTo(132, 126, 124, 132);
    bat.quadTo(116, 118, 102, 126);
    bat.quadTo(86, 114, 80, 86);               // left wing tip
    bat.quadTo(106, 98, 126, 98);
    bat.lineTo(130, 84); bat.lineTo(136, 94);  // left ear
    bat.closePath();
    g.setColor(new Color(0x090B12));
    g.fill(bat);
    // Gothic skyline spires along bottom
    g.setColor(new Color(0x05070E));
    g.fillRect(0, 210, 36, 46);
    g.fillRect(42, 194, 26, 62);
    g.fillRect(182, 188, 32, 68);
    g.fillRect(218, 206, 38, 50);
    GeneralPath spire = new GeneralPath();
    spire.moveTo(198, 158); spire.lineTo(208, 188); spire.lineTo(188, 188); spire.closePath();
    g.fill(spire);
  }

  /** DC — Faceted crimson & gold Kryptonian diamond shield crest. */
  private static void manOfSteel(Graphics2D g) {
    sky(g, new Color(0x1D4ED8), new Color(0x071333), 1938, 36);
    nebulaGlow(g, 128, 124, 118, new Color(239, 68, 68, 85));
    // Outer pentagon diamond shield
    GeneralPath shield = new GeneralPath();
    shield.moveTo(64, 58); shield.lineTo(192, 58); shield.lineTo(222, 106);
    shield.lineTo(128, 214); shield.lineTo(34, 106); shield.closePath();
    g.setPaint(new LinearGradientPaint(34, 58, 222, 214, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0xEF4444), new Color(0xB91C1C), new Color(0x7F1D1D)}));
    g.fill(shield);
    // Inner gold field
    GeneralPath inner = new GeneralPath();
    inner.moveTo(74, 72); inner.lineTo(182, 72); inner.lineTo(204, 106);
    inner.lineTo(128, 194); inner.lineTo(52, 106); inner.closePath();
    g.setPaint(new LinearGradientPaint(52, 72, 204, 194, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0xFEF08A), new Color(0xFACC15), new Color(0xCA8A04)}));
    g.fill(inner);
    // Bold stylized crimson S-curve ribbon inside shield
    Graphics2D s = (Graphics2D) g.create();
    s.clip(inner);
    s.setColor(new Color(0xDC2626));
    s.setStroke(new BasicStroke(24f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    GeneralPath curve = new GeneralPath();
    curve.moveTo(176, 84);
    curve.curveTo(120, 62, 68, 92, 104, 114);
    curve.curveTo(148, 134, 184, 154, 122, 178);
    curve.quadTo(96, 186, 78, 168);
    s.draw(curve);
    // Metallic diagonal sheen
    s.setPaint(new GradientPaint(50, 50, new Color(255, 255, 255, 95), 140, 140, new Color(255, 255, 255, 0)));
    s.fill(new Rectangle2D.Double(30, 50, 196, 80));
    s.dispose();
    g.setColor(new Color(254, 226, 226, 170));
    g.setStroke(new BasicStroke(3f));
    g.draw(shield);
  }

  /** Marvel — Glowing cyan-white Arc Reactor ring with radial electromagnetic coils. */
  private static void arcReactor(Graphics2D g) {
    sky(g, new Color(0x0B243B), new Color(0x030711), 2008, 0);
    nebulaGlow(g, 128, 128, 126, new Color(34, 211, 238, 155));
    // Titanium housing ring
    g.setPaint(new LinearGradientPaint(30, 30, 226, 226, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0x94A3B8), new Color(0x334155), new Color(0x0F172A)}));
    g.fill(circle(128, 128, 96));
    g.setColor(new Color(0x06101D));
    g.fill(circle(128, 128, 84));
    // Radiant plasma ring
    g.setPaint(new RadialGradientPaint(new Point2D.Double(128, 128), 80f,
        new float[]{0.48f, 0.72f, 0.92f, 1f},
        new Color[]{new Color(0x38BDF8), Color.WHITE, new Color(0x67E8F9), new Color(6, 182, 212, 180)}));
    g.fill(circle(128, 128, 78));
    // Inner dark recess
    g.setColor(new Color(0x081726));
    g.fill(circle(128, 128, 48));
    // 10 radial copper/steel coils wrapped around the plasma ring
    Graphics2D r = (Graphics2D) g.create();
    for (int i = 0; i < 10; i++) {
      r.setPaint(new GradientPaint(120, 48, new Color(0x475569), 136, 82, new Color(0x1E293B)));
      r.fill(new RoundRectangle2D.Double(121, 46, 14, 34, 4, 4));
      r.setColor(new Color(0xD97706));
      r.fill(new Rectangle2D.Double(123, 52, 10, 4));
      r.fill(new Rectangle2D.Double(123, 68, 10, 4));
      r.rotate(Math.toRadians(36), 128, 128);
    }
    r.dispose();
    // Blazing core
    nebulaGlow(g, 128, 128, 44, new Color(103, 232, 249, 230));
    g.setPaint(new RadialGradientPaint(new Point2D.Double(128, 128), 26f,
        new float[]{0f, 0.55f, 1f}, new Color[]{Color.WHITE, new Color(0xBAE6FD), new Color(0x0284C7)}));
    g.fill(circle(128, 128, 24));
    g.setColor(new Color(0x334155));
    g.setStroke(new BasicStroke(3f));
    g.draw(circle(128, 128, 30));
  }

  /** Marvel — Crimson Web-Slinger hero mask with expressive white angular lenses. */
  private static void webSlinger(Graphics2D g) {
    sky(g, new Color(0x7F1D1D), new Color(0x1A0408), 1962, 0);
    // Mask base
    Shape mask = new Ellipse2D.Double(32, 20, 192, 216);
    g.setPaint(new RadialGradientPaint(new Point2D.Double(112, 92), 140f,
        new float[]{0f, 0.65f, 1f}, new Color[]{new Color(0xEF4444), new Color(0xDC2626), new Color(0x7F1D1D)}));
    g.fill(mask);
    // Radial & concentric web lines clipped to mask
    Graphics2D w = (Graphics2D) g.create();
    w.clip(mask);
    w.setColor(new Color(15, 10, 15, 165));
    w.setStroke(new BasicStroke(2.6f));
    double cx = 128, cy = 122;
    for (int i = 0; i < 12; i++) {
      double ang = Math.toRadians(i * 30);
      w.draw(new Line2D.Double(cx, cy, cx + Math.cos(ang) * 140, cy + Math.sin(ang) * 140));
    }
    for (int rad : new int[]{34, 64, 96, 128}) {
      w.draw(circle(cx, cy, rad));
    }
    w.dispose();
    // Expressive angular lenses with thick obsidian rims
    for (int s : new int[]{-1, 1}) {
      GeneralPath lens = new GeneralPath();
      lens.moveTo(128 + s * 14, 134);
      lens.quadTo(128 + s * 36, 92, 128 + s * 78, 86);
      lens.quadTo(128 + s * 76, 146, 128 + s * 28, 154);
      lens.closePath();
      g.setColor(new Color(0x090A0F));
      g.setStroke(new BasicStroke(16f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(lens);
      g.setPaint(new GradientPaint(128, 90, Color.WHITE, 128, 154, new Color(0xCBD5E1)));
      g.fill(lens);
    }
  }

  /** Marvel — Brushed metallic concentric crimson/silver/navy Vibranium Shield. */
  private static void starShield(Graphics2D g) {
    sky(g, new Color(0x1E293B), new Color(0x050914), 1941, 18);
    double cx = 128, cy = 128;
    // Outer crimson ring
    g.setColor(new Color(0xB91C1C)); g.fill(circle(cx, cy, 102));
    // Silver ring
    g.setColor(new Color(0xE2E8F0)); g.fill(circle(cx, cy, 82));
    // Inner crimson ring
    g.setColor(new Color(0xB91C1C)); g.fill(circle(cx, cy, 62));
    // Navy core
    g.setColor(new Color(0x1E3A8A)); g.fill(circle(cx, cy, 42));
    // Crisp white center star
    g.setColor(new Color(0xF8FAFC));
    g.fill(star5(cx, cy, 36, 14));
    // Radial brushed metal sheen across whole shield
    Graphics2D s = (Graphics2D) g.create();
    s.clip(circle(cx, cy, 102));
    s.setPaint(new LinearGradientPaint(26, 26, 230, 230,
        new float[]{0f, 0.35f, 0.5f, 0.65f, 1f},
        new Color[]{new Color(255, 255, 255, 115), new Color(255, 255, 255, 18),
            new Color(255, 255, 255, 75), new Color(0, 0, 0, 25), new Color(0, 0, 0, 120)}));
    s.fillRect(0, 0, SIZE, SIZE);
    s.setColor(new Color(255, 255, 255, 90));
    s.setStroke(new BasicStroke(2.2f));
    s.draw(circle(cx, cy, 101));
    s.dispose();
  }

  /** Dune — Fiery spice-dusted Arrakis desert, twin moons & colossal sandworm silhouette. */
  private static void arrakis(Graphics2D g) {
    g.setPaint(new LinearGradientPaint(0, 0, 0, SIZE, new float[]{0f, 0.45f, 0.78f, 1f},
        new Color[]{new Color(0x3B1306), new Color(0xB45309), new Color(0xF59E0B), new Color(0xFDE68A)}));
    g.fillRect(0, 0, SIZE, SIZE);
    // Twin Arrakis moons
    ball(g, 184, 62, 26, new Color(0xFEF3C7), new Color(0xD97706), new Color(0x78350F));
    ball(g, 74, 54, 12, new Color(0xFEF3C7), new Color(0xF59E0B), new Color(0x92400E));
    // Rising colossal ringed sandworm silhouette
    GeneralPath worm = new GeneralPath();
    worm.moveTo(64, 210);
    worm.curveTo(54, 118, 86, 62, 134, 64);
    worm.curveTo(182, 66, 200, 128, 192, 214);
    worm.closePath();
    g.setPaint(new LinearGradientPaint(64, 64, 196, 214, new float[]{0f, 1f},
        new Color[]{new Color(0x451A03), new Color(0x1C0902)}));
    g.fill(worm);
    // Glowing radial worm maw
    g.setColor(new Color(0x0B0401));
    g.fill(circle(128, 124, 38));
    g.setColor(new Color(0xFDE68A));
    g.setStroke(new BasicStroke(2f));
    for (int i = 0; i < 16; i++) {
      double ang = Math.toRadians(i * 22.5);
      g.draw(new Line2D.Double(128 + Math.cos(ang) * 38, 124 + Math.sin(ang) * 38,
          128 + Math.cos(ang) * 20, 124 + Math.sin(ang) * 20));
    }
    // Sweeping desert dunes + spice sparkles
    GeneralPath dune = new GeneralPath();
    dune.moveTo(0, 186); dune.quadTo(92, 166, 178, 194); dune.quadTo(222, 206, 256, 184);
    dune.lineTo(256, 256); dune.lineTo(0, 256); dune.closePath();
    g.setColor(new Color(0x78350F));
    g.fill(dune);
    Random r = new Random(10191);
    for (int i = 0; i < 24; i++) {
      g.setColor(new Color(254, 240, 138, 90 + r.nextInt(120)));
      g.fill(circle(r.nextDouble() * SIZE, 140 + r.nextDouble() * 110, 1.4 + r.nextDouble() * 1.8));
    }
  }

  /** The Matrix — Cascading emerald digital rain & sleek dark reflective shades. */
  private static void digitalRain(Graphics2D g) {
    g.setPaint(new LinearGradientPaint(0, 0, 0, SIZE, new float[]{0f, 1f},
        new Color[]{new Color(0x020C06), new Color(0x041F0E)}));
    g.fillRect(0, 0, SIZE, SIZE);
    Random r = new Random(1999);
    // Cascading neon green code columns
    for (int col = 10; col < SIZE; col += 14) {
      int head = 36 + r.nextInt(200);
      int len = 40 + r.nextInt(110);
      for (int y = head - len; y <= head; y += 10) {
        if (y < 0 || y >= SIZE) continue;
        float frac = (float) (y - (head - len)) / len;
        int alpha = Math.max(20, (int) (frac * 220));
        g.setColor(y == head ? new Color(220, 255, 230, 240) : new Color(34, 197, 94, alpha));
        int w = 4 + r.nextInt(4);
        g.fill(new RoundRectangle2D.Double(col, y, w, 6, 2, 2));
      }
    }
    nebulaGlow(g, 128, 134, 108, new Color(34, 197, 94, 75));
    // Iconic sleek pince-nez sunglasses
    g.setColor(new Color(0x94A3B8));
    g.setStroke(new BasicStroke(4f));
    g.draw(new Arc2D.Double(112, 118, 32, 20, 15, 150, Arc2D.OPEN));
    for (int s : new int[]{-1, 1}) {
      Shape lens = new RoundRectangle2D.Double(s < 0 ? 34 : 138, 104, 84, 52, 34, 34);
      g.setPaint(new LinearGradientPaint(34, 104, 222, 156, new float[]{0f, 1f},
          new Color[]{new Color(0x091A10), new Color(0x020403)}));
      g.fill(lens);
      g.setColor(new Color(74, 222, 128, 175));
      g.setStroke(new BasicStroke(2.6f));
      g.draw(lens);
      // Green reflection streak inside lens
      g.setColor(new Color(134, 239, 172, 120));
      g.fill(new RoundRectangle2D.Double(s < 0 ? 48 : 152, 114, 28, 7, 6, 6));
    }
  }

  /** Back to the Future — Stainless gullwing coupe silhouette, 88mph lightning & twin fire trails. */
  private static void timeMachine(Graphics2D g) {
    g.setPaint(new LinearGradientPaint(0, 0, 0, SIZE, new float[]{0f, 0.55f, 1f},
        new Color[]{new Color(0x0A0A24), new Color(0x1E1B4B), new Color(0x090814)}));
    g.fillRect(0, 0, SIZE, SIZE);
    nebulaGlow(g, 128, 118, 116, new Color(56, 189, 248, 100));
    // Electric 88mph lightning arcs
    glowLine(g, 28, 76, 84, 104, 2.2f, new Color(0x38BDF8), Color.WHITE);
    glowLine(g, 84, 104, 56, 134, 2.2f, new Color(0x38BDF8), Color.WHITE);
    glowLine(g, 228, 70, 176, 104, 2.2f, new Color(0x38BDF8), Color.WHITE);
    glowLine(g, 176, 104, 202, 136, 2.2f, new Color(0x38BDF8), Color.WHITE);
    // Twin blazing orange tire fire trails receding to perspective
    GeneralPath fireL = new GeneralPath();
    fireL.moveTo(64, 176); fireL.lineTo(94, 176); fireL.lineTo(54, 256); fireL.lineTo(14, 256); fireL.closePath();
    GeneralPath fireR = new GeneralPath();
    fireR.moveTo(162, 176); fireR.lineTo(192, 176); fireR.lineTo(242, 256); fireR.lineTo(202, 256); fireR.closePath();
    g.setPaint(new GradientPaint(128, 174, new Color(0xFEF08A), 128, 256, new Color(0xEA580C)));
    g.fill(fireL); g.fill(fireR);
    // Gullwing coupe rear silhouette
    GeneralPath car = new GeneralPath();
    car.moveTo(54, 172);
    car.lineTo(64, 128);
    car.lineTo(90, 96);
    car.lineTo(166, 96);
    car.lineTo(192, 128);
    car.lineTo(202, 172);
    car.closePath();
    g.setPaint(new LinearGradientPaint(54, 96, 202, 172, new float[]{0f, 0.5f, 1f},
        new Color[]{new Color(0xE2E8F0), new Color(0x94A3B8), new Color(0x334155)}));
    g.fill(car);
    // Rear louvers & glowing taillights
    g.setColor(new Color(0x0F172A));
    g.fill(new RoundRectangle2D.Double(88, 104, 80, 26, 6, 6));
    g.fill(new RoundRectangle2D.Double(62, 138, 132, 24, 6, 6));
    g.setColor(new Color(0xEF4444));
    g.fill(new RoundRectangle2D.Double(66, 144, 34, 10, 4, 4));
    g.fill(new RoundRectangle2D.Double(156, 144, 34, 10, 4, 4));
    g.setColor(new Color(0xF59E0B));
    g.fill(new RoundRectangle2D.Double(104, 144, 14, 10, 3, 3));
    g.fill(new RoundRectangle2D.Double(138, 144, 14, 10, 3, 3));
    // Flux blue rear vents
    glowLine(g, 82, 132, 174, 132, 2.8f, new Color(0x38BDF8), new Color(0xE0F2FE));
  }
}
