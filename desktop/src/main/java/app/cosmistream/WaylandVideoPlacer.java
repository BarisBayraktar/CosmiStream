package app.cosmistream;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the native Wayland mpv window (HDR / VRR) over the player's video area, so it plays inside CosmiStream.
 * Wayland can't embed one app's window in another's and an app can't place its own windows, but some compositors
 * let another program place them:
 * <ul>
 *   <li>KDE Plasma (KWin): a KWin script ({@link KWinVideoOverlay}); it follows the window by itself.</li>
 *   <li>Hyprland ({@code hyprctl}) and Sway / wlroots compositors with the Sway IPC ({@code swaymsg}): mpv is made a
 *       floating window and moved over the video area whenever CosmiStream's window or the area changes.</li>
 * </ul>
 * GNOME (Mutter) and others offer no such way (it would take a Shell extension): mpv keeps its own window there.
 *
 * <p>Areas are in the CosmiStream window's own (XWayland) pixels, with the window's size, so the placers can scale
 * them to the compositor's logical coordinates.
 */
interface WaylandVideoPlacer {
  /** The video area or the window moved or changed size. */
  void update(Rectangle area, Dimension window);

  void stop();

  /** Which compositor can place mpv's window here, or null. */
  static String backend() {
    if (!Platform.isUnixDesktop() || !EmbeddedMpv.isWaylandAvailable()) return null;
    if (KWinVideoOverlay.available()) return "kwin";
    if (System.getenv("HYPRLAND_INSTANCE_SIGNATURE") != null && Ipc.has("hyprctl")) return "hyprland";
    if (System.getenv("SWAYSOCK") != null && Ipc.has("swaymsg")) return "sway";
    return null;
  }

  static WaylandVideoPlacer start(String backend, long mpvPid, Rectangle area, Dimension window) throws IOException {
    return switch (backend) {
      case "kwin" -> KWinVideoOverlay.start(mpvPid, area, window);
      case "hyprland" -> new Ipc(true, mpvPid, area, window);
      case "sway" -> new Ipc(false, mpvPid, area, window);
      default -> throw new IOException("no placer for " + backend);
    };
  }

  /** Hyprland / Sway: places mpv's window through the compositor's command line IPC, on a background thread. */
  final class Ipc implements WaylandVideoPlacer {
    private final boolean hyprland;
    private final long mpvPid;
    private final long appPid = ProcessHandle.current().pid();
    private final Thread worker;
    private Rectangle area;
    private Dimension window;
    private boolean dirty = true;
    private volatile boolean stopped;

    Ipc(boolean hyprland, long mpvPid, Rectangle area, Dimension window) {
      this.hyprland = hyprland;
      this.mpvPid = mpvPid;
      this.area = new Rectangle(area);
      this.window = new Dimension(window);
      worker = new Thread(this::run, "cosmistream-wayland-placer");
      worker.setDaemon(true);
      worker.start();
    }

    static boolean has(String tool) {
      try {
        Process p = new ProcessBuilder(tool, hyprlandTool(tool) ? "version" : "-v").redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        return p.waitFor(2, TimeUnit.SECONDS) && p.exitValue() == 0;
      } catch (IOException e) {
        return false;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
    }

    private static boolean hyprlandTool(String tool) { return tool.equals("hyprctl"); }

    @Override public synchronized void update(Rectangle a, Dimension w) {
      area = new Rectangle(a);
      window = new Dimension(w);
      dirty = true;
      notifyAll();
    }

    @Override public void stop() {
      stopped = true;
      synchronized (this) { notifyAll(); }
    }

    /**
     * Places mpv when something changed, and checks every half second anyway: the compositor may move CosmiStream's
     * window (tiling) without Java seeing it, and mpv's window appears a moment after mpv starts.
     */
    private void run() {
      Rectangle lastTarget = null;
      while (!stopped) {
        Rectangle a;
        Dimension w;
        synchronized (this) {
          if (!dirty) {
            try { wait(500); } catch (InterruptedException e) { return; }
          }
          if (stopped) return;
          dirty = false;
          a = area;
          w = window;
        }
        try {
          Rectangle app = windowOf(appPid, true);
          Rectangle mpv = windowOf(mpvPid, false);
          if (app == null || mpv == null || w.width <= 0 || w.height <= 0) continue;
          double sx = app.width / (double) w.width, sy = app.height / (double) w.height;
          Rectangle target = new Rectangle((int) Math.round(app.x + a.x * sx), (int) Math.round(app.y + a.y * sy),
              (int) Math.round(a.width * sx), (int) Math.round(a.height * sy));
          if (target.equals(lastTarget) && target.equals(mpv)) continue;
          place(target, lastTarget == null);
          lastTarget = target;
        } catch (IOException | RuntimeException e) {
          // the compositor didn't answer: try again on the next change / tick
        }
      }
    }

    private void place(Rectangle r, boolean first) throws IOException {
      if (hyprland) {
        String sel = "pid:" + mpvPid;
        StringBuilder batch = new StringBuilder();
        if (first) batch.append("dispatch setfloating ").append(sel).append(" ; ");
        batch.append("dispatch resizewindowpixel exact ").append(r.width).append(' ').append(r.height).append(',').append(sel)
            .append(" ; dispatch movewindowpixel exact ").append(r.x).append(' ').append(r.y).append(',').append(sel);
        exec(List.of("hyprctl", "--batch", batch.toString()));
        if (first) exec(List.of("hyprctl", "dispatch", "setprop", sel, "noborder", "1")); // older Hyprland: ignored
      } else {
        exec(List.of("swaymsg", "[pid=" + mpvPid + "] floating enable, border none, move absolute position "
            + r.x + " px " + r.y + " px, resize set width " + r.width + " px height " + r.height + " px"));
      }
    }

    /** The window of process {@code pid} in compositor (logical) coordinates; the largest one for CosmiStream. */
    private Rectangle windowOf(long pid, boolean largest) throws IOException {
      List<Rectangle> found = new ArrayList<>();
      try {
        if (hyprland) {
          for (Object o : Json.arr(Json.parse(exec(List.of("hyprctl", "-j", "clients"))))) {
            Map<String, Object> c = Json.obj(o);
            if (c == null || Json.num(c, "pid") == null || Json.num(c, "pid") != pid) continue;
            List<Object> at = Json.arr(c.get("at")), size = Json.arr(c.get("size"));
            if (at == null || size == null || at.size() < 2 || size.size() < 2) continue;
            found.add(new Rectangle(((Number) at.get(0)).intValue(), ((Number) at.get(1)).intValue(),
                ((Number) size.get(0)).intValue(), ((Number) size.get(1)).intValue()));
          }
        } else {
          collectSway(Json.obj(Json.parse(exec(List.of("swaymsg", "-t", "get_tree", "-r")))), pid, found);
        }
      } catch (Json.ParseException e) {
        throw new IOException(e);
      }
      Rectangle best = null;
      for (Rectangle r : found) {
        if (best == null || (largest && r.width * r.height > best.width * best.height)) best = r;
      }
      return best;
    }

    /** Sway's tree: a view's content is its rect plus window_rect's offset (borders and title bar excluded). */
    private static void collectSway(Map<String, Object> node, long pid, List<Rectangle> out) {
      if (node == null) return;
      Long p = Json.num(node, "pid");
      if (p != null && p == pid) {
        Map<String, Object> rect = Json.obj(node.get("rect")), wr = Json.obj(node.get("window_rect"));
        if (rect != null && wr != null) {
          out.add(new Rectangle((int) (long) Json.num(rect, "x") + (int) (long) Json.num(wr, "x"),
              (int) (long) Json.num(rect, "y") + (int) (long) Json.num(wr, "y"),
              (int) (long) Json.num(wr, "width"), (int) (long) Json.num(wr, "height")));
        }
      }
      for (String key : new String[]{"nodes", "floating_nodes"}) {
        List<Object> kids = Json.arr(node.get(key));
        if (kids != null) for (Object k : kids) collectSway(Json.obj(k), pid, out);
      }
    }

    private static String exec(List<String> cmd) throws IOException {
      Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
      try {
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly();
        return out;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException(e);
      }
    }
  }
}
