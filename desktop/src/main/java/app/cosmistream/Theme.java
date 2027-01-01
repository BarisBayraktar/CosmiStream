package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CosmiStream theme engine supporting built-in presets
 * and user-created / imported custom themes persisted under ~/.config/cosmistream/themes/.
 */
final class Theme {

  record Palette(
      String id,
      String name,
      Color bg,
      Color sidebar,
      Color surface,
      Color accent,
      Color secondaryAccent,
      Color text,
      Color mutedText,
      boolean builtIn
  ) {
    Color surfaceAlt() {
      double lum = (0.299 * bg.getRed() + 0.587 * bg.getGreen() + 0.114 * bg.getBlue()) / 255.0;
      return lum > 0.52 ? blend(surface, text, 0.07f) : blend(surface, Color.WHITE, 0.08f);
    }
    Color border() { return blend(surface, text, 0.14f); }
    Color borderStrong() { return blend(surface, text, 0.28f); }
    Color accentBright() { return blend(accent, Color.WHITE, 0.22f); }
    Color accentDim() { return new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 44); }
    Color textDim() { return blend(bg, mutedText, 0.55f); }
    Color onAccent() {
      double lum = (0.299 * accent.getRed() + 0.587 * accent.getGreen() + 0.114 * accent.getBlue()) / 255.0;
      return lum > 0.52 ? new Color(11, 19, 43) : new Color(248, 250, 252);
    }
  }

  static final String DEFAULT_ID = "event-horizon";

  static final List<Palette> BUILT_IN = List.of(
      new Palette("event-horizon", "Event Horizon",
          hex("#05060B"), hex("#0A0C14"), hex("#151925"), hex("#F0B44C"), hex("#7C9CFF"),
          hex("#F4F6FB"), hex("#8C94A8"), true),
      new Palette("red-giant", "Cosmic Epoch",
          hex("#030306"), hex("#000000"), hex("#0B0C11"), hex("#9E1B32"), hex("#D9A93E"),
          hex("#F5F6FA"), hex("#8E95A5"), true),
      new Palette("cosmic-gold", "Cosmic Gold",
          hex("#0A0D16"), hex("#0E1322"), hex("#151C2E"), hex("#D4A353"), hex("#6092FF"),
          hex("#F5F7FC"), hex("#92A0BD"), true),
      new Palette("cosmic-latte", "Cosmic Latte",
          hex("#08070A"), hex("#0D0B0F"), hex("#171419"), hex("#FFF8E7"), hex("#D8B98A"),
          hex("#F7F4EC"), hex("#9E9689"), true),
      new Palette("nuvio-midnight", "Midnight Violet",
          hex("#06070B"), hex("#0B0D14"), hex("#131622"), hex("#8B5CF6"), hex("#38BDF8"),
          hex("#F8FAFC"), hex("#94A3B8"), true),
      new Palette("stremio-deep", "Deep Indigo",
          hex("#0F0D1F"), hex("#151330"), hex("#2A2838"), hex("#7B5BF5"), hex("#22D3EE"),
          hex("#FFFFFF"), hex("#A9A6BF"), true),
      new Palette("emerald-cinema", "Emerald Cinema",
          hex("#081213"), hex("#0D1A1C"), hex("#142629"), hex("#34D399"), hex("#60A5FA"),
          hex("#F0FDF9"), hex("#8FB3AC"), true),
      new Palette("crimson-theater", "Crimson Theater",
          hex("#120A0E"), hex("#1A0F14"), hex("#26161E"), hex("#F43F5E"), hex("#FB923C"),
          hex("#FFF1F2"), hex("#B8959D"), true),
      new Palette("oled-obsidian", "OLED Obsidian",
          hex("#06070A"), hex("#0A0B0F"), hex("#13151B"), hex("#D4A353"), hex("#6092FF"),
          hex("#F8FAFC"), hex("#94A3B8"), true),
      new Palette("cosmic-light", "Cosmic Light",
          hex("#FAF6EC"), hex("#F3ECDC"), hex("#FFFDF8"), hex("#B8842E"), hex("#2563EB"),
          hex("#0E1629"), hex("#5A657D"), true)
  );

  // Active live theme colors (updated atomically when switching themes)
  static Color BG;
  static Color SIDEBAR;
  static Color SURFACE;
  static Color SURFACE_ALT;
  static Color BORDER;
  static Color BORDER_STRONG;
  static Color GOLD;
  static Color GOLD_BRIGHT;
  static Color GOLD_DIM;
  static Color INDIGO;
  static Color EMERALD = new Color(56, 201, 142);
  static Color DANGER = new Color(235, 92, 108);
  static Color CREAM = new Color(253, 246, 227);
  static Color NAVY_TEXT;
  static Color TEXT;
  static Color TEXT_MUTED;
  static Color TEXT_DIM;

  /** Deep maroon retained for QuickLook and search areas in the Cosmic Epoch (red-giant) theme. */
  static final Color RED_GIANT_MAROON = hex("#240B11");

  private static Palette activePalette = BUILT_IN.get(0);

  static boolean isRedGiant() { return activePalette != null && "red-giant".equals(activePalette.id()); }

  static Color quickLookSurface() { return isRedGiant() ? RED_GIANT_MAROON : SURFACE; }

  static Color searchFill(Color fallback) {
    if (!isRedGiant()) return fallback;
    int a = fallback == null ? 255 : fallback.getAlpha();
    return a >= 255 ? RED_GIANT_MAROON : alpha(RED_GIANT_MAROON, Math.max(a, 220));
  }
  private static final Map<String, Palette> ALL_THEMES = new LinkedHashMap<>();
  private static final String FONT_FAMILY = resolveFontFamily();

  static {
    for (Palette p : BUILT_IN) {
      ALL_THEMES.put(p.id(), p);
    }
    applyPalette(BUILT_IN.get(0));
  }

  private Theme() {}

  static Palette active() { return activePalette; }

  static List<Palette> allThemes() { return new ArrayList<>(ALL_THEMES.values()); }

  static void loadCustomThemes(Path themesDir) {
    if (!Files.isDirectory(themesDir)) return;
    try (var stream = Files.list(themesDir)) {
      stream.filter(p -> p.getFileName().toString().endsWith(".properties"))
          .forEach(file -> {
            try (InputStream in = Files.newInputStream(file)) {
              Properties props = new Properties();
              props.load(in);
              Palette custom = fromProperties(props);
              if (custom != null && !isBuiltInId(custom.id())) {
                ALL_THEMES.put(custom.id(), custom);
              }
            } catch (Exception ignored) {}
          });
    } catch (IOException ignored) {}
  }

  static void saveCustomTheme(Path themesDir, Palette palette) throws IOException {
    Files.createDirectories(themesDir);
    String safeFile = palette.id().replaceAll("[^a-zA-Z0-9_-]", "_") + ".properties";
    Properties props = new Properties();
    props.setProperty("id", palette.id());
    props.setProperty("name", palette.name());
    props.setProperty("bg", toHex(palette.bg()));
    props.setProperty("sidebar", toHex(palette.sidebar()));
    props.setProperty("surface", toHex(palette.surface()));
    props.setProperty("accent", toHex(palette.accent()));
    props.setProperty("secondaryAccent", toHex(palette.secondaryAccent()));
    props.setProperty("text", toHex(palette.text()));
    props.setProperty("mutedText", toHex(palette.mutedText()));
    try (OutputStream out = Files.newOutputStream(themesDir.resolve(safeFile))) {
      props.store(out, "CosmiStream custom theme");
    }
    ALL_THEMES.put(palette.id(), palette);
  }

  static boolean deleteCustomTheme(Path themesDir, String id) {
    Palette p = ALL_THEMES.get(id);
    if (p == null || p.builtIn()) return false;
    ALL_THEMES.remove(id);
    String safeFile = id.replaceAll("[^a-zA-Z0-9_-]", "_") + ".properties";
    try {
      Files.deleteIfExists(themesDir.resolve(safeFile));
    } catch (IOException ignored) {}
    if (activePalette.id().equals(id)) {
      applyPalette(BUILT_IN.get(0));
    }
    return true;
  }

  static Palette parseThemeJson(String json) {
    String name = extractJsonStr(json, "name");
    String bg = extractJsonStr(json, "backgroundHex");
    String sidebar = extractJsonStr(json, "sidebarHex");
    String surface = extractJsonStr(json, "surfaceHex");
    String accent = extractJsonStr(json, "accentHex");
    String secondary = extractJsonStr(json, "secondaryAccentHex");
    String text = extractJsonStr(json, "textHex");
    String muted = extractJsonStr(json, "mutedTextHex");
    if (name == null || name.isBlank() || bg == null || surface == null || accent == null) {
      throw new IllegalArgumentException("JSON must include name, backgroundHex, surfaceHex, and accentHex.");
    }
    String rawId = extractJsonStr(json, "id");
    String id = (rawId != null && !rawId.isBlank() && !isBuiltInId(rawId))
        ? rawId.toLowerCase().replaceAll("[^a-z0-9_-]", "-")
        : "custom-" + name.toLowerCase().replaceAll("[^a-z0-9]+", "-");
    Color bgCol = parseHexStrict(bg);
    Color surfCol = parseHexStrict(surface);
    Color sideCol = sidebar != null ? parseHexStrict(sidebar) : blend(bgCol, surfCol, 0.45f);
    Color accCol = parseHexStrict(accent);
    Color secCol = secondary != null ? parseHexStrict(secondary) : INDIGO;
    Color txtCol = text != null ? parseHexStrict(text) : hex("#F5F7FC");
    Color mutCol = muted != null ? parseHexStrict(muted) : blend(bgCol, txtCol, 0.62f);
    return new Palette(id, name.trim(), bgCol, sideCol, surfCol, accCol, secCol, txtCol, mutCol, false);
  }

  static String toThemeJson(Palette p) {
    return "{\n"
        + "  \"id\": \"" + escapeJson(p.id()) + "\",\n"
        + "  \"name\": \"" + escapeJson(p.name()) + "\",\n"
        + "  \"backgroundHex\": \"" + toHex(p.bg()) + "\",\n"
        + "  \"sidebarHex\": \"" + toHex(p.sidebar()) + "\",\n"
        + "  \"surfaceHex\": \"" + toHex(p.surface()) + "\",\n"
        + "  \"accentHex\": \"" + toHex(p.accent()) + "\",\n"
        + "  \"secondaryAccentHex\": \"" + toHex(p.secondaryAccent()) + "\",\n"
        + "  \"textHex\": \"" + toHex(p.text()) + "\",\n"
        + "  \"mutedTextHex\": \"" + toHex(p.mutedText()) + "\"\n"
        + "}";
  }

  /** Ids of removed built-in themes mapped to their closest current palette. */
  private static final Map<String, String> LEGACY_IDS = Map.of("nuvio-noir", "red-giant");

  /** Resolves a saved theme id, translating removed built-in ids. */
  static String migrateId(String id) {
    return id == null ? DEFAULT_ID : LEGACY_IDS.getOrDefault(id, id);
  }

  static void selectById(String id) {
    Palette target = ALL_THEMES.getOrDefault(migrateId(id), BUILT_IN.get(0));
    applyPalette(target);
  }

  private static Color profileAccent;

  /** The active profile's own accent colour in place of the theme's, or null for the theme's. */
  static void setProfileAccent(Color c) {
    if (java.util.Objects.equals(c, profileAccent)) return;
    profileAccent = c;
    applyPalette(activePalette);
  }

  static void applyPalette(Palette theme) {
    activePalette = theme;
    Palette p = profileAccent == null ? theme : new Palette(theme.id(), theme.name(), theme.bg(), theme.sidebar(),
        theme.surface(), profileAccent, theme.secondaryAccent(), theme.text(), theme.mutedText(), theme.builtIn());
    BG = p.bg();
    SIDEBAR = p.sidebar();
    SURFACE = p.surface();
    SURFACE_ALT = p.surfaceAlt();
    BORDER = p.border();
    BORDER_STRONG = p.borderStrong();
    GOLD = p.accent();
    GOLD_BRIGHT = p.accentBright();
    GOLD_DIM = p.accentDim();
    INDIGO = p.secondaryAccent();
    NAVY_TEXT = p.onAccent();
    TEXT = p.text();
    TEXT_MUTED = p.mutedText();
    TEXT_DIM = p.textDim();
    applyGlobalDefaults();
    WindowsTitleBar.restyleAll(); // Windows: the system title bars follow the theme
    WindowDecorations.repaintAll(); // CosmiStream's own title bar too
  }

  private static boolean isBuiltInId(String id) {
    return BUILT_IN.stream().anyMatch(p -> p.id().equals(id));
  }

  private static Palette fromProperties(Properties props) {
    String id = props.getProperty("id");
    String name = props.getProperty("name");
    if (id == null || id.isBlank() || name == null || name.isBlank()) return null;
    return new Palette(
        id.trim(),
        name.trim(),
        parseHexStrict(props.getProperty("bg", "#0A0D16")),
        parseHexStrict(props.getProperty("sidebar", "#0E1322")),
        parseHexStrict(props.getProperty("surface", "#151C2E")),
        parseHexStrict(props.getProperty("accent", "#D4A353")),
        parseHexStrict(props.getProperty("secondaryAccent", "#6092FF")),
        parseHexStrict(props.getProperty("text", "#F5F7FC")),
        parseHexStrict(props.getProperty("mutedText", "#92A0BD")),
        false
    );
  }

  static Color hex(String s) {
    return Color.decode(s);
  }

  static Color parseHexStrict(String s) {
    if (s == null || !s.trim().matches("^#[0-9A-Fa-f]{6}$")) {
      throw new IllegalArgumentException("Invalid hex color: " + s + " (use #RRGGBB)");
    }
    return Color.decode(s.trim());
  }

  static String toHex(Color c) {
    return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
  }

  static Color blend(Color a, Color b, float ratio) {
    float r = Math.max(0f, Math.min(1f, ratio));
    int red = Math.round(a.getRed() * (1 - r) + b.getRed() * r);
    int grn = Math.round(a.getGreen() * (1 - r) + b.getGreen() * r);
    int blu = Math.round(a.getBlue() * (1 - r) + b.getBlue() * r);
    return new Color(red, grn, blu);
  }

  private static String extractJsonStr(String json, String key) {
    Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
    return m.find() ? m.group(1) : null;
  }

  private static String escapeJson(String s) {
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static String resolveFontFamily() {
    String[] preferred = {"Inter", "Noto Sans", "Ubuntu", "Cantarell", "DejaVu Sans", Font.SANS_SERIF};
    java.util.Set<String> available = java.util.Set.of(
        GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()
    );
    for (String f : preferred) {
      if (available.contains(f)) return f;
    }
    return Font.SANS_SERIF;
  }

  /** Text size multiplier on top of the zoom (Settings -> Interface -> Text Size); set once at startup. */
  static float TEXT_SCALE = 1f;

  // ===========================================================================
  // Interface zoom. Java on X11 only scales by whole numbers, so CosmiStream scales itself: fonts, icons,
  // paddings and fixed sizes go through ZOOM; custom painters use s() for their geometry.
  // ===========================================================================

  /** Interface zoom (1 = 100%). Set once at startup, before any UI is built. */
  static float ZOOM = 1f;

  /** Scales a layout size in pixels; huge sentinels (Integer.MAX_VALUE) pass through. */
  static int s(int px) {
    return Math.abs(px) >= 10_000 ? px : Math.round(px * ZOOM);
  }

  static float s(float px) {
    return px * ZOOM;
  }

  static double s(double px) {
    return px * ZOOM;
  }

  static EmptyBorder pad(int top, int left, int bottom, int right) {
    return new EmptyBorder(s(top), s(left), s(bottom), s(right));
  }

  static Dimension dim(int w, int h) {
    return new Dimension(s(w), s(h));
  }

  static Font font(int style, float size) {
    float px = size * ZOOM * TEXT_SCALE;
    return withFallback(new Font(FONT_FAMILY, style, Math.round(px))).deriveFont(px);
  }

  private static volatile java.lang.reflect.Method compositeFont;
  private static volatile boolean compositeUnavailable;

  /**
   * {@code f} with the desktop's fallback fonts behind it (Java's composite font, as Swing's GTK look uses), so
   * characters the chosen family lacks (→ ✓ ● ★ in Noto Sans, e.g. inside the Flatpak) come from another font
   * instead of showing as boxes. Needs --add-exports=java.desktop/sun.font=ALL-UNNAMED (every launcher passes it);
   * without it the font is returned unchanged. Derived fonts keep the fallback.
   */
  static Font withFallback(Font f) {
    if (compositeUnavailable) return f;
    try {
      java.lang.reflect.Method m = compositeFont;
      if (m == null) {
        m = Class.forName("sun.font.FontUtilities").getMethod("getCompositeFontUIResource", Font.class);
        compositeFont = m;
      }
      Object r = m.invoke(null, f);
      return r instanceof Font cf ? cf : f;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
      compositeUnavailable = true; // module not exported, or another JDK: keep the plain font
      return f;
    }
  }

  /**
   * Sizes a dialog for its content at the current interface zoom: at least the designed size {@code w0 x h0} (scaled),
   * larger when the content needs it (bigger zoom, longer translations), at most 92% of the screen. Replaces fixed
   * setSize calls, which cut off fields and buttons at zooms above 100%.
   */
  static void fitDialog(java.awt.Window d, int w0, int h0) {
    d.pack();
    Dimension p = d.getSize();
    Rectangle screen = d.getGraphicsConfiguration() != null ? d.getGraphicsConfiguration().getBounds()
        : new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
    int w = Math.min(Math.max(s(w0), p.width), (int) (screen.width * 0.92));
    int h = Math.min(Math.max(s(h0), p.height), (int) (screen.height * 0.92));
    d.setSize(w, h);
  }

  static void applyGlobalDefaults() {
    UIManager.put("Panel.background", BG);
    UIManager.put("OptionPane.background", SURFACE);
    UIManager.put("OptionPane.messageForeground", TEXT);
    UIManager.put("Label.foreground", TEXT);
    UIManager.put("TextField.background", SURFACE_ALT);
    UIManager.put("TextField.foreground", TEXT);
    UIManager.put("TextField.caretForeground", GOLD);
    UIManager.put("ComboBox.background", SURFACE_ALT);
    UIManager.put("ComboBox.foreground", TEXT);
    UIManager.put("ComboBox.selectionBackground", GOLD);
    UIManager.put("ComboBox.selectionForeground", NAVY_TEXT);
    UIManager.put("Button.background", SURFACE_ALT);
    UIManager.put("Button.foreground", TEXT);
    UIManager.put("ToolTip.background", SURFACE_ALT);
    UIManager.put("ToolTip.border", pad(6, 10, 6, 10));
    UIManager.put("ToolTip.font", font(Font.BOLD, 12f));
    UIManager.put("PopupMenu.border", BorderFactory.createEmptyBorder());
    UIManager.put("PopupMenu.background", SURFACE);
    UIManager.put("ToolTip.foreground", TEXT);
    UIManager.put("ScrollPane.background", BG);
    UIManager.put("Viewport.background", BG);
  }

  static void enableAA(Graphics2D g) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
  }

  static Color alpha(Color c, int a) {
    return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
  }

  /** True when the active palette is a light theme. */
  static boolean isLight() {
    return (0.299 * BG.getRed() + 0.587 * BG.getGreen() + 0.114 * BG.getBlue()) / 255.0 > 0.52;
  }

  /** Letter-spaced font for uppercase section labels. */
  static Font tracked(int style, float size, float tracking) {
    Map<java.awt.font.TextAttribute, Object> attrs = new java.util.HashMap<>();
    attrs.put(java.awt.font.TextAttribute.TRACKING, tracking);
    return font(style, size).deriveFont(attrs);
  }

  // ===========================================================================
  // Vector icon set (drawn with Java2D so nothing depends on font glyph coverage)
  // ===========================================================================

  enum Icon {
    HOME, SEARCH, COMPASS, LIBRARY, CALENDAR, TV, PUZZLE, GEAR, PLAY, PAUSE, PLUS, CHECK, EYE, STAR,
    ARROW_LEFT, CHEVRON_LEFT, CHEVRON_RIGHT, CHEVRON_DOWN, GLOBE, EXTERNAL, CLOSE, EDIT, PALETTE, DATABASE,
    LINK, SLIDERS, DOWNLOAD, USER, USERS, SPARKLE, SKIP_NEXT, REPLAY, FORWARD, DISK, INFO, PLAY_CIRCLE, FULLSCREEN, FILM,
    FOLDER, TRASH, FILE_VIDEO, MASKS, RADIO, RECORD, COSMOS, STORE, ALERT, HELP
  }

  /** Paints {@code icon} inside the square (x, y, size, size) in the given color. */
  static void drawIcon(Graphics g0, Icon icon, double x, double y, double size, Color color) {
    Graphics2D g = (Graphics2D) g0.create();
    enableAA(g);
    g.translate(x, y);
    double s = size / 24.0;
    g.scale(s, s);
    g.setColor(color);
    float sw = (float) Math.max(1.8, Math.min(2.8, 1.8 / s));
    g.setStroke(new BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    switch (icon) {
      case HOME -> {
        Path2D p = new Path2D.Double();
        p.moveTo(3.8, 10.4); p.lineTo(12, 3.6); p.lineTo(20.2, 10.4); p.lineTo(20.2, 19);
        p.quadTo(20.2, 20.4, 18.8, 20.4); p.lineTo(14.8, 20.4); p.lineTo(14.8, 15); p.lineTo(9.2, 15);
        p.lineTo(9.2, 20.4); p.lineTo(5.2, 20.4); p.quadTo(3.8, 20.4, 3.8, 19); p.closePath();
        g.fill(p); g.draw(p);
      }
      case SEARCH -> {
        g.draw(new Ellipse2D.Double(4, 4, 13, 13));
        g.draw(new Line2D.Double(15.6, 15.6, 20.4, 20.4));
      }
      case COMPASS -> {
        g.draw(new Ellipse2D.Double(3, 3, 18, 18));
        Path2D d = new Path2D.Double();
        d.moveTo(15.8, 8.2); d.lineTo(13.6, 13.6); d.lineTo(8.2, 15.8); d.lineTo(10.4, 10.4); d.closePath();
        g.fill(d); g.draw(d);
      }
      case LIBRARY -> {
        g.fill(new RoundRectangle2D.Double(3.5, 9.2, 17, 11.3, 4.5, 4.5));
        g.draw(new Line2D.Double(6.2, 6, 17.8, 6));
        g.draw(new Line2D.Double(8.8, 2.9, 15.2, 2.9));
      }
      case CALENDAR -> {
        g.draw(new RoundRectangle2D.Double(3.5, 5, 17, 15.8, 4.5, 4.5));
        g.draw(new Line2D.Double(3.5, 10, 20.5, 10));
        g.draw(new Line2D.Double(8, 2.8, 8, 6.6));
        g.draw(new Line2D.Double(16, 2.8, 16, 6.6));
      }
      case TV -> {
        g.draw(new RoundRectangle2D.Double(2.6, 7, 18.8, 13, 4, 4));
        g.draw(polyline(8, 2.8, 12, 7, 16, 2.8));
      }
      case PUZZLE -> {
        Area a = new Area(new RoundRectangle2D.Double(3.2, 8.4, 14.4, 12.6, 2.6, 2.6));
        a.add(new Area(new Ellipse2D.Double(10.4 - 2.7, 7.2 - 2.7, 5.4, 5.4)));
        a.add(new Area(new Ellipse2D.Double(18.8 - 2.7, 14.7 - 2.7, 5.4, 5.4)));
        g.draw(a);
      }
      case GEAR -> {
        Area a = new Area(new Ellipse2D.Double(12 - 7.2, 12 - 7.2, 14.4, 14.4));
        for (int i = 0; i < 8; i++) {
          Area tooth = new Area(new RoundRectangle2D.Double(10.1, 1.8, 3.8, 5, 1.4, 1.4));
          tooth.transform(AffineTransform.getRotateInstance(Math.toRadians(i * 45), 12, 12));
          a.add(tooth);
        }
        a.subtract(new Area(new Ellipse2D.Double(8.8, 8.8, 6.4, 6.4)));
        g.fill(a);
      }
      case PLAY -> {
        Path2D p = new Path2D.Double();
        p.moveTo(7.6, 5); p.lineTo(18.8, 12); p.lineTo(7.6, 19); p.closePath();
        g.fill(p); g.draw(p);
      }
      case PAUSE -> {
        g.fill(new RoundRectangle2D.Double(6, 4.6, 4.2, 14.8, 2, 2));
        g.fill(new RoundRectangle2D.Double(13.8, 4.6, 4.2, 14.8, 2, 2));
      }
      case PLUS -> {
        g.draw(new Line2D.Double(12, 5, 12, 19));
        g.draw(new Line2D.Double(5, 12, 19, 12));
      }
      case CHECK -> g.draw(polyline(5, 12.6, 10, 17.4, 19.4, 7));
      case EYE -> {
        Path2D p = new Path2D.Double();
        p.moveTo(2.4, 12); p.quadTo(12, 1.8, 21.6, 12); p.quadTo(12, 22.2, 2.4, 12); p.closePath();
        g.draw(p);
        g.fill(new Ellipse2D.Double(8.8, 8.8, 6.4, 6.4));
      }
      case STAR -> {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 10; i++) {
          double r = i % 2 == 0 ? 9.6 : 4.2;
          double ang = Math.toRadians(-90 + i * 36);
          double px = 12 + r * Math.cos(ang);
          double py = 12.8 + r * Math.sin(ang);
          if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
        }
        p.closePath();
        g.setStroke(new BasicStroke(sw * 0.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.fill(p); g.draw(p);
      }
      case ARROW_LEFT -> {
        g.draw(new Line2D.Double(19.5, 12, 5, 12));
        g.draw(polyline(11, 5.5, 4.6, 12, 11, 18.5));
      }
      case CHEVRON_LEFT -> g.draw(polyline(15, 5, 8, 12, 15, 19));
      case CHEVRON_RIGHT -> g.draw(polyline(9, 5, 16, 12, 9, 19));
      case CHEVRON_DOWN -> g.draw(polyline(6, 9, 12, 15, 18, 9));
      case COSMOS -> {
        // A spiral galaxy (a bright core, two arms): the Franchises page (film and TV universes).
        Graphics2D sp = (Graphics2D) g.create();
        sp.rotate(Math.toRadians(-18), 12, 12);
        java.awt.geom.Path2D.Double arm = new java.awt.geom.Path2D.Double();
        arm.moveTo(13.40, 12.00);
        arm.lineTo(13.66, 12.36);
        arm.lineTo(13.64, 12.83);
        arm.lineTo(13.29, 13.31);
        arm.lineTo(12.59, 13.72);
        arm.lineTo(11.58, 13.96);
        arm.lineTo(10.39, 13.96);
        arm.lineTo(9.17, 13.67);
        arm.lineTo(8.11, 13.07);
        arm.lineTo(7.40, 12.22);
        arm.lineTo(7.20, 11.20);
        arm.lineTo(7.61, 10.13);
        arm.lineTo(8.66, 9.15);
        arm.lineTo(10.28, 8.41);
        arm.lineTo(12.34, 8.04);
        arm.lineTo(14.59, 8.13);
        arm.lineTo(16.76, 8.72);
        arm.lineTo(18.57, 9.79);
        arm.lineTo(19.74, 11.24);
        arm.lineTo(20.05, 12.93);
        arm.lineTo(19.40, 14.65);
        arm.lineTo(17.78, 16.20);
        arm.lineTo(15.32, 17.36);
        arm.lineTo(12.25, 17.96);
        arm.lineTo(8.92, 17.88);
        arm.moveTo(10.60, 12.00);
        arm.lineTo(10.34, 11.64);
        arm.lineTo(10.36, 11.17);
        arm.lineTo(10.71, 10.69);
        arm.lineTo(11.41, 10.28);
        arm.lineTo(12.42, 10.04);
        arm.lineTo(13.61, 10.04);
        arm.lineTo(14.83, 10.33);
        arm.lineTo(15.89, 10.93);
        arm.lineTo(16.60, 11.78);
        arm.lineTo(16.80, 12.80);
        arm.lineTo(16.39, 13.87);
        arm.lineTo(15.34, 14.85);
        arm.lineTo(13.72, 15.59);
        arm.lineTo(11.66, 15.96);
        arm.lineTo(9.41, 15.87);
        arm.lineTo(7.24, 15.28);
        arm.lineTo(5.43, 14.21);
        arm.lineTo(4.26, 12.76);
        arm.lineTo(3.95, 11.07);
        arm.lineTo(4.60, 9.35);
        arm.lineTo(6.22, 7.80);
        arm.lineTo(8.68, 6.64);
        arm.lineTo(11.75, 6.04);
        arm.lineTo(15.08, 6.12);
        sp.draw(arm);
        sp.fill(new Ellipse2D.Double(10, 10.6, 4, 2.8));
        sp.dispose();
      }
      case GLOBE -> {
        g.draw(new Ellipse2D.Double(3, 3, 18, 18));
        g.draw(new Ellipse2D.Double(8, 3, 8, 18));
        g.draw(new Line2D.Double(3, 12, 21, 12));
      }
      case EXTERNAL -> {
        g.draw(polyline(18, 13.5, 18, 19.5, 4.5, 19.5, 4.5, 6, 10.5, 6));
        g.draw(polyline(14, 4, 20, 4, 20, 10));
        g.draw(new Line2D.Double(20, 4, 11, 13));
      }
      case CLOSE -> {
        g.draw(new Line2D.Double(6, 6, 18, 18));
        g.draw(new Line2D.Double(18, 6, 6, 18));
      }
      case EDIT -> {
        Path2D p = new Path2D.Double();
        p.moveTo(16, 3.6); p.lineTo(20.4, 8); p.lineTo(8.6, 19.8); p.lineTo(3.6, 20.4); p.lineTo(4.2, 15.4); p.closePath();
        g.draw(p);
        g.draw(new Line2D.Double(13.4, 6.2, 17.8, 10.6));
      }
      case PALETTE -> {
        Path2D p = new Path2D.Double();
        p.moveTo(12, 3); p.curveTo(17.5, 3, 21, 6.8, 21, 11.2); p.curveTo(21, 14.2, 18.6, 15.4, 16.4, 15.4);
        p.lineTo(14.6, 15.4); p.curveTo(13.2, 15.4, 12.6, 16.8, 13.4, 17.9); p.curveTo(14.4, 19.4, 13.6, 21, 12, 21);
        p.curveTo(7, 21, 3, 17, 3, 12); p.curveTo(3, 7, 7, 3, 12, 3); p.closePath();
        g.draw(p);
        g.fill(new Ellipse2D.Double(6.3, 9.8, 2.8, 2.8));
        g.fill(new Ellipse2D.Double(9.6, 6, 2.8, 2.8));
        g.fill(new Ellipse2D.Double(14.2, 7, 2.8, 2.8));
      }
      case DATABASE -> {
        g.draw(new Ellipse2D.Double(4.5, 3, 15, 5.4));
        g.draw(new Line2D.Double(4.5, 5.7, 4.5, 18.3));
        g.draw(new Line2D.Double(19.5, 5.7, 19.5, 18.3));
        g.draw(new Arc2D.Double(4.5, 15.6, 15, 5.4, 180, 180, Arc2D.OPEN));
        g.draw(new Arc2D.Double(4.5, 9.4, 15, 5.4, 180, 180, Arc2D.OPEN));
      }
      case LINK -> {
        Graphics2D r = (Graphics2D) g.create();
        r.rotate(Math.toRadians(-45), 12, 12);
        r.draw(new RoundRectangle2D.Double(2.2, 8.6, 11.2, 6.8, 6.8, 6.8));
        r.draw(new RoundRectangle2D.Double(10.6, 8.6, 11.2, 6.8, 6.8, 6.8));
        r.dispose();
      }
      case SLIDERS -> {
        g.draw(new Line2D.Double(4, 7, 20, 7));
        g.draw(new Line2D.Double(4, 12, 20, 12));
        g.draw(new Line2D.Double(4, 17, 20, 17));
        g.fill(new Ellipse2D.Double(6.4, 4.4, 5.2, 5.2));
        g.fill(new Ellipse2D.Double(12.4, 9.4, 5.2, 5.2));
        g.fill(new Ellipse2D.Double(5.4, 14.4, 5.2, 5.2));
      }
      case DOWNLOAD -> {
        g.draw(new Line2D.Double(12, 3.6, 12, 15));
        g.draw(polyline(6.6, 9.8, 12, 15.2, 17.4, 9.8));
        g.draw(new Line2D.Double(4.6, 20, 19.4, 20));
      }
      case USER -> {
        g.draw(new Ellipse2D.Double(8, 3.4, 8, 8));
        g.draw(new Arc2D.Double(4, 14, 16, 13, 0, 180, Arc2D.OPEN));
      }
      case USERS -> {
        g.draw(new Ellipse2D.Double(5.2, 4.2, 6.8, 6.8));
        g.draw(new Arc2D.Double(2, 13.6, 13.2, 11.4, 0, 180, Arc2D.OPEN));
        g.draw(new Ellipse2D.Double(13.4, 5.2, 5.6, 5.6));
        g.draw(new Arc2D.Double(13.2, 14.2, 8.8, 9.6, 0, 145, Arc2D.OPEN));
      }
      case RECORD -> {
        // Record: a ring with a red dot, whatever the button's text colour.
        g.draw(new Ellipse2D.Double(3, 3, 18, 18));
        g.setColor(new Color(0xE5, 0x39, 0x35));
        g.fill(new Ellipse2D.Double(7.2, 7.2, 9.6, 9.6));
      }
      case RADIO -> {
        // A portable radio: body, speaker grille, tuning dial and antenna.
        g.draw(new RoundRectangle2D.Double(3, 8.5, 18, 12, 3, 3));
        g.draw(new Ellipse2D.Double(5.6, 11.4, 6.2, 6.2));
        g.draw(new Line2D.Double(14.2, 12.4, 18.4, 12.4));
        g.draw(new Line2D.Double(14.2, 15.0, 18.4, 15.0));
        g.draw(new Line2D.Double(14.2, 17.6, 16.6, 17.6));
        g.draw(new Line2D.Double(7.2, 8.5, 17.6, 3.2));
      }
      case MASKS -> {
        // Comedy (front, lower left) over tragedy (back, upper right): theater.
        Path2D front = new Path2D.Double();
        front.moveTo(2.6, 8.6); front.quadTo(8.2, 6.6, 13.8, 8.6); front.lineTo(13.8, 13.2);
        front.quadTo(13.8, 21.2, 8.2, 21.6); front.quadTo(2.6, 21.2, 2.6, 13.2); front.closePath();
        Path2D back = new Path2D.Double();
        back.moveTo(10.2, 3.2); back.quadTo(15.8, 1.2, 21.4, 3.2); back.lineTo(21.4, 7.8);
        back.quadTo(21.4, 15.8, 15.8, 16.2); back.quadTo(13.4, 16.1, 12, 15); back.closePath();
        // The back mask is hidden behind the front one (clip it out, with a little gap).
        java.awt.geom.Area keep = new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(-4, -4, 32, 32));
        java.awt.geom.Area cover = new java.awt.geom.Area(new BasicStroke(3.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(front));
        cover.add(new java.awt.geom.Area(front));
        keep.subtract(cover);
        Graphics2D b = (Graphics2D) g.create();
        b.clip(keep);
        b.draw(back);
        b.draw(new Line2D.Double(14.2, 6.6, 16.0, 7.4));   // tragedy: slanted eyes
        b.draw(new Line2D.Double(19.6, 6.6, 17.8, 7.4));
        b.draw(new Arc2D.Double(15.0, 10.6, 4.6, 3.4, 20, 140, Arc2D.OPEN)); // frown
        b.dispose();
        g.draw(front);
        g.draw(new Arc2D.Double(4.4, 11.0, 2.8, 2.2, 0, 180, Arc2D.OPEN));  // comedy: happy eyes
        g.draw(new Arc2D.Double(9.2, 11.0, 2.8, 2.2, 0, 180, Arc2D.OPEN));
        g.draw(new Arc2D.Double(5.4, 13.6, 5.6, 4.4, 200, 140, Arc2D.OPEN)); // smile
      }
      case SPARKLE -> {
        Path2D p = new Path2D.Double();
        p.moveTo(12, 2.5); p.quadTo(13, 11, 21.5, 12); p.quadTo(13, 13, 12, 21.5);
        p.quadTo(11, 13, 2.5, 12); p.quadTo(11, 11, 12, 2.5); p.closePath();
        g.fill(p);
      }
      case SKIP_NEXT -> {
        Path2D p = new Path2D.Double();
        p.moveTo(5.5, 5.5); p.lineTo(15, 12); p.lineTo(5.5, 18.5); p.closePath();
        g.fill(p); g.draw(p);
        g.draw(new Line2D.Double(18.8, 5.2, 18.8, 18.8));
      }
      case REPLAY, FORWARD -> {
        Graphics2D r = (Graphics2D) g.create();
        if (icon == Icon.FORWARD) { r.translate(24, 0); r.scale(-1, 1); }
        r.draw(new Arc2D.Double(4, 4.5, 16, 16, 150, 300, Arc2D.OPEN));
        r.draw(polyline(14.6, 2.2, 12, 4.5, 14.6, 6.9));
        r.dispose();
      }
      case DISK -> {
        g.draw(new RoundRectangle2D.Double(3, 6.5, 18, 11, 3.5, 3.5));
        g.fill(new Ellipse2D.Double(14.6, 10.6, 2.8, 2.8));
      }
      case INFO -> {
        g.draw(new Ellipse2D.Double(3, 3, 18, 18));
        g.draw(new Line2D.Double(12, 11, 12, 16.4));
        g.fill(new Ellipse2D.Double(10.8, 6.4, 2.4, 2.4));
      }
      case PLAY_CIRCLE -> {
        g.draw(new Ellipse2D.Double(3, 3, 18, 18));
        Path2D p = new Path2D.Double();
        p.moveTo(10.2, 8.6); p.lineTo(15.4, 12); p.lineTo(10.2, 15.4); p.closePath();
        g.fill(p); g.draw(p);
      }
      case FULLSCREEN -> {
        g.draw(polyline(4, 9, 4, 4, 9, 4));
        g.draw(polyline(15, 4, 20, 4, 20, 9));
        g.draw(polyline(20, 15, 20, 20, 15, 20));
        g.draw(polyline(9, 20, 4, 20, 4, 15));
      }
      case FILM -> {
        // clapperboard: body, hinged stick with diagonal stripes
        g.draw(new RoundRectangle2D.Double(3.5, 10, 17, 10.5, 3, 3));
        g.draw(new Line2D.Double(3.5, 10, 20.5, 10));
        Path2D stick = new Path2D.Double();
        stick.moveTo(3.2, 9.6); stick.lineTo(19.4, 4.6); stick.lineTo(18.4, 1.9); stick.lineTo(2.4, 6.6); stick.closePath();
        g.draw(stick);
        g.draw(new Line2D.Double(8.2, 5.1, 9.6, 7.9));
        g.draw(new Line2D.Double(13.4, 3.5, 14.8, 6.3));
      }
      case FOLDER -> {
        Path2D p = new Path2D.Double();
        p.moveTo(3, 7.2); p.quadTo(3, 5, 5.2, 5); p.lineTo(9.4, 5); p.lineTo(11.4, 7.2); p.lineTo(18.8, 7.2);
        p.quadTo(21, 7.2, 21, 9.4); p.lineTo(21, 17.4); p.quadTo(21, 19.6, 18.8, 19.6); p.lineTo(5.2, 19.6);
        p.quadTo(3, 19.6, 3, 17.4); p.closePath();
        g.draw(p);
        g.draw(new Line2D.Double(3, 10.4, 21, 10.4));
      }
      case STORE -> { // shop front: awning with three scallops, walls, door
        g.draw(polyline(2.6, 9.2, 4.6, 4, 19.4, 4, 21.4, 9.2));
        for (int i = 0; i < 3; i++) g.draw(new Arc2D.Double(2.6 + i * 6.267, 6.1, 6.267, 6.2, 180, 180, Arc2D.OPEN));
        g.draw(polyline(4.6, 13.4, 4.6, 20, 19.4, 20, 19.4, 13.4));
        g.draw(polyline(10, 20, 10, 15.2, 14, 15.2, 14, 20));
      }
      case TRASH -> {
        g.draw(new Line2D.Double(4, 6.6, 20, 6.6));
        g.draw(polyline(9.2, 6.4, 9.2, 4, 14.8, 4, 14.8, 6.4));
        Path2D p = new Path2D.Double();
        p.moveTo(6, 6.8); p.lineTo(7.1, 19); p.quadTo(7.3, 20.4, 8.7, 20.4); p.lineTo(15.3, 20.4);
        p.quadTo(16.7, 20.4, 16.9, 19); p.lineTo(18, 6.8);
        g.draw(p);
        g.draw(new Line2D.Double(10.2, 10.4, 10.2, 16.6));
        g.draw(new Line2D.Double(13.8, 10.4, 13.8, 16.6));
      }
      case FILE_VIDEO -> {
        Path2D p = new Path2D.Double();
        p.moveTo(14, 3); p.lineTo(6.4, 3); p.quadTo(5, 3, 5, 4.4); p.lineTo(5, 19.6); p.quadTo(5, 21, 6.4, 21);
        p.lineTo(17.6, 21); p.quadTo(19, 21, 19, 19.6); p.lineTo(19, 8); p.closePath();
        g.draw(p);
        g.draw(polyline(14, 3, 14, 8, 19, 8));
        Path2D t = new Path2D.Double();
        t.moveTo(10.2, 11.4); t.lineTo(14.6, 14.2); t.lineTo(10.2, 17); t.closePath();
        g.fill(t); g.draw(t);
      }
      case ALERT -> {
        Path2D tri = new Path2D.Double();
        tri.moveTo(12, 3.6);
        tri.lineTo(20.6, 18.6);
        tri.quadTo(21.4, 20, 19.8, 20);
        tri.lineTo(4.2, 20);
        tri.quadTo(2.6, 20, 3.4, 18.6);
        tri.closePath();
        g.draw(tri);
        g.draw(new Line2D.Double(12, 9.2, 12, 13.8));
        g.fill(new Ellipse2D.Double(11, 16, 2, 2));
      }
      case HELP -> {
        g.draw(new Ellipse2D.Double(3.2, 3.2, 17.6, 17.6));
        Path2D q = new Path2D.Double();
        q.moveTo(9.4, 9.3);
        q.curveTo(9.4, 7.2, 14.6, 7.0, 14.6, 9.6);
        q.curveTo(14.6, 11.4, 12, 11.6, 12, 13.6);
        g.draw(q);
        g.fill(new Ellipse2D.Double(11, 15.8, 2, 2));
      }
    }
    g.dispose();
  }

  private static Path2D polyline(double... pts) {
    Path2D p = new Path2D.Double();
    p.moveTo(pts[0], pts[1]);
    for (int i = 2; i + 1 < pts.length; i += 2) p.lineTo(pts[i], pts[i + 1]);
    return p;
  }

  /** Swing Icon wrapper; a null color follows the host component's foreground. */
  static final class VectorIcon implements javax.swing.Icon {
    private final Icon kind;
    private final int size;
    private final Color color;

    VectorIcon(Icon kind, int size, Color color) {
      this.kind = kind;
      this.size = size;
      this.color = color;
    }

    @Override public void paintIcon(Component c, Graphics g, int x, int y) {
      Color col = color != null ? color : (c != null ? c.getForeground() : TEXT);
      drawIcon(g, kind, x, y, size, col);
    }
    @Override public int getIconWidth() { return size; }
    @Override public int getIconHeight() { return size; }
  }

  static javax.swing.Icon icon(Icon kind, int size, Color color) {
    return new VectorIcon(kind, s(size), color);
  }

  /** Simple non-interactive icon component. */
  static JComponent iconLabel(Icon kind, int size0, Color color) {
    int size = s(size0);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        drawIcon(g, kind, (getWidth() - size) / 2.0, (getHeight() - size) / 2.0, size, color);
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    c.setMinimumSize(new Dimension(size, size));
    c.setMaximumSize(new Dimension(size, size));
    return c;
  }

  /** Rounded icon tile: accent at ~18% alpha with an accent icon. */
  static JComponent iconTile(Icon kind, int tileSize0, Color accent) {
    int tileSize = s(tileSize0);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        enableAA(g2);
        int x = (getWidth() - tileSize) / 2;
        int y = (getHeight() - tileSize) / 2;
        g2.setColor(alpha(accent, 46));
        g2.fillRoundRect(x, y, tileSize, tileSize, tileSize * 3 / 5, tileSize * 3 / 5);
        double is = tileSize * 0.52;
        drawIcon(g2, kind, x + (tileSize - is) / 2.0, y + (tileSize - is) / 2.0, is, accent);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(tileSize, tileSize));
    c.setMinimumSize(new Dimension(tileSize, tileSize));
    c.setMaximumSize(new Dimension(tileSize, tileSize));
    return c;
  }

  // ===========================================================================
  // Components
  // ===========================================================================

  /** Rounded fill panel. Strokes are optional and off by default (fills, not borders). */
  static class RoundedPanel extends JPanel {
    private final int radius;
    private Color fillTop;
    private Color fillBottom;
    private Color strokeColor;

    RoundedPanel(int radius, Color fill) {
      this(radius, fill, fill, null);
    }

    RoundedPanel(int radius, Color fillTop, Color fillBottom, Color strokeColor) {
      this.radius = radius;
      this.fillTop = fillTop;
      this.fillBottom = fillBottom;
      this.strokeColor = strokeColor;
      setOpaque(false);
    }

    void setColors(Color top, Color bottom, Color stroke) {
      this.fillTop = top;
      this.fillBottom = bottom;
      this.strokeColor = stroke;
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      int arc = Math.min(radius, Math.min(w, h));
      Shape shape = new RoundRectangle2D.Float(0, 0, w, h, arc, arc);
      if (fillTop != null) {
        if (fillBottom == null || fillTop.equals(fillBottom)) {
          g2.setColor(fillTop);
        } else {
          g2.setPaint(new GradientPaint(0, 0, fillTop, 0, h, fillBottom));
        }
        g2.fill(shape);
      }
      if (strokeColor != null) {
        g2.setColor(strokeColor);
        g2.setStroke(new BasicStroke(1.4f));
        g2.draw(new RoundRectangle2D.Float(0.7f, 0.7f, w - 1.4f, h - 1.4f, arc, arc));
      }
      g2.dispose();
      super.paintComponent(g);
    }
  }

  static class PillButton extends JButton {
    /** PRIMARY_GOLD = filled accent (name kept for compatibility). WHITE = inverse (text-coloured) pill. */
    enum Style { PRIMARY_GOLD, GLASS, SUBTLE, OUTLINE, DANGER, WHITE }

    private Style style;
    private final int radius;
    private boolean hovered = false;

    PillButton(String text, Style style) {
      this(text, style, 999);
    }

    PillButton(String text, Style style, int radius) {
      super(text);
      this.style = style;
      this.radius = radius;
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setRolloverEnabled(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(font(Font.BOLD, 13.5f));
      setBorder(pad(10, 22, 10, 22));
      setIconTextGap(8);
      applyStyleForeground();
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    private void applyStyleForeground() {
      switch (style) {
        case PRIMARY_GOLD -> setForeground(NAVY_TEXT);
        case WHITE -> setForeground(BG);
        case DANGER -> setForeground(DANGER);
        default -> setForeground(TEXT);
      }
    }

    void setStyle(Style s) {
      this.style = s;
      applyStyleForeground();
      repaint();
    }

    /** Adds a vector icon before the label, tinted with the button's foreground. */
    PillButton withIcon(Icon kind) {
      int sz = Math.round(getFont().getSize2D() + 3);
      javax.swing.Icon ic = new VectorIcon(kind, sz, null);
      setIcon(ic);
      setDisabledIcon(ic);
      return this;
    }

    PillButton compact() {
      setBorder(pad(7, 16, 7, 16));
      setFont(font(Font.BOLD, 12.5f));
      return this;
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      int arc = Math.min(radius, h);
      Shape shape = new RoundRectangle2D.Float(0, 0, w, h, arc, arc);
      boolean en = isEnabled();
      switch (style) {
        case PRIMARY_GOLD -> {
          g2.setColor(hovered && en ? GOLD_BRIGHT : GOLD);
          g2.fill(shape);
        }
        case WHITE -> {
          g2.setColor(hovered && en ? blend(TEXT, BG, 0.12f) : TEXT);
          g2.fill(shape);
        }
        case GLASS -> {
          g2.setColor(alpha(TEXT, hovered && en ? 48 : 26));
          g2.fill(shape);
        }
        case OUTLINE -> {
          if (hovered && en) {
            g2.setColor(alpha(TEXT, 18));
            g2.fill(shape);
          }
          g2.setColor(hovered && en ? TEXT : alpha(TEXT, 90));
          g2.setStroke(new BasicStroke(1.4f));
          g2.draw(new RoundRectangle2D.Float(0.7f, 0.7f, w - 1.4f, h - 1.4f, arc, arc));
        }
        case DANGER -> {
          g2.setColor(alpha(DANGER, hovered && en ? 76 : 42));
          g2.fill(shape);
          g2.setColor(alpha(DANGER, hovered && en ? 170 : 110));
          g2.setStroke(new BasicStroke(1.2f));
          g2.draw(new RoundRectangle2D.Float(0.6f, 0.6f, w - 1.2f, h - 1.2f, arc, arc));
        }
        default -> {
          g2.setColor(hovered && en ? SURFACE_ALT : SURFACE);
          g2.fill(shape);
        }
      }
      if (isFocusOwner() && en) {
        g2.setColor(style == Style.PRIMARY_GOLD ? alpha(TEXT, 170) : alpha(GOLD, 185));
        g2.setStroke(new BasicStroke(1.6f));
        g2.draw(new RoundRectangle2D.Float(0.8f, 0.8f, w - 1.6f, h - 1.6f, arc, arc));
      }
      if (!en) {
        g2.setColor(alpha(BG, 120));
        g2.fill(shape);
      }
      g2.dispose();
      super.paintComponent(g);
    }
  }

  /** Circular translucent icon action button. */
  static class CircleIconButton extends JButton {
    private boolean hovered = false;
    private boolean active = false;
    private Icon kind;

    /** Which icon this button draws (RemoteNav finds a page's Back button by its ARROW_LEFT icon). */
    Icon kind() { return kind; }
    private final int size;

    CircleIconButton(Icon kind, String tooltip, int size0) {
      int size = s(size0);
      this.kind = kind;
      this.size = size;
      setToolTipText(tooltip);
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setPreferredSize(new Dimension(size, size));
      setMinimumSize(new Dimension(size, size));
      setMaximumSize(new Dimension(size, size));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void setKind(Icon kind) {
      this.kind = kind;
      repaint();
    }

    void setActive(boolean active) {
      this.active = active;
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      int d = Math.min(w, h);
      int ox = (w - d) / 2;
      int oy = (h - d) / 2;
      Color iconColor;
      if (active) {
        g2.setColor(hovered ? GOLD_BRIGHT : GOLD);
        g2.fillOval(ox, oy, d, d);
        iconColor = NAVY_TEXT;
      } else {
        g2.setColor(alpha(TEXT, hovered ? 52 : 28));
        g2.fillOval(ox, oy, d, d);
        iconColor = TEXT;
      }
      if (!isEnabled()) iconColor = alpha(iconColor, 90);
      double is = Math.round(d * 0.46);
      drawIcon(g2, kind, ox + (d - is) / 2.0, oy + (d - is) / 2.0, is, iconColor);
      g2.dispose();
    }
  }

  /**
   * CosmiStream rail item: muted icon; the active item is drawn in the accent colour with a
   * 3px accent bar on the rail's left edge and a small label under the icon.
   */
  /**
   * Side-rail navigation entry. Expanded: a wide pill with icon + label; collapsed: icon with its label underneath.
   * Hover is animated (background fade, icon nudge), the active entry gets an accent pill and bar, keyboard focus a
   * ring, and an optional count badge (e.g. running downloads) sits on the icon.
   */
  static class RailButton extends JButton {
    static final int EXPANDED_W = s(236);
    static final int COLLAPSED_W = s(92);

    private final Icon kind;
    private final String label;
    private boolean active = false;

    boolean isActive() { return active; }
    private boolean expanded = false;
    private boolean hovered = false;
    private float hoverT = 0f;
    private int badge = 0;
    private final Timer anim = new Timer(15, null);

    RailButton(Icon kind, String label) {
      this.kind = kind;
      this.label = label;
      setToolTipText(label);
      getAccessibleContext().setAccessibleName(label);
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setRolloverEnabled(true);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setAlignmentX(Component.CENTER_ALIGNMENT);
      anim.addActionListener(e -> {
        float target = hovered ? 1f : 0f;
        hoverT += (target - hoverT) * 0.28f;
        if (Math.abs(target - hoverT) < 0.02f) {
          hoverT = target;
          anim.stop();
        }
        repaint();
      });
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; anim.start(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; anim.start(); }
      });
      addFocusListener(new java.awt.event.FocusAdapter() {
        @Override public void focusGained(java.awt.event.FocusEvent e) { repaint(); }
        @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
      });
    }

    String label() { return label; }

    void setActive(boolean active) {
      this.active = active;
      repaint();
    }

    void setExpanded(boolean expanded) {
      this.expanded = expanded;
      setToolTipText(null); // the label is always drawn
      revalidate();
      repaint();
    }

    /** Small count bubble on the icon (0 hides it). */
    void setBadge(int count) {
      if (count == badge) return;
      badge = Math.max(0, count);
      repaint();
    }

    @Override public Dimension getPreferredSize() {
      return expanded ? new Dimension(EXPANDED_W - 28, s(50)) : new Dimension(COLLAPSED_W - 16, s(68));
    }

    @Override public Dimension getMaximumSize() { return getPreferredSize(); }

    @Override public Dimension getMinimumSize() { return getPreferredSize(); }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      int w = getWidth();
      int h = getHeight();
      boolean pressed = getModel().isPressed() && getModel().isArmed();
      float t = hoverT;

      // Background pill
      int arc = expanded ? 16 : 18;
      if (active) {
        g2.setColor(alpha(GOLD, 40 + Math.round(22 * t) + (pressed ? 20 : 0)));
        g2.fillRoundRect(0, 0, w, h, arc, arc);
      } else if (t > 0.01f || pressed) {
        g2.setColor(alpha(TEXT, Math.round(18 * t) + (pressed ? 14 : 0)));
        g2.fillRoundRect(0, 0, w, h, arc, arc);
      }
      if (isFocusOwner()) {
        g2.setColor(alpha(GOLD, 200));
        g2.setStroke(new BasicStroke(2f));
        g2.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
      }

      Color fg = active ? GOLD : blend(TEXT_MUTED, TEXT, t);
      double is;
      double ix;
      double iy;
      if (expanded) {
        if (active) {
          g2.setColor(GOLD);
          g2.fillRoundRect(0, 12, 4, h - 24, 4, 4);
        }
        is = 24;
        ix = 18 + 3 * t;
        iy = (h - is) / 2.0;
        drawIcon(g2, kind, ix, iy, is, fg);
        g2.setFont(font(active ? Font.BOLD : Font.PLAIN, 15f));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(active ? TEXT : fg);
        g2.drawString(label, (float) (ix + is + 16), (h + fm.getAscent() - fm.getDescent()) / 2f);
      } else {
        is = 26 + 2 * t;
        ix = (w - is) / 2.0;
        iy = 11 - t;
        drawIcon(g2, kind, ix, iy, is, fg);
        g2.setFont(font(active ? Font.BOLD : Font.PLAIN, 11.5f));
        FontMetrics fm = g2.getFontMetrics();
        String text = label;
        while (fm.stringWidth(text) > w - 6 && text.length() > 3) text = text.substring(0, text.length() - 2) + "\u2026";
        g2.setColor(active ? GOLD : fg);
        g2.drawString(text, (w - fm.stringWidth(text)) / 2f, h - 12f);
      }

      if (badge > 0) {
        String b = badge > 99 ? "99+" : String.valueOf(badge);
        g2.setFont(font(Font.BOLD, 10.5f));
        FontMetrics bf = g2.getFontMetrics();
        int bh = 17;
        int bw = Math.max(bh, bf.stringWidth(b) + 9);
        int bx = (int) Math.round(ix + is - bw / 2.0);
        int by = (int) Math.round(iy - 5);
        g2.setColor(DANGER);
        g2.fillRoundRect(bx, by, bw, bh, bh, bh);
        g2.setColor(Color.WHITE);
        g2.drawString(b, bx + (bw - bf.stringWidth(b)) / 2f, by + (bh + bf.getAscent() - bf.getDescent()) / 2f);
      }
      g2.dispose();
    }
  }

  /** Pill-shaped chip with an accent-tinted active state. */
  static class ChipButton extends JButton {
    private boolean active;
    private boolean hovered;

    ChipButton(String text, boolean active) {
      super(text);
      this.active = active;
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setRolloverEnabled(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(font(Font.BOLD, 13f));
      setBorder(pad(9, 18, 9, 18));
      setForeground(active ? GOLD : TEXT);
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void setActive(boolean a) {
      active = a;
      setForeground(active ? GOLD : TEXT);
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      if (active) g2.setColor(alpha(GOLD, hovered ? 70 : 52));
      else g2.setColor(hovered ? SURFACE_ALT : SURFACE);
      g2.fillRoundRect(0, 0, w, h, h, h);
      g2.dispose();
      super.paintComponent(g);
    }
  }

  /** Legacy text nav button (kept for API compatibility). */
  static class NavButton extends JButton {
    private boolean active = false;
    private boolean hovered = false;

    NavButton(String icon, String label) {
      super(label);
      setHorizontalAlignment(SwingConstants.LEFT);
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(font(Font.BOLD, 14f));
      setForeground(TEXT_MUTED);
      setBorder(pad(11, 18, 11, 16));
      setMaximumSize(new Dimension(Integer.MAX_VALUE, s(44)));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void setActive(boolean active) {
      this.active = active;
      setForeground(active ? TEXT : TEXT_MUTED);
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      if (active || hovered) {
        g2.setColor(active ? SURFACE_ALT : alpha(TEXT, 14));
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
      }
      g2.dispose();
      super.paintComponent(g);
    }
  }

  /**
   * Text from outside (titles, add-on and channel names, server messages) for a label or tooltip: shown as it is.
   * Swing would otherwise render text that begins with {@code <html>}, loading the pictures it names.
   */
  static String plain(String text) {
    return text != null && text.regionMatches(true, 0, "<html", 0, 5) ? "\u200B" + text : text;
  }

  static JComponent badge(String text, Color bg, Color fg) {
    return badge(text, bg, fg, null);
  }

  static JComponent badge(String text, Color bg, Color fg, Icon icon) {
    JLabel label = new JLabel(plain(text)) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        enableAA(g2);
        g2.setColor(bg);
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
        g2.dispose();
        super.paintComponent(g);
      }
    };
    label.setOpaque(false);
    label.setForeground(fg);
    label.setFont(font(Font.BOLD, 11.5f));
    label.setBorder(pad(4, 10, 4, 10));
    if (icon != null) {
      label.setIcon(new VectorIcon(icon, 12, fg));
      label.setIconTextGap(5);
    }
    return label;
  }

  static class ToggleSwitch extends JComponent {
    private boolean selected;
    private boolean hovered;
    private final java.util.function.Consumer<Boolean> onChange;

    ToggleSwitch(boolean initial, java.util.function.Consumer<Boolean> onChange) {
      this.selected = initial;
      this.onChange = onChange;
      setPreferredSize(dim(48, 28));
      setMinimumSize(dim(48, 28));
      setMaximumSize(dim(48, 28));
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
        @Override public void mouseClicked(MouseEvent e) {
          selected = !selected;
          repaint();
          if (onChange != null) onChange.accept(selected);
        }
      });
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      g2.setColor(selected ? GOLD : blend(SURFACE, TEXT, hovered ? 0.30f : 0.22f));
      g2.fillRoundRect(0, 0, w, h, h, h);
      int knob = h - 6;
      int kx = selected ? w - knob - 3 : 3;
      g2.setColor(new Color(0, 0, 0, 40));
      g2.fillOval(kx, 4, knob, knob);
      g2.setColor(Color.WHITE);
      g2.fillOval(kx, 3, knob, knob);
      g2.dispose();
    }
  }

  /**
   * Responsive wrap grid that tracks the viewport width: cells keep their aspect ratio
   * and stretch so each row fills the available width (library / discover grid).
   */
  static class WrapGrid extends JPanel implements Scrollable {
    private final int cellW;
    private final int cellH;
    private final int gap;

    WrapGrid(int cellW, int cellH, int gap) {
      super(null);
      this.cellW = s(cellW);
      this.cellH = s(cellH);
      this.gap = s(gap);
      setOpaque(false);
    }

    private int availWidth() {
      int w = getWidth();
      if (getParent() instanceof JViewport vp) w = vp.getWidth();
      Insets in = getInsets();
      return Math.max(cellW, w - in.left - in.right);
    }

    private int cols(int avail) {
      return Math.max(1, (avail + gap) / (cellW + gap));
    }

    @Override
    public void doLayout() {
      Insets in = getInsets();
      int avail = availWidth();
      int cols = cols(avail);
      double cw = (avail - (cols - 1) * gap) / (double) cols;
      cw = Math.min(cw, cellW * 1.3);
      double ch = cellH * (cw / cellW);
      int n = getComponentCount();
      for (int i = 0; i < n; i++) {
        Component c = getComponent(i);
        if (!(c instanceof JLabel) || n > 1) {
          int r = i / cols;
          int col = i % cols;
          c.setBounds((int) Math.round(in.left + col * (cw + gap)), (int) Math.round(in.top + r * (ch + gap)),
              (int) Math.round(cw), (int) Math.round(ch));
        } else {
          Dimension p = c.getPreferredSize();
          c.setBounds(in.left, in.top, Math.max(p.width, avail), p.height);
        }
      }
    }

    @Override
    public Dimension getPreferredSize() {
      Insets in = getInsets();
      int avail = availWidth();
      int cols = cols(avail);
      double cw = Math.min((avail - (cols - 1) * gap) / (double) cols, cellW * 1.3);
      double ch = cellH * (cw / cellW);
      int n = getComponentCount();
      int rows = (n + cols - 1) / cols;
      if (n == 1 && getComponent(0) instanceof JLabel l) {
        return new Dimension(avail, l.getPreferredSize().height + in.top + in.bottom);
      }
      return new Dimension(avail + in.left + in.right, (int) Math.ceil(rows * ch + Math.max(0, rows - 1) * gap) + in.top + in.bottom);
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 28; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
  }

  /** Vertical BoxLayout panel that tracks the viewport width (so wide rows never force horizontal scroll). */
  static class ScrollColumn extends JPanel implements Scrollable {
    ScrollColumn() {
      setOpaque(false);
      setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
    }
    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 28; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
  }

  // ---- smooth scrolling -------------------------------------------------------------------------------

  /**
   * Glides [vp] to [to] (clamped to the view) instead of jumping: each 15 ms frame covers a quarter of the
   * remaining distance, so a new target mid-way (another wheel notch, the next card) just extends the glide.
   */
  static void animateViewport(JViewport vp, Point to) {
    Component view = vp.getView();
    if (view == null) return;
    // Wheel, remote and arrows glide through here: the user decides where the page is now, not a pending restore.
    if (vp.getParent() instanceof JScrollPane sp) sp.putClientProperty("cs.restore", null);
    int maxX = Math.max(0, view.getWidth() - vp.getWidth());
    int maxY = Math.max(0, view.getHeight() - vp.getHeight());
    double[] target = {Math.max(0, Math.min(maxX, to.x)), Math.max(0, Math.min(maxY, to.y))};
    vp.putClientProperty("cs.scrollTarget", target);
    if (vp.getClientProperty("cs.scrollTimer") instanceof javax.swing.Timer running && running.isRunning()) return;
    javax.swing.Timer t = new javax.swing.Timer(15, null);
    t.addActionListener(e -> {
      double[] tg = (double[]) vp.getClientProperty("cs.scrollTarget");
      Point p = vp.getViewPosition();
      double dx = tg[0] - p.x, dy = tg[1] - p.y;
      if (Math.abs(dx) < 1 && Math.abs(dy) < 1 || !vp.isShowing()) {
        vp.setViewPosition(new Point((int) tg[0], (int) tg[1]));
        t.stop();
        return;
      }
      int sx = (int) Math.round(dx * 0.25), sy = (int) Math.round(dy * 0.25);
      if (sx == 0 && dx != 0) sx = dx > 0 ? 1 : -1;
      if (sy == 0 && dy != 0) sy = dy > 0 ? 1 : -1;
      vp.setViewPosition(new Point(p.x + sx, p.y + sy));
    });
    vp.putClientProperty("cs.scrollTimer", t);
    t.start();
  }

  /** Where [vp] is heading (its glide target), or where it is. */
  /** A page's scroll panes by the heading above them (rows come and go between two builds of a page). */
  private static java.util.Map<String, JScrollPane> scrollPanes(Component page) {
    java.util.List<JScrollPane> panes = new java.util.ArrayList<>();
    findScrollPanes(page, panes);
    java.util.Map<String, JScrollPane> out = new java.util.LinkedHashMap<>();
    for (JScrollPane sp : panes) {
      String heading = headingAbove(sp, page);
      int n = 0;
      while (out.containsKey(heading + "#" + n)) n++;
      out.put(heading + "#" + n, sp);
    }
    return out;
  }

  private static void findScrollPanes(Component c, java.util.List<JScrollPane> out) {
    if (c instanceof JScrollPane sp) out.add(sp);
    if (c instanceof Container k) for (Component child : k.getComponents()) findScrollPanes(child, out);
  }

  private static String headingAbove(Component c, Component page) {
    for (; c != page && c.getParent() != null; c = c.getParent()) {
      Container parent = c.getParent();
      for (int i = parent.getComponentZOrder(c) - 1; i >= 0; i--) {
        String text = firstLabel(parent.getComponent(i));
        if (text != null) return text;
      }
    }
    return "";
  }

  private static String firstLabel(Component c) {
    if (c instanceof JLabel l && l.getText() != null && !l.getText().isBlank()) return l.getText();
    if (c instanceof Container k && !(c instanceof JScrollPane)) {
      for (Component child : k.getComponents()) {
        String text = firstLabel(child);
        if (text != null) return text;
      }
    }
    return null;
  }

  /** Where a page and its rows are scrolled to, for {@link #restoreScrollPositions}; empty when all are at their start. */
  static java.util.Map<String, Point> scrollPositions(Component page) {
    java.util.Map<String, Point> out = new java.util.HashMap<>();
    scrollPanes(page).forEach((key, sp) -> {
      // A page replaced again before its content was back: where it was heading.
      Point p = sp.getClientProperty("cs.restore") instanceof Point r ? r : scrollTarget(sp.getViewport());
      if (p.x > 0 || p.y > 0) out.put(key, p);
    });
    return out;
  }

  /** Scrolls a rebuilt page and its rows to where they were. */
  static void restoreScrollPositions(Component page, java.util.Map<String, Point> positions) {
    scrollPanes(page).forEach((key, sp) -> {
      Point p = positions.get(key);
      if (p != null) restoreScroll(sp, p);
    });
  }

  /** Scrolls to {@code p} as soon as the content (it may still be loading) reaches that far, unless the user scrolls first. */
  private static void restoreScroll(JScrollPane sp, Point p) {
    JViewport vp = sp.getViewport();
    if (!(vp.getView() instanceof JComponent view)) return;
    sp.putClientProperty("cs.restore", p);
    long until = System.currentTimeMillis() + 10_000;
    // Scrolling keys that don't glide (the scroll pane's own, Tab to something off screen).
    java.awt.KeyEventDispatcher keys = e -> {
      if (e.getID() == KeyEvent.KEY_PRESSED) {
        switch (e.getKeyCode()) {
          case KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_PAGE_UP,
               KeyEvent.VK_PAGE_DOWN, KeyEvent.VK_HOME, KeyEvent.VK_END, KeyEvent.VK_SPACE, KeyEvent.VK_TAB ->
              sp.putClientProperty("cs.restore", null);
          default -> { }
        }
      }
      return false;
    };
    java.awt.KeyboardFocusManager focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
    focus.addKeyEventDispatcher(keys);
    javax.swing.Timer expire = new javax.swing.Timer(10_000, null);
    java.awt.event.ComponentAdapter grow = new java.awt.event.ComponentAdapter() {
      @Override public void componentResized(java.awt.event.ComponentEvent e) {
        if (sp.getClientProperty("cs.restore") == p) {
          boolean late = vp.getHeight() > 0 && System.currentTimeMillis() > until;
          if (!late) {
            int maxX = Math.max(0, view.getWidth() - vp.getWidth()), maxY = Math.max(0, view.getHeight() - vp.getHeight());
            vp.setViewPosition(new Point(Math.min(p.x, maxX), Math.min(p.y, maxY)));
            if (maxX < p.x || maxY < p.y) return;
          }
          sp.putClientProperty("cs.restore", null);
        }
        view.removeComponentListener(this);
        vp.removeComponentListener(this);
        focus.removeKeyEventDispatcher(keys);
        expire.stop();
      }
    };
    // Content that stays shorter never resizes again: give up after a while (a page not laid out yet keeps waiting).
    expire.addActionListener(e -> {
      if (sp.isDisplayable() && vp.getHeight() <= 0) return;
      sp.putClientProperty("cs.restore", null);
      grow.componentResized(null);
    });
    view.addComponentListener(grow);
    vp.addComponentListener(grow);
    sp.addMouseWheelListener(e -> sp.putClientProperty("cs.restore", null));
    java.awt.event.MouseAdapter press = new java.awt.event.MouseAdapter() {
      @Override public void mousePressed(MouseEvent e) { sp.putClientProperty("cs.restore", null); }
    };
    sp.getVerticalScrollBar().addMouseListener(press);
    sp.getHorizontalScrollBar().addMouseListener(press);
    expire.start();
    grow.componentResized(null);
  }

  static Point scrollTarget(JViewport vp) {
    if (vp.getClientProperty("cs.scrollTimer") instanceof javax.swing.Timer t && t.isRunning()
        && vp.getClientProperty("cs.scrollTarget") instanceof double[] tg) return new Point((int) tg[0], (int) tg[1]);
    return vp.getViewPosition();
  }

  /** scrollRectToVisible that glides: every scrolling ancestor (a row inside the page) moves together. */
  static void smoothScrollRectToVisible(JComponent c, Rectangle r) {
    java.util.List<JViewport> vps = new java.util.ArrayList<>();
    for (Component p = c.getParent(); p != null; p = p.getParent()) if (p instanceof JViewport v) vps.add(v);
    java.util.List<Point> from = new java.util.ArrayList<>();
    for (JViewport v : vps) from.add(v.getViewPosition());
    c.scrollRectToVisible(r);
    // A viewport handles the request itself and doesn't pass it on: a card in a row also has to bring its row into
    // view in the page.
    for (int i = 1; i < vps.size(); i++) {
      if (!(vps.get(i).getView() instanceof JComponent view)) continue;
      Rectangle in = SwingUtilities.convertRectangle(c, r, view);
      Rectangle row = SwingUtilities.convertRectangle(vps.get(i - 1).getParent(), vps.get(i - 1).getBounds(), view);
      in.x = row.x;
      in.width = row.width;
      view.scrollRectToVisible(in);
    }
    for (int i = 0; i < vps.size(); i++) {
      JViewport v = vps.get(i);
      Point to = v.getViewPosition();
      if (to.equals(from.get(i))) continue;
      v.setViewPosition(from.get(i));
      animateViewport(v, to);
    }
  }

  static JScrollPane modernScroll(Component view, boolean horizontal) {
    JScrollPane sp = new JScrollPane(view);
    sp.setBorder(BorderFactory.createEmptyBorder());
    sp.setViewportBorder(null);
    sp.setOpaque(false);
    sp.getViewport().setOpaque(false);
    // Simple scroll mode so floating overlays (top bar) repaint correctly while scrolling.
    sp.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
    sp.getVerticalScrollBar().setUnitIncrement(28);
    sp.getHorizontalScrollBar().setUnitIncrement(32);
    // Smooth wheel: glide ~110 px per notch (touchpads scroll by their exact amount) instead of 84 px jumps.
    sp.setWheelScrollingEnabled(false);
    sp.addMouseWheelListener(e -> {
      JViewport vp = sp.getViewport();
      double amt = e.getPreciseWheelRotation() * s(110);
      Point base = scrollTarget(vp);
      boolean sideways = horizontal || e.isShiftDown();
      animateViewport(vp, sideways ? new Point((int) (base.x + amt), base.y) : new Point(base.x, (int) (base.y + amt)));
      e.consume();
    });
    if (horizontal) {
      sp.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
      sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    } else {
      sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    }
    styleScrollBar(sp.getVerticalScrollBar());
    styleScrollBar(sp.getHorizontalScrollBar());
    return sp;
  }

  private static void styleScrollBar(JScrollBar bar) {
    bar.setOpaque(false);
    bar.setPreferredSize(dim(8, 8));
    bar.setUI(new BasicScrollBarUI() {
      @Override protected void configureScrollBarColors() {
        thumbColor = alpha(TEXT, 46);
        trackColor = new Color(0, 0, 0, 0);
      }
      @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
      @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }
      private JButton zeroButton() {
        JButton b = new JButton();
        b.setPreferredSize(dim(0, 0));
        return b;
      }
      @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) {}
      @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
        if (r.isEmpty() || !bar.isEnabled()) return;
        Graphics2D g2 = (Graphics2D) g.create();
        enableAA(g2);
        g2.setColor(isDragging ? GOLD : thumbColor);
        g2.fillRoundRect(r.x + 1, r.y + 1, r.width - 2, r.height - 2, 8, 8);
        g2.dispose();
      }
    });
  }

  // ---------------------------------------------------------------- context menus

  /**
   * App-styled right-click / popup menu: a rounded floating card with a soft shadow, padding and thin inset
   * separators. Use with {@link MenuItem}. Inside the app window the corners are transparent; when Swing has to
   * open the popup in its own window (too big for the frame) the card is painted square, because translucent
   * windows don't render on every X11 compositor.
   */
  static class ContextMenu extends javax.swing.JPopupMenu {
    ContextMenu() {
      setOpaque(false);
      setBackground(new Color(0, 0, 0, 0));
      setBorder(BorderFactory.createEmptyBorder(s(7), s(6), s(8), s(6)));
    }

    private boolean ownWindow() {
      Window w = SwingUtilities.getWindowAncestor(this);
      return w != null && w.getType() == Window.Type.POPUP;
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth(), h = getHeight();
      if (ownWindow()) {
        g2.setColor(SURFACE_ALT);
        g2.fillRect(0, 0, w, h);
        g2.setColor(alpha(TEXT, 34));
        g2.drawRect(0, 0, w - 1, h - 1);
      } else {
        int r = s(16);
        g2.setColor(new Color(0, 0, 0, 60));
        g2.fillRoundRect(2, 3, w - 3, h - 3, r, r);
        g2.setColor(SURFACE_ALT);
        g2.fillRoundRect(0, 0, w - 2, h - 3, r, r);
        g2.setColor(alpha(TEXT, 30));
        g2.drawRoundRect(0, 0, w - 3, h - 4, r, r);
      }
      g2.dispose();
    }

    @Override public void addSeparator() { add(new MenuSeparator()); }

    /** Optional small caption at the top (e.g. the title the menu is about). */
    void addHeader(String text) {
      JLabel l = new JLabel(plain(text));
      l.setFont(font(Font.BOLD, 11.5f));
      l.setForeground(TEXT_MUTED);
      l.setBorder(pad(4, 14, 6, 14));
      add(l);
    }

    @Override public void show(Component invoker, int x, int y) {
      super.show(invoker, x, y);
      Container pc = getParent();
      if (pc instanceof JComponent jc && !(pc instanceof JLayeredPane)) {
        jc.setOpaque(false);
        jc.setBackground(new Color(0, 0, 0, 0));
      }
    }
  }

  private static final class MenuSeparator extends JComponent {
    MenuSeparator() { setPreferredSize(new Dimension(1, s(11))); }
    @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, s(11)); }
    @Override protected void paintComponent(Graphics g) {
      g.setColor(alpha(TEXT, 26));
      g.fillRect(s(12), getHeight() / 2, Math.max(0, getWidth() - s(24)), 1);
    }
  }

  /**
   * A {@link ContextMenu} entry: icon, label, rounded hover highlight with a gold accent bar. The icon and the red
   * "destructive" tint are picked from the label (Play, Download, Mark watched, Remove...) unless given.
   */
  static class MenuItem extends javax.swing.JMenuItem {
    private final Icon glyph;
    private final boolean danger;

    MenuItem(String text) { this(text, menuIconFor(text), menuIsDanger(text)); }

    MenuItem(String text, Icon glyph, boolean danger) {
      super(text);
      this.glyph = glyph;
      this.danger = danger;
      setOpaque(false);
      setFont(font(Font.PLAIN, 13.5f));
      setBorder(pad(8, 10, 8, 18));
      setRolloverEnabled(true);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    @Override public Dimension getPreferredSize() {
      FontMetrics fm = getFontMetrics(getFont());
      Insets in = getInsets();
      int w = in.left + s(30) + fm.stringWidth(getText() == null ? "" : getText()) + in.right;
      int h = Math.max(s(36), fm.getHeight() + in.top + in.bottom);
      return new Dimension(Math.max(s(210), w), h);
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth(), h = getHeight();
      boolean hot = isEnabled() && (isArmed() || getModel().isRollover());
      Color accent = danger ? DANGER : GOLD;
      if (hot) {
        g2.setColor(alpha(accent, 38));
        g2.fillRoundRect(s(2), 1, w - s(4), h - 2, s(10), s(10));
        g2.setColor(accent);
        g2.fillRoundRect(s(3), h / 2 - s(8), s(3), s(16), s(3), s(3));
      }
      int x = getInsets().left + s(2);
      if (glyph != null) {
        Color ic = !isEnabled() ? alpha(TEXT_MUTED, 120) : danger ? DANGER : hot ? GOLD : TEXT_MUTED;
        drawIcon(g2, glyph, x, (h - s(17)) / 2.0, s(17), ic);
      }
      x += s(30);
      g2.setFont(getFont());
      g2.setColor(!isEnabled() ? TEXT_MUTED : danger ? DANGER : TEXT);
      FontMetrics fm = g2.getFontMetrics();
      String t = getText() == null ? "" : getText();
      g2.drawString(t, x, (h + fm.getAscent() - fm.getDescent()) / 2);
      g2.dispose();
    }
  }

  /** Icon for a menu label (English, as written in code). */
  static Icon menuIconFor(String label) {
    String t = label == null ? "" : label.toLowerCase(java.util.Locale.ROOT).trim();
    if (t.contains("unwatched")) return Icon.REPLAY;
    if (t.contains("watched")) return Icon.CHECK;
    if (t.contains("from the beginning") || t.contains("start over") || t.startsWith("restart")) return Icon.REPLAY;
    if (t.startsWith("resume") || t.startsWith("continue")) return Icon.PLAY_CIRCLE;
    if (t.startsWith("remove") || t.startsWith("delete")) return Icon.TRASH;
    if (t.startsWith("stop")) return Icon.CLOSE;
    if (t.contains("download")) return Icon.DOWNLOAD;
    if (t.contains("folder")) return Icon.FOLDER;
    if (t.contains("watch later") || t.startsWith("add ")) return Icon.PLUS;
    if (t.contains("cast") || t.contains("mirroring")) return Icon.TV;
    if (t.contains("external") || t.contains("browser") || t.contains("torrent client")) return Icon.EXTERNAL;
    if (t.startsWith("copy") || t.contains("link")) return Icon.LINK;
    if (t.contains("channel")) return Icon.USER;
    if (t.startsWith("play")) return Icon.PLAY;
    if (t.startsWith("open") || t.contains("details") || t.contains("info")) return Icon.INFO;
    if (t.startsWith("edit") || t.startsWith("rename")) return Icon.EDIT;
    return null;
  }

  /** Destructive actions get the red tint. */
  static boolean menuIsDanger(String label) {
    String t = label == null ? "" : label.toLowerCase(java.util.Locale.ROOT).trim();
    return t.startsWith("remove") || t.startsWith("delete") || t.startsWith("stop") || t.startsWith("cancel download");
  }
}
