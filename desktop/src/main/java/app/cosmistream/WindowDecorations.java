package app.cosmistream;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.Image;
import java.awt.Insets;
import java.awt.LayoutManager2;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.Properties;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JMenuBar;
import javax.swing.JRootPane;
import javax.swing.border.Border;

/**
 * CosmiStream's own title bar for the main window, in the theme's colours.
 *
 * <ul>
 *   <li>Windows, GNU/Linux, the BSDs and GNU/Hurd: the window is undecorated and the app draws the whole title bar
 *       (icon, title, minimize / maximize / close), moves the window when it is dragged, maximizes on a double
 *       click and resizes it from a thin edge. On GNU/Linux, BSD and Hurd it's optional (Settings → Interface,
 *       off by default: the window manager's own decorations, which tiling WMs and desktops style themselves).</li>
 *   <li>macOS: the native title bar becomes transparent with the content underneath, so the bar is themed while
 *       the traffic lights, native fullscreen Spaces, window tiling and the zoom menu stay native.</li>
 * </ul>
 *
 * <p>The bar lives in the root pane's layered pane (as Swing's own decorated frames do), not in the content pane,
 * so it survives the app replacing the content pane. It hides in fullscreen (the app's and the player's).
 */
final class WindowDecorations {
  private WindowDecorations() {}

  /** The GNU/Linux / BSD / Hurd setting: "true" = CosmiStream's title bar. */
  static final String PREF = "ui.appTitleBar";

  /** True where the choice is the user's (GNU/Linux, BSD, Hurd). */
  static boolean optional() {
    return Platform.isUnixDesktop();
  }

  static boolean enabled(Properties prefs) {
    if (Platform.isWindows() || Platform.isMac()) return true;
    return optional() && Boolean.parseBoolean(prefs.getProperty(PREF, "false"));
  }

  /** Call before the frame is first shown (an undecorated frame can't be switched once displayable). */
  static void install(JFrame frame) {
    if (frame.isDisplayable()) return;
    boolean mac = Platform.isMac();
    JRootPane root = frame.getRootPane();
    if (mac) {
      root.putClientProperty("apple.awt.fullWindowContent", true);
      root.putClientProperty("apple.awt.transparentTitleBar", true);
      root.putClientProperty("apple.awt.windowTitleVisible", false);
    } else {
      frame.setUndecorated(true);
    }
    Controller c = new Controller(frame, !mac);
    TitleBar bar = new TitleBar(c, !mac);
    c.bar = bar;
    root.getLayeredPane().add(bar, JLayeredPane.FRAME_CONTENT_LAYER);
    root.setLayout(new RootLayout(bar));
    if (!mac) {
      Resizer r = new Resizer(c);
      root.addMouseListener(r);
      root.addMouseMotionListener(r);
    }
    frame.addWindowStateListener(e -> c.update());
    frame.addComponentListener(new ComponentAdapter() {
      @Override public void componentResized(ComponentEvent e) { c.update(); }
      @Override public void componentMoved(ComponentEvent e) { c.update(); }
    });
    frame.addWindowListener(new WindowAdapter() {
      @Override public void windowOpened(WindowEvent e) {
        if (Platform.isWindows()) WindowsTitleBar.allowTaskbarMinimize(frame);
        c.update();
      }
    });
    frame.addWindowFocusListener(new WindowAdapter() {
      @Override public void windowGainedFocus(WindowEvent e) { bar.repaint(); }
      @Override public void windowLostFocus(WindowEvent e) { bar.repaint(); }
    });
    frame.addPropertyChangeListener("title", e -> bar.repaint());
    frame.addPropertyChangeListener("iconImage", e -> bar.repaint());
    c.update();
  }

  /** After a theme change: the bars (painted from {@link Theme}'s colours) to the new theme. */
  static void repaintAll() {
    for (Window w : Window.getWindows()) {
      if (w instanceof JFrame f && f.getRootPane().getLayout() instanceof RootLayout) f.getRootPane().repaint();
    }
  }

  // ---------------------------------------------------------------------------------------------------------------

  /** Window state: maximize / restore, fullscreen detection, the resize edge. */
  private static final class Controller {
    final JFrame frame;
    final boolean custom; // false on macOS (native buttons and resizing)
    TitleBar bar;
    private boolean manualMax; // window managers that won't maximize an undecorated frame
    private Rectangle restoreBounds;

    Controller(JFrame frame, boolean custom) {
      this.frame = frame;
      this.custom = custom;
    }

    boolean fullscreen() {
      GraphicsConfiguration gc = frame.getGraphicsConfiguration();
      GraphicsDevice gd = gc != null ? gc.getDevice() : null;
      return gd != null && gd.getFullScreenWindow() == frame;
    }

    boolean maximized() {
      return manualMax || (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
    }

    void toggleMaximize() {
      if (maximized()) restore(); else maximize();
    }

    void maximize() {
      if (Platform.isWindows()) frame.setMaximizedBounds(usableBounds()); // not over the taskbar
      if (Toolkit.getDefaultToolkit().isFrameStateSupported(Frame.MAXIMIZED_BOTH)) {
        frame.setExtendedState(frame.getExtendedState() | Frame.MAXIMIZED_BOTH);
        if (maximized()) return;
      }
      restoreBounds = frame.getBounds();
      manualMax = true;
      frame.setBounds(usableBounds());
      update();
    }

    void restore() {
      if (manualMax) {
        manualMax = false;
        if (restoreBounds != null) frame.setBounds(restoreBounds);
      } else {
        frame.setExtendedState(frame.getExtendedState() & ~Frame.MAXIMIZED_BOTH);
      }
      update();
    }

    void minimize() {
      frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED);
    }

    void close() {
      frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
    }

    /** The bounds before maximizing, for a drag that pulls a maximized window off the top. */
    Rectangle normalBounds() {
      if (manualMax && restoreBounds != null) return restoreBounds;
      Rectangle r = frame.getBounds();
      Dimension min = frame.getMinimumSize();
      return new Rectangle(r.x, r.y, Math.max(min.width, r.width * 2 / 3), Math.max(min.height, r.height * 2 / 3));
    }

    Rectangle usableBounds() {
      GraphicsConfiguration gc = frame.getGraphicsConfiguration();
      if (gc == null) return frame.getBounds();
      Rectangle b = gc.getBounds();
      Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
      return new Rectangle(b.x + in.left, b.y + in.top, b.width - in.left - in.right, b.height - in.top - in.bottom);
    }

    /** Edge width for resizing (0 when maximized or fullscreen, where nothing is resizable). */
    int edge() {
      return custom && !fullscreen() && !maximized() && frame.isResizable() ? Theme.s(5) : 0;
    }

    void update() {
      if (bar == null) return;
      boolean show = !fullscreen();
      JRootPane root = frame.getRootPane();
      if (bar.isVisible() != show) bar.setVisible(show);
      if (custom) {
        int e = edge();
        Border want = e > 0 ? new EdgeBorder(e) : null;
        Border have = root.getBorder();
        if (!(want == null ? have == null : have instanceof EdgeBorder eb && eb.size == e)) root.setBorder(want);
        if (Platform.isWindows() && !maximized()) frame.setMaximizedBounds(usableBounds()); // also for Win+↑
      }
      root.revalidate();
      bar.repaint();
    }
  }

  // ---------------------------------------------------------------------------------------------------------------

  /** Lays out the title bar above the menu bar and content pane, inside the root pane's (resize-edge) insets. */
  private static final class RootLayout implements LayoutManager2 {
    private final TitleBar bar;

    RootLayout(TitleBar bar) { this.bar = bar; }

    private int barHeight() { return bar.isVisible() ? bar.getPreferredSize().height : 0; }

    private Dimension size(Container parent, boolean preferred) {
      JRootPane root = (JRootPane) parent;
      Insets i = root.getInsets();
      Container cp = root.getContentPane();
      Dimension c = cp == null ? new Dimension() : preferred ? cp.getPreferredSize() : cp.getMinimumSize();
      JMenuBar mb = root.getJMenuBar();
      Dimension m = mb == null || !mb.isVisible() ? new Dimension()
          : preferred ? mb.getPreferredSize() : mb.getMinimumSize();
      return new Dimension(Math.max(c.width, m.width) + i.left + i.right,
          c.height + m.height + barHeight() + i.top + i.bottom);
    }

    @Override public Dimension preferredLayoutSize(Container parent) { return size(parent, true); }
    @Override public Dimension minimumLayoutSize(Container parent) { return size(parent, false); }
    @Override public Dimension maximumLayoutSize(Container target) { return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE); }

    @Override public void layoutContainer(Container parent) {
      JRootPane root = (JRootPane) parent;
      Insets i = root.getInsets();
      int w = Math.max(0, root.getWidth() - i.left - i.right);
      int h = Math.max(0, root.getHeight() - i.top - i.bottom);
      if (root.getLayeredPane() != null) root.getLayeredPane().setBounds(i.left, i.top, w, h);
      if (root.getGlassPane() != null) root.getGlassPane().setBounds(i.left, i.top, w, h);
      int y = 0;
      int t = barHeight();
      bar.setBounds(0, 0, w, t);
      y += t;
      JMenuBar mb = root.getJMenuBar();
      if (mb != null && mb.isVisible()) {
        int mh = mb.getPreferredSize().height;
        mb.setBounds(0, y, w, mh);
        y += mh;
      }
      Container cp = root.getContentPane();
      if (cp != null) cp.setBounds(0, y, w, Math.max(0, h - y));
    }

    @Override public void addLayoutComponent(String name, Component comp) {}
    @Override public void addLayoutComponent(Component comp, Object constraints) {}
    @Override public void removeLayoutComponent(Component comp) {}
    @Override public float getLayoutAlignmentX(Container target) { return 0f; }
    @Override public float getLayoutAlignmentY(Container target) { return 0f; }
    @Override public void invalidateLayout(Container target) {}
  }

  /** The resize edge: the window background with a 1 px outline, so the window has a visible border. */
  private static final class EdgeBorder implements Border {
    final int size;

    EdgeBorder(int size) { this.size = size; }

    @Override public Insets getBorderInsets(Component c) { return new Insets(size, size, size, size); }
    @Override public boolean isBorderOpaque() { return true; }

    @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
      g.setColor(barBackground());
      g.fillRect(x, y, w, size);
      g.fillRect(x, y + h - size, w, size);
      g.fillRect(x, y, size, h);
      g.fillRect(x + w - size, y, size, h);
      g.setColor(Theme.BORDER_STRONG != null ? Theme.BORDER_STRONG : Color.GRAY);
      g.drawRect(x, y, w - 1, h - 1);
    }
  }

  /** Resizes the window from the root pane's edge (the only part of the root pane not covered by its children). */
  private static final class Resizer extends MouseAdapter {
    private static final int N = 1, S = 2, W = 4, E = 8;
    private final Controller c;
    private int dragEdge;
    private Point start;
    private Rectangle startBounds;

    Resizer(Controller c) { this.c = c; }

    private int edgeAt(Point p) {
      int e = c.edge();
      if (e == 0) return 0;
      JRootPane root = c.frame.getRootPane();
      int corner = Theme.s(14);
      int w = root.getWidth(), h = root.getHeight();
      int r = 0;
      if (p.y < e) r |= N; else if (p.y >= h - e) r |= S;
      if (p.x < e) r |= W; else if (p.x >= w - e) r |= E;
      // generous corners: near a corner along an edge counts as the corner
      if ((r & (N | S)) != 0 && p.x < corner) r |= W;
      if ((r & (N | S)) != 0 && p.x >= w - corner) r |= E;
      if ((r & (W | E)) != 0 && p.y < corner) r |= N;
      if ((r & (W | E)) != 0 && p.y >= h - corner) r |= S;
      return r;
    }

    private static Cursor cursorFor(int edge) {
      int type = switch (edge) {
        case N -> Cursor.N_RESIZE_CURSOR;
        case S -> Cursor.S_RESIZE_CURSOR;
        case W -> Cursor.W_RESIZE_CURSOR;
        case E -> Cursor.E_RESIZE_CURSOR;
        case N | W -> Cursor.NW_RESIZE_CURSOR;
        case N | E -> Cursor.NE_RESIZE_CURSOR;
        case S | W -> Cursor.SW_RESIZE_CURSOR;
        case S | E -> Cursor.SE_RESIZE_CURSOR;
        default -> Cursor.DEFAULT_CURSOR;
      };
      return Cursor.getPredefinedCursor(type);
    }

    @Override public void mouseMoved(MouseEvent e) {
      if (dragEdge == 0) c.frame.getRootPane().setCursor(cursorFor(edgeAt(e.getPoint())));
    }

    @Override public void mouseExited(MouseEvent e) {
      if (dragEdge == 0) c.frame.getRootPane().setCursor(Cursor.getDefaultCursor());
    }

    @Override public void mousePressed(MouseEvent e) {
      if (e.getButton() != MouseEvent.BUTTON1) return;
      dragEdge = edgeAt(e.getPoint());
      start = e.getLocationOnScreen();
      startBounds = c.frame.getBounds();
    }

    @Override public void mouseReleased(MouseEvent e) {
      dragEdge = 0;
      c.frame.getRootPane().setCursor(cursorFor(edgeAt(e.getPoint())));
    }

    @Override public void mouseDragged(MouseEvent e) {
      if (dragEdge == 0 || start == null) return;
      Point p = e.getLocationOnScreen();
      int dx = p.x - start.x, dy = p.y - start.y;
      Dimension min = c.frame.getMinimumSize();
      Rectangle b = new Rectangle(startBounds);
      if ((dragEdge & E) != 0) b.width = Math.max(min.width, startBounds.width + dx);
      if ((dragEdge & S) != 0) b.height = Math.max(min.height, startBounds.height + dy);
      if ((dragEdge & W) != 0) {
        b.width = Math.max(min.width, startBounds.width - dx);
        b.x = startBounds.x + startBounds.width - b.width;
      }
      if ((dragEdge & N) != 0) {
        b.height = Math.max(min.height, startBounds.height - dy);
        b.y = startBounds.y + startBounds.height - b.height;
      }
      c.frame.setBounds(b);
      c.frame.validate();
    }
  }

  static Color barBackground() {
    return Theme.SIDEBAR != null ? Theme.SIDEBAR : Theme.BG != null ? Theme.BG : Color.DARK_GRAY;
  }

  // ---------------------------------------------------------------------------------------------------------------

  /** The bar: icon + title (+ minimize / maximize / close where the app draws them). */
  private static final class TitleBar extends JComponent {
    private static final int MIN = 0, MAX = 1, CLOSE = 2;
    private final Controller c;
    private final boolean buttons;
    private int hover = -1, pressed = -1;
    private Point dragStart; // screen point and the frame's location when a drag began
    private Point frameStart;

    TitleBar(Controller c, boolean buttons) {
      this.c = c;
      this.buttons = buttons;
      setFocusable(false);
      setOpaque(true);
      MouseAdapter m = new MouseAdapter() {
        @Override public void mouseMoved(MouseEvent e) { setHover(buttonAt(e.getPoint())); }
        @Override public void mouseExited(MouseEvent e) { if (pressed < 0) setHover(-1); }

        @Override public void mousePressed(MouseEvent e) {
          if (e.getButton() != MouseEvent.BUTTON1) return;
          pressed = buttonAt(e.getPoint());
          if (pressed < 0) {
            dragStart = e.getLocationOnScreen();
            frameStart = c.frame.getLocation();
          }
          repaint();
        }

        @Override public void mouseReleased(MouseEvent e) {
          int b = pressed;
          pressed = -1;
          dragStart = null;
          repaint();
          if (b >= 0 && b == buttonAt(e.getPoint())) {
            switch (b) {
              case MIN -> c.minimize();
              case MAX -> c.toggleMaximize();
              case CLOSE -> c.close();
              default -> { }
            }
          }
        }

        @Override public void mouseClicked(MouseEvent e) {
          if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() == 2 && buttonAt(e.getPoint()) < 0) {
            c.toggleMaximize();
          }
        }

        @Override public void mouseDragged(MouseEvent e) {
          if (dragStart == null) return;
          Point p = e.getLocationOnScreen();
          if (c.maximized()) {
            if (p.distance(dragStart) < Theme.s(6)) return;
            // Pull a maximized window off the top: restore it under the pointer at the same relative spot.
            double ratio = getWidth() > 0 ? e.getX() / (double) getWidth() : 0.5;
            Rectangle nb = c.normalBounds();
            c.restore();
            int x = p.x - (int) Math.round(nb.width * ratio);
            int y = p.y - e.getY();
            c.frame.setBounds(x, y, nb.width, nb.height);
            dragStart = p;
            frameStart = new Point(x, y);
            return;
          }
          c.frame.setLocation(frameStart.x + p.x - dragStart.x, frameStart.y + p.y - dragStart.y);
        }
      };
      addMouseListener(m);
      addMouseMotionListener(m);
    }

    private void setHover(int h) {
      if (h != hover) {
        hover = h;
        setToolTipText(switch (h) {
          case MIN -> "Minimize";
          case MAX -> c.maximized() ? "Restore" : "Maximize";
          case CLOSE -> "Close";
          default -> null;
        });
        repaint();
      }
    }

    private int buttonWidth() { return Theme.s(46); }

    private int buttonAt(Point p) {
      if (!buttons) return -1;
      int x0 = getWidth() - 3 * buttonWidth();
      if (p.x < x0 || p.y < 0 || p.y >= getHeight()) return -1;
      return Math.min(CLOSE, (p.x - x0) / buttonWidth());
    }

    @Override public Dimension getPreferredSize() {
      // macOS: at least the native title bar's height, so the traffic lights sit inside the bar.
      int h = Platform.isMac() ? Math.max(28, Theme.s(30)) : Theme.s(34);
      return new Dimension(Theme.s(200), h);
    }

    @Override protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int w = getWidth(), h = getHeight();
        g.setColor(barBackground());
        g.fillRect(0, 0, w, h);
        g.setColor(Theme.BORDER != null ? Theme.BORDER : Color.GRAY);
        g.fillRect(0, h - 1, w, 1);

        boolean active = c.frame.isActive();
        Color text = active ? Theme.TEXT : Theme.TEXT_MUTED;
        if (text == null) text = Color.LIGHT_GRAY;
        int right = buttons ? w - 3 * buttonWidth() : w;
        Font font = Theme.font(Font.PLAIN, 13f);
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        String title = c.frame.getTitle() == null ? "" : c.frame.getTitle();

        if (Platform.isMac()) {
          // Centred like a native title, clear of the traffic lights on the left.
          int tw = fm.stringWidth(title);
          int x = Math.max(Theme.s(80), (w - tw) / 2);
          g.setColor(text);
          g.drawString(title, x, (h - fm.getHeight()) / 2 + fm.getAscent());
        } else {
          int x = Theme.s(12);
          int icon = Theme.s(16);
          Image img = pickIcon(c.frame.getIconImages(), icon);
          if (img != null) {
            g.drawImage(img, x, (h - icon) / 2, icon, icon, null);
            x += icon + Theme.s(8);
          }
          g.setColor(text);
          g.clipRect(0, 0, Math.max(0, right - Theme.s(8)), h);
          g.drawString(title, x, (h - fm.getHeight()) / 2 + fm.getAscent());
          g.setClip(null);
        }

        if (buttons) paintButtons(g, right, h, text);
      } finally {
        g.dispose();
      }
    }

    private void paintButtons(Graphics2D g, int x0, int h, Color text) {
      int bw = buttonWidth();
      int glyph = Theme.s(10);
      g.setStroke(new BasicStroke(Math.max(1f, Theme.s(1f)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      for (int i = MIN; i <= CLOSE; i++) {
        int x = x0 + i * bw;
        boolean hot = hover == i || pressed == i;
        Color fg = text;
        if (hot) {
          if (i == CLOSE) {
            g.setColor(Theme.DANGER);
            fg = Color.WHITE;
          } else {
            Color t = Theme.TEXT != null ? Theme.TEXT : Color.WHITE;
            g.setColor(new Color(t.getRed(), t.getGreen(), t.getBlue(), pressed == i ? 56 : 32));
          }
          g.fillRect(x, 0, bw, h - 1);
        }
        g.setColor(fg);
        int cx = x + bw / 2, cy = h / 2;
        int a = glyph / 2;
        switch (i) {
          case MIN -> g.drawLine(cx - a, cy, cx + a, cy);
          case MAX -> {
            if (c.maximized()) { // restore: two overlapping squares
              int o = Math.max(2, glyph / 5);
              g.drawRect(cx - a, cy - a + o, glyph - o, glyph - o);
              Path2D back = new Path2D.Float();
              back.moveTo(cx - a + o, cy - a + o);
              back.lineTo(cx - a + o, cy - a);
              back.lineTo(cx + a, cy - a);
              back.lineTo(cx + a, cy + a - o);
              back.lineTo(cx + a - o, cy + a - o);
              g.draw(back);
            } else {
              g.drawRect(cx - a, cy - a, glyph, glyph);
            }
          }
          case CLOSE -> {
            g.drawLine(cx - a, cy - a, cx + a, cy + a);
            g.drawLine(cx - a, cy + a, cx + a, cy - a);
          }
          default -> { }
        }
      }
    }

    private static Image pickIcon(List<Image> icons, int size) {
      Image best = null;
      int bestW = 0;
      for (Image i : icons) {
        int iw = i.getWidth(null);
        if (iw <= 0) continue;
        // the smallest icon at least as large as needed, else the largest
        if (best == null || (iw >= size && (bestW < size || iw < bestW)) || (bestW < size && iw > bestW)) {
          best = i;
          bestW = iw;
        }
      }
      return best;
    }
  }
}
