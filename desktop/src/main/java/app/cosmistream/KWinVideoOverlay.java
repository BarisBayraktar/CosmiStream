package app.cosmistream;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * The native Wayland mpv window (HDR / VRR) inside the player, on KDE Plasma. Wayland can't put one app's window
 * inside another's, and a client can't place its own windows, but KWin can: a small KWin script, loaded over D-Bus,
 * keeps mpv's borderless window exactly over the player's video area (moving, resizing, minimising and changing
 * desktops with CosmiStream's window), off the taskbar and task switcher, and stacked under CosmiStream's own
 * controls window. Clicking the video hands the focus straight back to CosmiStream, so the keyboard keeps working.
 *
 * <p>The video area is given in the window's own (XWayland) pixels together with the window's size; the script
 * scales it to KWin's logical coordinates, so fractional scaling doesn't matter. Each change of the area reloads the
 * script (rare: entering / leaving fullscreen, a resize).
 */
final class KWinVideoOverlay implements WaylandVideoPlacer {
  private static final String KWIN = "org.kde.KWin";
  /** mpv's Wayland app id inside Flatpak, where pids are namespaced and KWin can't match mpv's window by pid. */
  static final String SANDBOX_MPV_APP_ID = "app.cosmistream.CosmiStream.Video";

  private final DBus bus;
  private final long mpvPid;
  /** Plugin names are this plus a number: each load of the script gets a new one. */
  private final String plugin;
  private int loads;
  /** The plugin names this overlay has loaded into KWin (all unloaded on reload and stop). */
  private final java.util.List<String> loaded = new java.util.ArrayList<>();
  private final Path scriptFile;
  private Rectangle lastArea;
  private Dimension lastWindow;
  private boolean stopped;

  private KWinVideoOverlay(DBus bus, long mpvPid, Path dir) {
    this.bus = bus;
    this.mpvPid = mpvPid;
    // Inside Flatpak every instance's pid is the same small number: a random part keeps two instances apart.
    this.plugin = "cosmistream-player-" + ProcessHandle.current().pid() + "-"
        + Long.toHexString(java.util.concurrent.ThreadLocalRandom.current().nextLong() & 0xffffffL);
    this.scriptFile = dir.resolve("cosmistream-player.js");
  }

  /** True on a KDE Plasma Wayland session whose KWin is on the session bus. */
  static boolean available() {
    if (!Platform.isUnixDesktop() || !EmbeddedMpv.isWaylandAvailable()) return false;
    String desktop = System.getenv("XDG_CURRENT_DESKTOP");
    if (desktop == null || !desktop.toUpperCase(Locale.ROOT).contains("KDE")) return false;
    try (DBus b = DBus.session()) {
      DBus.Message r = b.call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "NameHasOwner",
          "s", KWIN).get(2, TimeUnit.SECONDS);
      return Boolean.TRUE.equals(r.arg(0));
    } catch (Exception e) {
      return false;
    }
  }

  /** Starts placing mpv's window (process {@code mpvPid}) over {@code area} of a window {@code window} big. */
  static KWinVideoOverlay start(long mpvPid, Rectangle area, Dimension window) throws IOException {
    DBus b = DBus.session();
    Path dir = Files.createTempDirectory(Platform.hostVisibleTempBase(), "cosmistream-kwin");
    dir.toFile().deleteOnExit();
    KWinVideoOverlay o = new KWinVideoOverlay(b, mpvPid, dir);
    try {
      o.load(area, window);
    } catch (IOException e) {
      o.stop();
      throw e;
    }
    return o;
  }

  /** The video area moved or changed size (window coordinates); reloads the script when it really changed. */
  @Override public synchronized void update(Rectangle area, Dimension window) {
    if (stopped || (area.equals(lastArea) && window.equals(lastWindow))) return;
    try {
      load(area, window);
    } catch (IOException e) {
      System.err.println("CosmiStream: KWin player overlay update failed: " + e.getMessage());
    }
  }

  @Override public synchronized void stop() {
    if (stopped) return;
    stopped = true;
    unloadAll();
    bus.close();
    try {
      Files.deleteIfExists(scriptFile);
      Files.deleteIfExists(scriptFile.getParent());
    } catch (IOException ignored) {}
  }

  private void load(Rectangle area, Dimension window) throws IOException {
    lastArea = new Rectangle(area);
    lastWindow = new Dimension(window);
    Files.writeString(scriptFile, script(mpvPid, ProcessHandle.current().pid(), area, window), StandardCharsets.UTF_8);
    try {
      unloadAll();
      // KWin numbers a new script by how many scripts are loaded and exports it at /Scripting/Script<number> (KWin 5:
      // /<number>). Once a script loaded before it was unloaded (another playback's, another app's), that number can
      // be one a loaded script still has: the new script then gets no D-Bus object of its own, and "run" goes to the
      // other one, so ours never runs and mpv's window is never placed. Such a copy is left loaded (it never runs)
      // and the script loaded again, one number higher, until it gets a number of its own.
      for (int attempt = 0; attempt < 16; attempt++) {
        java.util.Set<Integer> taken = scriptIds();
        String name = plugin + "-" + (++loads);
        DBus.Message r = bus.call(KWIN, "/Scripting", "org.kde.kwin.Scripting", "loadScript", "ss",
            scriptFile.toString(), name).get(3, TimeUnit.SECONDS);
        Object id = r.arg(0);
        if (!(id instanceof Number n) || n.intValue() < 0) throw new IOException("KWin refused the script (" + id + ")");
        loaded.add(name);
        if (taken.contains(n.intValue())) continue;
        try {
          bus.call(KWIN, "/Scripting/Script" + n.intValue(), "org.kde.kwin.Script", "run", "").get(3, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException kwin6) {
          bus.call(KWIN, "/" + n.intValue(), "org.kde.kwin.Script", "run", "").get(3, TimeUnit.SECONDS);
        }
        return;
      }
      throw new IOException("KWin gave the script no number of its own");
    } catch (IOException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException("KWin scripting: " + e, e);
    }
  }

  /** Unloads every copy of the script this overlay loaded. */
  private void unloadAll() {
    for (String name : loaded) {
      try {
        bus.call(KWIN, "/Scripting", "org.kde.kwin.Scripting", "unloadScript", "s", name).get(2, TimeUnit.SECONDS);
      } catch (Exception ignored) {}
    }
    loaded.clear();
  }

  private static final java.util.regex.Pattern KWIN6_SCRIPT_NODE = java.util.regex.Pattern.compile("<node name=\"Script(\\d+)\"");
  private static final java.util.regex.Pattern KWIN5_SCRIPT_NODE = java.util.regex.Pattern.compile("<node name=\"(\\d+)\"");

  /** The numbers of the scripts KWin has on D-Bus now (/Scripting/Script<n>, or /<n> on KWin 5). */
  private java.util.Set<Integer> scriptIds() {
    java.util.Set<Integer> ids = new java.util.HashSet<>();
    collectIds("/Scripting", KWIN6_SCRIPT_NODE, ids);
    collectIds("/", KWIN5_SCRIPT_NODE, ids);
    return ids;
  }

  private void collectIds(String path, java.util.regex.Pattern node, java.util.Set<Integer> out) {
    try {
      Object xml = bus.call(KWIN, path, "org.freedesktop.DBus.Introspectable", "Introspect", "").get(2, TimeUnit.SECONDS).arg(0);
      if (!(xml instanceof String x)) return;
      java.util.regex.Matcher m = node.matcher(x);
      while (m.find()) out.add(Integer.parseInt(m.group(1)));
    } catch (Exception ignored) {}
  }

  /** The KWin script (KWin 6 API, with KWin 5 names as fallbacks). */
  static String script(long mpvPid, long appPid, Rectangle a, Dimension win) {
    return """
        // CosmiStream: keeps the native Wayland mpv window (pid MPV_PID) over the player's video area.
        const MPV_PID = %d, APP_PID = %d, APP_CLASS = "app.cosmistream.cosmistream", MPV_CLASS = "%s";
        const AREA = {x: %d, y: %d, w: %d, h: %d}, WIN = {w: %d, h: %d};
        function all() { return workspace.windowList ? workspace.windowList() : workspace.clientList(); }
        function stack() { return workspace.stackingOrder || all(); }
        function cls(w) { return String(w.resourceClass || "").toLowerCase(); }
        // Inside Flatpak the pids are the sandbox's, not KWin's: there mpv is known by its app id, the app by its class.
        function isMpv(w) { return w && (w.pid === MPV_PID || cls(w) === MPV_CLASS); }
        function ours(w) { return w && !isMpv(w) && (w.pid === APP_PID || cls(w) === APP_CLASS); }
        let mpv = null, app = null;
        function findApp() {
          let best = null;
          for (const w of all()) {
            if (!ours(w) || !w.normalWindow) continue;
            const g = w.frameGeometry || w.geometry;
            if (!best || g.width * g.height > (best.frameGeometry || best.geometry).width * (best.frameGeometry || best.geometry).height) best = w;
          }
          return best;
        }
        function place() {
          if (!mpv || !app) return;
          mpv.minimized = app.minimized;
          if (app.desktops !== undefined) mpv.desktops = app.desktops; else mpv.desktop = app.desktop;
          if (app.minimized) return;
          const g = app.clientGeometry;
          const sx = g.width / WIN.w, sy = g.height / WIN.h;
          const full = app.fullScreen && AREA.x <= 1 && AREA.y <= 1 && AREA.w >= WIN.w - 2 && AREA.h >= WIN.h - 2;
          if (mpv.fullScreen !== full) mpv.fullScreen = full;
          if (full) return;
          const r = {x: Math.round(g.x + AREA.x * sx), y: Math.round(g.y + AREA.y * sy),
                     width: Math.round(AREA.w * sx), height: Math.round(AREA.h * sy)};
          if (mpv.frameGeometry !== undefined) mpv.frameGeometry = r; else mpv.geometry = r;
        }
        // mpv right above CosmiStream's window, CosmiStream's controls (and dialogs) above mpv. KWin 6 keeps such
        // an order itself once told (workspace.constrain), through every raise and activation; KWin 5 only raises.
        const constrained = [];
        function keepAbove(below, above) {
          if (!workspace.constrain || constrained.indexOf(above) >= 0) return;
          workspace.constrain(below, above);
          constrained.push(above);
        }
        function restack() {
          if (!mpv || !app) return;
          if (workspace.constrain) {
            keepAbove(app, mpv);
            for (const w of all()) if (ours(w) && w !== app) keepAbove(mpv, w);
            return;
          }
          if (!workspace.raiseWindow) return;
          workspace.raiseWindow(mpv);
          for (const w of stack()) if (ours(w) && w !== app) workspace.raiseWindow(w);
        }
        function attach(w) {
          if (!isMpv(w) || mpv) return;
          mpv = w;
          mpv.skipTaskbar = true;
          mpv.skipSwitcher = true;
          mpv.skipPager = true;
          mpv.noBorder = true;
          place();
          restack();
          // It opened with the keyboard: CosmiStream wouldn't notice when another app is used, and left its controls up.
          if ((workspace.activeWindow || workspace.activeClient) === mpv) activated(mpv);
        }
        function activated(w) {
          if (!w || !app) return;
          // The keyboard stays with CosmiStream: clicking the video gives the focus back to its window.
          if (w === mpv) {
            if (workspace.activeWindow !== undefined) workspace.activeWindow = app; else workspace.activeClient = app;
            return;
          }
          if (ours(w)) restack();
        }
        app = findApp();
        if (app) {
          (app.frameGeometryChanged || app.geometryChanged).connect(place);
          if (app.minimizedChanged) app.minimizedChanged.connect(place);
          if (app.fullScreenChanged) app.fullScreenChanged.connect(place);
          if (app.desktopsChanged) app.desktopsChanged.connect(place);
          for (const w of all()) attach(w);
          (workspace.windowAdded || workspace.clientAdded).connect(function (w) { attach(w); if (ours(w)) restack(); });
          (workspace.windowActivated || workspace.clientActivated).connect(activated);
        }
        """.formatted(mpvPid, appPid, SANDBOX_MPV_APP_ID.toLowerCase(Locale.ROOT), a.x, a.y, a.width, a.height, win.width, win.height);
  }
}
