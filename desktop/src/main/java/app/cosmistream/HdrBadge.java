package app.cosmistream;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;
import javax.swing.JButton;

/**
 * The player's HDR badge: which kind of HDR the video that is playing has (from what mpv decoded, not from the file's
 * name), in the format's own style. Bright when HDR reaches the screen, dim when it is shown as SDR.
 */
final class HdrBadge extends JButton {
  enum Kind { HDR10("HDR10"), HDR10_PLUS("HDR10+"), HLG("HLG"), DOLBY_VISION("Dolby Vision");
    final String label;
    Kind(String label) { this.label = label; }
  }

  private Kind kind;
  private boolean onScreen;
  private boolean hovered;

  HdrBadge() {
    setOpaque(false);
    setContentAreaFilled(false);
    setBorderPainted(false);
    setFocusPainted(false);
    setVisible(false);
    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
      @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
    });
  }

  /** The kind of HDR in mpv's {@code video-params}; null for SDR, or while nothing is decoded yet. */
  static Kind kindOf(Map<String, Object> video, boolean dolbyVision) {
    if (video == null) return null;
    if (dolbyVision) return Kind.DOLBY_VISION;
    String gamma = String.valueOf(video.get("gamma"));
    if (gamma.equals("hlg")) return Kind.HLG;
    if (!gamma.equals("pq")) return null;
    // HDR10+ describes every scene; mpv passes on the scene's brightness only when the file has it.
    return MpvTracks.dbl(video.get("scene-avg")) > 0 || MpvTracks.dbl(video.get("scene-max-r")) > 0 ? Kind.HDR10_PLUS : Kind.HDR10;
  }

  /** mpv's {@code video-target-params}: an HDR signal goes to the display. */
  static boolean sentAsHdr(Map<String, Object> target) {
    if (target == null) return false;
    String out = String.valueOf(target.get("gamma"));
    return out.equals("pq") || out.equals("hlg");
  }

  /** Returns true when the badge changed its size (or came or went). */
  boolean set(Kind kind, boolean onScreen, String tip) {
    boolean moved = kind != this.kind;
    if (moved || onScreen != this.onScreen) repaint();
    this.kind = kind;
    this.onScreen = onScreen;
    setToolTipText(tip);
    if (moved) {
      setVisible(kind != null);
      if (kind != null) getAccessibleContext().setAccessibleName(kind.label);
      revalidate();
    }
    return moved;
  }

  private static Font big() { return Theme.font(Font.BOLD, 13f); }
  private static Font small() { return Theme.font(Font.BOLD, 12f); }

  @Override public Dimension getPreferredSize() {
    int h = Theme.s(30);
    if (kind == null) return new Dimension(0, h);
    int w = kind == Kind.DOLBY_VISION
        ? doubleD() + Theme.s(6) + getFontMetrics(small()).stringWidth("VISION")
        : getFontMetrics(big()).stringWidth(kind.label) + Theme.s(12);
    return new Dimension(w + Theme.s(20), h);
  }

  private static int doubleD() { return Theme.s(20); }

  @Override protected void paintComponent(Graphics g) {
    if (kind == null) return;
    Graphics2D g2 = (Graphics2D) g.create();
    Theme.enableAA(g2);
    int w = getWidth(), h = getHeight();
    if (hovered) {
      g2.setColor(Theme.alpha(Theme.TEXT, 30));
      g2.fillRoundRect(0, 0, w, h, h, h);
    }
    if (!onScreen) g2.setComposite(AlphaComposite.SrcOver.derive(0.5f));
    g2.setColor(Theme.TEXT);
    int x = Theme.s(10);
    if (kind == Kind.DOLBY_VISION) {
      int dh = Theme.s(14), dw = doubleD(), y = (h - dh) / 2;
      paintDoubleD(g2, x, y, dw, dh);
      g2.setFont(small());
      FontMetrics fm = g2.getFontMetrics();
      g2.drawString("VISION", x + dw + Theme.s(6), (h - fm.getHeight()) / 2 + fm.getAscent());
    } else {
      g2.setFont(big());
      FontMetrics fm = g2.getFontMetrics();
      int bh = Theme.s(20), y = (h - bh) / 2, base = (h - fm.getHeight()) / 2 + fm.getAscent();
      float arc = Theme.s(6);
      RoundRectangle2D frame = new RoundRectangle2D.Float(x + 0.75f, y + 0.75f, w - 2 * x - 1.5f, bh - 1.5f, arc, arc);
      g2.setStroke(new BasicStroke(1.5f));
      g2.draw(frame);
      g2.drawString(kind.label, x + Theme.s(6), base);
    }
    g2.dispose();
  }

  /** Two D shapes back to back in a plate. */
  private static void paintDoubleD(Graphics2D g2, int x, int y, int w, int h) {
    double half = w / 2.0 - 1;
    Path2D left = new Path2D.Double();
    left.append(new Arc2D.Double(x - half, y, half * 2, h, -90, 180, Arc2D.OPEN), false);
    left.closePath();
    Path2D right = new Path2D.Double();
    right.append(new Arc2D.Double(x + w - half, y, half * 2, h, 90, 180, Arc2D.OPEN), false);
    right.closePath();
    g2.fill(left);
    g2.fill(right);
  }
}
