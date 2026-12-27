package app.cosmistream;

import javax.swing.JComponent;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Properties;

/**
 * Settings → Audio & Subtitles → Appearance: a 16:9 "video frame" with a two-line sample subtitle drawn the way mpv
 * draws plain subtitles with the chosen size, colour, outline or box, position and weight (see
 * PlayerOverlay.applySubtitleStyle). It reads the prefs on every paint, so a repaint after a change shows it.
 */
final class SubtitlePreview extends JComponent {
  private static final String[] LINES = {"The night is darkest", "just before the dawn."};
  private final Properties prefs;

  SubtitlePreview(Properties prefs) {
    this.prefs = prefs;
    setOpaque(false);
    setToolTipText(I18n.t("How subtitles will look"));
  }

  @Override public Dimension getPreferredSize() {
    int w = Theme.s(560);
    return new Dimension(w, w * 9 / 16);
  }

  @Override public Dimension getMaximumSize() { return getPreferredSize(); }

  @Override public Dimension getMinimumSize() { return getPreferredSize(); }

  /** mpv's colours for the Color choice (PlayerOverlay.applySubtitleStyle). */
  static Color colorOf(String choice) {
    return switch (choice) {
      case "Yellow" -> new Color(0xFF, 0xE1, 0x4D);
      case "Cyan" -> new Color(0x7F, 0xE8, 0xFF);
      case "Green" -> new Color(0x8C, 0xFF, 0x8C);
      default -> Color.WHITE;
    };
  }

  static double scaleOf(String size) {
    return switch (size) {
      case "Small" -> 0.8;
      case "Large" -> 1.25;
      case "Extra large" -> 1.55;
      default -> 1.0;
    };
  }

  @Override protected void paintComponent(Graphics g) {
    Graphics2D g2 = (Graphics2D) g.create();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      int w = getWidth();
      int h = getHeight();
      Shape frame = new RoundRectangle2D.Float(0, 0, w, h, Theme.s(16), Theme.s(16));
      g2.setClip(frame);
      paintScene(g2, w, h);
      paintSubtitle(g2, w, h);
      g2.setClip(null);
      g2.setColor(new Color(255, 255, 255, 30));
      g2.setStroke(new BasicStroke(1f));
      g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, Theme.s(16), Theme.s(16)));
    } finally {
      g2.dispose();
    }
  }

  /** A dusky film frame: a sky fading to a dark horizon with a warm glow, bright enough to judge contrast against. */
  private static void paintScene(Graphics2D g2, int w, int h) {
    g2.setPaint(new GradientPaint(0, 0, new Color(0x2B, 0x3E, 0x63), 0, h * 0.62f, new Color(0xC9, 0x7B, 0x52)));
    g2.fillRect(0, 0, w, h);
    g2.setPaint(new RadialGradientPaint(new Point2D.Float(w * 0.68f, h * 0.58f), w * 0.32f,
        new float[]{0f, 1f}, new Color[]{new Color(255, 214, 150, 200), new Color(255, 214, 150, 0)}));
    g2.fillRect(0, 0, w, h);
    // Dark hills low in the frame, where subtitles sit.
    int[] xs = {0, (int) (w * 0.18), (int) (w * 0.36), (int) (w * 0.55), (int) (w * 0.78), w, w, 0};
    int[] ys = {(int) (h * 0.66), (int) (h * 0.6), (int) (h * 0.68), (int) (h * 0.62), (int) (h * 0.7), (int) (h * 0.64), h, h};
    g2.setPaint(new GradientPaint(0, h * 0.6f, new Color(0x3A, 0x2E, 0x3A), 0, h, new Color(0x12, 0x10, 0x18)));
    g2.fillPolygon(xs, ys, xs.length);
  }

  private void paintSubtitle(Graphics2D g2, int w, int h) {
    double scale = scaleOf(prefs.getProperty("subs.size", "Normal"));
    Color color = colorOf(prefs.getProperty("subs.color", "White"));
    boolean box = "Shadow box".equals(prefs.getProperty("subs.background", "Outline"));
    boolean raised = "Raised".equals(prefs.getProperty("subs.position", "Bottom"));
    boolean bold = Boolean.parseBoolean(prefs.getProperty("subs.bold", "false"));

    // mpv: sub-font-size 55 on a 720-line frame, times sub-scale; sub-margin-y 22; sub-pos 100 (bottom) or 90.
    float px = (float) (h * 55.0 / 720.0 * scale);
    Font font = Theme.font(bold ? Font.BOLD : Font.PLAIN, px);
    FontRenderContext frc = g2.getFontRenderContext();
    FontMetrics fm = g2.getFontMetrics(font);
    float lineH = fm.getAscent() + fm.getDescent();
    float bottom = (float) (raised ? h * 0.9 : h - h * 22.0 / 720.0);
    float y = bottom - lineH * LINES.length + fm.getAscent();
    float border = (float) Math.max(1.5, h * 3.0 / 720.0 * scale);
    for (String line : LINES) {
      TextLayout tl = new TextLayout(line, font, frc);
      float tw = (float) tl.getAdvance();
      float x = (w - tw) / 2f;
      Shape glyphs = tl.getOutline(AffineTransform.getTranslateInstance(x, y));
      if (box) {
        // background-box: a translucent black box around each line (sub-back-color #A0000000).
        float pad = border * 2f;
        g2.setColor(new Color(0, 0, 0, 0xA0));
        g2.fill(new java.awt.geom.Rectangle2D.Float(x - pad, y - fm.getAscent() - pad / 2f, tw + pad * 2f, lineH + pad));
      } else {
        // outline-and-shadow: a soft drop shadow, then a black outline around the letters.
        Shape shadow = AffineTransform.getTranslateInstance(border * 0.8, border * 0.8).createTransformedShape(glyphs);
        g2.setComposite(AlphaComposite.SrcOver.derive(0.55f));
        g2.setColor(Color.BLACK);
        g2.setStroke(new BasicStroke(border * 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(shadow);
        g2.fill(shadow);
        g2.setComposite(AlphaComposite.SrcOver);
        g2.setColor(Color.BLACK);
        g2.draw(glyphs);
      }
      g2.setColor(color);
      g2.fill(glyphs);
      y += lineH;
    }
  }
}
