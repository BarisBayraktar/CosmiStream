package app.cosmistream;

import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import javax.swing.JFrame;
import javax.swing.Timer;

/**
 * The main window opens where it was left: its size, place and whether it was maximized. Fullscreen and
 * picture-in-picture are not remembered, and neither is the size of a maximized window (the size it restores to is).
 */
final class WindowMemory {
  static final String BOUNDS = "ui.window.bounds";
  static final String MAXIMIZED = "ui.window.maximized";

  private final JFrame frame;
  private final Properties prefs;
  private final BooleanSupplier passing;
  private final Runnable save;

  private WindowMemory(JFrame frame, Properties prefs, BooleanSupplier passing, Runnable save) {
    this.frame = frame;
    this.prefs = prefs;
    this.passing = passing;
    this.save = save;
  }

  /**
   * Gives {@code frame} (not shown yet) its last size, or {@code size} centred, and remembers changes from then on.
   *
   * @param passing true while the window has a size that isn't the user's choice (fullscreen, picture-in-picture)
   * @param save writes the settings to disk
   */
  static void install(JFrame frame, Properties prefs, Dimension size, BooleanSupplier passing, Runnable save) {
    Rectangle kept = fit(parse(prefs.getProperty(BOUNDS)), screens(), frame.getMinimumSize());
    if (kept == null) {
      frame.setSize(size);
      frame.setLocationRelativeTo(null);
    } else {
      frame.setBounds(kept);
    }
    if (Boolean.parseBoolean(prefs.getProperty(MAXIMIZED, "false"))) WindowDecorations.maximize(frame);

    WindowMemory memory = new WindowMemory(frame, prefs, passing, save);
    // Read once the window has settled: a drag sends hundreds of events, and leaving fullscreen passes through
    // sizes nobody chose.
    Timer settled = new Timer(600, e -> memory.remember());
    settled.setRepeats(false);
    frame.addComponentListener(new ComponentAdapter() {
      @Override public void componentResized(ComponentEvent e) { settled.restart(); }
      @Override public void componentMoved(ComponentEvent e) { settled.restart(); }
    });
    frame.addWindowStateListener(e -> settled.restart());
    frame.addWindowListener(new WindowAdapter() {
      @Override public void windowClosing(WindowEvent e) { memory.remember(); }
    });
  }

  private void remember() {
    if (!frame.isShowing() || (frame.getExtendedState() & Frame.ICONIFIED) != 0 || passing.getAsBoolean()) return;
    if (update(prefs, frame.getBounds(), WindowDecorations.isMaximized(frame))) save.run();
  }

  /** Notes the window's state in {@code prefs}; true when that changed anything. */
  static boolean update(Properties prefs, Rectangle now, boolean maximized) {
    boolean changed = !Boolean.toString(maximized).equals(prefs.getProperty(MAXIMIZED, "false"));
    if (changed) prefs.setProperty(MAXIMIZED, Boolean.toString(maximized));
    if (maximized) return changed;
    String bounds = now.x + "," + now.y + "," + now.width + "," + now.height;
    if (bounds.equals(prefs.getProperty(BOUNDS))) return changed;
    prefs.setProperty(BOUNDS, bounds);
    return true;
  }

  static Rectangle parse(String text) {
    if (text == null) return null;
    String[] p = text.split(",");
    if (p.length != 4) return null;
    try {
      Rectangle r = new Rectangle(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()),
          Integer.parseInt(p[2].trim()), Integer.parseInt(p[3].trim()));
      return r.width > 0 && r.height > 0 ? r : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /**
   * {@code kept} made to fit the screens there are now (usable areas, the main one first): on the one it overlaps
   * most, no larger than that and wholly inside it; centred on the main one when its screen is gone.
   */
  static Rectangle fit(Rectangle kept, List<Rectangle> screens, Dimension min) {
    if (kept == null || screens.isEmpty()) return null;
    Rectangle on = null;
    long most = 0;
    for (Rectangle s : screens) {
      Rectangle o = s.intersection(kept);
      long area = o.isEmpty() ? 0 : (long) o.width * o.height;
      if (area > most) {
        most = area;
        on = s;
      }
    }
    Rectangle s = on != null ? on : screens.get(0);
    int w = Math.min(Math.max(kept.width, min.width), s.width);
    int h = Math.min(Math.max(kept.height, min.height), s.height);
    int x = on != null ? Math.max(s.x, Math.min(kept.x, s.x + s.width - w)) : s.x + (s.width - w) / 2;
    int y = on != null ? Math.max(s.y, Math.min(kept.y, s.y + s.height - h)) : s.y + (s.height - h) / 2;
    return new Rectangle(x, y, w, h);
  }

  private static List<Rectangle> screens() {
    GraphicsEnvironment env = GraphicsEnvironment.getLocalGraphicsEnvironment();
    GraphicsDevice main = env.getDefaultScreenDevice();
    List<Rectangle> out = new ArrayList<>();
    for (GraphicsDevice d : env.getScreenDevices()) {
      GraphicsConfiguration gc = d.getDefaultConfiguration();
      Rectangle b = gc.getBounds();
      Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
      Rectangle r = new Rectangle(b.x + in.left, b.y + in.top, b.width - in.left - in.right, b.height - in.top - in.bottom);
      if (d.equals(main)) out.add(0, r); else out.add(r);
    }
    return out;
  }
}
