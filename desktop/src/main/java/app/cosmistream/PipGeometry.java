package app.cosmistream;

import java.awt.Insets;
import java.awt.Rectangle;
import java.util.Locale;
import java.util.Map;

/**
 * Pure geometry and preference helpers for the desktop Picture-in-Picture mini-player:
 * aspect-ratio sizing, corner placement, screen clamping, magnetic corner snapping and size presets.
 */
final class PipGeometry {
  static final int MIN_WIDTH = 280;
  static final int MIN_HEIGHT = 158;
  static final int MARGIN = 20;
  static final int SNAP_THRESHOLD = 36;

  static final int SIZE_SMALL = 360;
  static final int SIZE_MEDIUM = 480;
  static final int SIZE_LARGE = 620;

  private PipGeometry() {}

  enum Corner {
    BOTTOM_RIGHT("BR", "Bottom-right"),
    BOTTOM_LEFT("BL", "Bottom-left"),
    TOP_LEFT("TL", "Top-left"),
    TOP_RIGHT("TR", "Top-right");

    final String code;
    final String label;

    Corner(String code, String label) {
      this.code = code;
      this.label = label;
    }

    /** Cycles clockwise around the screen corners (BR -> BL -> TL -> TR -> BR). */
    Corner next() {
      Corner[] all = values();
      return all[(ordinal() + 1) % all.length];
    }

    static Corner fromCode(String code) {
      if (code == null) return BOTTOM_RIGHT;
      String c = code.trim().toUpperCase(Locale.ROOT);
      for (Corner v : values()) if (v.code.equals(c)) return v;
      return BOTTOM_RIGHT;
    }
  }

  /**
   * Display aspect ratio from mpv's {@code video-params}, clamped to a comfortable PiP window range
   * (between 4:3 and 2.39:1). Defaults to 16:9 when unknown.
   */
  static double aspectOf(Map<String, Object> videoParams) {
    double fallback = 16.0 / 9.0;
    if (videoParams == null) return fallback;
    double w = num(videoParams.get("dw"));
    double h = num(videoParams.get("dh"));
    if (!(w > 0 && h > 0)) {
      w = num(videoParams.get("w"));
      h = num(videoParams.get("h"));
    }
    if (!(w > 0 && h > 0)) return fallback;
    double r = w / h;
    if (Double.isNaN(r) || Double.isInfinite(r)) return fallback;
    return Math.max(4.0 / 3.0, Math.min(2.39, r));
  }

  private static double num(Object o) {
    return o instanceof Number n ? n.doubleValue() : 0.0;
  }

  /** Usable screen rectangle after subtracting OS taskbar / dock insets. */
  static Rectangle usable(Rectangle screen, Insets ins) {
    int l = ins == null ? 0 : Math.max(0, ins.left);
    int t = ins == null ? 0 : Math.max(0, ins.top);
    int r = ins == null ? 0 : Math.max(0, ins.right);
    int b = ins == null ? 0 : Math.max(0, ins.bottom);
    return new Rectangle(screen.x + l, screen.y + t,
        Math.max(MIN_WIDTH, screen.width - l - r),
        Math.max(MIN_HEIGHT, screen.height - t - b));
  }

  /** Computes an aspect-matched PiP rectangle anchored in {@code corner} inside the usable screen area. */
  static Rectangle boundsFor(Rectangle screen, Insets ins, int desiredWidth, double aspect, Corner corner, int margin) {
    Rectangle u = usable(screen, ins);
    double safeAspect = (aspect > 0.5 && aspect < 4.0) ? aspect : (16.0 / 9.0);
    int m = Math.max(0, margin);
    int maxW = Math.max(MIN_WIDTH, Math.min((int) (u.width * 0.55), u.width - 2 * m));
    int maxH = Math.max(MIN_HEIGHT, Math.min((int) (u.height * 0.55), u.height - 2 * m));
    int w = Math.max(MIN_WIDTH, Math.min(desiredWidth, maxW));
    int h = (int) Math.round(w / safeAspect);
    if (h > maxH) {
      h = maxH;
      w = Math.max(MIN_WIDTH, (int) Math.round(h * safeAspect));
    }
    if (h < MIN_HEIGHT) {
      h = MIN_HEIGHT;
      w = Math.min(maxW, Math.max(MIN_WIDTH, (int) Math.round(h * safeAspect)));
    }
    Corner c = corner == null ? Corner.BOTTOM_RIGHT : corner;
    int x = (c == Corner.TOP_LEFT || c == Corner.BOTTOM_LEFT)
        ? u.x + m
        : u.x + u.width - m - w;
    int y = (c == Corner.TOP_LEFT || c == Corner.TOP_RIGHT)
        ? u.y + m
        : u.y + u.height - m - h;
    x = Math.max(u.x, Math.min(x, u.x + u.width - w));
    y = Math.max(u.y, Math.min(y, u.y + u.height - h));
    return new Rectangle(x, y, w, h);
  }

  /**
   * Clamps a dragged PiP rectangle inside the usable screen area and magnetically snaps each axis
   * to the screen margin when released within {@code snapThreshold} pixels of an edge.
   */
  static Rectangle clampAndSnap(Rectangle bounds, Rectangle screen, Insets ins, int margin, int snapThreshold) {
    Rectangle u = usable(screen, ins);
    int w = Math.min(bounds.width, u.width);
    int h = Math.min(bounds.height, u.height);
    int x = Math.max(u.x, Math.min(bounds.x, u.x + u.width - w));
    int y = Math.max(u.y, Math.min(bounds.y, u.y + u.height - h));
    int m = Math.max(0, margin);
    int leftEdge = u.x + m;
    int rightEdge = u.x + u.width - m - w;
    int topEdge = u.y + m;
    int bottomEdge = u.y + u.height - m - h;
    if (Math.abs(x - leftEdge) <= snapThreshold) x = leftEdge;
    else if (Math.abs(x - rightEdge) <= snapThreshold) x = rightEdge;
    if (Math.abs(y - topEdge) <= snapThreshold) y = topEdge;
    else if (Math.abs(y - bottomEdge) <= snapThreshold) y = bottomEdge;
    x = Math.max(u.x, Math.min(x, u.x + u.width - w));
    y = Math.max(u.y, Math.min(y, u.y + u.height - h));
    return new Rectangle(x, y, w, h);
  }

  /** Returns whichever corner of the usable screen area {@code bounds} is centered closest to. */
  static Corner nearestCorner(Rectangle bounds, Rectangle screen, Insets ins) {
    Rectangle u = usable(screen, ins);
    int cx = bounds.x + bounds.width / 2;
    int cy = bounds.y + bounds.height / 2;
    boolean left = cx < u.x + u.width / 2;
    boolean top = cy < u.y + u.height / 2;
    if (top) return left ? Corner.TOP_LEFT : Corner.TOP_RIGHT;
    return left ? Corner.BOTTOM_LEFT : Corner.BOTTOM_RIGHT;
  }

  /** Cycles Small -> Medium -> Large -> Small, clamped to fit the screen. */
  static int nextSizePreset(int currentWidth, int usableScreenWidth) {
    int maxW = Math.max(MIN_WIDTH, (int) (usableScreenWidth * 0.55));
    if (currentWidth < SIZE_SMALL + 50) return Math.min(SIZE_MEDIUM, maxW);
    if (currentWidth < SIZE_MEDIUM + 60 && SIZE_LARGE <= maxW) return SIZE_LARGE;
    return Math.min(SIZE_SMALL, maxW);
  }

  /** Short badge label for the current PiP width ("S", "M", or "L"). */
  static String sizeLabel(int width) {
    if (width < SIZE_SMALL + 50) return "S";
    if (width < SIZE_MEDIUM + 60) return "M";
    return "L";
  }

  static int parseWidth(String raw, int fallback) {
    if (raw == null || raw.isBlank()) return fallback;
    try {
      int v = Integer.parseInt(raw.trim());
      return Math.max(MIN_WIDTH, Math.min(900, v));
    } catch (NumberFormatException ignored) {
      return fallback;
    }
  }
}
