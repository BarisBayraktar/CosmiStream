package app.cosmistream;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * The TV UI's focus, as in the Android TV app: the focused card's picture grows about its centre in 110 ms and its
 * caption slides down with it; no frame, glow or shadow. The card is drawn by an overlay on the window's layered pane
 * while it is grown, so its row doesn't clip it, its neighbours don't cover it and nothing in the page moves.
 *
 * <p>A card takes part with {@link #attach} and {@code if (TvPop.hides(this)) return;} at the top of its
 * paintComponent. Outside the TV UI nothing changes.
 */
final class TvPop extends JComponent {
  /** Android TV asks for 1.17x and caps it at 1.12x. */
  static final float POSTER = 1.12f;
  static final float WIDE = 1.08f;
  static final float BUTTON = 1.06f;
  private static final int MS = 110;

  private static final class Spec {
    JComponent card;
    float scale;
    boolean ring;
    Supplier<Rectangle> art;
    float t, from, to;
    long start;
    Rectangle drawn;
    Watch watch;
  }

  private static TvPop overlay;
  private static BooleanSupplier tv = () -> false;

  private final List<Spec> active = new ArrayList<>();
  private final Timer timer = new Timer(15, e -> tick());
  private boolean painting;
  private boolean repaintAsked;

  private TvPop() { setOpaque(false); }

  static void install(JFrame frame, BooleanSupplier tvUi) {
    tv = tvUi;
    overlay = new TvPop();
    // Above the page, below popups (quick look, toasts, menus).
    frame.getLayeredPane().add(overlay, JLayeredPane.PALETTE_LAYER);
  }

  /** True in the TV UI: cards pop, so they don't draw a hover / focus frame. */
  static boolean on() { return overlay != null && tv.getAsBoolean(); }

  /** {@code art}: the part that grows, in the card's coordinates (what is below it slides down); null: all of it. */
  static void attach(JComponent card, float scale, boolean ring, Supplier<Rectangle> art) {
    Spec s = new Spec();
    s.card = card;
    s.scale = scale;
    s.ring = ring;
    s.art = art != null ? art : () -> new Rectangle(0, 0, card.getWidth(), card.getHeight());
    card.putClientProperty("cs.tvPop", s);
    card.setDoubleBuffered(false); // it is also painted scaled, straight into the overlay's graphics
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { set(s, true); }
      @Override public void mouseExited(MouseEvent e) { set(s, false); }
    });
    card.addFocusListener(new FocusAdapter() {
      @Override public void focusGained(FocusEvent e) { set(s, true); }
      @Override public void focusLost(FocusEvent e) { set(s, false); }
    });
  }

  private static Spec spec(Component c) {
    return c instanceof JComponent j && j.getClientProperty("cs.tvPop") instanceof Spec s ? s : null;
  }

  /** The overlay draws this card now, so it draws nothing in its own place. */
  static boolean hides(JComponent card) {
    if (overlay == null || overlay.painting) return false;
    Spec s = spec(card);
    if (s == null || !overlay.active.contains(s)) return false;
    // The card itself was repainted (its artwork arrived): the grown edges around it need the new picture too.
    if (!overlay.repaintAsked) overlay.refresh(s);
    return true;
  }

  /** False for cards whose pop alone shows the focus. */
  static boolean wantsRing(Component c) {
    Spec s = spec(c);
    return s == null || s.ring || !on();
  }

  /** The area to scroll into view for a card, with room for its grown size. */
  static Rectangle extent(JComponent c) {
    Rectangle full = new Rectangle(0, 0, c.getWidth(), c.getHeight());
    Spec s = spec(c);
    return s == null || !on() ? full : full.union(grown(s, 1f));
  }

  private static void set(Spec s, boolean in) {
    if (overlay == null || in && !on()) return;
    if (in) for (Spec o : overlay.active) if (o != s) overlay.go(o, 0f); // one focus at a time
    if (in && !overlay.active.contains(s)) {
      s.t = 0f;
      s.drawn = null;
      s.to = 0f;
      overlay.active.add(s);
      overlay.watch(s);
    }
    if (overlay.active.contains(s)) overlay.go(s, in ? 1f : 0f);
  }

  private void go(Spec s, float to) {
    if (s.to == to) return;
    s.from = s.t;
    s.to = to;
    s.start = System.nanoTime();
    if (!timer.isRunning()) timer.start();
  }

  private void tick() {
    JLayeredPane lp = (JLayeredPane) getParent();
    if (lp == null) return;
    if (getWidth() != lp.getWidth() || getHeight() != lp.getHeight()) setBounds(0, 0, lp.getWidth(), lp.getHeight());
    long now = System.nanoTime();
    for (Spec s : new ArrayList<>(active)) {
      float x = Math.min(1f, (now - s.start) / (MS * 1_000_000f));
      float t = s.from + (s.to - s.from) * (1f - (1f - x) * (1f - x)); // decelerate
      if (!s.card.isShowing() || s.to == 0f && x >= 1f) { // done, or its page went away
        active.remove(s);
        unwatch(s);
        s.t = 0f;
        s.to = 0f;
        if (s.drawn != null) repaint(s.drawn);
        s.card.repaint();
        continue;
      }
      Rectangle r = inOverlay(s, t);
      if (t != s.t || !r.equals(s.drawn)) {
        s.t = t;
        repaintAsked = true;
        repaint(s.drawn == null ? r : r.union(s.drawn));
        s.drawn = r;
      }
    }
    // Nothing left to animate: the watch wakes the timer when a grown card moves or goes.
    if (active.stream().allMatch(s -> s.to != 0f && now - s.start >= MS * 1_000_000L)) timer.stop();
  }

  /** Scrolling, relayout and page changes under a grown card. */
  private final class Watch extends java.awt.event.ComponentAdapter
      implements java.awt.event.HierarchyListener, java.awt.event.HierarchyBoundsListener {
    private void wake() { if (!timer.isRunning()) timer.start(); }
    @Override public void componentMoved(java.awt.event.ComponentEvent e) { wake(); }
    @Override public void componentResized(java.awt.event.ComponentEvent e) { wake(); }
    @Override public void ancestorMoved(java.awt.event.HierarchyEvent e) { wake(); }
    @Override public void ancestorResized(java.awt.event.HierarchyEvent e) { wake(); }
    @Override public void hierarchyChanged(java.awt.event.HierarchyEvent e) { wake(); }
  }

  private void watch(Spec s) {
    s.watch = new Watch();
    s.card.addComponentListener(s.watch);
    s.card.addHierarchyListener(s.watch);
    s.card.addHierarchyBoundsListener(s.watch);
  }

  private static void unwatch(Spec s) {
    s.card.removeComponentListener(s.watch);
    s.card.removeHierarchyListener(s.watch);
    s.card.removeHierarchyBoundsListener(s.watch);
    s.watch = null;
  }

  private void refresh(Spec s) {
    if (s.drawn == null) return;
    repaintAsked = true;
    repaint(s.drawn);
  }

  /** Bounds of the grown card at {@code t}, in the card's coordinates. */
  private static Rectangle grown(Spec s, float t) {
    Rectangle a = s.art.get();
    int gx = (int) Math.ceil(a.width * (s.scale - 1f) * t / 2) + 1;
    int gy = (int) Math.ceil(a.height * (s.scale - 1f) * t / 2) + 1;
    Rectangle r = new Rectangle(0, 0, s.card.getWidth(), s.card.getHeight() + slide(s, a, t));
    return r.union(new Rectangle(a.x - gx, a.y - gy, a.width + 2 * gx, a.height + 2 * gy));
  }

  /** How far the caption moves: what the picture grows downward, and a little more (8.5 % at 1.12x, as on TV). */
  private static int slide(Spec s, Rectangle art, float t) {
    return Math.round(art.height * (s.scale - 1f) * 0.71f * t);
  }

  private Rectangle inOverlay(Spec s, float t) {
    return SwingUtilities.convertRectangle(s.card, grown(s, t), this);
  }

  /** The page's viewport; a row's own viewport limits only sideways, so the card can grow out of its row. */
  private Rectangle clipOf(JComponent card) {
    Rectangle clip = new Rectangle(0, 0, getWidth(), getHeight());
    JViewport vp = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, card);
    while (vp != null) {
      JViewport outer = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, vp);
      Rectangle r = SwingUtilities.convertRectangle(vp.getParent(), vp.getBounds(), this);
      if (outer != null) { r.y = 0; r.height = getHeight(); }
      clip = clip.intersection(r);
      vp = outer;
    }
    return clip;
  }

  @Override public boolean contains(int x, int y) { return false; } // clicks go to the card itself

  @Override protected void paintComponent(Graphics g) {
    repaintAsked = false;
    painting = true;
    try {
      // The card that is growing goes over the ones shrinking back.
      for (Spec s : active) if (s.to == 0f) paintCard(g, s);
      for (Spec s : active) if (s.to != 0f) paintCard(g, s);
    } finally {
      painting = false;
    }
  }

  private void paintCard(Graphics g, Spec s) {
    if (!s.card.isShowing()) return;
    Rectangle clip = clipOf(s.card);
    if (clip.isEmpty()) return;
    java.awt.Point at = SwingUtilities.convertPoint(s.card, 0, 0, this);
    Rectangle a = s.art.get();
    int w = s.card.getWidth(), h = s.card.getHeight();
    Graphics2D base = (Graphics2D) g.create();
    base.clip(clip);
    base.translate(at.x, at.y);
    int artBottom = a.y + a.height;
    if (artBottom < h) {
      Graphics2D c = (Graphics2D) base.create();
      c.translate(0, slide(s, a, s.t));
      c.clipRect(0, artBottom, w, h - artBottom);
      s.card.paint(c);
      c.dispose();
    }
    Graphics2D p = (Graphics2D) base.create();
    double k = 1 + (s.scale - 1) * s.t;
    p.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    p.translate(a.getCenterX(), a.getCenterY());
    p.scale(k, k);
    p.translate(-a.getCenterX(), -a.getCenterY());
    p.clipRect(a.x, a.y, a.width, a.height);
    s.card.paint(p);
    p.dispose();
    base.dispose();
  }
}
