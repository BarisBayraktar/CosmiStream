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
    root.putClientProperty(Controller.class, c);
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

  /** Maximized, by the window manager or (where that refuses undecorated windows) by the title bar. */
  static boolean isMaximized(JFrame frame) {
    return frame.getRootPane().getClientProperty(Controller.class) instanceof Controller c
        ? c.maximized() : (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
  }

  static void maximize(JFrame frame) {
    if (frame.getRootPane().getClientProperty(Controller.class) instanceof Controller c) c.maximize();
    else frame.setExtendedState(frame.getExtendedState() | Frame.MAXIMIZED_BOTH);
  }

  /** Hides the custom title bar while the player is in compact Picture-in-Picture mode (keeping resize edges). */
  static void setPip(JFrame frame, boolean on) {
    if (frame.getRootPane().getClientProperty(Controller.class) instanceof Controller c) c.setPip(on);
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
    private boolean pip;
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

    void setPip(boolean on) {
      if (pip == on) return;
      pip = on;
      update();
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
      return custom && !fullscreen() && !maximized() && frame.isResizable() ? Theme.s(4) : 0;
    }

    private boolean shaped;

    /**
     * Rounded corners like Breeze / COSMIC (GNU/Linux, BSD, Hurd: an X shape on the window; Windows 11 rounds the
     * window itself, see {@link WindowsTitleBar#allowTaskbarMinimize}). Square when maximized or fullscreen.
     */
    void updateShape() {
      if (Platform.isWindows()) return;
      GraphicsConfiguration gc = frame.getGraphicsConfiguration();
      boolean can = gc != null
          && gc.getDevice().isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT);
      boolean round = can && !fullscreen() && !maximized();
      if (round) {
        double r = Theme.s(10);
        frame.setShape(new java.awt.geom.RoundRectangle2D.Double(0, 0, frame.getWidth(), frame.getHeight(), r, r));
        shaped = true;
      } else if (shaped) {
        frame.setShape(null);
        shaped = false;
      }
    }

    void update() {
      if (bar == null) return;
      boolean show = !fullscreen() && !pip;
      JRootPane root = frame.getRootPane();
      if (bar.isVisible() != show) bar.setVisible(show);
      if (custom) {
        int e = edge();
        Border want = e > 0 ? new EdgeBorder(e) : null;
        Border have = root.getBorder();
        if (!(want == null ? have == null : have instanceof EdgeBorder eb && eb.size == e)) root.setBorder(want);
        if (Platform.isWindows() && !maximized()) frame.setMaximizedBounds(usableBounds()); // also for Win+↑
        updateShape();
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
      JMenuBar mb = Platform.isMac() ? null : root.getJMenuBar(); // macOS: in the screen menu bar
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
      JMenuBar mb = Platform.isMac() ? null : root.getJMenuBar(); // macOS: in the screen menu bar
      if (mb != null && mb.isVisible()) {
        int mh = mb.getPreferredSize().height;
        mb.setBounds(0, y, w, mh);
        y += mh;
      }
      Container cp = root.getContentPane();
      if (cp != null) cp.setBounds(0, y, w, Math.max(0, h - y));
      bar.repaint(); // the rail under the bar may have changed (another screen, rail expanded / collapsed)
    }

    @Override public void addLayoutComponent(String name, Component comp) {}
    @Override public void addLayoutComponent(Component comp, Object constraints) {}
    @Override public void removeLayoutComponent(Component comp) {}
    @Override public float getLayoutAlignmentX(Container target) { return 0f; }
    @Override public float getLayoutAlignmentY(Container target) { return 0f; }
    @Override public void invalidateLayout(Container target) {}
  }

  /**
   * The resize edge, in the colours of what it borders: the header colour beside the title bar, the side rail's on
   * the left and the main area's elsewhere, with a faint outline. It reads as the window's edge, not a frame.
   */
  private static final class EdgeBorder implements Border {
    final int size;

    EdgeBorder(int size) { this.size = size; }

    @Override public Insets getBorderInsets(Component c) { return new Insets(size, size, size, size); }
    @Override public boolean isBorderOpaque() { return true; }

    @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
      JRootPane root = (JRootPane) c;
      int bar = 0;
      for (Component k : root.getLayeredPane().getComponents()) {
        if (k instanceof TitleBar t && t.isVisible()) bar = t.getHeight();
      }
      boolean rail = railWidth(root) > 0;
      g.setColor(mainBackground());
      g.fillRect(x, y, w, h); // the inside is covered by the content; only the edge strip shows
      g.setColor(rail ? headerBackground() : mainBackground());
      g.fillRect(x, y, size, h);
      g.setColor(headerBackground());
      g.fillRect(x, y, w, size + bar);
      g.setColor(Theme.alpha(Theme.TEXT != null ? Theme.TEXT : Color.WHITE, 22));
      int r = Theme.s(10);
      ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.drawRoundRect(x, y, w - 1, h - 1, r, r);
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

  static Color mainBackground() {
    return Theme.BG != null ? Theme.BG : Color.DARK_GRAY;
  }

  /** The title bar's colour: the theme's header / side-rail colour, so the rail and the bar meet as one. */
  static Color headerBackground() {
    return Theme.SIDEBAR != null ? Theme.SIDEBAR : mainBackground();
  }

  /** Title and button glyphs: the theme's accent (gold in Cosmic Gold), as Breeze uses the colour scheme's. */
  static Color accent() {
    return Theme.GOLD != null ? Theme.GOLD : Theme.TEXT != null ? Theme.TEXT : Color.WHITE;
  }

  /** Width of the shell's side rail (the content pane's BorderLayout.WEST), 0 when there's none showing. */
  static int railWidth(JRootPane root) {
    Container cp = root.getContentPane();
    if (cp != null && cp.getLayout() instanceof java.awt.BorderLayout bl) {
      Component west = bl.getLayoutComponent(cp, java.awt.BorderLayout.WEST);
      if (west != null && west.isVisible()) return west.getWidth();
    }
    return 0;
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

    private int buttonWidth() { return Theme.s(30); }

    private int buttonAt(Point p) {
      if (!buttons) return -1;
      int x0 = getWidth() - buttonsWidth();
      if (p.x < x0 || p.x >= x0 + 3 * buttonWidth() || p.y < 0 || p.y >= getHeight()) return -1;
      return Math.min(CLOSE, (p.x - x0) / buttonWidth());
    }

    @Override public Dimension getPreferredSize() {
      // macOS: at least the native title bar's height, so the traffic lights sit inside the bar.
      int h = Platform.isMac() ? Math.max(28, Theme.s(30)) : Theme.s(32);
      return new Dimension(Theme.s(200), h);
    }

    @Override protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = getWidth(), h = getHeight();
        g.setColor(headerBackground());
        g.fillRect(0, 0, w, h);

        boolean active = c.frame.isActive();
        Color accent = accent();
        Color text = active ? accent : Theme.alpha(accent, 130);
        String title = c.frame.getTitle() == null ? "" : c.frame.getTitle();
        // Just the app's name (the main window, most dialogs): the bar stays clean; the taskbar still names it.
        if ("CosmiStream".equals(title.trim())) title = "";
        g.setFont(Theme.font(Font.PLAIN, 13f));
        FontMetrics fm = g.getFontMetrics();
        int baseline = (h - fm.getHeight()) / 2 + fm.getAscent();

        // Left: the app icon (Breeze's window-menu icon); on macOS the traffic lights are there instead.
        int left = Platform.isMac() ? Theme.s(80) : Theme.s(12);
        if (!Platform.isMac()) {
          int icon = Theme.s(16);
          Image img = pickIcon(c.frame.getIconImages(), icon);
          if (img != null) {
            g.drawImage(img, left, (h - icon) / 2, icon, icon, null);
            left += icon + Theme.s(10);
          }
        }
        int right = buttons ? w - buttonsWidth() : w - Theme.s(12);
        // Title centred on the window, kept clear of the icon and the buttons.
        int tw = fm.stringWidth(title);
        int tx = Math.max(left, Math.min((w - tw) / 2, right - tw));
        g.setColor(text);
        g.clipRect(left, 0, Math.max(0, right - left), h);
        g.drawString(title, tx, baseline);
        g.setClip(null);

        if (buttons) paintButtons(g, w, h, active, accent);
      } finally {
        g.dispose();
      }
    }

    private int buttonsWidth() { return 3 * buttonWidth() + Theme.s(8); }

    /**
     * Breeze-style buttons: ∨ minimize, ∧ maximize (◇ restore) and close as a filled circle with an ×, in the
     * accent colour. Hovered: a soft circle behind ∨ / ∧, a red close circle.
     */
    private void paintButtons(Graphics2D g, int w, int h, boolean active, Color accent) {
      int bw = buttonWidth();
      int x0 = w - buttonsWidth();
      int d = Theme.s(20);              // hover circle / close circle
      int a = Theme.s(4);               // half a glyph
      Color fg = active ? accent : Theme.alpha(accent, 130);
      g.setStroke(new BasicStroke(Math.max(1.5f, Theme.s(1.6f)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      for (int i = MIN; i <= CLOSE; i++) {
        int cx = x0 + i * bw + bw / 2, cy = h / 2;
        boolean hot = hover == i || pressed == i;
        Color glyph = fg;
        if (i == CLOSE) {
          g.setColor(hot ? (pressed == i ? Theme.DANGER.darker() : Theme.DANGER) : fg);
          g.fillOval(cx - d / 2, cy - d / 2, d, d);
          glyph = hot ? Color.WHITE : headerBackground();
        } else if (hot) {
          g.setColor(Theme.alpha(accent, pressed == i ? 70 : 42));
          g.fillOval(cx - d / 2, cy - d / 2, d, d);
        }
        g.setColor(glyph);
        Path2D p = new Path2D.Float();
        switch (i) {
          case MIN -> { // ∨
            p.moveTo(cx - a, cy - a / 2f);
            p.lineTo(cx, cy + a / 2f);
            p.lineTo(cx + a, cy - a / 2f);
          }
          case MAX -> {
            if (c.maximized()) { // ◇ restore
              p.moveTo(cx, cy - a);
              p.lineTo(cx + a, cy);
              p.lineTo(cx, cy + a);
              p.lineTo(cx - a, cy);
              p.closePath();
            } else { // ∧
              p.moveTo(cx - a, cy + a / 2f);
              p.lineTo(cx, cy - a / 2f);
              p.lineTo(cx + a, cy + a / 2f);
            }
          }
          case CLOSE -> { // ×
            float k = a * 0.85f;
            p.moveTo(cx - k, cy - k);
            p.lineTo(cx + k, cy + k);
            p.moveTo(cx - k, cy + k);
            p.lineTo(cx + k, cy - k);
          }
          default -> { }
        }
        g.draw(p);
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
