package app.cosmistream;

import java.awt.AWTEvent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;

/**
 * TV remote / game controller navigation for the desktop app (Plasma Bigscreen, an air remote, a keyboard): the arrow
 * keys move a gold focus ring to the nearest clickable thing in that direction, Enter clicks it and Escape goes back
 * (closes a popup, else presses the page's Back button, else returns to the sidebar). Plasma Bigscreen's input
 * handler turns the D-pad / left stick into arrows, A into Enter and B into Escape, so this covers gamepads and CEC
 * remotes too.
 *
 * <p>Clickable means: a button ({@link AbstractButton}: every Theme pill, chip, rail and circle button), a combo box,
 * a {@link Theme.ToggleSwitch}, a text field, or a panel with a hand cursor and a mouse listener (poster cards,
 * rows). It works in every screen without per-page code. Text fields keep Left / Right for the caret, and the player
 * keeps its own keys ({@link #suspended}).
 */
final class RemoteNav {
  private final JFrame frame;
  private final BooleanSupplier enabled;
  private final BooleanSupplier suspended;
  private final java.util.function.Supplier<Component> sidebarRef;
  private Component target;
  private boolean ringVisible;
  /** Where the ring is drawn now (layered-pane coordinates); it glides toward the target's bounds. */
  private Rectangle shown;
  private final Ring ring = new Ring();
  /** Follows the target at 60 fps while the ring shows; idle otherwise. */
  private final Timer follow = new Timer(16, e -> followTarget());

  private RemoteNav(JFrame frame, BooleanSupplier enabled, BooleanSupplier suspended,
                    java.util.function.Supplier<Component> sidebar) {
    this.frame = frame;
    this.enabled = enabled;
    this.suspended = suspended;
    this.sidebarRef = sidebar;
  }

  /** The current navigation rail (Escape with nothing to go back to lands there); may be null. */
  private Component sidebar() { return sidebarRef.get(); }

  /** {@code sidebar}: supplies the current navigation rail (the shell rebuilds it); may supply null. */
  static RemoteNav install(JFrame frame, BooleanSupplier enabled, BooleanSupplier suspended,
                           java.util.function.Supplier<Component> sidebar) {
    RemoteNav nav = new RemoteNav(frame, enabled, suspended, sidebar);
    KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(nav::dispatch);
    frame.getLayeredPane().add(nav.ring, JLayeredPane.DRAG_LAYER);
    // The mouse takes over: hide the ring until the next arrow key.
    Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
      if (e.getID() == MouseEvent.MOUSE_MOVED && nav.ringVisible) nav.hideRing();
    }, AWTEvent.MOUSE_MOTION_EVENT_MASK);
    // Started by showRing. An invisible ring also leaves the layered pane's optimised drawing on.
    nav.ring.setVisible(false);
    return nav;
  }

  // ---------- Keys ----------

  private boolean dispatch(KeyEvent e) {
    if (e.getID() != KeyEvent.KEY_PRESSED || !enabled.getAsBoolean() || suspended.getAsBoolean()) return false;
    if (e.isControlDown() || e.isAltDown() || e.isMetaDown()) return false;
    Window w = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
    if (w != frame) return false; // dialogs keep their own keyboard handling
    Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
    boolean inText = focus instanceof JTextComponent && focus.isShowing();
    int k = e.getKeyCode();
    switch (k) {
      case KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_KP_UP, KeyEvent.VK_KP_DOWN,
           KeyEvent.VK_KP_LEFT, KeyEvent.VK_KP_RIGHT -> {
        if (inText && (k == KeyEvent.VK_LEFT || k == KeyEvent.VK_RIGHT || k == KeyEvent.VK_KP_LEFT || k == KeyEvent.VK_KP_RIGHT)) {
          return false; // caret movement
        }
        if (inText) target = focus;
        move(direction(k));
        return true;
      }
      case KeyEvent.VK_ENTER -> {
        if (inText) return false; // submit the search / form
        if (target == null || !ringVisible || !target.isShowing()) return false;
        activate(target);
        return true;
      }
      case KeyEvent.VK_ESCAPE -> {
        if (inText) { // leave the text field, keep its place
          target = focus;
          frame.getRootPane().requestFocusInWindow();
          showRing();
          return true;
        }
        return back();
      }
      default -> {
        return false;
      }
    }
  }

  private static int direction(int k) {
    return switch (k) {
      case KeyEvent.VK_UP, KeyEvent.VK_KP_UP -> 0;
      case KeyEvent.VK_RIGHT, KeyEvent.VK_KP_RIGHT -> 1;
      case KeyEvent.VK_DOWN, KeyEvent.VK_KP_DOWN -> 2;
      default -> 3;
    };
  }

  // ---------- Moving ----------

  private void move(int dir) {
    Container scope = scope();
    List<Component> all = new ArrayList<>();
    collect(scope, all);
    if (all.isEmpty()) return;
    if (target == null || !target.isShowing() || !SwingUtilities.isDescendingFrom(target, scope) || !ringVisible) {
      // First press (or the page changed): start at the top-left of the content, not in the sidebar.
      Component first = null;
      long best = Long.MAX_VALUE;
      for (Component c : all) {
        Component side = sidebar();
        if (side != null && SwingUtilities.isDescendingFrom(c, side) && all.size() > 1) continue;
        Rectangle r = bounds(c);
        if (!frame.getRootPane().getVisibleRect().intersects(r)) continue;
        long score = (long) r.y * 4 + r.x;
        if (score < best) { best = score; first = c; }
      }
      select(first != null ? first : all.get(0));
      return;
    }
    Rectangle cur = bounds(target);
    Component next = null;
    double best = Double.MAX_VALUE;
    for (Component c : all) {
      if (c == target || SwingUtilities.isDescendingFrom(target, c)) continue;
      Rectangle r = bounds(c);
      double primary, ortho;
      boolean overlap;
      switch (dir) {
        case 0 -> { if (r.y + r.height / 2.0 >= cur.y + cur.height / 2.0 || r.y >= cur.y + cur.height * 0.75) continue;
          primary = Math.max(0, cur.y - (r.y + r.height)); ortho = centerGap(r.x, r.width, cur.x, cur.width);
          overlap = r.x < cur.x + cur.width && cur.x < r.x + r.width; }
        case 2 -> { if (r.y + r.height / 2.0 <= cur.y + cur.height / 2.0 || r.y + r.height <= cur.y + cur.height * 0.25) continue;
          primary = Math.max(0, r.y - (cur.y + cur.height)); ortho = centerGap(r.x, r.width, cur.x, cur.width);
          overlap = r.x < cur.x + cur.width && cur.x < r.x + r.width; }
        case 1 -> { if (r.x + r.width / 2.0 <= cur.x + cur.width / 2.0 || r.x + r.width <= cur.x + cur.width * 0.25) continue;
          primary = Math.max(0, r.x - (cur.x + cur.width)); ortho = centerGap(r.y, r.height, cur.y, cur.height);
          overlap = r.y < cur.y + cur.height && cur.y < r.y + r.height; }
        default -> { if (r.x + r.width / 2.0 >= cur.x + cur.width / 2.0 || r.x >= cur.x + cur.width * 0.75) continue;
          primary = Math.max(0, cur.x - (r.x + r.width)); ortho = centerGap(r.y, r.height, cur.y, cur.height);
          overlap = r.y < cur.y + cur.height && cur.y < r.y + r.height; }
      }
      // Same row / column first (overlapping), then the closest; sideways distance counts more than distance ahead.
      double score = primary + ortho * (overlap ? 0.5 : 3) + (overlap ? 0 : 400);
      if (score < best) { best = score; next = c; }
    }
    if (next != null) select(next);
    else showRing(); // edge of the screen: stay
  }

  private static double centerGap(int a, int aw, int b, int bw) {
    return Math.abs((a + aw / 2.0) - (b + bw / 2.0));
  }

  /** Where the candidates are: an open popup menu if there is one, else the whole window. */
  private Container scope() {
    JLayeredPane lp = frame.getLayeredPane();
    for (Component c : lp.getComponentsInLayer(JLayeredPane.POPUP_LAYER)) {
      if (c.isShowing() && c instanceof Container cc) {
        List<Component> inPopup = new ArrayList<>();
        collect(cc, inPopup);
        if (!inPopup.isEmpty()) return cc;
      }
    }
    for (MenuSelectionManagerPath p : MenuSelectionManagerPath.current()) if (p.popup.isShowing()) return p.popup;
    return frame.getRootPane();
  }

  private void collect(Container parent, List<Component> out) {
    for (Component c : parent.getComponents()) {
      if (!c.isShowing() || c == ring) continue;
      if (c.getWidth() < 6 || c.getHeight() < 6) continue;
      if (isClickable(c)) out.add(c);
      if (c instanceof Container cc && !(c instanceof JComboBox)) collect(cc, out);
    }
  }

  static boolean isClickable(Component c) {
    if (!c.isEnabled()) return false;
    if (c instanceof AbstractButton || c instanceof JComboBox || c instanceof Theme.ToggleSwitch) return true;
    if (c instanceof JTextComponent t) return t.isEditable();
    return c.isCursorSet() && c.getCursor().getType() == Cursor.HAND_CURSOR && c.getMouseListeners().length > 0;
  }

  private Rectangle bounds(Component c) {
    return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), frame.getLayeredPane());
  }

  /** What the ring goes around: a button that pops, at its grown size. */
  private Rectangle ringBounds(Component c) {
    if (!(c instanceof JComponent jc)) return bounds(c);
    return SwingUtilities.convertRectangle(c, TvPop.extent(jc), frame.getLayeredPane());
  }

  private void select(Component c) {
    if (target != null && target != c) exit(target); // the old card shrinks back / loses its hover look
    target = c;
    if (c instanceof JComponent jc) smoothScrollTo(jc);
    if (c instanceof JTextComponent) c.requestFocusInWindow();
    else if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextComponent) {
      frame.getRootPane().requestFocusInWindow(); // leave the text field so the next keys navigate
    }
    hover(c);
    showRing();
  }

  // ---------- Activating / going back ----------

  private void activate(Component c) {
    if (c instanceof AbstractButton b) { b.doClick(0); return; }
    if (c instanceof JComboBox<?> cb) { cb.showPopup(); return; }
    if (c instanceof JTextComponent) { c.requestFocusInWindow(); return; }
    // Cards and rows react to mouse clicks: send one at their centre.
    Point p = new Point(c.getWidth() / 2, c.getHeight() / 2);
    long now = System.currentTimeMillis();
    for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
      c.dispatchEvent(new MouseEvent(c, id, now, 0, p.x, p.y, 1, false, MouseEvent.BUTTON1));
    }
  }

  private static void hover(Component c) {
    send(c, MouseEvent.MOUSE_ENTERED, c.getWidth() / 2, c.getHeight() / 2);
  }

  private static void exit(Component c) { send(c, MouseEvent.MOUSE_EXITED, -1, -1); }

  private static boolean synthetic;

  /** True while a listener runs for the remote's selection rather than for the mouse. */
  static boolean synthetic() { return synthetic; }

  private static void send(Component c, int id, int x, int y) {
    synthetic = true;
    try {
      c.dispatchEvent(new MouseEvent(c, id, System.currentTimeMillis(), 0, x, y, 0, false));
    } finally {
      synthetic = false;
    }
  }

  private boolean back() {
    // 1. An open popup menu closes.
    if (scope() != frame.getRootPane()) {
      MenuSelectionManager.defaultManager().clearSelectedPath();
      for (Component c : frame.getLayeredPane().getComponentsInLayer(JLayeredPane.POPUP_LAYER)) c.setVisible(false);
      target = null;
      return true;
    }
    // 2. The page's own Back button (details pages, person pages, studios…).
    List<Component> all = new ArrayList<>();
    collect(frame.getRootPane(), all);
    for (Component c : all) {
      if (c instanceof Theme.CircleIconButton b && b.kind() == Theme.Icon.ARROW_LEFT) {
        b.doClick(0);
        target = null;
        return true;
      }
    }
    // 3. Otherwise back to the sidebar (like Android TV), on its active entry.
    Component side = sidebar();
    if (side != null && side.isShowing() && (target == null || !SwingUtilities.isDescendingFrom(target, side))) {
      Component active = null;
      for (Component c : all) {
        if (!SwingUtilities.isDescendingFrom(c, side)) continue;
        if (active == null) active = c;
        if (c instanceof Theme.RailButton rb && rb.isActive()) { active = c; break; }
      }
      if (active != null) { select(active); return true; }
    }
    return false; // let the page (e.g. a player or a dialog) handle Escape itself
  }

  // ---------- Smooth scrolling ----------

  /** Scrolls [c] into view with the shared glide (Theme.smoothScrollRectToVisible). */
  private void smoothScrollTo(JComponent c) {
    javax.swing.JViewport page = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c);
    for (Component p = c; TvPop.on() && page != null && p != null; p = p.getParent()) {
      if (p instanceof JComponent j && Boolean.TRUE.equals(j.getClientProperty("cs.pageTop"))) { // the Home banner
        Theme.animateViewport(page, new Point(0, 0));
        return;
      }
    }
    Rectangle r = TvPop.extent(c);
    if (TvPop.on() && page != null && page.getClientProperty("cs.row") != null) { // with the row's title above it
      r.y -= Theme.s(64);
      r.height += Theme.s(64 + 16);
    }
    Theme.smoothScrollRectToVisible(c, r);
    // TV UI: the focused card stays where the row's first card starts and the row slides under it, as on Android TV
    // (the last cards stop at the right edge).
    if (TvPop.on() && SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c) instanceof javax.swing.JViewport vp
        && vp.getClientProperty("cs.row") instanceof Container row && row.getComponentCount() > 0) {
      Component item = c;
      while (item != null && item.getParent() != row) item = item.getParent();
      if (item != null) Theme.animateViewport(vp, new Point(item.getX() - row.getComponent(0).getX(), vp.getViewPosition().y));
    }
  }

  // ---------- Focus ring ----------

  /** Moves the drawn ring toward the target's current bounds; repaints only when it moved. */
  private void followTarget() {
    if (!ringVisible || target == null || !target.isShowing()) return;
    if (!TvPop.wantsRing(target)) { // it pops instead: take the ring off the last button
      if (shown != null) repaintRing(shown);
      shown = null;
      return;
    }
    Rectangle want = ringBounds(target);
    if (shown == null) { shown = want; repaintRing(want); return; }
    if (shown.equals(want)) return;
    double k = 0.38;
    Rectangle next = new Rectangle(
        (int) Math.round(shown.x + (want.x - shown.x) * k), (int) Math.round(shown.y + (want.y - shown.y) * k),
        (int) Math.round(shown.width + (want.width - shown.width) * k), (int) Math.round(shown.height + (want.height - shown.height) * k));
    if (Math.abs(next.x - want.x) <= 1 && Math.abs(next.y - want.y) <= 1
        && Math.abs(next.width - want.width) <= 1 && Math.abs(next.height - want.height) <= 1) next = want;
    repaintRing(shown.union(next)); // only around the ring: repainting the whole window made it lag on slow machines
    shown = next;
  }

  private void repaintRing(Rectangle r) {
    int m = Theme.s(8);
    ring.repaint(r.x - m, r.y - m, r.width + 2 * m, r.height + 2 * m);
  }

  private void showRing() {
    ringVisible = true;
    ring.setBounds(0, 0, frame.getLayeredPane().getWidth(), frame.getLayeredPane().getHeight());
    ring.setVisible(true);
    ring.repaint();
    follow.start();
  }

  private void hideRing() {
    ringVisible = false;
    if (target != null && target.isShowing() && target.getMousePosition() == null) exit(target);
    shown = null; // the next arrow key starts the ring on its card, not gliding in from the old one
    follow.stop();
    ring.setVisible(false);
  }

  /** Draws the ring above everything; it has no mouse listeners, so clicks pass straight through. */
  private final class Ring extends JComponent {
    Ring() { setOpaque(false); }

    @Override public boolean contains(int x, int y) { return false; }

    @Override protected void paintComponent(Graphics g) {
      if (!ringVisible || target == null || !target.isShowing() || !TvPop.wantsRing(target)) return;
      Rectangle r = shown != null ? shown : ringBounds(target);
      // Clip to the scroll viewport the card is in, so a half-hidden card's ring doesn't float over the header.
      Component vp = SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, target);
      Rectangle clip = vp == null ? null : SwingUtilities.convertRectangle(vp.getParent(), vp.getBounds(), frame.getLayeredPane());
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      if (clip != null) {
        clip.grow(Theme.s(8), Theme.s(8)); // room for the ring itself around an edge card
        g2.clip(clip);
      }
      int arc = Math.min(Theme.s(18), Math.min(r.width, r.height));
      // A thin ring in the theme's accent (maroon in Cosmic Epoch), no glow, as on the TV apps.
      g2.setStroke(new BasicStroke(Theme.s(2)));
      g2.setColor(Theme.GOLD);
      g2.drawRoundRect(r.x - 3, r.y - 3, r.width + 5, r.height + 5, arc, arc);
      g2.dispose();
    }
  }

  /** Open Swing popup menus (the ones MenuSelectionManager knows about). */
  private record MenuSelectionManagerPath(JPopupMenu popup) {
    static List<MenuSelectionManagerPath> current() {
      List<MenuSelectionManagerPath> out = new ArrayList<>();
      for (javax.swing.MenuElement m : MenuSelectionManager.defaultManager().getSelectedPath()) {
        if (m instanceof JPopupMenu p) out.add(new MenuSelectionManagerPath(p));
      }
      return out;
    }
  }

  /** Plasma Bigscreen (KDE's TV shell): its session names itself in these variables. */
  static boolean isPlasmaBigscreen() {
    for (String v : new String[]{"XDG_SESSION_DESKTOP", "DESKTOP_SESSION", "XDG_CURRENT_DESKTOP", "PLASMA_PLATFORM"}) {
      String s = System.getenv(v);
      if (s != null && (s.toLowerCase(java.util.Locale.ROOT).contains("bigscreen")
          || s.toLowerCase(java.util.Locale.ROOT).contains("mediacenter"))) return true;
    }
    return false;
  }
}
