package app.cosmistream;

import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;

/**
 * CosmiStream's menus (File, Go, View, Help) in the desktop's global menu:
 *
 * <ul>
 *   <li>GNU/Linux, BSD, Hurd (X11 and Wayland, where Java runs through XWayland): the menu is served over D-Bus as a
 *       {@code com.canonical.dbusmenu} object, and the window is pointed at it twice: registered with
 *       {@code com.canonical.AppMenu.Registrar} (Plasma's kded, Unity-style panels on X11) and through the
 *       {@code _KDE_NET_WM_APPMENU_SERVICE_NAME} / {@code _KDE_NET_WM_APPMENU_OBJECT_PATH} window properties, which
 *       KWin reads for X11 windows on X11 and Wayland alike (set with {@code xprop}, as Java can't set X properties).
 *       Without a global-menu applet nothing shows and nothing changes.</li>
 *   <li>macOS: the same menus as a Swing menu bar in the screen menu bar ({@code apple.laf.useScreenMenuBar}).</li>
 * </ul>
 *
 * <p>The menus come from a supplier (built on the EDT) and are rebuilt by {@link #refresh()} when the app's state
 * changes (page, fullscreen, TV mode, profile), so check marks follow it.
 */
final class GlobalMenu {
  /** One menu entry: a submenu (children), an action (optionally checkable), or a separator. */
  static final class Item {
    final String label;
    final Runnable action;
    final Boolean checked; // null: not checkable
    final boolean radio;
    final boolean enabled;
    final List<Item> children;
    int id;

    private Item(String label, Runnable action, Boolean checked, boolean radio, boolean enabled, List<Item> children) {
      this.label = label;
      this.action = action;
      this.checked = checked;
      this.radio = radio;
      this.enabled = enabled;
      this.children = children;
    }

    static Item menu(String label, Item... children) { return new Item(label, null, null, false, true, List.of(children)); }
    static Item menu(String label, List<Item> children) { return new Item(label, null, null, false, true, children); }
    static Item action(String label, boolean enabled, Runnable r) { return new Item(label, r, null, false, enabled, null); }
    static Item check(String label, boolean on, boolean enabled, Runnable r) { return new Item(label, r, on, false, enabled, null); }
    static Item radio(String label, boolean on, boolean enabled, Runnable r) { return new Item(label, r, on, true, enabled, null); }
    static Item separator() { return new Item(null, null, null, false, true, null); }

    boolean isSeparator() { return label == null && children == null; }
  }

  private static final String MENU_PATH = "/MenuBar";
  private static final String IFACE = "com.canonical.dbusmenu";
  private static final String REGISTRAR = "com.canonical.AppMenu.Registrar";

  private final JFrame frame;
  private final Supplier<List<Item>> menus;
  private DBus bus;
  private volatile Item root = Item.menu("", List.of());
  private volatile Map<Integer, Item> byId = Map.of();
  private volatile int revision;
  private Long windowId;

  private GlobalMenu(JFrame frame, Supplier<List<Item>> menus) {
    this.frame = frame;
    this.menus = menus;
  }

  /** macOS: put the menus in the screen menu bar. Call from main, before any AWT/Swing class is touched. */
  static void prepareMac() {
    if (Platform.isMac()) System.setProperty("apple.laf.useScreenMenuBar", "true");
  }

  /** Installs the global menu for {@code frame} where the platform has one; returns null elsewhere. */
  static GlobalMenu install(JFrame frame, Supplier<List<Item>> menus) {
    if (Platform.isWindows() || "false".equals(System.getProperty("cosmistream.globalMenu"))) return null;
    GlobalMenu g = new GlobalMenu(frame, menus);
    if (Platform.isMac()) {
      g.rebuild();
      return g;
    }
    if (!Platform.isUnixDesktop()) return null;
    g.rebuild();
    Thread t = new Thread(g::connect, "global-menu");
    t.setDaemon(true);
    t.start();
    return g;
  }

  /** Rebuilds the menus from the app's current state (call on the EDT after a change that affects them). */
  void refresh() {
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(this::refresh);
      return;
    }
    rebuild();
  }

  private void rebuild() {
    List<Item> top;
    try {
      top = menus.get();
    } catch (RuntimeException e) {
      System.err.println("Global menu: " + e);
      return;
    }
    if (Platform.isMac()) {
      frame.setJMenuBar(swingMenuBar(top));
      frame.getRootPane().revalidate();
      return;
    }
    Item r = Item.menu("", top);
    Map<Integer, Item> ids = new HashMap<>();
    int[] next = {0};
    assignIds(r, ids, next);
    root = r;
    byId = ids;
    int rev = ++revision;
    DBus b = bus;
    if (b != null && b.isOpen()) {
      try {
        b.signal(MENU_PATH, IFACE, "LayoutUpdated", "ui", (long) rev, 0);
      } catch (IOException ignored) {}
    }
  }

  private static void assignIds(Item it, Map<Integer, Item> ids, int[] next) {
    it.id = next[0]++;
    ids.put(it.id, it);
    if (it.children != null) for (Item c : it.children) assignIds(c, ids, next);
  }

  // ---- macOS -----------------------------------------------------------------------------------------------------

  private static JMenuBar swingMenuBar(List<Item> top) {
    JMenuBar mb = new JMenuBar();
    for (Item m : top) mb.add((JMenu) swingItem(m, null));
    return mb;
  }

  private static JMenuItem swingItem(Item it, ButtonGroup group) {
    if (it.children != null) {
      JMenu m = new JMenu(it.label);
      ButtonGroup g = new ButtonGroup();
      for (Item c : it.children) {
        if (c.isSeparator()) m.addSeparator(); else m.add(swingItem(c, g));
      }
      return m;
    }
    JMenuItem mi;
    if (it.checked != null && it.radio) {
      mi = new JRadioButtonMenuItem(it.label, it.checked);
      if (group != null) group.add(mi);
    } else if (it.checked != null) {
      mi = new JCheckBoxMenuItem(it.label, it.checked);
    } else {
      mi = new JMenuItem(it.label);
    }
    mi.setEnabled(it.enabled);
    if (it.action != null) mi.addActionListener(e -> it.action.run());
    return mi;
  }

  // ---- D-Bus (GNU/Linux, BSD, Hurd) --------------------------------------------------------------------------------

  private void connect() {
    try {
      bus = DBus.session();
    } catch (IOException e) {
      return; // no session bus: no global menu
    }
    bus.export(MENU_PATH, this::handle);
    // Re-register when a registrar (re)appears, e.g. after Plasma restarts or the applet is added.
    bus.call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "AddMatch", "s",
        "type='signal',interface='org.freedesktop.DBus',member='NameOwnerChanged',arg0='" + REGISTRAR + "'");
    bus.onSignal(m -> {
      if ("NameOwnerChanged".equals(m.member()) && REGISTRAR.equals(m.arg(0)) && !"".equals(m.arg(2))) register();
    });
    SwingUtilities.invokeLater(() -> {
      if (frame.isDisplayable()) {
        new Thread(this::register, "global-menu-register").start();
      } else {
        frame.addWindowListener(new WindowAdapter() {
          @Override public void windowOpened(WindowEvent e) {
            new Thread(GlobalMenu.this::register, "global-menu-register").start();
          }
        });
      }
    });
  }

  private synchronized void register() {
    DBus b = bus;
    if (b == null || !b.isOpen()) return;
    if (windowId == null) {
      Long id = EmbeddedMpv.x11TopLevelWindowId(frame); // the WM-managed window, not the content child
      if (id == null) return; // not an X11 window
      windowId = id;
    }
    try {
      b.call(REGISTRAR, "/com/canonical/AppMenu/Registrar", REGISTRAR, "RegisterWindow", "uo", windowId, MENU_PATH)
          .get(3, TimeUnit.SECONDS);
    } catch (Exception ignored) {
      // no registrar (no global menu applet, or not Plasma / Unity): the window properties below still apply
    }
    setWindowProperty("_KDE_NET_WM_APPMENU_SERVICE_NAME", b.uniqueName);
    setWindowProperty("_KDE_NET_WM_APPMENU_OBJECT_PATH", MENU_PATH);
  }

  private void setWindowProperty(String name, String value) {
    try {
      Process p = new ProcessBuilder("xprop", "-id", "0x" + Long.toHexString(windowId), "-f", name, "8s",
          "-set", name, value).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
      p.waitFor(3, TimeUnit.SECONDS);
    } catch (IOException e) {
      // no xprop: Plasma on X11 still finds the menu through the registrar
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** com.canonical.dbusmenu (version 3), org.freedesktop.DBus.Properties and Introspectable on {@link #MENU_PATH}. */
  private DBus.Reply handle(DBus.Message m) throws DBus.Failure {
    String member = m.member() == null ? "" : m.member();
    if ("org.freedesktop.DBus.Introspectable".equals(m.iface()) || "Introspect".equals(member) && m.iface() == null) {
      return new DBus.Reply("s", INTROSPECTION);
    }
    if ("org.freedesktop.DBus.Properties".equals(m.iface())) {
      Map<String, DBus.Variant> props = menuProperties();
      if ("GetAll".equals(member)) return new DBus.Reply("a{sv}", props);
      if ("Get".equals(member)) {
        DBus.Variant v = props.get(String.valueOf(m.arg(1)));
        if (v == null) throw new DBus.Failure("org.freedesktop.DBus.Error.UnknownProperty", String.valueOf(m.arg(1)));
        return new DBus.Reply("v", v);
      }
      if ("Set".equals(member)) throw new DBus.Failure("org.freedesktop.DBus.Error.PropertyReadOnly", "read-only");
    }
    switch (member) {
      case "GetLayout" -> {
        int parent = (Integer) m.arg(0);
        int depth = (Integer) m.arg(1);
        Item it = byId.get(parent);
        if (it == null) throw new DBus.Failure("org.freedesktop.DBus.Error.InvalidArgs", "no item " + parent);
        return new DBus.Reply("u(ia{sv}av)", (long) revision, layout(it, depth));
      }
      case "GetGroupProperties" -> {
        List<Object> out = new ArrayList<>();
        @SuppressWarnings("unchecked") List<Object> ids = (List<Object>) m.arg(0);
        Map<Integer, Item> map = byId;
        if (ids.isEmpty()) ids = new ArrayList<>(map.keySet());
        for (Object o : ids) {
          Item it = map.get((Integer) o);
          if (it != null) out.add(new Object[]{it.id, properties(it)});
        }
        return new DBus.Reply("a(ia{sv})", out);
      }
      case "GetProperty" -> {
        Item it = byId.get((Integer) m.arg(0));
        DBus.Variant v = it == null ? null : properties(it).get(String.valueOf(m.arg(1)));
        if (v == null) throw new DBus.Failure("org.freedesktop.DBus.Error.InvalidArgs", "no such property");
        return new DBus.Reply("v", v);
      }
      case "Event" -> {
        event((Integer) m.arg(0), String.valueOf(m.arg(1)));
        return null;
      }
      case "EventGroup" -> {
        @SuppressWarnings("unchecked") List<Object> events = (List<Object>) m.arg(0);
        for (Object o : events) {
          Object[] e = (Object[]) o;
          event((Integer) e[0], String.valueOf(e[1]));
        }
        return new DBus.Reply("ai", List.of());
      }
      case "AboutToShow" -> {
        return new DBus.Reply("b", false);
      }
      case "AboutToShowGroup" -> {
        return new DBus.Reply("aiai", List.of(), List.of());
      }
      default -> throw new DBus.Failure("org.freedesktop.DBus.Error.UnknownMethod", member);
    }
  }

  private static Map<String, DBus.Variant> menuProperties() {
    Map<String, DBus.Variant> p = new LinkedHashMap<>();
    p.put("Version", new DBus.Variant("u", 3L));
    p.put("TextDirection", new DBus.Variant("s", "ltr"));
    p.put("Status", new DBus.Variant("s", "normal"));
    p.put("IconThemePath", new DBus.Variant("as", List.of()));
    return p;
  }

  private void event(int id, String type) {
    if (!"clicked".equals(type)) return;
    Item it = byId.get(id);
    System.err.println("[global-menu] clicked " + id + " (revision " + revision + "): "
        + (it == null ? "no such item" : it.label + (it.enabled ? "" : ", disabled") + (it.action == null ? ", no action" : "")));
    if (it == null || it.action == null || !it.enabled) return;
    SwingUtilities.invokeLater(() -> {
      it.action.run();
      refresh(); // check marks follow the new state
    });
  }

  private static Object[] layout(Item it, int depth) {
    List<Object> kids = new ArrayList<>();
    if (it.children != null && depth != 0) {
      for (Item c : it.children) kids.add(new DBus.Variant("(ia{sv}av)", layout(c, depth < 0 ? -1 : depth - 1)));
    }
    return new Object[]{it.id, properties(it), kids};
  }

  private static Map<String, DBus.Variant> properties(Item it) {
    Map<String, DBus.Variant> p = new LinkedHashMap<>();
    if (it.isSeparator()) {
      p.put("type", new DBus.Variant("s", "separator"));
      return p;
    }
    if (it.label != null && !it.label.isEmpty()) p.put("label", new DBus.Variant("s", it.label.replace("_", "__")));
    if (!it.enabled) p.put("enabled", new DBus.Variant("b", false));
    if (it.children != null) p.put("children-display", new DBus.Variant("s", "submenu"));
    if (it.checked != null) {
      p.put("toggle-type", new DBus.Variant("s", it.radio ? "radio" : "checkmark"));
      p.put("toggle-state", new DBus.Variant("i", it.checked ? 1 : 0));
    }
    return p;
  }

  private static final String INTROSPECTION = """
      <!DOCTYPE node PUBLIC "-//freedesktop//DTD D-BUS Object Introspection 1.0//EN"
       "http://www.freedesktop.org/standards/dbus/1.0/introspect.dtd">
      <node>
        <interface name="com.canonical.dbusmenu">
          <property name="Version" type="u" access="read"/>
          <property name="TextDirection" type="s" access="read"/>
          <property name="Status" type="s" access="read"/>
          <property name="IconThemePath" type="as" access="read"/>
          <method name="GetLayout"><arg type="i" direction="in"/><arg type="i" direction="in"/><arg type="as" direction="in"/><arg type="u" direction="out"/><arg type="(ia{sv}av)" direction="out"/></method>
          <method name="GetGroupProperties"><arg type="ai" direction="in"/><arg type="as" direction="in"/><arg type="a(ia{sv})" direction="out"/></method>
          <method name="GetProperty"><arg type="i" direction="in"/><arg type="s" direction="in"/><arg type="v" direction="out"/></method>
          <method name="Event"><arg type="i" direction="in"/><arg type="s" direction="in"/><arg type="v" direction="in"/><arg type="u" direction="in"/></method>
          <method name="EventGroup"><arg type="a(isvu)" direction="in"/><arg type="ai" direction="out"/></method>
          <method name="AboutToShow"><arg type="i" direction="in"/><arg type="b" direction="out"/></method>
          <method name="AboutToShowGroup"><arg type="ai" direction="in"/><arg type="ai" direction="out"/><arg type="ai" direction="out"/></method>
          <signal name="ItemsPropertiesUpdated"><arg type="a(ia{sv})"/><arg type="a(ias)"/></signal>
          <signal name="LayoutUpdated"><arg type="u"/><arg type="i"/></signal>
          <signal name="ItemActivationRequested"><arg type="i"/><arg type="u"/></signal>
        </interface>
        <interface name="org.freedesktop.DBus.Properties">
          <method name="Get"><arg type="s" direction="in"/><arg type="s" direction="in"/><arg type="v" direction="out"/></method>
          <method name="GetAll"><arg type="s" direction="in"/><arg type="a{sv}" direction="out"/></method>
        </interface>
        <interface name="org.freedesktop.DBus.Introspectable">
          <method name="Introspect"><arg type="s" direction="out"/></method>
        </interface>
      </node>
      """;
}
